package app.syncro.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.syncro.App
import app.syncro.core.Device
import app.syncro.core.Transfer
import app.syncro.svc.SyncroAccess

// ---------- Utilidades de archivos ----------

fun queryMeta(ctx: Context, uri: Uri): Pair<String, Long> {
    var name = uri.lastPathSegment ?: "archivo"; var size = -1L
    runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) { c.getString(0)?.let { name = it }; if (!c.isNull(1)) size = c.getLong(1) }
        }
    }
    return name to size
}

fun sendUris(ctx: Context, pid: String, uris: List<Uri>, open: Boolean = false) {
    uris.forEach { u ->
        val (n, sz) = queryMeta(ctx, u)
        App.engine.sendFileAsync(pid, n, sz, open) { ctx.contentResolver.openInputStream(u) }
    }
}

/** Envía una carpeta completa (árbol SAF) conservando la estructura. */
fun sendTree(ctx: Context, pid: String, tree: Uri) {
    val cr = ctx.contentResolver
    fun walk(docId: String, prefix: String) {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        cr.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0); val name = c.getString(1); val mime = c.getString(2); val size = c.getLong(3)
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) walk(id, "$prefix$name/")
                else {
                    val u = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                    App.engine.sendFileAsync(pid, name, size, false, "$prefix$name") { cr.openInputStream(u) }
                }
            }
        }
    }
    Thread {
        val root = DocumentsContract.getTreeDocumentId(tree)
        val rootName = queryMeta(ctx, DocumentsContract.buildDocumentUriUsingTree(tree, root)).first
        walk(root, "$rootName/")
    }.start()
}

// ---------- Inicio con widgets personalizables ----------

@Composable
fun HomeScreen(go: (String) -> Unit) {
    val st by App.engine.state.collectAsStateWithLifecycle()
    val cfg by ThemeStore.cfg.collectAsStateWithLifecycle()
    val s = LocalSyn.current
    var edit by remember { mutableStateOf(false) }
    ScreenColumn(cfg.homeTitle.ifBlank { "Hola" }, "${st.devices.count { it.online }} de ${st.devices.size} equipos conectados", trailing = {
        SBtn(if (edit) "Listo" else "Editar", icon = Icons.Outlined.Dashboard, primary = edit, small = true) { edit = !edit }
    }) {
        if (st.devices.isEmpty() || SyncroAccess.instance == null) SetupBanner(st.devices.isEmpty(), go)
        // Actualización ofrecida por el PC: un toque y se instala sin internet.
        st.update?.takeIf { it.from.isNotEmpty() }?.let { u -> val ctx = androidx.compose.ui.platform.LocalContext.current
            SCard { Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.SystemUpdate, null, tint = s.accent); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) { Text("Syncro ${u.version} disponible", style = MaterialTheme.typography.titleMedium)
                    Text(st.updateProgress ?: "Desde ${u.fromName}, sin internet", style = MaterialTheme.typography.bodySmall, color = s.muted) }
                if (st.updateProgress == null) SBtn("Actualizar", primary = true, small = true) {
                    if (!app.syncro.svc.AppUpdater.canInstall(ctx)) { App.engine.toast("Permite a Syncro instalar actualizaciones y vuelve a tocar")
                        runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:${ctx.packageName}")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    } else app.syncro.svc.AppUpdater.install(ctx, u) }
            } } }
        val ws = if (edit) cfg.widgets else cfg.widgets.filter { it.on }
        // Disposición: tamaño 2 = fila completa, tamaño 1 = media fila.
        val rows = mutableListOf<List<WidgetCfg>>()
        var pend: WidgetCfg? = null
        ws.forEach { w ->
            if (w.size >= 2) { pend?.let { rows.add(listOf(it)); pend = null }; rows.add(listOf(w)) }
            else if (pend == null) pend = w else { rows.add(listOf(pend!!, w)); pend = null }
        }
        pend?.let { rows.add(listOf(it)) }
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(s.gap), modifier = Modifier.height(IntrinsicSize.Min)) {
                row.forEach { w ->
                    val wAccent = w.accent.takeIf { it.isNotEmpty() }?.let { runCatching { androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(it)) }.getOrNull() }
                    SCard(Modifier.weight(1f).fillMaxHeight(), accent = wAccent) {
                        if (edit) WidgetEditBar(w)
                        if (!edit || w.on) WidgetContent(w, go) else EmptyText("Oculto")
                    }
                }
                if (row.size == 1 && row[0].size < 2) Spacer(Modifier.weight(1f))
            }
        }
        if (edit) {
            Text("Ordena con las flechas, cambia el tamaño, activa u oculta cada widget y toca ⚙ para elegir equipo, TV o accesos. Saludo y más estilos en Personalizar.", style = MaterialTheme.typography.bodySmall)
            SBtn("Restablecer inicio", small = true, icon = Icons.Outlined.RestartAlt) { ThemeStore.update { it.copy(widgets = ThemeConfig.defaultWidgets()) } }
        }
    }
}

@Composable
fun WidgetEditBar(w: WidgetCfg) {
    val s = LocalSyn.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Text(WIDGET_NAMES[w.id] ?: w.id, style = MaterialTheme.typography.labelMedium, color = s.accent2, modifier = Modifier.weight(1f))
        var opts by remember { mutableStateOf(false) }
        if (w.id in WIDGET_OPTS) IconButton({ opts = true }, Modifier.size(30.dp)) { Icon(Icons.Outlined.Settings, "Opciones", tint = s.text) }
        if (opts) WidgetOptsDialog(w) { opts = false }
        IconButton({ moveWidget(w.id, -1) }, Modifier.size(30.dp)) { Icon(Icons.Outlined.ArrowUpward, null, tint = s.text) }
        IconButton({ moveWidget(w.id, 1) }, Modifier.size(30.dp)) { Icon(Icons.Outlined.ArrowDownward, null, tint = s.text) }
        IconButton({ ThemeStore.update { c -> c.copy(widgets = c.widgets.map { if (it.id == w.id) it.copy(size = if (it.size == 1) 2 else 1) else it }) } }, Modifier.size(30.dp)) {
            Icon(if (w.size == 1) Icons.Outlined.OpenInFull else Icons.Outlined.CloseFullscreen, null, tint = s.text)
        }
        IconButton({ ThemeStore.update { c -> c.copy(widgets = c.widgets.map { if (it.id == w.id) it.copy(on = !it.on) else it }) } }, Modifier.size(30.dp)) {
            Icon(if (w.on) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, null, tint = s.text)
        }
    }
}

fun moveWidget(id: String, d: Int) = ThemeStore.update { c ->
    val l = c.widgets.toMutableList(); val i = l.indexOfFirst { it.id == id }; val j = i + d
    if (i < 0 || j !in l.indices) c else { val t = l[i]; l[i] = l[j]; l[j] = t; c.copy(widgets = l) }
}

@Composable
fun SetupBanner(noDevices: Boolean, go: (String) -> Unit) {
    val s = LocalSyn.current
    SCard(onClick = { go(if (noDevices) "pair" else "settings") }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.AutoAwesome, null, tint = s.accent)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (noDevices) "Vincula tu primer equipo" else "Completa la configuración", style = MaterialTheme.typography.titleMedium)
                Text(if (noDevices) "Escanea el QR del programa de Windows." else "Activa accesibilidad y notificaciones para usar todas las funciones.",
                    style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.Outlined.ChevronRight, null, tint = s.muted)
        }
    }
}

@Composable
fun WidgetContent(w: WidgetCfg, go: (String) -> Unit) {
    val id = w.id
    val st by App.engine.state.collectAsStateWithLifecycle()
    val s = LocalSyn.current
    val ctx = LocalContext.current
    if (HomeExtras.has(id)) { HomeExtras.Content(w, go); return }
    when (id) {
        "devices" -> {
            STitle(Icons.Outlined.Devices, "Mis equipos")
            if (st.devices.isEmpty()) EmptyText("Aún no hay equipos vinculados.")
            st.devices.forEach { DeviceRow(it) { go("devices") } }
        }
        "pcactions" -> PcActions(go, w.opt)
        "send" -> {
            STitle(Icons.Outlined.Upload, "Envío rápido")
            var target by remember { mutableStateOf<String?>(null) }
            val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> target?.let { sendUris(ctx, it, uris) } }
            val on = st.devices.filter { it.online }
            if (on.isEmpty()) EmptyText("Conecta un equipo") else {
                target = target ?: (on.firstOrNull { it.id == w.opt } ?: on.first()).id
                Text("A: ${on.firstOrNull { it.id == target }?.name ?: ""}", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                SBtn("Elegir archivos", Modifier.fillMaxWidth(), Icons.Outlined.AttachFile, primary = true) { pick.launch(arrayOf("*/*")) }
                if (on.size > 1) { Spacer(Modifier.height(6.dp)); SBtn("Cambiar equipo", Modifier.fillMaxWidth(), small = true) {
                    target = on[(on.indexOfFirst { it.id == target } + 1) % on.size].id } }
            }
        }
        "clipboard" -> {
            STitle(Icons.Outlined.ContentPaste, "Portapapeles")
            val c = st.clip.firstOrNull()
            if (c == null) EmptyText("Copia algo en cualquier equipo.") else {
                Text(c.text, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                Text("${c.from} · ${ago(c.ts)}", style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(8.dp))
            SBtn("Historial", small = true) { go("clip") }
        }
        "continuity" -> {
            STitle(Icons.Outlined.Sync, "Continuidad")
            val h = st.handoffs.firstOrNull()
            if (h == null) EmptyText("Comparte un enlace con Syncro para seguir en otro equipo.") else {
                Text(h.title.ifBlank { h.url }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${h.from} · ${ago(h.ts)}", style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(8.dp)); SBtn("Abrir continuidad", small = true) { go("cont") }
        }
        "notifs" -> {
            STitle(Icons.Outlined.Notifications, "Notificaciones")
            if (st.notifs.isEmpty()) EmptyText("Sin notificaciones de otros equipos.")
            st.notifs.take(3).forEach { n -> Text("${n.app}: ${n.title}", maxLines = 1, overflow = TextOverflow.Ellipsis); Text(n.text, maxLines = 1, style = MaterialTheme.typography.bodySmall, overflow = TextOverflow.Ellipsis) }
        }
        "transfers" -> {
            STitle(Icons.Outlined.SwapVert, "Transferencias")
            if (st.transfers.isEmpty()) EmptyText("Nada por ahora.")
            st.transfers.take(3).forEach { TransferRow(it) }
        }
        "remote" -> {
            STitle(Icons.Outlined.Public, "Conexión remota")
            val me = App.I.plat.status()
            val ts = me.ts.isNotEmpty()
            Row(verticalAlignment = Alignment.CenterVertically) { Dot(ts); Spacer(Modifier.width(8.dp)); Text(if (ts) "Tailscale activo" else "Tailscale apagado") }
            if (ts) Text(me.ts, style = MaterialTheme.typography.bodySmall)
            else Text("Fuera de casa necesitas Tailscale activo.", style = MaterialTheme.typography.bodySmall)
        }
        "me" -> {
            STitle(Icons.Outlined.PhoneAndroid, "Este equipo")
            val me = remember(st.devices) { App.I.plat.status() }
            Text("Batería ${me.bat}%${if (me.chg) " · cargando" else ""}", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(6.dp)); SBar(1f - me.stFree.toFloat() / me.stTotal.coerceAtLeast(1))
            Text("${fmtBytes(me.stFree)} libres", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun TransferRow(t: Transfer) {
    val s = LocalSyn.current
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).then(if (t.incoming && t.state == "ok" && t.uri.isNotEmpty()) Modifier.clickable {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(t.uri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
    } else Modifier)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (t.incoming) Icons.Outlined.Download else Icons.Outlined.Upload, null, tint = s.accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(t.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (t.verified) Icon(Icons.Outlined.VerifiedUser, "Verificado", tint = androidx.compose.ui.graphics.Color(0xFF34D399), modifier = Modifier.size(16.dp).padding(end = 2.dp))
            Text(when (t.state) { "ok" -> "Listo"; "error" -> "Error"; "cancel" -> "Cancelado"; else -> "${if (t.size > 0) t.done * 100 / t.size else 0}%" },
                style = MaterialTheme.typography.bodySmall)
            if (!t.incoming && (t.state == "error" || t.state == "cancel")) Text("Reintentar", color = s.accent, style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.clickable { App.engine.retryTransfer(t.id) }.padding(horizontal = 8.dp, vertical = 4.dp))
            if (t.state == "run") IconButton({ App.engine.cancelTransfer(t.id) }, Modifier.size(28.dp)) { Icon(Icons.Outlined.Close, "Cancelar", tint = s.muted, modifier = Modifier.size(16.dp)) }
        }
        Spacer(Modifier.height(4.dp))
        SBar(if (t.state == "ok") 1f else if (t.size > 0) t.done.toFloat() / t.size else 0f)
        val extra = if (t.state == "run" && t.speed > 0) {
            val eta = if (t.size > t.done) (t.size - t.done + t.speed - 1) / t.speed else 0
            " · ${fmtBytes(t.speed)}/s · quedan ${if (eta >= 60) "${eta / 60} min" else if (eta <= 1) "1 s" else "$eta s"}"
        } else if (t.verified) " · integridad verificada" else ""
        Text("${if (t.incoming) "De" else "A"} ${t.peer} · ${fmtBytes(t.size)}$extra", style = MaterialTheme.typography.bodySmall)
    }
}

/** Acciones rápidas sobre el PC: energía, volumen, multimedia y “buscar”. */
@Composable
fun PcActions(go: (String) -> Unit = {}, prefer: String = "") {
    val st by App.engine.state.collectAsStateWithLifecycle()
    val s = LocalSyn.current
    val e = App.engine
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val pcs = st.devices.filter { it.platform == "windows" }
    var sel by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Pair<String, String>?>(null) }
    STitle(Icons.Outlined.Computer, "Acciones del PC")
    if (pcs.isEmpty()) { EmptyText("Vincula tu PC para controlarlo desde aquí."); return }
    val pc = pcs.firstOrNull { it.id == sel } ?: pcs.firstOrNull { it.id == prefer } ?: pcs.first()
    if (pcs.size > 1) { DevicePicker(pcs, pc.id) { sel = it }; Spacer(Modifier.height(8.dp)) }
    if (!pc.online) {
        Text("${pc.name} está desconectado.", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        if (pc.canWake) SBtn("Encender PC", icon = Icons.Outlined.PowerSettingsNew, primary = true) {
            e.wake(pc.id); e.toast("Señal de encendido enviada (Wake-on-LAN)")
        } else Text("Para encenderlo a distancia, conéctalo una vez con esta versión.", style = MaterialTheme.typography.bodySmall)
        return
    }
    fun cmd(c: String) { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); e.sendCmd(pc.id, c) }
    val rows = listOf(
        listOf(Triple("lock", "Bloquear", Icons.Outlined.Lock), Triple("sleep", "Suspender", Icons.Outlined.Bedtime), Triple("monitor_off", "Pantalla", Icons.Outlined.DesktopAccessDisabled), Triple("ring", "Sonar", Icons.Outlined.NotificationsActive)),
        listOf(Triple("vol_down", "Vol −", Icons.AutoMirrored.Outlined.VolumeDown), Triple("mute", "Silencio", Icons.AutoMirrored.Outlined.VolumeOff), Triple("vol_up", "Vol +", Icons.AutoMirrored.Outlined.VolumeUp), Triple("play", "Pausa", Icons.Outlined.PlayArrow)),
    ) // Anterior/Siguiente/Reiniciar/Apagar están en «Todas las funciones del PC»
    rows.forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            row.forEach { (c, label, ic) ->
                Column(Modifier.weight(1f).clip(s.shapeSm).background(s.surface2).clickable {
                    if (c == "shutdown" || c == "restart") confirm = c to label else cmd(c)
                }.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(ic, label, tint = if (c == "shutdown") androidx.compose.ui.graphics.Color(0xFFF87171) else s.accent, modifier = Modifier.size(22.dp))
                    Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
    }
    SBtn("Todas las funciones del PC", Modifier.fillMaxWidth(), Icons.Outlined.Widgets) { go("ctl:${pc.id}") }
    // Lo que suena en tus otros equipos Android
    st.devices.filter { it.platform == "android" && it.online }.forEach { dd -> st.media[dd.id]?.let { m -> Spacer(Modifier.height(10.dp)); NowPlaying(m) { c -> e.sendCmd(dd.id, c) } } }
    confirm?.let { (c, label) ->
        AlertDialog(onDismissRequest = { confirm = null }, containerColor = s.surface, title = { Text("¿$label ${pc.name}?") },
            text = { Text("Se hará en 10 segundos. Puedes cancelarlo desde aquí.") },
            confirmButton = { SBtn(label, primary = true) { cmd(c); confirm = null; e.toast("$label en 10 s") } },
            dismissButton = { SBtn("Cancelar") { confirm = null; cmd("cancel_shutdown") } })
    }
}

// ---------- Equipos ----------

@Composable
fun DevicesScreen(go: (String) -> Unit) {
    val st by App.engine.state.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var confirm by remember { mutableStateOf<Device?>(null) }
    var perms by remember { mutableStateOf<Device?>(null) }
    ScreenColumn("Equipos", "Estado, batería, almacenamiento y conexión") {
        if (st.devices.isEmpty()) SCard { EmptyText("Sin equipos vinculados."); SBtn("Vincular", primary = true) { go("pair") } }
        TvShortcuts(go)
        st.devices.forEach { d ->
            var pickFor by remember { mutableStateOf(false) }
            val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { sendUris(ctx, d.id, it) }
            SCard {
                DeviceRow(d)
                if (d.addrs.isNotEmpty()) Text(d.addrs.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState())) {
                    if (d.online && d.canCmd) SBtn("Funciones", icon = Icons.Outlined.Widgets, small = true, primary = true) { go("ctl:${d.id}") }
                    if (d.online && d.canScreen) SBtn("Ver pantalla", icon = Icons.AutoMirrored.Outlined.ScreenShare, small = true) { go("view:${d.id}") }
                    if (d.online) SBtn("Enviar", icon = Icons.Outlined.Upload, small = true) { pick.launch(arrayOf("*/*")) }
                    if (d.online && d.canCmd) SBtn("Hacer sonar", icon = Icons.Outlined.NotificationsActive, small = true) { App.engine.sendCmd(d.id, "ring"); App.engine.toast("Sonando en ${d.name}") }
                    if (!d.online && d.canWake) SBtn("Encender", icon = Icons.Outlined.PowerSettingsNew, small = true, primary = true) { App.engine.wake(d.id); App.engine.toast("Señal de encendido enviada") }
                    SBtn("Permisos", icon = Icons.Outlined.AdminPanelSettings, small = true) { perms = d }
                    SBtn("Desvincular", small = true) { confirm = d }
                }
                if (d.ver.isNotEmpty()) Text("Syncro ${d.ver}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                if (pickFor) pickFor = false
            }
        }
    }
    perms?.let { d -> PermsDialog(d) { perms = null } }
    confirm?.let { d ->
        AlertDialog(onDismissRequest = { confirm = null }, containerColor = LocalSyn.current.surface,
            title = { Text("¿Desvincular ${d.name}?") }, text = { Text("Tendrás que volver a vincularlo para usarlo con Syncro.") },
            confirmButton = { SBtn("Desvincular", primary = true) { App.engine.unpair(d.id); confirm = null } },
            dismissButton = { SBtn("Cancelar") { confirm = null } })
    }
}

// ---------- Archivos ----------

@Composable
fun FilesScreen() {
    val st by App.engine.state.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var target by remember { mutableStateOf<String?>(null) }
    val on = st.devices.filter { it.online }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { u -> target?.let { sendUris(ctx, it, u) } }
    val pickOpen = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) target?.let { sendUris(ctx, it, listOf(u), true) } }
    val tree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u -> if (u != null) target?.let { sendTree(ctx, it, u) } }
    // Escáner simple: fotografía el documento y lo envía como JPG al equipo elegido.
    var scanUri by remember { mutableStateOf<Uri?>(null) }
    val scan = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = scanUri; val t = target
        if (ok && u != null && t != null) App.engine.sendFileAsync(t, "Escaneo_${java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())}.jpg", 0, true) { ctx.contentResolver.openInputStream(u) }
    }
    ScreenColumn("Archivos", "Envía fotos, videos, documentos y carpetas sin cables ni nube") {
        SCard {
            STitle(Icons.Outlined.Devices, "Destino")
            DevicePicker(on, target) { target = it }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SBtn("Archivos", Modifier.weight(1f), Icons.Outlined.AttachFile, primary = true) { if (target != null) pick.launch(arrayOf("*/*")) }
                SBtn("Carpeta", Modifier.weight(1f), Icons.Outlined.Folder) { if (target != null) tree.launch(null) }
            }
            Spacer(Modifier.height(8.dp))
            SBtn("Enviar y abrir allí", Modifier.fillMaxWidth(), Icons.AutoMirrored.Outlined.OpenInNew) { if (target != null) pickOpen.launch(arrayOf("*/*")) }
            Spacer(Modifier.height(8.dp))
            SBtn("Escanear documento y enviarlo", Modifier.fillMaxWidth(), Icons.Outlined.DocumentScanner) {
                if (target == null) return@SBtn
                val f = java.io.File(ctx.cacheDir, "scan").apply { mkdirs() }.let { java.io.File(it, "doc_${System.currentTimeMillis()}.jpg") }
                val u = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f); scanUri = u; scan.launch(u)
            }
            Spacer(Modifier.height(8.dp))
            Text("También puedes usar Compartir → Syncro desde cualquier app. Lo recibido se guarda en Descargas/Syncro.", style = MaterialTheme.typography.bodySmall)
        }
        SCard {
            STitle(Icons.Outlined.SwapVert, "Historial") { SBtn("Limpiar", small = true) { App.engine.clearHistory("transfers") } }
            if (st.transfers.isEmpty()) EmptyText("Sin transferencias.")
            st.transfers.forEach { TransferRow(it) }
        }
    }
}

// ---------- Portapapeles ----------

@Composable
fun ClipScreen() {
    val st by App.engine.state.collectAsStateWithLifecycle()
    val e = App.engine
    var txt by remember { mutableStateOf("") }
    val ctx = LocalContext.current
    ScreenColumn("Portapapeles", "Copia en un equipo y pega en otro") {
        SCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Sincronización automática", style = MaterialTheme.typography.titleMedium)
                    Text(if (SyncroAccess.instance != null) "Detecta cuándo copias y lo envía al instante." else "Activa el servicio de accesibilidad para que sea automático.", style = MaterialTheme.typography.bodySmall)
                }
                var on by remember { mutableStateOf(e.settings.clipSync) }
                SSwitch(on) { on = it; e.updateSettings { clipSync = it } }
            }
        }
        SCard {
            SField(txt, { txt = it }, "Escribe o pega texto para enviarlo", Modifier.fillMaxWidth(), singleLine = false, minLines = 2)
            Spacer(Modifier.height(8.dp))
            SBtn("Enviar texto", Modifier.fillMaxWidth(), Icons.AutoMirrored.Outlined.Send, primary = true) { if (txt.isNotBlank()) { e.localClip(txt); txt = "" } }
            Spacer(Modifier.height(8.dp))
            SBtn("Enviar lo que copié", Modifier.fillMaxWidth(), Icons.Outlined.ContentPaste) { app.syncro.svc.ClipReadActivity.launch(ctx, true) }
        }
        if (st.x.pins.isNotEmpty()) SCard {
            STitle(Icons.Outlined.PushPin, "Fijados")
            st.x.pins.forEach { p ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(p, Modifier.weight(1f).clickable { e.copyFromHistory(p); e.toast("Copiado") }, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    SBtn("Quitar", small = true) { e.extUpdate { x -> x.copy(pins = x.pins - p) } }
                }
            }
        }
        SCard {
            STitle(Icons.Outlined.History, "Historial") { SBtn("Limpiar", small = true) { e.clearHistory("clip") } }
            if (st.clip.isEmpty()) EmptyText("Vacío.")
            st.clip.forEach { c ->
                Column(Modifier.fillMaxWidth().clickable {
                    if (c.image != null) { app.syncro.svc.ClipUtil.setImage(ctx, c.image, c.mime) } else e.copyFromHistory(c.text)
                    e.toast("Copiado")
                }.padding(vertical = 8.dp)) {
                    if (c.image != null) {
                        val bmp = remember(c.image) { android.graphics.BitmapFactory.decodeByteArray(c.image, 0, c.image.size)?.asImageBitmap() }
                        if (bmp != null) Image(bmp, "Imagen", modifier = Modifier.heightIn(max = 160.dp).clip(LocalSyn.current.shapeSm))
                    } else Text(c.text, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${c.from} · ${ago(c.ts)} · toca para copiar", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        if (c.image == null && c.text !in st.x.pins) Text("Fijar", color = LocalSyn.current.accent, style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.clickable { e.extUpdate { x -> x.copy(pins = (listOf(c.text) + x.pins).take(10)) } }.padding(6.dp))
                    }
                }
                HorizontalDivider(color = LocalSyn.current.line)
            }
        }
    }
}

// ---------- Continuidad ----------

@Composable
fun ContinuityScreen() {
    val st by App.engine.state.collectAsStateWithLifecycle()
    val e = App.engine
    val ctx = LocalContext.current
    var url by remember { mutableStateOf("") }
    var pos by remember { mutableStateOf("") }
    var target by remember { mutableStateOf<String?>(null) }
    val on = st.devices.filter { it.online }
    val pickOpen = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) target?.let { sendUris(ctx, it, listOf(u), true) } }
    ScreenColumn("Continuidad", "Empieza aquí, sigue en otra pantalla") {
        SCard {
            STitle(Icons.Outlined.Link, "Abrir en otro equipo")
            SField(url, { url = it }, "https://… artículo, video o documento", Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            SField(pos, { pos = it }, "Minuto del video (mm:ss, opcional)", Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            DevicePicker(on, target) { target = it }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SBtn("Continuar allí", primary = true, icon = Icons.AutoMirrored.Outlined.Send) {
                    val p = pos.split(":").mapNotNull { it.trim().toLongOrNull() }.let { if (it.size >= 2) it[0] * 60 + it[1] else (it.firstOrNull() ?: 0) * 60 }
                    val u = url.trim().let { if (it.startsWith("http")) it else "https://$it" }
                    if (url.isNotBlank() && target != null) { if (e.sendOpen(target!!, u, "", p)) e.toast("Abriendo en el otro equipo") }
                }
                SBtn("Documento", icon = Icons.Outlined.Description) { if (target != null) pickOpen.launch(arrayOf("*/*")) }
            }
            Spacer(Modifier.height(8.dp))
            Text("Atajo: en el navegador o YouTube toca Compartir → Syncro → Continuar en…", style = MaterialTheme.typography.bodySmall)
        }
        SCard {
            STitle(Icons.Outlined.Inbox, "Recibido de otros equipos") { SBtn("Limpiar", small = true) { e.clearHistory("handoffs") } }
            if (st.handoffs.isEmpty()) EmptyText("Aún no hay tareas recibidas.")
            st.handoffs.forEach { h ->
                Column(Modifier.fillMaxWidth().clickable {
                    val u = if (h.localUri.isNotEmpty()) h.localUri else h.url
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                }.padding(vertical = 8.dp)) {
                    Text(h.title.ifBlank { h.url }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${h.from} · ${ago(h.ts)}${if (h.pos > 0) " · ${h.pos / 60}:${"%02d".format(h.pos % 60)}" else ""}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

// ---------- Notificaciones ----------

@Composable
fun NotifsScreen() {
    val st by App.engine.state.collectAsStateWithLifecycle()
    val e = App.engine
    ScreenColumn("Notificaciones", "De todos tus equipos en un solo lugar", trailing = { SBtn("Limpiar", small = true) { e.clearHistory("notifs") } }) {
        SCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Enviar mis notificaciones", style = MaterialTheme.typography.titleMedium)
                    Text("Tus otros equipos (p. ej. el PC) las mostrarán.", style = MaterialTheme.typography.bodySmall)
                }
                var on by remember { mutableStateOf(e.settings.notifSync) }
                SSwitch(on) { on = it; e.updateSettings { notifSync = it } }
            }
        }
        if (st.notifs.isEmpty()) SCard { EmptyText("Aquí verás las notificaciones que lleguen desde tus otros equipos Android.") }
        // Filtros por equipo y por app
        var fDev by rememberSaveable { mutableStateOf("") }
        var fApp by rememberSaveable { mutableStateOf("") }
        val fromList = st.notifs.map { it.from }.distinct()
        val appList = st.notifs.map { it.app }.distinct().take(12)
        if (fromList.size > 1 || appList.size > 1) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(fDev.isEmpty() && fApp.isEmpty(), { fDev = ""; fApp = "" }, { Text("Todas (${st.notifs.size})") })
                if (fromList.size > 1) fromList.forEach { f -> FilterChip(fDev == f, { fDev = if (fDev == f) "" else f }, { Text(f) }) }
                appList.forEach { a -> FilterChip(fApp == a, { fApp = if (fApp == a) "" else a }, { Text(a) }) }
            }
        }
        st.notifs.filter { (fDev.isEmpty() || it.from == fDev) && (fApp.isEmpty() || it.app == fApp) }.forEach { n ->
            SCard {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(n.title.ifBlank { n.app }, style = MaterialTheme.typography.titleMedium)
                        if (n.text.isNotBlank()) Text(n.text, style = MaterialTheme.typography.bodyMedium)
                        Text("${n.app} · ${n.from} · ${ago(n.ts)}", style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton({ e.notifDismiss(n) }, Modifier.size(30.dp)) { Icon(Icons.Outlined.Close, "Descartar", tint = LocalSyn.current.muted) }
                }
                var reply by remember(n.key) { mutableStateOf("") }
                val replyAct = n.actions.firstOrNull { it.reply }
                if (replyAct != null) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SField(reply, { reply = it }, "Responder…", Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        SBtn("Enviar", small = true, primary = true) { if (reply.isNotBlank()) { e.notifAct(n, replyAct.i, reply); reply = ""; e.toast("Respuesta enviada") } }
                    }
                }
                val other = n.actions.filter { !it.reply }
                if (other.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { other.forEach { a -> SBtn(a.title, small = true) { e.notifAct(n, a.i) } } }
                }
            }
        }
    }
}
