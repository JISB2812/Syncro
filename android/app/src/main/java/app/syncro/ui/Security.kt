package app.syncro.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.syncro.App
import app.syncro.core.Device

/** Estado de seguridad: quién está vinculado, qué permisos tiene, intentos bloqueados y revocación con un toque. */
@Composable
fun SecurityScreen() {
    val e = App.engine
    val s = LocalSyn.current
    val st by e.state.collectAsStateWithLifecycle()
    var perms by remember { mutableStateOf<Device?>(null) }
    var revoke by remember { mutableStateOf<Device?>(null) }
    var guest by remember { mutableStateOf<Device?>(null) }
    var left by remember { mutableStateOf(e.pairingLeft()) }
    LaunchedEffect(Unit) { while (true) { left = e.pairingLeft(); kotlinx.coroutines.delay(1000) } }
    val day = System.currentTimeMillis() / 1000 - 86400
    val blocked = st.activity.filter { it.ts >= day && (it.kind.contains("bloquead", true)) }
    val ok = st.x.showOnLan.not() && left == 0

    ScreenColumn("Seguridad", "Quién puede conectarse a este teléfono") {
        SCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (ok) Icons.Outlined.VerifiedUser else Icons.Outlined.GppMaybe, null, tint = if (ok) s.accent else Color(0xFFFACC15), modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (ok) "Modo privado activo" else if (left > 0) "Ventana de vinculación abierta" else "Visible en la red local", style = MaterialTheme.typography.titleMedium)
                    Text(if (ok) "Los equipos desconocidos no pueden ver ni pedir vincularse." else "Cualquiera en tu Wi‑Fi puede pedir vincularse. Ciérralo cuando termines.", style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (left > 0) SBtn("Cerrar ventana", small = true) { e.closePairing(); left = 0 }
                else SBtn("Permitir vincular (3 min)", small = true) { e.openPairing(180); left = e.pairingLeft() }
                if (st.x.showOnLan) SBtn("Ocultar en la red", small = true, primary = true) { e.extUpdate { it.copy(showOnLan = false) } }
            }
        }
        if (st.controlling.isNotEmpty()) SCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Visibility, null, tint = Color(0xFFF87171)); Spacer(Modifier.width(10.dp))
                Text("${st.controlling.joinToString(", ")} controla este teléfono", Modifier.weight(1f))
                SBtn("Cortar", primary = true, small = true) { e.panic() }
            }
        }
        SCard {
            STitle(Icons.Outlined.Devices, "Equipos vinculados (${st.devices.size})")
            if (st.devices.isEmpty()) EmptyText("Ningún equipo vinculado.")
            st.devices.forEach { d ->
                val off = PERM_LABELS.filter { (k, _) -> d.perms[k] == false }.map { it.second }
                Column(Modifier.padding(vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d.name, style = MaterialTheme.typography.titleSmall)
                            Text((if (d.online) "En línea" else "Visto ${ago(d.lastSeen)}") + " · " + d.platform, style = MaterialTheme.typography.bodySmall, color = s.muted)
                        }
                        if (d.expires > 0) SBtn("Invitado ${maxOf(1, (d.expires - System.currentTimeMillis() / 1000) / 60)} min ✕", small = true) { e.setGuest(d.id, 0) }
                        else SBtn("Invitado", small = true) { guest = d }
                        Spacer(Modifier.width(6.dp))
                        SBtn("Permisos", small = true) { perms = d }
                        Spacer(Modifier.width(6.dp))
                        SBtn("Revocar", small = true) { revoke = d }
                    }
                    Text(if (off.isEmpty()) "Todos los permisos concedidos" else "Sin: " + off.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = if (off.isEmpty()) s.muted else s.accent2)
                }
            }
        }
        SCard {
            STitle(Icons.Outlined.Block, "Intentos bloqueados (24 h): ${blocked.size}")
            if (blocked.isEmpty()) EmptyText("Nadie intentó conectarse sin estar vinculado.")
            blocked.take(8).forEach { a ->
                Row(Modifier.padding(vertical = 4.dp)) {
                    Column(Modifier.weight(1f)) { Text(a.kind, style = MaterialTheme.typography.titleSmall); Text(a.detail.ifEmpty { a.peer }, style = MaterialTheme.typography.bodySmall, maxLines = 1) }
                    Text(ago(a.ts), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    perms?.let { d -> PermsDialog(d) { perms = null } }
    guest?.let { d ->
        AlertDialog(onDismissRequest = { guest = null }, containerColor = s.surface,
            title = { Text("Invitado: ${d.name}") },
            text = { Text("Solo podrá enviar/recibir archivos y portapapeles. Sin control, exploración ni notificaciones. Se desvincula solo al caducar.") },
            confirmButton = { Row { listOf(1, 8, 24).forEach { h -> TextButton({ e.setGuest(d.id, h); guest = null }) { Text("${h} h") } } } },
            dismissButton = { TextButton({ guest = null }) { Text("Cancelar") } })
    }
    revoke?.let { d ->
        AlertDialog(onDismissRequest = { revoke = null }, containerColor = s.surface,
            title = { Text("¿Revocar ${d.name}?") },
            text = { Text("Se desvincula y pierde todo acceso. Para volver a conectarlo tendrás que vincularlo de nuevo (QR o ventana de vinculación).") },
            confirmButton = { TextButton({ e.unpair(d.id); revoke = null }) { Text("Revocar") } },
            dismissButton = { TextButton({ revoke = null }) { Text("Cancelar") } })
    }
}
