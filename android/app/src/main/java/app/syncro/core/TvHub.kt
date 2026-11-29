package app.syncro.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * TV propias + TV «vía otro equipo» (relé).
 * Fuera de casa, con la VPN (Tailscale), el teléfono le pide al PC o tablet que quedó en casa que controle la TV de la casa:
 * teléfono ──VPN──▶ equipo de casa ──Wi‑Fi──▶ TV. Ids remotos: «r|<equipo>|<tv>».
 */
object TvHub {
    @Volatile var engine: Engine? = null
    private val _remote = MutableStateFlow<List<TvView>>(emptyList())
    val remote: StateFlow<List<TvView>> = _remote
    private val queues = ConcurrentHashMap<String, ExecutorService>()
    private val pending = ConcurrentHashMap<String, AtomicInteger>()
    private val lastConnect = ConcurrentHashMap<String, Long>()

    fun isRemote(id: String) = id.startsWith("r|")
    private fun split(id: String): Pair<String, String> = id.split("|").let { it.getOrElse(1) { "" } to it.getOrElse(2) { "" } }
    fun rid(peer: String, tv: String) = "r|$peer|$tv"

    /** Equipos en línea que pueden hacer de relé. */
    fun relays(): List<Device> = engine?.state?.value?.devices.orEmpty().filter { it.online && it.canRpc && it.caps.optBoolean("tvrelay") }

    /** Combina TV propias y remotas. Una remota se oculta si es la misma TV (misma IP) que una propia ya conectada. */
    fun merge(local: List<TvView>, remote: List<TvView>): List<TvView> {
        val onlineHosts = local.filter { it.online }.map { it.dev.host }.toSet()
        return local + remote.filter { it.dev.host !in onlineHosts }
    }

    fun parse(peer: Device, a: JSONArray): List<TvView> = (0 until a.length()).map { i ->
        val o = a.getJSONObject(i); val st = o.optJSONObject("st") ?: JSONObject()
        TvView(TvDev(rid(peer.id, o.optString("id")), "${o.optString("name")} · vía ${peer.name}", o.optString("host"), o.optBoolean("paired"), o.optString("mac")),
            o.optBoolean("online"),
            TvState(st.optBoolean("on"), st.optInt("vol"), st.optInt("volMax"), st.optBoolean("muted"), st.optBoolean("hasVol"), st.optString("app"), st.optString("model"), st.optString("vendor")))
    }

    /** Pide la lista a cada relé; las TV emparejadas desconectadas se intentan conectar (como mucho cada 15 s). */
    fun refresh() {
        val e = engine ?: return
        val out = ArrayList<TvView>()
        for (d in relays()) {
            val l = runCatching { runBlocking { e.rpcAny(d.id, "tv_list", JSONObject(), 8_000) } as? JSONArray }.getOrNull() ?: continue
            val views = parse(d, l)
            out += views
            val now = System.currentTimeMillis()
            views.filter { it.dev.paired && !it.online && now - (lastConnect[it.dev.id] ?: 0) > 15_000 }.forEach { lastConnect[it.dev.id] = now; send(it.dev.id, "connect") }
        }
        _remote.value = out
    }

    fun send(id: String, kind: String, arg: String = "") {
        if (!isRemote(id)) { if (kind == "wake") Tv.wake(id) else Tv.send(id, kind, arg); return }
        val e = engine ?: return
        val n = pending.getOrPut(id) { AtomicInteger() }
        if (kind != "connect" && kind != "long_end" && n.get() > 8) return
        n.incrementAndGet()
        queues.getOrPut(id) { Executors.newSingleThreadExecutor { r -> Thread(r, "tv-relay").apply { isDaemon = true } } }.execute {
            val (peer, tv) = split(id)
            try {
                runBlocking { e.rpcAny(peer, "tv_run", JSONObject().put("tv", tv).put("kind", kind).put("arg", arg), 25_000) }
                if (kind != "key" || n.get() <= 1) runCatching { refresh() }
            } catch (ex: Exception) {
                if (kind != "connect" && kind != "long_end") Tv.notify("TV de casa: " + (ex.message ?: "no respondió").let { if (it == "permiso") "ese equipo no te da permiso de control" else it })
            } finally { n.decrementAndGet() }
        }
    }

    fun wake(id: String) = send(id, "wake")

    fun diagnose(id: String, done: (List<Pair<Boolean, String>>) -> Unit) {
        if (!isRemote(id)) { Tv.diagnose(id, done); return }
        Thread {
            val (peer, tv) = split(id); val e = engine
            val dev = e?.state?.value?.devices?.firstOrNull { it.id == peer }
            val out = ArrayList<Pair<Boolean, String>>()
            out += (dev?.online == true) to (if (dev?.online == true) "Equipo de casa conectado: ${dev.name}" + (if (dev.via.isNotEmpty()) " (${dev.via})" else "") else "El equipo de casa no está conectado: debe estar encendido, con Syncro abierto y con la VPN activa")
            if (dev?.online == true) {
                val err = runCatching { runBlocking { e.rpcAny(peer, "tv_run", JSONObject().put("tv", tv).put("kind", "connect"), 25_000) } }.exceptionOrNull()?.message
                out += (err == null) to (err?.let { if (it == "permiso") "${dev.name} no te da permiso de «control» (actívalo en sus permisos para este teléfono)" else "${dev.name} no pudo conectar con la TV: $it" } ?: "La TV responde a través de ${dev.name}")
            }
            runCatching { refresh() }
            done(out)
        }.apply { isDaemon = true }.start()
    }
}
