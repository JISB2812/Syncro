package app.syncro.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.syncro.App
import app.syncro.core.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** Equipos con operaciones remotas (explorador, galería, salud) disponibles. */
@Composable
private fun rpcDevices(platform: String? = null): List<Device> {
    val st by App.engine.state.collectAsStateWithLifecycle()
    return st.devices.filter { it.online && it.canRpc && (platform == null || it.platform == platform) }
}

@Composable
private fun ErrBox(msg: String) { if (msg.isNotEmpty()) SCard { Text(msg, color = Color(0xFFF87171), style = MaterialTheme.typography.bodyMedium) } }

// ================= Explorador de archivos remoto =================

@Composable
fun ExplorerScreen() {
    val e = App.engine; val s = LocalSyn.current; val scope = rememberCoroutineScope()
    val devs = rpcDevices()
    var sel by remember { mutableStateOf<String?>(null) }
    var path by remember { mutableStateOf("") }
    var list by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var roots by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var act by remember { mutableStateOf<JSONObject?>(null) }
    var rename by remember { mutableStateOf<JSONObject?>(null) }
    var newDir by remember { mutableStateOf(false) }
    val d = devs.firstOrNull { it.id == sel } ?: devs.firstOrNull()
    fun join(a: String, b: String) = if (a.endsWith("/") || a.endsWith("\\")) a + b else a + (if (a.contains("\\") && !a.contains("/")) "\\" else "/") + b
    fun parent(p: String): String { val i = maxOf(p.lastIndexOf('/'), p.lastIndexOf('\\')); return if (i <= 2 && p.contains(":")) p.substring(0, i + 1).let { if (it.length <= 3) "" else it } else if (i <= 0) "" else p.substring(0, i) }
    fun go(p: String) {
        val dev = d ?: return
        path = p; busy = true; err = ""
        scope.launch {
            runCatching {
                if (p.isEmpty()) { val r = e.rpc(dev.id, "fs_roots"); val a = r.optJSONArray("roots") ?: JSONArray(); roots = List(a.length()) { a.getJSONObject(it).let { o -> o.getString("n") to o.getString("p") } }; list = emptyList() }
                else { val r = e.rpc(dev.id, "fs_list", json("path" to p)); val a = r.optJSONArray("list") ?: JSONArray(); list = List(a.length()) { a.getJSONObject(it) } }
            }.onFailure { err = it.message ?: "Error" }
            busy = false
        }
    }
    LaunchedEffect(d?.id) { if (d != null) go("") }
    ScreenColumn("Explorador", "Mira y trae archivos de otro equipo") {
        if (d == null) { SCard { EmptyText("Conecta un equipo con Syncro 2 para explorar sus archivos.") }; return@ScreenColumn }
        DevicePicker(devs, d.id) { if (sel != it) { sel = it; path = "" } }
        if (path.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
            SBtn("", icon = Icons.AutoMirrored.Outlined.ArrowBack, small = true) { go(parent(path)) }
            Text(path, style = MaterialTheme.typography.bodySmall, color = s.muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
            SBtn("Carpeta", icon = Icons.Outlined.CreateNewFolder, small = true) { newDir = true }
        }
        ErrBox(err)
        if (busy) EmptyText("Cargando…")
        if (path.isEmpty()) roots.forEach { (n, p) -> SCard(onClick = { go(p) }, pad = 12) { Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Folder, null, tint = s.accent); Spacer(Modifier.width(10.dp)); Text(n, modifier = Modifier.weight(1f)); Text(p, style = MaterialTheme.typography.bodySmall, maxLines = 1) } } }
        list.forEach { f ->
            val dir = f.optBoolean("d")
            Row(Modifier.fillMaxWidth().clip(s.shapeSm).background(s.surface).clickable { if (dir) go(join(path, f.getString("n"))) else act = f }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (dir) Icons.Outlined.Folder else Icons.AutoMirrored.Outlined.InsertDriveFile, null, tint = if (dir) s.accent else s.muted); Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) { Text(f.getString("n"), maxLines = 1, overflow = TextOverflow.Ellipsis); if (!dir) Text(fmtBytes(f.optLong("s")), style = MaterialTheme.typography.bodySmall) }
                if (dir) SBtn("", icon = Icons.Outlined.MoreVert, small = true) { act = f }
            }
        }
        if (!busy && path.isNotEmpty() && list.isEmpty() && err.isEmpty()) EmptyText("Carpeta vacía.")
    }
    act?.let { f ->
        val dir = f.optBoolean("d"); val full = join(path, f.getString("n"))
        AlertDialog(onDismissRequest = { act = null }, containerColor = s.surface, title = { Text(f.getString("n")) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!dir) SBtn("Traer a este teléfono", Modifier.fillMaxWidth(), Icons.Outlined.Download, primary = true) {
                    scope.launch { runCatching { e.rpc(d!!.id, "fs_get", json("path" to full)) }.onSuccess { e.toast("Recibiendo ${f.getString("n")}…") }.onFailure { e.toast(it.message ?: "Error") } }; act = null }
                SBtn("Renombrar", Modifier.fillMaxWidth(), Icons.Outlined.Edit) { rename = f; act = null }
                SBtn("Borrar", Modifier.fillMaxWidth(), Icons.Outlined.Delete) {
                    scope.launch { runCatching { e.rpc(d!!.id, "fs_del", json("path" to full)) }.onSuccess { go(path) }.onFailure { e.toast(it.message ?: "Error") } }; act = null }
            }
        }, confirmButton = {}, dismissButton = { SBtn("Cerrar") { act = null } })
    }
    rename?.let { f ->
        var n by remember { mutableStateOf(f.getString("n")) }
        AlertDialog(onDismissRequest = { rename = null }, containerColor = s.surface, title = { Text("Renombrar") }, text = { SField(n, { n = it }, "Nombre") },
            confirmButton = { SBtn("Guardar", primary = true) {
                scope.launch { runCatching { e.rpc(d!!.id, "fs_ren", json("path" to join(path, f.getString("n")), "name" to n)) }.onSuccess { go(path) }.onFailure { e.toast(it.message ?: "Error") } }; rename = null } },
            dismissButton = { SBtn("Cancelar") { rename = null } })
    }
    if (newDir) {
        var n by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { newDir = false }, containerColor = s.surface, title = { Text("Nueva carpeta") }, text = { SField(n, { n = it }, "Nombre") },
            confirmButton = { SBtn("Crear", primary = true) {
                scope.launch { runCatching { e.rpc(d!!.id, "fs_mkdir", json("path" to join(path, n))) }.onSuccess { go(path) }.onFailure { e.toast(it.message ?: "Error") } }; newDir = false } },
            dismissButton = { SBtn("Cancelar") { newDir = false } })
    }
}

// ================= Galería de otro teléfono / tablet =================

@Composable
fun GalleryScreen() {
    val e = App.engine; val s = LocalSyn.current; val scope = rememberCoroutineScope()
    val devs = rpcDevices("android")
    var sel by remember { mutableStateOf<String?>(null) }
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<JSONObject?>(null) }
    val d = devs.firstOrNull { it.id == sel } ?: devs.firstOrNull()
    fun load() { val dev = d ?: return; busy = true; err = ""; scope.launch {
        runCatching { e.rpc(dev.id, "gallery", json("n" to 60)) }.onSuccess { r -> val a = r.optJSONArray("items") ?: JSONArray(); items = List(a.length()) { a.getJSONObject(it) } }.onFailure { err = it.message ?: "Error"; items = emptyList() }
        busy = false } }
    LaunchedEffect(d?.id) { load() }
    ScreenColumn("Galería", "Fotos y videos recientes de otro teléfono o tablet") {
        if (d == null) { SCard { EmptyText("Conecta otro equipo Android con Syncro 2.") }; return@ScreenColumn }
        DevicePicker(devs, d.id) { sel = it }
        ErrBox(err)
        if (busy) EmptyText("Cargando…")
        items.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { g ->
                    val bmp = remember(g.optString("id")) { runCatching { Base64.decode(g.getString("th"), Base64.DEFAULT).let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap() }.getOrNull() }
                    Box(Modifier.weight(1f).aspectRatio(1f).clip(s.shapeSm).background(s.surface2).clickable { open = g }) {
                        bmp?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                        if (g.optBoolean("v")) Icon(Icons.Outlined.PlayCircle, null, tint = Color.White, modifier = Modifier.align(Alignment.Center).size(28.dp))
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    open?.let { g ->
        AlertDialog(onDismissRequest = { open = null }, containerColor = s.surface, title = { Text(g.optString("n"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = { Text("${fmtBytes(g.optLong("s"))} · ${ago(g.optLong("ts") / 1000)}") },
            confirmButton = { SBtn("Traer aquí", primary = true) {
                scope.launch { runCatching { e.rpc(d!!.id, "gallery_get", json("id" to g.getString("id"), "open" to true)) }.onSuccess { e.toast("Recibiendo…") }.onFailure { e.toast(it.message ?: "Error") } }; open = null } },
            dismissButton = { SBtn("Cerrar") { open = null } })
    }
}

// ================= Salud del equipo =================

@Composable
fun HealthScreen() {
    val e = App.engine; val s = LocalSyn.current
    val devs = rpcDevices()
    var sel by remember { mutableStateOf<String?>(null) }
    var h by remember { mutableStateOf<JSONObject?>(null) }
    var err by remember { mutableStateOf("") }
    val d = devs.firstOrNull { it.id == sel } ?: devs.firstOrNull()
    var kill by remember { mutableStateOf<JSONObject?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(d?.id) { h = null; while (d != null) { runCatching { e.rpc(d.id, "health") }.onSuccess { h = it; err = "" }.onFailure { err = it.message ?: "Error" }; delay(4000) } }
    ScreenColumn("Salud", "Uso en vivo del equipo elegido") {
        if (d == null) { SCard { EmptyText("Conecta un equipo con Syncro 2.") }; return@ScreenColumn }
        DevicePicker(devs, d.id) { sel = it; h = null }
        ErrBox(err)
        val x = h ?: run { EmptyText("Midiendo…"); return@ScreenColumn }
        val cpu = x.optInt("cpu", -1); val ram = x.optInt("ram")
        SCard { STitle(Icons.Outlined.Memory, "Procesador"); Text(if (cpu >= 0) "$cpu %" else "No disponible", style = MaterialTheme.typography.headlineSmall); if (cpu >= 0) SBar(cpu / 100f) }
        SCard { STitle(Icons.Outlined.Storage, "Memoria"); Text("$ram %", style = MaterialTheme.typography.headlineSmall); SBar(ram / 100f)
            Text("${fmtBytes(x.optLong("ramTotal") - x.optLong("ramFree"))} de ${fmtBytes(x.optLong("ramTotal"))}", style = MaterialTheme.typography.bodySmall) }
        SCard { STitle(Icons.Outlined.Thermostat, "Temperatura y encendido")
            val t = x.optInt("temp"); val up = x.optLong("uptime")
            Text((if (t > 0) "$t °C · " else "") + "encendido hace ${up / 3600} h ${up % 3600 / 60} min") }
        x.optJSONArray("disks")?.let { a -> SCard { STitle(Icons.Outlined.Save, "Discos")
            for (i in 0 until a.length()) { val o = a.getJSONObject(i); val tot = o.optLong("total").coerceAtLeast(1)
                Text("${o.optString("n")} · ${fmtBytes(o.optLong("free"))} libres de ${fmtBytes(tot)}", style = MaterialTheme.typography.bodyMedium); SBar(1f - o.optLong("free").toFloat() / tot); Spacer(Modifier.height(6.dp)) } } }
        x.optJSONArray("procs")?.takeIf { it.length() > 0 }?.let { a -> SCard { STitle(Icons.AutoMirrored.Outlined.ListAlt, "Procesos que más memoria usan")
            for (i in 0 until a.length()) { val p = a.getJSONObject(i)
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(p.optString("n"), maxLines = 1); Text("PID ${p.optInt("pid")} · ${fmtBytes(p.optLong("mem"))}", style = MaterialTheme.typography.bodySmall) }
                    SBtn("Cerrar", small = true) { kill = p } } } } }
    }
    kill?.let { p -> AlertDialog(onDismissRequest = { kill = null }, containerColor = s.surface, title = { Text("¿Cerrar ${p.optString("n")}?") }, text = { Text("Se perderá lo que no esté guardado en ese programa.") },
        confirmButton = { SBtn("Cerrar proceso", primary = true) { scope.launch { runCatching { e.rpc(d!!.id, "proc_kill", json("pid" to p.optInt("pid"))) }.onFailure { e.toast(it.message ?: "Error") } }; kill = null } },
        dismissButton = { SBtn("Cancelar") { kill = null } }) }
}

// ================= Actividad =================

@Composable
fun ActivityScreen() {
    val st by App.engine.state.collectAsStateWithLifecycle()
    ScreenColumn("Actividad", "Qué hicieron otros equipos en este teléfono") {
        if (st.controlling.isNotEmpty()) SCard { Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Visibility, null, tint = Color(0xFFF87171)); Spacer(Modifier.width(10.dp))
            Text("${st.controlling.joinToString(", ")} controla este teléfono", Modifier.weight(1f)); SBtn("Cortar", primary = true, small = true) { App.engine.panic() } } }
        if (st.activity.isEmpty()) SCard { EmptyText("Aún no hay actividad.") }
        st.activity.forEach { a ->
            SCard(pad = 12) { Row { Column(Modifier.weight(1f)) {
                Text(listOf(a.peer, a.kind).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.titleSmall)
                if (a.detail.isNotEmpty()) Text(a.detail, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                Text(ago(a.ts), style = MaterialTheme.typography.bodySmall) } }
        }
    }
}

// ================= Diagnóstico + respaldo =================

@Composable
fun DiagScreen() {
    val e = App.engine; val s = LocalSyn.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val devs = rpcDevices()
    var sel by remember { mutableStateOf<String?>(null) }
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var err by remember { mutableStateOf("") }
    val d = devs.firstOrNull { it.id == sel } ?: devs.firstOrNull()
    var passDlg by remember { mutableStateOf<String?>(null) }   // "export" | "import"
    var pendingUri by remember { mutableStateOf<Uri?>(null) }
    val mine = remember { mutableStateOf(emptyList<Triple<String, Boolean, String>>()) }
    LaunchedEffect(Unit) { while (true) { mine.value = localDiag(ctx); delay(2500) } }
    LaunchedEffect(d?.id) { items = emptyList(); val dev = d ?: return@LaunchedEffect; runCatching { e.rpc(dev.id, "diag") }.onSuccess { r -> val a = r.optJSONArray("items") ?: JSONArray(); items = List(a.length()) { a.getJSONObject(it) } }.onFailure { err = it.message ?: "Error" } }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        pendingUri = uri; passDlg = "export" }
    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri ?: return@rememberLauncherForActivityResult; pendingUri = uri; passDlg = "import" }
    var test by remember { mutableStateOf<List<Check>?>(null) }
    var testing by remember { mutableStateOf(false) }
    ScreenColumn("Diagnóstico", "Por qué algo no conecta y cómo arreglarlo") {
        SCard { STitle(Icons.AutoMirrored.Outlined.FactCheck, "Probar todo")
            Text("Prueba descargas, compartir, linterna, estado en vivo, widgets, carpeta sincronizada, TV y cada equipo. Si algo sale en rojo, comparte el informe.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SBtn(if (testing) "Probando…" else "Probar todo", icon = Icons.Outlined.PlayArrow, primary = true, small = true) {
                    if (!testing) { testing = true; scope.launch { test = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runSelfTest(ctx) }; testing = false } } }
                test?.let { t -> SBtn("Compartir informe", icon = Icons.Outlined.Share, small = true) { shareText(ctx, "Informe de Syncro", selfTestReport(t)) } }
            }
            test?.let { t -> Spacer(Modifier.height(6.dp)); Text("${t.count { it.second }} bien · ${t.count { !it.second }} con problemas", style = MaterialTheme.typography.labelMedium, color = s.accent)
                t.forEach { (k, ok, m) -> Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
                    Icon(if (ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline, null, tint = if (ok) s.accent else Color(0xFFF87171), modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                    Column { Text(k, style = MaterialTheme.typography.titleSmall); Text(m, style = MaterialTheme.typography.bodySmall) } } } }
        }
        SCard { STitle(Icons.Outlined.PhoneAndroid, "Este teléfono")
            mine.value.forEach { (k, ok, m) -> Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
                Icon(if (ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline, null, tint = if (ok) s.accent else Color(0xFFF87171), modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                Column { Text(k, style = MaterialTheme.typography.titleSmall); Text(m, style = MaterialTheme.typography.bodySmall) } } } }
        if (d != null) { DevicePicker(devs, d.id) { sel = it }
            SCard { STitle(Icons.Outlined.Devices, d.name)
                if (items.isEmpty() && err.isEmpty()) EmptyText("Revisando…")
                ErrBox(err)
                items.forEach { o -> val ok = o.optBoolean("ok"); Row(Modifier.padding(vertical = 4.dp)) {
                    Icon(if (ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline, null, tint = if (ok) s.accent else Color(0xFFF87171), modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                    Column { Text(o.optString("k"), style = MaterialTheme.typography.titleSmall); Text(o.optString("msg"), style = MaterialTheme.typography.bodySmall) } } } } }
        SCard { STitle(Icons.Outlined.WifiTethering, "Sin router (zona Wi‑Fi / Wi‑Fi Direct)")
            Text("Si no hay Wi‑Fi: activa la zona Wi‑Fi en un equipo y conecta el otro a ella; Syncro encuentra al PC en 192.168.43.1 / 192.168.49.1 / 172.20.10.1 por sí solo.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SBtn("Zona Wi‑Fi", icon = Icons.Outlined.WifiTethering, small = true, primary = true) { runCatching { ctx.startActivity(Intent("android.settings.TETHER_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { runCatching { ctx.startActivity(Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } }
                SBtn("Wi‑Fi", icon = Icons.Outlined.Wifi, small = true) { runCatching { ctx.startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } } }
        SCard { STitle(Icons.Outlined.Backup, "Respaldo cifrado")
            Text("Guarda tu identidad, vinculaciones y ajustes en un archivo protegido con contraseña. Al restaurar, reinicia Syncro.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SBtn("Exportar", icon = Icons.Outlined.Upload, small = true, primary = true) { saveLauncher.launch("syncro-respaldo.sybk") }
                SBtn("Restaurar", icon = Icons.Outlined.Download, small = true) { openLauncher.launch(arrayOf("*/*")) } } }
    }
    passDlg?.let { mode ->
        var p by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { passDlg = null }, containerColor = s.surface, title = { Text(if (mode == "export") "Contraseña del respaldo" else "Contraseña para restaurar") },
            text = { Column { SField(p, { p = it }, "Contraseña (mín. 6 caracteres)"); if (mode == "export") Text("No se puede recuperar si la olvidas.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) } },
            confirmButton = { SBtn(if (mode == "export") "Guardar" else "Restaurar", primary = true) {
                val uri = pendingUri; passDlg = null
                if (uri != null && p.length >= 6) scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        if (mode == "export") { ctx.contentResolver.openOutputStream(uri)!!.use { it.write(e.exportBackup(p)) }; e.toast("Respaldo guardado") }
                        else { val r = e.importBackup(ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }, p); e.toast(r ?: "Restaurado: reinicia Syncro") }
                    }.onFailure { e.toast(it.message ?: "Error") }
                } else e.toast("Contraseña demasiado corta") } },
            dismissButton = { SBtn("Cancelar") { passDlg = null } })
    }
}

private fun localDiag(ctx: android.content.Context): List<Triple<String, Boolean, String>> {
    val pm = ctx.getSystemService(android.os.PowerManager::class.java)
    val acc = app.syncro.svc.SyncroAccess.instance != null
    return listOf(
        Triple("Servicio Syncro", app.syncro.svc.SyncroService.running, "Mantiene la conexión en segundo plano."),
        Triple("Batería sin restricciones", pm.isIgnoringBatteryOptimizations(ctx.packageName), "Si Android limita la app, se desconecta con la pantalla apagada."),
        Triple("Accesibilidad", acc, if (acc) "Este teléfono se puede controlar." else "Actívala en Ajustes → Accesibilidad → Syncro."),
        Triple("Acceso a todos los archivos", app.syncro.svc.AndroidRpc.allFiles(), "Necesario para que otros equipos exploren este teléfono."),
        Triple("Equipos conectados", App.engine.state.value.devices.any { it.online }, "Al menos un equipo está en línea."),
    )
}

// ================= Permisos por equipo =================

val PERM_LABELS = listOf("control" to "Controlar este teléfono", "files" to "Enviarme archivos", "clip" to "Compartir portapapeles", "notif" to "Mostrar sus notificaciones", "browse" to "Explorar mis archivos y fotos", "health" to "Ver salud y diagnóstico")

@Composable
fun PermsDialog(d: Device, onClose: () -> Unit) {
    val s = LocalSyn.current
    val st by App.engine.state.collectAsStateWithLifecycle()
    val cur = st.devices.firstOrNull { it.id == d.id } ?: d
    AlertDialog(onDismissRequest = onClose, containerColor = s.surface, title = { Text("Permisos de ${d.name}") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PERM_LABELS.forEach { (k, l) -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(l, Modifier.weight(1f)); SSwitch(cur.perms[k] != false) { App.engine.setPerm(d.id, k, it) } } }
            Text("Lo que desactives se rechaza y queda en Actividad.", style = MaterialTheme.typography.bodySmall)
        } }, confirmButton = { SBtn("Listo", primary = true) { onClose() } })
}
