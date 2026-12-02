package app.syncro.svc

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.view.KeyEvent
import app.syncro.App
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Base64

/** Funciones del teléfono que se pueden accionar desde otro equipo. */
object PhoneControl {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var torchOn = false
    private var torchCb: CameraManager.TorchCallback? = null

    /**
     * Ejecuta una función y devuelve "" si salió bien o el motivo si no:
     * accesibilidad, fondo (Android no deja abrir pantallas), brillo, linterna, app, multimedia, fallo.
     */
    fun command(ctx: Context, c: String, arg: String): String {
        val am = ctx.getSystemService(AudioManager::class.java)
        return try {
            when (c) {
                "ring" -> { Ringer.start(ctx); "" }
                "ring_stop" -> { Ringer.stop(ctx); "" }
                // Sonido
                "vol_up" -> { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI); "" }
                "vol_down" -> { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI); "" }
                "mute" -> { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI); "" }
                "ringer" -> {
                    am.ringerMode = if (am.ringerMode == AudioManager.RINGER_MODE_NORMAL) AudioManager.RINGER_MODE_VIBRATE else AudioManager.RINGER_MODE_NORMAL
                    ""
                }
                "dnd" -> {
                    val l = NotifListener.instance ?: return "notificaciones"
                    val now = l.currentInterruptionFilter
                    l.requestInterruptionFilter(if (now == NotificationListenerService.INTERRUPTION_FILTER_ALL) NotificationListenerService.INTERRUPTION_FILTER_PRIORITY else NotificationListenerService.INTERRUPTION_FILTER_ALL)
                    ""
                }
                // Multimedia
                "play", "pause", "next", "prev", "play_only" -> media(ctx, c)
                // Sistema
                "torch" -> torch(ctx)
                "lock", "home", "back", "recents", "notifications", "quick", "power", "screenshot", "split" -> global(c)
                "wifi" -> open(ctx, Intent(Settings.Panel.ACTION_WIFI))
                "internet" -> open(ctx, Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY))
                "bluetooth" -> open(ctx, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                "volume_panel" -> open(ctx, Intent(Settings.Panel.ACTION_VOLUME))
                "settings" -> open(ctx, Intent(Settings.ACTION_SETTINGS))
                "camera" -> open(ctx, Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
                "brightness_up", "brightness_down" -> brightness(ctx, c == "brightness_up")
                // v2.11
                "vol_max" -> { am.setStreamVolume(AudioManager.STREAM_MUSIC, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC), AudioManager.FLAG_SHOW_UI); "" }
                "ringer_silent", "ringer_normal" -> {
                    val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
                    if (c == "ringer_silent" && !nm.isNotificationPolicyAccessGranted) { am.ringerMode = AudioManager.RINGER_MODE_VIBRATE; "" }
                    else { am.ringerMode = if (c == "ringer_silent") AudioManager.RINGER_MODE_SILENT else AudioManager.RINGER_MODE_NORMAL; "" }
                }
                "vibrate" -> {
                    val v = ctx.getSystemService(android.os.VibratorManager::class.java).defaultVibrator
                    v.vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 600, 300, 600, 300, 600), -1)); ""
                }
                "wake_screen" -> {
                    @Suppress("DEPRECATION")
                    val wl = ctx.getSystemService(android.os.PowerManager::class.java).newWakeLock(
                        android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP, "syncro:wake")
                    wl.acquire(5_000); ""
                }
                "rotate" -> {
                    if (!Settings.System.canWrite(ctx)) "brillo" else {
                        val cur = Settings.System.getInt(ctx.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0)
                        Settings.System.putInt(ctx.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (cur == 1) 0 else 1); ""
                    }
                }
                "location" -> open(ctx, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                "locate" -> locate(ctx)
                "airplane" -> open(ctx, Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS))
                "nfc" -> open(ctx, Intent(Settings.ACTION_NFC_SETTINGS))
                "hotspot" -> open(ctx, Intent(Settings.ACTION_WIRELESS_SETTINGS))
                "battery_saver" -> open(ctx, Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
                "display_settings" -> open(ctx, Intent(Settings.ACTION_DISPLAY_SETTINGS))
                "sound_settings" -> open(ctx, Intent(Settings.ACTION_SOUND_SETTINGS))
                "assistant" -> open(ctx, Intent(Intent.ACTION_VOICE_COMMAND))
                "dialer" -> open(ctx, Intent(Intent.ACTION_DIAL))
                "alarms" -> open(ctx, Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS))
                "timer" -> open(ctx, Intent(android.provider.AlarmClock.ACTION_SET_TIMER)
                    .putExtra(android.provider.AlarmClock.EXTRA_LENGTH, arg.toIntOrNull()?.coerceIn(1, 86_400) ?: 300)
                    .putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, "Syncro").putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true))
                "open_app" -> ctx.packageManager.getLaunchIntentForPackage(arg)?.let { open(ctx, it) } ?: "app"
                "open_app_name" -> {
                    val pm = ctx.packageManager
                    val ri = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                        .firstOrNull { it.loadLabel(pm).toString().contains(arg, true) } ?: return "app:$arg"
                    pm.getLaunchIntentForPackage(ri.activityInfo.packageName)?.let { open(ctx, it) } ?: "app:$arg"
                }
                // Arreglos: abren el ajuste y dejan una notificación (por si Android bloquea la apertura).
                "open_access" -> fix(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), "Activa la accesibilidad de Syncro", "Toca aquí y enciende “Syncro: control y portapapeles”.")
                "fix_overlay" -> fix(ctx, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${ctx.packageName}")),
                    "Permite “Mostrar sobre otras apps”", "Así Syncro puede abrir Wi‑Fi, Bluetooth, apps y ajustes cuando lo pidas desde otro equipo.")
                "fix_notif" -> fix(ctx, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS), "Activa el acceso a notificaciones", "Necesario para multimedia y No molestar.")
                "fix_brightness" -> fix(ctx, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:${ctx.packageName}")),
                    "Permite “Modificar ajustes del sistema”", "Así Syncro puede subir y bajar el brillo desde otro equipo.")
                // v2.18: control remoto de apps (cuáles pueden abrirse y su uso diario)
                "apps_lock" -> {
                    val pkg = arg.substringBefore("|"); val on = arg.substringAfter("|", "0") == "1"
                    if (on && AppGuard.protectedPkg(ctx, pkg)) "fallo" else { AppGuard.setLocked(ctx, pkg, on); "" }
                }
                "apps_limit" -> {
                    val pkg = arg.substringBefore("|"); val min = arg.substringAfter("|", "0").toIntOrNull() ?: 0
                    AppGuard.setLimit(ctx, pkg, if (min > 0) min else null); ""
                }
                // v2.18: ~20 ajustes/acciones más del teléfono/tablet
                "storage_settings" -> open(ctx, Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
                "date_settings" -> open(ctx, Intent(Settings.ACTION_DATE_SETTINGS))
                "developer_settings" -> open(ctx, Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                "security_settings" -> open(ctx, Intent(Settings.ACTION_SECURITY_SETTINGS))
                "privacy_settings" -> open(ctx, Intent(if (android.os.Build.VERSION.SDK_INT >= 31) "android.settings.PRIVACY_SETTINGS" else Settings.ACTION_SETTINGS))
                "vpn_settings" -> open(ctx, Intent(Settings.ACTION_VPN_SETTINGS))
                "print_settings" -> open(ctx, Intent(Settings.ACTION_PRINT_SETTINGS))
                "sync_settings" -> open(ctx, Intent(Settings.ACTION_SYNC_SETTINGS))
                "input_settings" -> open(ctx, Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                "battery_usage" -> open(ctx, Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
                "wallpaper" -> open(ctx, Intent(Intent.ACTION_SET_WALLPAPER))
                "add_account" -> open(ctx, Intent(Settings.ACTION_ADD_ACCOUNT))
                "mobile_network" -> open(ctx, Intent(Settings.ACTION_DATA_ROAMING_SETTINGS))
                "manage_apps" -> open(ctx, Intent(Settings.ACTION_APPLICATION_SETTINGS))
                "usage_access" -> open(ctx, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                "language_settings" -> open(ctx, Intent(Settings.ACTION_LOCALE_SETTINGS))
                "battery_optimization" -> open(ctx, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                "screen_timeout_30s", "screen_timeout_1m", "screen_timeout_5m" -> {
                    if (!Settings.System.canWrite(ctx)) "brillo" else {
                        val ms = when (c) { "screen_timeout_30s" -> 30_000; "screen_timeout_1m" -> 60_000; else -> 300_000 }
                        Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, ms); ""
                    }
                }
                "dnd_on", "dnd_off" -> {
                    val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
                    if (!nm.isNotificationPolicyAccessGranted) "dnd_permiso" else {
                        nm.setInterruptionFilter(if (c == "dnd_on") android.app.NotificationManager.INTERRUPTION_FILTER_NONE else android.app.NotificationManager.INTERRUPTION_FILTER_ALL); ""
                    }
                }
                else -> ""
            }
        } catch (e: Exception) {
            "fallo"
        }
    }

    // ---------- ubicación (para «Encontrar mis equipos») ----------
    @Volatile private var lastLat: Double? = null
    @Volatile private var lastLon: Double? = null
    @Volatile private var lastAcc: Float = 0f
    @Volatile private var lastLocTs: Long = 0

    /** Pide una posición fresca (GPS o red) con tiempo límite; actualiza lastLat/lastLon y reenvía el estado. */
    private fun locate(ctx: Context): String {
        if (ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
            ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            return "ubicacion"
        val lm = ctx.getSystemService(android.location.LocationManager::class.java) ?: return "ubicacion"
        val providers = listOf(android.location.LocationManager.GPS_PROVIDER, android.location.LocationManager.NETWORK_PROVIDER, android.location.LocationManager.PASSIVE_PROVIDER)
            .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        if (providers.isEmpty()) return "ubicacion_apagada"
        val latch = java.util.concurrent.CountDownLatch(1)
        var got: android.location.Location? = null
        val cb = object : android.location.LocationListener {
            override fun onLocationChanged(l: android.location.Location) { got = l; latch.countDown() }
        }
        runCatching {
            // última posición conocida como respaldo inmediato
            providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }?.let { got = it }
            providers.forEach { lm.requestLocationUpdates(it, 0L, 0f, cb, main.looper) }
        }
        latch.await(8, java.util.concurrent.TimeUnit.SECONDS)
        runCatching { lm.removeUpdates(cb) }
        val l = got ?: return "ubicacion_sin_señal"
        lastLat = l.latitude; lastLon = l.longitude; lastAcc = l.accuracy; lastLocTs = System.currentTimeMillis()
        runCatching { app.syncro.App.engine.broadcastStatus() }
        return ""
    }

    private fun fix(ctx: Context, i: Intent, title: String, text: String): String {
        open(ctx, Intent(i))
        App.I.plat.postIntent(title, text, i)
        return ""
    }

    /** ¿Puede Syncro abrir pantallas estando en segundo plano? */
    fun canOpenScreens(ctx: Context) = Settings.canDrawOverlays(ctx)

    private fun open(ctx: Context, i: Intent): String {
        // Se lanza desde el servicio de accesibilidad si está activo (Android lo permite en segundo plano).
        val from: Context = SyncroAccess.instance ?: ctx
        from.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
        // Algunos fabricantes (Xiaomi, Oppo…) bloquean en silencio sin el permiso de superposición.
        return if (canOpenScreens(ctx)) "" else "aviso:fondo"
    }

    private fun global(c: String): String {
        val a = SyncroAccess.instance ?: return "accesibilidad"
        val ok = a.performGlobalAction(when (c) {
            "lock" -> AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN; "home" -> AccessibilityService.GLOBAL_ACTION_HOME
            "back" -> AccessibilityService.GLOBAL_ACTION_BACK; "recents" -> AccessibilityService.GLOBAL_ACTION_RECENTS
            "notifications" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS; "quick" -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
            "power" -> AccessibilityService.GLOBAL_ACTION_POWER_DIALOG; "screenshot" -> AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT
            else -> AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN
        })
        return if (ok) "" else "fallo"
    }

    private fun brightness(ctx: Context, up: Boolean): String {
        if (!Settings.System.canWrite(ctx)) return "brillo"
        val cr = ctx.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        val v = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, (v + if (up) 40 else -40).coerceIn(5, 255))
        return ""
    }

    private fun initTorch(ctx: Context) {
        if (torchCb != null) return
        val cm = ctx.getSystemService(CameraManager::class.java)
        torchCb = object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(id: String, enabled: Boolean) {
                if (torchOn != enabled) { torchOn = enabled; runCatching { app.syncro.App.engine.broadcastStatus() } }
            }
        }
        cm.registerTorchCallback(torchCb!!, main)
    }

    /** Estado actual de las funciones que se pueden accionar (se envía junto al estado del equipo). */
    fun state(ctx: Context): JSONObject {
        runCatching { initTorch(ctx) }
        val o = JSONObject()
        runCatching {
            val am = ctx.getSystemService(AudioManager::class.java)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            o.put("vol", am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max)
            o.put("muted", am.isStreamMute(AudioManager.STREAM_MUSIC))
            o.put("ring", when (am.ringerMode) { AudioManager.RINGER_MODE_SILENT -> 0; AudioManager.RINGER_MODE_VIBRATE -> 1; else -> 2 })
        }
        runCatching { o.put("bri", Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) * 100 / 255) }
        runCatching { if (torchCb != null) o.put("torch", torchOn) }
        runCatching { @Suppress("DEPRECATION") o.put("wifi", ctx.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java).isWifiEnabled) }
        runCatching { o.put("bt", android.bluetooth.BluetoothAdapter.getDefaultAdapter()?.isEnabled ?: false) }
        runCatching { NotifListener.instance?.let { o.put("dnd", it.currentInterruptionFilter != NotificationListenerService.INTERRUPTION_FILTER_ALL) } }
        runCatching { o.put("screen", ctx.getSystemService(android.os.PowerManager::class.java).isInteractive) }
        runCatching { o.put("locked", ctx.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked) }
        runCatching { controller(ctx)?.playbackState?.state?.let { o.put("play", it == PlaybackState.STATE_PLAYING) } }
        if (lastLat != null && lastLon != null) { o.put("lat", lastLat); o.put("lon", lastLon); o.put("acc", lastAcc); o.put("locTs", lastLocTs) }
        return o
    }

    private fun torch(ctx: Context): String {
        val cm = ctx.getSystemService(CameraManager::class.java)
        initTorch(ctx)
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } ?: return "linterna"
        return if (runCatching { cm.setTorchMode(id, !torchOn) }.isSuccess) "" else "linterna"
    }

    // ---------- multimedia (cualquier app: Spotify, YouTube, etc.) ----------

    private fun controller(ctx: Context): MediaController? = runCatching {
        val msm = ctx.getSystemService(MediaSessionManager::class.java)
        val cs = msm.getActiveSessions(ComponentName(ctx, NotifListener::class.java))
        cs.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: cs.firstOrNull()
    }.getOrNull()

    private fun media(ctx: Context, c: String): String {
        val mc = controller(ctx)
        if (mc != null) {
            val tc = mc.transportControls
            when (c) {
                "play" -> if (mc.playbackState?.state == PlaybackState.STATE_PLAYING) tc.pause() else tc.play()
                "play_only" -> tc.play(); "pause" -> tc.pause(); "next" -> tc.skipToNext(); "prev" -> tc.skipToPrevious()
            }
            return ""
        }
        val code = when (c) { "next" -> KeyEvent.KEYCODE_MEDIA_NEXT; "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS; else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE }
        val am = ctx.getSystemService(AudioManager::class.java)
        val t = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0))
        return ""
    }

    // ---------- apps instaladas ----------

    @Volatile private var appsCache: JSONArray? = null
    @Volatile private var appsAt = 0L

    fun listApps(ctx: Context): JSONArray {
        appsCache?.let { if (SystemClock.elapsedRealtime() - appsAt < 10 * 60_000) return it }
        val pm = ctx.packageManager
        val ris = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        val out = JSONArray()
        ris.filter { it.activityInfo.packageName != ctx.packageName }
            .distinctBy { it.activityInfo.packageName }
            .map { it to it.loadLabel(pm).toString() }
            .sortedBy { it.second.lowercase() }
            .forEach { (ri, label) ->
                val icon = runCatching {
                    val d = ri.loadIcon(pm)
                    val b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
                    d.setBounds(0, 0, 64, 64); d.draw(Canvas(b))
                    val o = ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.PNG, 100, o)
                    Base64.getEncoder().encodeToString(o.toByteArray())
                }.getOrDefault("")
                out.put(JSONObject().put("id", ri.activityInfo.packageName).put("name", label).put("icon", icon)
                    .put("locked", AppGuard.isLockedRaw(ctx, ri.activityInfo.packageName)).put("limit", AppGuard.limitMinutes(ctx, ri.activityInfo.packageName) ?: 0))
            }
        appsCache = out; appsAt = SystemClock.elapsedRealtime()
        return out
    }

    // ---------- “Reproduciendo ahora” hacia los otros equipos ----------

    private var watched: MediaController? = null
    private var lastSent = ""
    private val cb = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = push()
        override fun onPlaybackStateChanged(state: PlaybackState?) = push()
        override fun onSessionDestroyed() { watched = null; push() }
    }
    private var appCtx: Context? = null

    fun startMediaWatch(ctx: Context) {
        appCtx = ctx.applicationContext
        runCatching {
            val msm = ctx.getSystemService(MediaSessionManager::class.java)
            val comp = ComponentName(ctx, NotifListener::class.java)
            msm.addOnActiveSessionsChangedListener({ list -> rewatch(list ?: emptyList()) }, comp, main)
            rewatch(msm.getActiveSessions(comp))
        }
    }

    private fun rewatch(list: List<MediaController>) {
        val best = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
        if (best?.sessionToken != watched?.sessionToken) {
            watched?.unregisterCallback(cb)
            watched = best
            best?.registerCallback(cb, main)
        }
        push()
    }

    private fun push() {
        val ctx = appCtx ?: return
        val mc = watched
        val md = mc?.metadata
        val st = mc?.playbackState
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: ""
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: ""
        val playing = st?.state == PlaybackState.STATE_PLAYING
        val app = mc?.packageName?.let { p -> runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(p, 0)).toString() }.getOrDefault(p) } ?: ""
        val sig = "$title|$artist|$playing|$app"
        if (sig == lastSent) return
        lastSent = sig
        val art = (md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART))?.let { b ->
            runCatching {
                val s = Bitmap.createScaledBitmap(b, 160, (160f * b.height / b.width).toInt().coerceAtLeast(1), true)
                val o = ByteArrayOutputStream(); s.compress(Bitmap.CompressFormat.JPEG, 75, o)
                Base64.getEncoder().encodeToString(o.toByteArray())
            }.getOrNull()
        } ?: ""
        App.engine.postMedia(JSONObject().put("title", title).put("artist", artist).put("app", app).put("playing", playing)
            .put("pos", st?.position ?: 0).put("dur", md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0).put("art", art))
    }
}
