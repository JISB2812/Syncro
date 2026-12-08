package app.syncro

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import app.syncro.core.Engine
import app.syncro.svc.AndroidPlatform
import app.syncro.svc.SyncroService
import app.syncro.ui.ThemeStore

class App : Application() {
    lateinit var engine: Engine
    lateinit var plat: AndroidPlatform

    override fun onCreate() {
        super.onCreate()
        I = this
        // Registro de fallos: guarda cada excepción no capturada y, aparte, revisa si el proceso
        // anterior murió sin ninguna (p. ej. el sistema lo mató por memoria o batería) — ver CrashLog.
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        // Un error en un hilo secundario ya no cierra la app: si el proceso muere, Android apaga la accesibilidad de Syncro.
        // Solo un error en el hilo principal (pantalla) la cierra, como siempre.
        Thread.setDefaultUncaughtExceptionHandler { t, ex ->
            app.syncro.svc.CrashLog.record(this, "Excepción en hilo \"${t.name}\"\n${android.util.Log.getStackTraceString(ex)}")
            if (t === android.os.Looper.getMainLooper().thread) prev?.uncaughtException(t, ex)
        }
        app.syncro.svc.CrashLog.checkExitReasons(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_SVC, "Servicio activo", NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) })
        nm.createNotificationChannel(NotificationChannel(CH_EVENTS, "Archivos y continuidad", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_SHARE, "Pantalla compartida", NotificationManager.IMPORTANCE_LOW))
        ThemeStore.init(this)
        plat = AndroidPlatform(this)
        engine = Engine(filesDir, plat)
        app.syncro.core.Tv.init(filesDir)
        app.syncro.core.Tv.notify = { engine.toast(it) }
        app.syncro.svc.TvNet.install(this)
        app.syncro.core.TvHub.engine = engine
        app.syncro.core.SyncPrefs.load(filesDir).let { (on, p) -> if (on) engine.syncConfigure(app.syncro.ui.syncFolder(this, p)) }
        SyncroService.start(this)
        app.syncro.svc.AccessWatchdog.schedule(this)
    }

    companion object {
        lateinit var I: App
        val engine get() = I.engine
        const val CH_SVC = "svc"
        val SVC_ICONS = intArrayOf(R.drawable.ic_stat, R.drawable.ic_stat_dot, R.drawable.ic_stat_bolt, R.drawable.ic_stat_heart, R.drawable.ic_stat_star, R.drawable.ic_stat_wifi, R.drawable.ic_stat_moon, R.drawable.ic_stat_leaf, R.drawable.ic_stat_square, R.drawable.ic_stat_triangle, R.drawable.ic_stat_shield, R.drawable.ic_stat_sync)
        /** Icono elegido para la notificación persistente (Ajustes). */
        fun svcIcon(): Int = SVC_ICONS.getOrElse(runCatching { engine.ext.d.svcIcon }.getOrDefault(0)) { R.drawable.ic_stat }
        /** Color elegido para la notificación persistente (tiñe el icono en el panel y acentos de Android 5–7); null = color por defecto del sistema. */
        fun svcColor(): Int? = runCatching { engine.ext.d.svcColor }.getOrDefault("").takeIf { it.isNotBlank() }?.let { runCatching { android.graphics.Color.parseColor(it) }.getOrNull() }
        const val CH_EVENTS = "events"
        const val CH_SHARE = "share"
    }
}
