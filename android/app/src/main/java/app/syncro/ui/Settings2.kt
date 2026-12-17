package app.syncro.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.syncro.App
import app.syncro.core.*

private fun fmtSize(b: Long) = when {
    b >= 1 shl 20 -> "%.1f MB".format(b / (1 shl 20).toFloat())
    b >= 1 shl 10 -> "%.0f KB".format(b / (1 shl 10).toFloat())
    else -> "$b B"
}

@Composable
private fun Row2(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleMedium); Text(sub, style = MaterialTheme.typography.bodySmall) }
        SSwitch(on, onChange)
    }
}

/** Ajustes de Syncro 2.0: privacidad, silencio, accesibilidad, idioma, respaldo de fotos y burbuja. */
@Composable
fun ExtSettingsCards(tab: String) {
    val e = App.engine; val s = LocalSyn.current; val ctx = LocalContext.current
    val st by e.state.collectAsStateWithLifecycle()
    val x = st.x
    val colors = listOf("#22D3EE", "#A78BFA", "#F472B6", "#FB923C", "#B6F23A", "#F87171", "#60A5FA", "#FACC15")

    if (tab == "priv") SCard {
        STitle(Icons.Outlined.Shield, "Modo privado (red compartida)")
        Text("Por defecto nadie en tu Wi‑Fi (familia, vecinos) puede ver este equipo ni pedir vincularse. Los equipos ya vinculados siguen conectando. Para vincular uno nuevo abre una ventana de 3 minutos o usa el QR.", style = MaterialTheme.typography.bodySmall)
        var left by remember { mutableStateOf(e.pairingLeft()) }
        LaunchedEffect(Unit) { while (true) { left = e.pairingLeft(); kotlinx.coroutines.delay(1000) } }
        Spacer(Modifier.height(6.dp))
        if (left > 0) {
            Text("Ventana abierta · %d:%02d".format(left / 60, left % 60), style = MaterialTheme.typography.titleMedium)
            SBtn("Cerrar ahora", small = true) { e.closePairing(); left = 0 }
        } else SBtn("Permitir vincular (3 min)", small = true) { e.openPairing(180); left = e.pairingLeft() }
        Row2("Visible en la red local", "Apagado (recomendado): solo se anuncia durante la ventana. Encendido: otros Syncro pueden ver este equipo siempre.", x.showOnLan) { v -> e.extUpdate { it.copy(showOnLan = v) } }
    }

    if (tab == "priv") SCard {
        STitle(Icons.Outlined.PrivacyTip, "Privacidad")
        Row2("Permitir explorar archivos y fotos", "Otros equipos pueden ver carpetas y galería de este teléfono", x.allowBrowse) { v -> e.extUpdate { it.copy(allowBrowse = v) } }
        Row2("Bloquear acciones sensibles", "Rechaza de plano apagar, borrar o renombrar archivos pedidos desde otro equipo (no pide confirmar, bloquea directamente)", x.confirmSensitive) { v -> e.extUpdate { it.copy(confirmSensitive = v) } }
        Row2("Proteger datos sensibles", "No se envían al portapapeles compartido las contraseñas y datos que Android marca como sensibles (gestores de contraseñas).", x.protectClip) { v -> e.extUpdate { it.copy(protectClip = v) } }
        Row2("Permitir fotos remotas", "Un equipo vinculado con permiso de control puede pedir una foto (frontal/trasera) desde su sección Cámara. Queda en Actividad.", x.allowRemotePhoto) { v -> e.extUpdate { it.copy(allowRemotePhoto = v) } }
        Row2("Vibrar al ser controlado", "Una vibración breve cada vez que alguien hace clic o toca algo a distancia, para que lo notes", x.hapticsOnControl) { v -> e.extUpdate { it.copy(hapticsOnControl = v) } }
        Row2("Permitir SMS desde otros equipos", "Leer los últimos SMS y enviar mensajes desde el PC (pide permiso de SMS)", x.allowSms) { v -> e.extUpdate { it.copy(allowSms = v) } }
        val smsPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
        if (x.allowSms) SBtn("Conceder permiso de SMS", small = true) { smsPerm.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS)) }
        if (!app.syncro.svc.AndroidRpc.allFiles()) { Spacer(Modifier.height(6.dp))
            SBtn("Conceder acceso a todos los archivos", small = true, icon = Icons.Outlined.FolderOpen) { runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } }
    }

    // Papelera de "fs_del": un borrado pedido desde otro equipo ya no es permanente al toque — queda acá 7 días.
    if (tab == "priv") SCard {
        STitle(Icons.Outlined.DeleteOutline, "Papelera de borrados remotos")
        var tick by remember { mutableIntStateOf(0) }
        val items = remember(tick) { app.syncro.svc.AndroidRpc.trashList() }
        Text("Lo que otro equipo borra con «Borrar» en el explorador queda acá 7 días antes de borrarse de verdad, por si fue un error.", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(6.dp))
        if (items.isEmpty()) EmptyText("Vacía.") else {
            val fmt = remember { java.text.SimpleDateFormat("d MMM, HH:mm", java.util.Locale("es")) }
            items.take(20).forEach { (rel, ts, size) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(rel.substringAfterLast('/'), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text("${fmt.format(java.util.Date(ts))} · ${fmtSize(size)}", style = MaterialTheme.typography.bodySmall, color = s.muted)
                    }
                    SBtn("Restaurar", small = true) { app.syncro.svc.AndroidRpc.trashRestore(ctx, rel); tick++ }
                }
            }
            Spacer(Modifier.height(6.dp)); SBtn("Vaciar papelera", small = true) { app.syncro.svc.AndroidRpc.trashEmpty(); tick++ }
        }
    }

    if (tab == "me") SCard {
        STitle(Icons.Outlined.NotificationsOff, "Silenciar notificaciones")
        var from by remember(x.quietFrom) { mutableStateOf(x.quietFrom) }; var to by remember(x.quietTo) { mutableStateOf(x.quietTo) }
        Text("Horario silencioso (no se reenvían a otros equipos)", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SField(from, { from = it }, "22:00", Modifier.weight(1f)); Text("a"); SField(to, { to = it }, "07:00", Modifier.weight(1f))
            SBtn("Guardar", small = true) { val ok = Regex("\\d{2}:\\d{2}").let { r -> (from.isEmpty() && to.isEmpty()) || (r.matches(from) && r.matches(to)) }
                if (ok) e.extUpdate { it.copy(quietFrom = from, quietTo = to) } else e.toast("Usa el formato HH:mm") }
        }
        Spacer(Modifier.height(8.dp))
        var apps by remember(x.mutedApps) { mutableStateOf(x.mutedApps.joinToString(", ")) }
        Text("Apps silenciadas (nombres separados por coma)", style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically) { SField(apps, { apps = it }, "Instagram, TikTok", Modifier.weight(1f)); Spacer(Modifier.width(8.dp))
            SBtn("Guardar", small = true) { e.extUpdate { it.copy(mutedApps = apps.split(",").map { a -> a.trim() }.filter { a -> a.isNotEmpty() }) } } }
    }

    if (tab == "me") SCard {
        STitle(Icons.Outlined.Accessibility, "Accesibilidad e idioma")
        Text("Tamaño de texto: ${(x.fontScale * 100).toInt()} %", style = MaterialTheme.typography.bodyMedium)
        Slider(x.fontScale, { v -> e.extUpdate { it.copy(fontScale = (Math.round(v * 20) / 20f)) } }, valueRange = 0.8f..1.6f)
        Row2("Alto contraste", "Texto y bordes más marcados", x.contrast) { v -> e.extUpdate { it.copy(contrast = v) } }
        Row2("Leer avisos en voz alta", "Los avisos breves de Syncro se pronuncian", x.speak) { v -> e.extUpdate { it.copy(speak = v) } }
        Text("Idioma", style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("es" to "Español", "en" to "English", "pt" to "Português").forEach { (k, l) -> SBtn(l, small = true, primary = x.lang == k) { e.extUpdate { it.copy(lang = k) } } } }
    }

    if (tab == "me") SCard {
        STitle(Icons.Outlined.PhotoLibrary, "Respaldo automático de fotos")
        val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) e.extUpdate { it.copy(photoBackup = true) } else e.toast("Sin permiso de fotos no se puede respaldar") }
        Row2("Enviar fotos nuevas al PC", "Se guardan en Descargas/Syncro/Fotos/AAAA-MM-DD", x.photoBackup) { v ->
            if (!v) e.extUpdate { it.copy(photoBackup = false) }
            else { if (x.photoPeer.isEmpty()) st.devices.firstOrNull { d -> d.platform == "windows" }?.let { d -> e.extUpdate { it.copy(photoPeer = d.id) } }
                perm.launch(if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE) } }
        if (x.photoBackup) {
            Text("Enviar a", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { st.devices.forEach { d -> SBtn(d.name, small = true, primary = x.photoPeer == d.id) { e.extUpdate { it.copy(photoPeer = d.id) } } } }
            Row2("Solo con Wi‑Fi", "Evita gastar datos móviles", x.photoWifiOnly) { v -> e.extUpdate { it.copy(photoWifiOnly = v) } }
        }
    }

    if (tab == "me") SCard {
        STitle(Icons.Outlined.BatterySaver, "Ahorro de batería")
        Row2("Modo ahorro", "Menos sondeos de conexión y estado, y pantalla compartida en menor calidad (10 fps, 1280 px). Puede tardar más en detectar que un equipo se desconectó.", x.saver) { v -> e.extUpdate { it.copy(saver = v) } }
    }

    val notifColor = x.svcColor.takeIf { it.isNotEmpty() }?.let { runCatching { androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(it)) }.getOrNull() }
    if (tab == "me") SCard {
        STitle(Icons.Outlined.Notifications, "Notificación de Syncro")
        Text("El aviso fijo que Android exige mientras Syncro funciona. No se puede quitar, pero ya es de prioridad mínima (sin sonido y colapsado al fondo). Aquí eliges su icono.", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            App.SVC_ICONS.forEachIndexed { i, res ->
                val sel = x.svcIcon == i
                val tintC = notifColor ?: s.text
                Box(Modifier.size(44.dp).background(if (sel) tintC.copy(alpha = 0.25f) else s.surface2, androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                    .then(if (sel) Modifier.border(2.dp, tintC, androidx.compose.foundation.shape.RoundedCornerShape(10.dp)) else Modifier)
                    .clickable { e.extUpdate { it.copy(svcIcon = i) }; app.syncro.svc.SyncroService.repostNotif() }, contentAlignment = Alignment.Center) {
                    Icon(painterResource(res), null, tint = tintC)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Color", style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(28.dp).background(s.surface2, androidx.compose.foundation.shape.CircleShape)
                .then(if (x.svcColor.isEmpty()) Modifier.border(2.dp, s.text, androidx.compose.foundation.shape.CircleShape) else Modifier)
                .clickable { e.extUpdate { it.copy(svcColor = "") }; app.syncro.svc.SyncroService.repostNotif() }, contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Block, null, tint = s.muted, modifier = Modifier.size(16.dp))
            }
            colors.forEach { c -> Box(Modifier.size(28.dp).background(androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(c)), androidx.compose.foundation.shape.CircleShape)
                .then(if (x.svcColor == c) Modifier.border(2.dp, s.text, androidx.compose.foundation.shape.CircleShape) else Modifier)
                .clickable { e.extUpdate { it.copy(svcColor = c) }; app.syncro.svc.SyncroService.repostNotif() }) }
        }
        Text("El icono en la barra de estado siempre es de un solo color, blanco (regla de Android, no se puede cambiar). El color se nota al abrir el panel de notificaciones y, en algunos teléfonos, como acento del aviso.", style = MaterialTheme.typography.bodySmall)
    }

    if (tab == "me") SCard {
        STitle(Icons.Outlined.Apps, "Ícono de la app")
        Text("Mismo logo, distinto color de fondo en el lanzador. Tarda un momento en actualizarse; en algunos teléfonos hay que volver al inicio para verlo.", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        var variant by remember { mutableStateOf(app.syncro.svc.AppIcon.current(ctx)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("normal" to "#0E1020", "alt1" to "#071A24", "alt2" to "#1A0C08", "alt3" to "#0E1A10").forEach { (v, hex) ->
                val sel = variant == v
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(48.dp).background(androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(hex)), androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                        .then(if (sel) Modifier.border(2.dp, s.accent, androidx.compose.foundation.shape.RoundedCornerShape(14.dp)) else Modifier)
                        .clickable { app.syncro.svc.AppIcon.set(ctx, v); variant = v; e.toast("Ícono actualizado") }, contentAlignment = Alignment.Center) {
                        if (sel) Icon(Icons.Outlined.Check, null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(20.dp))
                    }
                    Text(app.syncro.svc.AppIcon.VARIANTS[v] ?: v, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }

    if (tab == "me") SCard {
        STitle(Icons.Outlined.Mouse, "Cursor de control remoto")
        Text("El puntero que ves en tu pantalla cuando mueves el mouse de otro equipo hacia la tuya (continuidad).", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        Text("Tamaño: ${x.cursorSize} dp", style = MaterialTheme.typography.bodyMedium)
        Slider(x.cursorSize.toFloat(), { v -> e.extUpdate { it.copy(cursorSize = v.toInt()) } }, valueRange = 18f..40f,
            colors = SliderDefaults.colors(thumbColor = s.accent, activeTrackColor = s.accent, inactiveTrackColor = s.surface2))
        Spacer(Modifier.height(6.dp))
        Text("Color", style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(28.dp).background(androidx.compose.ui.graphics.Color.White, androidx.compose.foundation.shape.CircleShape).border(1.dp, s.line, androidx.compose.foundation.shape.CircleShape)
                .then(if (x.cursorColor.isEmpty()) Modifier.border(2.dp, s.accent, androidx.compose.foundation.shape.CircleShape) else Modifier)
                .clickable { e.extUpdate { it.copy(cursorColor = "") } }, contentAlignment = Alignment.Center) {}
            colors.forEach { c -> Box(Modifier.size(28.dp).background(androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(c)), androidx.compose.foundation.shape.CircleShape)
                .then(if (x.cursorColor == c) Modifier.border(2.dp, s.text, androidx.compose.foundation.shape.CircleShape) else Modifier)
                .clickable { e.extUpdate { it.copy(cursorColor = c) } }) }
        }
    }

    if (tab == "me") SCard {
        STitle(Icons.Outlined.Bolt, "Burbuja flotante")
        Row2("Mostrar burbuja", "Botón flotante con tus favoritos (hasta 6) sobre cualquier app", x.bubble && Settings.canDrawOverlays(ctx)) { v ->
            if (v && !Settings.canDrawOverlays(ctx)) { e.toast("Permite «Mostrar sobre otras apps» y vuelve a activarla"); runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            else e.extUpdate { it.copy(bubble = v) } }
        Text("Elige favoritos en Rutinas → Mis botones.", style = MaterialTheme.typography.bodySmall)
    }

    if (tab == "me") SCard {
        STitle(Icons.Outlined.Palette, "Color por equipo")
        st.devices.forEach { d ->
            Text(d.name, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                colors.forEach { c -> Box(Modifier.size(28.dp).then(Modifier.padding(0.dp)).let { m -> m }.also { }.background(androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(c)), androidx.compose.foundation.shape.CircleShape)
                    .then(if (x.devStyle[d.id] == c) Modifier.border(2.dp, s.text, androidx.compose.foundation.shape.CircleShape) else Modifier)
                    .clickable { e.extUpdate { it.copy(devStyle = it.devStyle + (d.id to c)) } }) }
            }
        }
        if (st.devices.isEmpty()) EmptyText("Sin equipos vinculados.")
    }
}
