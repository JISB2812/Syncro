package app.syncro.ui

import android.Manifest
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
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
import androidx.compose.material.icons.automirrored.outlined.*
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
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.syncro.App
import app.syncro.svc.PhotoOpts
import app.syncro.svc.PhotoRig
import app.syncro.svc.PhotoShot
import app.syncro.ui.AppLock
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
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun PhotoScreen() {
    val ctx = LocalContext.current
    val e = App.engine
    val scope = rememberCoroutineScope()
    val st by e.state.collectAsStateWithLifecycle()
    var busy by remember { mutableStateOf(false) }
    var count by remember { mutableStateOf(1) }
    var msg by remember { mutableStateOf("") }
    var frontMap by remember { mutableStateOf(mapOf<String, Boolean>()) }
    fun frontFor(id: String) = frontMap[id] ?: false
    fun setFront(id: String, v: Boolean) { frontMap = frontMap + (id to v) }
    var lens by remember { mutableStateOf<String?>(null) } // lente de ESTE teléfono; null = automática (mejor cámara)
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
    val act = ctx as? androidx.fragment.app.FragmentActivity
    var tab by remember { mutableStateOf(0) }
    var histUnlocked by remember { mutableStateOf(false) }
    val histLock = AppLock.histProtected(ctx)
    fun guardHist(onOk: () -> Unit) {
        if (!histLock || histUnlocked) { onOk(); return }
        val a = act ?: run { onOk(); return }
        if (!AppLock.available(ctx)) { onOk(); return }
        AppLock.prompt(a, "Ver historial de fotos") { histUnlocked = true; onOk() }
    }
    var adv by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(0) }
    var maxShown by remember { mutableStateOf(60) }
    var picked by remember { mutableStateOf<Set<Uri>?>(null) } // null = sin modo selección
    var confirm by remember { mutableStateOf(false) }
    var clearMode by remember { mutableStateOf(0) }
    val prefs = remember { ctx.getSharedPreferences("app", 0) }
    var cutMine by remember { mutableStateOf(prefs.getLong("photoCutMine", 0L)) }
    var cutRecv by remember { mutableStateOf(prefs.getLong("photoCutRecv", 0L)) }
    var hidden by remember { mutableStateOf(prefs.getStringSet("photoHidden", emptySet())!!.toSet()) }
    var shotAt by remember { mutableStateOf(0L) }
    fun saveCuts() { prefs.edit().putLong("photoCutMine", cutMine).putLong("photoCutRecv", cutRecv).putStringSet("photoHidden", hidden).apply() }
    val others = st.devices.filter { it.online && it.platform == "android" && it.caps.optBoolean("photo") }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        camOk = granted
        if (!granted) msg = "Sin permiso de cámara no se puede usar el visor ni tomar fotos aquí"
    }

    var vFrontMap by remember { mutableStateOf(mapOf<String, Boolean>()) }
    fun vFrontFor(id: String) = vFrontMap[id] ?: false
    fun setVFront(id: String, v: Boolean) { vFrontMap = vFrontMap + (id to v) }
    var vLens by remember { mutableStateOf<String?>(null) } // lente de ESTE teléfono; null = automática (mejor cámara)
    var vSecs by remember { mutableStateOf(8) }
    var vSel by remember { mutableStateOf(setOf(LOCAL)) }
    var vBusy by remember { mutableStateOf(false) }
    var vMsg by remember { mutableStateOf("") }
    var vLast by remember { mutableStateOf<Pair<String, android.net.Uri>?>(null) }
    var vOpenFilter by remember { mutableStateOf(0) }
    var vMaxShown by remember { mutableStateOf(60) }
    var vPicked by remember { mutableStateOf<Set<Uri>?>(null) }
    var vCutMine by remember { mutableStateOf(prefs.getLong("videoCutMine", 0L)) }
    var vCutRecv by remember { mutableStateOf(prefs.getLong("videoCutRecv", 0L)) }
    var vHidden by remember { mutableStateOf(prefs.getStringSet("videoHidden", emptySet())!!.toSet()) }
    fun saveVideoCuts() { prefs.edit().putLong("videoCutMine", vCutMine).putLong("videoCutRecv", vCutRecv).putStringSet("videoHidden", vHidden).apply() }
    fun shootVideo() {
        val targets = vSel.filter { it == LOCAL || others.any { d -> d.id == it } }
        if (targets.isEmpty()) { vMsg = "Elige al menos un equipo"; return }
        if (LOCAL in targets && !camOk) { perm.launch(Manifest.permission.CAMERA); return }
        val remote = targets.filter { it != LOCAL }
        val secs = vSecs
        vBusy = true; vMsg = if (remote.isNotEmpty()) "Pidiendo video a ${remote.size} equipo(s)…" else "Grabando $secs s…"
        remote.forEach { e.sendCmd(it, if (vFrontFor(it)) "video_front" else "video_back", secs.toString()) }
        if (remote.isNotEmpty()) vBusy = false
        if (LOCAL in targets) {
            val front = vFrontFor(LOCAL)
            app.syncro.svc.VideoShot.capture(ctx, front, secs, vLens) { file, err ->
                if (file == null) { vMsg = err; vBusy = false; return@capture }
                val name = app.syncro.svc.VideoShot.fileName(front)
                val u = app.syncro.svc.VideoShot.save(ctx, name, file)
                runCatching { file.delete() }
                vLast = if (u != null) name to u else null
                vMsg = if (u != null) "Video guardado en Películas/Syncro" else "No se pudo guardar el video"
                vBusy = false
            }
        }
    }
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

    // Visor: la cámara queda abierta mientras esta pantalla esté a la vista (la foto sale al instante, sin reabrirla).
    val wantView = LOCAL in sel && camOk
    DisposableEffect(tex, frontFor(LOCAL), quality, wantView, lens) {
        val t = tex
        if (t != null && wantView) {
            val r = PhotoRig(ctx, frontFor(LOCAL), quality, lens, view = t, onSize = { o, raw, rot -> vf = Triple(o, raw, rot) }, onError = { err -> msg = err })
            rig = r
            onDispose { r.close(); if (rig === r) rig = null }
        } else onDispose { }
    }
    LaunchedEffect(zoom, rig) { rig?.setZoom(zoom) }

    fun shootLocal() {
        busy = true
        val stamp = PhotoShot.stamp(); val n = count; val f = frontFor(LOCAL); val o = opts()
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
        PhotoShot.burst(ctx, f, n, o, { i, b -> sink(i, n, b) }, fail, lens)
    }

    fun shoot() {
        shotAt = System.currentTimeMillis()
        val targets = sel.filter { it == LOCAL || others.any { d -> d.id == it } }
        if (targets.isEmpty()) { msg = "Elige al menos un teléfono"; return }
        if (LOCAL in targets && !camOk) { perm.launch(Manifest.permission.CAMERA); return }
        val o = opts(); val n = count
        scope.launch {
            for (k in timer downTo 1) { msg = "Foto en $k…"; delay(1000) }
            msg = if (n > 1) "Tomando $n fotos…" else "Tomando foto…"
            val arg = "$n|${o.encode()}"
            targets.filter { it != LOCAL }.forEach { e.sendCmd(it, if (frontFor(it)) "photo_front" else "photo_back", arg) }
            if (LOCAL in targets) shootLocal()
        }
    }

    val histKey = "$tick/${st.photoPrev.size}/${st.transfers.size}/${st.transfers.firstOrNull()?.state}"
    val hist by produceState(emptyList<GPhoto>(), histKey) { value = withContext(Dispatchers.IO) { loadPhotoHistory(ctx, 400) } }
    val vHistKey = "$vLast/${st.transfers.size}/${st.transfers.firstOrNull()?.state}"
    val vHist by produceState(emptyList<GVideo>(), vHistKey) { value = withContext(Dispatchers.IO) { loadVideoHistory(ctx, 200) } }
    val vVis = vHist.filter { it.ts > (if (it.mine) vCutMine else vCutRecv) && it.uri.toString() !in vHidden }
    val vFiltered = vVis.filter { when (vOpenFilter) { 1 -> it.mine; 2 -> !it.mine; else -> true } }

    open?.let { p -> PhotoViewer(p, { open = null }, { tick++ }, { msg = it }) }

    val vis = hist.filter { it.ts > (if (it.mine) cutMine else cutRecv) && it.uri.toString() !in hidden }
    val filtered = vis.filter { when (filter) { 1 -> it.mine; 2 -> !it.mine; else -> true } }
    val recent = if (shotAt > 0) vis.filter { it.ts >= shotAt - 3000 }.take(10) else emptyList()

    if (confirm) {
        val cand = pickToClear(clearMode, vis)
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Limpiar historial") },
            text = {
                Column {
                    listOf(0 to "Todas las de la lista", 1 to "Solo las recibidas", 2 to "Solo las tomadas aquí", 3 to "Las de hace más de 7 días").forEach { (k, l) ->
                        Row(Modifier.fillMaxWidth().clickable { clearMode = k }, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            RadioButton(clearMode == k, { clearMode = k }); Text(l)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Se quitarán ${cand.size} fotos de esta lista. Las fotos NO se borran del teléfono: siguen en la Galería.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(enabled = cand.isNotEmpty(), onClick = {
                    confirm = false
                    val now = System.currentTimeMillis()
                    when (clearMode) {
                        0 -> { cutMine = now; cutRecv = now }
                        1 -> cutRecv = now
                        2 -> cutMine = now
                        else -> { cutMine = maxOf(cutMine, now - 7 * 86_400_000L); cutRecv = maxOf(cutRecv, now - 7 * 86_400_000L) }
                    }
                    if (clearMode == 0 || clearMode == 1) e.clearPhotoPrev()
                    if (clearMode == 0 || clearMode == 2) { last = null; thumb = null }
                    picked = null; saveCuts()
                    msg = "Lista limpia (${cand.size} fotos quitadas; siguen en la Galería)"
                }) { Text("Quitar ${cand.size}") }
            },
            dismissButton = { TextButton({ confirm = false }) { Text("Cancelar") } }
        )
    }

    ScreenColumn("Foto", "Cámara en vivo, ráfagas y fotos recibidas") {
        TabRow(selectedTabIndex = tab) {
            Tab(tab == 0, { tab = 0 }, text = { Text("Cámara") })
            Tab(tab == 1, { tab = 1 }, text = { Text("Video") })
            Tab(tab == 2, { if (tab == 2) tab = 2 else guardHist { tab = 2 } }, text = { Text("Historial (${vis.size})") })
        }
        Spacer(Modifier.height(10.dp))

        if (tab == 0) {
            // ---- Visor + disparador ----
            SCard {
                if (LOCAL in sel) {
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
                            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).aspectRatio(aspect).clip(RoundedCornerShape(14.dp))
                        )
                        Spacer(Modifier.height(10.dp))
                        SBtn(if (busy) "Tomando…" else if (count > 1) "Tomar $count fotos" else "Tomar foto", Modifier.fillMaxWidth(), icon = Icons.Outlined.PhotoCamera, primary = true) { if (!busy) shoot() }
                    } else {
                        Text("Para ver la cámara y tomar fotos aquí hace falta el permiso de cámara.", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(6.dp))
                        SBtn("Dar permiso de cámara", Modifier.fillMaxWidth(), icon = Icons.Outlined.PhotoCamera, primary = true) { perm.launch(Manifest.permission.CAMERA) }
                    }
                } else {
                    SBtn(if (count > 1) "Pedir $count fotos" else "Pedir foto", Modifier.fillMaxWidth(), icon = Icons.Outlined.PhotoCamera, primary = true) { shoot() }
                }
                if (msg.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Text(msg, style = MaterialTheme.typography.bodySmall) }
                if (st.photoPrev.isNotEmpty() || recent.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(if (st.photoPrev.isNotEmpty()) "Llegando ahora" else "Fotos de esta sesión", style = MaterialTheme.typography.titleSmall)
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
                        recent.forEach { p ->
                            Column(Modifier.width(150.dp)) {
                                UriThumb(p.uri, Modifier.size(150.dp).clickable { open = p })
                                Text(if (p.mine) "Tomada aquí" else "Recibida", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }

            // ---- Cámara y ajustes (plegable) ----
            SCard {
                OptRow("Con cuál teléfono") {
                    FilterChip(LOCAL in sel, { sel = if (LOCAL in sel) sel - LOCAL else sel + LOCAL }, { Text("Este teléfono") })
                    others.forEach { d -> FilterChip(d.id in sel, { sel = if (d.id in sel) sel - d.id else sel + d.id }, { Text(d.name) }) }
                }
                if (others.isEmpty()) Text("Otros teléfonos con Syncro conectados aparecerán aquí.", style = MaterialTheme.typography.bodySmall)
                val camTargets = listOf(LOCAL to "Este teléfono") + others.map { it.id to it.name }
                camTargets.filter { it.first in sel }.forEach { (id, name) ->
                    OptRow("Cámara — $name") {
                        FilterChip(!frontFor(id), { setFront(id, false) }, { Text("Trasera") }, leadingIcon = { Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(18.dp)) })
                        FilterChip(frontFor(id), { setFront(id, true) }, { Text("Frontal") }, leadingIcon = { Icon(Icons.Outlined.CameraFront, null, Modifier.size(18.dp)) })
                    }
                    if (id == LOCAL) {
                        val lensOpts = remember(frontFor(LOCAL)) { app.syncro.svc.CamLens.list(ctx, frontFor(LOCAL)) }
                        if (lensOpts.size > 1) OptRow("Lente (este teléfono)") {
                            FilterChip(lens == null, { lens = null }, { Text("Automática (mejor)") })
                            lensOpts.forEach { lo -> FilterChip(lens == lo.id, { lens = lo.id }, { Text(lo.label) }) }
                        }
                    }
                }
                OptRow("Flash") { listOf("off" to "Apagado", "auto" to "Auto", "on" to "Encendido").forEach { (k, l) -> FilterChip(flash == k, { flash = k }, { Text(l) }) } }
                OptRow("Temporizador") { listOf(0 to "Sin", 3 to "3 s", 10 to "10 s").forEach { (k, l) -> FilterChip(timer == k, { timer = k }, { Text(l) }) } }
                OptRow("Fotos seguidas") { listOf(1, 3, 5, 10).forEach { k -> FilterChip(count == k, { count = k }, { Text("$k") }) } }
                Row(Modifier.fillMaxWidth().clickable { adv = !adv }.padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Calidad, zoom y HDR", style = MaterialTheme.typography.titleSmall)
                        Text("${when (quality) { "rapida" -> "Rápida"; "maxima" -> "Máxima"; else -> "Alta" }} · ${zoom.toInt()}×${if (hdr) " · HDR" else ""}", style = MaterialTheme.typography.bodySmall)
                    }
                    Icon(if (adv) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
                }
                if (adv) {
                    Spacer(Modifier.height(8.dp))
                    OptRow("Calidad") { listOf("rapida" to "Rápida", "alta" to "Alta", "maxima" to "Máxima").forEach { (k, l) -> FilterChip(quality == k, { quality = k }, { Text(l) }) } }
                    Text(when (quality) { "rapida" -> "≈8 MP: se envía más rápido."; "maxima" -> "Resolución completa del sensor: pesa más y tarda más en enviarse."; else -> "≈16 MP: buena calidad y envío razonable." }, style = MaterialTheme.typography.bodySmall)
                    Text("Syncro usa la cámara directamente (Camera2), no el procesado de la app de cámara del fabricante: el resultado es nítido pero no busca imitar su estilo de color.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    val zr = rig?.zoomRange
                    OptRow("Zoom") { listOf(1f, 2f, 3f, 5f).filter { zr == null || it <= zr.endInclusive }.forEach { z -> FilterChip(zoom == z, { zoom = z }, { Text("${z.toInt()}×") }) } }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("HDR", style = MaterialTheme.typography.bodyMedium)
                            Text(if (rig?.hdrSupported == false) "Esta cámara no lo ofrece" else "Más detalle en luces y sombras (anula el flash)", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(hdr, { hdr = it })
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("Flash, temporizador, fotos seguidas, calidad, zoom y HDR se aplican a todos los equipos elegidos (si su cámara no soporta algo, lo ignora). La cámara frontal/trasera, y el lente si hay varios, se eligen por equipo, arriba (en equipos remotos siempre se usa su mejor cámara trasera o frontal).", style = MaterialTheme.typography.bodySmall)
            }

            // ---- Última foto de este teléfono ----
            last?.let { (name, jpg) ->
                SCard {
                    thumb?.let { Image(it, null, Modifier.fillMaxWidth().heightIn(max = 260.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Fit) }
                    val targets = st.devices.filter { it.online }
                    if (targets.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("Enviar esta foto a…", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            targets.forEach { d ->
                                SBtn(d.name, small = true, icon = Icons.AutoMirrored.Outlined.Send) {
                                    e.sendFileAsync(d.id, name, jpg.size.toLong(), false, "Fotos/$name", quiet = true) { java.io.ByteArrayInputStream(jpg) }
                                    msg = "Enviando a ${d.name}…"
                                }
                            }
                        }
                    }
                }
            }
        } else if (tab == 1) {
            // ---- Video: grabar o pedir, se envía al equipo que lo pide; nunca queda en el que graba ----
            SCard {
                Text("El equipo que graba no guarda el video: solo lo envía. Sin notificación ni sonido en él.", style = MaterialTheme.typography.bodySmall)
            }
            SCard {
                OptRow("Con cuál equipo") {
                    FilterChip(LOCAL in vSel, { vSel = if (LOCAL in vSel) vSel - LOCAL else vSel + LOCAL }, { Text("Este teléfono") })
                    others.forEach { d -> FilterChip(d.id in vSel, { vSel = if (d.id in vSel) vSel - d.id else vSel + d.id }, { Text(d.name) }) }
                }
                val vCamTargets = listOf(LOCAL to "Este teléfono") + others.map { it.id to it.name }
                vCamTargets.filter { it.first in vSel }.forEach { (id, name) ->
                    OptRow("Cámara — $name") {
                        FilterChip(!vFrontFor(id), { setVFront(id, false) }, { Text("Trasera") }, leadingIcon = { Icon(Icons.Outlined.Videocam, null, Modifier.size(18.dp)) })
                        FilterChip(vFrontFor(id), { setVFront(id, true) }, { Text("Frontal") }, leadingIcon = { Icon(Icons.Outlined.CameraFront, null, Modifier.size(18.dp)) })
                    }
                    if (id == LOCAL) {
                        val vLensOpts = remember(vFrontFor(LOCAL)) { app.syncro.svc.CamLens.list(ctx, vFrontFor(LOCAL)) }
                        if (vLensOpts.size > 1) OptRow("Lente (este teléfono)") {
                            FilterChip(vLens == null, { vLens = null }, { Text("Automática (mejor)") })
                            vLensOpts.forEach { lo -> FilterChip(vLens == lo.id, { vLens = lo.id }, { Text(lo.label) }) }
                        }
                    }
                }
                OptRow("Duración") { listOf(5, 8, 15, 30, 60, 120, 180).forEach { k -> FilterChip(vSecs == k, { vSecs = k }, { Text(if (k < 60) "${k}s" else "${k / 60}min") }) } }
                SBtn(if (vBusy) "Grabando…" else if (LOCAL in vSel) "Grabar video" else "Pedir video", Modifier.fillMaxWidth(), icon = Icons.Outlined.Videocam, primary = true) { if (!vBusy) shootVideo() }
                if (vMsg.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Text(vMsg, style = MaterialTheme.typography.bodySmall) }
            }
            vLast?.let { (name, uri) ->
                SCard {
                    Text("Último video: $name", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SBtn("Abrir", small = true, icon = Icons.Outlined.PlayArrow) {
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        }
                        SBtn("Compartir", small = true, icon = Icons.Outlined.Share) {
                            runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Compartir video").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        }
                    }
                }
            }
            if (others.any { true }) SCard {
                Text("Los videos pedidos a otro equipo llegan sin avisos a Descargas/Syncro/Videos. Ábrelos desde Archivos.", style = MaterialTheme.typography.bodySmall)
            }
            // ---- Historial de videos ----
            if (histLock && !histUnlocked) {
                SCard {
                    Icon(Icons.Outlined.Fingerprint, null, Modifier.size(32.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("El historial de videos está protegido con huella o PIN.", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    SBtn("Verificar", icon = Icons.Outlined.Fingerprint, primary = true) { guardHist {} }
                }
            } else {
                val vsm = vPicked
                SCard {
                    Text("${if (vsm == null) vFiltered.size else "${vsm.size} de ${vFiltered.size}"} videos", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    OptRow("Mostrar") { listOf(0 to "Todos", 1 to "Grabados aquí", 2 to "Recibidos").forEach { (k, l) -> FilterChip(vOpenFilter == k, { vOpenFilter = k; vMaxShown = 60 }, { Text(l) }) } }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SBtn(if (vsm == null) "Seleccionar" else "Cancelar", Modifier.weight(1f), small = true, icon = if (vsm == null) Icons.Outlined.CheckCircle else Icons.Outlined.Close) { vPicked = if (vsm == null) emptySet() else null }
                        if (vHidden.isNotEmpty() || vCutMine > 0 || vCutRecv > 0) SBtn("Volver a mostrar todos", Modifier.weight(1f), small = true) { vCutMine = 0; vCutRecv = 0; vHidden = emptySet(); saveVideoCuts() }
                    }
                    if (vsm != null) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SBtn("Todo", Modifier.weight(1f), small = true) { vPicked = vFiltered.map { it.uri }.toSet() }
                            SBtn("Compartir (${vsm.size})", Modifier.weight(1f), small = true, icon = Icons.Outlined.Share) {
                                if (vsm.isNotEmpty()) runCatching {
                                    val it0 = Intent(Intent.ACTION_SEND_MULTIPLE).setType("video/mp4").putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(vsm.toList()))
                                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    ctx.startActivity(Intent.createChooser(it0, "Compartir videos").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }
                            }
                            SBtn("Borrar (${vsm.size})", Modifier.weight(1f), small = true, icon = Icons.Outlined.Delete) {
                                if (vsm.isNotEmpty()) guardHist {
                                    val n = deleteVideos(ctx, vFiltered.filter { it.uri in vsm })
                                    vPicked = null; vMsg = "$n video(s) borrados del teléfono"
                                }
                            }
                        }
                    }
                }
                SCard {
                    if (vFiltered.isEmpty()) Text("No hay videos. Los que grabes aquí y los que lleguen de otros equipos aparecerán en esta lista.", style = MaterialTheme.typography.bodySmall)
                    else {
                        val vShown = vFiltered.take(vMaxShown)
                        FlowRow(maxItemsInEachRow = 3, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            vShown.forEach { v ->
                                VideoThumb(v, Modifier.weight(1f).aspectRatio(1f).combinedClickable(
                                    onClick = { if (vsm == null) openVideo(ctx, v) else vPicked = if (v.uri in vsm) vsm - v.uri else vsm + v.uri },
                                    onLongClick = { if (vsm == null) vPicked = setOf(v.uri) }
                                ), marked = vsm?.let { v.uri in it })
                            }
                            repeat((3 - vShown.size % 3) % 3) { Spacer(Modifier.weight(1f)) }
                        }
                        if (vFiltered.size > vMaxShown) {
                            Spacer(Modifier.height(8.dp))
                            SBtn("Ver más (${vFiltered.size - vMaxShown})", Modifier.fillMaxWidth(), small = true) { vMaxShown += 60 }
                        }
                    }
                }
            }
        } else if (histLock && !histUnlocked) {
            SCard {
                Icon(Icons.Outlined.Fingerprint, null, Modifier.size(32.dp))
                Spacer(Modifier.height(8.dp))
                Text("El Historial está protegido con huella o PIN.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                SBtn("Verificar", icon = Icons.Outlined.Fingerprint, primary = true) { guardHist {} }
            }
        } else {
            // ---- Historial ----
            val sm = picked
            SCard {
                OptRow("Mostrar") { listOf(0 to "Todas", 1 to "Tomadas aquí", 2 to "Recibidas").forEach { (k, l) -> FilterChip(filter == k, { filter = k; maxShown = 60 }, { Text(l) }) } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SBtn(if (sm == null) "Seleccionar" else "Cancelar", Modifier.weight(1f), small = true, icon = if (sm == null) Icons.Outlined.CheckCircle else Icons.Outlined.Close) { picked = if (sm == null) emptySet() else null }
                    SBtn("Limpiar historial", Modifier.weight(1f), small = true, icon = Icons.Outlined.DeleteSweep) { guardHist { clearMode = 0; confirm = true } }
                }
                if (cutMine > 0 || cutRecv > 0 || hidden.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    SBtn("Volver a mostrar todas", Modifier.fillMaxWidth(), small = true) { cutMine = 0; cutRecv = 0; hidden = emptySet(); saveCuts(); msg = "" }
                }
                if (sm != null) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SBtn("Todo", Modifier.weight(1f), small = true) { picked = filtered.map { it.uri }.toSet() }
                        SBtn("Compartir (${sm.size})", Modifier.weight(1f), small = true, icon = Icons.Outlined.Share) {
                            if (sm.isNotEmpty()) runCatching {
                                val it0 = Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/jpeg").putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(sm.toList()))
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                ctx.startActivity(Intent.createChooser(it0, "Compartir fotos").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }
SBtn("Quitar (${sm.size})", Modifier.weight(1f), small = true, icon = Icons.Outlined.Delete) {
                            if (sm.isNotEmpty()) guardHist { hidden = hidden + sm.map { it.toString() }; picked = null; saveCuts(); msg = "${sm.size} fotos quitadas de la lista (siguen en la Galería)" }
                        }
                    }
                }
                if (msg.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Text(msg, style = MaterialTheme.typography.bodySmall) }
            }
            SCard {
                Text(if (sm == null) "${filtered.size} fotos" else "${sm.size} de ${filtered.size} seleccionadas", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                if (filtered.isEmpty()) Text("No hay fotos. Las que tomes aquí y las que lleguen de otros teléfonos aparecerán en esta lista.", style = MaterialTheme.typography.bodySmall)
                else {
                    val shown = filtered.take(maxShown)
                    FlowRow(maxItemsInEachRow = 3, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        shown.forEach { p ->
                            UriThumb(p.uri, Modifier.weight(1f).aspectRatio(1f).combinedClickable(
                                onClick = { if (sm == null) open = p else picked = if (p.uri in sm) sm - p.uri else sm + p.uri },
                                onLongClick = { if (sm == null) picked = setOf(p.uri) }
                            ), marked = sm?.let { p.uri in it })
                        }
                        repeat((3 - shown.size % 3) % 3) { Spacer(Modifier.weight(1f)) }
                    }
                    if (filtered.size > maxShown) {
                        Spacer(Modifier.height(8.dp))
                        SBtn("Ver más (${filtered.size - maxShown})", Modifier.fillMaxWidth(), small = true) { maxShown += 60 }
                    }
                }
            }
        }
    }
}

private fun pickToClear(mode: Int, all: List<GPhoto>): List<GPhoto> = when (mode) {
    1 -> all.filter { !it.mine }
    2 -> all.filter { it.mine }
    3 -> all.filter { System.currentTimeMillis() - it.ts > 7 * 86_400_000L }
    else -> all
}

@Composable
private fun OptRow(label: String, content: @Composable RowScope.() -> Unit) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(4.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
    Spacer(Modifier.height(10.dp))
}
