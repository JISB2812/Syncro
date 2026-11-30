package app.syncro.ui

import android.Manifest
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.syncro.App
import app.syncro.svc.PhotoShot

private const val LOCAL = "local"

/** Foto con la cámara trasera o frontal de este teléfono y/o de otros teléfonos vinculados (tú eliges cuáles). Sin notificaciones. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoScreen() {
    val ctx = LocalContext.current
    val e = App.engine
    val st by e.state.collectAsStateWithLifecycle()
    var busy by remember { mutableStateOf(false) }
    var count by remember { mutableStateOf(1) }
    var msg by remember { mutableStateOf("") }
    var thumb by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var pending by remember { mutableStateOf<Boolean?>(null) }
    var last by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }
    var sel by remember { mutableStateOf(setOf(LOCAL)) }
    val others = st.devices.filter { it.online && it.platform == "android" && it.caps.optBoolean("photo") }

    // Respuesta de los otros teléfonos (permiso desactivado, etc.)
    LaunchedEffect(st.cmdResult) {
        val r = st.cmdResult ?: return@LaunchedEffect
        if (!r.c.startsWith("photo_")) return@LaunchedEffect
        val n = st.devices.firstOrNull { it.id == r.peer }?.name ?: "El equipo"
        msg = when {
            r.ok -> "Foto pedida a $n: llegará a Descargas/Syncro/Fotos"
            r.reason == "fotos_off" -> "$n tiene desactivado «Permitir fotos remotas» (Ajustes → Privacidad en ese teléfono)"
            r.reason == "permiso" -> "$n no permite el control remoto desde este equipo"
            else -> "$n no pudo tomar la foto (${r.reason})"
        }
        e.clearCmdResult()
    }

    fun shootLocal(front: Boolean) {
        busy = true
        val stamp = PhotoShot.stamp(); val n = count
        PhotoShot.burst(ctx, front, n, { i, jpg ->
            val name = PhotoShot.fileName(front, stamp, i, n)
            val ok = PhotoShot.save(ctx, name, jpg) != null
            last = name to jpg
            val o = BitmapFactory.Options().apply { inSampleSize = 4 }
            thumb = BitmapFactory.decodeByteArray(jpg, 0, jpg.size, o)?.asImageBitmap()
            msg = if (!ok) "No se pudo guardar la foto" else if (n > 1) "Foto ${i + 1} de $n guardada en Imágenes/Syncro" else "Guardada en Imágenes/Syncro. Toca «Descargar» para copiarla también a Descargas."
            if (i + 1 >= n) busy = false
        }, { err -> msg = err; busy = false })
    }
    fun shoot(front: Boolean) {
        val targets = sel.filter { it == LOCAL || others.any { d -> d.id == it } }
        if (targets.isEmpty()) { msg = "Elige al menos un teléfono"; return }
        msg = "Tomando foto…"
        targets.filter { it != LOCAL }.forEach { e.sendCmd(it, if (front) "photo_front" else "photo_back", count.toString()) }
        if (LOCAL in targets) shootLocal(front)
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val f = pending; pending = null
        if (granted && f != null) shoot(f) else msg = "Sin permiso de cámara no se puede tomar la foto"
    }
    fun go(front: Boolean) {
        if (busy) return
        if (LOCAL in sel && ctx.checkSelfPermission(Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) { pending = front; perm.launch(Manifest.permission.CAMERA) }
        else shoot(front)
    }

    ScreenColumn("Foto", "Elige con qué teléfonos tomarla, sin notificaciones") {
        SCard {
            Text("¿Con cuál teléfono?", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(LOCAL in sel, { sel = if (LOCAL in sel) sel - LOCAL else sel + LOCAL }, { Text("Este teléfono") })
                others.forEach { d -> FilterChip(d.id in sel, { sel = if (d.id in sel) sel - d.id else sel + d.id }, { Text(d.name) }) }
            }
            if (others.isEmpty()) Text("Otros teléfonos con Syncro 2.2 conectados aparecerán aquí.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            Text("Cuántas fotos seguidas", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(1, 3, 5, 10).forEach { k -> FilterChip(count == k, { count = k }, { Text("$k") }) } }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SBtn("Trasera", Modifier.weight(1f), icon = Icons.Outlined.PhotoCamera, primary = true) { go(false) }
                SBtn("Frontal", Modifier.weight(1f), icon = Icons.Outlined.CameraFront, primary = true) { go(true) }
            }
            if (msg.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Text(msg, style = MaterialTheme.typography.bodySmall) }
        }
        thumb?.let { Image(it, null, Modifier.fillMaxWidth().heightIn(max = 360.dp), contentScale = ContentScale.Fit) }
        last?.let { (name, jpg) ->
            SCard {
                Text("Esta foto", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SBtn("Descargar", Modifier.weight(1f), icon = Icons.Outlined.Download, primary = true) {
                        msg = if (PhotoShot.saveToDownloads(ctx, name, jpg)) "Descargada: Descargas/Syncro/Fotos/$name" else "No se pudo guardar en Descargas"
                    }
                    SBtn("Compartir", Modifier.weight(1f), icon = Icons.Outlined.Share) { PhotoShot.share(ctx, name, jpg) }
                }
            }
            val targets = st.devices.filter { it.online }
            if (targets.isNotEmpty()) SCard {
                Text("Enviar esta foto a…", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    targets.forEach { d ->
                        SBtn(d.name, small = true, icon = Icons.Outlined.Send) {
                            e.sendFileAsync(d.id, name, jpg.size.toLong(), false, "Fotos/$name", quiet = true) { java.io.ByteArrayInputStream(jpg) }
                            msg = "Enviando a ${d.name}…"
                        }
                    }
                }
            }
        }
    }
}
