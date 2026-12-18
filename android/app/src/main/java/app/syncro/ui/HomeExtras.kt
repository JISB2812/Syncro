package app.syncro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.syncro.App
import app.syncro.core.Tv

/** Widgets adicionales del Inicio (v2.9). Cada uno se activa, ordena, redimensiona y configura en «Editar». */
object HomeExtras {
    private val IDS = setOf("photo", "favs", "routines", "state", "tv", "shortcuts", "battery", "sync", "later", "security", "note")
    fun has(id: String) = id in IDS

    @Composable
    fun Content(w: WidgetCfg, go: (String) -> Unit) {
        when (w.id) {
            "photo" -> Photo(go); "favs" -> Favs(go); "routines" -> Routines(go); "state" -> State(w.opt, go); "tv" -> TvRemoteMini(w.opt, go)
            "shortcuts" -> Shortcuts(w.opt, go); "battery" -> Battery(go); "sync" -> SyncMini(go); "later" -> Later(go)
            "security" -> Security(go); "note" -> Note()
        }
    }

    @Composable
    private fun Tile(label: String, modifier: Modifier = Modifier, sub: String? = null, on: Boolean? = null, primary: Boolean = false, onClick: () -> Unit) {
        val s = LocalSyn.current
        Column(modifier.heightIn(min = 54.dp).clip(s.shapeSm).background(if (primary) s.accent.copy(alpha = 0.22f) else s.surface2).clickable(onClick = onClick).padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, style = MaterialTheme.typography.labelSmall, color = if (on == true) s.accent else s.muted, maxLines = 1)
        }
    }

    /** Rejilla de 3 columnas. */
    @Composable
    private fun <T> Grid(items: List<T>, cols: Int = 3, cell: @Composable (T, Modifier) -> Unit) {
        val s = LocalSyn.current
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items.chunked(cols).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { cell(it, Modifier.weight(1f)) }; repeat(cols - row.size) { Spacer(Modifier.weight(1f)) } } }
        }
    }

    @Composable
    private fun Pills(p: List<Pair<String, Boolean>>) {
        val s = LocalSyn.current
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            p.forEach { (t, on) -> Row(Modifier.clip(CircleShape).background(s.surface2).padding(horizontal = 9.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(if (on) Color(0xFF34D399) else s.muted)); Spacer(Modifier.width(5.dp)); Text(t, style = MaterialTheme.typography.labelMedium) } }
        }
    }

    @Composable
    private fun Photo(go: (String) -> Unit) {
        val s = LocalSyn.current
        Row(Modifier.fillMaxWidth().clickable { go("photo") }, verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.PhotoCamera, null, tint = s.accent); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Text("Tomar foto", style = MaterialTheme.typography.titleMedium)
                Text("Con este u otros teléfonos · trasera o frontal", style = MaterialTheme.typography.bodySmall, color = s.muted) }
            Icon(Icons.Outlined.ChevronRight, null, tint = s.muted)
        }
    }

    @Composable
    private fun Favs(go: (String) -> Unit) {
        val st by App.engine.state.collectAsStateWithLifecycle()
        STitle(Icons.Outlined.Star, "Mis botones")
        val bs = st.x.favs.mapNotNull { id -> st.x.buttons.firstOrNull { it.id == id } }.ifEmpty { st.x.buttons.take(6) }
        if (bs.isEmpty()) { EmptyText("Crea botones en Rutinas → Mis botones."); SBtn("Crear", small = true) { go("routines") }; return }
        Grid(bs) { b, m -> Tile("${b.icon} ${b.label}", m) { App.engine.runButton(b); App.engine.toast(b.label) } }
    }

    @Composable
    private fun Routines(go: (String) -> Unit) {
        val st by App.engine.state.collectAsStateWithLifecycle()
        STitle(Icons.Outlined.Bolt, "Rutinas")
        if (st.x.routines.isEmpty()) { EmptyText("Ej.: «Modo película» con varias acciones."); SBtn("Crear rutina", small = true) { go("routines") }; return }
        Grid(st.x.routines.take(9)) { r, m -> Tile("${r.icon} ${r.name}", m, "${r.steps.size} pasos") { App.engine.runRoutine(r.id); App.engine.toast("Ejecutando «${r.name}»") } }
    }

    /** Estado en vivo de un equipo (elegido en ⚙) y acciones rápidas que muestran su estado. */
    @Composable
    private fun State(opt: String, go: (String) -> Unit) {
        val st by App.engine.state.collectAsStateWithLifecycle()
        val d = st.devices.firstOrNull { it.id == opt } ?: st.devices.firstOrNull { it.online && it.canCmd } ?: st.devices.firstOrNull()
        STitle(Icons.Outlined.Insights, if (d == null) "Estado" else "Estado de ${d.name}")
        if (d == null) { EmptyText("Vincula un equipo."); return }
        if (!d.online) { EmptyText("Sin conexión."); return }
        val p = statePills(d)
        if (p.isEmpty()) EmptyText("Este equipo no informa su estado (actualízalo a Syncro 2.5+).") else Pills(p)
        Spacer(Modifier.height(8.dp))
        val cmds = if (d.platform == "windows") listOf("mute" to "Silencio", "vol_down" to "Vol −", "vol_up" to "Vol +", "play" to "Play/pausa", "lock" to "Bloquear", "brightness_up" to "Brillo +")
                   else listOf("torch" to "Linterna", "mute" to "Silencio", "vol_down" to "Vol −", "vol_up" to "Vol +", "ringer" to "Modo", "lock" to "Bloquear")
        Grid(cmds) { (c, l), m -> val ss = cmdState(d, c); Tile(l, m, ss?.first, ss?.second) { App.engine.sendCmd(d.id, c) } }
        Spacer(Modifier.height(6.dp)); SBtn("Todas las funciones", small = true) { go("ctl:" + d.id) }
    }

    @Composable
    private fun TvRemoteMini(opt: String, go: (String) -> Unit) {
        val tvs by Tv.state.collectAsStateWithLifecycle()
        val v = tvs.firstOrNull { it.dev.id == opt && it.dev.paired } ?: tvs.firstOrNull { it.dev.paired }
        STitle(Icons.Outlined.Tv, v?.dev?.name ?: "Mando de TV")
        if (v == null) { EmptyText("Empareja tu TV primero."); SBtn("Añadir TV", small = true) { go("tv") }; return }
        LaunchedEffect(v.dev.id) { if (!v.online) Tv.send(v.dev.id, "connect") }
        Pills(tvPills(v)); Spacer(Modifier.height(8.dp))
        val id = v.dev.id
        val keys = listOf("power" to "⏻ Encender", "home" to "Inicio", "back" to "Atrás", "vol_down" to "Vol −", "mute" to "Silencio", "vol_up" to "Vol +",
            "left" to "◀", "ok" to "OK", "right" to "▶", "up" to "▲", "play_pause" to "⏯", "down" to "▼")
        Grid(keys) { (k, l), m -> Tile(l, m, primary = k == "ok") { if (k == "power" && !v.online && v.dev.mac.isNotEmpty()) Tv.wake(id) else Tv.send(id, "key", k) } }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SBtn("Mando completo", small = true) { go("tvr:$id") }
            val ctx = androidx.compose.ui.platform.LocalContext.current
            if (app.syncro.svc.TvShortcut.canPin(ctx)) SBtn("Fijar en Inicio", small = true, icon = Icons.AutoMirrored.Outlined.AddToHomeScreen) {
                if (!app.syncro.svc.TvShortcut.pin(ctx)) App.engine.toast("Tu launcher no admite accesos directos fijados")
            }
        }
    }

    /** Accesos directos a secciones elegidas en ⚙ (opt = lista separada por comas). */
    @Composable
    private fun Shortcuts(opt: String, go: (String) -> Unit) {
        val s = LocalSyn.current
        STitle(Icons.Outlined.Apps, "Accesos directos")
        val ds = opt.split(",").mapNotNull { id -> DESTS.firstOrNull { it.id == id.trim() } }
        if (ds.isEmpty()) { EmptyText("Elige secciones con ⚙ en Editar."); return }
        Grid(ds, 4) { d, m -> Column(m.clip(s.shapeSm).background(s.surface2).clickable { go(d.id) }.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(d.icon, null, tint = s.accent); Spacer(Modifier.height(4.dp)); Text(d.label, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
    }

    @Composable
    private fun Battery(go: (String) -> Unit) {
        val st by App.engine.state.collectAsStateWithLifecycle()
        STitle(Icons.Outlined.BatteryStd, "Batería")
        val me = remember(st.devices) { App.I.plat.status() }
        val rows = listOfNotNull(Triple("Este equipo", me.bat, me.chg).takeIf { me.bat >= 0 }) + st.devices.filter { it.online }.mapNotNull { d -> d.status?.takeIf { it.bat >= 0 }?.let { Triple(d.name, it.bat, it.chg) } }
        rows.forEach { (n, b, c) -> Column(Modifier.padding(vertical = 3.dp).clickable { go("health") }) {
            Row { Text(n, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1); Text("$b %" + if (c) " ⚡" else "", style = MaterialTheme.typography.bodySmall) }
            SBar(b / 100f) } }
        if (rows.size <= 1) Text("Los equipos sin batería (PC de escritorio) no aparecen.", style = MaterialTheme.typography.bodySmall)
    }

    @Composable
    private fun SyncMini(go: (String) -> Unit) {
        val s = LocalSyn.current
        var tick by remember { mutableStateOf(0) }
        LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(3000); tick++ } }
        val fs = remember(tick) { App.engine.fsync }
        STitle(Icons.Outlined.FolderShared, "Carpeta sincronizada")
        if (fs == null) { EmptyText("Desactivada."); SBtn("Activar", small = true) { go("sync") }; return }
        Text(app.syncro.core.plural(fs.files(), "archivo") + (if (fs.pending() > 0) " · ${fs.pending()} en camino" else ""), style = MaterialTheme.typography.bodyMedium)
        synchronized(fs) { fs.log.firstOrNull() }?.let { (k, n, _) -> Text("$n · $k", style = MaterialTheme.typography.bodySmall, color = s.muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        Spacer(Modifier.height(6.dp)); SBtn("Sincronizar ahora", small = true, primary = true) { Thread { App.engine.syncRound(true) }.start() }
    }

    @Composable
    private fun Later(go: (String) -> Unit) {
        val st by App.engine.state.collectAsStateWithLifecycle()
        val ctx = androidx.compose.ui.platform.LocalContext.current
        STitle(Icons.Outlined.BookmarkBorder, "Leer después")
        val l = st.x.readLater.filter { !it.del && !it.done }.sortedByDescending { it.ts }
        if (l.isEmpty()) EmptyText("Comparte un enlace a Syncro para guardarlo.")
        l.take(3).forEach { r -> Column(Modifier.fillMaxWidth().clickable { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(r.url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }.padding(vertical = 4.dp)) {
            Text(r.title.ifEmpty { r.url }, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(android.net.Uri.parse(r.url).host ?: "", style = MaterialTheme.typography.bodySmall) } }
        if (l.size > 3) SBtn("Ver ${l.size}", small = true) { go("later") }
    }

    @Composable
    private fun Security(go: (String) -> Unit) {
        val st by App.engine.state.collectAsStateWithLifecycle()
        STitle(Icons.Outlined.Shield, "Seguridad")
        if (st.controlling.isEmpty()) Text("Nadie controla este teléfono", style = MaterialTheme.typography.bodyMedium)
        else Text("⚠ ${st.controlling.joinToString(", ")} lo controla", color = Color(0xFFF87171), style = MaterialTheme.typography.bodyMedium)
        val day = System.currentTimeMillis() - 86_400_000
        val n = st.activity.count { (it.kind.contains("bloq") || it.kind.contains("deneg")) && (if (it.ts > 1_000_000_000_000L) it.ts else it.ts * 1000) > day }
        Text("$n intentos bloqueados o denegados en 24 h", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SBtn("Cortar todo", small = true, primary = st.controlling.isNotEmpty()) { App.engine.panic() }
            SBtn("Abrir", small = true) { go("security") }
        }
    }

    /** Nota rápida: se guarda en el teléfono y se puede enviar al portapapeles de un equipo. */
    @Composable
    private fun Note() {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val prefs = remember { ctx.getSharedPreferences("home", android.content.Context.MODE_PRIVATE) }
        var t by remember { mutableStateOf(prefs.getString("note", "") ?: "") }
        val st by App.engine.state.collectAsStateWithLifecycle()
        STitle(Icons.Outlined.EditNote, "Nota rápida")
        SField(t, { t = it; prefs.edit().putString("note", it).apply() }, "Escribe algo para no olvidarlo…", Modifier.fillMaxWidth())
        val on = st.devices.filter { it.online }
        if (t.isNotBlank() && on.isNotEmpty()) { Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { on.take(3).forEach { d -> SBtn("A ${d.name}", small = true) { App.engine.sendClipTo(d.id, t); App.engine.toast("Copiado en ${d.name}") } } } }
    }
}

/** Opciones de un widget del Inicio: equipo (estado, acciones del PC, envío), TV o accesos directos. */
@Composable
fun WidgetOptsDialog(w: WidgetCfg, close: () -> Unit) {
    val s = LocalSyn.current
    val st by App.engine.state.collectAsStateWithLifecycle()
    val tvs by Tv.state.collectAsStateWithLifecycle()
    var opt by remember { mutableStateOf(w.opt) }
    val choices: List<Pair<String, String>> = when (w.id) {
        "tv" -> tvs.filter { it.dev.paired }.map { it.dev.id to it.dev.name }
        "pcactions" -> st.devices.filter { it.platform == "windows" }.map { it.id to it.name }
        "shortcuts" -> DESTS.filter { it.id !in setOf("home", "more") }.map { it.id to it.label }
        else -> st.devices.map { it.id to it.name }
    }
    val multi = w.id == "shortcuts"
    val sel = opt.split(",").filter { it.isNotBlank() }
    AlertDialog(onDismissRequest = close, containerColor = s.surface, title = { Text(WIDGET_NAMES[w.id] ?: w.id) }, text = {
        Column(Modifier.verticalScrollable()) {
            Text(if (multi) "Elige hasta 8 secciones (en este orden)." else "¿Cuál mostrar?", style = MaterialTheme.typography.bodySmall)
            if (!multi) Text("Automático (el primero disponible)", color = if (opt.isEmpty()) s.accent else s.text, modifier = Modifier.fillMaxWidth().clickable { opt = "" }.padding(vertical = 10.dp))
            if (choices.isEmpty()) EmptyText("No hay opciones todavía.")
            choices.forEach { (id, n) ->
                val on = if (multi) id in sel else opt == id
                Row(Modifier.fillMaxWidth().clickable {
                    opt = if (!multi) id else (if (on) sel - id else (sel + id).take(8)).joinToString(",")
                }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(n, Modifier.weight(1f), color = if (on) s.accent else s.text)
                    if (on) Icon(Icons.Outlined.Check, null, tint = s.accent)
                }
            }
        } }, confirmButton = { SBtn("Guardar", primary = true) { ThemeStore.update { c -> c.copy(widgets = c.widgets.map { if (it.id == w.id) it.copy(opt = opt) else it }) }; close() } },
        dismissButton = { SBtn("Cancelar") { close() } })
}
