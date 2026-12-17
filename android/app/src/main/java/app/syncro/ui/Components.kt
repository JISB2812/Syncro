package app.syncro.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.syncro.core.Device

@Composable
fun SCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, pad: Int = 16, accent: androidx.compose.ui.graphics.Color? = null, content: @Composable ColumnScope.() -> Unit) {
    val s = LocalSyn.current
    Column(
        modifier.clip(s.shape).background(s.surface).border(if (accent != null) 2.dp else 1.dp, accent ?: s.line, s.shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(pad.dp),
        content = content,
    )
}

@Composable
fun STitle(icon: ImageVector?, text: String, trailing: @Composable (() -> Unit)? = null) {
    val s = LocalSyn.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        if (icon != null) { Icon(icon, null, tint = s.accent, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
fun SBtn(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, primary: Boolean = false, small: Boolean = false, onClick: () -> Unit) {
    val s = LocalSyn.current
    Row(
        modifier.clip(s.shapeSm).background(if (primary) Brush.linearGradient(listOf(s.accent, s.accent2)) else SolidColor(s.surface2))
            .border(1.dp, if (primary) Color.Transparent else s.line, s.shapeSm).clickable(onClick = onClick)
            .padding(horizontal = if (small) 10.dp else 14.dp, vertical = if (small) 6.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) { Icon(icon, null, tint = if (primary) s.onAccent else s.text, modifier = Modifier.size(if (small) 16.dp else 18.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text, color = if (primary) s.onAccent else s.text, style = if (small) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
            fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
    }
}

@Composable
fun Pill(text: String, on: Boolean = false) {
    val s = LocalSyn.current
    Text(text, style = MaterialTheme.typography.labelSmall, color = if (on) s.accent else s.muted,
        modifier = Modifier.clip(CircleShape).background(s.surface2).padding(horizontal = 8.dp, vertical = 3.dp))
}

@Composable
fun SBar(fraction: Float, modifier: Modifier = Modifier) {
    val s = LocalSyn.current
    Box(modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(s.surface2)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(Brush.horizontalGradient(listOf(s.accent, s.accent2))))
    }
}

@Composable
fun SField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, singleLine: Boolean = true, minLines: Int = 1) {
    val s = LocalSyn.current
    BasicTextField(value, onChange, singleLine = singleLine, minLines = minLines,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = s.text), cursorBrush = SolidColor(s.accent),
        modifier = modifier.clip(s.shapeSm).background(s.surface2).border(1.dp, s.line, s.shapeSm).padding(12.dp),
        decorationBox = { inner -> Box { if (value.isEmpty()) Text(placeholder, color = s.muted, style = MaterialTheme.typography.bodyLarge); inner() } })
}

@Composable
fun SSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    val s = LocalSyn.current
    Switch(checked, onChange, colors = SwitchDefaults.colors(checkedThumbColor = s.onAccent, checkedTrackColor = s.accent,
        uncheckedThumbColor = s.muted, uncheckedTrackColor = s.surface2, uncheckedBorderColor = s.line))
}

fun fmtBytes(b: Long): String {
    if (b <= 0) return "0 B"
    val u = listOf("B", "KB", "MB", "GB", "TB"); var v = b.toDouble(); var i = 0
    while (v >= 1024 && i < 4) { v /= 1024; i++ }
    return if (i == 0) "$b B" else "%.1f %s".format(v, u[i])
}

fun ago(ts: Long): String {
    val s = System.currentTimeMillis() / 1000 - ts
    return when { s < 60 -> "ahora"; s < 3600 -> "${s / 60} min"; s < 86400 -> "${s / 3600} h"; else -> "${s / 86400} d" }
}

fun devIcon(d: Device): ImageVector = when {
    d.platform == "windows" -> Icons.Outlined.Computer
    d.model.contains("Tablet", true) -> Icons.Outlined.TabletAndroid
    else -> Icons.Outlined.PhoneAndroid
}

/** Anillo de batería con porcentaje en el centro. */
@Composable
fun BatteryRing(level: Int, charging: Boolean, size: androidx.compose.ui.unit.Dp = 46.dp, icon: ImageVector? = null) {
    val s = LocalSyn.current
    val rm = app.syncro.App.engine.ext.d.reducedMotion
    val anim by androidx.compose.animation.core.animateFloatAsState(if (level < 0) 0f else level / 100f, androidx.compose.animation.core.tween(if (rm) 0 else 700), label = "bat")
    val col = when { level in 0..15 && !charging -> Color(0xFFF87171); charging -> Color(0xFF34D399); else -> s.accent }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val st = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
            drawArc(s.surface2, 0f, 360f, false, style = st, topLeft = Offset(st.width / 2, st.width / 2),
                size = androidx.compose.ui.geometry.Size(this.size.width - st.width, this.size.height - st.width))
            drawArc(Brush.sweepGradient(listOf(col, s.accent2, col)), -90f, 360f * anim, false, style = st, topLeft = Offset(st.width / 2, st.width / 2),
                size = androidx.compose.ui.geometry.Size(this.size.width - st.width, this.size.height - st.width))
        }
        if (icon != null && level < 0) Icon(icon, null, tint = s.accent, modifier = Modifier.size(size * 0.45f))
        else if (level >= 0) Text(if (charging) "⚡$level" else "$level", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
        else Icon(Icons.Outlined.Power, null, tint = s.muted, modifier = Modifier.size(size * 0.4f))
    }
}

@Composable
fun LatencyChip(d: Device) {
    val s = LocalSyn.current
    if (!d.online) return
    val good = d.rtt in 0..60
    val label = buildString {
        append(if (d.via == "tailscale") "Tailscale" else "Wi‑Fi local")
        if (d.rtt >= 0) append(" · ${d.rtt} ms")
        if (d.rtt >= 250) append(" · lenta")
    }
    Row(Modifier.clip(CircleShape).background(s.surface2).padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(if (d.rtt < 0) s.muted else if (good) Color(0xFF34D399) else Color(0xFFFBBF24)))
        Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = s.muted)
    }
}

@Composable
fun DeviceRow(d: Device, onClick: (() -> Unit)? = null) {
    val s = LocalSyn.current
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val st = d.status
        Box(contentAlignment = Alignment.BottomEnd) {
            val lvl = if (d.online && st != null) st.bat else -1
            BatteryRing(lvl, st?.chg == true, icon = devIcon(d))
            if (lvl >= 0) Box(Modifier.size(18.dp).clip(CircleShape).background(s.surface).padding(2.dp).clip(CircleShape).background(s.surface2), contentAlignment = Alignment.Center) {
                Icon(devIcon(d), null, tint = s.accent, modifier = Modifier.size(11.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Pill(if (d.online) "En línea" else "Desconectado", d.online)
            }
            val meta = if (d.online && st != null) listOfNotNull(
                if (st.stTotal > 0) "${fmtBytes(st.stFree)} libres" else null,
                if (st.ram >= 0) "RAM ${st.ram}%" else null,
            ).joinToString(" · ") else "Visto hace ${ago(d.lastSeen)}"
            Text(meta, style = MaterialTheme.typography.bodySmall)
            if (d.online) { Spacer(Modifier.height(4.dp)); LatencyChip(d) }
            if (d.online && st != null && st.stTotal > 0) { Spacer(Modifier.height(6.dp)); SBar(1f - st.stFree.toFloat() / st.stTotal) }
        }
    }
}

@Composable
fun DevicePicker(devices: List<Device>, selected: String?, onSelect: (String) -> Unit) {
    val s = LocalSyn.current
    if (devices.isEmpty()) { Text("Sin equipos conectados", color = s.muted, style = MaterialTheme.typography.bodyMedium); return }
    LaunchedEffect(devices.map { it.id }) { if (selected == null || devices.none { it.id == selected }) onSelect(devices.first().id) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        devices.take(4).forEach { d ->
            val on = d.id == selected
            Row(Modifier.clip(s.shapeSm).background(if (on) s.accent else s.surface2).border(1.dp, if (on) Color.Transparent else s.line, s.shapeSm)
                .clickable { onSelect(d.id) }.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(devIcon(d), null, tint = if (on) s.onAccent else s.text, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                Text(d.name, color = if (on) s.onAccent else s.text, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 120.dp))
            }
        }
    }
}

// ---------- Selector de color (HSV) ----------

@Composable
fun ColorPickerDialog(initial: Int, title: String, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val s = LocalSyn.current
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(initial, it) } }
    var h by remember { mutableFloatStateOf(hsv[0]) }
    var sat by remember { mutableFloatStateOf(hsv[1]) }
    var v by remember { mutableFloatStateOf(hsv[2]) }
    val cur = android.graphics.Color.HSVToColor(floatArrayOf(h, sat, v))
    var hex by remember { mutableStateOf("#%06X".format(cur and 0xFFFFFF)) }
    LaunchedEffect(cur) { hex = "#%06X".format(cur and 0xFFFFFF) }
    val swatches = listOf("#22D3EE", "#A78BFA", "#F472B6", "#FB7185", "#F97316", "#FACC15", "#B6F23A", "#34D399", "#60A5FA", "#E0674A", "#111111", "#FFFFFF")
    AlertDialog(onDismissRequest = onDismiss, containerColor = s.surface, title = { Text(title) },
        confirmButton = { SBtn("Aplicar", primary = true) { onPick(cur); onDismiss() } },
        dismissButton = { SBtn("Cancelar") { onDismiss() } },
        text = {
            Column {
                Canvas(Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(12.dp))
                    .pointerInput(Unit) {
                        fun upd(o: Offset) { sat = (o.x / size.width).coerceIn(0f, 1f); v = 1f - (o.y / size.height).coerceIn(0f, 1f) }
                        detectTapGestures { upd(it) }
                    }
                    .pointerInput(Unit) { detectDragGestures { ch, _ -> sat = (ch.position.x / size.width).coerceIn(0f, 1f); v = 1f - (ch.position.y / size.height).coerceIn(0f, 1f) } }) {
                    drawRect(Brush.horizontalGradient(listOf(Color.White, Color(android.graphics.Color.HSVToColor(floatArrayOf(h, 1f, 1f))))))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    drawCircle(Color.White, 9.dp.toPx(), Offset(sat * size.width, (1 - v) * size.height), style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
                }
                Spacer(Modifier.height(12.dp))
                Canvas(Modifier.fillMaxWidth().height(26.dp).clip(CircleShape)
                    .pointerInput(Unit) { detectTapGestures { h = (it.x / size.width * 360f).coerceIn(0f, 359.9f) } }
                    .pointerInput(Unit) { detectDragGestures { ch, _ -> h = (ch.position.x / size.width * 360f).coerceIn(0f, 359.9f) } }) {
                    drawRect(Brush.horizontalGradient((0..6).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f % 360f, 1f, 1f))) }))
                    drawCircle(Color.White, 11.dp.toPx(), Offset(h / 360f * size.width, size.height / 2), style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    swatches.take(6).forEach { sw -> Swatch(sw) { android.graphics.Color.colorToHSV(android.graphics.Color.parseColor(sw), hsv); h = hsv[0]; sat = hsv[1]; v = hsv[2] } }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    swatches.drop(6).forEach { sw -> Swatch(sw) { android.graphics.Color.colorToHSV(android.graphics.Color.parseColor(sw), hsv); h = hsv[0]; sat = hsv[1]; v = hsv[2] } }
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(Color(cur)).border(1.dp, s.line, CircleShape))
                    Spacer(Modifier.width(10.dp))
                    SField(hex, { t ->
                        hex = t
                        runCatching { android.graphics.Color.parseColor(if (t.startsWith("#")) t else "#$t") }.getOrNull()?.let { col ->
                            android.graphics.Color.colorToHSV(col, hsv); h = hsv[0]; sat = hsv[1]; v = hsv[2]
                        }
                    }, "#RRGGBB", Modifier.weight(1f))
                }
            }
        })
}

@Composable
private fun Swatch(hex: String, onClick: () -> Unit) {
    val s = LocalSyn.current
    Box(Modifier.size(30.dp).clip(CircleShape).background(Color(android.graphics.Color.parseColor(hex))).border(1.dp, s.line, CircleShape).clickable(onClick = onClick))
}

fun Color.argb() = toArgb()
