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
import android.hardware.camera2.*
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

/**
 * Cámara «caliente»: se abre una sola vez, deja converger exposición y foco con un flujo YUV pequeño y
 * dispara las N fotos seguidas (cada disparo se pide en cuanto llega el anterior). Sin vista previa visible ni notificaciones.
 */
class PhotoRig(private val ctx: Context, private val front: Boolean, private val onClosed: (PhotoRig) -> Unit) {
    class Job(val count: Int, val sink: (Int, Int, ByteArray) -> Unit, val fail: (String) -> Unit)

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
    private var orient = 90
    private var hqNr = false
    private var hqEdge = false
    private val idleTask = Runnable {
        val stop = synchronized(lock) { if (cur == null && jobs.isEmpty()) { open = false; true } else false }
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

    @SuppressLint("MissingPermission")
    private fun openCamera() {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val want = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        val id = runCatching { cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == want } }.getOrNull()
        if (id == null) { failAll(if (front) "Este equipo no tiene cámara frontal" else "Este equipo no tiene cámara trasera"); return }
        if (ctx.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { failAll("Falta el permiso de cámara de Syncro"); return }
        val ch = cm.getCameraCharacteristics(id)
        val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        // Máxima resolución razonable (≤ 20 MP): más calidad sin eternizar el envío.
        val size = map?.getOutputSizes(ImageFormat.JPEG)?.filter { it.width.toLong() * it.height <= 20_000_000L }
            ?.maxByOrNull { it.width.toLong() * it.height } ?: Size(1280, 720)
        val ar = size.width.toDouble() / size.height
        val pv = map?.getOutputSizes(ImageFormat.YUV_420_888)?.filter { it.width <= 1280 && it.height <= 960 }
            ?.sortedWith(compareBy({ Math.round(Math.abs(it.width.toDouble() / it.height - ar) * 100) }, { -it.width * it.height }))?.firstOrNull() ?: Size(640, 480)
        orient = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        hqNr = ch.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)?.contains(CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY) == true
        hqEdge = ch.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)?.contains(CaptureRequest.EDGE_MODE_HIGH_QUALITY) == true
        val j = ImageReader.newInstance(size.width, size.height, ImageFormat.JPEG, 3)
        val p = ImageReader.newInstance(pv.width, pv.height, ImageFormat.YUV_420_888, 2)
        jr = j; pr = p
        p.setOnImageAvailableListener({ r -> runCatching { r.acquireLatestImage()?.close() } }, h)
        j.setOnImageAvailableListener({ r -> onJpeg(r) }, h)
        h.postDelayed({ if (dev == null) failAll("La cámara tardó demasiado (¿está en uso por otra app?)") }, 9000)
        runCatching {
            cm.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(c: CameraDevice) {
                    if (closed) { runCatching { c.close() }; return }
                    dev = c
                    runCatching {
                        c.createCaptureSession(listOf(p.surface, j.surface), object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(s: CameraCaptureSession) {
                                if (closed) { runCatching { s.close() }; return }
                                sess = s
                                val rq = c.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                    addTarget(p.surface); set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                                }
                                runCatching {
                                    s.setRepeatingRequest(rq.build(), object : CameraCaptureSession.CaptureCallback() {
                                        override fun onCaptureCompleted(se: CameraCaptureSession, rq2: CaptureRequest, res: TotalCaptureResult) {
                                            if (ready) return
                                            val ae = res.get(CaptureResult.CONTROL_AE_STATE); val af = res.get(CaptureResult.CONTROL_AF_STATE)
                                            val aeOk = ae == null || ae == CaptureResult.CONTROL_AE_STATE_CONVERGED || ae == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED || ae == CaptureResult.CONTROL_AE_STATE_LOCKED
                                            val afOk = af == null || (af != CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN && af != CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN)
                                            if (++frames >= 4 && aeOk && afOk) { ready = true; pump() }
                                        }
                                    }, h)
                                    h.postDelayed({ if (!ready) { ready = true; pump() } }, 1500) // tope de espera de AE/AF
                                }.onFailure { failAll("No se pudo iniciar la cámara") }
                            }
                            override fun onConfigureFailed(s: CameraCaptureSession) { failAll("No se pudo configurar la cámara") }
                        }, h)
                    }.onFailure { failAll("No se pudo configurar la cámara") }
                }
                override fun onDisconnected(c: CameraDevice) { failAll("La cámara se desconectó") }
                override fun onError(c: CameraDevice, e: Int) { failAll("Error de cámara ($e)") }
            }, h)
        }.onFailure { failAll("No se pudo abrir la cámara") }
    }

    private fun pump() {
        if (closed || !ready) return
        if (cur == null) cur = synchronized(lock) { jobs.removeFirstOrNull() }.also { curIdx = 0 }
        val job = cur
        if (job == null) { h.removeCallbacks(idleTask); h.postDelayed(idleTask, 1500); return }
        h.removeCallbacks(idleTask)
        if (!inFlight && curIdx < job.count) shoot()
    }

    private fun shoot() {
        val c = dev ?: return; val s = sess ?: return; val r = jr ?: return
        inFlight = true
        runCatching {
            val rq = c.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(r.surface); set(CaptureRequest.JPEG_ORIENTATION, orient); set(CaptureRequest.JPEG_QUALITY, 96.toByte())
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                if (hqNr) set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY)
                if (hqEdge) set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_HIGH_QUALITY)
            }
            s.capture(rq.build(), null, h)
            h.removeCallbacks(shotTimeout); h.postDelayed(shotTimeout, 8000)
        }.onFailure { failAll("No se pudo capturar") }
    }

    private fun onJpeg(rd: ImageReader) {
        val img = runCatching { rd.acquireNextImage() }.getOrNull() ?: return
        val bytes = try { val b = img.planes[0].buffer; ByteArray(b.remaining()).also { b.get(it) } } finally { img.close() }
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
        runCatching { sess?.close() }; runCatching { dev?.close() }; runCatching { jr?.close() }; runCatching { pr?.close() }
        th.quitSafely()
        if (err != null) pend.forEach { runCatching { it.fail(err) } }
        onClosed(this)
    }
}

/** Utilidades de foto: captura simple/ráfaga para la pantalla local, nombres, miniaturas y guardado. */
object PhotoShot {
    /** Una foto con la cámara indicada (pantalla «Foto» local). */
    fun capture(ctx: Context, front: Boolean, done: (ByteArray?, String) -> Unit) = burst(ctx, front, 1, { _, b -> done(b, "") }, { done(null, it) })

    /** [n] fotos seguidas; [onShot] se llama por cada una en cuanto está lista. */
    fun burst(ctx: Context, front: Boolean, n: Int, onShot: (Int, ByteArray) -> Unit, onFail: (String) -> Unit) {
        val rig = PhotoRig(ctx, front) {}
        rig.add(PhotoRig.Job(n, { i, _, b -> onShot(i, b) }, onFail))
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

    fun fileName(front: Boolean) = "Foto-" + (if (front) "frontal" else "trasera") + "-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".jpg"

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
    private val pending = java.util.concurrent.atomic.AtomicInteger(0)
    private val thumbEx = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val sendEx = java.util.concurrent.Executors.newSingleThreadExecutor()

    private fun maybeStop() { synchronized(rigs) { if (rigs.isEmpty() && pending.get() <= 0) stopSelf() } }

    override fun onDestroy() { thumbEx.shutdown(); sendEx.shutdown(); super.onDestroy() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val peer = intent?.getStringExtra("peer") ?: run { stopSelf(); return START_NOT_STICKY }
        val front = intent.getBooleanExtra("front", false)
        val count = intent.getIntExtra("count", 1).coerceIn(1, 10)
        val n = Notification.Builder(this, App.CH_SVC).setSmallIcon(R.drawable.ic_stat).setContentTitle("Syncro").setOngoing(true).build()
        runCatching { startForeground(5, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA) }.onFailure { stopSelf(); return START_NOT_STICKY }
        val e = App.engine
        val stamp = PhotoShot.stamp()
        var got = 0
        pending.addAndGet(count)
        val job = PhotoRig.Job(count, { i, total, jpg ->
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
            pending.addAndGet(-(count - got)); maybeStop()
        })
        synchronized(rigs) {
            var r = rigs[front]
            if (r == null || !r.add(job)) {
                r = PhotoRig(this, front) { rig -> synchronized(rigs) { if (rigs[front] === rig) rigs.remove(front) }; maybeStop() }
                rigs[front] = r; r.add(job)
            }
        }
        return START_NOT_STICKY
    }

    companion object {
        fun start(ctx: Context, peer: String, front: Boolean, count: Int = 1) {
            runCatching { ctx.startForegroundService(Intent(ctx, PhotoService::class.java).putExtra("peer", peer).putExtra("front", front).putExtra("count", count)) }
        }
    }
}
