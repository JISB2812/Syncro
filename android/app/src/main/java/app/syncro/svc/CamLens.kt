package app.syncro.svc

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager

/** Un lente físico (trasero o frontal) disponible en este equipo. */
data class LensOpt(val id: String, val label: String, val mp: Long)

/**
 * Enumera y clasifica las cámaras de un lado (trasera/frontal) de ESTE equipo. Varios teléfonos con
 * varias cámaras traseras (gran angular + principal + teleobjetivo, típico en equipos con óptica Leica)
 * las exponen como ids de Camera2 independientes; esto permite detectar cuál da más resolución (la
 * "mejor cámara", usada por defecto) y, si hay más de una, dejar elegir un lente concreto.
 * No cubre cámaras de un equipo remoto: esa selección es solo local.
 */
object CamLens {
    private fun mpOf(cm: CameraManager, id: String): Long = runCatching {
        val map = cm.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        map?.getOutputSizes(ImageFormat.JPEG)?.maxOfOrNull { it.width.toLong() * it.height } ?: 0L
    }.getOrDefault(0L)

    private fun focalOf(cm: CameraManager, id: String): Float = runCatching {
        cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull() ?: 0f
    }.getOrDefault(0f)

    /** Lentes del lado pedido, de mayor a menor resolución (el primero es "la mejor cámara"). */
    fun list(ctx: Context, front: Boolean): List<LensOpt> {
        val cm = ctx.getSystemService(CameraManager::class.java) ?: return emptyList()
        val want = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        // Bug real (reportado en una Lenovo Tab P11 con cámara frontal): si getCameraCharacteristics()
        // lanza para CUALQUIER id de la lista (p.ej. un id lógico/auxiliar que algunos fabricantes exponen
        // y que no se puede consultar bien), un solo runCatching envolviendo todo el filter() abortaba la
        // enumeración completa y hacía parecer que el equipo "no tiene cámara frontal" aunque sí la tenga.
        // Ahora cada id se evalúa por separado: uno que falle se descarta, no tumba a los demás.
        val idList = runCatching { cm.cameraIdList.toList() }.getOrDefault(emptyList())
        val all = idList.filter { id -> runCatching { cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == want }.getOrDefault(false) }
        // Descarta sensores auxiliares (profundidad, IR de desbloqueo facial, monocromo): sin BACKWARD_COMPATIBLE no sirven para fotos normales
        // y, al ser a veces los de más resolución, podían elegirse como "mejor cámara" y fallar (típico en la frontal).
        val ids = all.filter { id -> runCatching { cm.getCameraCharacteristics(id).get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE) != false }.getOrDefault(true) }
            .ifEmpty { all }
        if (ids.isEmpty()) return emptyList()
        val focals = ids.associateWith { focalOf(cm, it) }
        val known = focals.values.filter { it > 0f }
        val minF = known.minOrNull(); val maxF = known.maxOrNull()
        return ids.map { id ->
            val f = focals[id] ?: 0f
            val label = when {
                ids.size == 1 -> "Única"
                f > 0f && minF != null && maxF != null && maxF > minF && f == minF -> "Ultra gran angular"
                f > 0f && minF != null && maxF != null && maxF > minF && f == maxF -> "Teleobjetivo"
                else -> "Principal"
            }
            LensOpt(id, label, mpOf(cm, id))
        }.sortedByDescending { it.mp }
    }

    /** Id de la cámara de mayor resolución del lado pedido ("mejor cámara"), o null si no hay ninguna. */
    fun best(ctx: Context, front: Boolean): String? = list(ctx, front).firstOrNull()?.id
}
