package app.syncro.svc

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import app.syncro.App
import org.json.JSONObject
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Servicio de accesibilidad:
 *  - Control remoto: toques, gestos, texto y botones globales enviados desde otro equipo.
 *  - Periféricos compartidos: cursor propio dibujado en pantalla que sigue al ratón del PC.
 *  - Portapapeles automático: detecta cuándo copias y lo lee un instante para enviarlo.
 */
class SyncroAccess : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private inline fun safe(block: () -> Unit) { try { block() } catch (_: Throwable) { } }
    private lateinit var wm: WindowManager
    private var lastClipTrigger = 0L

    // KVM
    private var cursor: CursorView? = null
    private var kvmEdge: String? = null
    private var cx = 0f
    private var cy = 0f
    private var downAt = 0L
    private var downX = 0f
    private var downY = 0f
    private var btnDown = -1
    private var push = 0f

    override fun onServiceConnected() {
        instance = this
        wm = getSystemService(WindowManager::class.java)
        AccessGuard.onConnected(this)
        runCatching { App.engine.updateSettings { } } // vuelve a anunciar capacidades (control disponible)
        main.post(usageTick)
    }

    // ---------- uso diario por app (límite controlable desde otro equipo) ----------
    @Volatile private var fgPkg = ""
    private val usageTick = object : Runnable {
        override fun run() {
            safe {
                val pkg = fgPkg
                if (pkg.isNotEmpty() && pkg != packageName && AppGuard.limitMinutes(this@SyncroAccess, pkg) != null) {
                    AppGuard.addUsage(this@SyncroAccess, pkg, 20)
                    if (AppGuard.overLimit(this@SyncroAccess, pkg) && !AppGuard.isGranted(pkg) && pkg != lastLockedPkg) {
                        lastLockedPkg = pkg
                        performGlobalAction(GLOBAL_ACTION_HOME)
                        main.postDelayed({ runCatching { AppLockActivity.start(this@SyncroAccess, pkg) } }, 200)
                    }
                }
            }
            main.postDelayed(this, 20_000)
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        runCatching { App.engine.updateSettings { } } // los otros equipos dejan de ofrecer «controlar»
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        kvmLeave()
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onInterrupt() {}

    // ---------- portapapeles ----------

    private val copyRx = Regex("(?i)(^|\\b)(copy|copiar|copiad[oa]s?|copied|copier|copié|kopieren|kopiert|copia(to)?|copiar texto|copy link|copiar enlace|copiar vínculo)(\\b|$)")
    private val copiedRx = Regex("(?i)(copi|copied|kopiert|presse-papiers|portapapeles|clipboard)")

    // Cualquier excepción aquí cerraría el proceso y Android desactivaría la accesibilidad: nunca se deja escapar.
    override fun onAccessibilityEvent(e: AccessibilityEvent) { try { onEvent(e) } catch (_: Throwable) { } }

    private var lastLockedPkg = ""
    private fun onEvent(e: AccessibilityEvent) {
        val pkg = e.packageName?.toString() ?: ""
        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && pkg.isNotEmpty()) fgPkg = pkg
        val selfExempt = pkg == packageName && AppGuard.selfExempt(e.className?.toString() ?: "")
        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && pkg.isNotEmpty() && pkg != lastLockedPkg && !selfExempt
            && AppGuard.isLocked(this, pkg) && !AppGuard.isGranted(pkg)) {
            lastLockedPkg = pkg
            performGlobalAction(GLOBAL_ACTION_HOME)
            main.postDelayed({ runCatching { AppLockActivity.start(this, pkg) } }, 200)
        } else if (pkg != lastLockedPkg) lastLockedPkg = ""
        if (!App.engine.settings.clipSync) return
        if (pkg == packageName) return
        val text = (e.text.joinToString(" ") + " " + (e.contentDescription ?: "")).trim()
        if (text.isEmpty()) return
        val trigger = when (e.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED, AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> text.length < 40 && copyRx.containsMatchIn(text)
            AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED -> (e.className?.contains("Toast") == true) && copiedRx.containsMatchIn(text)
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, AccessibilityEvent.TYPE_ANNOUNCEMENT ->
                (pkg == "com.android.systemui" || e.eventType == AccessibilityEvent.TYPE_ANNOUNCEMENT) && copiedRx.containsMatchIn(text)
            else -> false
        }
        if (trigger) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastClipTrigger < 800) return
            lastClipTrigger = now
            main.postDelayed({ runCatching { ClipReadActivity.launch(this) } }, 250)
        }
    }

    // ---------- geometría ----------

    private fun screen(): Pair<Int, Int> = runCatching {
        val b = wm.maximumWindowMetrics.bounds
        b.width() to b.height()
    }.getOrElse {
        val p = android.graphics.Point()
        @Suppress("DEPRECATION") getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(0).getRealSize(p)
        p.x to p.y
    }

    private fun px(x: Double, y: Double): Pair<Float, Float> {
        val (w, h) = screen()
        return (x.coerceIn(0.0, 1.0) * (w - 1)).toFloat() to (y.coerceIn(0.0, 1.0) * (h - 1)).toFloat()
    }

    // ---------- gestos ----------

    private fun gesture(path: Path, dur: Long) {
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, max(1L, dur))).build()
        main.post { runCatching { dispatchGesture(g, null, null) } }
    }

    // ---- arrastre continuo (mantener y mover): trazo único que se va extendiendo ----
    private var dragStroke: GestureDescription.StrokeDescription? = null
    private var dragX = 0f; private var dragY = 0f; private var pendX = 0f; private var pendY = 0f
    private var dragBusy = false; private var dragPend = false; private var dragEnd = false

    private fun dragStep(): Unit = safe {
        val st = dragStroke ?: return@safe
        if (dragBusy || (!dragPend && !dragEnd)) return
        val last = dragEnd; dragPend = false
        val path = Path().apply { moveTo(dragX, dragY); lineTo(pendX, pendY) }
        val next = runCatching { st.continueStroke(path, 0, 40, !last) }.getOrNull() ?: run { dragStroke = null; return@safe }
        dragStroke = if (last) null else next
        dragX = pendX; dragY = pendY; dragBusy = true
        val cb = object : GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) { safe { dragBusy = false; dragStep() } }
            override fun onCancelled(g: GestureDescription?) { safe { dragBusy = false; dragStroke = null; dragEnd = false } }
        }
        runCatching { if (!dispatchGesture(GestureDescription.Builder().addStroke(next).build(), cb, main)) { dragBusy = false; dragStroke = null } }
            .onFailure { dragBusy = false; dragStroke = null } // si dispatchGesture lanza, no se queda "ocupado" para siempre
    }

    private fun dragStart(x: Float, y: Float): Unit = safe {
        dragEnd = false; dragPend = false; dragX = x; dragY = y; pendX = x; pendY = y
        val st = GestureDescription.StrokeDescription(Path().apply { moveTo(x, y) }, 0, 50, true)
        dragStroke = st; dragBusy = true
        val cb = object : GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) { safe { dragBusy = false; dragStep() } }
            override fun onCancelled(g: GestureDescription?) { safe { dragBusy = false; dragStroke = null } }
        }
        runCatching { if (!dispatchGesture(GestureDescription.Builder().addStroke(st).build(), cb, main)) { dragBusy = false; dragStroke = null } }
            .onFailure { dragBusy = false; dragStroke = null }
    }

    fun tap(x: Float, y: Float, long: Boolean = false) = gesture(Path().apply { moveTo(x, y) }, if (long) 650 else 40)

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long) =
        gesture(Path().apply { moveTo(x1, y1); lineTo(x2, y2) }, ms.coerceIn(60, 3000))

    private fun scroll(x: Float, y: Float, dy: Double, dx: Double = 0.0) {
        val (w, h) = screen()
        // Desplazamiento corto y lento: se comporta como una rueda, no como un lanzamiento.
        val dist = h * 0.12f * dy.toFloat().coerceIn(-4f, 4f)
        val ex = (x - dx.toFloat() * w * 0.12f).coerceIn(1f, w - 2f)
        val ey = (y - dist).coerceIn(1f, h - 2f)
        swipe(x, y, ex, ey, 260)
    }

    private fun global(a: String) {
        val act = when (a) {
            "back" -> GLOBAL_ACTION_BACK; "home" -> GLOBAL_ACTION_HOME; "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS; "quick" -> GLOBAL_ACTION_QUICK_SETTINGS
            "lock" -> GLOBAL_ACTION_LOCK_SCREEN; "screenshot" -> GLOBAL_ACTION_TAKE_SCREENSHOT
            else -> return
        }
        main.post { runCatching { performGlobalAction(act) } }
    }

    // ---------- texto ----------

    private fun focused(): AccessibilityNodeInfo? =
        rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }

    private fun setText(n: AccessibilityNodeInfo, t: String, cursorPos: Int) {
        n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, t)
        })
        n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, cursorPos)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, cursorPos)
        })
    }

    private fun current(n: AccessibilityNodeInfo): Triple<String, Int, Int> {
        val t = if (n.isShowingHintText) "" else n.text?.toString() ?: ""
        var s = n.textSelectionStart; var e = n.textSelectionEnd
        if (s < 0 || s > t.length) s = t.length
        if (e < 0 || e > t.length) e = s
        return Triple(t, min(s, e), max(s, e))
    }

    fun typeText(s: String) = main.post { safe {
        val n = focused() ?: return@safe
        val (t, a, b) = current(n)
        setText(n, t.substring(0, a) + s + t.substring(b), a + s.length)
    } }

    private fun key(code: String, ch: String, ctrl: Boolean) = main.post { safe {
        if (ctrl) {
            val n = focused()
            when (code.lowercase()) {
                "a" -> n?.let { val (t, _, _) = current(it); it.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0); putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, t.length) }) }
                "c" -> n?.performAction(AccessibilityNodeInfo.ACTION_COPY)
                "x" -> n?.performAction(AccessibilityNodeInfo.ACTION_CUT)
                "v" -> n?.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            }
            return@safe
        }
        when (code) {
            "Escape" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "Backspace", "Delete" -> focused()?.let { n ->
                val (t, a, b) = current(n)
                if (a != b) setText(n, t.removeRange(a, b), a)
                else if (code == "Backspace" && a > 0) setText(n, t.removeRange(a - 1, a), a - 1)
                else if (code == "Delete" && a < t.length) setText(n, t.removeRange(a, a + 1), a)
            }
            "Enter" -> focused()?.let { n ->
                if (n.isMultiLine) { val (t, a, b) = current(n); setText(n, t.substring(0, a) + "\n" + t.substring(b), a + 1) }
                else if (Build.VERSION.SDK_INT >= 30) n.performAction(AccessibilityAction.ACTION_IME_ENTER.id)
            }
            "ArrowLeft", "ArrowRight", "Home", "End" -> focused()?.let { n ->
                val (t, a, _) = current(n)
                val p = when (code) { "ArrowLeft" -> max(0, a - 1); "ArrowRight" -> min(t.length, a + 1); "Home" -> 0; else -> t.length }
                n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, p); putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, p) })
            }
            "Space" -> typeTextNow(" ")
            "Tab" -> typeTextNow("\t")
            else -> if (ch.isNotEmpty()) typeTextNow(ch)
        }
    } }

    private fun typeTextNow(s: String) = safe {
        val n = focused() ?: return@safe
        val (t, a, b) = current(n)
        setText(n, t.substring(0, a) + s + t.substring(b), a + s.length)
    }

    // ---------- entrada remota ----------

    fun inject(m: JSONObject) { try { injectNow(m) } catch (_: Throwable) { } }

    private var lastHaptic = 0L

    /** Vibración breve para que quien tiene el teléfono en la mano note que alguien lo está controlando a
     * distancia. Se dispara solo en inicios de acción (no en cada movimiento) y con un mínimo de 400ms
     * entre toques, para que avise sin convertirse en un zumbido constante. Apagada por defecto.
     * Animación #7 del plan 360: el patrón ahora distingue el tipo de evento en vez de ser siempre el mismo
     * golpe de 18ms — un toque se siente distinto de un arrastre o de una tecla, sin tener que mirar la pantalla. */
    private fun hapticTick(k: String): Unit = safe {
        if (!App.engine.ext.d.hapticsOnControl) return@safe
        val now = SystemClock.elapsedRealtime()
        if (now - lastHaptic < 400) return@safe
        lastHaptic = now
        val v = getSystemService(android.os.Vibrator::class.java) ?: return@safe
        if (Build.VERSION.SDK_INT >= 26) {
            val eff = when (k) {
                "longpress" -> android.os.VibrationEffect.createOneShot(40, android.os.VibrationEffect.DEFAULT_AMPLITUDE) // un solo golpe, más largo
                "swipe", "dstart" -> android.os.VibrationEffect.createOneShot(10, 100) // más suave y corto: se repite seguido al arrastrar
                "key" -> android.os.VibrationEffect.createWaveform(longArrayOf(0, 10, 40, 10), intArrayOf(0, 180, 0, 180), -1) // doble golpecito, como una tecla
                else -> android.os.VibrationEffect.createOneShot(18, android.os.VibrationEffect.DEFAULT_AMPLITUDE) // click/down/global: el golpe simple de siempre
            }
            v.vibrate(eff)
        } else @Suppress("DEPRECATION") v.vibrate(18)
    }

    private fun injectNow(m: JSONObject) {
        val k = m.optString("k")
        val kvm = kvmEdge != null && !m.has("x")
        if (k in HAPTIC_KINDS) hapticTick(k)
        when (k) {
            "click" -> if (kvm) tap(cx, cy) else { val (x, y) = px(m.optDouble("x"), m.optDouble("y")); tap(x, y) }
            "longpress" -> { val (x, y) = px(m.optDouble("x"), m.optDouble("y")); tap(x, y, true) }
            "swipe" -> {
                val pts = m.optJSONArray("pts")
                if (pts != null && pts.length() >= 2) {
                    // Sigue el recorrido real del dedo/ratón: desplazamientos precisos, sin “lanzamientos”.
                    val path = Path()
                    for (i in 0 until pts.length()) {
                        val a = pts.getJSONArray(i); val (x, y) = px(a.getDouble(0), a.getDouble(1))
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    gesture(path, m.optLong("ms", 300).coerceIn(60, 4000))
                } else {
                    val (x1, y1) = px(m.optDouble("x1"), m.optDouble("y1")); val (x2, y2) = px(m.optDouble("x2"), m.optDouble("y2"))
                    swipe(x1, y1, x2, y2, m.optLong("ms", 300))
                }
            }
            "wheel" -> {
                val (x, y) = if (kvm || !m.has("x")) cx to cy else px(m.optDouble("x"), m.optDouble("y"))
                scroll(if (x == 0f && y == 0f) screen().first / 2f else x, if (x == 0f && y == 0f) screen().second / 2f else y, m.optDouble("dy"), m.optDouble("dx"))
            }
            "dstart" -> { val (x, y) = px(m.optDouble("x"), m.optDouble("y")); main.post { safe { dragStart(x, y) } } }
            "dmove" -> { val (x, y) = px(m.optDouble("x"), m.optDouble("y")); main.post { safe { pendX = x; pendY = y; dragPend = true; dragStep() } } }
            "dend" -> { val (x, y) = px(m.optDouble("x"), m.optDouble("y")); main.post { safe { pendX = x; pendY = y; dragEnd = true; dragStep() } } }
            "global" -> global(m.optString("act"))
            "text" -> typeText(m.optString("s"))
            "key" -> if (m.optBoolean("down", true)) key(m.optString("code"), m.optString("ch"), m.optBoolean("ctrl"))
            "rel" -> main.post { safe { moveCursor(m.optDouble("dx").toFloat(), m.optDouble("dy").toFloat()) } }
            "down" -> main.post { safe { btnDown = m.optInt("b"); downAt = SystemClock.elapsedRealtime(); downX = cx; downY = cy } }
            "up" -> main.post { safe { mouseUp(m.optInt("b")) } }
            "move" -> main.post { safe { val (x, y) = px(m.optDouble("x"), m.optDouble("y")); cx = x; cy = y; cursor?.let { place() } } }
        }
    }

    private fun mouseUp(b: Int): Unit = safe {
        val held = SystemClock.elapsedRealtime() - downAt
        btnDown = -1
        when (b) {
            1 -> global("back")
            2 -> global("home")
            else -> {
                val moved = hypot(cx - downX, cy - downY) > 12f
                if (moved) swipe(downX, downY, cx, cy, held) else tap(cx, cy, held > 550)
            }
        }
    }

    // ---------- periféricos compartidos (cursor en pantalla) ----------

    fun kvmEnter(edge: String, y: Double) {
        val (w, h) = screen()
        kvmEdge = edge
        when (edge) {
            "right" -> { cx = 2f; cy = (y * h).toFloat() }
            "left" -> { cx = w - 3f; cy = (y * h).toFloat() }
            "top" -> { cy = h - 3f; cx = (y * w).toFloat() }
            else -> { cy = 2f; cx = (y * w).toFloat() }
        }
        if (cursor == null) {
            val x = App.engine.ext.d
            val size = x.cursorSize.coerceIn(18, 40)
            val col = x.cursorColor.takeIf { it.isNotEmpty() }?.let { runCatching { Color.parseColor(it) }.getOrNull() } ?: Color.WHITE
            val v = CursorView(this, col)
            val lp = WindowManager.LayoutParams(dp(size), dp(size), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }
            runCatching { wm.addView(v, lp); cursor = v }
        }
        place()
    }

    fun kvmLeave() {
        kvmEdge = null
        cursor?.let { runCatching { wm.removeView(it) } }
        cursor = null
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun moveCursor(dx: Float, dy: Float): Unit = safe {
        if (kvmEdge == null) return@safe
        val (w, h) = screen()
        val f = 1.6f
        val nx = cx + dx * f; val ny = cy + dy * f
        // Salir por el borde de entrada → el cursor vuelve al PC.
        val over = when (kvmEdge) {
            "right" -> -nx; "left" -> nx - (w - 1); "top" -> ny - (h - 1); else -> -ny
        }
        push = if (over > 0) push + over else 0f
        if (push > 40f) {
            push = 0f
            val pos = if (kvmEdge == "right" || kvmEdge == "left") cy / h else cx / w
            App.engine.kvmExit(pos.toDouble())
            return@safe
        }
        cx = nx.coerceIn(0f, w - 1f); cy = ny.coerceIn(0f, h - 1f)
        place()
    }

    private fun place(): Unit = safe {
        val v = cursor ?: return@safe
        val lp = v.layoutParams as WindowManager.LayoutParams
        lp.x = cx.toInt(); lp.y = cy.toInt()
        runCatching { wm.updateViewLayout(v, lp) }
    }

    class CursorView(c: Context, fillColor: Int = Color.WHITE) : View(c) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor; style = Paint.Style.FILL }
        // Contorno oscuro si el color elegido es claro, claro si es oscuro, para que el cursor se vea en cualquier fondo.
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (androidx.core.graphics.ColorUtils.calculateLuminance(fillColor) > 0.5) Color.BLACK else Color.WHITE
            style = Paint.Style.STROKE; strokeWidth = 2.5f
        }
        override fun onDraw(c: Canvas) {
            val s = width / 26f
            val p = Path().apply {
                moveTo(1 * s, 1 * s); lineTo(1 * s, 20 * s); lineTo(6 * s, 15.5f * s); lineTo(10 * s, 24 * s)
                lineTo(13.5f * s, 22.5f * s); lineTo(9.5f * s, 14 * s); lineTo(16 * s, 14 * s); close()
            }
            c.drawPath(p, fill); c.drawPath(p, stroke)
        }
    }

    companion object {
        @Volatile var instance: SyncroAccess? = null
        private val HAPTIC_KINDS = setOf("click", "longpress", "swipe", "dstart", "down", "key", "global")
    }
}
