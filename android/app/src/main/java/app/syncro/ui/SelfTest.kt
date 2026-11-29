package app.syncro.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Environment
import android.provider.MediaStore
import app.syncro.App
import app.syncro.core.Tv

/** Resultado de una prueba: nombre, ¿bien?, detalle. */
typealias Check = Triple<String, Boolean, String>

/**
 * «Probar todo»: ejecuta cada función que no se puede verificar fuera del teléfono real
 * (descargas, compartir, linterna, estado en vivo, widgets, carpeta sincronizada, TV, equipos).
 * El informe se comparte como texto para corregir con datos reales.
 */
fun runSelfTest(ctx: Context): List<Check> {
    val out = ArrayList<Check>()
    fun add(k: String, ok: Boolean, m: String) { out.add(Triple(k, ok, m)) }
    fun tryAdd(k: String, f: () -> String) { runCatching(f).onSuccess { add(k, true, it) }.onFailure { add(k, false, it.message ?: it.javaClass.simpleName) } }
    val cfg = ctx.resources.configuration
    add("Versión", true, "Syncro ${app.syncro.BuildConfig.VERSION_NAME} · Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
    add("Pantalla", true, "${cfg.screenWidthDp}×${cfg.screenHeightDp} dp · " + if (cfg.screenWidthDp >= 720) "modo tablet (barra lateral, dos paneles)" else "modo teléfono")
    add("Servicio Syncro", app.syncro.svc.SyncroService.running, if (app.syncro.svc.SyncroService.running) "En marcha." else "Detenido: abre Syncro y revisa la batería.")
    add("Accesibilidad", app.syncro.svc.SyncroAccess.instance != null, "Necesaria para que otros controlen este equipo.")
    add("Lector de notificaciones", androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName), "Necesario para ver tus notificaciones en el PC.")
    add("Instalar actualizaciones", app.syncro.svc.AppUpdater.canInstall(ctx), "Permiso para instalar la versión que envía el PC.")
    add("Acceso a todos los archivos", app.syncro.svc.AndroidRpc.allFiles(), "Explorador remoto y carpeta sincronizada en Documentos.")
    tryAdd("Estado en vivo") {
        val sx = app.syncro.svc.PhoneControl.state(ctx)
        "${sx.length()} valores: " + sx.keys().asSequence().joinToString(", ") { k -> "$k=${sx.opt(k)}" }
    }
    tryAdd("Linterna") {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val has = cm.cameraIdList.any { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        if (!has) error("Este equipo no tiene flash"); "Disponible."
    }
    tryAdd("Guardar en Descargas") {
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "syncro-prueba.txt"); put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Syncro")
        }
        val u = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: error("MediaStore no creó el archivo")
        ctx.contentResolver.openOutputStream(u)!!.use { it.write("ok".toByteArray()) }
        ctx.contentResolver.delete(u, null, null); "Funciona (botón Descargar de Foto y archivos recibidos)."
    }
    tryAdd("Compartir archivos") {
        val f = java.io.File(ctx.cacheDir, "clip").apply { mkdirs() }.let { java.io.File(it, "prueba.txt") }.apply { writeText("ok") }
        androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f); f.delete(); "Funciona (Compartir foto, exportar registro)."
    }
    tryAdd("Widgets") {
        val m = AppWidgetManager.getInstance(ctx)
        val a = m.getAppWidgetIds(ComponentName(ctx, app.syncro.svc.SyncroWidget::class.java)).size
        val b = m.getAppWidgetIds(ComponentName(ctx, app.syncro.svc.SyncroFavWidget::class.java)).size
        "Equipos: $a · Favoritos: $b en la pantalla de inicio (${App.engine.ext.d.favs.size} favoritos marcados)."
    }
    val fs = App.engine.fsync
    if (fs == null) add("Carpeta sincronizada", true, "Desactivada.")
    else tryAdd("Carpeta sincronizada") {
        val p = java.io.File(fs.dir, ".syncro/prueba"); p.writeText("ok"); p.delete()
        "${fs.dir.absolutePath} · ${fs.files()} archivos · escritura OK" + if (fs.err.isNotEmpty()) " · último error: ${fs.err}" else ""
    }
    App.engine.state.value.devices.forEach { d ->
        val sx = d.status?.sx
        add("Equipo: ${d.name}", d.online, if (!d.online) "Sin conexión." else
            "Conectado por ${d.via.ifEmpty { "?" }} · ${d.rtt} ms · Syncro ${d.ver.ifEmpty { "?" }} · estado en vivo: " + (if (sx != null && sx.length() > 0) "${sx.length()} valores" else "no informa") +
                if (d.caps.optBoolean("sync")) " · admite carpeta sincronizada" else "")
    }
    Tv.state.value.forEach { v ->
        val t0 = System.currentTimeMillis()
        val err = Tv.test(v.dev.id)
        add("TV: ${v.dev.name}", err == null, (err ?: "Responde en ${System.currentTimeMillis() - t0} ms · ${v.st.model.ifEmpty { "modelo ?" }}") +
            " · " + if (v.dev.mac.isEmpty()) "sin MAC (no se podrá encender por red)" else "MAC ${v.dev.mac}")
    }
    return out
}

fun selfTestReport(items: List<Check>): String =
    "Informe de Syncro · ${java.util.Date()}\n\n" + items.joinToString("\n") { (k, ok, m) -> (if (ok) "✔ " else "✘ ") + "$k: $m" }

fun shareText(ctx: Context, title: String, text: String) = runCatching {
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, text), title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
