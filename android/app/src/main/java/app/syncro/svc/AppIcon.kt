package app.syncro.svc

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Selector de ícono del lanzador entre 5 activity-alias mutuamente excluyentes (todos apuntan a
 * MainActivity): el normal, tres variantes de color del mismo logo («Syncro» siempre), y el
 * camuflaje («Herramientas», ver Disguise.kt — pensado solo para que el ícono combine con el resto
 * de tu pantalla de inicio, no para ocultar que la app está instalada: Ajustes → Apps la sigue
 * mostrando como Syncro). Exactamente uno está activo a la vez.
 */
object AppIcon {
    val VARIANTS = linkedMapOf("normal" to "Syncro", "alt1" to "Océano", "alt2" to "Lava", "alt3" to "Bosque", "disguise" to "Herramientas")
    private fun alias(c: Context, name: String) = ComponentName(c, "app.syncro.ui.$name")
    private fun prefs(c: Context) = c.getSharedPreferences("theme", Context.MODE_PRIVATE)
    private fun aliasFor(v: String) = when (v) {
        "alt1" -> "MainAliasAlt1"; "alt2" -> "MainAliasAlt2"; "alt3" -> "MainAliasAlt3"; "disguise" -> "MainAliasDisguise"
        else -> "MainAliasNormal"
    }

    fun current(c: Context): String = prefs(c).getString("icon_variant", "normal")?.takeIf { it in VARIANTS } ?: "normal"

    fun set(c: Context, variant: String) {
        if (variant !in VARIANTS) return
        val pm = c.packageManager
        VARIANTS.keys.forEach { v ->
            val state = if (v == variant) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            pm.setComponentEnabledSetting(alias(c, aliasFor(v)), state, PackageManager.DONT_KILL_APP)
        }
        prefs(c).edit().putString("icon_variant", variant).apply()
    }
}
