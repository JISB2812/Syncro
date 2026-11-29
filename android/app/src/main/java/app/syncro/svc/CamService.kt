package app.syncro.svc

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.ImageFormat
import android.hardware.camera2.*
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import app.syncro.App
import app.syncro.R

/** Usa la cámara trasera como webcam: envía JPEG al equipo que lo pidió (en el PC se ve en la sección Cámara). */
class CamService : Service() {
    private var dev: CameraDevice? = null
    private var sess: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var peer = ""
    @Volatile private var lastSent = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        peer = intent?.getStringExtra("peer") ?: run { stopSelf(); return START_NOT_STICKY }
        val n = Notification.Builder(this, App.CH_SHARE).setSmallIcon(R.drawable.ic_stat).setContentTitle("Cámara en uso")
            .setContentText("El teléfono funciona como webcam de otro equipo").setOngoing(true).build()
        startForeground(4, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { App.engine.toast("Falta el permiso de cámara en Syncro"); stopSelf(); return START_NOT_STICKY }
        thread = HandlerThread("cam").apply { start() }
        val h = Handler(thread!!.looper)
        val cm = getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK } ?: cm.cameraIdList.firstOrNull()
        if (id == null) { stopSelf(); return START_NOT_STICKY }
        val r = ImageReader.newInstance(1280, 720, ImageFormat.JPEG, 3); reader = r
        r.setOnImageAvailableListener({ rd ->
            val img = rd.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (now - lastSent >= 80) { lastSent = now; val b = img.planes[0].buffer; val a = ByteArray(b.remaining()); b.get(a); App.engine.sendCam(peer, a) }
            } finally { img.close() }
        }, h)
        runCatching {
            cm.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(c: CameraDevice) {
                    dev = c
                    c.createCaptureSession(listOf(r.surface), object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(s: CameraCaptureSession) {
                            sess = s
                            val rq = c.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(r.surface); set(CaptureRequest.JPEG_QUALITY, 70) }
                            s.setRepeatingRequest(rq.build(), null, h)
                            App.engine.camState(peer, true)
                        }
                        override fun onConfigureFailed(s: CameraCaptureSession) { stopSelf() }
                    }, h)
                }
                override fun onDisconnected(c: CameraDevice) { stopSelf() }
                override fun onError(c: CameraDevice, e: Int) { stopSelf() }
            }, h)
        }.onFailure { stopSelf() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        runCatching { sess?.close() }; runCatching { dev?.close() }; runCatching { reader?.close() }; runCatching { thread?.quitSafely() }
        if (peer.isNotEmpty()) App.engine.camState(peer, false)
        super.onDestroy()
    }

    companion object {
        fun start(ctx: Context, peer: String) { runCatching { ctx.startForegroundService(Intent(ctx, CamService::class.java).putExtra("peer", peer)) } }
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, CamService::class.java)) }
    }
}
