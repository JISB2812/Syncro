package app.syncro.svc

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import app.syncro.core.Tv
import app.syncro.core.TvFound
import java.net.DatagramSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Red para las TV en Android:
 *  - Los sockets van siempre por la Wi‑Fi: si la Wi‑Fi «no tiene internet» Android manda el tráfico por datos móviles,
 *    y con una VPN activa también puede desviarlo; por eso la TV «estaba en la Wi‑Fi pero no aparecía».
 *  - Búsqueda por nombre (mDNS _androidtvremote2._tcp): encuentra la TV aunque el router le cambie la IP.
 */
object TvNet {
    private lateinit var cm: ConnectivityManager
    private lateinit var nsd: NsdManager

    fun install(c: Context) {
        cm = c.getSystemService(ConnectivityManager::class.java)
        nsd = c.getSystemService(NsdManager::class.java)
        Tv.bindNet = { sock, host -> bind(sock, host) }
        Tv.mdns = { ms -> discover(ms) }
        Tv.wifiName = { if (wifi() != null) "" else null }
    }

    @Suppress("DEPRECATION")
    private fun wifi(): Network? = runCatching {
        cm.allNetworks.firstOrNull { n ->
            val c = cm.getNetworkCapabilities(n) ?: return@firstOrNull false
            (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) && !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }
    }.getOrNull()

    private fun bind(sock: Any, host: String) {
        val p = host.split(".").mapNotNull { it.toIntOrNull() }
        if (p.size == 4 && (p[0] == 127 || (p[0] == 100 && p[1] in 64..127))) return // local o Tailscale: ruta normal
        val n = wifi() ?: return
        when (sock) { is Socket -> n.bindSocket(sock); is DatagramSocket -> n.bindSocket(sock) }
    }

    /** Bloqueante (se llama desde hilos de Tv). Resuelve los servicios de uno en uno (Android no admite varios a la vez). */
    @Suppress("DEPRECATION")
    private fun discover(ms: Long): List<TvFound> {
        val names = java.util.concurrent.LinkedBlockingQueue<NsdServiceInfo>()
        val seen = ConcurrentHashMap.newKeySet<String>()
        val out = ConcurrentHashMap<String, TvFound>()
        val started = AtomicBoolean(false)
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) { started.set(true) }
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, c: Int) {}
            override fun onStopDiscoveryFailed(t: String, c: Int) {}
            override fun onServiceLost(i: NsdServiceInfo) {}
            override fun onServiceFound(i: NsdServiceInfo) { if (seen.add(i.serviceName)) names.add(i) }
        }
        runCatching { nsd.discoverServices("_androidtvremote2._tcp", NsdManager.PROTOCOL_DNS_SD, l) }.onFailure { return emptyList() }
        val end = System.currentTimeMillis() + ms
        try {
            while (System.currentTimeMillis() < end) {
                val i = names.poll(200, TimeUnit.MILLISECONDS) ?: continue
                val done = CountDownLatch(1)
                runCatching {
                    nsd.resolveService(i, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(s: NsdServiceInfo, c: Int) { done.countDown() }
                        override fun onServiceResolved(s: NsdServiceInfo) {
                            val ip = s.host?.hostAddress
                            if (ip != null && !ip.contains(':')) out[s.serviceName] = TvFound(s.serviceName, ip)
                            done.countDown()
                        }
                    })
                }.onFailure { done.countDown() }
                done.await(3, TimeUnit.SECONDS)
            }
        } finally { if (started.get()) runCatching { nsd.stopServiceDiscovery(l) } }
        return out.values.toList()
    }
}
