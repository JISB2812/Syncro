package app.syncro.svc

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.*
import android.hardware.display.DisplayManager
import android.view.Surface
import android.media.ImageReader
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.provider.MediaStore
import android.util.Size
import app.syncro.App
import app.syncro.R
import java.io.ByteArrayInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/** Opciones de una foto. En la red viajan como «flash|zoom|calidad|hdr» (tras el número de fotos). */
data class PhotoOpts(val flash: String = "off", val zoom: Float = 1f, val quality: String = "alta", val hdr: Boolean = false) {
    fun encode() = "$flash|$zoom|$quality|${if (hdr) 1 else 0}"
    /** Tope de megapíxeles según la calidad elegida. «Alta» (≈16 MP) es el equilibrio entre detalle y tiempo de captura/envío:
     *  con 32 MP el procesado y la subida tardaban mucho; «Máxima» da la resolución nativa del sensor. */
    val maxPixels: Long get() = when (quality) { "rapida" -> 8_500_000L; "maxima" -> Long.MAX_VALUE; else -> 16_000_000L }
    companion object {
        fun parse(s: String): PhotoOpts {
            val p = s.split("|")
            return PhotoOpts(
                flash = p.getOrNull(0)?.takeIf { it in setOf("off", "auto", "on") } ?: "off",
                zoom = p.getOrNull(1)?.toFloatOrNull()?.coerceIn(1f, 10f) ?: 1f,
                quality = p.getOrNull(2)?.takeIf { it in setOf("rapida", "alta", "maxima") } ?: "alta",
                hdr = p.getOrNull(3) == "1")
        }
    }
}

/**
 * Cámara «caliente»: se abre una sola vez, deja converger exposición y foco con un flujo YUV pequeño (o con el visor
 * de la pantalla Foto, si hay) y dispara las N fotos seguidas: cada disparo se pide en cuanto llega el anterior.
 * Con [view] queda abierta mientras se use el visor; sin él se cierra sola 1,5 s después de la última foto.
 */
class PhotoRig(private val ctx: Context, private val front: Boolean, val quality: String = "alta", private val lensId: String? = null,
               private val view: SurfaceTexture? = null,
               private val onSize: ((Size, Size, Int) -> Unit)? = null, private val onError: ((String) -> Unit)? = null,
               private val onClosed: (PhotoRig) -> Unit = {}) {
    class Job(val count: Int, val opts: PhotoOpts, val sink: (Int, Int, ByteArray) -> Unit, val fail: (String) -> Unit)

    private val th = HandlerThread("photo").apply { start() }
    private val h = Handler(th.looper)
    private val lock = Any()
    private val jobs = ArrayDeque<Job>()
    private var open = true
    private var closed = false
    private var ready = false
    private var inFlight = false
    private var cur: Job? = null
    private var curIdx = 0
    private var frames = 0
    private var dev: CameraDevice? = null
    private var sess: CameraCaptureSession? = null
    private var jr: ImageReader? = null
    private var pr: ImageReader? = null
    private var viewSurface: Surface? = null
    private var sensor = 90
    private var hqNr = false
    private var hqEdge = false
    private var hqAberration = false
    private var hqTonemap = false
    private var hasFlash = false
    private var aeModes = IntArray(0)
    private var hdrOk = false
    private var zoomMin = 1f
    private var zoomMax = 1f
    @Volatile private var zoom = 1f
    private var openTries = 0
    private var attemptNo = 0
    private var retries = 0
    private var safe = false
    private val failedIds = HashSet<String>()

    /** Rango de zoom de esta cámara (se conoce al abrirla). */
    @Volatile var zoomRange: ClosedFloatingPointRange<Float> = 1f..1f; private set
    @Volatile var flashOk = false; private set
    @Volatile var hdrSupported = false; private set

    private val idleTask = Runnable {
        val stop = synchronized(lock) { if (view == null && cur == null && jobs.isEmpty()) { open = false; true } else false }
        if (stop) shutdown(null)
    }
    private val shotTimeout = Runnable { failAll("La cámara no entregó la foto") }

    init { h.post { openCamera() } }

    /** false si la cámara ya se cerró (quien llama crea otra). */
    fun add(job: Job): Boolean {
        synchronized(lock) { if (!open) return false; jobs.addLast(job) }
        h.post { pump() }
        return true
    }

    /** Cierra la cámara al terminar lo pendiente (para cambiar de calidad) o de inmediato si [now]. */
    fun close(now: Boolean = true) { h.post { if (now) shutdown(null) else { synchronized(lock) { if (cur == null && jobs.isEmpty()) open = false }; if (!open) shutdown(null) } } }

    /** Zoom del visor y de las siguientes fotos. */
    fun setZoom(z: Float) { zoom = z.coerceIn(zoomMin, zoomMax); h.post { startPreview() } }

    private fun rotationDeg(): Int = runCatching {
        ctx.getSystemService(DisplayManager::class.java).getDisplay(android.view.Display.DEFAULT_DISPLAY)?.rotation?.times(90) ?: 0
    }.getOrDefault(0)

    /** Orientación del JPEG según el sensor y cómo está girada la pantalla del equipo. */
    private fun jpegOrientation(): Int {
        val dev = when (rotationDeg()) { 90 -> 270; 180 -> 180; 270 -> 90; else -> 0 } // giro horario del equipo respecto a su posición natural
        return if (front) (sensor - dev + 360) % 360 else (sensor + dev) % 360
    }

    @SuppressLint("MissingPermission")
    private fun openCamera() {
        // Reintento tras "cámara en uso": al cambiar de trasera a frontal la anterior aún se está cerrando.
        runCatching { jr?.close() }; runCatching { pr?.close() }; runCatching { viewSurface?.release() }; viewSurface = null
        val cm = ctx.getSystemService(CameraManager::class.java)
        val want = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        // Lente pedido si sigue siendo válido para este lado; si no, la de mayor resolución ("mejor cámara");
        // como último respaldo, la primera que haya (equipos de una sola cámara por lado).
        val id0 = lensId?.takeIf { lid -> runCatching { cm.getCameraCharacteristics(lid).get(CameraCharacteristics.LENS_FACING) == want }.getOrDefault(false) }
            ?: CamLens.best(ctx, front)
            // Igual que en CamLens.list: un id que falle no debe tumbar la búsqueda de los demás.
            ?: runCatching { cm.cameraIdList.toList() }.getOrDefault(emptyList())
                .firstOrNull { id -> runCatching { cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == want }.getOrDefault(false) }
        val id = if (id0 != null && id0 in failedIds) CamLens.list(ctx, front).firstOrNull { it.id !in failedIds }?.id ?: id0 else id0
        val my = ++attemptNo
        if (id == null) { failAll(if (front) "Este equipo no tiene cámara frontal" else "Este equipo no tiene cámara trasera"); return }
        if (ctx.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { failAll("Falta el permiso de cámara de Syncro"); return }
        val ch = cm.getCameraCharacteristics(id)
        val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val cap = if (safe) minOf(PhotoOpts(quality = quality).maxPixels, 8_500_000L) else PhotoOpts(quality = quality).maxPixels
        val size = map?.getOutputSizes(ImageFormat.JPEG)?.filter { it.width.toLong() * it.height <= cap }
            ?.maxByOrNull { it.width.toLong() * it.height } ?: Size(1280, 720)
        val ar = size.width.toDouble() / size.height
        val pv = map?.getOutputSizes(ImageFormat.YUV_420_888)?.filter { it.width <= 1280 && it.height <= 960 }
            ?.sortedWith(compareBy({ Math.round(Math.abs(it.width.toDouble() / it.height - ar) * 100) }, { -it.width * it.height }))?.firstOrNull() ?: Size(640, 480)
        sensor = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        hqNr = ch.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)?.contains(CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY) == true
        hqEdge = ch.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)?.contains(CaptureRequest.EDGE_MODE_HIGH_QUALITY) == true
        hqAberration = ch.get(CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES)?.contains(CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY) == true
        hqTonemap = ch.get(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES)?.contains(CaptureRequest.TONEMAP_MODE_HIGH_QUALITY) == true
        hasFlash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        aeModes = ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES) ?: IntArray(0)
        hdrOk = ch.get(CameraCharacteristics.CONTROL_AVAILABLE_SCENE_MODES)?.contains(CaptureRequest.CONTROL_SCENE_MODE_HDR) == true
        val zr = ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        zoomMin = zr?.lower ?: 1f; zoomMax = minOf(zr?.upper ?: 1f, 10f)
        zoomRange = 1f..maxOf(1f, zoomMax); flashOk = hasFlash && (aeModes.contains(CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH) || aeModes.contains(CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH)); hdrSupported = hdrOk
        val j = ImageReader.newInstance(size.width, size.height, ImageFormat.JPEG, 3)
        val p = ImageReader.newInstance(pv.width, pv.height, ImageFormat.YUV_420_888, 2)
        jr = j; pr = p
        p.setOnImageAvailableListener({ r -> runCatching { r.acquireLatestImage()?.close() } }, h)
        j.setOnImageAvailableListener({ r -> onJpeg(r) }, h)
        view?.let { vt ->
            runCatching { vt.setDefaultBufferSize(pv.width, pv.height); viewSurface = Surface(vt) }
            // El visor se ve girado según el sensor y la pantalla: se avisa del tamaño ya orientado.
            val swapped = (sensor + rotationDeg()) % 180 != 0
            onSize?.invoke(if (swapped) Size(pv.height, pv.width) else pv, pv, rotationDeg())
        }
        h.postDelayed({ if (my == attemptNo && dev == null) retryOrFail(id, "La cámara tardó demasiado en abrirse (¿está en uso por otra app?)") }, 9000)
        runCatching {
            cm.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(c: CameraDevice) {
                    if (closed || my != attemptNo) { runCatching { c.close() }; return }
                    dev = c
                    runCatching {
                        val outs = listOfNotNull(p.surface, j.surface, viewSurface)
                        c.createCaptureSession(outs, object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(s: CameraCaptureSession) {
                                if (closed || my != attemptNo) { runCatching { s.close() }; return }
                                sess = s
                                startPreview(first = true)
                                // Tope de espera de AE/AF: con visor, 1500ms siempre. Sin visor (captura remota), 900ms solo en
                                // "Rápida" — en "Alta"/"Máxima" se espera igual que con visor, porque una foto desenfocada o
                                // mal expuesta por cortar la convergencia no es "más rápida", es peor calidad.
                                h.postDelayed({ if (!ready) { ready = true; pump() } }, if (view == null && quality == "rapida") 900 else 1500)
                            }
                            override fun onConfigureFailed(s: CameraCaptureSession) { if (my == attemptNo) retryOrFail(id, "No se pudo configurar la cámara " + (if (front) "frontal" else "trasera") + " (id $id)") }
                        }, h)
                    }.onFailure { retryOrFail(id, "No se pudo configurar la cámara " + (if (front) "frontal" else "trasera") + " (id $id)") }
                }
                override fun onDisconnected(c: CameraDevice) { if (my == attemptNo) retryOrFail(id, "La cámara se desconectó") }
                override fun onError(c: CameraDevice, e: Int) {
                    if ((e == CameraDevice.StateCallback.ERROR_CAMERA_IN_USE || e == CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE) && openTries < 4 && !closed) {
                        openTries++; runCatching { c.close() }; dev = null
                        h.postDelayed({ if (!closed) openCamera() }, 500L * openTries)
                    } else if (my == attemptNo) retryOrFail(id, if (e == CameraDevice.StateCallback.ERROR_CAMERA_IN_USE || e == CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE) "La cámara está en uso por otra app" else "Error de cámara ($e) al abrir la " + (if (front) "frontal" else "trasera") + " (id $id)")
                }
            }, h)
        }.onFailure { retryOrFail(id, "No se pudo abrir la cámara (" + (it.message ?: "sin detalle") + ")") }
    }

    /** Si una cámara no abre o no configura (típico de algunas frontales con 16–32 MP), reintenta con otro lente y ≤8,5 MP antes de rendirse. */
    private fun retryOrFail(id: String, msg: String) {
        if (closed) return
        if (retries < 2) {
            retries++; failedIds += id; safe = true
            runCatching { sess?.close() }; runCatching { dev?.close() }; sess = null; dev = null; ready = false; frames = 0
            h.postDelayed({ if (!closed) openCamera() }, 300)
        } else failAll(msg)
    }

    /** (Re)inicia la vista previa continua (también la usa el visor); [first] activa la espera de AE/AF. */
    private fun startPreview(first: Boolean = false) {
        val c = dev ?: return; val s = sess ?: return; val p = pr ?: return
        runCatching {
            val rq = c.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(p.surface); viewSurface?.let { addTarget(it) }
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                if (zoomMax > 1f) set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom)
            }
            s.setRepeatingRequest(rq.build(), object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(se: CameraCaptureSession, rq2: CaptureRequest, res: TotalCaptureResult) {
                    if (ready) return
                    val ae = res.get(CaptureResult.CONTROL_AE_STATE); val af = res.get(CaptureResult.CONTROL_AF_STATE)
                    val aeOk = ae == null || ae == CaptureResult.CONTROL_AE_STATE_CONVERGED || ae == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED || ae == CaptureResult.CONTROL_AE_STATE_LOCKED
                    val afOk = af == null || (af != CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN && af != CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN)
                    if (++frames >= 4 && aeOk && afOk) { ready = true; pump() }
                }
            }, h)
        }.onFailure { if (first) failAll("No se pudo iniciar la cámara") }
    }

    private fun pump() {
        if (closed || !ready) return
        if (cur == null) cur = synchronized(lock) { jobs.removeFirstOrNull() }.also { curIdx = 0 }
        val job = cur
        // Sin visor (foto pedida por otro equipo) se cierra casi de inmediato: ahí es donde se ve el indicador de cámara de Android.
        if (job == null) { h.removeCallbacks(idleTask); if (view == null) h.postDelayed(idleTask, 250); return }
        h.removeCallbacks(idleTask)
        if (!inFlight && curIdx < job.count) shoot(job)
    }

    private fun shoot(job: Job) {
        val c = dev ?: return; val s = sess ?: return; val r = jr ?: return
        inFlight = true
        val o = job.opts
        if (o.zoom != zoom && zoomMax > 1f) { zoom = o.zoom.coerceIn(zoomMin, zoomMax); startPreview() }
        val useFlash = o.flash != "off" && flashOk && !(o.hdr && hdrOk)
        val aeMode = when {
            useFlash && o.flash == "on" && aeModes.contains(CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH) -> CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH
            useFlash && aeModes.contains(CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH) -> CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH
            else -> CaptureRequest.CONTROL_AE_MODE_ON
        }
        fun still() {
            if (closed) return
            runCatching {
                val rq = c.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(r.surface); set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation()); set(CaptureRequest.JPEG_QUALITY, (if (o.quality == "rapida") 92 else 97).toByte())
                    set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                    set(CaptureRequest.CONTROL_AE_MODE, aeMode)
                    set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
                    if (zoomMax > 1f) set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom)
                    if (o.hdr && hdrOk) { set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_USE_SCENE_MODE); set(CaptureRequest.CONTROL_SCENE_MODE, CaptureRequest.CONTROL_SCENE_MODE_HDR) }
                    // Sin esto, Camera2 entrega el still en modo "rápido": colores planos y poco contraste frente a lo que
                    // muestra la app de cámara del fabricante (que sí usa su propio color/tonemap de alta calidad).
                    // En «Rápida» se omite: el procesado de alta calidad (sobre todo ruido y bordes) es lo que más tarda en cada disparo.
                    if (o.quality != "rapida") {
                        set(CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_HIGH_QUALITY)
                        if (hqAberration) set(CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE, CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY)
                        if (hqTonemap) set(CaptureRequest.TONEMAP_MODE, CaptureRequest.TONEMAP_MODE_HIGH_QUALITY)
                        if (hqNr) set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY)
                        if (hqEdge) set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_HIGH_QUALITY)
                    } else {
                        set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_FAST)
                        set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_FAST)
                    }
                }
                s.capture(rq.build(), null, h)
                h.removeCallbacks(shotTimeout); h.postDelayed(shotTimeout, 8000)
            }.onFailure { failAll("No se pudo capturar") }
        }
        if (useFlash && curIdx == 0) {
            // Con flash se mide la luz antes de disparar (pre-destello), si no la foto sale mal expuesta.
            runCatching {
                val pre = c.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    pr?.surface?.let { addTarget(it) }; set(CaptureRequest.CONTROL_AE_MODE, aeMode)
                    set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER, CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER_START)
                }
                s.capture(pre.build(), null, h)
            }
            h.postDelayed({ still() }, 900)
        } else still()
    }

    private fun onJpeg(rd: ImageReader) {
        val img = runCatching { rd.acquireNextImage() }.getOrNull() ?: return
        val bytes = try { val b = img.planes[0].buffer; ByteArray(b.remaining()).also { b.get(it) } }
            catch (_: OutOfMemoryError) { System.gc(); null } // memoria llena: no tumba la cámara, solo esa foto
            finally { img.close() }
        if (bytes == null) {
            if (inFlight) { inFlight = false; h.removeCallbacks(shotTimeout); failAll("Memoria insuficiente para la foto; cierra otras apps e inténtalo de nuevo") }
            return
        }
        if (!inFlight) return
        inFlight = false; h.removeCallbacks(shotTimeout)
        val job = cur ?: return
        val i = curIdx++
        if (curIdx >= job.count) cur = null
        runCatching { job.sink(i, job.count, bytes) }
        pump() // la siguiente foto se pide ya, mientras la anterior se envía
    }

    private fun failAll(msg: String) = shutdown(msg)

    private fun shutdown(err: String?) {
        if (closed) return
        closed = true
        val pend = ArrayList<Job>()
        synchronized(lock) { open = false; cur?.let { pend += it }; cur = null; while (jobs.isNotEmpty()) pend += jobs.removeFirst() }
        h.removeCallbacksAndMessages(null)
        runCatching { sess?.close() }; runCatching { dev?.close() }; runCatching { jr?.close() }; runCatching { pr?.close() }; runCatching { viewSurface?.release() }
        th.quitSafely()
        if (err != null) { pend.forEach { runCatching { it.fail(err) } }; if (pend.isEmpty()) runCatching { onError?.invoke(err) } }
        onClosed(this)
    }
}

/** Utilidades de foto: captura simple/ráfaga, nombres, miniaturas y guardado. */
object PhotoShot {
    /** Una foto con la cámara indicada. */
    fun capture(ctx: Context, front: Boolean, done: (ByteArray?, String) -> Unit) = burst(ctx, front, 1, PhotoOpts(), { _, b -> done(b, "") }, { done(null, it) })

    /** [n] fotos seguidas; [onShot] se llama por cada una en cuanto está lista. [lensId] fuerza un lente
     *  concreto (ver [CamLens]); null = automático (la de mayor resolución). */
    fun burst(ctx: Context, front: Boolean, n: Int, opts: PhotoOpts, onShot: (Int, ByteArray) -> Unit, onFail: (String) -> Unit, lensId: String? = null) {
        val rig = PhotoRig(ctx, front, opts.quality, lensId)
        rig.add(PhotoRig.Job(n, opts, { i, _, b -> onShot(i, b) }, onFail))
    }

    /** Miniatura JPEG (≈960 px, orientada según EXIF) para la vista previa instantánea en el otro equipo. */
    fun thumb(jpg: ByteArray): ByteArray? = runCatching {
        val bo = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(jpg, 0, jpg.size, bo)
        var sm = 1
        while (maxOf(bo.outWidth, bo.outHeight) / (sm * 2) >= 960) sm *= 2
        val bm = android.graphics.BitmapFactory.decodeByteArray(jpg, 0, jpg.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sm }) ?: return@runCatching null
        val rot = when (android.media.ExifInterface(ByteArrayInputStream(jpg)).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) { 6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f }
        val out = if (rot != 0f) android.graphics.Bitmap.createBitmap(bm, 0, 0, bm.width, bm.height, android.graphics.Matrix().apply { postRotate(rot) }, true) else bm
        java.io.ByteArrayOutputStream().also { out.compress(android.graphics.Bitmap.CompressFormat.JPEG, 72, it) }.toByteArray()
    }.getOrNull()

    fun stamp(): String = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

    fun fileName(front: Boolean, stamp: String, i: Int, n: Int) =
        "Foto-" + (if (front) "frontal" else "trasera") + "-" + stamp + (if (n > 1) "-" + (i + 1) else "") + ".jpg"

    fun fileName(front: Boolean) = fileName(front, stamp(), 0, 1)

    /** Copia la foto a Descargas/Syncro/Fotos (visible en «Archivos»). Devuelve true si se guardó. */
    fun saveToDownloads(ctx: Context, name: String, jpg: ByteArray): Boolean = runCatching {
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Syncro/Fotos")
        }
        val u = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)!!
        ctx.contentResolver.openOutputStream(u)!!.use { it.write(jpg) }
        true
    }.getOrDefault(false)

    /** Abre el selector de compartir del sistema con la foto (vía FileProvider, carpeta cache/clip). */
    fun share(ctx: Context, name: String, jpg: ByteArray) = runCatching {
        val f = java.io.File(ctx.cacheDir, "clip").apply { mkdirs() }.let { java.io.File(it, name) }.apply { writeBytes(jpg) }
        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Compartir foto").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Guarda en Imágenes/Syncro. Devuelve el Uri o null. */
    fun save(ctx: Context, name: String, jpg: ByteArray): android.net.Uri? = runCatching {
        val cv = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name); put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Syncro")
        }
        val u = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)!!
        ctx.contentResolver.openOutputStream(u)!!.use { it.write(jpg) }
        u
    }.getOrNull()
}

/** Foto(s) pedida(s) desde otro equipo: servicio mínimo y silencioso (Android exige uno para usar la cámara en segundo plano). */
class PhotoService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    private val rigs = HashMap<Boolean, PhotoRig>()
    private val waiting = HashMap<Boolean, MutableList<PhotoRig.Job>>() // peticiones con otra calidad: esperan a que se cierre la cámara abierta
    private val pending = java.util.concurrent.atomic.AtomicInteger(0)
    private val thumbEx = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val sendEx = java.util.concurrent.Executors.newSingleThreadExecutor()

    private fun maybeStop() { synchronized(rigs) { if (rigs.isEmpty() && waiting.isEmpty() && pending.get() <= 0) stopSelf() } }

    override fun onDestroy() { thumbEx.shutdown(); sendEx.shutdown(); super.onDestroy() }

    private fun newRig(front: Boolean, quality: String): PhotoRig =
        PhotoRig(this, front, quality) { rig ->
            synchronized(rigs) {
                if (rigs[front] === rig) rigs.remove(front)
                val w = waiting.remove(front)
                if (!w.isNullOrEmpty()) { val r = newRig(front, w.first().opts.quality); rigs[front] = r; w.forEach { j -> r.add(j) } }
            }
            maybeStop()
        }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val peer = intent?.getStringExtra("peer") ?: run { stopSelf(); return START_NOT_STICKY }
        val front = intent.getBooleanExtra("front", false)
        val count = intent.getIntExtra("count", 1).coerceIn(1, 10)
        val opts = PhotoOpts.parse(intent.getStringExtra("opts") ?: "")
        val n = Notification.Builder(this, App.CH_SVC).setSmallIcon(App.svcIcon()).let { b -> App.svcColor()?.let { c -> b.setColor(c) }; b }.setContentTitle("Syncro").setOngoing(true).build()
        runCatching { startForeground(5, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA) }.onFailure { stopSelf(); return START_NOT_STICKY }
        val e = App.engine
        val stamp = PhotoShot.stamp()
        var got = 0
        pending.addAndGet(count)
        val job = PhotoRig.Job(count, opts, { i, total, jpg ->
            got++
            val name = PhotoShot.fileName(front, stamp, i, total)
            if (peer.isNotEmpty()) thumbEx.execute { PhotoShot.thumb(jpg)?.let { t -> e.sendPhotoPrev(peer, name, t, i, total) } }
            sendEx.execute {
                if (peer.isEmpty()) // desde el widget: se guarda en este teléfono (Imágenes/Syncro)
                    e.toast(if (PhotoShot.save(this, name, jpg) != null) "Foto guardada en Imágenes/Syncro" else "No se pudo guardar la foto")
                else e.sendFile(peer, name, jpg.size.toLong(), ByteArrayInputStream(jpg), "Fotos/$name", false, quiet = true)
                if (pending.decrementAndGet() <= 0) maybeStop()
            }
        }, { err ->
            e.toast("Foto remota: $err")
            if (peer.isNotEmpty()) e.sendCmdRes(peer, if (front) "photo_front" else "photo_back", err)
            pending.addAndGet(-(count - got)); maybeStop()
        })
        synchronized(rigs) {
            val r = rigs[front]
            when {
                r == null -> { val nr = newRig(front, opts.quality); rigs[front] = nr; nr.add(job) }
                r.quality == opts.quality && r.add(job) -> {}
                r.quality != opts.quality -> { waiting.getOrPut(front) { mutableListOf() }.add(job); r.close(now = false) }
                else -> { val nr = newRig(front, opts.quality); rigs[front] = nr; nr.add(job) }
            }
        }
        return START_NOT_STICKY
    }

    companion object {
        fun start(ctx: Context, peer: String, front: Boolean, count: Int = 1, opts: String = "") {
            runCatching { ctx.startForegroundService(Intent(ctx, PhotoService::class.java).putExtra("peer", peer).putExtra("front", front).putExtra("count", count).putExtra("opts", opts)) }
        }
    }
}
