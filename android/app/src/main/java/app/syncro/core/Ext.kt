package app.syncro.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Datos de las funciones 2.0 que se guardan en el equipo (rutinas, botones, filtros, accesibilidad…). */
data class AStep(val dev: String = "local", val c: String = "", val arg: String = "", val wait: Int = 0) {
    fun toJson() = json("dev" to dev, "c" to c, "arg" to arg, "wait" to wait)
    companion object { fun from(o: JSONObject) = AStep(o.optString("dev", "local"), o.optString("c"), o.optString("arg"), o.optInt("wait")) }
}
data class ARoutine(val id: String, val name: String, val icon: String = "⚡", val steps: List<AStep> = emptyList()) {
    fun toJson() = json("id" to id, "name" to name, "icon" to icon, "steps" to JSONArray(steps.map { it.toJson() }))
    companion object { fun from(o: JSONObject) = ARoutine(o.optString("id"), o.optString("name"), o.optString("icon", "⚡"),
        o.optJSONArray("steps")?.let { a -> List(a.length()) { AStep.from(a.getJSONObject(it)) } } ?: emptyList()) }
}
/** on: time, peer_online, peer_offline, peer_battery, ac_on, ac_off, wifi_on, wifi_off, startup */
data class ATrigger(val id: String, val on: String, val arg: String = "", val n: Int = 0, val routine: String = "", val enabled: Boolean = true) {
    fun toJson() = json("id" to id, "on" to on, "arg" to arg, "n" to n, "routine" to routine, "enabled" to enabled)
    companion object { fun from(o: JSONObject) = ATrigger(o.optString("id"), o.optString("on"), o.optString("arg"), o.optInt("n"), o.optString("routine"), o.optBoolean("enabled", true)) }
}
/** kind: cmd, keys, app, url, routine */
data class AButton(val id: String, val label: String, val icon: String = "⭐", val color: String = "#22D3EE", val kind: String = "cmd", val dev: String = "", val arg: String = "") {
    fun toJson() = json("id" to id, "label" to label, "icon" to icon, "color" to color, "kind" to kind, "dev" to dev, "arg" to arg)
    companion object { fun from(o: JSONObject) = AButton(o.optString("id"), o.optString("label"), o.optString("icon", "⭐"), o.optString("color", "#22D3EE"),
        o.optString("kind", "cmd"), o.optString("dev"), o.optString("arg")) }
}
data class RLItem(val id: String, val url: String, val title: String = "", val desc: String = "", val img: String = "", val pos: Long = 0,
                  val ts: Long = 0, val done: Boolean = false, val del: Boolean = false, val from: String = "") {
    fun toJson() = json("id" to id, "url" to url, "title" to title, "desc" to desc, "img" to img, "pos" to pos, "ts" to ts, "done" to done, "del" to del, "from" to from)
    companion object { fun from(o: JSONObject) = RLItem(o.optString("id"), o.optString("url"), o.optString("title"), o.optString("desc"), o.optString("img"),
        o.optLong("pos"), o.optLong("ts"), o.optBoolean("done"), o.optBoolean("del"), o.optString("from")) }
}
data class ActItem(val ts: Long, val peer: String, val kind: String, val detail: String)

data class ExtData(
    val routines: List<ARoutine> = emptyList(), val triggers: List<ATrigger> = emptyList(), val buttons: List<AButton> = emptyList(),
    val favs: List<String> = emptyList(), val readLater: List<RLItem> = emptyList(), val devStyle: Map<String, String> = emptyMap(),
    val mutedApps: List<String> = emptyList(), val quietFrom: String = "", val quietTo: String = "",
    val lang: String = "es", val fontScale: Float = 1f, val contrast: Boolean = false, val speak: Boolean = false,
    val confirmSensitive: Boolean = false, val allowBrowse: Boolean = true, val allowSms: Boolean = false,
    val photoBackup: Boolean = false, val photoPeer: String = "", val photoWifiOnly: Boolean = true, val photoLast: Long = 0,
    val bubble: Boolean = false, val showOnLan: Boolean = false, val allowRemotePhoto: Boolean = false, val protectClip: Boolean = true, val pins: List<String> = emptyList(), val saver: Boolean = false, val svcIcon: Int = 0, val svcColor: String = "", val hapticsOnControl: Boolean = false, val cursorColor: String = "", val cursorSize: Int = 26,
    val reducedMotion: Boolean = false,
)

class Ext(private val file: File) {
    @Volatile var d = ExtData()
        private set

    init {
        runCatching {
            val o = JSONObject(file.readText())
            fun <T> arr(k: String, f: (JSONObject) -> T) = o.optJSONArray(k)?.let { a -> List(a.length()) { f(a.getJSONObject(it)) } } ?: emptyList()
            fun strs(k: String) = o.optJSONArray(k)?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList()
            d = ExtData(arr("routines", ARoutine::from), arr("triggers", ATrigger::from), arr("buttons", AButton::from), strs("favs"), arr("rl", RLItem::from),
                o.optJSONObject("devStyle")?.let { s -> s.keys().asSequence().associateWith { s.getString(it) } } ?: emptyMap(),
                strs("muted"), o.optString("quietFrom"), o.optString("quietTo"), o.optString("lang", "es"), o.optDouble("fontScale", 1.0).toFloat(),
                o.optBoolean("contrast"), o.optBoolean("speak"), o.optBoolean("confirm"), o.optBoolean("browse", true), o.optBoolean("sms"),
                o.optBoolean("photos"), o.optString("photoPeer"), o.optBoolean("photoWifi", true), o.optLong("photoLast"), o.optBoolean("bubble"), o.optBoolean("showLan"), o.optBoolean("remotePhoto"), o.optBoolean("protectClip", true), o.optJSONArray("pins")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(), o.optBoolean("saver"), o.optInt("svcIcon"), o.optString("svcColor"), o.optBoolean("haptics"), o.optString("cursorColor"), o.optInt("cursorSize", 26), o.optBoolean("reducedMotion"))
        }
    }

    @Synchronized fun update(f: (ExtData) -> ExtData): ExtData { d = f(d); save(); return d }

    private fun save() = runCatching {
        val x = d
        file.writeTextAtomic(json("routines" to JSONArray(x.routines.map { it.toJson() }), "triggers" to JSONArray(x.triggers.map { it.toJson() }),
            "buttons" to JSONArray(x.buttons.map { it.toJson() }), "favs" to JSONArray(x.favs), "rl" to JSONArray(x.readLater.map { it.toJson() }),
            "devStyle" to JSONObject(x.devStyle), "muted" to JSONArray(x.mutedApps), "quietFrom" to x.quietFrom, "quietTo" to x.quietTo, "lang" to x.lang,
            "fontScale" to x.fontScale.toDouble(), "contrast" to x.contrast, "speak" to x.speak, "confirm" to x.confirmSensitive, "browse" to x.allowBrowse,
            "sms" to x.allowSms, "photos" to x.photoBackup, "photoPeer" to x.photoPeer, "photoWifi" to x.photoWifiOnly, "photoLast" to x.photoLast, "bubble" to x.bubble, "showLan" to x.showOnLan, "remotePhoto" to x.allowRemotePhoto, "protectClip" to x.protectClip, "pins" to JSONArray(x.pins), "saver" to x.saver, "svcIcon" to x.svcIcon, "svcColor" to x.svcColor, "haptics" to x.hapticsOnControl, "cursorColor" to x.cursorColor, "cursorSize" to x.cursorSize, "reducedMotion" to x.reducedMotion).toString())
    }

    companion object {
        fun uid() = java.util.UUID.randomUUID().toString().replace("-", "").take(10)

        /** ¿Está `now` (HH:mm) dentro del horario silencioso? Puede cruzar la medianoche. */
        fun inQuiet(now: String, from: String, to: String): Boolean = when {
            from.isEmpty() || to.isEmpty() || from == to -> false
            from < to -> now >= from && now < to
            else -> now >= from || now < to
        }

        // ---- respaldo cifrado (mismo formato que el agente de Windows: SYBK1 | sal | nonce | AES-GCM) ----
        const val MAGIC = "SYBK1"
        private fun key(pass: String, salt: ByteArray): ByteArray = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(javax.crypto.spec.PBEKeySpec(pass.toCharArray(), salt, 200_000, 256)).encoded

        fun seal(plain: ByteArray, pass: String): ByteArray {
            val rnd = java.security.SecureRandom(); val salt = ByteArray(16).also(rnd::nextBytes); val nonce = ByteArray(12).also(rnd::nextBytes)
            val c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            c.init(javax.crypto.Cipher.ENCRYPT_MODE, javax.crypto.spec.SecretKeySpec(key(pass, salt), "AES"), javax.crypto.spec.GCMParameterSpec(128, nonce))
            c.updateAAD(MAGIC.toByteArray())
            return MAGIC.toByteArray() + salt + nonce + c.doFinal(plain)
        }

        fun open(data: ByteArray, pass: String): ByteArray? = runCatching {
            if (data.size < 5 + 28 + 16 || String(data, 0, 5) != MAGIC) return null
            val salt = data.copyOfRange(5, 21); val nonce = data.copyOfRange(21, 33)
            val c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            c.init(javax.crypto.Cipher.DECRYPT_MODE, javax.crypto.spec.SecretKeySpec(key(pass, salt), "AES"), javax.crypto.spec.GCMParameterSpec(128, nonce))
            c.updateAAD(MAGIC.toByteArray())
            c.doFinal(data, 33, data.size - 33)
        }.getOrNull()
    }
}

/** "1 archivo" / "3 archivos": evita el "1 archivos" pegado que quedaba al concatenar el conteo a secas. */
fun plural(n: Int, s: String, p: String = s + "s") = "$n ${if (n == 1) s else p}"

/**
 * Escritura atómica (Base de Datos #1 del plan de 360): escribe a un archivo temporal y lo renombra encima.
 * Si el proceso muere a mitad del guardado —algo real en este caso, porque el ahorro de batería del
 * fabricante (OneKeyClean/GameClean) mata Syncro sin aviso— el archivo original queda intacto en vez de
 * truncarse a medias. Es la diferencia entre "perdí un cambio" y "perdí todos mis vínculos porque peers.json
 * quedó corrupto". En el almacenamiento interno de Android (ext4/f2fs) el renombrado sobre un archivo
 * existente es atómico; para sistemas de archivos raros que no lo permitan, cae al guardado directo de antes.
 */
fun File.writeTextAtomic(text: String) {
    val tmp = File(parentFile, "$name.tmp")
    runCatching { tmp.writeText(text) }.onFailure { runCatching { tmp.delete() }; writeText(text); return }
    if (!tmp.renameTo(this)) { writeText(text); runCatching { tmp.delete() } }
}
