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

/** Captura una foto fija con la cámara trasera o frontal (Camera2), sin vista previa y sin notificaciones. */
object PhotoShot {
    @SuppressLint("MissingPermission")
    fun capture(ctx: Context, front: Boolean, done: (ByteArray?, String) -> Unit) {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val want = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        val id = runCatching { cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == want } }.getOrNull()
        if (id == null) { done(null, if (front) "Este equipo no tiene cámara frontal" else "Este equipo no tiene cámara trasera"); return }
        if (ctx.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { done(null, "Falta el permiso de cámara de Syncro"); return }
        val ch = cm.getCameraCharacteristics(id)
        val size = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(ImageFormat.JPEG)
            ?.filter { it.width.toLong() * it.height <= 12_000_000L }?.maxByOrNull { it.width.toLong() * it.height } ?: Size(1280, 720)
        val orient = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val th = HandlerThread("photo").apply { start() }
        val h = Handler(th.looper)
        val reader = ImageReader.newInstance(size.width, size.height, ImageFormat.JPEG, 2)
        var dev: CameraDevice? = null
        var sess: CameraCaptureSession? = null
        val finished = AtomicBoolean(false)
        fun finish(b: ByteArray?, msg: String) {
            if (!finished.compareAndSet(false, true)) return
            runCatching { sess?.close() }; runCatching { dev?.close() }; runCatching { reader.close() }; runCatching { th.quitSafely() }
            done(b, msg)
        }
        var frames = 0
        val shotFlag = AtomicBoolean(false)
        reader.setOnImageAvailableListener({ rd ->
            val img = rd.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                if (shotFlag.get()) {
                    val b = img.planes[0].buffer; val a = ByteArray(b.remaining()); b.get(a)
                    finish(a, "")
                } else if (++frames == 8) {
                    shotFlag.set(true) // la exposición ya se estabilizó: se pide la foto fija
                    val s = sess; val c = dev
                    if (s != null && c != null) {
                        runCatching { s.stopRepeating() }
                        val rq = c.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                            addTarget(reader.surface); set(CaptureRequest.JPEG_ORIENTATION, orient); set(CaptureRequest.JPEG_QUALITY, 92)
                            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                        }
                        runCatching { s.capture(rq.build(), null, h) }.onFailure { finish(null, "No se pudo capturar") }
                    }
                }
            } finally { img.close() }
        }, h)
        h.postDelayed({ finish(null, "La cámara tardó demasiado (¿está en uso por otra app?)") }, 9000)
        runCatching {
            cm.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(c: CameraDevice) {
                    dev = c
                    runCatching {
                        c.createCaptureSession(listOf(reader.surface), object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(s: CameraCaptureSession) {
                                sess = s
                                val rq = c.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                    addTarget(reader.surface); set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                                }
                                runCatching { s.setRepeatingRequest(rq.build(), null, h) }.onFailure { finish(null, "No se pudo iniciar la cámara") }
                            }
                            override fun onConfigureFailed(s: CameraCaptureSession) { finish(null, "No se pudo configurar la cámara") }
                        }, h)
                    }.onFailure { finish(null, "No se pudo configurar la cámara") }
                }
                override fun onDisconnected(c: CameraDevice) { finish(null, "La cámara se desconectó") }
                override fun onError(c: CameraDevice, e: Int) { finish(null, "Error de cámara ($e)") }
            }, h)
        }.onFailure { finish(null, "No se pudo abrir la cámara") }
    }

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

/** Foto pedida desde otro equipo: servicio mínimo y silencioso (Android exige uno para usar la cámara en segundo plano). */
class PhotoService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val peer = intent?.getStringExtra("peer") ?: run { stopSelf(); return START_NOT_STICKY }
        val front = intent.getBooleanExtra("front", false)
        val n = Notification.Builder(this, App.CH_SVC).setSmallIcon(R.drawable.ic_stat).setContentTitle("Syncro").setOngoing(true).build()
        runCatching { startForeground(5, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA) }.onFailure { stopSelf(); return START_NOT_STICKY }
        PhotoShot.capture(this, front) { jpg, err ->
            val e = App.engine
            if (jpg == null) { e.toast("Foto remota: $err"); stopSelf() }
            else Thread {
                val name = PhotoShot.fileName(front)
                if (peer.isEmpty()) { // desde el widget: se guarda en este teléfono (Imágenes/Syncro)
                    e.toast(if (PhotoShot.save(this, name, jpg) != null) "Foto guardada en Imágenes/Syncro" else "No se pudo guardar la foto")
                } else e.sendFile(peer, name, jpg.size.toLong(), ByteArrayInputStream(jpg), "Fotos/$name", false, quiet = true)
                stopSelf()
            }.start()
        }
        return START_NOT_STICKY
    }

    companion object {
        fun start(ctx: Context, peer: String, front: Boolean) {
            runCatching { ctx.startForegroundService(Intent(ctx, PhotoService::class.java).putExtra("peer", peer).putExtra("front", front)) }
        }
    }
}
