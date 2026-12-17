package app.syncro.svc

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import app.syncro.App
import app.syncro.R
import app.syncro.core.Tv
import app.syncro.ui.MainActivity
import app.syncro.ui.ThemeStore

/**
 * Widgets de pantalla de inicio, uno por área:
 * Controlar (televisor, control rápido, foto), Automatizar (rutinas), Compartir (portapapeles, notificaciones,
 * leer después, carpeta sincronizada) y Seguridad. Se suman a «Equipos» y «Favoritos».
 * Cada widget describe celdas (texto + acción); [WidgetAct] ejecuta las acciones.
 */
data class WCell(val text: String, val act: WAct? = null)

/** Acción de un toque: k = tv | cmd | local | routine | photo | copy | url | route | clipsend | sync | panic. */
data class WAct(val k: String, val a: String = "", val b: String = "", val c: String = "")

/** Contenido de un widget: rejilla (hasta 6 botones) o lista (3 líneas + 2 botones). */
sealed class WView(val title: String) {
    class Grid(title: String, val cells: List<WCell>, val tap: WAct? = null) : WView(title)
    class Lines(title: String, val sub: String, val lines: List<WCell>, val b1: WCell?, val b2: WCell?) : WView(title)
}

abstract class SxWidget : AppWidgetProvider() {
    abstract fun view(ctx: Context): WView
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) { Widgets.render(ctx, this, m, ids) }
}

object Widgets {
    val ALL: List<() -> SxWidget> = listOf({ WTv() }, { WQuick() }, { WPhoto() }, { WRoutines() }, { WClip() }, { WNotifs() }, { WLater() }, { WSync() }, { WSecurity() })
    private val GRID = listOf(R.id.f1, R.id.f2, R.id.f3, R.id.f4, R.id.f5, R.id.f6)
    private val LINES = listOf(R.id.l1, R.id.l2, R.id.l3)
    @Volatile private var last = 0L

    /** Repinta todos los widgets colocados (como mucho cada 1,5 s). */
    fun refreshAll(ctx: Context, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - last < 1500) return
        last = now
        val m = AppWidgetManager.getInstance(ctx)
        ALL.forEach { mk -> val w = mk(); val ids = m.getAppWidgetIds(ComponentName(ctx, w.javaClass)); if (ids.isNotEmpty()) runCatching { render(ctx, w, m, ids) } }
        runCatching { SyncroWidget.refresh(ctx); SyncroFavWidget.refresh(ctx) }
    }

    private fun pi(ctx: Context, w: SxWidget, slot: Int, a: WAct): PendingIntent {
        val code = (w.javaClass.simpleName.hashCode() and 0xffff) * 16 + slot
        if (a.k == "route" || a.k == "url" || a.k == "clipsend") {
            val i = when (a.k) {
                "url" -> Intent(Intent.ACTION_VIEW, Uri.parse(a.a))
                "clipsend" -> Intent(ctx, ClipReadActivity::class.java).putExtra("manual", true)
                else -> Intent(ctx, MainActivity::class.java).putExtra("route", a.a).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return PendingIntent.getActivity(ctx, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val i = Intent(ctx, WidgetAct::class.java).setAction("app.syncro.W." + a.k).putExtra("a", a.a).putExtra("b", a.b).putExtra("c", a.c)
        return PendingIntent.getBroadcast(ctx, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun render(ctx: Context, w: SxWidget, m: AppWidgetManager, ids: IntArray) {
        val t = ThemeStore.colors()
        val v = w.view(ctx)
        val rv: RemoteViews
        when (v) {
            is WView.Grid -> {
                rv = RemoteViews(ctx.packageName, R.layout.widget_favs)
                GRID.forEachIndexed { i, id ->
                    val c = v.cells.getOrNull(i)
                    if (c == null) { rv.setViewVisibility(id, if (i < 3 && v.cells.isEmpty()) View.INVISIBLE else View.GONE); return@forEachIndexed }
                    rv.setViewVisibility(id, View.VISIBLE); rv.setTextViewText(id, c.text); rv.setTextColor(id, t.text)
                    c.act?.let { rv.setOnClickPendingIntent(id, pi(ctx, w, i, it)) }
                }
                v.tap?.let { rv.setOnClickPendingIntent(R.id.root, pi(ctx, w, 15, it)) }
            }
            is WView.Lines -> {
                rv = RemoteViews(ctx.packageName, R.layout.widget_lines)
                rv.setTextViewText(R.id.sub, v.sub); rv.setTextColor(R.id.sub, t.muted)
                rv.setViewVisibility(R.id.sub, if (v.sub.isEmpty()) View.GONE else View.VISIBLE)
                LINES.forEachIndexed { i, id ->
                    val c = v.lines.getOrNull(i)
                    if (c == null) { rv.setViewVisibility(id, View.GONE); return@forEachIndexed }
                    rv.setViewVisibility(id, View.VISIBLE); rv.setTextViewText(id, c.text); rv.setTextColor(id, t.text)
                    c.act?.let { rv.setOnClickPendingIntent(id, pi(ctx, w, i, it)) }
                }
                listOf(R.id.b1 to v.b1, R.id.b2 to v.b2).forEachIndexed { i, (id, c) ->
                    if (c == null) { rv.setViewVisibility(id, View.GONE); return@forEachIndexed }
                    rv.setViewVisibility(id, View.VISIBLE); rv.setTextViewText(id, c.text)
                    rv.setTextColor(id, if (i == 0) t.onAccent else t.text)
                    if (Build.VERSION.SDK_INT >= 31) rv.setColorStateList(id, "setBackgroundTintList", ColorStateList.valueOf(if (i == 0) t.accent else t.surface2))
                    c.act?.let { rv.setOnClickPendingIntent(id, pi(ctx, w, 10 + i, it)) }
                }
            }
        }
        rv.setTextViewText(R.id.title, v.title); rv.setTextColor(R.id.title, t.text)
        if (Build.VERSION.SDK_INT >= 31) rv.setColorStateList(R.id.root, "setBackgroundTintList", ColorStateList.valueOf(t.surface))
        m.updateAppWidget(ids, rv)
    }

    fun ago(ts: Long): String {
        val s = (System.currentTimeMillis() - (if (ts > 1_000_000_000_000L) ts else ts * 1000)) / 1000
        return when { s < 60 -> "ahora"; s < 3600 -> "hace ${s / 60} min"; s < 86400 -> "hace ${s / 3600} h"; else -> "hace ${s / 86400} d" }
    }
}

/** Ejecuta la acción tocada en un widget. */
class WidgetAct : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val k = i.action?.removePrefix("app.syncro.W.") ?: return
        val a = i.getStringExtra("a") ?: ""; val b = i.getStringExtra("b") ?: ""; val c = i.getStringExtra("c") ?: ""
        val e = App.engine
        when (k) {
            "tv" -> Tv.run(a, b, c)
            "cmd" -> if (!e.sendCmd(a, b, c)) e.toast("Equipo sin conexión")
            "local" -> e.runLocal(b, c)
            "routine" -> { e.runRoutine(a); e.toast("Ejecutando rutina") }
            "photo" -> if (a.isEmpty()) PhotoService.start(ctx, "", b == "front") else e.sendCmd(a, if (b == "front") "photo_front" else "photo_back")
            "copy" -> { ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Syncro", a)); e.toast("Copiado") }
            "sync" -> { Thread { e.syncRound(true) }.start(); e.toast("Sincronizando…") }
            "panic" -> { e.panic(); e.toast("Control remoto cortado") }
        }
        Widgets.refreshAll(ctx, true)
    }
}

// ================= Controlar =================

class WTv : SxWidget() {
    override fun view(ctx: Context): WView {
        val tv = Tv.state.value.firstOrNull { it.dev.paired }
            ?: return WView.Grid("📺 Sin TV emparejada · toca para añadir", emptyList(), WAct("route", "tv"))
        val id = tv.dev.id
        fun k(label: String, key: String) = WCell(label, WAct("tv", id, key))
        val st = if (!tv.online) "sin conexión" else listOfNotNull(if (tv.st.on) "encendida" else "en espera",
            if (tv.st.hasVol) (if (tv.st.muted) "silenciada" else "vol ${tv.st.vol}") else null).joinToString(" · ")
        return WView.Grid("📺 ${tv.dev.name} · $st", listOf(
            if (!tv.online && tv.dev.mac.isNotEmpty()) WCell("⏻\nEncender", WAct("tv", id, "wake")) else k("⏻\nEncender/apagar", "power"),
            k("🔇\nSilencio", "mute"), k("🏠\nInicio", "home"), k("🔉\nVol −", "vol_down"), k("🔊\nVol +", "vol_up"), k("↩\nAtrás", "back")),
            WAct("route", "tv"))
    }
}

/** Control rápido del primer equipo conectado, con su estado en vivo en el título. */
class WQuick : SxWidget() {
    override fun view(ctx: Context): WView {
        val d = App.engine.state.value.devices.firstOrNull { it.online && it.canCmd }
            ?: return WView.Grid("Sin equipos conectados · toca para abrir", emptyList(), WAct("route", "devices"))
        val sx = d.status?.sx
        val st = buildList {
            sx?.optInt("vol", -1)?.takeIf { it >= 0 }?.let { add(if (sx.optBoolean("muted")) "silenciado" else "vol $it %") }
            if (sx?.optBoolean("torch") == true) add("linterna")
            d.status?.bat?.takeIf { it >= 0 }?.let { add("$it %") }
        }.joinToString(" · ")
        fun c(label: String, cmd: String) = WCell(label, WAct("cmd", d.id, cmd))
        val pc = d.platform == "windows"
        return WView.Grid("${d.name}" + if (st.isNotEmpty()) " · $st" else "", listOf(
            c("🔒\nBloquear", "lock"), c((if (sx?.optBoolean("muted") == true) "🔈\nCon sonido" else "🔇\nSilencio"), "mute"),
            c("⏯\nPlay/pausa", "play"), c("🔉\nVol −", "vol_down"), c("🔊\nVol +", "vol_up"),
            if (pc) c("🌙\nSuspender", "sleep") else c("🔦\nLinterna", "torch")),
            WAct("route", "cmds"))
    }
}

class WPhoto : SxWidget() {
    override fun view(ctx: Context): WView {
        val others = App.engine.state.value.devices.filter { it.online && it.caps.optBoolean("photo") }.take(2)
        val cells = mutableListOf(WCell("📷\nTrasera (aquí)", WAct("photo", "", "back")), WCell("🤳\nFrontal (aquí)", WAct("photo", "", "front")),
            WCell("🖼\nAbrir Foto", WAct("route", "photo")))
        others.forEach { d -> cells += WCell("📷 ${d.name}\ntrasera", WAct("photo", d.id, "back")); cells += WCell("🤳 ${d.name}\nfrontal", WAct("photo", d.id, "front")) }
        return WView.Grid("Syncro · Foto sin avisos", cells.take(6))
    }
}

// ================= Automatizar =================

class WRoutines : SxWidget() {
    override fun view(ctx: Context): WView {
        val rs = App.engine.ext.d.routines
        if (rs.isEmpty()) return WView.Grid("Sin rutinas · toca para crear una", emptyList(), WAct("route", "routines"))
        return WView.Grid("Syncro · Rutinas", rs.take(6).map { WCell("${it.icon}\n${it.name}", WAct("routine", it.id)) })
    }
}

// ================= Compartir =================

class WClip : SxWidget() {
    override fun view(ctx: Context): WView {
        val items = App.engine.state.value.clip.filter { it.image == null && it.text.isNotBlank() }.take(3)
        return WView.Lines("📋 Portapapeles", if (items.isEmpty()) "Lo que copies en otros equipos aparece aquí" else "Toca un texto para copiarlo",
            items.map { WCell("${it.text.take(120)}\n${it.from} · ${Widgets.ago(it.ts)}", WAct("copy", it.text)) },
            WCell("Enviar lo copiado", WAct("clipsend")), WCell("Abrir", WAct("route", "clip")))
    }
}

class WNotifs : SxWidget() {
    override fun view(ctx: Context): WView {
        val ns = App.engine.state.value.notifs.take(3)
        return WView.Lines("🔔 Notificaciones de tus equipos", if (ns.isEmpty()) "Sin notificaciones recientes" else "",
            ns.map { WCell("${it.title.ifEmpty { it.app }}: ${it.text}\n${it.from} · ${Widgets.ago(it.ts)}", WAct("route", "notifs")) },
            WCell("Ver todas", WAct("route", "notifs")), null)
    }
}

class WLater : SxWidget() {
    override fun view(ctx: Context): WView {
        val l = App.engine.ext.d.readLater.filter { !it.del && !it.done }.sortedByDescending { it.ts }
        return WView.Lines("🔖 Leer después", if (l.isEmpty()) "Comparte un enlace a Syncro para guardarlo" else "${l.size} pendientes · toca para abrir",
            l.take(3).map { WCell(it.title.ifEmpty { it.url }.take(100) + "\n" + (Uri.parse(it.url).host ?: ""), WAct("url", it.url)) },
            WCell("Abrir lista", WAct("route", "later")), null)
    }
}

class WSync : SxWidget() {
    override fun view(ctx: Context): WView {
        val fs = App.engine.fsync
            ?: return WView.Lines("🔁 Carpeta sincronizada", "Desactivada · actívala en Syncro → Sincronizar", emptyList(), WCell("Activar", WAct("route", "sync")), null)
        val log = synchronized(fs) { fs.log.take(2) }
        return WView.Lines("🔁 Carpeta sincronizada", app.syncro.core.plural(fs.files(), "archivo") + (if (fs.pending() > 0) " · ${fs.pending()} en camino" else "") +
                (if (fs.last > 0) " · última: ${Widgets.ago(fs.last)}" else "") + if (fs.err.isNotEmpty()) " · ${fs.err}" else "",
            log.map { (k, n, ts) -> WCell("$n\n$k · ${Widgets.ago(ts)}", WAct("route", "sync")) },
            WCell("Sincronizar ahora", WAct("sync")), WCell("Abrir", WAct("route", "sync")))
    }
}

// ================= Equipos y seguridad =================

class WSecurity : SxWidget() {
    override fun view(ctx: Context): WView {
        val st = App.engine.state.value
        val day = System.currentTimeMillis() - 86_400_000
        val blocked = st.activity.count { (it.kind.contains("bloq") || it.kind.contains("deneg")) && (if (it.ts > 1_000_000_000_000L) it.ts else it.ts * 1000) > day }
        val ctl = st.controlling
        return WView.Lines(if (ctl.isEmpty()) "🛡 Nadie controla este teléfono" else "⚠ ${ctl.joinToString(", ")} controla este teléfono",
            "${st.devices.size} equipos vinculados · $blocked intentos bloqueados o denegados en 24 h",
            st.activity.take(2).map { WCell("${it.peer.ifEmpty { "Este teléfono" }}: ${it.kind} ${it.detail}".take(110) + "\n" + Widgets.ago(it.ts), WAct("route", "activity")) },
            WCell(if (ctl.isEmpty()) "Cortar todo" else "CORTAR CONTROL", WAct("panic")), WCell("Seguridad", WAct("route", "security")))
    }
}
