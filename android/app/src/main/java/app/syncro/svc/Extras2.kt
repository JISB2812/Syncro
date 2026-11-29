package app.syncro.svc

import android.annotation.SuppressLint
import android.content.Context
import android.database.ContentObserver
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import app.syncro.App
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Copia automática de fotos nuevas al PC (solo con Wi‑Fi si así se elige). */
object PhotoBackup {
    private var obs: ContentObserver? = null
    private val h = Handler(Looper.getMainLooper())
    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)

    fun apply(ctx: Context) {
        val on = App.engine.ext.d.photoBackup
        if (on && obs == null) {
            obs = object : ContentObserver(h) { override fun onChange(selfChange: Boolean) { h.removeCallbacks(run); h.postDelayed(run, 4000) } }
            ctx.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, obs!!)
            if (App.engine.ext.d.photoLast == 0L) App.engine.extUpdate { it.copy(photoLast = System.currentTimeMillis() / 1000) } // solo fotos nuevas
        } else if (!on && obs != null) { ctx.contentResolver.unregisterContentObserver(obs!!); obs = null }
        appCtx = ctx.applicationContext
        if (on) h.postDelayed(run, 3000)
    }
    private var appCtx: Context? = null
    private val run = Runnable { appCtx?.let { scan(it) } }

    fun scan(ctx: Context) {
        val e = App.engine; val x = e.ext.d
        if (!x.photoBackup || x.photoPeer.isEmpty() || !busy.compareAndSet(false, true)) return
        Thread {
            try {
                val cm = ctx.getSystemService(ConnectivityManager::class.java)
                val wifi = cm.getNetworkCapabilities(cm.activeNetwork)?.let { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) } == true
                if (x.photoWifiOnly && !wifi) return@Thread
                if (e.state.value.devices.none { it.id == x.photoPeer && it.online }) return@Thread
                val since = x.photoLast
                var maxAdded = since
                ctx.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME,
                    MediaStore.Images.Media.SIZE, MediaStore.Images.Media.DATE_ADDED), "${MediaStore.Images.Media.DATE_ADDED} > ? AND ${MediaStore.Images.Media.IS_PENDING} = 0", arrayOf(since.toString()),
                    "${MediaStore.Images.Media.DATE_ADDED} ASC")?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0); val name = c.getString(1) ?: "foto_$id.jpg"; val size = c.getLong(2); val added = c.getLong(3)
                        val uri = android.content.ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(added * 1000))
                        e.sendFileAsync(x.photoPeer, name, size, false, "Fotos/$day/$name") { ctx.contentResolver.openInputStream(uri) }
                        maxAdded = maxOf(maxAdded, added)
                    }
                }
                if (maxAdded > since) e.extUpdate { it.copy(photoLast = maxAdded) }
            } finally { busy.set(false) }
        }.start()
    }
}

/** Burbuja flotante con hasta 6 botones favoritos. */
object Bubble {
    private var root: LinearLayout? = null
    private var wm: WindowManager? = null
    private val h = Handler(Looper.getMainLooper())

    fun apply(ctx: Context) {
        val on = App.engine.ext.d.bubble && Settings.canDrawOverlays(ctx)
        h.post { if (on) show(ctx.applicationContext) else hide() }
    }

    fun hide() { root?.let { r -> runCatching { wm?.removeView(r) } }; root = null }

    @SuppressLint("ClickableViewAccessibility")
    private fun show(ctx: Context) {
        if (root != null) { refresh(ctx); return }
        wm = ctx.getSystemService(WindowManager::class.java)
        val lp = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = 0; y = 400 }
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        root = box
        refresh(ctx)
        var dx = 0f; var dy = 0f; var sx = 0; var sy = 0; var moved = false
        val touch = View.OnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> { dx = ev.rawX; dy = ev.rawY; sx = lp.x; sy = lp.y; moved = false }
                MotionEvent.ACTION_MOVE -> { if (Math.abs(ev.rawX - dx) + Math.abs(ev.rawY - dy) > 12) moved = true
                    if (moved) { lp.x = sx + (ev.rawX - dx).toInt(); lp.y = sy + (ev.rawY - dy).toInt(); runCatching { wm?.updateViewLayout(box, lp) } } }
                MotionEvent.ACTION_UP -> if (!moved) toggle(ctx)
            }
            true
        }
        (box.getChildAt(0) as View).setOnTouchListener(touch)
        runCatching { wm?.addView(box, lp) }
    }

    private var open = false
    private fun toggle(ctx: Context) { open = !open; refresh(ctx) }

    private fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    private fun refresh(ctx: Context) {
        val box = root ?: return
        box.removeAllViews()
        val head = TextView(ctx).apply { text = if (open) "✕" else "⚡"; textSize = 20f; setTextColor(Color.BLACK); gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#22D3EE")) } ; layoutParams = LinearLayout.LayoutParams(dp(ctx, 48), dp(ctx, 48)) }
        box.addView(head)
        if (open) {
            val x = App.engine.ext.d
            val favs = x.favs.mapNotNull { id -> x.buttons.firstOrNull { it.id == id } }
            if (favs.isEmpty()) box.addView(TextView(ctx).apply { text = "Sin favoritos\n(Rutinas → Mis botones)"; textSize = 11f; setTextColor(Color.WHITE); setPadding(dp(ctx, 8), dp(ctx, 6), dp(ctx, 8), dp(ctx, 6))
                background = GradientDrawable().apply { cornerRadius = dp(ctx, 10).toFloat(); setColor(Color.parseColor("#E6161931")) } })
            favs.forEach { b -> box.addView(TextView(ctx).apply { text = "${b.icon} ${b.label}"; textSize = 13f; setTextColor(Color.WHITE); setPadding(dp(ctx, 12), dp(ctx, 8), dp(ctx, 12), dp(ctx, 8)); maxLines = 1
                background = GradientDrawable().apply { cornerRadius = dp(ctx, 12).toFloat(); setColor(Color.parseColor("#E6161931")) }
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(ctx, 6) }
                setOnClickListener { App.engine.runButton(b); open = false; refresh(ctx) } }) }
        }
    }
}
