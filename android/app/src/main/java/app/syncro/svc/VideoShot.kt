package app.syncro.svc

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.camera2.*
import android.media.CamcorderProfile
import android.media.MediaRecorder
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import app.syncro.App
import app.syncro.R
import java.io.ByteArrayInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/** Graba un video corto con la cámara trasera o frontal (Camera2 + MediaRecorder), sin vista previa ni notificaciones. */
object VideoShot {
    fun fileName(front: Boolean) = "Video-" + (if (front) "frontal" else "trasera") + "-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".mp4"

    /** Guarda en Películas/Syncro (solo cuando se graba y no se envía a ningún equipo). Devuelve el Uri o null. */
    fun save(ctx: Context, name: String, file: java.io.File): android.net.Uri? = runCatching {
        val cv = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Video.Media.DISPLAY_NAME, name); put(android.provider.MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(android.provider.MediaStore.Video.Media.RELATIVE_PATH, android.os.Environment.DIRECTORY_MOVIES + "/Syncro")
        }
        val u = ctx.contentResolver.insert(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv)!!
        ctx.contentResolver.openOutputStream(u)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        u
    }.getOrNull()

    /** Abre el selector de compartir del sistema con el video (vía FileProvider). */
    fun share(ctx: Context, name: String, file: java.io.File) = runCatching {
        val dst = java.io.File(ctx.cacheDir, "clip").apply { mkdirs() }.let { java.io.File(it, name) }
        if (dst != file) file.copyTo(dst, overwrite = true)
        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", dst)
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Compartir video").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    @SuppressLint("MissingPermission")
    fun capture(ctx: Context, front: Boolean, secs: Int, lensId: String? = null, done: (java.io.File?, String) -> Unit) {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val want = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        val id = lensId?.takeIf { lid -> runCatching { cm.getCameraCharacteristics(lid).get(CameraCharacteristics.LENS_FACING) == want }.getOrDefault(false) }
            ?: CamLens.best(ctx, front)
            // Igual que en CamLens.list: un id que falle no debe tumbar la búsqueda de los demás.
            ?: runCatching { cm.cameraIdList.toList() }.getOrDefault(emptyList())
                .firstOrNull { id -> runCatching { cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == want }.getOrDefault(false) }
        if (id == null) { done(null, if (front) "Este equipo no tiene cámara frontal" else "Este equipo no tiene cámara trasera"); return }
        if (ctx.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { done(null, "Falta el permiso de cámara de Syncro"); return }
        val withAudio = ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        // Tope subido de 30s a 3 min: a resolución 1080p/4K un clip de 3 min pesa decenas de MB, pero la
        // transferencia ya reanuda por hash si se corta, así que ya no hace falta limitarlo tan corto.
        val dur = secs.coerceIn(2, 180)
        val out = java.io.File(ctx.cacheDir, "clip").apply { mkdirs() }.let { java.io.File(it, "sx_${System.currentTimeMillis()}.mp4") }
        val th = HandlerThread("video").apply { start() }
        val h = Handler(th.looper)
        var dev: CameraDevice? = null
        var sess: CameraCaptureSession? = null
        var rec: MediaRecorder? = null
        val finished = AtomicBoolean(false)
        fun finish(ok: Boolean, msg: String) {
            if (!finished.compareAndSet(false, true)) return
            val stopped = if (ok) runCatching { rec?.stop() }.isSuccess else false
            runCatching { rec?.reset(); rec?.release() }
            runCatching { sess?.close() }; runCatching { dev?.close() }; runCatching { th.quitSafely() }
            if (ok && stopped && out.length() > 0) done(out, "") else { runCatching { out.delete() }; done(null, msg) }
        }
        runCatching {
            // Resolución más alta que el equipo soporte para ESA cámara (antes se forzaba 720p en las dos). El id de
            // Camera2 no siempre es un número de cámara "clásico" válido para CamcorderProfile; si no lo es, se cae
            // a los perfiles genéricos (que igual cubren la gran mayoría de teléfonos).
            val camIdx = id.toIntOrNull()
            fun has(q: Int) = if (camIdx != null) CamcorderProfile.hasProfile(camIdx, q) else CamcorderProfile.hasProfile(q)
            @Suppress("DEPRECATION") fun get(q: Int) = if (camIdx != null) CamcorderProfile.get(camIdx, q) else CamcorderProfile.get(q)
            val quality = listOf(CamcorderProfile.QUALITY_2160P, CamcorderProfile.QUALITY_1080P, CamcorderProfile.QUALITY_720P, CamcorderProfile.QUALITY_480P)
                .firstOrNull { has(it) } ?: CamcorderProfile.QUALITY_LOW
            val p = get(quality)
            val r = @Suppress("DEPRECATION") MediaRecorder()
            r.setOrientationHint(cm.getCameraCharacteristics(id).get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90)
            if (withAudio) r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            if (withAudio) r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            // El bitrate recomendado del perfio (no un tope artificial de 4 Mbps) es lo que de verdad evita el
            // bloqueo/"pixelado" en 1080p/4K; con 720p ya sale bien con mucho menos, así que no hace falta forzarlo.
            r.setVideoEncodingBitRate(p.videoBitRate)
            r.setVideoFrameRate(p.videoFrameRate.coerceAtMost(30))
            r.setVideoSize(p.videoFrameWidth, p.videoFrameHeight)
            r.setOutputFile(out.absolutePath)
            r.setMaxDuration(dur * 1000)
            r.setOnInfoListener { _, what, _ -> if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) finish(true, "") }
            r.prepare()
            rec = r
            cm.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(c: CameraDevice) {
                    if (finished.get()) { runCatching { c.close() }; return }
                    dev = c
                    runCatching {
                        c.createCaptureSession(listOf(r.surface), object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(s: CameraCaptureSession) {
                                sess = s
                                runCatching {
                                    val rq = c.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                                        addTarget(r.surface); set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                                        set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
                                        set(CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_HIGH_QUALITY)
                                    }
                                    s.setRepeatingRequest(rq.build(), null, h)
                                    r.start()
                                    h.postDelayed({ finish(true, "") }, dur * 1000L + 500)
                                }.onFailure { finish(false, "No se pudo iniciar la grabación") }
                            }
                            override fun onConfigureFailed(s: CameraCaptureSession) { finish(false, "No se pudo configurar la cámara") }
                        }, h)
                    }.onFailure { finish(false, "No se pudo configurar la cámara") }
                }
                override fun onDisconnected(c: CameraDevice) { finish(false, "La cámara se desconectó") }
                override fun onError(c: CameraDevice, e: Int) { finish(false, "Error de cámara ($e)") }
            }, h)
        }.onFailure { finish(false, "No se pudo abrir la cámara") }
        h.postDelayed({ if (!finished.get()) finish(false, "La cámara tardó demasiado") }, dur * 1000L + 9000)
    }
}

/** Video pedido desde otro equipo: servicio mínimo y silencioso, igual que las fotos (solo avisa a quien lo pidió). */
class VideoService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val peer = intent?.getStringExtra("peer") ?: run { stopSelf(); return START_NOT_STICKY }
        val front = intent.getBooleanExtra("front", false)
        val secs = intent.getIntExtra("secs", 8)
        val n = Notification.Builder(this, App.CH_SVC).setSmallIcon(App.svcIcon()).let { b -> App.svcColor()?.let { c -> b.setColor(c) }; b }.setContentTitle("Syncro").setOngoing(true).build()
        runCatching { startForeground(6, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) }.onFailure { stopSelf(); return START_NOT_STICKY }
        VideoShot.capture(this, front, secs) { file, err ->
            val e = App.engine
            if (file == null) { e.toast("Video remoto: $err"); stopSelf() }
            else Thread {
                val name = VideoShot.fileName(front)
                if (peer.isEmpty()) {
                    val u = VideoShot.save(this@VideoService, name, file)
                    e.toast(if (u != null) "Video guardado en Películas/Syncro" else "No se pudo guardar el video")
                } else e.sendFile(peer, name, file.length(), file.inputStream(), "Videos/$name", false, quiet = true)
                runCatching { file.delete() }
                stopSelf()
            }.start()
        }
        return START_NOT_STICKY
    }

    companion object {
        fun start(ctx: Context, peer: String, front: Boolean, secs: Int = 8) {
            runCatching { ctx.startForegroundService(Intent(ctx, VideoService::class.java).putExtra("peer", peer).putExtra("front", front).putExtra("secs", secs)) }
        }
    }
}
