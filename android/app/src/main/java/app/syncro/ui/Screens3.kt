package app.syncro.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.syncro.App
import app.syncro.core.*

private val TRIGGER_KINDS = listOf("time" to "A una hora", "startup" to "Al abrir Syncro", "peer_online" to "Cuando un equipo se conecta", "peer_offline" to "Cuando un equipo se desconecta",
    "peer_battery" to "Cuando un equipo baja de batería", "ac_on" to "Al enchufar el cargador", "ac_off" to "Al desenchufar el cargador", "wifi_on" to "Al conectar a una red Wi‑Fi", "wifi_off" to "Al salir de una red Wi‑Fi")

private fun cmdLabel(c: String) = (TV_CMDS + PC_CMDS + PHONE_CMDS).firstOrNull { it.c == c }?.label ?: c

// ================= Rutinas, disparadores y botones =================

@Composable
fun RoutinesScreen() {
    val e = App.engine; val s = LocalSyn.current
    val st by e.state.collectAsStateWithLifecycle()
    val x = st.x
    var edit by remember { mutableStateOf<ARoutine?>(null) }
    var editT by remember { mutableStateOf<ATrigger?>(null) }
    var editB by remember { mutableStateOf<AButton?>(null) }
    ScreenColumn("Rutinas", "Varias acciones con un toque, o automáticas") {
        SCard {
            STitle(Icons.Outlined.Bolt, "Rutinas") { SBtn("Nueva", icon = Icons.Outlined.Add, small = true) { edit = ARoutine(Ext.uid(), "") } }
            if (x.routines.isEmpty()) EmptyText("Ej.: «Modo película»: bajar brillo del PC, silenciar el teléfono y abrir Netflix.")
            x.routines.forEach { r -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(r.icon, Modifier.padding(end = 8.dp)); Column(Modifier.weight(1f)) { Text(r.name); Text("${r.steps.size} pasos", style = MaterialTheme.typography.bodySmall) }
                SBtn("Editar", small = true) { edit = r }; Spacer(Modifier.width(6.dp)); SBtn("Ejecutar", small = true, primary = true) { e.runRoutine(r.id); e.toast("Ejecutando «${r.name}»") } } }
        }
        SCard {
            STitle(Icons.Outlined.Schedule, "Disparadores") { SBtn("Nuevo", icon = Icons.Outlined.Add, small = true) { if (x.routines.isEmpty()) e.toast("Crea primero una rutina") else editT = ATrigger(Ext.uid(), "time", "08:00", routine = x.routines.first().id) } }
            if (x.triggers.isEmpty()) EmptyText("Ej.: al llegar a casa (Wi‑Fi), ejecutar una rutina.")
            x.triggers.forEach { t -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { editT = t }) {
                    Text(TRIGGER_KINDS.firstOrNull { it.first == t.on }?.second ?: t.on); Text(listOf(t.arg.takeIf { it.isNotEmpty() }?.let { a -> st.devices.firstOrNull { it.id == a }?.name ?: a },
                        if (t.on == "peer_battery") "${t.n}%" else null, "→ " + (x.routines.firstOrNull { it.id == t.routine }?.name ?: "?")).filterNotNull().joinToString(" · "), style = MaterialTheme.typography.bodySmall) }
                SSwitch(t.enabled) { v -> e.extUpdate { d -> d.copy(triggers = d.triggers.map { if (it.id == t.id) it.copy(enabled = v) else it }) } } } }
        }
        SCard {
            STitle(Icons.Outlined.Star, "Mis botones") { SBtn("Nuevo", icon = Icons.Outlined.Add, small = true) { editB = AButton(Ext.uid(), "") } }
            if (x.buttons.isEmpty()) EmptyText("Botones propios para el bubble flotante, el widget y Comandos.")
            x.buttons.forEach { b -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(b.icon, Modifier.padding(end = 8.dp)); Text(b.label, Modifier.weight(1f))
                SSwitch(b.id in x.favs) { v -> e.extUpdate { d -> d.copy(favs = if (v) (d.favs + b.id).distinct().take(6) else d.favs - b.id) } }
                Spacer(Modifier.width(6.dp)); SBtn("Editar", small = true) { editB = b }; Spacer(Modifier.width(6.dp)); SBtn("Usar", small = true, primary = true) { e.runButton(b) } } }
            if (x.buttons.isNotEmpty()) Text("El interruptor marca los favoritos (máx. 6) del bubble flotante.", style = MaterialTheme.typography.bodySmall)
        }
    }
    edit?.let { RoutineDialog(it, st) { edit = null } }
    editT?.let { TriggerDialog(it, st) { editT = null } }
    editB?.let { ButtonDialog(it, st) { editB = null } }
}

@Composable
private fun DevChips(devs: List<Device>, value: String, onPick: (String) -> Unit) {
    val s = LocalSyn.current
    val tvs by app.syncro.core.Tv.state.collectAsStateWithLifecycle()
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("local" to "Este teléfono").plus(devs.map { it.id to it.name }).plus(tvs.filter { it.dev.paired }.map { "tv:" + it.dev.id to "📺 " + it.dev.name }).forEach { (id, n) ->
            val on = value == id
            Text(n, color = if (on) s.onAccent else s.text, style = MaterialTheme.typography.labelMedium, modifier = Modifier.clip(s.shapeSm).background(if (on) s.accent else s.surface2).clickable { onPick(id) }.padding(horizontal = 10.dp, vertical = 6.dp))
        }
    }
}

@Composable
private fun RoutineDialog(r0: ARoutine, st: EngineState, close: () -> Unit) {
    val e = App.engine; val s = LocalSyn.current
    var name by remember { mutableStateOf(r0.name) }; var icon by remember { mutableStateOf(r0.icon) }
    var steps by remember { mutableStateOf(r0.steps) }
    var pick by remember { mutableStateOf<Int?>(null) }
    AlertDialog(onDismissRequest = close, containerColor = s.surface, title = { Text("Rutina") }, text = {
        Column(Modifier.verticalScrollable(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { SField(icon, { icon = it.take(2) }, "⚡", Modifier.width(64.dp)); SField(name, { name = it }, "Nombre", Modifier.weight(1f)) }
            steps.forEachIndexed { i, p -> SCard(pad = 10) {
                DevChips(st.devices, p.dev) { d -> steps = steps.toMutableList().also { it[i] = p.copy(dev = d) } }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) { Text(if (p.c.isEmpty()) "Elegir acción…" else cmdLabel(p.c) + if (p.arg.isNotEmpty()) " · ${p.arg}" else "", Modifier.weight(1f).clickable { pick = i }, color = s.accent)
                    SBtn("", icon = Icons.Outlined.Delete, small = true) { steps = steps.toMutableList().also { it.removeAt(i) } } }
                SField(p.arg, { a -> steps = steps.toMutableList().also { it[i] = p.copy(arg = a) } }, "Argumento (URL, app, teclas…)")
                Spacer(Modifier.height(4.dp))
                SField(if (p.wait == 0) "" else p.wait.toString(), { w -> steps = steps.toMutableList().also { it[i] = p.copy(wait = w.toIntOrNull() ?: 0) } }, "Esperar después (ms)")
            } }
            SBtn("Añadir paso", Modifier.fillMaxWidth(), Icons.Outlined.Add) { steps = steps + AStep(); pick = steps.lastIndex }
        } }, confirmButton = { SBtn("Guardar", primary = true) {
            if (name.isNotBlank()) e.extUpdate { d -> d.copy(routines = d.routines.filter { it.id != r0.id } + ARoutine(r0.id, name.trim(), icon.ifBlank { "⚡" }, steps.filter { it.c.isNotEmpty() })) }; close() } },
        dismissButton = { Row { if (r0.name.isNotEmpty()) SBtn("Borrar") { e.extUpdate { d -> d.copy(routines = d.routines.filter { it.id != r0.id }, triggers = d.triggers.filter { it.routine != r0.id }) }; close() }; Spacer(Modifier.width(6.dp)); SBtn("Cancelar") { close() } } })
    pick?.let { i -> val p = steps[i]
        val windows = steps[i].dev.let { id -> st.devices.firstOrNull { it.id == id }?.platform == "windows" }
        val list = if (p.dev.startsWith("tv:")) TV_CMDS else if (p.dev == "local") PHONE_CMDS else if (windows) PC_CMDS else PHONE_CMDS
        AlertDialog(onDismissRequest = { pick = null }, containerColor = s.surface, title = { Text("Acción") }, text = {
            Column(Modifier.verticalScrollable()) { (list + Cmd("Abrir enlace", Icons.Outlined.OpenInBrowser, "open_url") + Cmd("Atajo de teclas", Icons.Outlined.Keyboard, "keys")).forEach { c ->
                Text(c.label, Modifier.fillMaxWidth().clickable { steps = steps.toMutableList().also { it[i] = p.copy(c = c.c, arg = if (p.arg.isEmpty()) c.arg else p.arg) }; pick = null }.padding(vertical = 10.dp)) } } },
            confirmButton = {}, dismissButton = { SBtn("Cerrar") { pick = null } })
    }
}

@Composable
private fun TriggerDialog(t0: ATrigger, st: EngineState, close: () -> Unit) {
    val e = App.engine; val s = LocalSyn.current
    var t by remember { mutableStateOf(t0) }
    val needsPeer = t.on.startsWith("peer_")
    AlertDialog(onDismissRequest = close, containerColor = s.surface, title = { Text("Disparador") }, text = {
        Column(Modifier.verticalScrollable(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Cuándo", style = MaterialTheme.typography.labelMedium)
            TRIGGER_KINDS.forEach { (k, l) -> Text(l, color = if (t.on == k) s.accent else s.text, modifier = Modifier.fillMaxWidth().clickable { t = t.copy(on = k, arg = if (k == "time") "08:00" else "") }.padding(vertical = 6.dp)) }
            when {
                t.on == "time" -> SField(t.arg, { t = t.copy(arg = it) }, "Hora HH:mm (ej. 08:30)")
                t.on.startsWith("wifi_") -> SField(t.arg, { t = t.copy(arg = it) }, "Nombre de la red Wi‑Fi")
                needsPeer -> { Text("Equipo", style = MaterialTheme.typography.labelMedium); st.devices.forEach { d -> Text(d.name, color = if (t.arg == d.id) s.accent else s.text, modifier = Modifier.fillMaxWidth().clickable { t = t.copy(arg = d.id) }.padding(vertical = 6.dp)) }
                    if (t.on == "peer_battery") SField(t.n.toString(), { t = t.copy(n = it.toIntOrNull() ?: 0) }, "Porcentaje (ej. 20)") }
            }
            Text("Ejecutar rutina", style = MaterialTheme.typography.labelMedium)
            st.x.routines.forEach { r -> Text(r.icon + " " + r.name, color = if (t.routine == r.id) s.accent else s.text, modifier = Modifier.fillMaxWidth().clickable { t = t.copy(routine = r.id) }.padding(vertical = 6.dp)) }
        } }, confirmButton = { SBtn("Guardar", primary = true) { e.extUpdate { d -> d.copy(triggers = d.triggers.filter { it.id != t0.id } + t) }; close() } },
        dismissButton = { Row { SBtn("Borrar") { e.extUpdate { d -> d.copy(triggers = d.triggers.filter { it.id != t0.id }) }; close() }; Spacer(Modifier.width(6.dp)); SBtn("Cancelar") { close() } } })
}

@Composable
private fun ButtonDialog(b0: AButton, st: EngineState, close: () -> Unit) {
    val e = App.engine; val s = LocalSyn.current
    var b by remember { mutableStateOf(b0) }
    val kinds = listOf("cmd" to "Comando", "keys" to "Atajo de teclas", "app" to "Abrir app", "url" to "Abrir enlace", "routine" to "Rutina")
    AlertDialog(onDismissRequest = close, containerColor = s.surface, title = { Text("Botón") }, text = {
        Column(Modifier.verticalScrollable(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { SField(b.icon, { b = b.copy(icon = it.take(2)) }, "⭐", Modifier.width(64.dp)); SField(b.label, { b = b.copy(label = it) }, "Nombre", Modifier.weight(1f)) }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { kinds.forEach { (k, l) ->
                Text(l, color = if (b.kind == k) s.onAccent else s.text, style = MaterialTheme.typography.labelMedium, modifier = Modifier.clip(s.shapeSm).background(if (b.kind == k) s.accent else s.surface2).clickable { b = b.copy(kind = k, arg = "") }.padding(horizontal = 10.dp, vertical = 6.dp)) } }
            if (b.kind != "routine") DevChips(st.devices, b.dev.ifEmpty { "local" }) { b = b.copy(dev = it) }
            when (b.kind) {
                "routine" -> st.x.routines.forEach { r -> Text(r.icon + " " + r.name, color = if (b.arg == r.id) s.accent else s.text, modifier = Modifier.fillMaxWidth().clickable { b = b.copy(arg = r.id) }.padding(vertical = 6.dp)) }
                "cmd" -> { val win = st.devices.firstOrNull { it.id == b.dev }?.platform == "windows"
                    // en TV, las acciones con argumento (abrir enlace, texto) se guardan como «c|arg»
                    (if (b.dev.startsWith("tv:")) TV_CMDS.filter { it.c != "text" && !(it.c == "launch" && it.arg.isEmpty()) } else if (win) PC_CMDS else PHONE_CMDS).forEach { c ->
                    val v = if (c.arg.isNotEmpty() && b.dev.startsWith("tv:")) c.c + "|" + c.arg else c.c
                    Text(c.label, color = if (b.arg == v) s.accent else s.text, modifier = Modifier.fillMaxWidth().clickable { b = b.copy(arg = v) }.padding(vertical = 6.dp)) } }
                else -> SField(b.arg, { b = b.copy(arg = it) }, when (b.kind) { "keys" -> "Ej.: Control+Shift+t"; "app" -> "Nombre de la app"; else -> "https://…" })
            }
        } }, confirmButton = { SBtn("Guardar", primary = true) { if (b.label.isNotBlank() && b.arg.isNotBlank()) e.extUpdate { d -> d.copy(buttons = d.buttons.filter { it.id != b0.id } + b.copy(dev = b.dev.ifEmpty { "local" })) }; close() } },
        dismissButton = { Row { if (b0.label.isNotEmpty()) SBtn("Borrar") { e.extUpdate { d -> d.copy(buttons = d.buttons.filter { it.id != b0.id }, favs = d.favs - b0.id) }; close() }; Spacer(Modifier.width(6.dp)); SBtn("Cancelar") { close() } } })
}

// ================= Leer después =================

@Composable
fun LaterScreen() {
    val e = App.engine; val s = LocalSyn.current; val ctx = LocalContext.current
    val st by e.state.collectAsStateWithLifecycle()
    var url by remember { mutableStateOf("") }
    val items = st.x.readLater.filter { !it.del }
    ScreenColumn("Leer después", "Enlaces guardados que se sincronizan entre tus equipos") {
        SCard { Row(verticalAlignment = Alignment.CenterVertically) { SField(url, { url = it }, "Pega un enlace", Modifier.weight(1f)); Spacer(Modifier.width(8.dp))
            SBtn("Guardar", primary = true, small = true) { if (url.startsWith("http")) { e.rlAdd(url.trim()); url = "" } else e.toast("Pega un enlace http(s)") } } }
        if (items.isEmpty()) SCard { EmptyText("Comparte un enlace a Syncro desde cualquier app, o pégalo arriba.") }
        items.sortedWith(compareBy({ it.done }, { -it.ts })).forEach { it ->
            SCard(pad = 12) { Column {
                Text(it.title.ifEmpty { it.url }, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, color = if (it.done) s.muted else s.text)
                if (it.desc.isNotEmpty()) Text(it.desc, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOf(android.net.Uri.parse(it.url).host ?: "", if (it.from.isNotEmpty()) "de ${it.from}" else "").filter { x -> x.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = s.muted)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    SBtn("Abrir", small = true, primary = true) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
                    st.devices.filter { d -> d.online }.forEach { d -> SBtn("En ${d.name}", small = true) { e.sendOpen(d.id, it.url, it.title); e.toast("Enviado a ${d.name}") } }
                    SBtn(if (it.done) "Pendiente" else "Leído", small = true) { e.rlUpdate(it.id) { r -> r.copy(done = !r.done) } }
                    SBtn("", icon = Icons.Outlined.Delete, small = true) { e.rlUpdate(it.id) { r -> r.copy(del = true) } }
                } } }
        }
    }
}

// ================= Mando de presentación y multimedia =================

@Composable
fun PresenterScreen() {
    val e = App.engine; val s = LocalSyn.current
    val st by e.state.collectAsStateWithLifecycle()
    val on = st.devices.filter { it.online && it.canCmd && it.platform == "windows" }
    var sel by remember { mutableStateOf<String?>(null) }
    var media by remember { mutableStateOf(false) }
    val d = on.firstOrNull { it.id == sel } ?: on.firstOrNull()
    ScreenColumn("Mando", "Presentaciones y multimedia con botones enormes") {
        if (d == null) { SCard { EmptyText("Conecta un PC para usarlo de mando.") }; return@ScreenColumn }
        DevicePicker(on, d.id) { sel = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { SBtn("Presentación", Modifier.weight(1f), Icons.Outlined.Slideshow, primary = !media) { media = false }; SBtn("Multimedia", Modifier.weight(1f), Icons.Outlined.PlayCircle, primary = media) { media = true } }
        @Composable fun Big(l: String, ic: androidx.compose.ui.graphics.vector.ImageVector, mod: Modifier, f: () -> Unit) {
            Column(mod.height(120.dp).clip(s.shape).background(s.surface).border(1.dp, s.line, s.shape).clickable(onClick = f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(ic, l, tint = s.accent, modifier = Modifier.size(40.dp)); Text(l, style = MaterialTheme.typography.labelLarge) } }
        if (!media) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Big("Anterior", Icons.AutoMirrored.Outlined.ArrowBack, Modifier.weight(1f)) { e.sendCmd(d.id, "keys", "Left") }; Big("Siguiente", Icons.AutoMirrored.Outlined.ArrowForward, Modifier.weight(1f)) { e.sendCmd(d.id, "keys", "Right") } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Big("Iniciar (F5)", Icons.Outlined.PlayArrow, Modifier.weight(1f)) { e.sendCmd(d.id, "keys", "F5") }; Big("Salir (Esc)", Icons.Outlined.Close, Modifier.weight(1f)) { e.sendCmd(d.id, "keys", "Escape") } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Big("Pantalla negra", Icons.Outlined.DarkMode, Modifier.weight(1f)) { e.sendCmd(d.id, "keys", "b") }; Big("Pantalla blanca", Icons.Outlined.LightMode, Modifier.weight(1f)) { e.sendCmd(d.id, "keys", "w") } }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Big("Anterior", Icons.Outlined.SkipPrevious, Modifier.weight(1f)) { e.sendCmd(d.id, "prev") }; Big("Play / pausa", Icons.Outlined.PlayCircle, Modifier.weight(1f)) { e.sendCmd(d.id, "play") }; Big("Siguiente", Icons.Outlined.SkipNext, Modifier.weight(1f)) { e.sendCmd(d.id, "next") } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Big("Vol −", Icons.AutoMirrored.Outlined.VolumeDown, Modifier.weight(1f)) { e.sendCmd(d.id, "vol_down") }; Big("Silencio", Icons.AutoMirrored.Outlined.VolumeOff, Modifier.weight(1f)) { e.sendCmd(d.id, "mute") }; Big("Vol +", Icons.AutoMirrored.Outlined.VolumeUp, Modifier.weight(1f)) { e.sendCmd(d.id, "vol_up") } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Big("−10 s", Icons.Outlined.Replay10, Modifier.weight(1f)) { e.sendCmd(d.id, "keys", "Left") }; Big("Pantalla completa", Icons.Outlined.Fullscreen, Modifier.weight(1f)) { e.sendCmd(d.id, "keys", "f") }; Big("+10 s", Icons.Outlined.Forward10, Modifier.weight(1f)) { e.sendCmd(d.id, "keys", "Right") } }
        }
    }
}
