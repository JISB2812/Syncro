package app.syncro.core

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

class Peer(
    val id: String, var name: String, var platform: String, var model: String, val fp: String,
    var addrs: MutableList<String> = mutableListOf(), var port: Int = Proto.PORT, var lastSeen: Long = 0,
    var status: DevStatus? = null, var caps: JSONObject = JSONObject(),
    var ver: String = "", var macs: List<String> = emptyList(), var perms: Map<String, Boolean> = emptyMap(),
    var expires: Long = 0,
) {
    fun allowed(cap: String) = perms[cap] != false
    fun toJson() = json("id" to id, "name" to name, "platform" to platform, "model" to model, "fp" to fp,
        "addrs" to JSONArray(addrs), "port" to port, "lastSeen" to lastSeen, "macs" to JSONArray(macs),
        "perms" to JSONObject(perms), "expires" to expires)
    companion object {
        fun from(o: JSONObject) = Peer(o.getString("id"), o.optString("name"), o.optString("platform"), o.optString("model"), o.getString("fp"),
            o.optJSONArray("addrs")?.let { a -> MutableList(a.length()) { a.getString(it) } } ?: mutableListOf(),
            o.optInt("port", Proto.PORT), o.optLong("lastSeen"),
            macs = o.optJSONArray("macs")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(),
            perms = o.optJSONObject("perms")?.let { p -> p.keys().asSequence().associateWith { k -> p.optBoolean(k, true) } } ?: emptyMap(),
            expires = o.optLong("expires"))
    }
}

class Session(val peer: Peer, val c: FrameConn, val initiator: String) {
    val recv = ConcurrentHashMap<Int, RecvFile>()
    val cancelled: MutableSet<Int> = ConcurrentHashMap.newKeySet()
    val resume = ConcurrentHashMap<Int, java.util.concurrent.LinkedBlockingQueue<Long>>()
    @Volatile var lastIn = 0L
    @Volatile var rtt = -1L
}

class RecvFile(val f: IncomingFile, val size: Long, val open: Boolean, val tid: String, val upd: Boolean = false) {
    var got = 0L
    var off = 0L
    val md: java.security.MessageDigest = java.security.MessageDigest.getInstance("SHA-256")
    val start = System.currentTimeMillis()
}

data class Settings(
    var name: String, var clipSync: Boolean = true, var notifSync: Boolean = true,
    var allowControl: Boolean = true, var autoOpen: Boolean = true,
) {
    fun toJson() = json("name" to name, "clipSync" to clipSync, "notifSync" to notifSync, "allowControl" to allowControl, "autoOpen" to autoOpen)
}

/**
 * Motor de Syncro (independiente de Android): conexiones cifradas, vinculación,
 * portapapeles, archivos, continuidad, pantalla y entrada remota.
 */
class Engine(private val dir: File, private val plat: Platform, val listenPort: Int = Proto.PORT) {
    val id = Identity.loadOrCreate(File(dir, "identity"))
    private val peers = ConcurrentHashMap<String, Peer>()
    private val sessions = ConcurrentHashMap<String, Session>()
    private val disc = ConcurrentHashMap<String, Discovered>()
    private val discSeen = ConcurrentHashMap<String, Long>()
    private val dialing = ConcurrentHashMap.newKeySet<String>()
    private val tokens = ConcurrentHashMap<String, Long>()
    private val prompts = ConcurrentHashMap<String, Pair<PairPrompt, Array<Boolean?>>>()
    private val promptLatch = ConcurrentHashMap<String, CountDownLatch>()
    private val pool = Executors.newCachedThreadPool()
    /** Envíos iniciados desde la UI: nunca en el hilo principal (Android lo prohíbe) y en orden. */
    private val io = Executors.newSingleThreadExecutor()
    private fun async(f: () -> Unit) = io.execute { runCatching(f).onFailure { plat.log("io: $it") } }
    private val xid = AtomicInteger((System.nanoTime() and 0xffff).toInt())
    private val running = AtomicBoolean(false)
    private var server: SSLServerSocket? = null
    @Volatile private var lastClip = ""
    // Anti-bucle del portapapeles: con 3+ equipos el reenvío rebotaba el mismo texto sin fin.
    private val clipSeen = object : LinkedHashMap<String, Long>(128, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Long>?) = size > 300 }
    /** true si la clave ya se vio dentro de la ventana; si no, la registra. */
    @Synchronized private fun clipDup(key: String, windowMs: Long): Boolean {
        val now = System.currentTimeMillis(); val t = clipSeen[key]
        if (t != null && now - t < windowMs) return true
        clipSeen[key] = now; return false
    }
    private fun newCid() = Ext.uid() + java.lang.Long.toString(System.nanoTime() and 0xfffff, 36)
    private fun clipKey(m: JSONObject, kind: String, content: ByteArray): Pair<String, Long> {
        val cid = m.optString("cid")
        return if (cid.isNotEmpty()) "c:$cid" to 600_000L else "$kind:${Identity.sha256Hex(content).take(16)}" to 8_000L
    }

    val settings: Settings
    val ext = Ext(File(dir, "ext.json"))
    private val actLog = ArrayList<ActItem>()
    private val rpcWait = ConcurrentHashMap<String, (JSONObject) -> Unit>()
    private val _state = MutableStateFlow(EngineState())
    val state: StateFlow<EngineState> = _state
    /** Fotogramas JPEG del equipo que estamos viendo. */
    val frames = MutableSharedFlow<ByteArray>(replay = 1, extraBufferCapacity = 2)

    private val clip = ArrayList<ClipItem>()
    private val notifs = ArrayList<NotifItem>()
    private val handoffs = ArrayList<Handoff>()
    private val transfers = ArrayList<Transfer>()

    init {
        runCatching {
            val a = JSONArray(File(dir, "peers.json").readText())
            for (i in 0 until a.length()) Peer.from(a.getJSONObject(i)).let { peers[it.id] = it }
        }
        settings = runCatching {
            val o = JSONObject(File(dir, "settings.json").readText())
            Settings(o.optString("name", plat.deviceName), o.optBoolean("clipSync", true), o.optBoolean("notifSync", true),
                o.optBoolean("allowControl", true), o.optBoolean("autoOpen", true))
        }.getOrElse { Settings(plat.deviceName) }
        _state.value = EngineState(myId = id.id, myName = settings.name, fp = id.fp)
        publish()
    }

    // ---------- carpeta sincronizada ----------
    @Volatile var fsync: FolderSync? = null; private set
    private val syncSent = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val syncAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val syncLoop = Thread {
        while (true) { runCatching { Thread.sleep(15_000); syncRound(false) } }
    }.apply { isDaemon = true; name = "sync"; start() }

    /** Activa (carpeta) o desactiva (null) la carpeta sincronizada. */
    fun syncConfigure(folder: File?) {
        fsync = folder?.let { runCatching { it.mkdirs(); FolderSync(it) }.onFailure { e -> toast("No se pudo usar la carpeta: ${e.message}") }.getOrNull() }
        syncSent.clear(); pool.execute { syncRound(true) }; publish()
    }

    /** Revisa la carpeta y envía el índice a los equipos que lo admiten (si cambió, o cada 2 min). */
    fun syncRound(force: Boolean) {
        val fs = fsync ?: return
        val now = System.currentTimeMillis() / 1000
        val msg = FolderSync.idxToJson(fs.tick(now)).put("t", "sync_idx")
        val h = msg.toString().hashCode().toString()
        for (s in synchronized(sessions) { sessions.values.toList() }) {
            if (!s.peer.caps.optBoolean("sync") || !s.peer.allowed("files")) continue
            if (force || syncSent[s.peer.id] != h || now - (syncAt[s.peer.id] ?: 0) > 120) { syncSent[s.peer.id] = h; syncAt[s.peer.id] = now; s.c.send(msg) }
        }
        publish()
    }

    private fun onSyncIdx(s: Session, m: JSONObject) {
        val fs = fsync ?: return
        fs.plan(FolderSync.idxFrom(m), System.currentTimeMillis() / 1000).forEach { s.c.send(json("t" to "sync_get", "n" to it)) }
        publish()
    }

    private fun onSyncGet(s: Session, m: JSONObject) {
        val (f, e) = fsync?.path(m.optString("n")) ?: return
        pool.execute { runCatching { f.inputStream().use { sendFileX(s.peer.id, f.name, e.s, it, "", false, "", true, json("sync" to true, "srel" to e.n, "mtime" to e.m)) } } }
    }

    // ---------- ciclo de vida ----------

    fun start() {
        if (!running.compareAndSet(false, true)) return
        pool.execute { listenLoop() }
        pool.execute { dialLoop() }
        pool.execute { upgradeLoop() }
        pool.execute { while (running.get()) { runCatching { automationTick() }; Thread.sleep(5000) } }
    }

    fun stop() {
        running.set(false)
        runCatching { server?.close() }
        sessions.values.forEach { it.c.close() }
    }

    private fun listenLoop() {
        while (running.get()) {
            try {
                val ss = id.sslContext.serverSocketFactory.createServerSocket() as SSLServerSocket
                ss.reuseAddress = true
                ss.bind(InetSocketAddress(listenPort))
                ss.needClientAuth = true
                server = ss
                while (running.get()) {
                    val s = ss.accept() as SSLSocket
                    pool.execute {
                        try { serve(FrameConn(s, false), null) } catch (e: Exception) { runCatching { s.close() } }
                    }
                }
            } catch (e: Exception) {
                plat.log("listen: $e")
                Thread.sleep(3000)
            }
        }
    }

    private fun dialLoop() {
        while (running.get()) {
            for (p in peers.values) {
                if (sessions.containsKey(p.id) || !dialing.add(p.id)) continue
                pool.execute {
                    try {
                        for (addr in candidates(p)) {
                            val c = runCatching { dial(addr.first, addr.second) }.getOrNull() ?: continue
                            if (c.peerFp != p.fp) { c.close(); continue }
                            serve(c, null)
                            break
                        }
                    } finally { dialing.remove(p.id) }
                }
            }
            Thread.sleep(6000)
        }
    }

    /** Fuerza reintento inmediato (p. ej. al cambiar de red). */
    fun kick() { pool.execute { /* el bucle reintenta solo */ } }

    /**
     * Si ya hay sesión pero quedó por Tailscale (a veces más lenta, por relé DERP) y hay un
     * candidato de LAN disponible, intenta pasar a la LAN. No corta nada a mano: register()
     * reemplaza la sesión vieja sola, y los envíos en curso se reanudan solos sobre la nueva
     * conexión (misma lógica que ya usa una reconexión normal).
     */
    private val lastUpgrade = ConcurrentHashMap<String, Long>()
    private fun upgradeLoop() {
        while (running.get()) {
            Thread.sleep(20_000)
            val todo = peers.values.filter { p ->
                val s = sessions[p.id]
                s != null && p.id !in dialing && isTs(s.c.remoteIp) &&
                    System.currentTimeMillis() - (lastUpgrade[p.id] ?: 0L) > 45_000
            }
            for (p in todo) {
                lastUpgrade[p.id] = System.currentTimeMillis()
                if (!dialing.add(p.id)) continue
                pool.execute {
                    try {
                        for ((host, port) in candidates(p)) {
                            if (isTs(host)) continue // solo candidatos de LAN: a Tailscale ya estamos conectados
                            val c = runCatching { dial(host, port) }.getOrNull() ?: continue
                            if (c.peerFp != p.fp) { c.close(); continue }
                            serve(c, null)
                            break
                        }
                    } finally { dialing.remove(p.id) }
                }
            }
        }
    }

    private fun isTs(ip: String): Boolean {
        val p = ip.split(".").mapNotNull { it.toIntOrNull() }
        return p.size == 4 && p[0] == 100 && p[1] in 64..127
    }

    private fun candidates(p: Peer): List<Pair<String, Int>> {
        val out = LinkedHashSet<String>()
        disc[p.id]?.let { out.add(it.addr) }
        p.addrs.filter { !isTs(it) }.forEach { out.add(it) }
        p.addrs.filter { isTs(it) }.forEach { out.add(it) }
        val port = disc[p.id]?.port ?: p.port
        return out.map { it to port }
    }

    /** Motivo legible del último intento de conexión fallido (para mostrarlo en pantalla). */
    @Volatile var lastDialError = ""

    private fun why(t: Throwable): String {
        val m = t.message ?: ""
        return when {
            m.contains("ECONNREFUSED") || m.contains("refused", true) -> "el otro equipo rechazó la conexión: Syncro no está abierto o fue detenido ahí (ábrelo y desactiva el ahorro de batería para Syncro)"
            m.contains("EHOSTUNREACH") || m.contains("No route to host", true) || t is java.net.NoRouteToHostException -> "sin ruta hasta ese equipo: el router no deja que los equipos se vean entre sí (aislamiento de clientes/AP isolation) o están en redes distintas"
            m.contains("ENETUNREACH") -> "red inalcanzable: revisa que ambos usen el mismo Wi‑Fi (no datos móviles ni VPN)"
            m.contains("ETIMEDOUT") || t is java.net.SocketTimeoutException || m.contains("after 4000ms") -> "sin respuesta en 4 s: el equipo está dormido o el router bloquea la conexión entre equipos (aislamiento de clientes). Abre Syncro en el otro equipo"
            t is java.net.UnknownHostException -> "dirección inválida"
            t is javax.net.ssl.SSLException -> "falló la conexión segura (¿versiones muy distintas de Syncro?)"
            else -> m.ifBlank { t.javaClass.simpleName }
        }
    }

    /** Conecta o devuelve el motivo del fallo. */
    private fun dialWhy(host: String, port: Int): Pair<FrameConn?, String> =
        runCatching { dial(host, port) }.fold({ it to "" }, { null to "$host: ${why(it)}" })

    private fun dial(host: String, port: Int): FrameConn {
        val s = id.sslContext.socketFactory.createSocket() as SSLSocket
        s.connect(InetSocketAddress(host, port), 4000)
        return FrameConn(s, true)
    }

    private fun hello() = json("t" to "hello", "id" to id.id, "name" to settings.name, "platform" to "android", "model" to plat.model,
        "ver" to Proto.VER, "app" to plat.appVersion, "appCode" to plat.appCode, "addrs" to JSONArray(plat.localAddrs()), "port" to listenPort,
        "caps" to json("screen" to true, "control" to (settings.allowControl && plat.canBeControlled()), "clip" to true, "files" to true,
            "kvmTarget" to true, "clipImg" to true, "cmds" to true, "rpc" to true, "resume" to true, "rl" to true, "cam" to true, "h264" to true, "photo" to true, "sync" to true, "tvrelay" to true))

    // ---------- sesión ----------

    @Volatile var pairUntil = 0L
    fun pairingOpen() = System.currentTimeMillis() < pairUntil
    fun pairingLeft() = ((pairUntil - System.currentTimeMillis()) / 1000).toInt().coerceAtLeast(0)
    fun openPairing(sec: Int = 180) { pairUntil = System.currentTimeMillis() + sec * 1000L; logAct("", "Ventana de vinculación abierta", "$sec s") }
    fun closePairing() { pairUntil = 0 }
    fun visibleOnLan() = ext.d.showOnLan || pairingOpen()
    private fun knownFp(fp: String) = peers.values.any { it.fp == fp }
    private fun liveToken() = tokens.values.any { it > System.currentTimeMillis() }

    private fun serve(c: FrameConn, pairReq: JSONObject?) {
        try {
            if (pairReq == null && !knownFp(c.peerFp) && !pairingOpen() && !liveToken()) {
                // Modo privado: un equipo desconocido no recibe ni el nombre de este equipo.
                logAct("", "Conexión bloqueada", "equipo no vinculado")
                runCatching { c.send(json("t" to "pair_deny", "why" to "private")) }
                return
            }
            c.send(hello())
            c.setReadTimeout(20_000)
            val f = c.read()
            if (f.type != Proto.JSON) return
            val h = JSONObject(String(f.data))
            if (h.optString("t") == "pair_deny" && h.optString("why") == "private") { toast("Ese equipo está en modo privado: en él pulsa «Permitir vincular» o usa el QR."); return }
            if (h.optString("t") != "hello") return
            val pid = h.getString("id")
            var p = peers[pid]
            if (p == null || p.fp != c.peerFp) {
                if (pairReq != null) c.send(pairReq)
                if (!pairPhase(c, h, pairReq != null)) return
                p = peers[pid] ?: return
            }
            c.setReadTimeout(0)
            updateFromHello(p, h, c)
            val s = Session(p, c, if (c.outgoing) id.id else pid)
            if (!register(s)) return
            try {
                c.send(json("t" to "status", "s" to plat.status().toJson()))
                pool.execute { keepalive(s) }
                publish()
                while (!c.isClosed) {
                    val fr = c.read()
                    when (fr.type) {
                        Proto.JSON -> runCatching { handle(s, JSONObject(String(fr.data))) }.onFailure { plat.log("handle: $it") }
                        Proto.CHUNK -> onChunk(s, fr.data)
                        Proto.SCREEN -> if (_state.value.viewing == p.id) frames.tryEmit(fr.data)
                    }
                }
            } finally { unregister(s) }
        } catch (e: Exception) {
            plat.log("serve: $e")
        } finally { c.close() }
    }

    private fun updateFromHello(p: Peer, h: JSONObject, c: FrameConn) {
        p.name = h.optString("name", p.name); p.platform = h.optString("platform", p.platform); p.model = h.optString("model", p.model)
        h.optJSONObject("caps")?.let { p.caps = it }
        h.optString("app").takeIf { it.isNotEmpty() }?.let { p.ver = it }
        h.optJSONArray("macs")?.let { a -> p.macs = List(a.length()) { a.getString(it) } }
        if (h.optInt("port") > 0) p.port = h.optInt("port")
        val addrs = mutableListOf<String>()
        if (c.remoteIp.isNotEmpty() && !c.remoteIp.startsWith("127.")) addrs.add(c.remoteIp)
        h.optJSONArray("addrs")?.let { a -> for (i in 0 until a.length()) a.getString(i).let { if (it !in addrs) addrs.add(it) } }
        if (c.remoteIp.startsWith("127.")) addrs.add(c.remoteIp)
        p.addrs.filter { isTs(it) && it !in addrs }.forEach { addrs.add(it) }
        p.addrs = addrs
        p.lastSeen = System.currentTimeMillis() / 1000
        savePeers()
    }

    private fun register(s: Session): Boolean {
        synchronized(sessions) {
            val old = sessions[s.peer.id]
            if (old != null && !old.c.isClosed) {
                if (old.initiator != s.initiator && old.initiator < s.initiator) return false
                old.c.close()
            }
            sessions[s.peer.id] = s
        }
        syncSent.remove(s.peer.id); pool.execute { runCatching { Thread.sleep(1500); syncRound(false) } }
        return true
    }

    private fun unregister(s: Session) {
        synchronized(sessions) { if (sessions[s.peer.id] === s) sessions.remove(s.peer.id) }
        for ((x, r) in s.recv) {
            s.recv.remove(x)
            runCatching { r.f.out.close() }
            if (r.f.partial != null && !r.upd) setTransfer(r.tid) { it.copy(state = "pausa") }
            else { plat.fileReceived(r.f, s.peer.name, false, false); setTransfer(r.tid) { it.copy(state = "error") } }
        }
        if (_state.value.kvmFrom == s.peer.id) { plat.kvmLeave(); _state.update { it.copy(kvmFrom = null) } }
        if (_state.value.sharingTo == s.peer.id) stopSharing()
        publish()
    }

    private fun keepalive(s: Session) {
        var n = 0
        while (!s.c.isClosed) {
            Thread.sleep(if (ext.d.saver) 40_000 else 15_000) // ahorro de batería: menos sondeos
            if (!s.c.send(json("t" to "ping", "ts" to System.currentTimeMillis()))) break
            if (++n % (if (ext.d.saver) 4 else 2) == 0) s.c.send(json("t" to "status", "s" to plat.status().toJson()))
        }
    }

    private fun session(pid: String) = sessions[pid]?.takeIf { !it.c.isClosed }

    private fun broadcast(m: JSONObject, except: String? = null) {
        sessions.values.filter { it.peer.id != except }.forEach { s -> pool.execute { s.c.send(m) } }
    }

    // ---------- vinculación ----------

    fun newPairToken(): String = Identity.randomHex(12).also { tokens[it] = System.currentTimeMillis() + 10 * 60_000 }

    fun pairUri(token: String): String {
        val n = URLEncoder.encode(settings.name, "UTF-8")
        return "syncro://pair?id=${id.id}&n=$n&fp=${id.fp}&a=${plat.localAddrs().joinToString(",")}&p=$listenPort&t=$token&pl=android"
    }

    private fun pairPhase(c: FrameConn, h: JSONObject, initiator: Boolean): Boolean {
        c.setReadTimeout(90_000)
        while (true) {
            val f = c.read()
            if (f.type != Proto.JSON) return false
            val m = JSONObject(String(f.data))
            when (m.optString("t")) {
                "pair_req" -> {
                    val tok = m.optString("token")
                    val ok = if (tok.isNotEmpty()) {
                        val exp = tokens.remove(tok); exp != null && exp > System.currentTimeMillis()
                    } else if (m.optBoolean("sas")) {
                        if (!pairingOpen()) { logAct("", "Vinculación bloqueada", h.optString("name")); c.send(json("t" to "pair_deny", "why" to "private")); return false }
                        askUser(h, Identity.sas(id.fp, c.peerFp))
                    } else false
                    if (!ok) { c.send(json("t" to "pair_deny")); return false }
                    addPeer(h, c.peerFp)
                    c.send(json("t" to "pair_ok"))
                    plat.notify("Syncro", "Vinculado con ${h.optString("name")}")
                    return true
                }
                "pair_ok" -> { if (!initiator) return false; addPeer(h, c.peerFp); toast("Vinculado con ${h.optString("name")}"); return true }
                "pair_deny" -> { toast(if (m.optString("why") == "private") "Ese equipo está en modo privado: en él pulsa «Permitir vincular» o usa el QR." else "Vinculación rechazada"); return false }
            }
        }
    }

    private fun addPeer(h: JSONObject, fp: String) {
        peers[h.getString("id")] = Peer(h.getString("id"), h.optString("name"), h.optString("platform"), h.optString("model"), fp)
        savePeers()
    }

    private fun askUser(h: JSONObject, code: String): Boolean {
        val pid = h.getString("id")
        val ans = arrayOf<Boolean?>(null)
        val latch = CountDownLatch(1)
        prompts[pid] = PairPrompt(pid, h.optString("name"), h.optString("platform"), code) to ans
        promptLatch[pid] = latch
        publish()
        plat.notify("Solicitud de vinculación", "${h.optString("name")} · código $code")
        latch.await(80, TimeUnit.SECONDS)
        prompts.remove(pid); promptLatch.remove(pid)
        publish()
        return ans[0] == true
    }

    fun answerPrompt(pid: String, ok: Boolean) {
        prompts[pid]?.second?.set(0, ok)
        promptLatch[pid]?.countDown()
    }

    /** Vincula usando los datos de un QR syncro://pair?... */
    fun pairWithUri(uri: String, done: (Boolean, String) -> Unit) {
        pool.execute {
            try {
                val q = uri.substringAfter("?").split("&").associate { it.substringBefore("=") to java.net.URLDecoder.decode(it.substringAfter("=", ""), "UTF-8") }
                val fp = q["fp"] ?: throw IllegalArgumentException("QR inválido")
                val port = q["p"]?.toIntOrNull() ?: Proto.PORT
                val addrs = (q["a"] ?: "").split(",").filter { it.isNotBlank() }.sortedBy { if (isTs(it)) 1 else 0 }
                var c: FrameConn? = null
                val why = ArrayList<String>()
                for (a in addrs) { val r = dialWhy(a, port); c = r.first; if (c != null) break; why += r.second }
                if (c == null) {
                    lastDialError = why.joinToString("\n")
                    throw IllegalStateException("No se pudo conectar:\n" + (lastDialError.ifBlank { "el código no trae direcciones" }))
                }
                if (c.peerFp != fp) { c.close(); throw SecurityException("La huella no coincide con el QR") }
                done(true, q["n"] ?: "")
                serve(c, json("t" to "pair_req", "token" to q["t"]))
            } catch (e: Exception) { done(false, e.message ?: "Error") }
        }
    }

    /** Vinculación por código (equipo detectado o IP). */
    fun pairWithAddr(host: String, port: Int = Proto.PORT, done: (String?) -> Unit) {
        pool.execute {
            val (c, why) = dialWhy(host, port)
            if (c == null) { lastDialError = why; logAct("", "Vinculación fallida", why); done(null); return@execute }
            val code = Identity.sas(id.fp, c.peerFp)
            done(code)
            _state.update { it.copy(pairCode = code) }
            serve(c, json("t" to "pair_req", "sas" to true))
            _state.update { it.copy(pairCode = null) }
        }
    }

    fun unpair(pid: String) {
        val s = session(pid)
        peers.remove(pid); savePeers(); publish()
        async { s?.let { it.c.send(json("t" to "unpair")); it.c.close() } }
    }

    fun onDiscovered(d: Discovered) {
        if (d.id == id.id) return
        disc[d.id] = d; discSeen[d.id] = System.currentTimeMillis()
        if (!peers.containsKey(d.id)) publish()
    }

    // ---------- mensajes ----------

    private fun handle(s: Session, m: JSONObject) {
        val p = s.peer
        when (m.optString("t")) {
            "ping" -> s.c.send(json("t" to "pong", "ts" to m.opt("ts")))
            "pong" -> m.optLong("ts").takeIf { it > 0 }?.let { s.rtt = System.currentTimeMillis() - it; slowCheck(s); publish() }
            "clip_img" -> if (p.allowed("clip")) onClipImage(s, m)
            "rpc" -> onRpc(s, m)
            "rpc_res" -> rpcWait.remove(m.optString("id"))?.invoke(m)
            "rl" -> m.optJSONArray("items")?.let { a ->
                val items = List(a.length()) { RLItem.from(a.getJSONObject(it)) }
                if (rlMerge(items)) broadcast(m, p.id)
            }
            "file_resume" -> s.resume[m.optInt("xid")]?.offer(m.optLong("off"))
            "cmd" -> {
                val c = m.optString("c")
                when {
                    c == "photo_back" || c == "photo_front" -> when {
                        !settings.allowControl || !p.allowed("control") -> s.c.send(json("t" to "cmd_res", "c" to c, "ok" to false, "reason" to "permiso"))
                        !ext.d.allowRemotePhoto -> { logAct(p.name, "foto bloqueada", c); s.c.send(json("t" to "cmd_res", "c" to c, "ok" to false, "reason" to "fotos_off")) }
                        else -> { logAct(p.name, "foto remota", if (c == "photo_front") "frontal" else "trasera"); plat.remotePhoto(c == "photo_front", p.id, m.optString("arg").substringBefore("|").toIntOrNull()?.coerceIn(1, 10) ?: 1, m.optString("arg").substringAfter("|", "")); s.c.send(json("t" to "cmd_res", "c" to c, "ok" to true)) }
                    }
                    c == "video_back" || c == "video_front" -> when {
                        !settings.allowControl || !p.allowed("control") -> s.c.send(json("t" to "cmd_res", "c" to c, "ok" to false, "reason" to "permiso"))
                        !ext.d.allowRemotePhoto -> { logAct(p.name, "video bloqueado", c); s.c.send(json("t" to "cmd_res", "c" to c, "ok" to false, "reason" to "fotos_off")) }
                        else -> {
                            logAct(p.name, "video remoto", if (c == "video_front") "frontal" else "trasera")
                            plat.remoteVideo(c == "video_front", m.optString("arg").toIntOrNull() ?: 8, p.id)
                            s.c.send(json("t" to "cmd_res", "c" to c, "ok" to true))
                        }
                    }
                    c == "cam_start" || c == "cam_stop" -> if (settings.allowControl && p.allowed("control")) { logAct(p.name, "cámara", c); plat.camera(c == "cam_start", p.id); s.c.send(json("t" to "cmd_res", "c" to c, "ok" to true)) } else s.c.send(json("t" to "cmd_res", "c" to c, "ok" to false, "reason" to "permiso"))
                    !settings.allowControl || !p.allowed("control") -> { inputError(s, "permiso"); logAct(p.name, "denegado", c); s.c.send(json("t" to "cmd_res", "c" to c, "ok" to false, "reason" to "permiso")) }
                    c in SENSITIVE && ext.d.confirmSensitive -> { logAct(p.name, "rechazado", c); s.c.send(json("t" to "cmd_res", "c" to c, "ok" to false, "reason" to "rechazado")) }
                    c in NEEDS_ACCESS && !plat.canBeControlled() -> { inputError(s, "accesibilidad"); s.c.send(json("t" to "cmd_res", "c" to c, "ok" to false, "reason" to "accesibilidad")) }
                    else -> pool.execute {
                        if (c !in QUIET_CMDS) logAct(p.name, "comando", c)
                        val r = plat.command(c, m.optString("arg"))
                        s.c.send(json("t" to "cmd_res", "c" to c, "ok" to (r.isEmpty() || r.startsWith("aviso:")), "reason" to r))
                        // el cambio de estado tarda un instante en reflejarse: se reenvía el estado fresco a quien lo pidió
                        runCatching { Thread.sleep(700); s.c.send(json("t" to "status", "s" to plat.status().toJson())) }
                    }
                }
            }
            "upd_info" -> {
                val code = m.optInt("code")
                if (code > plat.appCode && (state.value.update?.code ?: 0) <= code) {
                    _state.update { it.copy(update = UpdateInfo(m.optString("v"), code, "Disponible desde ${p.name}. Se instala sin internet.", "", "", m.optLong("size"), p.id, p.name)) }
                    plat.notify("Syncro ${m.optString("v")} disponible", "Tu PC tiene la nueva versión. Ábrela en Ajustes → Actualizaciones.")
                }
            }
            "apps_req" -> if (settings.allowControl && p.allowed("control")) pool.execute { s.c.send(json("t" to "apps", "list" to plat.listApps())) }
            "apps" -> {
                val a = m.optJSONArray("list") ?: JSONArray()
                val list = List(a.length()) { a.getJSONObject(it).let { o -> RemoteApp(o.optString("id"), o.optString("name"),
                    o.optString("icon").takeIf { ic -> ic.isNotEmpty() }?.let { ic -> runCatching { java.util.Base64.getDecoder().decode(ic) }.getOrNull() },
                    o.optBoolean("locked"), o.optInt("limit")) } }
                _state.update { it.copy(apps = it.apps + (p.id to list)) }
            }
            "wins" -> {
                val a = m.optJSONArray("list") ?: JSONArray()
                val list = List(a.length()) { a.getJSONObject(it).let { o -> RemoteWin(o.optString("id"), o.optString("title"), o.optString("app")) } }
                _state.update { it.copy(wins = it.wins + (p.id to list)) }
            }
            "media" -> {
                val mi = MediaInfo(m.optString("title"), m.optString("artist"), m.optString("app"), m.optBoolean("playing"), m.optLong("pos"), m.optLong("dur"),
                    m.optString("art").takeIf { it.isNotEmpty() }?.let { runCatching { java.util.Base64.getDecoder().decode(it) }.getOrNull() })
                _state.update { it.copy(media = if (mi.title.isEmpty() && !mi.playing) it.media - p.id else it.media + (p.id to mi)) }
            }
            "notif_act" -> plat.notifAction(m.optString("key"), m.optInt("i"), m.optString("text"))
            "notif_dismiss" -> plat.notifDismiss(m.optString("key"))
            "hello" -> { updateFromHello(p, m, s.c); publish() }
            "status" -> { val n = DevStatus.from(m.optJSONObject("s")); batteryAlert(p, p.status, n); p.status = n; publish() }
            "clip" -> {
                val t = m.optString("text"); if (t.isEmpty() || !p.allowed("clip")) return
                val (k, w) = clipKey(m, "t", t.toByteArray()); if (clipDup(k, w)) return // ya lo vimos: ni copiar ni reenviar
                clipDup("t:" + Identity.sha256Hex(t.toByteArray()).take(16), 15_000) // ignora el eco local del portapapeles
                if (!m.has("cid")) m.put("cid", newCid())
                lastClip = t
                if (settings.clipSync) plat.setClipboard(t)
                addClip(ClipItem(t, p.name, now()))
                broadcast(m, p.id)
            }
            "notif" -> if (p.allowed("notif")) synchronized(notifs) {
                notifs.removeAll { it.key == m.optString("key") && it.fromId == p.id }
                val acts = m.optJSONArray("actions")?.let { a -> List(a.length()) { a.getJSONObject(it).let { o -> NotifAction(o.optInt("i"), o.optString("t"), o.optBoolean("r")) } } } ?: emptyList()
                notifs.add(0, NotifItem(m.optString("key"), m.optString("app"), m.optString("title"), m.optString("text"), p.name, p.id, now(), acts))
                if (notifs.size > 100) notifs.removeAt(notifs.lastIndex)
            }.also { publish() }
            "notif_rm" -> { synchronized(notifs) { notifs.removeAll { it.key == m.optString("key") && it.fromId == p.id } }; publish() }
            "sync_idx" -> if (p.allowed("files")) onSyncIdx(s, m)
            "sync_get" -> if (p.allowed("files")) onSyncGet(s, m)
            "file_offer" -> if (!p.allowed("files")) { s.c.send(json("t" to "file_cancel", "xid" to m.optInt("xid"), "by" to "recv", "why" to "Este teléfono no permite recibir archivos de ti (permiso «archivos» desactivado)")); logAct(p.name, "denegado", "archivo ${m.optString("name")}") } else onOffer(s, m)
            "file_done" -> onDone(s, m)
            "file_cancel" -> if (m.optString("by") == "recv") { s.cancelled.add(m.optInt("xid")); m.optString("why").takeIf { it.isNotEmpty() }?.let { toast("Envío rechazado: $it") } }
                else s.recv.remove(m.optInt("xid"))?.let { runCatching { it.f.out.close() }; plat.fileReceived(it.f, p.name, false, false); setTransfer(it.tid) { t -> t.copy(state = "cancel") } }
            "open" -> {
                val url = m.optString("url")
                val u = withPosition(url, m.optLong("pos"))
                synchronized(handoffs) { handoffs.add(0, Handoff(m.optString("title"), u, p.name, now(), m.optLong("pos"))); if (handoffs.size > 40) handoffs.removeAt(40) }
                publish()
                if (u.startsWith("http://") || u.startsWith("https://")) plat.openUrl(u, p.name)
            }
            "scr_start" -> {
                if (!settings.allowControl || !p.allowed("control")) { s.c.send(json("t" to "scr_denied")); logAct(p.name, "denegado", "ver pantalla"); return }
                if (_state.value.sharingTo != p.id) logAct(p.name, "ver pantalla")
                _state.update { it.copy(sharingTo = p.id) }
                plat.startScreenShare(p.id, m.optInt("maxW", 1080), m.optInt("q", 60), m.optInt("fps", 12), m.optString("codec", "jpeg"))
            }
            "scr_stop" -> if (_state.value.sharingTo == p.id) stopSharing()
            "scr_info" -> _state.update { st ->
                st.copy(viewInfo = if (m.optInt("w") > 0) m.optInt("w") to m.optInt("h") else st.viewInfo,
                    viewDisplay = m.optInt("display", st.viewDisplay), viewDisplays = m.optInt("displays", st.viewDisplays))
            }
            "scr_denied" -> toast("${p.name} no permite el control remoto")
            "in" -> when {
                !settings.allowControl || !p.allowed("control") -> inputError(s, "permiso")
                !plat.canBeControlled() -> inputError(s, "accesibilidad")
                else -> {
                    val t = System.currentTimeMillis(); if (t - s.lastIn > 30_000) logAct(p.name, "control", "toques y teclado")
                    s.lastIn = t; plat.inject(m)
                }
            }
            "in_err" -> _state.update { it.copy(controlError = p.id to m.optString("reason")) }
            "photo_prev" -> {
                val nm = m.optString("name")
                val b = runCatching { java.util.Base64.getDecoder().decode(m.optString("b64")) }.getOrNull()
                if (b != null && b.size in 1..600_000 && nm.isNotEmpty() && nm.length < 200 && '/' !in nm) {
                    val now = System.currentTimeMillis()
                    _state.update { st -> st.copy(photoPrev = (st.photoPrev.filter { it.name != nm && now - it.ts < 180_000 } + PhotoPrev(nm, p.name, m.optInt("i"), m.optInt("n"), b, now)).takeLast(12)) }
                }
            }
            "cmd_res" -> _state.update { it.copy(cmdResult = CmdResult(p.id, m.optString("c"), m.optBoolean("ok", true), m.optString("reason"))) }
            "kvm_enter" -> { _state.update { it.copy(kvmFrom = p.id) }; plat.kvmEnter(p.id, m.optString("edge"), m.optDouble("y", 0.5)) }
            "kvm_leave" -> { plat.kvmLeave(); _state.update { it.copy(kvmFrom = null) } }
            "unpair" -> { peers.remove(p.id); savePeers(); s.c.close() }
        }
    }

    private fun now() = System.currentTimeMillis() / 1000

    private fun withPosition(u: String, pos: Long): String {
        if (pos <= 0) return u
        if (u.contains("vimeo.com/")) return "$u#t=${pos}s"
        if (u.contains("youtube.com/") || u.contains("youtu.be/")) return u + (if (u.contains("?")) "&" else "?") + "t=$pos"
        return u
    }

    private fun addClip(c: ClipItem) {
        synchronized(clip) { clip.add(0, c); if (clip.size > 40) clip.removeAt(clip.lastIndex) }
        publish()
    }

    // ---------- API para la app ----------

    /** Portapapeles local cambió → enviar a todos. */
    fun localClip(text: String) {
        if (!settings.clipSync || text.isBlank() || text == lastClip) return
        lastClip = text
        if (clipDup("t:" + Identity.sha256Hex(text.toByteArray()).take(16), 15_000)) return // eco de lo que acaba de llegar
        val cid = newCid(); clipDup("c:$cid", 600_000)
        addClip(ClipItem(text, settings.name, now()))
        broadcast(json("t" to "clip", "text" to text, "cid" to cid))
    }

    fun copyFromHistory(text: String) { lastClip = text; plat.setClipboard(text) }

    fun clearHistory(what: String) {
        when (what) {
            "clip" -> synchronized(clip) { clip.clear() }
            "notifs" -> synchronized(notifs) { notifs.clear() }
            "transfers" -> synchronized(transfers) { transfers.clear() }
            "handoffs" -> synchronized(handoffs) { handoffs.clear() }
        }
        publish()
    }

    fun postNotif(key: String, app: String, title: String, text: String, actions: JSONArray = JSONArray()) {
        if (settings.notifSync) broadcast(json("t" to "notif", "key" to key, "app" to app, "title" to title, "text" to text,
            "ts" to System.currentTimeMillis(), "actions" to actions))
    }

    /** Acciones sobre una notificación que vino de otro equipo Android (responder/descartar). */
    fun notifAct(n: NotifItem, i: Int, text: String = "") { val s = session(n.fromId) ?: return; async { s.c.send(json("t" to "notif_act", "key" to n.key, "i" to i, "text" to text)) } }
    fun notifDismiss(n: NotifItem) {
        synchronized(notifs) { notifs.removeAll { it.key == n.key && it.fromId == n.fromId } }; publish()
        val s = session(n.fromId) ?: return; async { s.c.send(json("t" to "notif_dismiss", "key" to n.key)) }
    }

    private val SENSITIVE = setOf("power")
    private val QUIET_CMDS = setOf("vol_up", "vol_down", "play", "next", "prev", "mute")
    private val NEEDS_ACCESS = setOf("lock", "home", "back", "recents", "notifications", "quick", "power", "screenshot", "split", "open_app", "open_app_name",
        "wifi", "bluetooth", "settings", "camera", "internet", "volume_panel")
    private val lastErr = ConcurrentHashMap<String, Long>()
    private fun inputError(s: Session, reason: String) {
        val now = System.currentTimeMillis()
        val k = s.peer.id + "|" + reason
        if (now - (lastErr[k] ?: 0) < 3000) return
        lastErr[k] = now
        s.c.send(json("t" to "in_err", "reason" to reason))
    }
    fun clearControlError() { _state.update { it.copy(controlError = null) } }
    fun clearCmdResult() { _state.update { it.copy(cmdResult = null) } }
    fun clearPhotoPrev() { _state.update { it.copy(photoPrev = emptyList()) } }

    /** Avisa al equipo que pidió algo de que falló (p. ej. la cámara remota no abrió), con la causa. */
    fun sendCmdRes(pid: String, c: String, reason: String) { val s = session(pid) ?: return; async { s.c.send(json("t" to "cmd_res", "c" to c, "ok" to false, "reason" to reason)) } }
    fun sendCmd(pid: String, c: String, arg: String = ""): Boolean { val s = session(pid) ?: return false; async { s.c.send(json("t" to "cmd", "c" to c, "arg" to arg)) }; return true }
    /** Pregunta a los PC vinculados si tienen una versión más nueva de la app. */
    fun requestPeerUpdates() { sessions.values.filter { it.peer.platform == "windows" }.forEach { s -> async { s.c.send(json("t" to "upd_req")) } } }
    fun requestUpdateFrom(pid: String): Boolean { val s = session(pid) ?: return false; async { s.c.send(json("t" to "upd_get")) }; return true }

    fun requestApps(pid: String) { val s = session(pid) ?: return; async { s.c.send(json("t" to "apps_req")) } }
    fun requestWins(pid: String) { val s = session(pid) ?: return; async { s.c.send(json("t" to "wins_req")) } }
    /** Lo que suena en este equipo (título, artista, app, carátula). */
    fun postMedia(m: JSONObject) { m.put("t", "media"); broadcast(m) }

    private fun batteryAlert(p: Peer, prev: DevStatus?, cur: DevStatus?) {
        if (cur == null || cur.bat < 0) return
        val pb = prev?.bat ?: -1
        when {
            !cur.chg && cur.bat <= 15 && (pb < 0 || pb > 15) -> plat.notify("Batería baja en ${p.name}", "Queda ${cur.bat}%. Conéctalo al cargador.")
            cur.chg && cur.bat >= 100 && pb in 0..99 -> plat.notify("${p.name} está cargado", "La batería llegó al 100%.")
        }
    }

    // ---------- Portapapeles de imágenes ----------
    @Volatile private var lastImg = ""
    private fun imgHash(b: ByteArray) = Identity.sha256Hex(b).take(16)

    private fun onClipImage(s: Session, m: JSONObject) {
        val data = runCatching { java.util.Base64.getDecoder().decode(m.optString("data")) }.getOrNull() ?: return
        if (data.isEmpty() || data.size > 5 * 1024 * 1024) return
        val (k, w) = clipKey(m, "i", data); if (clipDup(k, w)) return
        clipDup("i:" + Identity.sha256Hex(data).take(16), 20_000)
        if (!m.has("cid")) m.put("cid", newCid())
        lastImg = imgHash(data)
        val mime = m.optString("mime", "image/png")
        if (settings.clipSync) plat.setClipboardImage(data, mime)
        addClip(ClipItem("", s.peer.name, now(), data, mime))
        broadcast(m, s.peer.id)
    }

    fun localClipImage(data: ByteArray, mime: String) {
        if (!settings.clipSync || data.isEmpty() || data.size > 5 * 1024 * 1024) return
        val h = imgHash(data); if (h == lastImg) return
        lastImg = h
        if (clipDup("i:$h", 20_000)) return
        val cid = newCid(); clipDup("c:$cid", 600_000)
        addClip(ClipItem("", settings.name, now(), data, mime))
        broadcast(json("t" to "clip_img", "mime" to mime, "data" to java.util.Base64.getEncoder().encodeToString(data), "cid" to cid))
    }

    // ---------- Encender el PC (Wake-on-LAN) ----------
    fun wake(pid: String): Boolean {
        val p = peers[pid] ?: return false
        if (p.macs.isEmpty()) return false
        pool.execute {
            val targets = mutableSetOf("255.255.255.255")
            p.addrs.filter { !isTs(it) }.forEach { a -> a.substringBeforeLast('.').let { targets.add("$it.255") } }
            runCatching {
                java.net.DatagramSocket().use { sock ->
                    sock.broadcast = true
                    for (mac in p.macs) {
                        val mb = mac.split(":", "-").map { it.toInt(16).toByte() }.toByteArray()
                        if (mb.size != 6) continue
                        val pkt = ByteArray(102); for (i in 0 until 6) pkt[i] = 0xff.toByte()
                        for (r in 0 until 16) System.arraycopy(mb, 0, pkt, 6 + r * 6, 6)
                        for (t in targets) for (port in intArrayOf(9, 7)) repeat(3) {
                            runCatching { sock.send(java.net.DatagramPacket(pkt, pkt.size, java.net.InetAddress.getByName(t), port)) }
                        }
                    }
                }
            }
        }
        return true
    }

    fun setUpdate(u: UpdateInfo?, progress: String? = null) { _state.update { it.copy(update = u, updateProgress = progress) } }

    fun cancelTransfer(tid: String) {
        cancelFlags.add(tid)
        for (s in sessions.values) for ((x, r) in s.recv) if (r.tid == tid) {
            s.recv.remove(x); runCatching { r.f.out.close() }; plat.fileReceived(r.f, s.peer.name, false, false)
            setTransfer(tid) { it.copy(state = "cancel") }
            async { s.c.send(json("t" to "file_cancel", "xid" to x, "by" to "recv")) }
        }
    }
    private val cancelFlags: MutableSet<String> = ConcurrentHashMap.newKeySet()
    fun removeNotif(key: String) { if (settings.notifSync) broadcast(json("t" to "notif_rm", "key" to key)) }

    fun sendOpen(pid: String, url: String, title: String = "", pos: Long = 0): Boolean {
        val s = session(pid) ?: return false
        async { s.c.send(json("t" to "open", "kind" to "url", "url" to url, "title" to title, "pos" to pos)) }
        return true
    }

    fun sendClipTo(pid: String, text: String) { val s = session(pid) ?: return; async { s.c.send(json("t" to "clip", "text" to text, "cid" to newCid())) } }

    /** 0 = ok, 1 = cancelado, 2 = error de red (se puede reanudar). */
    private fun sendFileX(pid: String, name: String, size: Long, input: InputStream, rel: String, open: Boolean, fid: String, quiet: Boolean = false, extra: JSONObject? = null): Int {
        val s = session(pid) ?: return 2
        val x = xid.incrementAndGet()
        val tid = if (fid.isNotEmpty()) "s$pid-$fid" else "s$pid-$x"
        val md = java.security.MessageDigest.getInstance("SHA-256")
        val t0 = System.currentTimeMillis()
        val offer = json("t" to "file_offer", "xid" to x, "name" to name, "rel" to rel, "size" to size, "open" to open)
        if (quiet) offer.put("quiet", true)
        extra?.keys()?.forEach { k -> offer.put(k, extra.get(k)) }
        val resumable = fid.isNotEmpty() && size > 0
        if (resumable) { offer.put("fid", fid); s.resume[x] = java.util.concurrent.LinkedBlockingQueue() }
        synchronized(transfers) { transfers.removeAll { it.id == tid } }
        addTransfer(Transfer(tid, false, name, s.peer.name, size, 0, "run", ts = now()))
        if (!s.c.send(offer)) return 2
        val buf = ByteArray(256 * 1024)
        var sent = 0L
        if (resumable) {
            val off = s.resume[x]?.poll(2500, java.util.concurrent.TimeUnit.MILLISECONDS) ?: 0L
            s.resume.remove(x)
            if (off in 1 until size) {
                var left = off
                while (left > 0) { val r = input.read(buf, 0, minOf(left, buf.size.toLong()).toInt()); if (r < 0) return 2; md.update(buf, 0, r); left -= r }
                sent = off
            }
        }
        var lastPub = 0L
        try {
            input.use { inp ->
                while (true) {
                    var n = 0
                    while (n < buf.size) { val r = inp.read(buf, n, buf.size - n); if (r < 0) break; n += r }
                    if (x in s.cancelled || cancelFlags.remove(tid)) {
                        if (x !in s.cancelled) s.c.send(json("t" to "file_cancel", "xid" to x))
                        setTransfer(tid) { it.copy(state = "cancel") }; return 1
                    }
                    if (n > 0) {
                        if (!s.c.sendChunk(x, buf, 0, n)) { setTransfer(tid) { it.copy(state = "pausa") }; return 2 }
                        md.update(buf, 0, n)
                        sent += n
                        if (System.currentTimeMillis() - lastPub > 300) {
                            lastPub = System.currentTimeMillis()
                            val sp = sent * 1000 / (lastPub - t0).coerceAtLeast(1)
                            setTransfer(tid) { it.copy(done = sent, speed = sp) }
                        }
                    }
                    if (n < buf.size) break
                }
            }
        } catch (e: Exception) {
            s.c.send(json("t" to "file_cancel", "xid" to x)); setTransfer(tid) { it.copy(state = "error") }; return 1
        }
        s.c.send(json("t" to "file_done", "xid" to x, "size" to sent, "sha256" to md.digest().joinToString("") { "%02x".format(it) }))
        setTransfer(tid) { it.copy(state = "ok", done = sent) }
        return 0
    }

    /** Miniatura instantánea de una foto que aún se está enviando (el PC la muestra al momento). */
    fun sendPhotoPrev(pid: String, name: String, jpg: ByteArray, i: Int, n: Int): Boolean =
        session(pid)?.c?.send(json("t" to "photo_prev", "name" to name, "i" to i, "n" to n, "b64" to java.util.Base64.getEncoder().encodeToString(jpg))) ?: false

    fun sendFile(pid: String, name: String, size: Long, input: InputStream, rel: String = "", open: Boolean = false, quiet: Boolean = false): Boolean =
        sendFileX(pid, name, size, input, rel, open, "", quiet) == 0

    /** Envía con reanudación: si se corta la conexión reintenta hasta 6 veces esperando que el equipo vuelva. */
    private val slowCount = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val slowWarned = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Avisa (una vez cada 10 min) si la conexión con un equipo es lenta de forma sostenida. */
    private fun slowCheck(s: Session) {
        val id = s.peer.id
        if (s.rtt < 250) { slowCount[id] = 0; return }
        val n = (slowCount[id] ?: 0) + 1; slowCount[id] = n
        val last = slowWarned[id] ?: 0L
        if (n >= 3 && System.currentTimeMillis() - last > 600_000) {
            slowWarned[id] = System.currentTimeMillis(); slowCount[id] = 0
            toast("Conexión lenta con ${s.peer.name} (${s.rtt} ms): acércate al router, usa Wi‑Fi de 5 GHz o conecta por Tailscale")
        }
    }

    private val retryable = java.util.concurrent.ConcurrentHashMap<String, () -> Unit>()

    /** Reenvía un envío que falló (botón «Reintentar»). */
    fun retryTransfer(tid: String) {
        val r = retryable.remove(tid) ?: return
        synchronized(transfers) { transfers.removeAll { it.id == tid } }; publish()
        r()
    }

    fun sendFileAsync(pid: String, name: String, size: Long, open: Boolean = false, rel: String = "", quiet: Boolean = false, input: () -> InputStream?) {
        val fid = Ext.uid()
        val again = { sendFileAsync(pid, name, size, open, rel, quiet, input) }
        pool.execute {
            if (session(pid) == null) toast("Equipo desconectado: «$name» se enviará cuando vuelva")
            for (attempt in 0 until 6) {
                val inp = runCatching { input() }.getOrNull() ?: run { toast("No se pudo leer $name"); return@execute }
                val r = sendFileX(pid, name, size, inp, rel, open, fid, quiet)
                if (r != 2) { if (r != 0) retryable["s$pid-$fid"] = again; return@execute }
                var waited = 0
                while (session(pid) == null && waited < 60 && running.get()) { Thread.sleep(500); waited++ }
                if (session(pid) == null) { setTransfer("s$pid-$fid") { it.copy(state = "error") }; toast("No se pudo enviar «$name»: el equipo no volvió a conectarse"); retryable["s$pid-$fid"] = again; return@execute }
            }
            setTransfer("s$pid-$fid") { it.copy(state = "error") }; retryable["s$pid-$fid"] = again; toast("No se pudo enviar «$name» tras varios intentos")
        }
    }

    private fun onOffer(s: Session, m: JSONObject) {
        val x = m.optInt("xid")
        val name = m.optString("name").ifBlank { "archivo" }
        val size = m.optLong("size")
        val upd = m.optBoolean("upd")
        val fid = m.optString("fid")
        if (m.optBoolean("sync")) {
            val fs = fsync ?: run { s.c.send(json("t" to "file_cancel", "xid" to x, "by" to "recv", "why" to "La carpeta sincronizada está desactivada en el teléfono")); return }
            val tmp = File(fs.tmpDir(), "in-$x-" + name.replace('/', '_'))
            val inc = runCatching { IncomingFile(tmp.outputStream(), tmp.absolutePath, name) }.getOrNull()
                ?: run { s.c.send(json("t" to "file_cancel", "xid" to x, "by" to "recv", "why" to "No se pudo escribir en la carpeta sincronizada")); return }
            inc.syncRel = m.optString("srel"); inc.syncM = m.optLong("mtime"); inc.tmp = tmp; inc.quiet = true
            val tid = "r${s.peer.id}-$x"
            s.recv[x] = RecvFile(inc, size, false, tid)
            addTransfer(Transfer(tid, true, "⟳ " + inc.syncRel, s.peer.name, size, 0, "run", "", now()))
            return
        }
        val f = if (upd) plat.createUpdateFile(size)
                else (if (fid.isNotEmpty()) plat.createIncomingPart(name, m.optString("rel"), size, s.peer.id.take(8) + "-" + fid) else null)
                    ?: plat.createIncoming(name, m.optString("rel"), size)
        if (f == null) { s.c.send(json("t" to "file_cancel", "xid" to x, "by" to "recv", "why" to "El teléfono no pudo crear el archivo (¿almacenamiento lleno?)")); return }
        f.quiet = m.optBoolean("quiet")
        val tid = if (fid.isNotEmpty()) "r${s.peer.id}-$fid" else "r${s.peer.id}-$x"
        val rf = RecvFile(f, size, m.optBoolean("open"), tid, upd)
        if (f.partial != null) {
            // Reanudar: re-hashear lo ya recibido y pedir el resto.
            var off = f.offset
            if (off >= size) off = 0
            if (off > 0) runCatching {
                f.partial.inputStream().use { i -> val b = ByteArray(256 * 1024); var left = off
                    while (left > 0) { val r = i.read(b, 0, minOf(left, b.size.toLong()).toInt()); if (r < 0) break; rf.md.update(b, 0, r); left -= r } }
            }.onFailure { off = 0 }
            rf.got = off; rf.off = off
            s.c.send(json("t" to "file_resume", "xid" to x, "off" to off))
        }
        s.recv[x] = rf
        synchronized(transfers) { transfers.removeAll { it.id == tid } }
        addTransfer(Transfer(tid, true, f.displayName, s.peer.name, size, rf.got, "run", f.uri, now()))
    }

    private var lastChunkPub = 0L
    private fun onChunk(s: Session, b: ByteArray) {
        if (b.size < 4) return
        val x = ((b[0].toInt() and 0xff) shl 24) or ((b[1].toInt() and 0xff) shl 16) or ((b[2].toInt() and 0xff) shl 8) or (b[3].toInt() and 0xff)
        val r = s.recv[x] ?: return
        r.f.out.write(b, 4, b.size - 4)
        r.md.update(b, 4, b.size - 4)
        r.got += b.size - 4
        if (System.currentTimeMillis() - lastChunkPub > 300) {
            lastChunkPub = System.currentTimeMillis()
            val sp = (r.got - r.off) * 1000 / (lastChunkPub - r.start).coerceAtLeast(1)
            setTransfer(r.tid) { it.copy(done = r.got, speed = sp) }
        }
    }

    private fun onDone(s: Session, m: JSONObject) {
        val r = s.recv.remove(m.optInt("xid")) ?: return
        runCatching { r.f.out.close() }
        val want = m.optString("sha256")
        val hashOk = want.isEmpty() || r.md.digest().joinToString("") { "%02x".format(it) } == want
        val ok = (r.size <= 0 || r.got == r.size) && hashOk
        setTransfer(r.tid) { it.copy(state = if (ok) "ok" else "error", done = r.got, verified = ok && want.isNotEmpty()) }
        if (r.upd) { plat.updateReceived(r.f, ok); return }
        r.f.tmp?.let { tmp ->
            val placed = ok && fsync?.place(tmp, r.f.syncRel, r.f.syncM) == true
            if (!placed) tmp.delete()
            setTransfer(r.tid) { it.copy(state = if (placed) "ok" else "error") }
            return
        }
        if (r.open && ok) synchronized(handoffs) { handoffs.add(0, Handoff(r.f.displayName, "", s.peer.name, now(), 0, r.f.uri)) }
        plat.fileReceived(r.f, s.peer.name, r.open, ok)
        if (r.f.quiet) _state.update { st -> st.copy(photoPrev = st.photoPrev.filter { it.name != r.f.displayName }) }
        if (r.f.quiet && ok) toast("Foto recibida de ${s.peer.name}: Descargas/Syncro/Fotos")
    }

    private fun addTransfer(t: Transfer) { synchronized(transfers) { transfers.add(0, t); if (transfers.size > 40) transfers.removeAt(transfers.lastIndex) }; publish() }
    private fun setTransfer(tid: String, f: (Transfer) -> Transfer) {
        synchronized(transfers) { val i = transfers.indexOfFirst { it.id == tid }; if (i >= 0) transfers[i] = f(transfers[i]) }
        publish()
    }

    // Pantalla: ver otro equipo
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun viewStart(pid: String, maxW: Int = 1600, display: Int = 0, q: Int = 60): Boolean {
        if (_state.value.viewing != pid) frames.resetReplayCache()
        _state.update { it.copy(viewing = pid, viewInfo = null, viewDisplay = display) }
        val s = session(pid) ?: return false
        async { s.c.send(json("t" to "scr_start", "maxW" to maxW, "q" to q, "fps" to 15, "display" to display)) }
        return true
    }
    fun viewStop() {
        val s = _state.value.viewing?.let { session(it) }
        _state.update { it.copy(viewing = null, viewInfo = null) }
        async { s?.c?.send(json("t" to "scr_stop")) }
    }
    fun sendInput(pid: String, m: JSONObject) { m.put("t", "in"); val s = session(pid) ?: return; async { s.c.send(m) } }

    // Pantalla: compartir la nuestra
    fun sendScreenInfo(pid: String, w: Int, h: Int) { session(pid)?.c?.send(json("t" to "scr_info", "w" to w, "h" to h)) }
    fun sendScreen(pid: String, jpeg: ByteArray): Boolean = session(pid)?.c?.sendScreen(jpeg) ?: false
    fun sendCam(pid: String, jpeg: ByteArray): Boolean = session(pid)?.c?.sendCam(jpeg) ?: false
    fun sendVideo(pid: String, key: Boolean, nal: ByteArray): Boolean = session(pid)?.c?.sendVideo(key, nal) ?: false
    fun camState(pid: String, on: Boolean) { async { session(pid)?.c?.send(json("t" to "cam", "on" to on)) } }
    fun stopSharing() { plat.stopScreenShare(); _state.update { it.copy(sharingTo = null) } }

    // Periféricos compartidos: devolver el cursor al PC
    fun kvmExit(y: Double) {
        _state.value.kvmFrom?.let { session(it) }?.let { s -> async { s.c.send(json("t" to "kvm_exit", "y" to y)) } }
        plat.kvmLeave()
        _state.update { it.copy(kvmFrom = null) }
    }

    fun updateSettings(f: Settings.() -> Unit) {
        settings.f()
        File(dir, "settings.json").writeTextAtomic(settings.toJson().toString())
        broadcast(hello())
        publish()
    }

    fun broadcastStatus() { broadcast(json("t" to "status", "s" to plat.status().toJson())) }

    /** Direcciones IP locales (para buscar televisores en la subred). */
    fun localAddrsForTv(): List<String> = plat.localAddrs()

    fun toast(t: String) { _state.update { it.copy(toast = t) } }
    /** Solo para pruebas de interfaz (capturas con datos de ejemplo). */
    fun debugState(f: (EngineState) -> EngineState) { _state.update(f) }
    fun consumeToast() { _state.update { it.copy(toast = null) } }

    private fun savePeers() {
        runCatching { File(dir, "peers.json").writeTextAtomic(JSONArray(peers.values.map { it.toJson() }).toString()) }
    }

    fun connectedIds(): List<String> = sessions.keys.toList()
    fun isOnline(pid: String) = session(pid) != null

    // ---------- 2.0: permisos, actividad, RPC, leer después, rutinas ----------

    /** Modo invitado: solo archivos y portapapeles; se revoca solo al caducar. hours<=0 → equipo normal. */
    fun setGuest(pid: String, hours: Int) {
        peers[pid]?.let {
            if (hours <= 0) { it.expires = 0; it.perms = emptyMap() }
            else { it.expires = System.currentTimeMillis() / 1000 + hours * 3600L
                it.perms = mapOf("control" to false, "browse" to false, "health" to false, "notif" to false, "files" to true, "clip" to true) }
        }
        savePeers(); publish()
    }

    fun sweepGuests() {
        val now = System.currentTimeMillis() / 1000
        peers.values.filter { it.expires in 1..now }.forEach { logAct(it.id, "invitado caducado", "Se revocó la vinculación temporal"); unpair(it.id) }
    }

    fun setPerm(pid: String, cap: String, on: Boolean) { peers[pid]?.let { it.perms = it.perms + (cap to on) }; savePeers(); publish() }

    fun logAct(peer: String, kind: String, detail: String = "") {
        synchronized(actLog) { actLog.add(0, ActItem(now(), peer, kind, detail)); if (actLog.size > 300) actLog.removeAt(actLog.lastIndex) }
        publish()
    }

    /** Equipos que controlan este teléfono ahora mismo. */
    fun controllers(): List<String> {
        val t = System.currentTimeMillis()
        val out = sessions.values.filter { it.peer.id == _state.value.sharingTo || t - it.lastIn < 4000 }.map { it.peer.name }
        return out.distinct()
    }

    /** Botón de pánico: corta el control remoto y lo desactiva. */
    fun panic() {
        settings.allowControl = false
        File(dir, "settings.json").writeTextAtomic(settings.toJson().toString())
        stopSharing(); plat.kvmLeave()
        sessions.values.forEach { s -> async { s.c.send(json("t" to "scr_denied")); s.c.send(json("t" to "scr_stop")) } }
        logAct("", "panic", "Control remoto desactivado con el botón de pánico")
        broadcast(hello()); publish()
    }

    private fun onRpc(s: Session, m: JSONObject) {
        val rid = m.optString("id"); val op = m.optString("op"); val a = m.optJSONObject("a") ?: JSONObject(); val p = s.peer
        pool.execute {
            val res = json("t" to "rpc_res", "id" to rid, "op" to op)
            val need = when (op) { "fs_roots", "fs_list", "fs_get", "fs_del", "fs_ren", "fs_mkdir", "gallery", "gallery_get" -> "browse"; "health", "diag" -> "health"
                "sms_list", "sms_send" -> "control"; "tv_list", "tv_run" -> "tv"; else -> "" }
            try {
                if (need == "tv") { if (!p.allowed("control")) { logAct(p.name, "denegado", op); throw SecurityException("permiso") } }
                else if (need.isNotEmpty() && (!p.allowed(need) || (need == "browse" && !ext.d.allowBrowse) || (need == "control" && !settings.allowControl))) {
                    logAct(p.name, "denegado", op); throw SecurityException("permiso")
                }
                if (op in setOf("fs_del", "fs_ren") && ext.d.confirmSensitive) throw SecurityException("rechazado")
                if (op != "health" && op != "fs_roots" && op != "tv_list" && op != "tv_run") logAct(p.name, op, a.optString("path", a.optString("id")))
                val r: Any? = when (op) {
                    // relé de TV: otro equipo (fuera de casa, por Tailscale) controla las TV de esta casa a través de este
                    "tv_list" -> Tv.toJson()
                    "tv_run" -> { Tv.exec(a.optString("tv"), a.optString("kind"), a.optString("arg")); JSONObject() }
                    "fs_get", "gallery_get" -> { val d = plat.rpc(op, a.put("_peer", p.id)); d }
                    else -> plat.rpc(op, a)
                }
                res.put("ok", true).put("d", r ?: JSONObject())
            } catch (e: Exception) { res.put("ok", false).put("err", e.message ?: "error") }
            s.c.send(res)
        }
    }

    /** Llama a una operación de otro equipo y espera su respuesta. */
    suspend fun rpc(pid: String, op: String, a: JSONObject = JSONObject()): JSONObject = rpcAny(pid, op, a) as? JSONObject ?: JSONObject()

    /** Como [rpc] pero devuelve el dato tal cual (objeto o lista). */
    suspend fun rpcAny(pid: String, op: String, a: JSONObject = JSONObject(), ms: Long = 25_000): Any =
        kotlinx.coroutines.withTimeout(ms) {
            kotlinx.coroutines.suspendCancellableCoroutine { cont ->
                val s = session(pid)
                if (s == null) { cont.resumeWith(Result.failure(IllegalStateException("Equipo desconectado"))); return@suspendCancellableCoroutine }
                val rid = Ext.uid()
                rpcWait[rid] = { res ->
                    if (res.optBoolean("ok")) cont.resumeWith(Result.success(res.opt("d") ?: JSONObject()))
                    else cont.resumeWith(Result.failure(Exception(when (val e = res.optString("err")) {
                        "permiso" -> "Ese equipo no te da permiso para eso."; "rechazado" -> "El equipo rechazó la acción."; else -> e })))
                }
                cont.invokeOnCancellation { rpcWait.remove(rid) }
                async { s.c.send(json("t" to "rpc", "id" to rid, "op" to op, "a" to a)) }
            }
        }

    // Leer después (sincronizado entre equipos; gana el más reciente)
    fun rlMerge(items: List<RLItem>): Boolean {
        var changed = false
        ext.update { x ->
            val map = x.readLater.associateBy { it.id }.toMutableMap()
            for (it in items) { if (it.id.isEmpty()) continue; val cur = map[it.id]; if (cur == null || it.ts > cur.ts) { map[it.id] = it; changed = true } }
            x.copy(readLater = map.values.sortedByDescending { it.ts })
        }
        if (changed) publish()
        return changed
    }
    private fun secs() = System.currentTimeMillis() / 1000
    private fun rlSend(items: List<RLItem>) = broadcast(json("t" to "rl", "items" to JSONArray(items.map { it.toJson() })))
    fun rlAdd(url: String, title: String = "", pos: Long = 0) {
        val it0 = RLItem(Ext.uid(), url, title, pos = pos, ts = secs(), from = settings.name)
        rlMerge(listOf(it0)); rlSend(listOf(it0))
        pool.execute {
            val pv = Preview.fetch(url)
            if (pv.title.isNotEmpty() || pv.img.isNotEmpty()) {
                val it1 = it0.copy(title = it0.title.ifEmpty { pv.title }, desc = pv.desc, img = pv.img, ts = secs() + 1)
                rlMerge(listOf(it1)); rlSend(listOf(it1))
            }
        }
    }
    fun rlUpdate(id: String, f: (RLItem) -> RLItem) {
        val cur = ext.d.readLater.firstOrNull { it.id == id } ?: return
        val n = f(cur).copy(ts = maxOf(secs(), cur.ts + 1)); rlMerge(listOf(n)); rlSend(listOf(n))
    }

    // Rutinas, botones y disparadores
    fun runLocal(c: String, arg: String = "") { pool.execute { when (c) { "open_url" -> plat.openUrl(arg, ""); else -> plat.command(c, arg) } } }
    fun runStep(st: AStep) {
        when {
            st.dev.isEmpty() || st.dev == "local" -> runLocal(st.c, st.arg)
            st.dev.startsWith("tv:") -> Tv.run(st.dev.removePrefix("tv:"), st.c, st.arg)
            st.c == "open_url" -> sendOpen(st.dev, st.arg)
            else -> sendCmd(st.dev, st.c, st.arg)
        }
        if (st.wait > 0) Thread.sleep(st.wait.toLong())
    }
    fun runRoutine(id: String) {
        val r = ext.d.routines.firstOrNull { it.id == id } ?: return
        logAct("", "rutina", r.name)
        pool.execute { r.steps.forEach { runStep(it) } }
    }
    fun runButton(b: AButton) = when (b.kind) {
        "routine" -> runRoutine(b.arg)
        "keys" -> pool.execute { runStep(AStep(b.dev, "keys", b.arg)) }
        "app" -> pool.execute { runStep(AStep(b.dev, "open_app_name", b.arg)) }
        "url" -> pool.execute { runStep(AStep(b.dev, "open_url", b.arg)) }
        else -> pool.execute { runStep(AStep(b.dev, b.arg.substringBefore("|"), b.arg.substringAfter("|", ""))) }
    }
    fun runFavorite(id: String) { ext.d.buttons.firstOrNull { it.id == id }?.let { runButton(it) } }

    private var prevOnline = emptySet<String>()
    private var prevBat = mapOf<String, Int>()
    private var prevAc = -1
    private var prevSsid = "\u0000"
    private var lastMin = ""
    private var firstTick = true
    /** Se llama cada pocos segundos: evalúa los disparadores. */
    fun automationTick() {
        val x = ext.d
        if (x.triggers.none { it.enabled }) { firstTick = false; return }
        val onl = sessions.keys.toSet()
        val bat = sessions.values.mapNotNull { s -> s.peer.status?.bat?.takeIf { it >= 0 }?.let { s.peer.id to it } }.toMap()
        val st = plat.status(); val ac = if (st.chg) 1 else 0
        val ssid = plat.wifiName()
        val now = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date())
        for (t in x.triggers) {
            if (!t.enabled || t.routine.isEmpty()) continue
            val fire = when (t.on) {
                "startup" -> firstTick
                "time" -> now != lastMin && now == t.arg
                "peer_online" -> t.arg in onl && t.arg !in prevOnline && !firstTick
                "peer_offline" -> t.arg !in onl && t.arg in prevOnline
                "peer_battery" -> (bat[t.arg] ?: 101) <= t.n && (prevBat[t.arg] ?: 0) > t.n
                "ac_on" -> ac == 1 && prevAc == 0
                "ac_off" -> ac == 0 && prevAc == 1
                "wifi_on" -> ssid == t.arg && prevSsid != t.arg && prevSsid != "\u0000"
                "wifi_off" -> ssid != t.arg && prevSsid == t.arg
                else -> false
            }
            if (fire) runRoutine(t.routine)
        }
        lastMin = now; prevOnline = onl; prevBat = bat; prevAc = ac; prevSsid = ssid; firstTick = false
    }

    /** Respaldo cifrado (envoltorio SYBK1, igual que en Windows). Contiene identidad, vinculaciones, ajustes y datos de Syncro. */
    fun exportBackup(pass: String): ByteArray {
        val files = JSONObject()
        fun add(rel: String, f: File) { if (f.isFile) files.put(rel, android.util.Base64.encodeToString(f.readBytes(), android.util.Base64.NO_WRAP)) }
        File(dir, "identity").listFiles()?.forEach { add("identity/" + it.name, it) }
        for (n in listOf("peers.json", "settings.json", "ext.json", "tvs.json", "tv_key.der", "tv_cert.der", "sync.json")) add(n, File(dir, n))
        return Ext.seal(json("files" to files, "platform" to "android").toString().toByteArray(), pass)
    }

    /** Devuelve null si todo fue bien, o el motivo del fallo. Hay que reiniciar la app después. */
    fun importBackup(data: ByteArray, pass: String): String? {
        val plain = Ext.open(data, pass) ?: return "Contraseña incorrecta o archivo dañado"
        val o = runCatching { JSONObject(String(plain)) }.getOrNull() ?: return "Respaldo ilegible"
        if (o.optString("platform") != "android") return "Este respaldo es de otra plataforma"
        val files = o.optJSONObject("files") ?: return "Respaldo vacío"
        for (k in files.keys()) {
            if (k.contains("..")) return "Respaldo no válido"
            val f = File(dir, k); f.parentFile?.mkdirs()
            f.writeBytes(android.util.Base64.decode(files.getString(k), android.util.Base64.NO_WRAP))
        }
        return null
    }

    fun extUpdate(f: (ExtData) -> ExtData) { ext.update(f); publish(); runCatching { app.syncro.svc.SyncroFavWidget.refresh(app.syncro.App.I) } }
    fun isQuietNow(): Boolean = ext.d.let { Ext.inQuiet(java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date()), it.quietFrom, it.quietTo) }

    @Synchronized
    fun publish() {
        val nowMs = System.currentTimeMillis()
        val devs = peers.values.map { p ->
            val ss = session(p.id)
            Device(p.id, p.name, p.platform, p.model, ss != null, p.status, p.addrs.toList(), p.lastSeen,
                p.caps.optBoolean("screen"), p.caps.optBoolean("control"), p.caps.optBoolean("kvmHost"),
                rtt = ss?.rtt ?: -1, via = if (ss == null) "" else if (isTs(ss.c.remoteIp)) "tailscale" else "lan",
                ver = p.ver, canCmd = p.caps.optBoolean("cmds"), displays = p.caps.optInt("displays", 1), canWake = p.macs.isNotEmpty(),
                perms = p.perms, canRpc = p.caps.optBoolean("rpc"), caps = p.caps, expires = p.expires)
        }.sortedWith(compareBy({ !it.online }, { it.name }))
        val d = disc.values.filter { !peers.containsKey(it.id) && nowMs - (discSeen[it.id] ?: 0) < 120_000 }
        _state.update {
            it.copy(myName = settings.name, devices = devs, discovered = d, prompts = prompts.values.map { v -> v.first },
                clip = synchronized(clip) { clip.toList() }, notifs = synchronized(notifs) { notifs.toList() },
                handoffs = synchronized(handoffs) { handoffs.toList() }, transfers = synchronized(transfers) { transfers.toList() },
                x = ext.d, activity = synchronized(actLog) { actLog.toList() }, controlling = controllers())
        }
    }
}
