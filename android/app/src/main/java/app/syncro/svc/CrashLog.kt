package app.syncro.svc

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Registro de fallos. Cubre dos casos:
 *  1) Una excepción no capturada en el hilo principal (ya cerraba la app antes; ahora además queda escrita aquí).
 *  2) Android mata el proceso SIN que haya una excepción que capturar — quedarse sin memoria, el
 *     fabricante matándolo por ahorro de batería, un ANR — que es el caso típico detrás de
 *     "la accesibilidad se desactivó sola" sin que la app registrara ningún error. `ApplicationExitInfo`
 *     (API 30+) permite leer la causa real la próxima vez que la app arranca, aunque el proceso
 *     anterior no haya tenido oportunidad de escribir nada por sí mismo.
 */
object CrashLog {
    private const val FILE = "crash_log.txt"
    private const val MAX_BYTES = 60_000
    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    private fun file(c: Context) = java.io.File(c.filesDir, FILE)
    private fun prefs(c: Context) = c.getSharedPreferences("crash_log", Context.MODE_PRIVATE)

    @Synchronized
    fun record(c: Context, line: String) {
        runCatching {
            val f = file(c)
            val prev = if (f.exists()) f.readText() else ""
            val merged = (prev + "\n[${fmt.format(Date())}] " + line).trim()
            f.writeText(if (merged.length > MAX_BYTES) merged.takeLast(MAX_BYTES) else merged)
        }
    }

    fun read(c: Context): String = runCatching { file(c).takeIf { it.exists() }?.readText() ?: "" }.getOrDefault("")
    fun hasAny(c: Context): Boolean = runCatching { file(c).exists() && file(c).length() > 0L }.getOrDefault(false)
    fun clear(c: Context) { runCatching { file(c).delete() } }

    /** Revisa, al arrancar, si el proceso anterior murió por algo que no fue un cierre normal. */
    fun checkExitReasons(c: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        runCatching {
            val am = c.getSystemService(ActivityManager::class.java) ?: return
            val lastTs = prefs(c).getLong("lastTs", 0L)
            var maxTs = lastTs
            val reasons = am.getHistoricalProcessExitReasons(null, 0, 16)
            for (r in reasons) {
                if (r.timestamp <= lastTs) continue
                if (r.timestamp > maxTs) maxTs = r.timestamp
                val why = describe(r.reason) ?: continue // cierre normal/pedido por el usuario: no interesa
                val extra = r.description?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
                record(c, "Android cerró el proceso: $why$extra")
            }
            if (maxTs > lastTs) prefs(c).edit().putLong("lastTs", maxTs).apply()
        }
    }

    private fun describe(reason: Int): String? = when (reason) {
        ApplicationExitInfo.REASON_CRASH -> "excepción no capturada (crash)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "crash nativo"
        ApplicationExitInfo.REASON_ANR -> "no respondía (ANR)"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "sin memoria (lo mató el sistema)"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "uso excesivo de recursos"
        ApplicationExitInfo.REASON_SIGNALED -> "señal del sistema (kill -9 o similar)"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "un proceso del que dependía murió"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "cambio de permisos forzó el cierre"
        ApplicationExitInfo.REASON_OTHER -> "otra causa (probable gestión de batería del fabricante)"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "falló al iniciar"
        else -> null // REASON_EXIT_SELF, REASON_USER_REQUESTED, REASON_USER_STOPPED, REASON_UNKNOWN: normal, no interesa
    }
}
