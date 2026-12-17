package app.syncro.svc

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Base64
import app.syncro.App
import app.syncro.core.json
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/** Operaciones que otro equipo puede pedirle a este teléfono (explorador, galería, salud, diagnóstico, SMS). */
object AndroidRpc {
    private val sd: File get() = Environment.getExternalStorageDirectory()

    fun allFiles() = Build.VERSION.SDK_INT < 30 || runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
    private fun has(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** Solo se permiten rutas dentro del almacenamiento compartido. */
    private fun safe(path: String): File {
        val f = File(path).canonicalFile
        require(f.path == sd.canonicalPath || f.path.startsWith(sd.canonicalPath + "/")) { "Ruta no permitida" }
        return f
    }

    fun call(ctx: Context, op: String, a: JSONObject): Any? = when (op) {
        "fs_roots" -> JSONObject().put("roots", JSONArray().apply {
            put(json("n" to "Almacenamiento interno", "p" to sd.path))
            for (n in listOf("Download", "DCIM", "Pictures", "Documents", "Movies", "Music"))
                File(sd, n).takeIf { it.isDirectory }?.let { put(json("n" to n, "p" to it.path)) }
        })
        "fs_list" -> {
            if (!allFiles()) throw SecurityException("Concede «Acceso a todos los archivos» a Syncro en Ajustes del teléfono.")
            val d = safe(a.optString("path"))
            val list = (d.listFiles() ?: throw IllegalStateException("No se puede abrir la carpeta")).take(3000)
                .filter { it.name != TRASH_DIR } // la papelera de "fs_del" no se mezcla con el explorador normal
                .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
            json("path" to d.path, "list" to JSONArray(list.map { json("n" to it.name, "d" to it.isDirectory, "s" to it.length(), "m" to it.lastModified() / 1000) }))
        }
        "fs_get" -> {
            if (!allFiles()) throw SecurityException("Concede «Acceso a todos los archivos» a Syncro en Ajustes del teléfono.")
            val f = safe(a.optString("path")); require(f.isFile) { "No es un archivo" }
            App.engine.sendFileAsync(a.optString("_peer"), f.name, f.length(), a.optBoolean("open"), "") { f.inputStream() }
            json("name" to f.name)
        }
        // Crítico #1 de la auditoría externa: antes "fs_del" borraba para siempre apenas llegaba el comando
        // remoto. Ahora mueve a una papelera local (purgada sola a los 7 días) — la app de Windows ya hacía
        // algo equivalente; esto empareja a Android. Ver trash*() más abajo para restaurar/vaciar desde Ajustes.
        "fs_del" -> { val f = safe(a.optString("path")); require(f.path != sd.canonicalPath); check(trash(f)) { "No se pudo borrar" }; null }
        "fs_ren" -> {
            val f = safe(a.optString("path")); val n = File(a.optString("name")).name
            require(n.isNotEmpty() && !n.contains(Regex("[\\\\/:*?\"<>|]"))) { "nombre inválido" }
            check(f.renameTo(File(f.parentFile, n))) { "No se pudo renombrar" }; null
        }
        "fs_mkdir" -> { check(safe(a.optString("path")).mkdirs()) { "No se pudo crear" }; null }
        "gallery" -> gallery(ctx, a.optInt("n", 60).coerceIn(1, 120))
        "gallery_get" -> {
            val uri = galUri(a.optString("id"))
            val cr = ctx.contentResolver
            var name = "foto.jpg"; var size = 0L
            cr.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) { name = c.getString(0) ?: name; size = c.getLong(1) }
            }
            App.engine.sendFileAsync(a.optString("_peer"), name, size, a.optBoolean("open"), "") { cr.openInputStream(uri) }
            json("name" to name)
        }
        "health" -> health(ctx)
        "diag" -> diag(ctx)
        "sms_list" -> sms(ctx, a.optInt("n", 30))
        "sms_send" -> {
            if (!App.engine.ext.d.allowSms) throw SecurityException("Activa «Permitir SMS desde otros equipos» en Syncro.")
            if (!has(ctx, Manifest.permission.SEND_SMS)) throw SecurityException("Falta el permiso de SMS en el teléfono.")
            val sm = ctx.getSystemService(android.telephony.SmsManager::class.java)
            val txt = a.optString("text"); val to = a.optString("to")
            require(to.isNotBlank() && txt.isNotBlank()) { "Faltan datos" }
            sm.sendMultipartTextMessage(to, null, sm.divideMessage(txt), null, null); null
        }
        else -> throw UnsupportedOperationException("operación desconocida")
    }

    private fun galUri(id: String): Uri {
        val (kind, n) = id.split(":").let { it[0] to it.getOrNull(1)?.toLongOrNull() }
        require(n != null)
        val base = if (kind == "v") MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        return ContentUris.withAppendedId(base, n)
    }

    private fun gallery(ctx: Context, n: Int): JSONObject {
        val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
        if (!has(ctx, perm) && !allFiles()) throw SecurityException("Falta el permiso de fotos: ábrelo en Syncro → Ajustes.")
        val out = JSONArray()
        val q = MediaStore.Files.getContentUri("external")
        val sel = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?,?)"
        val args = arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(), MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString())
        ctx.contentResolver.query(q, arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME, MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_ADDED, MediaStore.Files.FileColumns.MEDIA_TYPE), sel, args, "${MediaStore.Files.FileColumns.DATE_ADDED} DESC")?.use { c ->
            while (c.moveToNext() && out.length() < n) {
                val id = c.getLong(0); val video = c.getInt(4) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                val uri = ContentUris.withAppendedId(if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                val th = runCatching {
                    val bmp = if (Build.VERSION.SDK_INT >= 29) ctx.contentResolver.loadThumbnail(uri, android.util.Size(160, 160), null) else null
                    bmp?.let { b -> ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 70, it) }.toByteArray() }
                }.getOrNull() ?: continue
                out.put(json("id" to (if (video) "v:" else "i:") + id, "n" to c.getString(1), "s" to c.getLong(2), "ts" to c.getLong(3) * 1000, "v" to video,
                    "th" to Base64.encodeToString(th, Base64.NO_WRAP)))
            }
        }
        return JSONObject().put("items", out)
    }

    private fun health(ctx: Context): JSONObject {
        val am = ctx.getSystemService(android.app.ActivityManager::class.java)
        val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val bi = ctx.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
        val temp = (bi?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10
        val st = StatFs(Environment.getDataDirectory().path)
        return json("cpu" to -1, "ram" to (100 - mi.availMem * 100 / mi.totalMem.coerceAtLeast(1)).toInt(), "ramTotal" to mi.totalMem, "ramFree" to mi.availMem,
            "disks" to JSONArray().put(json("n" to "Almacenamiento", "free" to st.availableBytes, "total" to st.totalBytes)),
            "uptime" to SystemClock.elapsedRealtime() / 1000, "temp" to temp, "procs" to JSONArray())
    }

    private fun diag(ctx: Context): JSONObject {
        val items = JSONArray()
        fun add(k: String, ok: Boolean, msg: String, fix: String = "") = items.put(json("k" to k, "ok" to ok, "msg" to msg, "fix" to fix))
        add("Servicio Syncro", SyncroService.running, if (SyncroService.running) "Activo en segundo plano." else "Detenido: ábrelo una vez para reactivarlo.")
        val pm = ctx.getSystemService(android.os.PowerManager::class.java)
        add("Batería sin restricciones", pm.isIgnoringBatteryOptimizations(ctx.packageName), "Si Android limita la app, se desconecta con la pantalla apagada.")
        add("Accesibilidad (control)", SyncroAccess.instance != null, if (SyncroAccess.instance != null) "Se puede controlar este teléfono." else "Actívala en Ajustes → Accesibilidad → Syncro.")
        add("Notificaciones", NotifListener.instance != null, if (NotifListener.instance != null) "Se reenvían al otro equipo." else "Sin acceso a notificaciones.")
        add("Acceso a archivos", allFiles(), if (allFiles()) "El explorador remoto funciona." else "Concede «Acceso a todos los archivos» para el explorador remoto.")
        return json("items" to items)
    }

    private fun sms(ctx: Context, n: Int): JSONObject {
        if (!App.engine.ext.d.allowSms) throw SecurityException("Activa «Permitir SMS desde otros equipos» en Syncro.")
        if (!has(ctx, Manifest.permission.READ_SMS)) throw SecurityException("Falta el permiso de SMS en el teléfono.")
        val out = JSONArray()
        ctx.contentResolver.query(Uri.parse("content://sms/inbox"), arrayOf("address", "body", "date"), null, null, "date DESC")?.use { c ->
            while (c.moveToNext() && out.length() < n) out.put(json("from" to c.getString(0), "body" to c.getString(1), "ts" to c.getLong(2)))
        }
        return JSONObject().put("items", out)
    }

    // ---- Papelera de "fs_del" (Crítico #1 de la auditoría externa) ----
    // Cada entrada se guarda como "<epochMillis>_<ruta relativa con / → ‖>" para poder reconstruir dónde
    // restaurarla sin depender de metadatos aparte. Solo accesible localmente desde Ajustes, nunca por RPC
    // remoto: quien borra un archivo no debe poder también vaciar la papelera desde otro equipo.
    private const val TRASH_DIR = ".syncro_trash"
    private const val TRASH_TTL_MS = 7L * 24 * 3600 * 1000
    private fun trashDir(): File = File(sd, TRASH_DIR).apply { mkdirs() }
    private fun encRel(rel: String) = rel.replace("/", "‖")
    private fun decRel(enc: String) = enc.replace("‖", "/")

    private fun uniqueIn(dir: File, name: String): File {
        var f = File(dir, name); var i = 1
        val dot = name.lastIndexOf('.'); val base = if (dot > 0) name.substring(0, dot) else name; val ext = if (dot > 0) name.substring(dot) else ""
        while (f.exists()) { f = File(dir, "$base ($i)$ext"); i++ }
        return f
    }

    /** Mueve a la papelera en vez de borrar para siempre; si falla el rename (p. ej. cruza de sistema de archivos), copia y borra. */
    private fun trash(f: File): Boolean {
        purgeTrash()
        val rel = f.relativeTo(sd).path
        val dest = File(trashDir(), "${System.currentTimeMillis()}_${encRel(rel)}")
        if (f.renameTo(dest)) return true
        return runCatching { f.copyRecursively(dest, overwrite = true) && f.deleteRecursively() }.getOrDefault(false)
    }

    /** Entradas de la papelera: nombre original, cuándo se borró y tamaño aproximado. Solo uso local (Ajustes). */
    fun trashList(): List<Triple<String, Long, Long>> = purgeTrash().let {
        (trashDir().listFiles() ?: emptyArray()).mapNotNull { f ->
            val us = f.name.indexOf('_'); if (us < 0) return@mapNotNull null
            val ts = f.name.take(us).toLongOrNull() ?: return@mapNotNull null
            Triple(decRel(f.name.substring(us + 1)), ts, if (f.isDirectory) f.walkTopDown().filter { it.isFile }.sumOf { it.length() } else f.length())
        }.sortedByDescending { it.second }
    }

    /** Restaura por el nombre original (tal como lo da trashList) a su ubicación de origen; si ya existe algo ahí, no pisa — crea "(1)". */
    fun trashRestore(ctx: Context, originalRel: String): Boolean {
        val entry = (trashDir().listFiles() ?: emptyArray()).firstOrNull { decRel(it.name.substringAfter('_')) == originalRel } ?: return false
        val target = File(sd, originalRel)
        target.parentFile?.mkdirs()
        val dest = if (target.exists()) uniqueIn(target.parentFile ?: sd, target.name) else target
        return entry.renameTo(dest) || runCatching { entry.copyRecursively(dest, overwrite = false) && entry.deleteRecursively() }.getOrDefault(false)
    }

    fun trashEmpty() { trashDir().listFiles()?.forEach { it.deleteRecursively() } }

    private fun purgeTrash() {
        val now = System.currentTimeMillis()
        (trashDir().listFiles() ?: emptyArray()).forEach { f ->
            val ts = f.name.substringBefore('_').toLongOrNull() ?: 0L
            if (now - ts > TRASH_TTL_MS) f.deleteRecursively()
        }
    }
}
