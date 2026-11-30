package app.syncro.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.syncro.svc.AppGuard
import app.syncro.svc.PhoneControl
import org.json.JSONArray

/** Apps de este teléfono que piden huella/PIN antes de abrirse (no las ve nadie más: control local, no remoto). */
@Composable
fun AppLockScreen() {
    val ctx = LocalContext.current
    val s = LocalSyn.current
    var apps by remember { mutableStateOf<JSONArray?>(null) }
    var locked by remember { mutableStateOf(AppGuard.locked(ctx)) }
    var q by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { apps = PhoneControl.listApps(ctx) }

    val selfPkg = AppGuard.selfLockable(ctx)
    var selfLocked by remember { mutableStateOf(selfPkg in locked) }

    ScreenColumn("Apps ocultas", "Pide tu huella o PIN antes de abrirlas en este teléfono") {
        SCard {
            Text("No puede ocultar el icono (Android no lo permite sin ser el administrador del equipo), pero bloquea la app: al abrirla, Syncro la manda a Inicio y pide desbloqueo.",
                style = MaterialTheme.typography.bodySmall, color = s.muted)
        }
        SCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (selfLocked) Icons.Outlined.Lock else Icons.Outlined.LockOpen, null, tint = if (selfLocked) s.accent else s.muted, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Syncro (este candado)", style = MaterialTheme.typography.bodyMedium)
                    Text("Para que solo tú puedas abrir Syncro en este teléfono y manejar sus ajustes.", style = MaterialTheme.typography.bodySmall, color = s.muted)
                }
                Switch(checked = selfLocked, onCheckedChange = { on -> AppGuard.setLocked(ctx, selfPkg, on); locked = AppGuard.locked(ctx); selfLocked = on })
            }
        }
        SCard {
            SField(q, { q = it }, "Buscar app…", Modifier.fillMaxWidth())
        }
        val a = apps
        if (a == null) { SCard { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), color = s.accent, strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text("Cargando apps…") } }; return@ScreenColumn }
        SCard {
            val list = (0 until a.length()).map { a.getJSONObject(it) }
                .filter { q.isBlank() || it.optString("name").contains(q.trim(), true) }
                .sortedWith(compareByDescending<org.json.JSONObject> { it.optString("id") in locked }.thenBy { it.optString("name").lowercase() })
            if (list.isEmpty()) EmptyText("Sin resultados.")
            list.forEachIndexed { i, app ->
                if (i > 0) HorizontalDivider(color = s.line)
                val id = app.optString("id")
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (id in locked) Icons.Outlined.Lock else Icons.Outlined.Apps, null, tint = if (id in locked) s.accent else s.muted, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(app.optString("name"), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Switch(checked = id in locked, onCheckedChange = { on -> AppGuard.setLocked(ctx, id, on); locked = AppGuard.locked(ctx) })
                }
            }
        }
    }
}
