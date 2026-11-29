package app.syncro.svc

import android.app.Activity
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.service.quicksettings.TileService
import android.view.WindowManager
import android.widget.RemoteViews
import android.widget.Toast
import app.syncro.App
import app.syncro.R
import app.syncro.ui.MainActivity
import app.syncro.ui.ThemeStore
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap

// ---------- Notificaciones del teléfono → PC ----------

class NotifListener : NotificationListenerService() {
    private val last = ConcurrentHashMap<String, String>()

    override fun onListenerConnected() { instance = this; PhoneControl.startMediaWatch(this) }
    override fun onListenerDisconnected() { if (instance === this) instance = null }

    /** Ejecuta la acción i (con texto si es “Responder”) de una notificación activa. */
    fun act(key: String, i: Int, text: String) {
        val sbn = runCatching { activeNotifications.firstOrNull { it.key == key } }.getOrNull() ?: return
        val a = sbn.notification.actions?.getOrNull(i) ?: return
        val ri = a.remoteInputs?.firstOrNull()
        runCatching {
            if (ri != null && text.isNotEmpty()) {
                val fill = Intent()
                android.app.RemoteInput.addResultsToIntent(a.remoteInputs, fill, Bundle().apply { putCharSequence(ri.resultKey, text) })
                a.actionIntent.send(this, 0, fill)
            } else a.actionIntent.send()
        }
    }

    fun dismiss(key: String) { runCatching { cancelNotification(key) } }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        if (sbn.packageName == packageName || sbn.isOngoing) return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: ""
        if (title.isBlank() && text.isBlank()) return
        val sig = "$title|$text"
        if (last[sbn.key] == sig) return
        last[sbn.key] = sig
        val app = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrDefault(sbn.packageName)
        // Filtros: apps silenciadas y horario silencioso (no se envían al otro equipo).
        if (app in App.engine.ext.d.mutedApps || sbn.packageName in App.engine.ext.d.mutedApps || App.engine.isQuietNow()) return
        val acts = org.json.JSONArray()
        n.actions?.forEachIndexed { i, a ->
            if (a?.title != null && acts.length() < 3) acts.put(org.json.JSONObject().put("i", i).put("t", a.title.toString()).put("r", !a.remoteInputs.isNullOrEmpty()))
        }
        App.engine.postNotif(sbn.key, app, title, text.take(500), acts)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (last.remove(sbn.key) != null) App.engine.removeNotif(sbn.key)
    }

    companion object { @Volatile var instance: NotifListener? = null }
}

// ---------- Lectura del portapapeles (Android 10+ exige tener el foco) ----------

class ClipReadActivity : Activity() {
    private var done = false
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        Handler(Looper.getMainLooper()).postDelayed({ finishQuiet() }, 1500)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || done) return
        done = true
        if (ClipUtil.readAndSend(this) && intent.getBooleanExtra("manual", false)) Toast.makeText(this, "Portapapeles enviado", Toast.LENGTH_SHORT).show()
        finishQuiet()
    }

    private fun finishQuiet() {
        if (isFinishing) return
        finish()
        if (Build.VERSION.SDK_INT >= 34) overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        else @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }

    companion object {
        fun launch(ctx: Context, manual: Boolean = false) {
            runCatching {
                ctx.startActivity(Intent(ctx, ClipReadActivity::class.java).putExtra("manual", manual)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
            }
        }
    }
}

class ClipTile : TileService() {
    override fun onClick() {
        val i = Intent(this, ClipReadActivity::class.java).putExtra("manual", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 7, i, PendingIntent.FLAG_IMMUTABLE))
        } else @Suppress("DEPRECATION") startActivityAndCollapse(i)
    }
}

// ---------- Compartir pantalla (MediaProjection) ----------

class CaptureConsentActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val mpm = getSystemService(MediaProjectionManager::class.java)
        @Suppress("DEPRECATION")
        // Android 14+: forzar “Pantalla completa” (con “una sola app” el control no coincide con la pantalla real).
        val intent = if (Build.VERSION.SDK_INT >= 34) mpm.createScreenCaptureIntent(android.media.projection.MediaProjectionConfig.createConfigForDefaultDisplay())
            else mpm.createScreenCaptureIntent()
        startActivityForResult(intent, 1)
    }

    @Deprecated("API clásica, suficiente aquí")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == RESULT_OK && data != null) {
            startForegroundService(Intent(this, CaptureService::class.java).putExtra("code", resultCode).putExtra("data", data))
        } else {
            App.engine.stopSharing()
        }
        App.I.plat.cancel(9)
        finish()
    }
}

class CaptureService : Service() {
    data class Params(val peer: String, val maxW: Int, val q: Int, val fps: Int, val codec: String = "jpeg")

    private var mp: MediaProjection? = null
    private var vd: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    @Volatile private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val p = pending ?: run { stopSelf(); return START_NOT_STICKY }
        val stopPi = PendingIntent.getBroadcast(this, 3, Intent(this, ActionReceiver::class.java).setAction("app.syncro.STOP_SHARE"), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, App.CH_SHARE).setSmallIcon(R.drawable.ic_stat).setContentTitle("Compartiendo pantalla")
            .setContentText("Otro equipo está viendo esta pantalla").setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Detener", stopPi).build()).build()
        startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        val code = intent?.getIntExtra("code", 0) ?: 0
        @Suppress("DEPRECATION") val data: Intent = intent?.getParcelableExtra("data") ?: run { stopSelf(); return START_NOT_STICKY }
        val mpm = getSystemService(MediaProjectionManager::class.java)
        mp = mpm.getMediaProjection(code, data)
        thread = HandlerThread("capture").apply { start() }
        val h = Handler(thread!!.looper)
        mp!!.registerCallback(object : MediaProjection.Callback() { override fun onStop() { App.engine.stopSharing() } }, h)
        running = true
        h.post { loop(p, h) }
        return START_NOT_STICKY
    }

    private fun setup(p: Params): Triple<Int, Int, Pair<Int, Int>> {
        val b = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        val rw = b.width(); val rh = b.height()
        val scale = minOf(1f, p.maxW.toFloat() / maxOf(rw, rh).coerceAtLeast(1))
        val w = (rw * scale).toInt() / 2 * 2; val h = (rh * scale).toInt() / 2 * 2
        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        val dpi = resources.displayMetrics.densityDpi
        if (vd == null) {
            vd = mp!!.createVirtualDisplay("syncro", w, h, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null)
        } else { vd!!.resize(w, h, dpi); vd!!.surface = r.surface }
        reader?.close(); reader = r
        App.engine.sendScreenInfo(p.peer, rw, rh)
        return Triple(w, h, rw to rh)
    }

    private var enc: android.media.MediaCodec? = null
    private var encThread: Thread? = null

    /** H.264 por hardware (mucho menos ancho de banda). Devuelve false si el equipo no lo soporta → se usa JPEG. */
    private fun startH264(p: Params): Boolean = runCatching {
        val bounds = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        val rw = bounds.width(); val rh = bounds.height()
        val scale = minOf(1f, p.maxW.toFloat() / maxOf(rw, rh).coerceAtLeast(1))
        val w = (rw * scale).toInt() / 16 * 16; val h = (rh * scale).toInt() / 16 * 16
        require(w >= 160 && h >= 160)
        val fmt = android.media.MediaFormat.createVideoFormat(android.media.MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(android.media.MediaFormat.KEY_COLOR_FORMAT, android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(android.media.MediaFormat.KEY_BIT_RATE, (w * h * 3).coerceIn(1_500_000, 8_000_000))
            setInteger(android.media.MediaFormat.KEY_FRAME_RATE, p.fps.coerceIn(10, 30))
            setInteger(android.media.MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            setInteger(android.media.MediaFormat.KEY_PROFILE, android.media.MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
            setInteger(android.media.MediaFormat.KEY_LEVEL, android.media.MediaCodecInfo.CodecProfileLevel.AVCLevel42)
            setLong(android.media.MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 150_000)
            if (Build.VERSION.SDK_INT >= 23) setInteger(android.media.MediaFormat.KEY_PRIORITY, 0)
        }
        val c = android.media.MediaCodec.createEncoderByType(android.media.MediaFormat.MIMETYPE_VIDEO_AVC)
        c.configure(fmt, null, null, android.media.MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surf = c.createInputSurface()
        c.start(); enc = c
        vd = mp!!.createVirtualDisplay("syncro", w, h, resources.displayMetrics.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surf, null, null)
        App.engine.sendScreenInfo(p.peer, rw, rh)
        encThread = Thread {
            val info = android.media.MediaCodec.BufferInfo(); var cfg: ByteArray? = null
            val sizeNow = rw to rh
            var lastCheck = 0L
            while (running) {
                val i = runCatching { c.dequeueOutputBuffer(info, 100_000) }.getOrDefault(-1)
                if (i >= 0) {
                    val buf = c.getOutputBuffer(i)
                    if (buf != null && info.size > 0) {
                        val data = ByteArray(info.size); buf.position(info.offset); buf.get(data)
                        if (info.flags and android.media.MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) cfg = data
                        else {
                            val key = info.flags and android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                            val ok = App.engine.sendVideo(p.peer, key, if (key && cfg != null) cfg!! + data else data)
                            if (!ok) { App.engine.stopSharing(); break }
                        }
                    }
                    c.releaseOutputBuffer(i, false)
                }
                val t = System.currentTimeMillis()
                if (t - lastCheck > 2000) { lastCheck = t
                    val b = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
                    if (b.width() to b.height() != sizeNow) { // giro de pantalla: reiniciar la captura con el nuevo tamaño
                        Handler(thread!!.looper).post { runCatching { vd?.release(); vd = null; enc?.stop(); enc?.release(); enc = null }; if (!startH264(p)) loop(p, Handler(thread!!.looper)) }
                        break }
                    runCatching { c.setParameters(android.os.Bundle().apply { putInt(android.media.MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }) }.takeIf { false }
                }
            }
        }.also { it.isDaemon = true; it.start() }
        true
    }.onFailure { runCatching { enc?.release() }; enc = null; runCatching { vd?.release() }; vd = null }.getOrDefault(false)

    private fun loop(p: Params, h: Handler) {
        if (p.codec == "h264" && enc == null && startH264(p)) return
        var (w, hh, real) = setup(p)
        val out = ByteArrayOutputStream(256 * 1024)
        var bmp: Bitmap? = null
        val frameMs = 1000L / p.fps.coerceIn(1, 30)
        var lastCheck = 0L
        val tick = object : Runnable {
            override fun run() {
                if (!running) return
                val t0 = System.currentTimeMillis()
                // Rotación: reconfigurar si cambió el tamaño de pantalla.
                if (t0 - lastCheck > 1000) {
                    lastCheck = t0
                    val b = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
                    if (b.width() != real.first || b.height() != real.second) { val s = setup(p); w = s.first; hh = s.second; real = s.third; bmp = null }
                }
                val img = runCatching { reader?.acquireLatestImage() }.getOrNull()
                if (img != null) {
                    try {
                        val plane = img.planes[0]
                        val rowPx = plane.rowStride / plane.pixelStride
                        if (bmp == null || bmp!!.width != rowPx || bmp!!.height != hh) bmp = Bitmap.createBitmap(rowPx, hh, Bitmap.Config.ARGB_8888)
                        bmp!!.copyPixelsFromBuffer(plane.buffer)
                        val crop = if (rowPx != w) Bitmap.createBitmap(bmp!!, 0, 0, w, hh) else bmp!!
                        out.reset()
                        crop.compress(Bitmap.CompressFormat.JPEG, p.q.coerceIn(20, 95), out)
                        if (!App.engine.sendScreen(p.peer, out.toByteArray())) { App.engine.stopSharing(); return }
                    } finally { img.close() }
                }
                h.postDelayed(this, (frameMs - (System.currentTimeMillis() - t0)).coerceAtLeast(5))
            }
        }
        h.post(tick)
    }

    override fun onDestroy() {
        running = false
        runCatching { enc?.stop(); enc?.release() }; enc = null
        runCatching { vd?.release() }; runCatching { reader?.close() }; runCatching { mp?.stop() }
        thread?.quitSafely()
        super.onDestroy()
    }

    companion object {
        @Volatile var pending: Params? = null
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, CaptureService::class.java)) }
    }
}

// ---------- Widget de pantalla de inicio ----------

class SyncroWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) { render(ctx, m, ids) }

    companion object {
        private var lastRefresh = 0L
        fun refresh(ctx: Context) {
            val now = System.currentTimeMillis()
            if (now - lastRefresh < 1500) return
            lastRefresh = now
            val m = AppWidgetManager.getInstance(ctx)
            val ids = m.getAppWidgetIds(ComponentName(ctx, SyncroWidget::class.java))
            if (ids.isNotEmpty()) render(ctx, m, ids)
        }

        private fun fmt(b: Long): String = when {
            b >= 1L shl 30 -> "%.0f GB".format(b / (1L shl 30).toDouble())
            b >= 1L shl 20 -> "%.0f MB".format(b / (1L shl 20).toDouble())
            else -> "$b B"
        }

        fun render(ctx: Context, m: AppWidgetManager, ids: IntArray) {
            val st = App.engine.state.value
            val t = ThemeStore.colors()
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            val lines = listOf(R.id.d1, R.id.d2, R.id.d3)
            val devs = st.devices.take(3)
            lines.forEachIndexed { i, id ->
                val d = devs.getOrNull(i)
                v.setTextViewText(id, if (d == null) (if (i == 0) "Sin equipos vinculados" else "") else buildString {
                    append(if (d.online) "● " else "○ "); append(d.name)
                    d.status?.takeIf { d.online }?.let { s ->
                        if (s.bat >= 0) append(" · ${s.bat}%${if (s.chg) "⚡" else ""}")
                        if (s.stTotal > 0) append(" · ${fmt(s.stFree)} libres")
                    }
                })
                v.setTextColor(id, t.text)
            }
            v.setTextViewText(R.id.count, "${st.devices.count { it.online }}/${st.devices.size} en línea")
            v.setTextColor(R.id.title, t.text); v.setTextColor(R.id.count, t.muted)
            v.setTextColor(R.id.bClip, t.onAccent); v.setTextColor(R.id.bOpen, t.text)
            if (Build.VERSION.SDK_INT >= 31) {
                v.setColorStateList(R.id.root, "setBackgroundTintList", ColorStateList.valueOf(t.surface))
                v.setColorStateList(R.id.bClip, "setBackgroundTintList", ColorStateList.valueOf(t.accent))
                v.setColorStateList(R.id.bOpen, "setBackgroundTintList", ColorStateList.valueOf(t.surface2))
            }
            val open = PendingIntent.getActivity(ctx, 20, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val clip = PendingIntent.getActivity(ctx, 21, Intent(ctx, ClipReadActivity::class.java).putExtra("manual", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
            v.setOnClickPendingIntent(R.id.root, open); v.setOnClickPendingIntent(R.id.bOpen, open); v.setOnClickPendingIntent(R.id.bClip, clip)
            m.updateAppWidget(ids, v)
        }
    }
}


/** Widget de favoritos: hasta 6 «Mis botones» marcados como favoritos, con un toque desde la pantalla de inicio. */
class SyncroFavWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) { render(ctx, m, ids) }

    override fun onReceive(ctx: Context, i: Intent) {
        if (i.action == ACTION_RUN) { i.getStringExtra("id")?.let { App.engine.runFavorite(it) }; return }
        super.onReceive(ctx, i)
    }

    companion object {
        const val ACTION_RUN = "app.syncro.FAV_RUN"
        private val CELLS = listOf(R.id.f1, R.id.f2, R.id.f3, R.id.f4, R.id.f5, R.id.f6)

        fun refresh(ctx: Context) {
            val m = AppWidgetManager.getInstance(ctx)
            val ids = m.getAppWidgetIds(ComponentName(ctx, SyncroFavWidget::class.java))
            if (ids.isNotEmpty()) render(ctx, m, ids)
        }

        fun render(ctx: Context, m: AppWidgetManager, ids: IntArray) {
            val x = App.engine.ext.d
            val t = ThemeStore.colors()
            val favs = x.favs.mapNotNull { id -> x.buttons.firstOrNull { it.id == id } }
            val v = RemoteViews(ctx.packageName, R.layout.widget_favs)
            v.setTextColor(R.id.title, t.text)
            if (Build.VERSION.SDK_INT >= 31) v.setColorStateList(R.id.root, "setBackgroundTintList", ColorStateList.valueOf(t.surface))
            v.setTextViewText(R.id.title, if (favs.isEmpty()) "Syncro · sin favoritos (Rutinas → Mis botones)" else "Syncro · Favoritos")
            CELLS.forEachIndexed { i, id ->
                val b = favs.getOrNull(i)
                if (b == null) { v.setViewVisibility(id, android.view.View.INVISIBLE); return@forEachIndexed }
                v.setViewVisibility(id, android.view.View.VISIBLE)
                v.setTextViewText(id, "${b.icon}\n${b.label}"); v.setTextColor(id, t.text)
                val pi = PendingIntent.getBroadcast(ctx, 100 + i, Intent(ctx, SyncroFavWidget::class.java).setAction(ACTION_RUN).putExtra("id", b.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                v.setOnClickPendingIntent(id, pi)
            }
            m.updateAppWidget(ids, v)
        }
    }
}
