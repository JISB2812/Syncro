package app.syncro.ui

import android.Manifest
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.syncro.App
import app.syncro.svc.PhotoOpts
import app.syncro.svc.PhotoRig
import app.syncro.svc.PhotoShot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val LOCAL = "local"

/** Gira/escala el visor según el sensor y la pantalla (receta de Camera2Basic; solo hace falta en horizontal). */
private fun fitView(tv: TextureView, raw: android.util.Size, rot: Int) {
    if (rot != 90 && rot != 270) { tv.setTransform(null); return }
    val vw = tv.width.toFloat(); val vh = tv.height.toFloat()
    if (vw <= 0f || vh <= 0f) return
    val view = RectF(0f, 0f, vw, vh)
    val buf = RectF(0f, 0f, raw.height.toFloat(), raw.width.toFloat())
    val cx = view.centerX(); val cy = view.centerY()
    buf.offset(cx - buf.centerX(), cy - buf.centerY())
    val m = Matrix()
    m.setRectToRect(view, buf, Matrix.ScaleToFit.FILL)
    val scale = maxOf(vh / raw.height, vw / raw.width)
    m.postScale(scale, scale, cx, cy)
    m.postRotate(90f * (rot / 90 - 2), cx, cy)
    tv.setTransform(m)
}

/**
 * Foto: visor en vivo de este teléfono, ráfagas, flash/zoom/HDR/calidad/temporizador, fotos pedidas a otros teléfonos
 * (con miniatura al instante mientras llegan) e historial. Todo sin notificaciones.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoScreen() {
    val ctx = LocalContext.current
    val e = App.engine
    val scope = rememberCoroutineScope()
    val st by e.state.collectAsStateWithLifecycle()
    var busy by remember { mutableStateOf(false) }
    var count by remember { mutableStateOf(1) }
    var msg by remember { mutableStateOf("") }
    var front by remember { mutableStateOf(false) }
    var flash by remember { mutableStateOf("off") }
    var zoom by remember { mutableStateOf(1f) }
    var quality by remember { mutableStateOf("alta") }
    var hdr by remember { mutableStateOf(false) }
    var timer by remember { mutableStateOf(0) }
    var thumb by remember { mutableStateOf<ImageBitmap?>(null) }
    var last by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }
    var sel by remember { mutableStateOf(setOf(LOCAL)) }
    var camOk by remember { mutableStateOf(ctx.checkSelfPermission(Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    var tex by remember { mutableStateOf<SurfaceTexture?>(null) }
    var rig by remember { mutableStateOf<PhotoRig?>(null) }
    var vf by remember { mutableStateOf<Triple<android.util.Size, android.util.Size, Int>?>(null) } // (orientado, bruto, giro de pantalla)
    var tick by remember { mutableStateOf(0) }
    var open by remember { mutableStateOf<GPhoto?>(null) }
    var showAll by remember { mutableStateOf(false) }
    val others = st.devices.filter { it.online && it.platform == "android" && it.caps.optBoolean("photo") }
    fun opts() = PhotoOpts(flash, zoom, quality, hdr)

    // Respuesta de los otros teléfonos (permiso desactivado, etc.)
    LaunchedEffect(st.cmdResult) {
        val r = st.cmdResult ?: return@LaunchedEffect
        if (!r.c.startsWith("photo_")) return@LaunchedEffect
        val n = st.devices.firstOrNull { it.id == r.peer }?.name ?: "El equipo"
        msg = when {
            r.ok -> "Foto pedida a $n: aparecerá abajo en cuanto llegue"
            r.reason == "fotos_off" -> "$n tiene desactivado «Permitir fotos remotas» (Ajustes → Privacidad en ese teléfono)"
            r.reason == "permiso" -> "$n no permite el control remoto desde este equipo"
            else -> "$n no pudo tomar la foto (${r.reason})"
        }
        e.clearCmdResult()
    }

    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        camOk = granted
        if (!granted) msg = "Sin permiso de cámara no se puede usar el visor ni tomar fotos aquí"
    }

    // Visor: la cámara queda abierta mientras esta pantalla esté a la vista (la foto sale al instante, sin reabrirla).
    val wantView = LOCAL in sel && camOk
    DisposableEffect(tex, front, quality, wantView) {
        val t = tex
        if (t != null && wantView) {
            val r = PhotoRig(ctx, front, quality, t, { o, raw, rot -> vf = Triple(o, raw, rot) })
            rig = r
            onDispose { r.close(); if (rig === r) rig = null }
        } else onDispose { }
    }
    LaunchedEffect(zoom, rig) { rig?.setZoom(zoom) }

    fun shootLocal() {
        busy = true
        val stamp = PhotoShot.stamp(); val n = count; val f = front; val o = opts()
        val sink: (Int, Int, ByteArray) -> Unit = { i, total, jpg ->
            val name = PhotoShot.fileName(f, stamp, i, total)
            val ok = PhotoShot.save(ctx, name, jpg) != null
            last = name to jpg
            thumb = BitmapFactory.decodeByteArray(jpg, 0, jpg.size, BitmapFactory.Options().apply { inSampleSize = 4 })?.asImageBitmap()
            msg = if (!ok) "No se pudo guardar la foto" else if (total > 1) "Foto ${i + 1} de $total guardada" else "Foto guardada en Imágenes/Syncro"
            tick++
            if (i + 1 >= total) busy = false
        }
        val fail: (String) -> Unit = { err -> msg = err; busy = false }
        val r = rig
        if (r != null && r.add(PhotoRig.Job(n, o, sink, fail))) return
        PhotoShot.burst(ctx, f, n, o, { i, b -> sink(i, n, b) }, fail)
    }

    fun shoot() {
        val targets = sel.filter { it == LOCAL || others.any { d -> d.id == it } }
        if (targets.isEmpty()) { msg = "Elige al menos un teléfono"; return }
        if (LOCAL in targets && !camOk) { perm.launch(Manifest.permission.CAMERA); return }
        val o = opts(); val n = count; val f = front
        scope.launch {
            for (k in timer downTo 1) { msg = "Foto en $k…"; delay(1000) }
            msg = if (n > 1) "Tomando $n fotos…" else "Tomando foto…"
            val arg = "$n|${o.encode()}"
            targets.filter { it != LOCAL }.forEach { e.sendCmd(it, if (f) "photo_front" else "photo_back", arg) }
            if (LOCAL in targets) shootLocal()
        }
    }

    val histKey = "$tick/${st.photoPrev.size}/${st.transfers.size}/${st.transfers.firstOrNull()?.state}"
    val hist by produceState(emptyList<GPhoto>(), histKey) { value = withContext(Dispatchers.IO) { loadPhotoHistory(ctx) } }

    open?.let { p -> PhotoViewer(p, { open = null }, { tick++ }, { msg = it }) }

    ScreenColumn("Foto", "Visor, ráfagas y fotos recibidas, sin notificaciones") {
        // ---- Visor ----
        if (LOCAL in sel) SCard {
            if (camOk) {
                val aspect = vf?.first?.let { it.width.toFloat() / it.height } ?: 0.75f
                AndroidView(
                    factory = { c ->
                        TextureView(c).apply {
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) { tex = s }
                                override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) { vf?.let { fitView(this@apply, it.second, it.third) } }
                                override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean { tex = null; return true }
                                override fun onSurfaceTextureUpdated(s: SurfaceTexture) {}
                            }
                        }
                    },
                    update = { tv -> vf?.let { fitView(tv, it.second, it.third) } },
                    modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp).aspectRatio(aspect).clip(RoundedCornerShape(14.dp))
                )
                Spacer(Modifier.height(8.dp))
                SBtn(if (busy) "Tomando…" else if (count > 1) "Tomar $count fotos" else "Tomar foto", Modifier.fillMaxWidth(), icon = Icons.Outlined.PhotoCamera, primary = true) { if (!busy) shoot() }
            } else {
                Text("Para ver la cámara y tomar fotos aquí hace falta el permiso de cámara.", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(6.dp))
                SBtn("Dar permiso de cámara", Modifier.fillMaxWidth(), icon = Icons.Outlined.PhotoCamera, primary = true) { perm.launch(Manifest.permission.CAMERA) }
            }
            if (msg.isNotEmpty()) { Spacer(Modifier.height(6.dp)); Text(msg, style = MaterialTheme.typography.bodySmall) }
        } else SCard {
            SBtn(if (count > 1) "Pedir $count fotos" else "Pedir foto", Modifier.fillMaxWidth(), icon = Icons.Outlined.PhotoCamera, primary = true) { shoot() }
            if (msg.isNotEmpty()) { Spacer(Modifier.height(6.dp)); Text(msg, style = MaterialTheme.typography.bodySmall) }
        }

        // ---- Qué cámara y de quién ----
        SCard {
            Text("¿Con cuál teléfono?", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(LOCAL in sel, { sel = if (LOCAL in sel) sel - LOCAL else sel + LOCAL }, { Text("Este teléfono") })
                others.forEach { d -> FilterChip(d.id in sel, { sel = if (d.id in sel) sel - d.id else sel + d.id }, { Text(d.name) }) }
            }
            if (others.isEmpty()) Text("Otros teléfonos con Syncro conectados aparecerán aquí.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!front, { front = false }, { Text("Trasera") }, leadingIcon = { Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(18.dp)) })
                FilterChip(front, { front = true }, { Text("Frontal") }, leadingIcon = { Icon(Icons.Outlined.CameraFront, null, Modifier.size(18.dp)) })
            }
        }

        // ---- Opciones ----
        SCard {
            Text("Opciones", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text("Flash", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("off" to "Apagado", "auto" to "Auto", "on" to "Encendido").forEach { (k, l) -> FilterChip(flash == k, { flash = k }, { Text(l) }) }
            }
            Text("Zoom", style = MaterialTheme.typography.bodySmall)
            val zr = rig?.zoomRange
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1f, 2f, 3f, 5f).filter { zr == null || it <= zr.endInclusive }.forEach { z -> FilterChip(zoom == z, { zoom = z }, { Text("${z.toInt()}×") }) }
            }
            Text("Calidad", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("rapida" to "Rápida", "alta" to "Alta", "maxima" to "Máxima").forEach { (k, l) -> FilterChip(quality == k, { quality = k }, { Text(l) }) }
            }
            Text(when (quality) { "rapida" -> "≈8 MP: se envía más rápido."; "maxima" -> "Máxima resolución del sensor: pesa más y tarda más en enviarse."; else -> "Hasta 20 MP: buena calidad y envío razonable." }, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("HDR", style = MaterialTheme.typography.bodyMedium)
                    Text(if (rig?.hdrSupported == false) "Esta cámara no lo ofrece" else "Más detalle en luces y sombras (anula el flash)", style = MaterialTheme.typography.bodySmall)
                }
                Switch(hdr, { hdr = it })
            }
            Spacer(Modifier.height(6.dp))
            Text("Temporizador", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(0 to "Sin", 3 to "3 s", 10 to "10 s").forEach { (k, l) -> FilterChip(timer == k, { timer = k }, { Text(l) }) } }
            Text("Cuántas fotos seguidas", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(1, 3, 5, 10).forEach { k -> FilterChip(count == k, { count = k }, { Text("$k") }) } }
            Text("Las opciones también se aplican a los teléfonos que elijas (si su cámara no soporta algo, lo ignoran).", style = MaterialTheme.typography.bodySmall)
        }

        // ---- Llegando ahora (miniaturas instantáneas) ----
        if (st.photoPrev.isNotEmpty()) SCard {
            Text("Llegando ahora", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                st.photoPrev.reversed().forEach { p ->
                    val bmp by produceState<ImageBitmap?>(null, p.ts, p.name) { value = withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(p.jpg, 0, p.jpg.size)?.asImageBitmap() } }
                    Column(Modifier.width(150.dp)) {
                        Box(Modifier.size(150.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                            bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                        }
                        Text("${p.from}${if (p.n > 1) " · ${p.i + 1}/${p.n}" else ""} · recibiendo…", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        // ---- Última foto de este teléfono ----
        thumb?.let { Image(it, null, Modifier.fillMaxWidth().heightIn(max = 300.dp), contentScale = ContentScale.Fit) }
        last?.let { (name, jpg) ->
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

        // ---- Historial ----
        SCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("Historial de fotos", style = MaterialTheme.typography.titleMedium)
                Text("${hist.size}", style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(6.dp))
            if (hist.isEmpty()) Text("Aún no hay fotos. Las que tomes aquí y las que lleguen de otros teléfonos aparecerán en esta lista.", style = MaterialTheme.typography.bodySmall)
            else {
                val shown = if (showAll) hist else hist.take(18)
                FlowRow(maxItemsInEachRow = 3, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    shown.forEach { p -> UriThumb(p.uri, Modifier.weight(1f).aspectRatio(1f).clickable { open = p }) }
                    repeat((3 - shown.size % 3) % 3) { Spacer(Modifier.weight(1f)) }
                }
                if (hist.size > 18) {
                    Spacer(Modifier.height(8.dp))
                    SBtn(if (showAll) "Ver menos" else "Ver todas (${hist.size})", Modifier.fillMaxWidth(), small = true) { showAll = !showAll }
                }
            }
        }
    }
}
