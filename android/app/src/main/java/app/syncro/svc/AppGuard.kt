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

    /** Nunca se bloquea el sistema ni el launcher: provocaría un bucle de «Inicio → bloqueo → Inicio».
     *  Syncro sí puede bloquearse a sí mismo (ver [selfLockable]/[selfExempt]); las demás apps nunca quedan excluidas aquí. */
    fun protectedPkg(c: Context, pkg: String): Boolean {
        if (pkg == "com.android.systemui") return true
        val home = runCatching {
            c.packageManager.resolveActivity(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName
        }.getOrNull()
        return pkg == home
    }

    /** ¿Se puede ofrecer el candado de Syncro sobre sí mismo? (aparece aparte en «Apps ocultas», no en la lista general). */
    fun selfLockable(c: Context) = c.packageName

    /** Pantallas propias que nunca deben disparar el candado (evita bloquearse al mostrar el propio aviso de desbloqueo
     *  o al leer el portapapeles un instante), aunque Syncro esté en la lista de apps bloqueadas. */
    fun selfExempt(className: String) = className.endsWith(".AppLockActivity") || className.endsWith(".ClipReadActivity") ||
        className.endsWith(".CaptureConsentActivity") || className.endsWith(".ShareActivity") || className.contains("CaptureActivity")

    fun isLocked(c: Context, pkg: String) = pkg.isNotEmpty() && !protectedPkg(c, pkg) && (pkg in locked(c) || overLimit(c, pkg))

    /** El candado explícito ("Apps ocultas"), sin contar el límite de uso agotado. Para mostrar el interruptor. */
    fun isLockedRaw(c: Context, pkg: String) = pkg in locked(c)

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

    // ---------- límite diario de uso (controlable desde otro equipo) ----------
    private fun today() = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())

    /** Minutos diarios permitidos para `pkg`, o null si no tiene límite. */
    fun limitMinutes(c: Context, pkg: String): Int? = prefs(c).getInt("lim_$pkg", -1).takeIf { it >= 0 }

    fun setLimit(c: Context, pkg: String, minutes: Int?) {
        val e = prefs(c).edit()
        if (minutes == null || minutes <= 0) e.remove("lim_$pkg") else e.putInt("lim_$pkg", minutes)
        e.apply()
    }

    fun usedSeconds(c: Context, pkg: String): Int = prefs(c).getInt("used_${pkg}_${today()}", 0)

    fun addUsage(c: Context, pkg: String, secs: Int) {
        prefs(c).edit().putInt("used_${pkg}_${today()}", usedSeconds(c, pkg) + secs).apply()
    }

    fun overLimit(c: Context, pkg: String): Boolean {
        val lim = limitMinutes(c, pkg) ?: return false
        return usedSeconds(c, pkg) >= lim * 60
    }
}
