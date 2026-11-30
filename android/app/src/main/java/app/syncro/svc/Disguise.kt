package app.syncro.svc

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Camuflaje del ícono y nombre del lanzador: dos activity-alias que apuntan a MainActivity, de los que
 * solo uno está activo a la vez. Ajustes → Apps sigue mostrando «Syncro» (Android no permite cambiar
 * ese nombre en tiempo de ejecución); esto solo cambia lo que se ve en el lanzador, recientes y accesos directos.
 */
object Disguise {
    private fun alias(c: Context, name: String) = ComponentName(c, "app.syncro.ui.$name")

    fun enabled(c: Context): Boolean =
        c.packageManager.getComponentEnabledSetting(alias(c, "MainAliasDisguise")) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    fun set(c: Context, on: Boolean) {
        val pm = c.packageManager
        val normal = alias(c, "MainAliasNormal"); val fake = alias(c, "MainAliasDisguise")
        val (enable, disable) = if (on) fake to normal else normal to fake
        pm.setComponentEnabledSetting(enable, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        pm.setComponentEnabledSetting(disable, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
    }
}
