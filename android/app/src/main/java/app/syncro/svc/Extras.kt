package app.syncro.svc

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.content.FileProvider
import app.syncro.App
import app.syncro.BuildConfig
import app.syncro.R
import app.syncro.core.UpdateInfo
import app.syncro.core.Updater
import java.io.ByteArrayOutputStream
import java.io.File

/** Portapapeles de texto e imágenes. */
object ClipUtil {
    /** Lee el portapapeles (requiere foco) y lo envía. Devuelve true si había algo. */
    fun readAndSend(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ClipboardManager::class.java)
        val clip = runCatching { cm.primaryClip }.getOrNull()?.takeIf { it.itemCount > 0 } ?: return false
        val item = clip.getItemAt(0)
        val desc = clip.description
        val uri = item.uri
        if (uri != null) {
            val isImg = (0 until desc.mimeTypeCount).any { desc.getMimeType(it).startsWith("image/") } ||
                ctx.contentResolver.getType(uri)?.startsWith("image/") == true
            if (isImg) {
                if (uri.authority == ctx.packageName + ".files") return false // la pusimos nosotros
                val bytes = runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull() ?: return false
                val (data, mime) = shrink(bytes, ctx.contentResolver.getType(uri) ?: "image/png")
                App.engine.localClipImage(data, mime)
                return true
            }
        }
        // Contraseñas y datos que Android marca como sensibles (gestores de contraseñas, etc.) nunca se envían.
        if (App.engine.state.value.x.protectClip && desc.extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true) return false
        val t = item.coerceToText(ctx)?.toString()
        if (t.isNullOrBlank()) return false
        App.engine.localClip(t)
        return true
    }

    /** Limita imágenes grandes a ~4 MB (JPEG) para que viajen rápido. */
    private fun shrink(b: ByteArray, mime: String): Pair<ByteArray, String> {
        if (b.size <= 4 * 1024 * 1024) return b to mime
        val bmp = BitmapFactory.decodeByteArray(b, 0, b.size) ?: return b to mime
        val scale = minOf(1f, 2560f / maxOf(bmp.width, bmp.height))
        val sc = Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
        val out = ByteArrayOutputStream(); sc.compress(Bitmap.CompressFormat.JPEG, 85, out)
        return out.toByteArray() to "image/jpeg"
    }

    /** Pone una imagen recibida en el portapapeles (vía FileProvider). */
    fun setImage(ctx: Context, data: ByteArray, mime: String) {
        val dir = File(ctx.cacheDir, "clip").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val f = File(dir, "imagen_${System.currentTimeMillis()}." + if (mime.contains("jpeg") || mime.contains("jpg")) "jpg" else "png")
        f.writeBytes(data)
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            runCatching { ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newUri(ctx.contentResolver, "Imagen", uri)) }
        }
    }
}

/** “Buscar mi dispositivo”: suena a todo volumen aunque esté en silencio. */
object Ringer {
    private var ring: android.media.Ringtone? = null
    private val h = android.os.Handler(android.os.Looper.getMainLooper())

    fun start(ctx: Context) = h.post {
        stopNow()
        val am = ctx.getSystemService(AudioManager::class.java)
        runCatching { am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0) }
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        ring = RingtoneManager.getRingtone(ctx, uri)?.apply {
            audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
            isLooping = true
            play()
        }
        val vib = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(VibratorManager::class.java).defaultVibrator else @Suppress("DEPRECATION") ctx.getSystemService(Vibrator::class.java)
        runCatching { vib.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 400), 0)) }
        val stop = PendingIntent.getBroadcast(ctx, 30, Intent(ctx, ActionReceiver::class.java).setAction("app.syncro.STOP_RING"), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(ctx, App.CH_EVENTS).setSmallIcon(R.drawable.ic_stat).setContentTitle("Te están buscando")
            .setContentText("Toca para detener el sonido").setContentIntent(stop).setDeleteIntent(stop).setAutoCancel(true)
            .addAction(Notification.Action.Builder(null, "Detener", stop).build()).build()
        ctx.getSystemService(NotificationManager::class.java).notify(31, n)
        h.postDelayed({ stop(ctx) }, 45_000)
    }

    private fun stopNow() { runCatching { ring?.stop() }; ring = null }

    fun stop(ctx: Context) = h.post {
        stopNow()
        val vib = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(VibratorManager::class.java).defaultVibrator else @Suppress("DEPRECATION") ctx.getSystemService(Vibrator::class.java)
        runCatching { vib.cancel() }
        ctx.getSystemService(NotificationManager::class.java).cancel(31)
    }
}

/** Actualizaciones dentro de la app (descarga cifrada, verificada e instalación con PackageInstaller). */
object AppUpdater {
    @Volatile private var busy = false
    /** Resultado de la última búsqueda, visible en Ajustes → Actualizaciones. */
    val status = androidx.compose.runtime.mutableStateOf("")

    fun check(ctx: Context, manual: Boolean = false) {
        App.engine.requestPeerUpdates() // primero el PC (rápido y sin internet)
        if (manual) status.value = "Buscando…"
        Thread {
            try {
                val u = Updater.check()
                if (u.code > BuildConfig.VERSION_CODE) {
                    status.value = "Disponible: ${u.version}"
                    val first = App.engine.state.value.update == null
                    App.engine.setUpdate(u)
                    if (first) App.I.plat.notify("Syncro ${u.version} disponible", "Abre Ajustes → Actualizaciones para instalarla.")
                } else if (manual) {
                    status.value = "Servidor de Syncro: ya tienes la última versión"
                    Thread.sleep(1500)
                    if (App.engine.state.value.update == null) App.engine.toast("Ya tienes la última versión (${BuildConfig.VERSION_NAME})")
                }
            } catch (e: Exception) {
                val noRepo = e.message?.startsWith("404") == true
                status.value = (if (noRepo) "El servidor de actualizaciones de Syncro aún no está publicado (404). " else "Servidor de Syncro no disponible (${e.message?.take(60) ?: "sin conexión"}). ") +
                    if (App.engine.connectedIds().isEmpty()) "Conecta tu PC para actualizar desde él." else "Se consulta a tu PC."
                if (manual) {
                    Thread.sleep(1500) // dar tiempo a que responda el PC
                    if (App.engine.state.value.update == null)
                        App.engine.toast(if (App.engine.connectedIds().isEmpty()) (if (noRepo) "Sin servidor de actualizaciones: conecta tu PC (con Syncro.apk junto a Syncro.exe)" else "Sin conexión con el servidor ni con tu PC") else "Tu PC no tiene una versión más nueva (${BuildConfig.VERSION_NAME})")
                }
            }
        }.start()
    }

    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    fun install(ctx: Context, u: UpdateInfo) {
        if (busy) return
        if (u.from.isNotEmpty()) {
            // Desde el PC: llega como transferencia cifrada por la conexión de Syncro.
            if (!App.engine.requestUpdateFrom(u.from)) { App.engine.toast("${u.fromName} no está conectado"); return }
            App.engine.setUpdate(u, "Descargando desde ${u.fromName}…")
            return
        }
        busy = true
        Thread {
            try {
                val apk = Updater.downloadApk(u) { got, total ->
                    val pct = if (total > 0) got * 100 / total else 0
                    App.engine.setUpdate(u, "Descargando… $pct%")
                }
                commit(ctx, u, apk.size.toLong()) { it.write(apk) }
            } catch (e: Exception) {
                App.engine.setUpdate(u, null)
                App.engine.toast("No se pudo actualizar: ${e.message}")
            } finally { busy = false }
        }.start()
    }

    fun installFile(ctx: Context, f: java.io.File, u: UpdateInfo?) {
        Thread {
            try {
                commit(ctx, u, f.length()) { out -> f.inputStream().use { it.copyTo(out) } }
            } catch (e: Exception) {
                App.engine.setUpdate(u, null)
                App.engine.toast("No se pudo instalar: ${e.message}")
            }
        }.start()
    }

    private fun commit(ctx: Context, u: UpdateInfo?, size: Long, write: (java.io.OutputStream) -> Unit) {
        App.engine.setUpdate(u, "Instalando…")
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("syncro.apk", 0, size).use { write(it); s.fsync(it) }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val cb = PendingIntent.getBroadcast(ctx, 40, Intent(ctx, InstallReceiver::class.java), flags)
            s.commit(cb.intentSender)
        }
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val i = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS -> App.engine.setUpdate(null)
            else -> {
                val u = App.engine.state.value.update
                App.engine.setUpdate(u, null)
                App.engine.toast("Instalación cancelada: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""}")
            }
        }
    }
}
