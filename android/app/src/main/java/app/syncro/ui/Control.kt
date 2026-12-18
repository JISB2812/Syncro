package app.syncro.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.syncro.App
import app.syncro.core.Device
import app.syncro.core.MediaInfo
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalContext

data class Act(val c: String, val label: String, val icon: ImageVector, val confirm: Boolean = false, val danger: Boolean = false)

private val PC_POWER = listOf(
    Act("lock", "Bloquear", Icons.Outlined.Lock), Act("sleep", "Suspender", Icons.Outlined.Bedtime),
    Act("monitor_off", "Apagar pantalla", Icons.Outlined.DesktopAccessDisabled), Act("hibernate", "Hibernar", Icons.Outlined.AcUnit, true),
    Act("logoff", "Cerrar sesión", Icons.AutoMirrored.Outlined.Logout, true), Act("restart", "Reiniciar", Icons.Outlined.RestartAlt, true),
    Act("shutdown", "Apagar", Icons.Outlined.PowerSettingsNew, true, true), Act("cancel_shutdown", "Cancelar apagado", Icons.Outlined.Cancel),
)
private val PC_MEDIA = listOf(
    Act("vol_down", "Vol −", Icons.AutoMirrored.Outlined.VolumeDown), Act("mute", "Silencio", Icons.AutoMirrored.Outlined.VolumeOff), Act("vol_up", "Vol +", Icons.AutoMirrored.Outlined.VolumeUp),
    Act("prev", "Anterior", Icons.Outlined.SkipPrevious), Act("play", "Reproducir / pausa", Icons.Outlined.PlayCircle), Act("next", "Siguiente", Icons.Outlined.SkipNext),
)
private val PC_SYSTEM = listOf(
    Act("show_desktop", "Escritorio", Icons.Outlined.DesktopWindows), Act("task_view", "Vista de tareas", Icons.AutoMirrored.Outlined.ViewQuilt),
    Act("switch_app", "Cambiar app", Icons.Outlined.SwapHoriz), Act("close_active", "Cerrar ventana", Icons.Outlined.Close),
    Act("screenshot", "Captura al teléfono", Icons.Outlined.Screenshot), Act("snip", "Recorte", Icons.Outlined.ContentCut),
    Act("task_manager", "Admin. de tareas", Icons.Outlined.Monitor), Act("explorer", "Explorador", Icons.Outlined.Folder),
    Act("settings", "Configuración", Icons.Outlined.Settings), Act("empty_bin", "Vaciar papelera", Icons.Outlined.DeleteSweep, true),
    Act("brightness_down", "Brillo −", Icons.Outlined.BrightnessLow), Act("brightness_up", "Brillo +", Icons.Outlined.BrightnessHigh),
    Act("ring", "Hacer sonar", Icons.Outlined.NotificationsActive),
)
private val PH_MEDIA = listOf(
    Act("vol_down", "Vol −", Icons.AutoMirrored.Outlined.VolumeDown), Act("mute", "Silencio", Icons.AutoMirrored.Outlined.VolumeOff), Act("vol_up", "Vol +", Icons.AutoMirrored.Outlined.VolumeUp),
    Act("ringer", "Vibrar / sonar", Icons.Outlined.Vibration), Act("dnd", "No molestar", Icons.Outlined.DoNotDisturbOn), Act("volume_panel", "Panel de volumen", Icons.Outlined.Tune),
)
private val PH_SYSTEM = listOf(
    Act("torch", "Linterna", Icons.Outlined.FlashlightOn), Act("screenshot", "Captura", Icons.Outlined.Screenshot),
    Act("notifications", "Notificaciones", Icons.Outlined.Notifications), Act("quick", "Ajustes rápidos", Icons.Outlined.ToggleOn),
    Act("home", "Inicio", Icons.Outlined.Home), Act("back", "Atrás", Icons.AutoMirrored.Outlined.ArrowBack), Act("recents", "Recientes", Icons.Outlined.ViewCarousel),
    Act("split", "Pantalla dividida", Icons.Outlined.VerticalSplit), Act("wifi", "Wi‑Fi", Icons.Outlined.Wifi), Act("bluetooth", "Bluetooth", Icons.Outlined.Bluetooth),
    Act("camera", "Cámara", Icons.Outlined.PhotoCamera), Act("settings", "Ajustes", Icons.Outlined.Settings),
    Act("brightness_down", "Brillo −", Icons.Outlined.BrightnessLow), Act("brightness_up", "Brillo +", Icons.Outlined.BrightnessHigh),
)
private val PH_POWER = listOf(
    Act("lock", "Bloquear", Icons.Outlined.Lock), Act("power", "Menú de apagado", Icons.Outlined.PowerSettingsNew),
    Act("ring", "Hacer sonar", Icons.Outlined.NotificationsActive), Act("ring_stop", "Dejar de sonar", Icons.Outlined.NotificationsOff),
)

/** Panel con todas las funciones de un equipo (PC o Android). */
@Composable
fun ControlScreen(pid: String, onBack: () -> Unit, go: (String) -> Unit) {
    val e = App.engine
    val st by e.state.collectAsStateWithLifecycle()
    val s = LocalSyn.current
    val ctx = LocalContext.current
    val d = st.devices.firstOrNull { it.id == pid }
    val stf: (String) -> Pair<String, Boolean>? = { c -> d?.let { cmdState(it, c) } }
    val pc = d?.platform == "windows"
    var confirm by remember { mutableStateOf<Act?>(null) }
    val haptic = LocalHapticFeedback.current
    fun run(a: Act) {
        if (a.confirm) { confirm = a; return }
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (!e.sendCmd(pid, a.c)) e.toast("${d?.name ?: "El equipo"} está desconectado")
    }
    LaunchedEffect(pid, d?.online) { if (d?.online == true) { e.requestApps(pid); if (pc) e.requestWins(pid) } }

    ScreenColumn(d?.name ?: "Equipo", if (d?.online == true) "Funciones y control" else "Desconectado", trailing = {
        Row {
            if (d?.online == true && d.canScreen) SBtn("Ver pantalla", small = true, icon = Icons.AutoMirrored.Outlined.ScreenShare) { go("view:$pid") }
            Spacer(Modifier.width(6.dp))
            IconButton(onBack) { Icon(Icons.Outlined.Close, "Cerrar", tint = s.text) }
        }
    }) {
        if (d == null) return@ScreenColumn
        if (!d.online) {
            SCard {
                Text("Conecta el equipo para usar sus funciones.", style = MaterialTheme.typography.bodyMedium)
                if (d.canWake) { Spacer(Modifier.height(8.dp)); SBtn("Encender PC", icon = Icons.Outlined.PowerSettingsNew, primary = true) { e.wake(pid); e.toast("Señal de encendido enviada") } }
            }
            return@ScreenColumn
        }
        ControlBanner(pid, d)
        if (!pc) st.media[pid]?.let { NowPlaying(it) { c -> e.sendCmd(pid, c) } }
        Section("Energía", Icons.Outlined.Power) { ActionGrid(if (pc) PC_POWER else PH_POWER, ::run, stf) }
        Section(if (pc) "Sonido y multimedia" else "Sonido", Icons.Outlined.MusicNote) {
            ActionGrid(if (pc) PC_MEDIA else PH_MEDIA, ::run, stf)
            if (!pc) { Spacer(Modifier.height(8.dp)); ActionGrid(listOf(Act("prev", "Anterior", Icons.Outlined.SkipPrevious), Act("play", "Reproducir / pausa", Icons.Outlined.PlayCircle), Act("next", "Siguiente", Icons.Outlined.SkipNext)), ::run, stf) }
        }
        Section("Sistema", Icons.Outlined.Memory) { ActionGrid(if (pc) PC_SYSTEM else PH_SYSTEM, ::run, stf) }
        if (!pc) {
            val sx = d.status?.sx
            val lat = sx?.optDouble("lat", Double.NaN)?.takeIf { !it.isNaN() }
            val lon = sx?.optDouble("lon", Double.NaN)?.takeIf { !it.isNaN() }
            SCard {
                STitle(Icons.Outlined.MyLocation, "Ubicación")
                if (lat != null && lon != null) {
                    val mins = ((System.currentTimeMillis() - sx.optLong("locTs")) / 60_000).coerceAtLeast(0)
                    Text(if (mins < 1) "Actualizada hace instantes" else "Hace $mins min · precisión ~${sx.optDouble("acc").toInt()} m",
                        style = MaterialTheme.typography.bodySmall, color = s.muted)
                } else Text("Sin ubicación todavía. Pide una con “Actualizar”.", style = MaterialTheme.typography.bodySmall, color = s.muted)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SBtn("Actualizar", Modifier.weight(1f), icon = Icons.Outlined.Refresh, primary = lat == null) { e.sendCmd(pid, "locate") }
                    if (lat != null && lon != null) SBtn("Ver en el mapa", Modifier.weight(1f), icon = Icons.Outlined.Map, primary = true) {
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lon?q=$lat,$lon(${Uri.encode(d.name)})")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            .onFailure { e.toast("No hay una app de mapas instalada") }
                    }
                }
            }
        }
        AppsSection(pid, st.apps[pid]) { id -> e.sendCmd(pid, "open_app", id); e.toast("Abriendo…") }
        if (!pc) AppControlSection(pid, st.apps[pid])
        if (pc) WindowsSection(pid, st.wins[pid].orEmpty())
    }
    confirm?.let { a ->
        AlertDialog(onDismissRequest = { confirm = null }, containerColor = s.surface, title = { Text("¿${a.label}?") },
            text = { Text(if (a.c == "shutdown" || a.c == "restart") "Se hará en 10 segundos; puedes cancelarlo con “Cancelar apagado”." else "Se ejecutará en ${d?.name}.") },
            confirmButton = { SBtn(a.label, primary = true) { e.sendCmd(pid, a.c); confirm = null } },
            dismissButton = { SBtn("Cancelar") { confirm = null } })
    }
}

@Composable
private fun Section(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    SCard { STitle(icon, title); content() }
}

@Composable
fun ActionGrid(acts: List<Act>, onClick: (Act) -> Unit, state: ((String) -> Pair<String, Boolean>?)? = null) {
    val s = LocalSyn.current
    acts.chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            row.forEach { a ->
                Column(Modifier.weight(1f).height(84.dp).clip(s.shapeSm).background(s.surface2).clickable { onClick(a) }.padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(a.icon, a.label, tint = if (a.danger) Color(0xFFF87171) else s.accent, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.height(4.dp))
                    Text(a.label, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    state?.invoke(a.c)?.let { (t, on) -> Text(t, style = MaterialTheme.typography.labelSmall, color = if (on) s.accent else s.muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
fun NowPlaying(m: MediaInfo, cmd: (String) -> Unit) {
    val s = LocalSyn.current
    SCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val art = remember(m.art) { m.art?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
            Box(Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(listOf(s.accent, s.accent2))), contentAlignment = Alignment.Center) {
                if (art != null) Image(art, null, Modifier.fillMaxSize()) else Icon(Icons.Outlined.MusicNote, null, tint = s.onAccent)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (m.playing) "Reproduciendo en ${m.app}" else "En pausa · ${m.app}", style = MaterialTheme.typography.labelSmall, color = s.accent)
                Text(m.title.ifBlank { "Sin título" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (m.artist.isNotBlank()) Text(m.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton({ cmd("prev") }) { Icon(Icons.Outlined.SkipPrevious, "Anterior", tint = s.text, modifier = Modifier.size(30.dp)) }
            Box(Modifier.size(56.dp).clip(CircleShape).background(s.accent).clickable { cmd("play") }, contentAlignment = Alignment.Center) {
                Icon(if (m.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, "Reproducir o pausar", tint = s.onAccent, modifier = Modifier.size(30.dp))
            }
            IconButton({ cmd("next") }) { Icon(Icons.Outlined.SkipNext, "Siguiente", tint = s.text, modifier = Modifier.size(30.dp)) }
        }
    }
}

/** Controla qué apps pueden abrirse en el otro teléfono/tablet y, opcionalmente, cuántos minutos al día. */
@Composable
private fun AppControlSection(pid: String, apps: List<app.syncro.core.RemoteApp>?) {
    val s = LocalSyn.current
    val e = App.engine
    var q by remember { mutableStateOf("") }
    var limitFor by remember { mutableStateOf<app.syncro.core.RemoteApp?>(null) }
    SCard {
        STitle(Icons.Outlined.AdminPanelSettings, "Controlar apps") { IconButton({ App.engine.requestApps(pid) }, Modifier.size(30.dp)) { Icon(Icons.Outlined.Refresh, "Actualizar", tint = s.muted) } }
        Text("Bloquea apps (pedirán huella/PIN allá) o ponles un tope de minutos por día.", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        if (apps == null) { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), color = s.accent, strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text("Cargando apps…") }; return@SCard }
        SField(q, { q = it }, "Buscar app…", Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        val list = (if (q.isBlank()) apps else apps.filter { it.name.contains(q.trim(), true) }).sortedByDescending { it.locked || it.limitMin > 0 }.take(if (q.isBlank()) 25 else apps.size)
        list.forEach { a ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val bmp = remember(a.icon) { a.icon?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
                if (bmp != null) Image(bmp, null, Modifier.size(32.dp)) else Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(s.surface2))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(a.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (a.limitMin > 0) Text("Tope: ${a.limitMin} min/día", style = MaterialTheme.typography.labelSmall, color = s.muted)
                }
                IconButton({ limitFor = a }, Modifier.size(30.dp)) { Icon(Icons.Outlined.Timer, "Tope de minutos", tint = if (a.limitMin > 0) s.accent else s.muted) }
                Switch(checked = a.locked, onCheckedChange = { on ->
                    e.sendCmd(pid, "apps_lock", "${a.id}|${if (on) 1 else 0}")
                    e.toast(if (on) "Bloqueada" else "Desbloqueada")
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ e.requestApps(pid) }, 600)
                })
            }
        }
        if (q.isBlank() && apps.size > 25) Text("Mostrando 25 de ${apps.size}. Busca por nombre para ver el resto.", style = MaterialTheme.typography.labelSmall, color = s.muted)
    }
    limitFor?.let { a ->
        AlertDialog(onDismissRequest = { limitFor = null }, containerColor = s.surface, title = { Text("Tope diario de ${a.name}") },
            text = {
                Column {
                    listOf(0 to "Sin límite", 15 to "15 min", 30 to "30 min", 60 to "1 hora", 120 to "2 horas").forEach { (m, l) ->
                        Row(Modifier.fillMaxWidth().clickable { e.sendCmd(pid, "apps_limit", "${a.id}|$m"); limitFor = null; android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ e.requestApps(pid) }, 600) }
                            .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(a.limitMin == m, null); Spacer(Modifier.width(8.dp)); Text(l)
                        }
                    }
                }
            },
            confirmButton = { TextButton({ limitFor = null }) { Text("Cerrar") } })
    }
}

@Composable
private fun AppsSection(pid: String, apps: List<app.syncro.core.RemoteApp>?, open: (String) -> Unit) {
    val s = LocalSyn.current
    var q by remember { mutableStateOf("") }
    var all by remember { mutableStateOf(false) }
    SCard {
        STitle(Icons.Outlined.Apps, "Abrir aplicaciones") { IconButton({ App.engine.requestApps(pid) }, Modifier.size(30.dp)) { Icon(Icons.Outlined.Refresh, "Actualizar", tint = s.muted) } }
        if (apps == null) { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), color = s.accent, strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text("Cargando apps…") }; return@SCard }
        SField(q, { q = it }, "Buscar: Spotify, Chrome, WhatsApp…", Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
        val fav = listOf("spotify", "youtube", "chrome", "netflix", "whatsapp", "edge", "discord", "telegram", "vlc", "steam")
        val list = if (q.isBlank()) {
            val f = apps.filter { a -> fav.any { a.name.contains(it, true) } }
            if (all) apps else (f + apps.filter { it !in f }).take(12)
        } else apps.filter { it.name.contains(q.trim(), true) }
        list.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                row.forEach { a ->
                    Column(Modifier.weight(1f).clip(s.shapeSm).clickable { open(a.id) }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val bmp = remember(a.icon) { a.icon?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
                        if (bmp != null) Image(bmp, null, Modifier.size(44.dp))
                        else Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(listOf(s.accent, s.accent2))), contentAlignment = Alignment.Center) {
                            Text(a.name.take(1).uppercase(), color = s.onAccent, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(a.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (q.isBlank() && apps.size > 12) SBtn(if (all) "Ver menos" else "Ver todas (${apps.size})", small = true) { all = !all }
    }
}

@Composable
private fun WindowsSection(pid: String, wins: List<app.syncro.core.RemoteWin>) {
    val s = LocalSyn.current
    val e = App.engine
    SCard {
        STitle(Icons.Outlined.Tab, "Ventanas abiertas") { IconButton({ e.requestWins(pid) }, Modifier.size(30.dp)) { Icon(Icons.Outlined.Refresh, "Actualizar", tint = s.muted) } }
        if (wins.isEmpty()) EmptyText("No hay ventanas abiertas.")
        wins.forEach { w ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { e.sendCmd(pid, "focus_win", w.id) }) {
                    Text(w.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(w.app.removeSuffix(".exe"), style = MaterialTheme.typography.bodySmall)
                }
                SBtn("Mostrar", small = true) { e.sendCmd(pid, "focus_win", w.id) }
                Spacer(Modifier.width(6.dp))
                IconButton({ e.sendCmd(pid, "close_win", w.id) }, Modifier.size(32.dp)) { Icon(Icons.Outlined.Close, "Cerrar", tint = Color(0xFFF87171)) }
            }
        }
    }
}

/** Botón para abrir el panel de un equipo. */
@Composable
fun FunctionsButton(d: Device, go: (String) -> Unit) = SBtn("Funciones", icon = Icons.Outlined.Widgets, small = true) { go("ctl:${d.id}") }
