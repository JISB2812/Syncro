package app.syncro.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** svc = nombre que la TV anuncia en la red (mDNS); sirve para encontrarla aunque el router le cambie la IP. */
data class TvDev(val id: String, val name: String, val host: String, val paired: Boolean, val mac: String = "", val svc: String = "")
data class TvView(val dev: TvDev, val online: Boolean, val st: TvState, val connecting: Boolean = false)
data class TvFound(val name: String, val host: String)

/** Televisores Android TV / Google TV controlados directamente desde el teléfono (sin app en la TV). */
object Tv {
    private var dir: File? = null
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "tv").apply { isDaemon = true } }
    private val devs = ArrayList<TvDev>()
    private val conns = ConcurrentHashMap<String, TvRemote>()
    private val pairing = ConcurrentHashMap<String, TvPairing>()
    private val locks = ConcurrentHashMap<String, Any>()
    private val queues = ConcurrentHashMap<String, ExecutorService>()
    private val pending = ConcurrentHashMap<String, AtomicInteger>()
    private val connecting = ConcurrentHashMap.newKeySet<String>()
    private var cert: TvCert? = null
    private val _state = MutableStateFlow<List<TvView>>(emptyList())
    val state: StateFlow<List<TvView>> = _state
    /** Cómo avisar al usuario (la app lo conecta con los avisos de Syncro). */
    @Volatile var notify: (String) -> Unit = {}
    /** Enlaza un socket (TCP o UDP) a la red Wi‑Fi antes de conectar. En Android evita que el tráfico a la TV salga por datos móviles o por la VPN. */
    @Volatile var bindNet: (Any, String) -> Unit = { _, _ -> }
    /** Busca TVs por mDNS (_androidtvremote2._tcp) durante ms milisegundos: (nombre anunciado, IP). */
    @Volatile var mdns: (Long) -> List<TvFound> = { emptyList() }
    /** Nombre de la Wi‑Fi actual, o null si el teléfono no está en una Wi‑Fi (para el diagnóstico). */
    @Volatile var wifiName: () -> String? = { "" }

    @Synchronized fun init(d: File, force: Boolean = false) {
        if (dir != null && !force) return
        dir = d; devs.clear(); cert = null
        runCatching {
            val a = JSONArray(File(d, "tvs.json").takeIf { it.exists() }?.readText() ?: "[]")
            for (i in 0 until a.length()) a.getJSONObject(i).let { devs.add(TvDev(it.getString("id"), it.optString("name"), it.getString("host"), it.optBoolean("paired"), it.optString("mac"), it.optString("svc"))) }
        }
        publish()
    }

    private fun save() {
        val a = JSONArray(); devs.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("host", it.host).put("paired", it.paired).put("mac", it.mac).put("svc", it.svc)) }
        runCatching { File(dir!!, "tvs.json").writeTextAtomic(a.toString()) }
    }

    @Synchronized private fun publish() {
        _state.value = devs.map { d -> val r = conns[d.id]; TvView(d, r?.alive == true, r?.state ?: TvState(), d.id in connecting) }
    }

    @Synchronized private fun tvCert(): TvCert = cert ?: TvCert.loadOrCreate(dir!!).also { cert = it }

    @Synchronized fun add(name: String, host0: String, svc: String = ""): String? {
        val host = host0.trim()
        if (!Regex("""^\d{1,3}(\.\d{1,3}){3}$""").matches(host) && !host.contains('.')) return "Escribe la dirección IP de la TV (Ajustes de la TV → Red)"
        if (devs.any { it.host == host }) return "Esa TV ya está en la lista"
        devs.add(TvDev("tv" + Identity.randomHex(3), name.trim().ifEmpty { svc.ifEmpty { "TV $host" } }, host, false, svc = svc)); save(); publish(); return null
    }

    @Synchronized fun rename(id: String, name: String) {
        val i = devs.indexOfFirst { it.id == id }; if (i < 0 || name.isBlank()) return
        devs[i] = devs[i].copy(name = name.trim()); save(); publish()
    }

    @Synchronized fun remove(id: String) {
        conns.remove(id)?.close(); pairing.remove(id)?.close()
        devs.removeAll { it.id == id }; save(); publish()
    }

    /** MAC de la TV para encenderla por red (Wake-on-LAN). Formato AA:BB:CC:DD:EE:FF. */
    @Synchronized fun setMac(id: String, mac0: String): String? {
        val mac = normMac(mac0) ?: if (mac0.isBlank()) "" else return "MAC no válida (ej. AA:BB:CC:DD:EE:FF)"
        val i = devs.indexOfFirst { it.id == id }; if (i < 0) return "TV desconocida"
        devs[i] = devs[i].copy(mac = mac); save(); publish(); return null
    }

    fun normMac(s: String): String? {
        val h = s.uppercase().filter { it.isDigit() || it in 'A'..'F' }
        return if (h.length == 12) h.chunked(2).joinToString(":") else null
    }

    /** Paquete mágico Wake-on-LAN: 6×FF + 16×MAC a la difusión general y a la de la subred de la TV (puertos 9 y 7). */
    fun magicPacket(mac: String): ByteArray {
        val m = mac.split(":").map { it.toInt(16).toByte() }
        return ByteArray(6) { 0xFF.toByte() } + (1..16).flatMap { m }.toByteArray()
    }

    /** Enciende la TV por red y espera a que responda (hasta ~20 s). */
    fun wake(id: String) = pool.execute {
        val d = find(id) ?: return@execute
        if (d.mac.isEmpty()) { notify("Para encender ${d.name} por red falta su MAC (TV: Ajustes → Red → Estado). Escríbela en Televisor."); return@execute }
        val pkt = magicPacket(d.mac)
        val targets = listOf("255.255.255.255", d.host.substringBeforeLast(".") + ".255", d.host)
        runCatching { java.net.DatagramSocket().use { ds -> runCatching { bindNet(ds, d.host) }; ds.broadcast = true
            repeat(3) { targets.forEach { t -> listOf(9, 7).forEach { p -> runCatching { ds.send(java.net.DatagramPacket(pkt, pkt.size, java.net.InetAddress.getByName(t), p)) } } }; Thread.sleep(300) } } }
        notify("Encendiendo ${d.name}…")
        repeat(10) { Thread.sleep(2000); if (runCatching { ensure(id) }.isSuccess) { notify("${d.name} encendida"); return@execute } }
        notify("${d.name} no respondió. En la TV activa «Encender por red / Wi‑Fi» (Ajustes → Red) o enciéndela con su control.")
    }

    /** Acción de rutina o botón: c = wake | launch | text | nombre de tecla. */
    fun run(id: String, c: String, arg: String = "") = when (c) {
        "wake" -> wake(id)
        "launch", "text" -> send(id, c, arg)
        else -> send(id, "key", c)
    }

    /** Prueba de conexión (para «Probar todo»): null si responde, o el motivo. */
    fun test(id: String): String? = try { if (find(id)?.paired != true) "no emparejada" else { ensure(id); null } } catch (e: Exception) { e.message ?: "error" }

    private fun find(id: String) = synchronized(this) { devs.firstOrNull { it.id == id } }

    /** Inicia el emparejamiento: la TV muestra un código de 6 caracteres. */
    fun pairStart(id: String, done: (String?) -> Unit) = pool.execute {
        val d = find(id) ?: return@execute done("TV desconocida")
        pairing.remove(id)?.close()
        try { pairing[id] = TvPairing.start(d.host, tvCert()); done(null) }
        catch (e: Exception) {
            // ¿cambió de IP? se busca por su nombre en la red y se reintenta una vez
            val moved = relocate(d)
            if (moved != null) try { pairing[id] = TvPairing.start(moved.host, tvCert()); done(null); return@execute } catch (_: Exception) { }
            done((e.message ?: "error") + ". Revisa que la TV esté encendida y en la misma Wi‑Fi.")
        }
    }

    fun pairFinish(id: String, code: String, done: (String?) -> Unit) = pool.execute {
        val p = pairing.remove(id) ?: return@execute done("Empieza de nuevo: pulsa «Emparejar»")
        try {
            p.finish(code)
            synchronized(this) { val i = devs.indexOfFirst { it.id == id }; if (i >= 0) { devs[i] = devs[i].copy(paired = true); save() }; publish() }
            done(null)
            runCatching { ensure(id) }
        } catch (e: Exception) { done(e.message ?: "error") }
    }

    /** Abre (o reutiliza) el canal de control. Si la TV no responde en su IP guardada, la busca en la red por su nombre. */
    private fun ensure(id: String): TvRemote {
        conns[id]?.takeIf { it.alive }?.let { return it }
        synchronized(locks.getOrPut(id) { Any() }) {
            conns[id]?.takeIf { it.alive }?.let { return it }
            val d = find(id) ?: throw java.io.IOException("TV desconocida")
            if (!d.paired) throw java.io.IOException("Primero empareja la TV")
            connecting.add(id); publish()
            try {
                val r = try { TvRemote.connect(d.host, tvCert()) { publish() } } catch (e: Exception) {
                    val moved = relocate(d)
                    if (moved == null) throw java.io.IOException("No se pudo conectar a ${d.name}: ¿está encendida y en la misma Wi‑Fi? (${e.message})")
                    try { TvRemote.connect(moved.host, tvCert()) { publish() } }
                    catch (e2: Exception) { throw java.io.IOException("${d.name} cambió de IP (${moved.host}) pero no respondió: ${e2.message}") }
                }
                conns[id] = r; return r
            } finally { connecting.remove(id); publish() }
        }
    }

    /** Busca la TV por mDNS y, si su IP cambió, la actualiza. Devuelve la TV actualizada o null. */
    private fun relocate(d: TvDev): TvDev? {
        val found = runCatching { mdns(3500) }.getOrDefault(emptyList())
        val hit = when {
            d.svc.isNotEmpty() -> found.firstOrNull { it.name == d.svc }
            // sin nombre guardado: solo si hay una única TV en la red y una única emparejada
            else -> found.singleOrNull()?.takeIf { synchronized(this) { devs.count { it.paired } == 1 } }
        } ?: return null
        if (hit.host == d.host && d.svc == hit.name) return null
        synchronized(this) {
            val i = devs.indexOfFirst { it.id == d.id }; if (i < 0) return null
            devs[i] = devs[i].copy(host = hit.host, svc = hit.name); save(); publish()
            return devs[i]
        }
    }

    /** Aprende nombres e IP nuevas de lo encontrado en la red. */
    private fun learn(found: List<TvFound>) = synchronized(this) {
        var ch = false
        devs.indices.forEach { i ->
            val d = devs[i]
            val byName = if (d.svc.isNotEmpty()) found.firstOrNull { it.name == d.svc } else null
            val byHost = found.firstOrNull { it.host == d.host }
            when {
                byName != null && byName.host != d.host -> { devs[i] = d.copy(host = byName.host); ch = true }
                d.svc.isEmpty() && byHost != null -> { devs[i] = d.copy(svc = byHost.name); ch = true }
            }
        }
        if (ch) { save(); publish() }
    }

    /**
     * kind = connect | key | long_start | long_end | text | launch. Los errores se avisan por [notify].
     * Una cola por TV: las teclas llegan en orden; si la TV no responde no se acumulan más de 12.
     */
    fun send(id: String, kind: String, arg: String = "") {
        val n = pending.getOrPut(id) { AtomicInteger() }
        if (kind != "connect" && kind != "long_end" && n.get() > 12) return
        n.incrementAndGet()
        queues.getOrPut(id) { Executors.newSingleThreadExecutor { r -> Thread(r, "tv-q").apply { isDaemon = true } } }.execute {
            try { exec(id, kind, arg) } catch (e: Exception) {
                if (kind == "key" && arg == "power" && find(id)?.mac?.isNotEmpty() == true) wake(id)
                else if (kind != "connect" && kind != "long_end") notify(e.message ?: "Error con la TV")
            } finally { n.decrementAndGet() }
        }
    }

    /** Ejecuta ya y lanza el error (lo usa el relé para otros equipos). kind = connect | key | long_start | long_end | text | launch | wake. */
    fun exec(id: String, kind: String, arg: String = "") {
        if (kind == "wake") { wake(id); return }
        val r = try { ensure(id) } catch (e: Exception) {
            if (kind == "key" && arg == "power" && find(id)?.mac?.isNotEmpty() == true) { wake(id); return }
            throw e
        }
        try {
            when (kind) {
                "key" -> r.key(arg); "long_start" -> r.key(arg, 1); "long_end" -> r.key(arg, 2)
                "text" -> r.text(arg); "launch" -> r.launch(arg); "connect" -> {}
                else -> throw java.io.IOException("acción desconocida")
            }
        } catch (e: Exception) { r.close(); publish(); throw e }
    }

    /** Lista para otros equipos (mismo formato que el PC). */
    fun toJson(): JSONArray = JSONArray().also { a ->
        _state.value.forEach { v ->
            val o = JSONObject().put("id", v.dev.id).put("name", v.dev.name).put("host", v.dev.host).put("paired", v.dev.paired).put("online", v.online).put("mac", v.dev.mac)
            if (v.online) o.put("st", JSONObject().put("on", v.st.on).put("vol", v.st.vol).put("volMax", v.st.volMax).put("muted", v.st.muted)
                .put("hasVol", v.st.hasVol).put("app", v.st.app).put("model", v.st.model).put("vendor", v.st.vendor))
            a.put(o)
        }
    }

    // ---------- reconexión automática mientras una pantalla de TV está abierta ----------
    private val watchers = AtomicInteger(0)

    /** on=true al abrir una pantalla de TV, false al cerrarla. Mientras haya alguna, se mantienen conectadas las TV emparejadas. */
    fun watch(on: Boolean) {
        if (!on) { watchers.updateAndGet { maxOf(0, it - 1) }; return }
        if (watchers.incrementAndGet() != 1) return
        pool.execute {
            var wait = 3000L
            while (watchers.get() > 0) {
                val off = synchronized(this) { devs.filter { it.paired && conns[it.id]?.alive != true } }
                off.forEach { d -> runCatching { ensure(d.id) } }
                wait = if (off.isEmpty()) 3000L else minOf(wait * 2, 20_000L)
                var t = 0L; while (t < wait && watchers.get() > 0) { Thread.sleep(500); t += 500 }
            }
        }
    }

    /** Busca TVs: por nombre en la red (mDNS) y, de respaldo, el puerto de control en la subred. Actualiza IPs cambiadas. */
    fun scan(localAddrs: List<String>, done: (List<TvFound>) -> Unit) = pool.execute {
        val viaMdns = pool.submit<List<TvFound>> { runCatching { mdns(5000) }.getOrDefault(emptyList()) }
        val prefixes = localAddrs.filter { a -> val p = a.split("."); p.size == 4 && (p[0] == "192" && p[1] == "168" || p[0] == "10" || p[0] == "172" && p[1].toIntOrNull() in 16..31) }
            .map { it.substringBeforeLast(".") }.distinct()
        val open = java.util.Collections.synchronizedList(ArrayList<String>())
        val ex = Executors.newFixedThreadPool(48)
        for (pre in prefixes) for (i in 1..254) ex.execute {
            val ip = "$pre.$i"
            runCatching { Socket().use { s -> runCatching { bindNet(s, ip) }; s.connect(InetSocketAddress(ip, TvPorts.remote), 600); open.add(ip) } }
        }
        ex.shutdown(); ex.awaitTermination(14, TimeUnit.SECONDS)
        val named = runCatching { viaMdns.get(6, TimeUnit.SECONDS) }.getOrDefault(emptyList())
        learn(named)
        val all = LinkedHashMap<String, TvFound>()
        named.forEach { all[it.host] = it }
        open.forEach { ip -> if (ip !in all) all[ip] = TvFound("TV $ip", ip) }
        done(all.values.filter { f -> synchronized(this) { devs.none { it.host == f.host } } }.sortedBy { it.host })
    }

    /** Diagnóstico paso a paso de una TV: (¿bien?, texto). */
    fun diagnose(id: String, done: (List<Pair<Boolean, String>>) -> Unit) = pool.execute {
        val out = ArrayList<Pair<Boolean, String>>()
        val d0 = find(id) ?: return@execute done(listOf(false to "TV desconocida"))
        val wifi = runCatching { wifiName() }.getOrNull()
        out += (wifi != null) to (if (wifi != null) "Teléfono en Wi‑Fi" + (if (wifi.isNotEmpty()) " ($wifi)" else "") else "El teléfono no está en una Wi‑Fi: la TV solo se controla en la misma red")
        fun port(host: String, p: Int) = runCatching { Socket().use { s -> runCatching { bindNet(s, host) }; s.connect(InetSocketAddress(host, p), 2500) }; true }.getOrDefault(false)
        var d = d0
        var ctl = port(d.host, TvPorts.remote)
        if (!ctl) {
            val moved = relocate(d)
            if (moved != null) { out += true to "La TV cambió de IP: ${d.host} → ${moved.host} (actualizada)"; d = moved; ctl = port(d.host, TvPorts.remote) }
        }
        out += ctl to (if (ctl) "Responde en ${d.host} (puerto de control)" else "No responde en ${d.host}: apagada, en otra red o con otra IP (búscala con «Buscar en la red»)")
        val found = runCatching { mdns(3000) }.getOrDefault(emptyList())
        out += found.isNotEmpty() to (if (found.isEmpty()) "No se ve ninguna Android TV anunciándose en la red (el router puede bloquearlo; no es grave si responde por IP)" else "TVs visibles en la red: " + found.joinToString { "${it.name} (${it.host})" })
        if (!d.paired) { out += false to "Falta emparejar: pulsa «Emparejar» y escribe el código de la TV"; return@execute done(out) }
        if (ctl) {
            val err = try { ensure(id); null } catch (e: Exception) { e.message }
            out += (err == null) to (err?.let { "La TV rechazó el control: $it. Prueba «Quitar» y emparejar de nuevo." } ?: "Control conectado")
        }
        if (!ctl && d.mac.isEmpty()) out += false to "Para encenderla desde el teléfono guarda su MAC (TV: Ajustes → Red → Estado)"
        done(out)
    }
}
