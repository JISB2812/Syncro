package app.syncro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.syncro.App
import app.syncro.core.Tv
import app.syncro.core.TvHub
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Mantiene conectadas las TV emparejadas mientras la pantalla está visible. */
@Composable
fun TvWatch() {
    DisposableEffect(Unit) { Tv.watch(true); onDispose { Tv.watch(false) } }
    // TV de casa a través de otro equipo (relé): se actualiza cada 4 s mientras la pantalla está abierta
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { TvHub.refresh() } }; delay(4000) } }
}

@Composable
fun allTvs(): List<app.syncro.core.TvView> {
    val loc by Tv.state.collectAsStateWithLifecycle()
    val rem by TvHub.remote.collectAsStateWithLifecycle()
    return TvHub.merge(loc, rem)
}

/** Control remoto completo de una TV (ruta «tvr» o «tvr:<id>»). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TvRemoteScreen(id0: String, go: (String) -> Unit) {
    val s = LocalSyn.current
    val tvs = allTvs()
    val paired = tvs.filter { it.dev.paired }
    var sel by rememberSaveable { mutableStateOf(id0) }
    val v = paired.firstOrNull { it.dev.id == sel } ?: paired.firstOrNull()
    TvWatch()

    ScreenColumn("Control TV", v?.dev?.name ?: "Control remoto completo") {
        if (v == null) {
            SCard {
                EmptyText(if (tvs.isEmpty()) "Aún no hay televisores. Añade tu Android TV (TCL, Sony, Philips…) y empareja una vez." else "La TV aún no está emparejada.")
                SBtn("Añadir o emparejar TV", primary = true, icon = Icons.Outlined.Tv) { go("tv") }
            }
            return@ScreenColumn
        }
        val id = v.dev.id
        val haptic = LocalHapticFeedback.current
        fun tap(k: String) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); TvHub.send(id, "key", k) }
        val ctxp = androidx.compose.ui.platform.LocalContext.current
        if (app.syncro.svc.TvShortcut.canPin(ctxp)) SCard(pad = 10) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Outlined.AddToHomeScreen, null, tint = s.accent); Spacer(Modifier.width(10.dp))
                Text("Pon este control en el Inicio del teléfono: un toque y entras directo a la TV.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.width(8.dp))
                SBtn("Fijar", small = true) { if (!app.syncro.svc.TvShortcut.pin(ctxp)) App.engine.toast("Tu launcher no admite accesos directos fijados") }
            }
        }

        if (paired.size > 1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            paired.forEach { t -> FilterChip(t.dev.id == id, { sel = t.dev.id }, { Text(t.dev.name, maxLines = 1) }) }
        }

        // ---- estado ----
        SCard(pad = 12) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(when { v.online -> Color(0xFF34D399); v.connecting -> Color(0xFFFBBF24); else -> s.muted }))
                Spacer(Modifier.width(8.dp))
                Text(when { v.online -> tvPills(v).joinToString(" · ") { it.first }; v.connecting -> "Conectando con ${v.dev.name}…"; else -> "Sin conexión con ${v.dev.name}" },
                    Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            }
            if (v.online && v.st.hasVol && v.st.volMax > 0) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator({ v.st.vol / v.st.volMax.toFloat() }, Modifier.fillMaxWidth().height(6.dp).clip(CircleShape), color = if (v.st.muted) s.muted else s.accent, trackColor = s.surface2)
            }
            if (!v.online && !v.connecting) {
                Spacer(Modifier.height(8.dp))
                var diag by remember(id) { mutableStateOf<List<Pair<Boolean, String>>?>(null) }
                var busy by remember(id) { mutableStateOf(false) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SBtn("Reintentar", small = true, primary = true) { TvHub.send(id, "connect") }
                    if (v.dev.mac.isNotEmpty()) SBtn("Encender por red", small = true) { TvHub.wake(id) }
                    SBtn(if (busy) "Revisando…" else "¿Por qué no conecta?", small = true) { if (!busy) { busy = true; TvHub.diagnose(id) { diag = it; busy = false } } }
                }
                diag?.let { l -> Spacer(Modifier.height(6.dp)); l.forEach { (ok, t) -> Text((if (ok) "✓ " else "✗ ") + t, style = MaterialTheme.typography.bodySmall, color = if (ok) s.text else Color(0xFFF87171)) } }
            }
        }

        // ---- fila superior ----
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RKey("Encender", Icons.Outlined.PowerSettingsNew, Modifier.weight(1f), tint = Color(0xFFEF4444)) { tap("power") }
            RKey("Entrada", Icons.AutoMirrored.Outlined.Input, Modifier.weight(1f)) { tap("tv_input") }
            RKey("Ajustes", Icons.Outlined.Settings, Modifier.weight(1f)) { tap("settings") }
            RKey("Buscar", Icons.Outlined.Search, Modifier.weight(1f)) { tap("search") }
        }

        // ---- navegación: flechas o panel táctil ----
        var pad by rememberSaveable { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            FilterChip(!pad, { pad = false }, { Text("Flechas") }); FilterChip(pad, { pad = true }, { Text("Panel táctil") })
        }
        if (pad) {
            var acc by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
            Box(Modifier.fillMaxWidth().height(260.dp).clip(s.shape).background(s.surface2).border(1.dp, s.line, s.shape)
                .pointerInput(id) { detectTapGestures(onTap = { tap("ok") }, onLongPress = { TvHub.send(id, "long_start", "ok"); TvHub.send(id, "long_end", "ok") }, onDoubleTap = { tap("back") }) }
                .pointerInput(id) {
                    val step = 56.dp.toPx()
                    detectDragGestures(onDragStart = { acc = androidx.compose.ui.geometry.Offset.Zero }) { ch, d ->
                        ch.consume(); acc += d
                        while (kotlin.math.abs(acc.x) >= step || kotlin.math.abs(acc.y) >= step) {
                            if (kotlin.math.abs(acc.x) > kotlin.math.abs(acc.y)) { val r = acc.x > 0; tap(if (r) "right" else "left"); acc = acc.copy(x = acc.x - if (r) step else -step) }
                            else { val dn = acc.y > 0; tap(if (dn) "down" else "up"); acc = acc.copy(y = acc.y - if (dn) step else -step) }
                        }
                    }
                }, contentAlignment = Alignment.Center) {
                Text("Desliza para moverte · toca = OK\nmantén = OK largo · doble toque = Atrás", color = s.muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
            }
        } else {
            Column(Modifier.fillMaxWidth(0.82f).align(Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Spacer(Modifier.weight(1f)); HoldKey(id, "up", "▲", Modifier.weight(1f)); Spacer(Modifier.weight(1f)) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HoldKey(id, "left", "◀", Modifier.weight(1f)); LongKey(id, "ok", "OK", Modifier.weight(1f)); HoldKey(id, "right", "▶", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Spacer(Modifier.weight(1f)); HoldKey(id, "down", "▼", Modifier.weight(1f)); Spacer(Modifier.weight(1f)) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LongKey(id, "back", "Atrás", Modifier.weight(1f), Icons.AutoMirrored.Outlined.ArrowBack)
            LongKey(id, "home", "Inicio", Modifier.weight(1f), Icons.Outlined.Home)
            RKey("Menú", Icons.Outlined.Menu, Modifier.weight(1f)) { tap("menu") }
            RKey("Info", Icons.Outlined.Info, Modifier.weight(1f)) { tap("info") }
        }

        // ---- volumen y canales ----
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Volumen", style = MaterialTheme.typography.labelMedium, color = s.muted)
                HoldKey(id, "vol_up", "＋", Modifier.fillMaxWidth())
                RKey(if (v.st.muted) "Activar sonido" else "Silencio", Icons.AutoMirrored.Outlined.VolumeOff, Modifier.fillMaxWidth()) { tap("mute") }
                HoldKey(id, "vol_down", "－", Modifier.fillMaxWidth())
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Canal", style = MaterialTheme.typography.labelMedium, color = s.muted)
                HoldKey(id, "ch_up", "＋", Modifier.fillMaxWidth())
                RKey("Guía", Icons.AutoMirrored.Outlined.ViewList, Modifier.fillMaxWidth()) { tap("guide") }
                HoldKey(id, "ch_down", "－", Modifier.fillMaxWidth())
            }
        }

        // ---- multimedia ----
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("prev" to Icons.Outlined.SkipPrevious, "rewind" to Icons.Outlined.FastRewind, "play_pause" to Icons.Outlined.PlayArrow,
                "ffwd" to Icons.Outlined.FastForward, "next" to Icons.Outlined.SkipNext, "stop" to Icons.Outlined.Stop).forEach { (k, ic) ->
                RKey(null, ic, Modifier.weight(1f), primary = k == "play_pause") { tap(k) }
            }
        }

        // ---- más funciones ----
        var more by rememberSaveable { mutableStateOf(true) }
        SCard(pad = 12) {
            STitle(Icons.Outlined.Dialpad, "Números y más funciones") { TextButton({ more = !more }) { Text(if (more) "Ocultar" else "Mostrar") } }
            if (more) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9")).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { row.forEach { n -> RKey(n, null, Modifier.weight(1f), h = 46) { tap(n) } } }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RKey("Anterior", null, Modifier.weight(1f), h = 46) { tap("last_channel") }
                        RKey("0", null, Modifier.weight(1f), h = 46) { tap("0") }
                        RKey("Borrar", Icons.AutoMirrored.Outlined.Backspace, Modifier.weight(1f), h = 46) { tap("del") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("red" to Color(0xFFEF4444), "green" to Color(0xFF22C55E), "yellow" to Color(0xFFEAB308), "blue" to Color(0xFF3B82F6)).forEach { (k, c) ->
                            Box(Modifier.weight(1f).height(34.dp).clip(s.shapeSm).background(c.copy(alpha = 0.85f)).pointerInput(k) { detectTapGestures { tap(k) } })
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("captions" to "Subtítulos", "audio_track" to "Audio", "live_tv" to "TV en vivo", "recents" to "Apps recientes",
                            "assist" to "Asistente", "record" to "Grabar", "enter" to "Intro", "page_up" to "Pág. ↑", "page_down" to "Pág. ↓", "sleep" to "Apagar pantalla", "wake" to "Despertar")
                            .forEach { (k, l) -> SBtn(l, small = true) { tap(k) } }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { (1..4).forEach { RKey("HDMI $it", null, Modifier.weight(1f), h = 42) { tap("hdmi$it") } } }
                }
            }
        }

        // ---- teclado ----
        SCard(pad = 12) {
            STitle(Icons.Outlined.Keyboard, "Escribir en la TV")
            var txt by rememberSaveable { mutableStateOf("") }
            Text("Abre primero un buscador o campo de texto en la TV.", style = MaterialTheme.typography.bodySmall, color = s.muted)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SField(txt, { txt = it }, "Texto, búsqueda o contraseña", Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                SBtn("Enviar", small = true, primary = true) { val t = txt.trim(); if (t.isNotEmpty()) { TvHub.send(id, "text", t); txt = "" } }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SBtn("Borrar letra", small = true) { tap("del") }; SBtn("Intro / Buscar", small = true) { tap("enter") }
            }
        }

        // ---- apps ----
        SCard(pad = 12) {
            STitle(Icons.Outlined.Apps, "Abrir app")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TV_LAUNCH.forEach { (n, l) -> SBtn(n, small = true) { TvHub.send(id, "launch", l) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SBtn("Gestionar televisores", small = true, icon = Icons.Outlined.Tv) { go("tv") }
            if (v.dev.mac.isNotEmpty()) SBtn("Encender por red", small = true) { TvHub.wake(id) }
        }
        LaunchedEffect(id) { if (!v.online) TvHub.send(id, "connect") }
    }
}

/** Tecla normal (texto y/o icono). */
@Composable
private fun RKey(label: String?, icon: ImageVector?, modifier: Modifier = Modifier, tint: Color? = null, primary: Boolean = false, h: Int = 52, onClick: () -> Unit) {
    val s = LocalSyn.current
    var down by remember { mutableStateOf(false) }
    Box(modifier.height(h.dp).clip(s.shapeSm).background(if (down) s.accent.copy(alpha = 0.45f) else if (primary) s.accent.copy(alpha = 0.25f) else s.surface2)
        .pointerInput(Unit) { detectTapGestures(onPress = { down = true; tryAwaitRelease(); down = false }, onTap = { onClick() }) }, contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) Icon(icon, label, tint = tint ?: s.text, modifier = Modifier.size(22.dp))
            if (icon != null && label != null && label.length <= 9) Spacer(Modifier.width(6.dp))
            if (label != null && (icon == null || label.length <= 9)) Text(label, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, maxLines = 1, color = s.text)
        }
    }
}

/** Tecla que se repite mientras se mantiene (flechas, volumen, canal). */
@Composable
private fun HoldKey(id: String, k: String, label: String, modifier: Modifier = Modifier) {
    val s = LocalSyn.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var down by remember { mutableStateOf(false) }
    Box(modifier.height(56.dp).clip(s.shapeSm).background(if (down) s.accent.copy(alpha = 0.45f) else s.surface2)
        .pointerInput(id, k) {
            awaitEachGesture {
                awaitFirstDown(); down = true
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                val job = scope.launch { TvHub.send(id, "key", k); delay(450); while (true) { TvHub.send(id, "key", k); delay(120) } }
                waitForUpOrCancellation(); job.cancel(); down = false
            }
        }, contentAlignment = Alignment.Center) { Text(label, style = MaterialTheme.typography.titleMedium, color = s.text) }
}

/** Tecla con pulsación larga real (OK, Atrás, Inicio): corta = pulsación normal; mantener = larga en la TV. */
@Composable
private fun LongKey(id: String, k: String, label: String, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    val s = LocalSyn.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var down by remember { mutableStateOf(false) }
    Box(modifier.height(56.dp).clip(s.shapeSm).background(if (down) s.accent.copy(alpha = 0.45f) else if (k == "ok") s.accent.copy(alpha = 0.25f) else s.surface2)
        .pointerInput(id, k) {
            awaitEachGesture {
                awaitFirstDown(); down = true
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                var long = false
                val job = scope.launch { delay(550); long = true; haptic.performHapticFeedback(HapticFeedbackType.LongPress); TvHub.send(id, "long_start", k) }
                waitForUpOrCancellation(); job.cancel(); down = false
                if (long) TvHub.send(id, "long_end", k) else TvHub.send(id, "key", k)
            }
        }, contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) { Icon(icon, null, Modifier.size(20.dp), tint = s.text); Spacer(Modifier.width(4.dp)) }
            Text(label, style = MaterialTheme.typography.titleSmall, color = s.text)
        }
    }
}

/** Tarjeta de acceso a las TV (Comandos y Equipos): estado y botón al control completo. */
@Composable
fun TvShortcuts(go: (String) -> Unit) {
    val s = LocalSyn.current
    val tvs = allTvs()
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { TvHub.refresh() } }; delay(10_000) } }
    SCard(pad = 12) {
        STitle(Icons.Outlined.Tv, "Televisores")
        if (tvs.isEmpty()) { Text("Controla tu Android TV desde aquí.", style = MaterialTheme.typography.bodySmall, color = s.muted); Spacer(Modifier.height(6.dp)); SBtn("Añadir TV", small = true, primary = true) { go("tv") }; return@SCard }
        tvs.forEach { v ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(when { v.online -> Color(0xFF34D399); v.connecting -> Color(0xFFFBBF24); else -> s.muted }))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(v.dev.name, maxLines = 1)
                    Text(when { !v.dev.paired -> "Sin emparejar"; v.online -> tvPills(v).drop(1).firstOrNull()?.first ?: "Conectada"; v.connecting -> "Conectando…"; else -> "Sin conexión" },
                        style = MaterialTheme.typography.bodySmall, color = s.muted, maxLines = 1)
                }
                if (v.dev.paired) SBtn("Control", small = true, primary = true, icon = Icons.Outlined.SettingsRemote) { go("tvr:${v.dev.id}") }
                else if (!TvHub.isRemote(v.dev.id)) SBtn("Emparejar", small = true) { go("tv") }
            }
        }
    }
}
