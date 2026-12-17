package app.syncro.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Carpeta sincronizada teléfono ↔ PC (mismo algoritmo que foldersync.go).
 * Índice = archivos (n, s, m) + bajas recientes. Se piden los que faltan o son más nuevos; gana el más reciente.
 * Lo reemplazado o borrado va a «.syncro/anteriores».
 */
class FolderSync(val dir: File) {
    data class Entry(val n: String, val s: Long, val m: Long)
    data class Idx(val files: List<Entry>, val dels: List<Entry>)

    companion object {
        const val TOL = 2L; const val TOMB_TTL = 30L * 24 * 3600; const val MAX_FILES = 5000; const val PEND_TTL = 600L; const val META = ".syncro"

        fun hidden(rel: String) = rel.split("/").any { it.startsWith(".") || it.startsWith("~$") || it.equals("desktop.ini", true) || it.equals("thumbs.db", true) }

        /** Igual que sanitizeRel en Go: sin «..», sin vacíos, caracteres prohibidos → «_». */
        fun clean(rel: String): String = rel.replace('\\', '/').split("/").map { it.trim() }.filter { it.isNotEmpty() && it != "." && it != ".." }
            .joinToString("/") { p -> p.map { c -> if (c in "<>:\"|?*" || c.code < 32) '_' else c }.joinToString("") }

        fun idxToJson(i: Idx) = JSONObject().put("files", JSONArray().apply { i.files.forEach { put(JSONObject().put("n", it.n).put("s", it.s).put("m", it.m)) } })
            .put("dels", JSONArray().apply { i.dels.forEach { put(JSONObject().put("n", it.n).put("m", it.m)) } })

        fun idxFrom(o: JSONObject): Idx {
            fun l(k: String) = o.optJSONArray(k)?.let { a -> List(a.length()) { a.getJSONObject(it).let { e -> Entry(e.optString("n"), e.optLong("s"), e.optLong("m")) } } } ?: emptyList()
            return Idx(l("files"), l("dels"))
        }
    }

    private val known = HashSet<String>()
    private val tomb = HashMap<String, Long>()
    private val pend = HashMap<String, Long>()
    private var cur: MutableMap<String, Entry>? = null
    val log = ArrayList<Triple<String, String, Long>>()   // (qué, archivo, ts)
    @Volatile var last = 0L; @Volatile var err = ""

    init {
        File(dir, "$META/tmp").apply { deleteRecursively(); mkdirs() }
        runCatching {
            val o = JSONObject(stateFile().readText())
            o.optJSONArray("known")?.let { a -> for (i in 0 until a.length()) known.add(a.getString(i)) }
            o.optJSONObject("tomb")?.let { t -> t.keys().forEach { k -> tomb[k] = t.getLong(k) } }
        }
    }

    private fun stateFile() = File(dir, "$META/estado.json")
    fun tmpDir() = File(dir, "$META/tmp").apply { mkdirs() }
    private fun save() = runCatching {
        stateFile().writeTextAtomic(JSONObject().put("known", JSONArray(known.sorted())).put("tomb", JSONObject(tomb as Map<*, *>)).toString())
    }

    private fun note(k: String, n: String) { log.add(0, Triple(k, n, System.currentTimeMillis() / 1000)); while (log.size > 30) log.removeAt(log.lastIndex) }

    private fun scan(): MutableMap<String, Entry> {
        val out = HashMap<String, Entry>()
        fun walk(d: File, pre: String) {
            d.listFiles()?.sortedBy { it.name }?.forEach { f ->
                if (out.size >= MAX_FILES) return
                val rel = if (pre.isEmpty()) f.name else "$pre/${f.name}"
                if (hidden(rel)) return@forEach
                if (f.isDirectory) walk(f, rel) else if (f.isFile) out[rel] = Entry(rel, f.length(), f.lastModified() / 1000)
            }
        }
        walk(dir, "")
        return out
    }

    @Synchronized fun tick(now: Long): Idx {
        val c = scan(); var changed = false
        known.filter { it !in c }.forEach { tomb[it] = now; known.remove(it); note("borrado aquí", it); changed = true }
        c.keys.filter { it !in known }.forEach { known.add(it); tomb.remove(it); changed = true }
        tomb.filterValues { now - it > TOMB_TTL }.keys.toList().forEach { tomb.remove(it); changed = true }
        if (changed) save()
        cur = c
        return Idx(c.values.sortedBy { it.n }, tomb.map { Entry(it.key, 0, it.value) }.sortedBy { it.n })
    }

    @Synchronized fun plan(r: Idx, now: Long): List<String> {
        val c = cur ?: scan().also { cur = it }
        val want = ArrayList<String>()
        for (d in r.dels) {
            val n = clean(d.n); if (n.isEmpty() || hidden(n)) continue
            val l = c[n] ?: continue
            if (l.m <= d.m + TOL) { archive(n); c.remove(n); known.remove(n); tomb[n] = d.m; note("borrado en el otro equipo", n) }
        }
        for (e in r.files) {
            val n = clean(e.n); if (n.isEmpty() || n != e.n || hidden(n)) continue
            val l = c[n]
            if (l == null && (tomb[n] ?: 0) >= e.m) continue
            if (l != null && (e.m <= l.m + TOL || (e.m <= l.m + TOL * 5 && e.s == l.s))) continue
            val t = pend[n] ?: 0; if (t > 0 && now - t < PEND_TTL) continue
            pend[n] = now; want.add(n)
        }
        save()
        return want
    }

    private fun archive(rel: String) {
        val src = File(dir, rel)
        val ext = rel.substringAfterLast('.', "").let { if (it.isEmpty() || rel.substringAfterLast('/').startsWith(".")) "" else ".$it" }
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HHmmss", java.util.Locale.US).format(java.util.Date())
        val dst = File(dir, "$META/anteriores/" + rel.removeSuffix(ext) + " ($stamp)$ext")
        dst.parentFile?.mkdirs()
        if (!src.renameTo(dst)) src.delete()
    }

    @Synchronized fun place(tmp: File, rel0: String, m: Long): Boolean {
        val rel = clean(rel0); pend.remove(rel0); pend.remove(rel)
        if (rel.isEmpty() || hidden(rel)) { tmp.delete(); return false }
        val dst = File(dir, rel)
        if (dst.exists()) archive(rel)
        dst.parentFile?.mkdirs()
        if (!tmp.renameTo(dst)) { runCatching { tmp.copyTo(dst, true); tmp.delete() }.onFailure { err = it.message ?: "error"; tmp.delete(); return false } }
        dst.setLastModified(m * 1000)
        (cur ?: HashMap<String, Entry>().also { cur = it })[rel] = Entry(rel, dst.length(), m)
        known.add(rel); tomb.remove(rel); last = System.currentTimeMillis() / 1000; err = ""
        note("recibido", rel); save(); return true
    }

    fun path(rel0: String): Pair<File, Entry>? {
        val rel = clean(rel0); if (rel.isEmpty() || hidden(rel)) return null
        val f = File(dir, rel); if (!f.isFile) return null
        return f to Entry(rel, f.length(), f.lastModified() / 1000)
    }

    @Synchronized fun files() = cur?.size ?: 0
    @Synchronized fun pending() = pend.size
}

/** Ajustes de la carpeta sincronizada en Android (sync.json). */
object SyncPrefs {
    fun load(dir: File): Pair<Boolean, String> = runCatching { JSONObject(File(dir, "sync.json").readText()).let { it.optBoolean("on") to it.optString("dir") } }.getOrDefault(false to "")
    fun save(dir: File, on: Boolean, path: String) { runCatching { File(dir, "sync.json").writeTextAtomic(JSONObject().put("on", on).put("dir", path).toString()) } }
}
