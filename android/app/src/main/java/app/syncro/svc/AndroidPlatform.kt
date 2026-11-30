package app.syncro.svc

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.MediaStore
import android.provider.Settings
import android.webkit.MimeTypeMap
import app.syncro.App
import app.syncro.R
import app.syncro.core.DevStatus
import app.syncro.core.IncomingFile
import app.syncro.core.Platform
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.atomic.AtomicInteger

class AndroidPlatform(private val ctx: Context) : Platform {
    private val main = Handler(Looper.getMainLooper())
    private val nid = AtomicInteger(100)

    override val deviceName: String =
        Settings.Global.getString(ctx.contentResolver, "device_name")?.takeIf { it.isNotBlank() } ?: Build.MODEL

    override val model: String = buildString {
        append(Build.MANUFACTURER.replaceFirstChar { it.uppercase() }).append(' ').append(Build.MODEL)
        if (ctx.resources.configuration.smallestScreenWidthDp >= 600) append(" (Tablet)")
    }

    override fun status(): DevStatus {
        val bi = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = bi?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val sc = bi?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val plugged = (bi?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val st = StatFs(Environment.getDataDirectory().path)
        val am = ctx.getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val net = when {
            caps == null -> "none"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "lan"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "móvil"
            else -> "otra"
        }
        return DevStatus(
            bat = if (lvl >= 0 && sc > 0) lvl * 100 / sc else -1, chg = plugged,
            stFree = st.availableBytes, stTotal = st.totalBytes,
            ram = if (mi.totalMem > 0) (100 - mi.availMem * 100 / mi.totalMem).toInt() else -1, net = net,
            ts = localAddrs().firstOrNull { isTs(it) } ?: "",
            sx = PhoneControl.state(ctx),
        )
    }

    private fun isTs(ip: String): Boolean {
        val p = ip.split(".").mapNotNull { it.toIntOrNull() }
        return p.size == 4 && p[0] == 100 && p[1] in 64..127
    }

    override fun localAddrs(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>()
            .filter { !it.isLinkLocalAddress }.map { it.hostAddress!! }
            .sortedBy { if (isTs(it)) 1 else 0 }
    }.getOrDefault(emptyList())

    override fun setClipboard(text: String) {
        main.post {
            runCatching {
                ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Syncro", text))
            }
        }
    }

    // ---------- archivos ----------

    private fun mime(name: String) =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

    override fun createIncoming(name: String, rel: String, size: Long): IncomingFile? = runCatching {
        val clean = name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val sub = rel.replace('\\', '/').split('/').dropLast(1).filter { it.isNotBlank() && it != "." && it != ".." }
            .joinToString("/") { it.replace(Regex("[\\\\:*?\"<>|]"), "_") }
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, clean)
            put(MediaStore.MediaColumns.MIME_TYPE, mime(clean))
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Syncro" + if (sub.isNotEmpty()) "/$sub" else "")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)!!
        IncomingFile(ctx.contentResolver.openOutputStream(uri)!!.buffered(256 * 1024), uri.toString(), clean)
    }.getOrNull()

    override fun createIncomingPart(name: String, rel: String, size: Long, key: String): IncomingFile? = runCatching {
        val dir = java.io.File(ctx.filesDir, "partial").apply { mkdirs() }
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 7L * 86400_000 }?.forEach { it.delete() }
        val part = java.io.File(dir, key.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".part")
        val off = if (part.exists() && part.length() < size) part.length() else { part.delete(); 0L }
        IncomingFile(java.io.FileOutputStream(part, true).buffered(256 * 1024), "", name.replace(Regex("[\\\\/:*?\"<>|]"), "_"), part, off, rel, size)
    }.getOrNull()

    override fun fileReceived(f: IncomingFile, from: String, open: Boolean, ok: Boolean) {
        if (f.partial != null) {
            // Archivo reanudable: al terminar bien se copia a Descargas/Syncro; si falla se descarta.
            if (!ok) { f.partial.delete(); notify("Error al recibir", f.displayName); return }
            // La copia a Descargas se hace fuera del hilo de red para no bloquear la conexión con archivos grandes.
            Thread {
                val dst = createIncoming(f.displayName, f.rel, f.size) ?: run { notify("Error al recibir", f.displayName); return@Thread }
                val copied = runCatching { f.partial.inputStream().use { i -> dst.out.use { o -> i.copyTo(o, 256 * 1024) } } }.isSuccess
                f.partial.delete()
                fileReceived(dst, from, open, copied)
            }.start()
            return
        }
        val uri = Uri.parse(f.uri)
        if (!ok) { runCatching { ctx.contentResolver.delete(uri, null, null) }; if (!f.quiet) notify("Error al recibir", f.displayName); return }
        runCatching { ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) }
        if (f.quiet) return // foto que pediste tú: se guarda sin notificación
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime(f.displayName))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        if (open && App.engine.settings.autoOpen) runCatching { ctx.startActivity(view) }
        post(if (open) "Continuar desde $from" else "Archivo de $from", f.displayName, view)
    }

    override fun openUrl(url: String, from: String) {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (App.engine.settings.autoOpen) runCatching { ctx.startActivity(i) }
        post("Continuar desde $from", url, i)
    }

    // ---------- control ----------

    override fun inject(m: JSONObject) { SyncroAccess.instance?.inject(m) }
    override fun canBeControlled() = SyncroAccess.instance != null

    override fun remotePhoto(front: Boolean, peerId: String, count: Int, opts: String) { PhotoService.start(ctx, peerId, front, count, opts) }
    override fun remoteVideo(front: Boolean, secs: Int, peerId: String) { VideoService.start(ctx, peerId, front, secs) }
    override fun camera(on: Boolean, peerId: String) { if (on) CamService.start(ctx, peerId) else CamService.stop(ctx) }
    override fun rpc(op: String, a: JSONObject): Any? = AndroidRpc.call(ctx, op, a)
    override fun wifiName(): String = runCatching {
        @Suppress("DEPRECATION") val w = ctx.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java).connectionInfo?.ssid ?: ""
        w.trim('"').takeIf { it != "<unknown ssid>" } ?: ""
    }.getOrDefault("")

    override fun startScreenShare(peerId: String, maxW: Int, q: Int, fps: Int, codec: String) {
        val sv = App.engine.state.value.x.saver // ahorro de batería: menos resolución, calidad y cuadros
        CaptureService.pending = if (sv) CaptureService.Params(peerId, minOf(maxW, 1280), minOf(q, 55), minOf(fps, 10), codec) else CaptureService.Params(peerId, maxW, q, fps, codec)
        val i = Intent(ctx, CaptureConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        runCatching { ctx.startActivity(i) }
        post("Compartir pantalla", "Toca para permitir que el otro equipo vea esta pantalla", i, id = 9)
    }

    override fun stopScreenShare() { CaptureService.stop(ctx); cancel(9) }
    override fun kvmEnter(peerId: String, edge: String, y: Double) { main.post { SyncroAccess.instance?.kvmEnter(edge, y) } }
    override fun kvmLeave() { main.post { SyncroAccess.instance?.kvmLeave() } }

    override fun notify(title: String, text: String) = post(title, text, Intent(ctx, app.syncro.ui.MainActivity::class.java))

    fun postIntent(title: String, text: String, intent: Intent) = post(title, text, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    fun cancel(id: Int) = ctx.getSystemService(NotificationManager::class.java).cancel(id)

    private fun post(title: String, text: String, intent: Intent, id: Int = nid.incrementAndGet()) {
        val pi = PendingIntent.getActivity(ctx, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(ctx, App.CH_EVENTS).setSmallIcon(R.drawable.ic_stat).setContentTitle(title).setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(pi).setAutoCancel(true).build()
        runCatching { ctx.getSystemService(NotificationManager::class.java).notify(id, n) }
    }

    override fun log(msg: String) { android.util.Log.d("Syncro", msg) }

    override val appVersion: String get() = app.syncro.BuildConfig.VERSION_NAME
    override fun setClipboardImage(data: ByteArray, mime: String) = ClipUtil.setImage(ctx, data, mime)
    override fun notifAction(key: String, i: Int, text: String) { main.post { NotifListener.instance?.act(key, i, text) } }
    override fun notifDismiss(key: String) { main.post { NotifListener.instance?.dismiss(key) } }
    override fun command(c: String, arg: String): String = PhoneControl.command(ctx, c, arg)
    override fun listApps(): org.json.JSONArray = PhoneControl.listApps(ctx)
    override val appCode: Int get() = app.syncro.BuildConfig.VERSION_CODE
    override fun createUpdateFile(size: Long): IncomingFile? = runCatching {
        val f = java.io.File(ctx.cacheDir, "update.apk")
        IncomingFile(f.outputStream().buffered(256 * 1024), f.absolutePath, "Syncro.apk")
    }.getOrNull()
    override fun updateReceived(f: IncomingFile, ok: Boolean) {
        val u = App.engine.state.value.update
        if (!ok) { App.engine.setUpdate(u, null); App.engine.toast("La descarga desde el PC falló"); return }
        AppUpdater.installFile(ctx, java.io.File(f.uri), u)
    }
}
