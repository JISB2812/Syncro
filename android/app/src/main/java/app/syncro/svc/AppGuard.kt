package app.syncro.svc

import android.content.Context
import org.json.JSONArray
import java.util.concurrent.ConcurrentHashMap

/**
 * «Apps ocultas»: lista de apps que, al abrirse en este teléfono, piden huella/PIN antes de mostrarse.
 * No es un bloqueo a nivel de sistema (eso exige ser Device Owner): Syncro detecta la app en primer
 * plano mediante su servicio de accesibilidad, la manda a Inicio y pide desbloqueo antes de reabrirla.
 */
object AppGuard {
    private fun prefs(c: Context) = c.getSharedPreferences("applock", Context.MODE_PRIVATE)
    private val grantedUntil = ConcurrentHashMap<String, Long>()

    fun locked(c: Context): Set<String> = prefs(c).getStringSet("pkgs", emptySet()) ?: emptySet()

    /** Nunca se bloquea el sistema ni el launcher: provocaría un bucle de «Inicio → bloqueo → Inicio». */
    fun protectedPkg(c: Context, pkg: String): Boolean {
        if (pkg == "com.android.systemui" || pkg == c.packageName) return true
        val home = runCatching {
            c.packageManager.resolveActivity(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName
        }.getOrNull()
        return pkg == home
    }

    fun isLocked(c: Context, pkg: String) = pkg.isNotEmpty() && pkg in locked(c) && !protectedPkg(c, pkg)

    fun setLocked(c: Context, pkg: String, on: Boolean) {
        if (on && protectedPkg(c, pkg)) return
        val cur = locked(c).toMutableSet()
        if (on) cur.add(pkg) else { cur.remove(pkg); grantedUntil.remove(pkg) }
        prefs(c).edit().putStringSet("pkgs", cur).apply()
    }

    /** ¿Ya se desbloqueó esta app hace poco? (evita pedir huella en cada toque mientras se usa). */
    fun isGranted(pkg: String) = (grantedUntil[pkg] ?: 0L) > System.currentTimeMillis()

    fun grant(pkg: String, ms: Long = 45_000) { grantedUntil[pkg] = System.currentTimeMillis() + ms }

    fun toJson(c: Context): JSONArray = JSONArray().apply { locked(c).forEach { put(it) } }
}
