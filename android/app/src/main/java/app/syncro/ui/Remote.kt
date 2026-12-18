package app.syncro.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.syncro.App
import app.syncro.core.json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import kotlin.math.abs
import kotlin.math.hypot

@Composable
fun RemoteList(go: (String) -> Unit) {
    val st by App.engine.state.collectAsStateWithLifecycle()
    ScreenColumn("Control remoto", "Ve y controla la pantalla de otro equipo") {
        val on = st.devices.filter { it.online && it.canScreen }
        if (on.isEmpty()) SCard { EmptyText("Conecta un equipo con Syncro abierto.") }
        on.forEach { d ->
            SCard(onClick = { go("view:${d.id}") }) {
                DeviceRow(d)
                Spacer(Modifier.height(8.dp))
                SBtn("Ver y controlar", icon = Icons.AutoMirrored.Outlined.ScreenShare, primary = true) { go("view:${d.id}") }
            }
        }
        st.sharingTo?.let { pid ->
            SCard {
                Text("Estás compartiendo esta pantalla con ${st.devices.firstOrNull { it.id == pid }?.name ?: "otro equipo"}.")
                Spacer(Modifier.height(8.dp)); SBtn("Dejar de compartir", primary = true) { App.engine.stopSharing() }
            }
        }
    }
}

@Composable
fun RemoteViewer(pid: String, onClose: () -> Unit) {
    val e = App.engine
    val s = LocalSyn.current
    val st by e.state.collectAsStateWithLifecycle()
    val dev = st.devices.firstOrNull { it.id == pid }
    val pc = dev?.platform == "windows"
    var img by remember { mutableStateOf<ImageBitmap?>(null) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    var trackpad by remember { mutableStateOf(false) }
    var kb by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var quality by remember { mutableIntStateOf(1) }
    var tap by remember { mutableStateOf(Offset.Zero) }
    var tapN by remember { mutableIntStateOf(0) }
    val qs = listOf(Triple("Alta", 1920, 80), Triple("Media", 1600, 60), Triple("Ahorro", 1100, 40))

    LaunchedEffect(pid) { e.viewStart(pid, 1600) }
    LaunchedEffect(pid) {
        e.frames.collect { bytes ->
            val b = withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
            if (b != null) img = b.asImageBitmap()
        }
    }
    DisposableEffect(pid) { onDispose { e.viewStop() } }

    fun send(vararg p: Pair<String, Any?>) = e.sendInput(pid, json(*p))

    // Rectángulo donde se dibuja la imagen (ContentScale.Fit).
    fun norm(raw: Offset): Offset? {
        val i = img ?: return null
        // Deshacer zoom y desplazamiento.
        val c = Offset(box.width / 2f, box.height / 2f)
        val o = (raw - c - pan) / zoom + c
        val sc = minOf(box.width / i.width.toFloat(), box.height / i.height.toFloat())
        val w = i.width * sc; val h = i.height * sc
        val left = (box.width - w) / 2; val top = (box.height - h) / 2
        return Offset(((o.x - left) / w).coerceIn(0f, 1f), ((o.y - top) / h).coerceIn(0f, 1f))
    }

    Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().background(s.surface).padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClose) { Icon(Icons.Outlined.Close, null, tint = s.text) }
            Text(dev?.name ?: "", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (pc) {
                SBtn(if (trackpad) "Trackpad" else "Táctil", small = true, icon = if (trackpad) Icons.Outlined.Mouse else Icons.Outlined.TouchApp) { trackpad = !trackpad }
                Spacer(Modifier.width(6.dp))
            }
            SBtn("Teclado", small = true, icon = Icons.Outlined.Keyboard, primary = kb) { kb = !kb }
        }
        Row(Modifier.fillMaxWidth().background(s.surface).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (st.viewDisplays > 1) (0 until st.viewDisplays).forEach { i ->
                SBtn("Pantalla ${i + 1}", small = true, icon = Icons.Outlined.Monitor, primary = st.viewDisplay == i) {
                    e.viewStart(pid, qs[quality].second, i, qs[quality].third); zoom = 1f; pan = Offset.Zero
                }
            }
            qs.forEachIndexed { i, q -> SBtn(q.first, small = true, primary = quality == i) { quality = i; e.viewStart(pid, q.second, st.viewDisplay, q.third) } }
            if (zoom > 1.01f) SBtn("Ajustar ${"%.1f".format(zoom)}×", small = true, icon = Icons.Outlined.FitScreen) { zoom = 1f; pan = Offset.Zero }
        }
        ControlBanner(pid, dev)
        CmdFeedback()
        Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { box = it }.pointerInput(pc, trackpad) {
            val slop = viewConfiguration.touchSlop
            awaitEachGesture {
                val down = awaitFirstDown()
                val t0 = System.currentTimeMillis()
                var moved = false; var multi = false; var last = down.position; var lastSend = 0L
                var scrollAcc = 0f; var lastY = 0f
                var pinch = false; var lastDist = 0f; var lastCen = Offset.Zero; var zoomAcc = 1f
                val path = mutableListOf(down.position)
                var dragMode = false
                while (true) {
                    // Android como destino: mantener quieto 450 ms activa el arrastre continuo (mover iconos, deslizadores, texto).
                    val wait = 450 - (System.currentTimeMillis() - t0)
                    val ev = if (!pc && !moved && !dragMode && !multi && wait > 0) withTimeoutOrNull(wait) { awaitPointerEvent() } else awaitPointerEvent()
                    if (ev == null) { dragMode = true; norm(down.position)?.let { send("k" to "dstart", "x" to it.x.toDouble(), "y" to it.y.toDouble()) }; continue }
                    val pressed = ev.changes.filter { it.pressed }
                    if (pressed.isEmpty()) break
                    if (pressed.size >= 2) {
                        val y = pressed.map { it.position.y }.average().toFloat()
                        val cen = Offset(pressed.map { it.position.x }.average().toFloat(), y)
                        val dist = hypot(pressed[0].position.x - pressed[1].position.x, pressed[0].position.y - pressed[1].position.y)
                        if (!multi) { multi = true; lastY = y; lastDist = dist; lastCen = cen } else {
                            zoomAcc *= if (lastDist > 0) dist / lastDist else 1f
                            if (!pinch && abs(zoomAcc - 1f) > 0.12f) pinch = true
                            if (pinch) {
                                val nz = (zoom * (if (lastDist > 0) dist / lastDist else 1f)).coerceIn(1f, 5f)
                                pan = if (nz <= 1.001f) Offset.Zero else pan + (cen - lastCen)
                                zoom = nz
                            } else {
                            scrollAcc += lastY - y; lastY = y
                            if (abs(scrollAcc) > 45f) {
                                val n = norm(pressed[0].position)
                                send("k" to "wheel", "dy" to if (scrollAcc > 0) 1 else -1, "x" to n?.x?.toDouble(), "y" to n?.y?.toDouble()); scrollAcc = 0f
                            }
                            }
                            lastDist = dist; lastCen = cen
                        }
                    } else if (!multi && dragMode) {
                        val p = pressed[0].position; val now = System.currentTimeMillis()
                        if (now - lastSend > 40) { lastSend = now; norm(p)?.let { send("k" to "dmove", "x" to it.x.toDouble(), "y" to it.y.toDouble()) } }
                        last = p; moved = true
                    } else if (!multi) {
                        val p = pressed[0].position
                        if (!moved && hypot(p.x - down.position.x, p.y - down.position.y) > slop) {
                            moved = true
                            if (pc && !trackpad) norm(down.position)?.let { send("k" to "down", "b" to 0, "x" to it.x.toDouble(), "y" to it.y.toDouble()) }
                        }
                        if (moved) {
                            val now = System.currentTimeMillis()
                            if (path.size < 200) path.add(p)
                            if (pc && trackpad) {
                                val k = 2.2f
                                send("k" to "rel", "dx" to ((p.x - last.x) * k).toDouble(), "dy" to ((p.y - last.y) * k).toDouble())
                            } else if (pc && now - lastSend > 30) {
                                lastSend = now; norm(p)?.let { send("k" to "move", "x" to it.x.toDouble(), "y" to it.y.toDouble()) }
                            }
                            last = p
                        }
                    }
                    ev.changes.forEach { it.consume() }
                }
                val dt = System.currentTimeMillis() - t0
                if (multi) return@awaitEachGesture
                if (dragMode) { norm(last)?.let { send("k" to "dend", "x" to it.x.toDouble(), "y" to it.y.toDouble()) }; tap = last; tapN++; return@awaitEachGesture }
                tap = down.position; tapN++
                val a = norm(down.position); val b = norm(last)
                when {
                    pc && trackpad -> if (!moved) send("k" to "click", "b" to if (dt > 500) 1 else 0)
                    pc -> if (moved) b?.let { send("k" to "up", "b" to 0, "x" to it.x.toDouble(), "y" to it.y.toDouble()) }
                          else a?.let { send("k" to "click", "b" to if (dt > 500) 1 else 0, "x" to it.x.toDouble(), "y" to it.y.toDouble()) }
                    else -> if (moved && a != null && b != null) {
                                val arr = JSONArray(); path.mapNotNull { norm(it) }.forEach { q -> arr.put(JSONArray().put(q.x.toDouble()).put(q.y.toDouble())) }
                                send("k" to "swipe", "pts" to arr, "x1" to a.x.toDouble(), "y1" to a.y.toDouble(), "x2" to b.x.toDouble(), "y2" to b.y.toDouble(), "ms" to dt.coerceIn(80, 3000))
                            }
                            else a?.let { send("k" to if (dt > 500) "longpress" else "click", "x" to it.x.toDouble(), "y" to it.y.toDouble()) }
                }
            }
        }, contentAlignment = Alignment.Center) {
            val i = img
            if (i == null) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = s.accent)
                Spacer(Modifier.height(12.dp))
                Text(if (pc) "Conectando con la pantalla…" else "Acepta “Compartir pantalla” en el otro equipo", color = Color.White)
            } else Image(i, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y
            })
            // Marca visual de cada toque enviado.
            val fade = remember { androidx.compose.animation.core.Animatable(0f) }
            val rm = app.syncro.App.engine.ext.d.reducedMotion
            LaunchedEffect(tapN) { if (tapN > 0) { fade.snapTo(1f); fade.animateTo(0f, androidx.compose.animation.core.tween(if (rm) 0 else 450)) } }
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                if (fade.value > 0f) drawCircle(s.accent.copy(alpha = 0.5f * fade.value), 18.dp.toPx() + 14.dp.toPx() * (1 - fade.value), tap)
            }
        }
        // Barra de teclas y acciones
        Row(Modifier.fillMaxWidth().background(s.surface).horizontalScroll(rememberScrollState()).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (pc) {
                listOf("Esc" to listOf("Escape"), "Tab" to listOf("Tab"), "Win" to listOf("Meta"), "Alt+Tab" to listOf("Alt", "Tab"),
                    "Ctrl+C" to listOf("Control", "c"), "Ctrl+V" to listOf("Control", "v"), "Ctrl+Z" to listOf("Control", "z"),
                    "←" to listOf("ArrowLeft"), "↑" to listOf("ArrowUp"), "↓" to listOf("ArrowDown"), "→" to listOf("ArrowRight"),
                    "Supr" to listOf("Delete"), "Vol+" to listOf("VolumeUp"), "Vol−" to listOf("VolumeDown"), "⏯" to listOf("MediaPlayPause"))
                    .forEach { (l, keys) -> SBtn(l, small = true) { send("k" to "combo", "keys" to JSONArray(keys)) } }
            } else {
                listOf("Atrás" to "back", "Inicio" to "home", "Recientes" to "recents", "Notificaciones" to "notifications", "Bloquear" to "lock")
                    .forEach { (l, a) -> SBtn(l, small = true) { send("k" to "global", "act" to a) } }
            }
        }
        if (kb) RemoteKeyboard { k, v -> if (k == "text") send("k" to "text", "s" to v) else send("k" to "key", "code" to v, "down" to true).also { if (pc) send("k" to "key", "code" to v, "down" to false) } }
    }
}

/** Campo invisible que traduce lo escrito en el teclado del teléfono a texto/teclas remotas. */
@Composable
fun RemoteKeyboard(onKey: (String, String) -> Unit) {
    val s = LocalSyn.current
    val fr = remember { FocusRequester() }
    val kbc = LocalSoftwareKeyboardController.current
    val sentinel = "··"
    var v by remember { mutableStateOf(TextFieldValue(sentinel, TextRange(sentinel.length))) }
    LaunchedEffect(Unit) { fr.requestFocus(); kbc?.show() }
    BasicTextField(v, { nv ->
        val t = nv.text
        when {
            t.length > sentinel.length && t.startsWith(sentinel) -> onKey("text", t.removePrefix(sentinel))
            t.length < sentinel.length -> onKey("key", "Backspace")
            !t.startsWith(sentinel) && t.isNotEmpty() -> onKey("text", t.filter { it != '·' })
        }
        v = TextFieldValue(sentinel, TextRange(sentinel.length))
    }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onSend = { onKey("key", "Enter") }),
        textStyle = MaterialTheme.typography.bodySmall.copy(color = s.surface),
        modifier = Modifier.fillMaxWidth().height(36.dp).background(s.surface).focusRequester(fr))
}


/** Motivo de un fallo → (explicación, comando que lo arregla en el otro equipo). */
fun reasonInfo(reason: String, name: String): Pair<String, Pair<String, String>?> = when {
    reason == "accesibilidad" -> "$name no puede recibir toques ni comandos: activa “Accesibilidad de Syncro” en ese equipo." to ("Abrir ajustes allí" to "open_access")
    reason.endsWith("fondo") -> "Si no se abrió en $name, Android lo bloqueó: permite “Mostrar sobre otras apps” a Syncro en ese equipo (en Xiaomi también “Mostrar ventanas emergentes en segundo plano”)." to ("Permitir allí" to "fix_overlay")
    reason == "brillo" -> "Para cambiar el brillo, $name necesita el permiso “Modificar ajustes del sistema”." to ("Permitir allí" to "fix_brightness")
    reason == "notificaciones" -> "$name necesita “Acceso a notificaciones” para esa función." to ("Permitir allí" to "fix_notif")
    reason == "linterna" -> "La linterna de $name no está disponible (¿la cámara está en uso?)." to null
    reason == "permiso" -> "$name tiene desactivado “Permitir control remoto” en sus Ajustes de Syncro." to null
    reason == "admin" -> "Windows bloquea el control de ventanas de administrador. En el PC: Syncro → Ajustes → “Reiniciar como admin”." to null
    reason == "seguro" -> "El PC muestra la pantalla de bloqueo o un aviso de Windows (UAC). Windows no permite controlarlo así." to null
    reason.startsWith("app:") -> "No se encontró la app “${reason.removePrefix("app:")}” en $name." to null
    reason == "fotos_off" -> "$name tiene desactivado “Permitir fotos remotas” en Ajustes → Privacidad." to null
    reason == "ubicacion" -> "$name no tiene permiso de ubicación para Syncro." to null
    reason == "ubicacion_apagada" -> "$name tiene la ubicación del sistema apagada." to ("Activarla allí" to "location")
    reason == "ubicacion_sin_señal" -> "$name no consiguió una posición. Revisa que Syncro tenga ubicación «Todo el tiempo» o prueba al aire libre." to null
    else -> "$name no pudo ejecutar la acción ($reason)." to null
}

/** Confirmación o motivo del fallo de cada comando enviado. */
@Composable
fun CmdFeedback(modifier: Modifier = Modifier) {
    val e = App.engine
    val s = LocalSyn.current
    val st by e.state.collectAsStateWithLifecycle()
    val r = st.cmdResult ?: return
    val name = st.devices.firstOrNull { it.id == r.peer }?.name ?: "El equipo"
    val warn = r.reason.isNotEmpty()
    LaunchedEffect(r) { if (!warn) { kotlinx.coroutines.delay(1400); e.clearCmdResult() } }
    val (msg, fix) = if (warn) reasonInfo(r.reason.removePrefix("aviso:"), name) else ("Hecho en $name" to null)
    Row(modifier.fillMaxWidth().padding(12.dp).clip(s.shapeSm).background(if (warn) Color(0xFF7C2D12) else s.surface2)
        .padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (warn) Icons.Outlined.Warning else Icons.Outlined.CheckCircle, null, tint = if (warn) Color.White else s.accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(msg, color = if (warn) Color.White else s.text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        fix?.let { (label, c) -> SBtn(label, small = true, primary = true) { e.sendCmd(r.peer, c); e.clearCmdResult() } }
        if (warn) IconButton({ e.clearCmdResult() }, Modifier.size(28.dp)) { Icon(Icons.Outlined.Close, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
    }
}

/** Explica por qué el otro equipo no obedece y ofrece cómo arreglarlo. */
@Composable
fun ControlBanner(pid: String, dev: app.syncro.core.Device?) {
    val e = App.engine
    val s = LocalSyn.current
    val st by e.state.collectAsStateWithLifecycle()
    val err = st.controlError?.takeIf { it.first == pid }?.second
    val reason = err ?: if (dev != null && dev.online && !dev.canControl) (if (dev.platform == "android") "accesibilidad" else "permiso") else null
    if (reason == null) return
    val (msg, action) = reasonInfo(reason, dev?.name ?: "El equipo")
    Row(Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Color(0xFF7C2D12)).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Warning, null, tint = Color.White, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(msg, color = Color.White, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        action?.let { (label, c) -> Spacer(Modifier.width(8.dp)); SBtn(label, small = true, primary = true) { e.sendCmd(pid, c); e.clearControlError() } }
        if (err != null) IconButton({ e.clearControlError() }, Modifier.size(28.dp)) { Icon(Icons.Outlined.Close, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
    }
}
