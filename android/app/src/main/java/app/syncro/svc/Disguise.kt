package app.syncro.svc

import android.content.Context

/**
 * Camuflaje del ícono y nombre del lanzador: delega en AppIcon, que gestiona los 5 activity-alias
 * (normal, 3 variantes de color y este) de los que solo uno está activo a la vez. Ajustes → Apps
 * sigue mostrando «Syncro» (Android no permite cambiar ese nombre en tiempo de ejecución); esto solo
 * cambia lo que se ve en el lanzador, recientes y accesos directos.
 */
object Disguise {
    fun enabled(c: Context): Boolean = AppIcon.current(c) == "disguise"
    fun set(c: Context, on: Boolean) = AppIcon.set(c, if (on) "disguise" else "normal")
}
