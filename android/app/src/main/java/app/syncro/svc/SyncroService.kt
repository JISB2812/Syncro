package app.syncro.svc

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import android.database.ContentObserver
import android.provider.Settings
import app.syncro.App
import app.syncro.R
import app.syncro.core.Discovered
import app.syncro.core.Proto
import app.syncro.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

/** Servicio en primer plano: mantiene Syncro siempre conectado (LAN o Tailscale). */
class SyncroService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var nsd: Nsd? = null
    private var mlock: WifiManager.MulticastLock? = null
    private var netCb: ConnectivityManager.NetworkCallback? = null
    private var accessObserver: ContentObserver? = null
    private var lastOn = 0
    private var lastTot = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        inst = this
        startForeground(1, buildNotif(0, 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        val e = App.engine
        running = true
        e.start()
        mlock = getSystemService(WifiManager::class.java).createMulticastLock("syncro").apply { setReferenceCounted(false); runCatching { acquire() } }
        nsd = Nsd(this).also { it.start() }
        scope.launch { while (true) { delay(3000); nsd?.sync(); App.engine.sweepGuests() } }
        val cm = getSystemService(ConnectivityManager::class.java)
        netCb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { e.kick(); scope.launch { delay(2500); nsd?.restart(); e.broadcastStatus() } }
        }
        runCatching { cm.registerDefaultNetworkCallback(netCb!!) }
        scope.launch {
            e.state.map { s -> s.devices.count { it.online } to s.devices.size }.distinctUntilChanged().collect { (on, tot) ->
                lastOn = on; lastTot = tot
                getSystemService(NotificationManager::class.java).notify(1, buildNotif(on, tot))
                SyncroWidget.refresh(this@SyncroService)
            }
        }
        scope.launch { while (true) { delay(60_000); Widgets.refreshAll(this@SyncroService, true) } }
        // widgets con estado en vivo (TV, control rápido, portapapeles, notificaciones…): repintado al cambiar el estado (máx. cada 1,5 s)
        scope.launch { e.state.collect { delay(1500); Widgets.refreshAll(this@SyncroService) } }
        scope.launch { app.syncro.core.Tv.state.collect { Widgets.refreshAll(this@SyncroService) } }
        scope.launch {
            PhotoBackup.apply(this@SyncroService); Bubble.apply(this@SyncroService)
            e.state.map { it.x.photoBackup to it.x.bubble }.distinctUntilChanged().collect { PhotoBackup.apply(this@SyncroService); Bubble.apply(this@SyncroService) }
        }
        // accesibilidad: la reactiva sola (con permiso) o avisa si Android la apagó; sondeo cada 15 s de respaldo…
        scope.launch { delay(8_000); while (true) { runCatching { AccessGuard.check(this@SyncroService) }; delay(15_000) } }
        // …y además al instante en cuanto Android cambia la lista de servicios de accesibilidad (no hay que esperar el sondeo).
        val obs = object : ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { runCatching { AccessGuard.check(this@SyncroService) } }
        }
        runCatching {
            contentResolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, obs)
            contentResolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ACCESSIBILITY_ENABLED), false, obs)
        }
        accessObserver = obs
        AccessWatchdog.schedule(this)
        scope.launch { delay(20_000); while (true) { AppUpdater.check(this@SyncroService); delay(6 * 3600_000L) } }
    }

    private fun buildNotif(on: Int, tot: Int): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val clip = PendingIntent.getActivity(this, 1, Intent(this, ClipReadActivity::class.java).putExtra("manual", true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        val text = if (tot == 0) "Vincula tu PC o tablet para empezar" else "$on de $tot equipos conectados"
        return Notification.Builder(this, App.CH_SVC).setSmallIcon(App.svcIcon()).let { b -> App.svcColor()?.let { c -> b.setColor(c) }; b }.setContentTitle("Syncro activo")
            .setContentText(text).setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Enviar portapapeles", clip).build())
            .build()
    }

    /** Re-emite la notificación persistente (p. ej. al cambiar su icono en Ajustes). */
    fun repost() { runCatching { getSystemService(NotificationManager::class.java).notify(1, buildNotif(lastOn, lastTot)) } }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        running = false
        if (inst === this) inst = null
        Bubble.hide()
        scope.cancel()
        nsd?.stop()
        runCatching { mlock?.release() }
        runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(netCb!!) }
        accessObserver?.let { runCatching { contentResolver.unregisterContentObserver(it) } }
        super.onDestroy()
    }

    companion object {
        @Volatile var running = false
        @Volatile private var inst: SyncroService? = null
        fun repostNotif() { inst?.repost() }
        fun start(ctx: Context) {
            runCatching { ctx.startForegroundService(Intent(ctx, SyncroService::class.java)) }
        }
    }
}

/** Descubrimiento automático en la red local (mDNS / DNS-SD), compatible con el agente de Windows. */
class Nsd(private val ctx: Context) {
    private val nm = ctx.getSystemService(NsdManager::class.java)
    private var reg: NsdManager.RegistrationListener? = null
    private var disc: NsdManager.DiscoveryListener? = null
    private val queue = ConcurrentLinkedQueue<NsdServiceInfo>()
    private val resolving = AtomicBoolean(false)

    private var on = false

    /** Modo privado: solo se anuncia/busca en la red cuando el usuario lo permite o hay una ventana de vinculación abierta. */
    fun sync() {
        val vis = App.engine.visibleOnLan()
        if (vis && !on) start() else if (!vis && on) stop()
    }

    fun start() {
        if (!App.engine.visibleOnLan()) return
        on = true
        val e = App.engine
        val info = NsdServiceInfo().apply {
            serviceName = "syncro-${e.id.id}"
            serviceType = Proto.MDNS
            port = e.listenPort
            setAttribute("id", e.id.id)
            setAttribute("n", e.settings.name)
            setAttribute("pl", "android")
        }
        reg = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) {}
            override fun onRegistrationFailed(i: NsdServiceInfo, c: Int) {}
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, c: Int) {}
        }
        runCatching { nm.registerService(info, NsdManager.PROTOCOL_DNS_SD, reg) }
        disc = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, c: Int) {}
            override fun onStopDiscoveryFailed(t: String, c: Int) {}
            override fun onServiceLost(i: NsdServiceInfo) {}
            override fun onServiceFound(i: NsdServiceInfo) {
                if (i.serviceName == "syncro-${e.id.id}") return
                queue.add(i); next()
            }
        }
        runCatching { nm.discoverServices(Proto.MDNS, NsdManager.PROTOCOL_DNS_SD, disc) }
    }

    @Suppress("DEPRECATION")
    private fun next() {
        if (!resolving.compareAndSet(false, true)) return
        val i = queue.poll() ?: run { resolving.set(false); return }
        runCatching {
            nm.resolveService(i, object : NsdManager.ResolveListener {
                override fun onResolveFailed(s: NsdServiceInfo, c: Int) { resolving.set(false); next() }
                override fun onServiceResolved(s: NsdServiceInfo) {
                    val a = s.attributes
                    val id = a["id"]?.let { String(it) } ?: s.serviceName.removePrefix("syncro-")
                    val host = s.host?.hostAddress
                    if (host != null && !host.contains(":")) {
                        App.engine.onDiscovered(Discovered(id, a["n"]?.let { String(it) } ?: s.serviceName, a["pl"]?.let { String(it) } ?: "", host, s.port))
                    }
                    resolving.set(false); next()
                }
            })
        }.onFailure { resolving.set(false) }
    }

    fun restart() { stop(); start() }

    fun stop() {
        on = false
        runCatching { nm.unregisterService(reg) }
        runCatching { nm.stopServiceDiscovery(disc) }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // tras reiniciar o actualizar, algunas marcas apagan la accesibilidad: se reactiva al instante si hay permiso
        runCatching { if (AccessGuard.wanted(context) && AccessGuard.canSelfEnable(context) && !AccessGuard.enabledInSettings(context)) AccessGuard.selfEnable(context) }
        SyncroService.start(context)
        AccessWatchdog.schedule(context)
    }
}

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            "app.syncro.STOP_SHARE" -> App.engine.stopSharing()
            "app.syncro.STOP_RING" -> Ringer.stop(context)
        }
    }
}
