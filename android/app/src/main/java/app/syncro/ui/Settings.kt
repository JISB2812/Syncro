package app.syncro.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import app.syncro.App
import app.syncro.svc.Disguise
import app.syncro.svc.SyncroAccess
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private fun open(ctx: Context, i: Intent) = runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val e = App.engine
    val s = LocalSyn.current
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1500); tick++ } }
    @Suppress("UNUSED_EXPRESSION") tick

    val notifOk = Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    val battOk = ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
    val accOk = SyncroAccess.instance != null
    val listenOk = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
    val tsInstalled = runCatching { ctx.packageManager.getPackageInfo("com.tailscale.ipn", 0); true }.getOrDefault(false)
    val tsIp = App.I.plat.status().ts

    var tab by rememberSaveable { mutableStateOf("conn") }
    ScreenColumn("Ajustes", "Permisos, conexión siempre activa y seguridad") {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("conn" to "Conexión", "priv" to "Privacidad", "me" to "Personal", "upd" to "Versión").forEach { (id, label) ->
                FilterChip(tab == id, { tab = id }, { Text(label) })
            }
        }
        if (tab == "upd") UpdatesCard()
        if (tab == "me") WidgetsCard()
        ExtSettingsCards(tab)
        if (tab == "priv") SCard {
            STitle(Icons.Outlined.PhotoLibrary, "Historial de fotos")
            var onH by remember { mutableStateOf(AppLock.histProtected(ctx)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Pedir huella o PIN", style = MaterialTheme.typography.titleMedium)
                    Text("Para ver el Historial de fotos o limpiarlo, aunque el teléfono ya esté desbloqueado.", style = MaterialTheme.typography.bodySmall)
                }
                SSwitch(onH) { v ->
                    if (!AppLock.available(ctx)) { e.toast("Primero configura una huella o PIN en el teléfono"); return@SSwitch }
                    AppLock.setHistProtected(ctx, v); onH = v
                }
            }
        }

        if (tab == "priv") SCard {
            STitle(Icons.Outlined.VisibilityOff, "Camuflaje del ícono")
            var onD by remember { mutableStateOf(Disguise.enabled(ctx)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Mostrar como «Herramientas»", style = MaterialTheme.typography.titleMedium)
                    Text("Cambia el ícono y el nombre en el lanzador, recientes y accesos directos. Ajustes → Apps sigue mostrando «Syncro» (Android no permite ocultar eso sin ser administrador del equipo).",
                        style = MaterialTheme.typography.bodySmall)
                }
                SSwitch(onD) { v -> Disguise.set(ctx, v); onD = v; e.toast(if (v) "Icono cambiado a «Herramientas»" else "Icono restablecido a «Syncro»") }
            }
        }

        if (tab == "conn") SCard {
            STitle(Icons.Outlined.Checklist, "Configuración inicial")
            Check(Icons.Outlined.Notifications, "Notificaciones", "Avisos de archivos, continuidad y vinculación", notifOk) {
                open(ctx, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
            }
            Check(Icons.Outlined.BatteryChargingFull, "Sin restricción de batería", "Mantiene Syncro conectado siempre", battOk) {
                @Suppress("BatteryLife")
                open(ctx, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
            }
            Check(Icons.Outlined.Accessibility, "Accesibilidad de Syncro", "Control remoto, teclado y ratón del PC, portapapeles automático", accOk) {
                open(ctx, app.syncro.svc.AccessGuard.settingsIntent(ctx))
            }
            Check(Icons.Outlined.NotificationsActive, "Acceso a notificaciones", "Ver las notificaciones del teléfono en el PC", listenOk) {
                open(ctx, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
            Check(Icons.Outlined.Layers, "Mostrar sobre otras apps", "Abrir Wi‑Fi, Bluetooth, apps y ajustes cuando lo pidas desde otro equipo", Settings.canDrawOverlays(ctx)) {
                open(ctx, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
            }
            Check(Icons.Outlined.BrightnessMedium, "Modificar ajustes del sistema", "Cambiar el brillo desde otro equipo (opcional)", Settings.System.canWrite(ctx)) {
                open(ctx, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}")))
            }
            Spacer(Modifier.height(6.dp))
            Text("Si Android dice “Ajuste restringido”: abre Info de la app → menú ⋮ → “Permitir ajustes restringidos” y vuelve a intentarlo.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(6.dp))
            SBtn("Abrir info de la app", small = true) { open(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) }
        }

        if (tab == "conn") SCard {
            val g = app.syncro.svc.AccessGuard
            val auto = g.canSelfEnable(ctx)
            STitle(Icons.Outlined.Accessibility, "Accesibilidad siempre activa")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(accOk); Spacer(Modifier.width(8.dp))
                Text(if (accOk) "Activa ahora" else "Apagada", Modifier.weight(1f))
                Text("Vigilar", style = MaterialTheme.typography.bodySmall); Spacer(Modifier.width(6.dp))
                SSwitch(g.wanted(ctx)) { g.setWanted(ctx, it); tick++ }
            }
            Spacer(Modifier.height(6.dp))
            Text(if (auto) "Reactivación automática: lista. Si Android la apaga, Syncro lo detecta al instante y la vuelve a encender sola (${g.fixes(ctx)} veces hasta ahora). Además, cada 15 min el sistema revisa que Syncro siga corriendo aunque el fabricante haya matado el proceso entero."
                 else "Android la apaga cuando cierra la app para ahorrar batería o al actualizarla. Ahora Syncro te avisa con una notificación; para que se reactive sola haz esto una única vez:",
                style = MaterialTheme.typography.bodySmall)
            if (!auto) {
                Spacer(Modifier.height(6.dp))
                listOf(
                    "1. En el teléfono: Ajustes → Acerca del teléfono → toca 7 veces «Número de compilación». Luego Opciones de desarrollador → activa «Depuración USB».",
                    "2. En el PC descarga «SDK Platform-Tools» de Google, descomprímelo y abre una terminal en esa carpeta.",
                    "3. Conecta el teléfono por cable, acepta el aviso y ejecuta:",
                ).forEach { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp)) }
                Text(g.ADB_CMD, style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace), color = s.accent, modifier = Modifier.padding(vertical = 4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SBtn("Copiar comando", small = true) {
                        ctx.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("adb", g.ADB_CMD)); App.engine.toast("Comando copiado")
                    }
                    SBtn("Descargar Platform-Tools", small = true) { open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://developer.android.com/tools/releases/platform-tools"))) }
                }
                Text("El permiso dura aunque desconectes el cable o reinicies. Solo se pierde si desinstalas Syncro.", style = MaterialTheme.typography.bodySmall, color = s.muted)
            } else if (!accOk) {
                Spacer(Modifier.height(6.dp)); SBtn("Reactivar ahora", small = true, primary = true) { if (g.selfEnable(ctx)) App.engine.toast("Accesibilidad reactivada") else App.engine.toast("No se pudo"); tick++ }
            }
            Spacer(Modifier.height(8.dp))
            Text("Además: batería «Sin restricciones» (arriba) y, en Xiaomi, Oppo, Vivo, Huawei o Samsung, permite el inicio automático y quita Syncro de las apps «en suspensión».", style = MaterialTheme.typography.bodySmall)
            g.autostartIntent(ctx)?.let { i -> Spacer(Modifier.height(6.dp)); SBtn("Abrir inicio automático del fabricante", small = true) { open(ctx, i) } }
        }

        if (tab == "conn") SCard {
            STitle(Icons.Outlined.Public, "Tailscale siempre activo")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(tsIp.isNotEmpty()); Spacer(Modifier.width(8.dp))
                Text(when { tsIp.isNotEmpty() -> "Conectado · $tsIp"; tsInstalled -> "Instalado, pero desconectado"; else -> "No instalado" })
            }
            Spacer(Modifier.height(10.dp))
            listOf(
                "1. En Tailscale, inicia sesión con la misma cuenta que en el PC.",
                "2. Ajustes de VPN → engranaje junto a Tailscale → activa “VPN siempre activa”.",
                "3. Info de Tailscale → Batería → “Sin restricciones”.",
                "4. En Windows: Tailscale → Preferences → “Run unattended” y “Launch at login”.",
            ).forEach { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp)) }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SBtn(if (tsInstalled) "Abrir Tailscale" else "Instalar", small = true, primary = true) {
                    if (tsInstalled) ctx.packageManager.getLaunchIntentForPackage("com.tailscale.ipn")?.let { open(ctx, it) }
                    else open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=com.tailscale.ipn")))
                }
                SBtn("Ajustes de VPN", small = true) { open(ctx, Intent(Settings.ACTION_VPN_SETTINGS)) }
                if (tsInstalled) SBtn("Batería", small = true) { open(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:com.tailscale.ipn"))) }
            }
            Spacer(Modifier.height(6.dp))
            Text("Syncro usa la Wi‑Fi local cuando está disponible y cambia solo a Tailscale fuera de casa.", style = MaterialTheme.typography.bodySmall)
        }

        if (tab == "priv") SCard {
            STitle(Icons.Outlined.Fingerprint, "Bloqueo de la app")
            var on by remember { mutableStateOf(AppLock.enabled(ctx)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Pedir huella o PIN", style = MaterialTheme.typography.titleMedium)
                    Text(if (AppLock.available(ctx)) "Al abrir Syncro tras 1 minuto sin usarlo." else "Configura una huella o PIN en el teléfono para usarlo.", style = MaterialTheme.typography.bodySmall)
                }
                SSwitch(on) { v ->
                    val act = ctx as? androidx.fragment.app.FragmentActivity ?: return@SSwitch
                    if (!AppLock.available(ctx)) { e.toast("Primero configura una huella o PIN en el teléfono"); return@SSwitch }
                    AppLock.prompt(act, if (v) "Activar bloqueo" else "Desactivar bloqueo") { AppLock.set(ctx, v); on = v }
                }
            }
        }
        if (tab == "conn") SCard {
            STitle(Icons.Outlined.Tune, "Comportamiento")
            var name by remember { mutableStateOf(e.settings.name) }
            Text("Nombre de este equipo", style = MaterialTheme.typography.bodyMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                SField(name, { name = it }, "Mi teléfono", Modifier.weight(1f)); Spacer(Modifier.width(8.dp))
                SBtn("Guardar", small = true) { if (name.isNotBlank()) e.updateSettings { this.name = name.trim() } }
            }
            Spacer(Modifier.height(8.dp))
            Toggle("Permitir control remoto", "Otros equipos vinculados pueden ver y controlar esta pantalla", e.settings.allowControl) { v -> e.updateSettings { allowControl = v } }
            Toggle("Abrir automáticamente", "Abrir enlaces y documentos de continuidad al llegar", e.settings.autoOpen) { v -> e.updateSettings { autoOpen = v } }
            Toggle("Portapapeles compartido", "Enviar y recibir lo que copias", e.settings.clipSync) { v -> e.updateSettings { clipSync = v } }
            Toggle("Enviar notificaciones", "Mostrar las notificaciones en tus otros equipos", e.settings.notifSync) { v -> e.updateSettings { notifSync = v } }
        }

        val crash = remember(tick) { app.syncro.svc.CrashLog.read(ctx).takeIf { it.isNotBlank() } }
        if (crash != null && tab == "conn") SCard {
            STitle(Icons.Outlined.BugReport, "Registro de fallos")
            Text("Incluye tanto errores de la app como veces que Android cerró el proceso sin avisarle (memoria, batería del fabricante, etc.).", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(6.dp))
            Text(crash.takeLast(1800), style = MaterialTheme.typography.bodySmall, maxLines = 20)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SBtn("Copiar", small = true, primary = true) {
                    ctx.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Syncro error", crash))
                    e.toast("Registro copiado")
                }
                SBtn("Borrar", small = true) { app.syncro.svc.CrashLog.clear(ctx); tick++ }
            }
        }
        if (tab == "conn") SCard {
            STitle(Icons.Outlined.BugReport, "Registro de diagnóstico")
            Text("Exporta versión, equipos, últimos eventos y el último error. No incluye claves, huellas ni contenido.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            SBtn("Exportar registro", small = true, icon = Icons.Outlined.Share) {
                val st0 = e.state.value
                val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
                val txt = buildString {
                    appendLine("Syncro ${app.syncro.BuildConfig.VERSION_NAME} · Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
                    appendLine("Generado: ${fmt.format(java.util.Date())}")
                    appendLine("\n== Equipos ==")
                    st0.devices.forEach { appendLine("${it.name} · ${it.platform} · ${if (it.online) "en línea ${it.rtt} ms ${it.via}" else "sin conexión"}") }
                    appendLine("\n== Últimos eventos ==")
                    st0.activity.take(150).forEach { appendLine("${fmt.format(java.util.Date(it.ts))} · ${it.peer} · ${it.kind} · ${it.detail}") }
                    java.io.File(ctx.filesDir, "crash.txt").takeIf { it.exists() }?.let { appendLine("\n== Último error ==\n${it.readText()}") }
                }
                val f = java.io.File(ctx.cacheDir, "clip").apply { mkdirs() }.let { java.io.File(it, "syncro-registro.txt") }.apply { writeText(txt) }
                val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION), "Exportar registro"))
            }
        }
        if (tab == "priv") SCard {
            STitle(Icons.Outlined.Lock, "Seguridad")
            Text("Todo viaja cifrado de extremo a extremo (TLS) con certificados propios. Solo tus equipos vinculados, con su huella guardada, pueden conectarse.", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            Text("Huella: " + e.id.fp.chunked(4).joinToString(" "), style = MaterialTheme.typography.bodySmall)
            Text("IP: " + App.I.plat.localAddrs().joinToString(" · "), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Check(icon: ImageVector, title: String, sub: String, ok: Boolean, fix: () -> Unit) {
    val s = LocalSyn.current
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (ok) s.accent else s.muted)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleMedium); Text(sub, style = MaterialTheme.typography.bodySmall) }
        if (ok) Icon(Icons.Outlined.CheckCircle, null, tint = s.accent) else SBtn("Activar", small = true, primary = true, onClick = fix)
    }
}

@Composable
private fun Toggle(title: String, sub: String, init: Boolean, onChange: (Boolean) -> Unit) {
    var v by remember { mutableStateOf(init) }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleMedium); Text(sub, style = MaterialTheme.typography.bodySmall) }
        SSwitch(v) { v = it; onChange(it) }
    }
}


@Composable
fun UpdatesCard() {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { App.engine.requestPeerUpdates() }
    val e = App.engine
    val st by e.state.collectAsStateWithLifecycle()
    val s = LocalSyn.current
    SCard {
        STitle(Icons.Outlined.SystemUpdate, "Actualizaciones")
        Text("Versión instalada: ${app.syncro.BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
        val u = st.update
        if (u != null) {
            Spacer(Modifier.height(8.dp))
            Text("Nueva versión ${u.version}" + if (u.fromName.isNotEmpty()) " · desde ${u.fromName}" else if (u.date.isNotEmpty()) " (${u.date})" else "",
                style = MaterialTheme.typography.titleMedium, color = s.accent)
            if (u.notes.isNotBlank()) Text(u.notes, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(10.dp))
            st.updateProgress?.let { Text(it, color = s.accent); Spacer(Modifier.height(8.dp)) }
            if (st.updateProgress == null) SBtn("Descargar e instalar", icon = Icons.Outlined.Download, primary = true) {
                if (!app.syncro.svc.AppUpdater.canInstall(ctx)) {
                    e.toast("Permite a Syncro instalar actualizaciones y vuelve a tocar")
                    open(ctx, Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")))
                } else app.syncro.svc.AppUpdater.install(ctx, u)
            }
        } else {
            Spacer(Modifier.height(8.dp))
            SBtn("Buscar y descargar actualización", Modifier.fillMaxWidth(), icon = Icons.Outlined.Refresh, primary = true) { app.syncro.svc.AppUpdater.check(ctx, true) }
        }
        val chk = app.syncro.svc.AppUpdater.status.value
        if (chk.isNotEmpty()) { Spacer(Modifier.height(6.dp)); Text(chk, style = MaterialTheme.typography.bodySmall, color = s.accent) }
        if (u != null && st.updateProgress == null) { Spacer(Modifier.height(4.dp)); SBtn("Volver a buscar", small = true, icon = Icons.Outlined.Refresh) { app.syncro.svc.AppUpdater.check(ctx, true) } }
        Spacer(Modifier.height(6.dp))
        Text("Busca en tu PC (sin internet) y en el servidor de Syncro. Se descarga e instala aquí mismo; Android solo pide confirmar.", style = MaterialTheme.typography.bodySmall)
    }
}


/** Lista de widgets con «Añadir»: pide al launcher que lo coloque (si no lo admite, se explica cómo hacerlo a mano). */
@Composable
fun WidgetsCard() {
    val ctx = LocalContext.current; val s = LocalSyn.current
    val list = listOf(
        Triple(app.syncro.svc.SyncroWidget::class.java, "Equipos", "Quién está en línea, batería y espacio"),
        Triple(app.syncro.svc.SyncroFavWidget::class.java, "Favoritos", "Tus 6 botones favoritos"),
        Triple(app.syncro.svc.WQuick::class.java, "Control rápido", "Bloquear, volumen, play y estado del otro equipo"),
        Triple(app.syncro.svc.WTv::class.java, "Televisor", "Encender, volumen, inicio y atrás de tu TV"),
        Triple(app.syncro.svc.WPhoto::class.java, "Foto", "Foto sin avisos aquí o en otro teléfono"),
        Triple(app.syncro.svc.WRoutines::class.java, "Rutinas", "Tus rutinas con un toque"),
        Triple(app.syncro.svc.WClip::class.java, "Portapapeles", "Lo copiado en otros equipos; enviar lo tuyo"),
        Triple(app.syncro.svc.WNotifs::class.java, "Notificaciones", "Las últimas de tus otros equipos"),
        Triple(app.syncro.svc.WLater::class.java, "Leer después", "Enlaces pendientes"),
        Triple(app.syncro.svc.WSync::class.java, "Carpeta sincronizada", "Estado y «Sincronizar ahora»"),
        Triple(app.syncro.svc.WSecurity::class.java, "Seguridad", "Quién te controla y botón de pánico"),
    )
    SCard {
        STitle(Icons.Outlined.Widgets, "Widgets de pantalla de inicio")
        Text("Toca «Añadir» o mantén pulsada la pantalla de inicio → Widgets → Syncro.", style = MaterialTheme.typography.bodySmall)
        list.forEach { (cls, name, desc) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(name, style = MaterialTheme.typography.titleSmall); Text(desc, style = MaterialTheme.typography.bodySmall, color = s.muted) }
                SBtn("Añadir", small = true) {
                    val m = android.appwidget.AppWidgetManager.getInstance(ctx)
                    val ok = m.isRequestPinAppWidgetSupported && m.requestPinAppWidget(android.content.ComponentName(ctx, cls), null, null)
                    if (!ok) App.engine.toast("Tu pantalla de inicio no permite añadirlo desde aquí: mantén pulsada la pantalla → Widgets → Syncro")
                }
            }
        }
    }
}
