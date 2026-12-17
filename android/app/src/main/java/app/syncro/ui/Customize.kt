package app.syncro.ui

import app.syncro.App
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Editor visual tipo Canva: temas, colores, forma, tipografía, fondo y widgets. */
@Composable
fun CustomizeScreen() {
    val cfg by ThemeStore.cfg.collectAsStateWithLifecycle()
    val s = LocalSyn.current
    val p = cfg.palette(androidx.compose.foundation.isSystemInDarkTheme(), androidx.compose.ui.platform.LocalContext.current)
    var editing by remember { mutableStateOf<Pair<String, String>?>(null) }
    var editingWidget by remember { mutableStateOf<String?>(null) }

    ScreenColumn("Personalizar", "Elige un tema, ajusta cada detalle y organiza tus widgets") {
        SCard {
            STitle(Icons.Outlined.Palette, "Temas")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                SPECIAL_THEMES.forEach { (k, label) ->
                    val on = cfg.preset == k
                    SBtn(label, Modifier.weight(1f), icon = if (k == "auto") Icons.Outlined.BrightnessAuto else Icons.Outlined.Wallpaper, primary = on, small = true) {
                        ThemeStore.update { it.copy(preset = k, overrides = emptyMap(), radius = null, font = null, bgStyle = null) }
                    }
                }
            }
            Text("Automático cambia entre Aurora y Grafito según el modo oscuro del sistema. Dinámico usa los colores de tu fondo de pantalla.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(10.dp))
            PRESETS.entries.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                    row.forEach { (k, pr) ->
                        val on = cfg.preset == k
                        Column(Modifier.weight(1f).clip(s.shapeSm).border(2.dp, if (on) s.accent else Color.Transparent, s.shapeSm)
                            .clickable { ThemeStore.update { it.copy(preset = k, overrides = emptyMap(), radius = null, font = null, bgStyle = null) } }.padding(4.dp)) {
                            Column(Modifier.fillMaxWidth().height(86.dp).clip(RoundedCornerShape(12.dp)).background(Color(pr.bg))
                                .border(1.dp, Color(pr.line), RoundedCornerShape(12.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(Modifier.fillMaxWidth(.8f).height(12.dp).clip(RoundedCornerShape(5.dp)).background(Color(pr.surface)))
                                Box(Modifier.fillMaxWidth(.5f).height(12.dp).clip(RoundedCornerShape(5.dp)).background(Color(pr.accent)))
                                Box(Modifier.fillMaxWidth(.65f).height(12.dp).clip(RoundedCornerShape(5.dp)).background(Color(pr.accent2)))
                            }
                            Text(pr.name, modifier = Modifier.padding(6.dp), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
        SCard {
            STitle(Icons.Outlined.ColorLens, "Colores") { SBtn("Restablecer", small = true) { ThemeStore.update { it.copy(overrides = emptyMap()) } } }
            COLOR_KEYS.forEach { (k, label) ->
                Row(Modifier.fillMaxWidth().clickable { editing = k to label }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, modifier = Modifier.weight(1f))
                    Text("#%06X".format(p.get(k) and 0xFFFFFF), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.size(30.dp).clip(CircleShape).background(Color(p.get(k))).border(1.dp, s.line, CircleShape))
                }
            }
        }
        SCard {
            STitle(Icons.Outlined.RoundedCorner, "Forma y letra")
            Text("Esquinas: ${p.radius} dp", style = MaterialTheme.typography.bodyMedium)
            Slider(p.radius.toFloat(), { v -> ThemeStore.update { it.copy(radius = v.toInt()) } }, valueRange = 0f..30f,
                colors = SliderDefaults.colors(thumbColor = s.accent, activeTrackColor = s.accent, inactiveTrackColor = s.surface2))
            Spacer(Modifier.height(6.dp))
            Text("Tipografía", style = MaterialTheme.typography.bodyMedium)
            Chips(listOf("sans" to "Moderna", "rounded" to "Redondeada", "serif" to "Clásica", "mono" to "Mono"), p.font) { v -> ThemeStore.update { it.copy(font = v) } }
            Spacer(Modifier.height(10.dp))
            Text("Fondo", style = MaterialTheme.typography.bodyMedium)
            Chips(listOf("solid" to "Liso", "glow" to "Aurora", "mesh" to "Mesh", "grid" to "Cuadrícula", "dots" to "Puntos", "noise" to "Grano"), p.bgStyle) { v -> ThemeStore.update { it.copy(bgStyle = v) } }
            Spacer(Modifier.height(10.dp))
            Text("Densidad", style = MaterialTheme.typography.bodyMedium)
            Chips(listOf("comfy" to "Cómoda", "compact" to "Compacta"), cfg.density) { v -> ThemeStore.update { it.copy(density = v) } }
        }
        SCard {
            STitle(Icons.Outlined.Dashboard, "Widgets del inicio")
            Text("Ordena, cambia el tamaño y activa u oculta cada widget. En Inicio → Editar, ⚙ elige equipo, TV o accesos.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            SField(cfg.homeTitle, { v -> ThemeStore.update { it.copy(homeTitle = v.take(30)) } }, "Saludo del inicio (por defecto «Hola»)", Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SBtn("Mostrar todos", small = true) { ThemeStore.update { c -> c.copy(widgets = c.widgets.map { it.copy(on = true) }) } }
                SBtn("Restablecer", small = true) { ThemeStore.update { it.copy(widgets = ThemeConfig.defaultWidgets(), homeTitle = "") } }
            }
            Spacer(Modifier.height(8.dp))
            cfg.widgets.forEach { w ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(s.shapeSm).background(s.surface2).padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(WIDGET_NAMES[w.id] ?: w.id, modifier = Modifier.weight(1f))
                    val wCol = w.accent.takeIf { it.isNotEmpty() }?.let { runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull() }
                    Box(Modifier.size(22.dp).clip(CircleShape).background(wCol ?: s.surface).border(1.dp, s.line, CircleShape)
                        .clickable { editingWidget = w.id }, contentAlignment = Alignment.Center) {
                        if (wCol == null) Icon(Icons.Outlined.Palette, "Color del widget", tint = s.muted, modifier = Modifier.size(12.dp))
                    }
                    if (wCol != null) IconButton({ ThemeStore.update { c -> c.copy(widgets = c.widgets.map { if (it.id == w.id) it.copy(accent = "") else it }) } }, Modifier.size(20.dp)) {
                        Icon(Icons.Outlined.Close, "Quitar color", tint = s.muted, modifier = Modifier.size(12.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    var opts by remember { mutableStateOf(false) }
                    if (w.id in WIDGET_OPTS) IconButton({ opts = true }, Modifier.size(32.dp)) { Icon(Icons.Outlined.Settings, "Opciones", tint = s.text) }
                    if (opts) WidgetOptsDialog(w) { opts = false }
                    IconButton({ moveWidget(w.id, -1) }, Modifier.size(32.dp)) { Icon(Icons.Outlined.ArrowUpward, null, tint = s.text) }
                    IconButton({ moveWidget(w.id, 1) }, Modifier.size(32.dp)) { Icon(Icons.Outlined.ArrowDownward, null, tint = s.text) }
                    Text(if (w.size == 1) "½" else "Ancho", style = MaterialTheme.typography.labelMedium, color = s.accent,
                        modifier = Modifier.clickable { ThemeStore.update { c -> c.copy(widgets = c.widgets.map { if (it.id == w.id) it.copy(size = if (it.size == 1) 2 else 1) else it }) } }.padding(8.dp))
                    SSwitch(w.on) { v -> ThemeStore.update { c -> c.copy(widgets = c.widgets.map { if (it.id == w.id) it.copy(on = v) else it }) } }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Widget de pantalla de inicio: mantén pulsado el fondo de tu inicio → Widgets → Syncro. Usa los colores de este tema.", style = MaterialTheme.typography.bodySmall)
        }
        SCard {
            STitle(Icons.Outlined.MotionPhotosOff, "Movimiento")
            val st by App.engine.state.collectAsStateWithLifecycle()
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Reducir movimiento", style = MaterialTheme.typography.titleMedium)
                    Text("Apaga las transiciones y animaciones propias de Syncro (no las del sistema). Útil si te marean o prefieres algo más estático.", style = MaterialTheme.typography.bodySmall)
                }
                SSwitch(st.x.reducedMotion) { v -> App.engine.extUpdate { it.copy(reducedMotion = v) } }
            }
        }
    }
    editing?.let { (k, label) ->
        ColorPickerDialog(p.get(k), label, onDismiss = { editing = null }) { col -> ThemeStore.update { it.copy(overrides = it.overrides + (k to col)) } }
    }
    editingWidget?.let { id ->
        val cur = cfg.widgets.firstOrNull { it.id == id }?.accent?.takeIf { it.isNotEmpty() }
        ColorPickerDialog(cur?.let { runCatching { android.graphics.Color.parseColor(it) }.getOrNull() } ?: p.accent, "Color de ${WIDGET_NAMES[id] ?: id}",
            onDismiss = { editingWidget = null }) { col ->
            ThemeStore.update { c -> c.copy(widgets = c.widgets.map { if (it.id == id) it.copy(accent = "#%06X".format(col and 0xFFFFFF)) else it }) }
        }
    }
}

@Composable
fun Chips(opts: List<Pair<String, String>>, sel: String, onSel: (String) -> Unit) {
    val s = LocalSyn.current
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
        opts.forEach { (k, l) ->
            val on = k == sel
            Text(l, color = if (on) s.onAccent else s.text, style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.clip(CircleShape).background(if (on) s.accent else s.surface2).clickable { onSel(k) }.padding(horizontal = 12.dp, vertical = 7.dp))
        }
    }
}
