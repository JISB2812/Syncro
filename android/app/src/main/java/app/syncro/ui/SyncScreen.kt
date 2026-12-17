package app.syncro.ui

import android.content.Context
import android.os.Environment
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.syncro.App
import app.syncro.core.SyncPrefs
import kotlinx.coroutines.delay
import java.io.File

/** Carpeta por defecto: Documentos/Syncro Sincronizada si hay «Acceso a todos los archivos»; si no, la carpeta privada de la app. */
fun syncFolder(ctx: Context, path: String): File = when {
    path.isNotBlank() -> File(path)
    app.syncro.svc.AndroidRpc.allFiles() -> File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "Syncro Sincronizada")
    else -> File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "Sincronizada")
}

@Composable
fun SyncScreen() {
    val e = App.engine; val s = LocalSyn.current; val ctx = LocalContext.current
    val st by e.state.collectAsStateWithLifecycle()
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(2000); tick++ } }
    val (on0, path0) = remember(tick) { SyncPrefs.load(ctx.filesDir) }
    val fs = remember(tick, st) { e.fsync }
    val folder = remember(path0, tick) { syncFolder(ctx, path0) }
    val fmt = remember { java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.getDefault()) }
    fun apply(on: Boolean) { SyncPrefs.save(ctx.filesDir, on, path0); e.syncConfigure(if (on) syncFolder(ctx, path0) else null); tick++ }
    ScreenColumn("Carpeta sincronizada", "Lo que pongas aquí aparece en el PC, y al revés") {
        SCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (on0) "Activada" else "Desactivada", style = MaterialTheme.typography.titleMedium)
                    Text(folder.absolutePath, style = MaterialTheme.typography.bodySmall, color = s.muted)
                }
                SSwitch(on0) { apply(it) }
            }
            if (!app.syncro.svc.AndroidRpc.allFiles()) { Spacer(Modifier.height(6.dp))
                Text("Sin «Acceso a todos los archivos» se usa la carpeta privada de Syncro (no se ve fácil desde otras apps). Concédelo en Ajustes → Configuración inicial y vuelve a activar.", style = MaterialTheme.typography.bodySmall) }
            if (fs != null) {
                Spacer(Modifier.height(8.dp))
                Text(app.syncro.core.plural(fs.files(), "archivo") + (if (fs.pending() > 0) " · ${fs.pending()} en camino" else "") +
                    " · última recepción: " + (if (fs.last > 0) fmt.format(java.util.Date(fs.last * 1000)) else "—") + if (fs.err.isNotEmpty()) " · ${fs.err}" else "",
                    style = MaterialTheme.typography.bodySmall, color = s.accent)
                Spacer(Modifier.height(8.dp))
                SBtn("Sincronizar ahora", icon = Icons.Outlined.Sync, small = true, primary = true) { Thread { e.syncRound(true) }.start(); e.toast("Sincronizando…") }
            }
            Spacer(Modifier.height(6.dp))
            Text("Gana la versión más reciente. Lo reemplazado o borrado se guarda 30 días en «.syncro/anteriores» dentro de la carpeta. En el PC actívala en «Carpeta sincronizada».", style = MaterialTheme.typography.bodySmall)
        }
        val peers = st.devices.filter { it.caps.optBoolean("sync") }
        SCard { STitle(Icons.Outlined.Devices, "Equipos")
            if (peers.isEmpty()) EmptyText("Ningún equipo con Syncro 2.7 o superior conectado.")
            peers.forEach { d -> Row(Modifier.padding(vertical = 4.dp)) { Text(d.name, Modifier.weight(1f)); Text(if (d.online) "conectado" else "sin conexión", style = MaterialTheme.typography.bodySmall, color = s.muted) } } }
        SCard { STitle(Icons.Outlined.History, "Actividad")
            val log = fs?.let { f -> synchronized(f) { f.log.toList() } } ?: emptyList()
            if (log.isEmpty()) EmptyText("Sin movimientos todavía.")
            log.forEach { (k, n, ts) -> Column(Modifier.padding(vertical = 3.dp)) { Text(n, style = MaterialTheme.typography.bodyMedium); Text("$k · ${fmt.format(java.util.Date(ts * 1000))}", style = MaterialTheme.typography.bodySmall, color = s.muted) } }
        }
    }
}
