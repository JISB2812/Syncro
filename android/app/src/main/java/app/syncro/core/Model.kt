package app.syncro.core

import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream

/** JSONObject comparable por contenido: así un estado idéntico no provoca recomposiciones ni emisiones nuevas. */
class StableJson(s: String = "{}") : JSONObject(s) {
    constructor(o: JSONObject?) : this(o?.toString() ?: "{}")
    override fun equals(other: Any?) = other is JSONObject && other.toString() == toString()
    override fun hashCode() = toString().hashCode()
}

data class DevStatus(
    val bat: Int = -1, val chg: Boolean = false, val stFree: Long = 0, val stTotal: Long = 0,
    val ram: Int = -1, val net: String = "", val ts: String = "",
    /** Estado de funciones: torch, vol, muted, ring (0 silencio/1 vibrar/2 sonar), bri, wifi, bt, dnd, screen, locked, play, pcLocked… */
    val sx: JSONObject = StableJson(),
) {
    fun toJson() = json("bat" to bat, "chg" to chg, "stFree" to stFree, "stTotal" to stTotal, "ram" to ram, "net" to net, "ts" to ts, "sx" to sx)
    companion object {
        fun from(o: JSONObject?) = if (o == null) null else DevStatus(
            o.optInt("bat", -1), o.optBoolean("chg"), o.optLong("stFree"), o.optLong("stTotal"),
            o.optInt("ram", -1), o.optString("net"), o.optString("ts"), StableJson(o.optJSONObject("sx")))
    }
}

data class Device(
    val id: String, val name: String, val platform: String, val model: String, val online: Boolean,
    val status: DevStatus?, val addrs: List<String>, val lastSeen: Long,
    val canScreen: Boolean, val canControl: Boolean, val kvmHost: Boolean,
    val rtt: Long = -1, val via: String = "", val ver: String = "", val canCmd: Boolean = false,
    val displays: Int = 1, val canWake: Boolean = false,
    val perms: Map<String, Boolean> = emptyMap(), val canRpc: Boolean = false, val caps: org.json.JSONObject = org.json.JSONObject(),
    val expires: Long = 0,
)

data class Discovered(val id: String, val name: String, val platform: String, val addr: String, val port: Int)
data class PairPrompt(val id: String, val name: String, val platform: String, val code: String)
data class ClipItem(val text: String, val from: String, val ts: Long, val image: ByteArray? = null, val mime: String = "")
data class NotifAction(val i: Int, val title: String, val reply: Boolean)
data class NotifItem(val key: String, val app: String, val title: String, val text: String, val from: String, val fromId: String, val ts: Long,
                     val actions: List<NotifAction> = emptyList())
data class Handoff(val title: String, val url: String, val from: String, val ts: Long, val pos: Long, val localUri: String = "")
data class Transfer(val id: String, val incoming: Boolean, val name: String, val peer: String, val size: Long, val done: Long, val state: String,
                    val uri: String = "", val ts: Long, val speed: Long = 0, val verified: Boolean = false, val start: Long = System.currentTimeMillis())

data class EngineState(
    val myId: String = "", val myName: String = "", val fp: String = "",
    val devices: List<Device> = emptyList(), val discovered: List<Discovered> = emptyList(),
    val prompts: List<PairPrompt> = emptyList(), val clip: List<ClipItem> = emptyList(),
    val notifs: List<NotifItem> = emptyList(), val handoffs: List<Handoff> = emptyList(),
    val transfers: List<Transfer> = emptyList(), val kvmFrom: String? = null,
    val viewing: String? = null, val viewInfo: Pair<Int, Int>? = null, val sharingTo: String? = null,
    val pairCode: String? = null, val toast: String? = null,
    val viewDisplay: Int = 0, val viewDisplays: Int = 1,
    val update: UpdateInfo? = null, val updateProgress: String? = null,
    val apps: Map<String, List<RemoteApp>> = emptyMap(), val wins: Map<String, List<RemoteWin>> = emptyMap(),
    val media: Map<String, MediaInfo> = emptyMap(),
    val controlError: Pair<String, String>? = null,
    val cmdResult: CmdResult? = null,
    val photoPrev: List<PhotoPrev> = emptyList(),
    val x: ExtData = ExtData(), val activity: List<ActItem> = emptyList(), val controlling: List<String> = emptyList(),
)

/** Miniatura de una foto pedida a otro equipo que aún se está recibiendo. */
class PhotoPrev(val name: String, val from: String, val i: Int, val n: Int, val jpg: ByteArray, val ts: Long)

data class CmdResult(val peer: String, val c: String, val ok: Boolean, val reason: String, val ts: Long = System.currentTimeMillis())

data class RemoteApp(val id: String, val name: String, val icon: ByteArray? = null, val locked: Boolean = false, val limitMin: Int = 0)
data class RemoteWin(val id: String, val title: String, val app: String)
data class MediaInfo(val title: String, val artist: String, val app: String, val playing: Boolean, val pos: Long, val dur: Long, val art: ByteArray? = null, val ts: Long = System.currentTimeMillis())

data class UpdateInfo(val version: String, val code: Int, val notes: String, val date: String, val apkSha: String, val apkSize: Long,
                      val from: String = "", val fromName: String = "")

/** Destino de un archivo entrante. */
class IncomingFile(val out: OutputStream, val uri: String, val displayName: String,
                   val partial: java.io.File? = null, val offset: Long = 0, val rel: String = "", val size: Long = 0) {
    /** Foto pedida por el propio usuario: sin notificación del sistema. */
    @Volatile var quiet: Boolean = false
    /** Archivo de la carpeta sincronizada: ruta relativa y fecha original ("" si es un archivo normal). */
    @Volatile var syncRel: String = ""
    @Volatile var syncM: Long = 0
    @Volatile var tmp: java.io.File? = null
}

/** Lo que el motor necesita del sistema (Android o pruebas). */
interface Platform {
    val deviceName: String
    val model: String
    fun status(): DevStatus
    fun localAddrs(): List<String>
    fun setClipboard(text: String)
    fun createIncoming(name: String, rel: String, size: Long): IncomingFile?
    fun fileReceived(f: IncomingFile, from: String, open: Boolean, ok: Boolean)
    fun openUrl(url: String, from: String)
    fun inject(m: JSONObject)
    fun canBeControlled(): Boolean
    fun startScreenShare(peerId: String, maxW: Int, q: Int, fps: Int, codec: String = "jpeg")
    /** Nombre de la red Wi‑Fi actual ("" si no hay o no se puede leer). */
    fun wifiName(): String = ""
    fun stopScreenShare()
    fun kvmEnter(peerId: String, edge: String, y: Double)
    fun kvmLeave()
    fun notify(title: String, text: String)
    fun setClipboardImage(data: ByteArray, mime: String) {}
    fun notifAction(key: String, i: Int, text: String) {}
    fun notifDismiss(key: String) {}
    /** Ejecuta una función; devuelve "" si salió bien o el motivo del fallo. */
    fun command(c: String, arg: String = ""): String = ""
    fun listApps(): org.json.JSONArray = org.json.JSONArray()
    val appCode: Int get() = 0
    fun createUpdateFile(size: Long): IncomingFile? = null
    fun updateReceived(f: IncomingFile, ok: Boolean) {}
    val appVersion: String get() = "dev"
    fun log(msg: String) {}
    /** Operaciones pedidas por otro equipo (explorador, galería, salud…). Devuelve JSONObject/JSONArray o lanza una excepción con el motivo. */
    fun rpc(op: String, a: JSONObject): Any? = throw UnsupportedOperationException("op")
    /** Archivo parcial reanudable (se completa y se mueve a Descargas con fileReceived). */
    fun createIncomingPart(name: String, rel: String, size: Long, key: String): IncomingFile? = null
    fun photoQuery(since: Long, limit: Int): List<Triple<String, String, Long>> = emptyList()
    fun confirm(text: String): Boolean = true
    /** Cámara del teléfono como webcam del otro equipo. */
    fun camera(on: Boolean, peerId: String) {}
    fun remotePhoto(front: Boolean, peerId: String, count: Int = 1, opts: String = "") {}
    /** Graba un video corto (sin notificación) y lo envía solo a quien lo pidió. */
    fun remoteVideo(front: Boolean, secs: Int, peerId: String) {}
}

typealias InStream = InputStream
