package app.syncro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import app.syncro.core.Device
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.syncro.App

data class Cmd(val label: String, val icon: ImageVector, val c: String, val arg: String = "", val confirm: Boolean = false, val danger: Boolean = false)

/** Acciones de televisor para rutinas y botones (dev = "tv:<id>"). */
val TV_CMDS = listOf(
    Cmd("Encender (por red)", Icons.Outlined.PowerSettingsNew, "wake"), Cmd("Encender / apagar", Icons.Outlined.PowerSettingsNew, "power"),
    Cmd("Apagar (reposo)", Icons.Outlined.Bedtime, "sleep"), Cmd("Inicio", Icons.Outlined.Home, "home"), Cmd("Atrás", Icons.AutoMirrored.Outlined.ArrowBack, "back"),
    Cmd("Subir volumen", Icons.AutoMirrored.Outlined.VolumeUp, "vol_up"), Cmd("Bajar volumen", Icons.AutoMirrored.Outlined.VolumeDown, "vol_down"), Cmd("Silencio", Icons.AutoMirrored.Outlined.VolumeOff, "mute"),
    Cmd("Reproducir / pausa", Icons.Outlined.PlayArrow, "play_pause"), Cmd("Canal +", Icons.Outlined.KeyboardArrowUp, "ch_up"), Cmd("Canal −", Icons.Outlined.KeyboardArrowDown, "ch_down"),
    Cmd("HDMI 1", Icons.AutoMirrored.Outlined.Input, "hdmi1"), Cmd("HDMI 2", Icons.AutoMirrored.Outlined.Input, "hdmi2"), Cmd("HDMI 3", Icons.AutoMirrored.Outlined.Input, "hdmi3"),
    Cmd("Abrir YouTube", Icons.Outlined.OndemandVideo, "launch", "https://www.youtube.com"), Cmd("Abrir Netflix", Icons.Outlined.OndemandVideo, "launch", "https://www.netflix.com/title"),
    Cmd("Abrir app por enlace", Icons.Outlined.OpenInBrowser, "launch"), Cmd("Escribir texto", Icons.Outlined.Keyboard, "text"),
    Cmd("Entrada", Icons.AutoMirrored.Outlined.Input, "tv_input"), Cmd("HDMI 4", Icons.AutoMirrored.Outlined.Input, "hdmi4"), Cmd("Ajustes de la TV", Icons.Outlined.Settings, "settings"),
    Cmd("Subtítulos", Icons.Outlined.ClosedCaption, "captions"), Cmd("Idioma de audio", Icons.Outlined.RecordVoiceOver, "audio_track"), Cmd("Guía", Icons.AutoMirrored.Outlined.ViewList, "guide"),
    Cmd("TV en vivo", Icons.Outlined.LiveTv, "live_tv"), Cmd("Arriba", Icons.Outlined.KeyboardArrowUp, "up"), Cmd("Abajo", Icons.Outlined.KeyboardArrowDown, "down"),
    Cmd("Izquierda", Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "left"), Cmd("Derecha", Icons.AutoMirrored.Outlined.KeyboardArrowRight, "right"), Cmd("OK", Icons.Outlined.RadioButtonChecked, "ok"),
    Cmd("Abrir Disney+", Icons.Outlined.OndemandVideo, "launch", "https://www.disneyplus.com"), Cmd("Abrir Prime Video", Icons.Outlined.OndemandVideo, "launch", "https://app.primevideo.com"),
    Cmd("Abrir Spotify", Icons.Outlined.MusicNote, "launch", "spotify://"),
    // v2.18: más atajos (ya soportados por el protocolo, solo faltaba el botón)
    Cmd("0", Icons.Outlined.Circle, "0"), Cmd("1", Icons.Outlined.Circle, "1"), Cmd("2", Icons.Outlined.Circle, "2"),
    Cmd("3", Icons.Outlined.Circle, "3"), Cmd("4", Icons.Outlined.Circle, "4"), Cmd("5", Icons.Outlined.Circle, "5"),
    Cmd("6", Icons.Outlined.Circle, "6"), Cmd("7", Icons.Outlined.Circle, "7"), Cmd("8", Icons.Outlined.Circle, "8"), Cmd("9", Icons.Outlined.Circle, "9"),
    Cmd("Menú", Icons.Outlined.Menu, "menu"), Cmd("Buscar", Icons.Outlined.Search, "search"), Cmd("Info", Icons.Outlined.Info, "info"),
    Cmd("Borrar", Icons.AutoMirrored.Outlined.Backspace, "del"), Cmd("Detener", Icons.Outlined.Stop, "stop"), Cmd("Retroceder rápido", Icons.Outlined.FastRewind, "rewind"), Cmd("Avanzar rápido", Icons.Outlined.FastForward, "ffwd"),
    Cmd("Grabar", Icons.Outlined.FiberManualRecord, "record"), Cmd("DVR", Icons.Outlined.VideoLibrary, "dvr"), Cmd("Último canal", Icons.Outlined.History, "last_channel"), Cmd("Marcador", Icons.Outlined.Bookmark, "bookmark"),
    Cmd("Botón rojo", Icons.Outlined.Circle, "red"), Cmd("Botón verde", Icons.Outlined.Circle, "green"), Cmd("Botón amarillo", Icons.Outlined.Circle, "yellow"), Cmd("Botón azul", Icons.Outlined.Circle, "blue"),
    Cmd("Abrir HBO Max", Icons.Outlined.OndemandVideo, "launch", "https://play.max.com"), Cmd("Abrir Star+", Icons.Outlined.OndemandVideo, "launch", "https://www.starplus.com"),
    Cmd("Abrir Paramount+", Icons.Outlined.OndemandVideo, "launch", "https://www.paramountplus.com"), Cmd("Abrir Pluto TV", Icons.Outlined.OndemandVideo, "launch", "https://pluto.tv"),
    Cmd("Abrir Apple TV", Icons.Outlined.OndemandVideo, "launch", "https://tv.apple.com"),
)

/** 30 comandos básicos para el PC. */
val PC_CMDS = listOf(
    Cmd("Bloquear", Icons.Outlined.Lock, "lock"), Cmd("Suspender", Icons.Outlined.Bedtime, "sleep"),
    Cmd("Apagar pantalla", Icons.Outlined.DesktopAccessDisabled, "monitor_off"), Cmd("Reiniciar", Icons.Outlined.RestartAlt, "restart", confirm = true),
    Cmd("Apagar", Icons.Outlined.PowerSettingsNew, "shutdown", confirm = true, danger = true), Cmd("Cancelar apagado", Icons.Outlined.Cancel, "cancel_shutdown"),
    Cmd("Vol −", Icons.AutoMirrored.Outlined.VolumeDown, "vol_down"), Cmd("Silencio", Icons.AutoMirrored.Outlined.VolumeOff, "mute"), Cmd("Vol +", Icons.AutoMirrored.Outlined.VolumeUp, "vol_up"),
    Cmd("Anterior", Icons.Outlined.SkipPrevious, "prev"), Cmd("Play / pausa", Icons.Outlined.PlayCircle, "play"), Cmd("Siguiente", Icons.Outlined.SkipNext, "next"),
    Cmd("Escritorio", Icons.Outlined.DesktopWindows, "show_desktop"), Cmd("Cambiar app", Icons.Outlined.SwapHoriz, "switch_app"), Cmd("Cerrar ventana", Icons.Outlined.Close, "close_active"),
    Cmd("Vista de tareas", Icons.AutoMirrored.Outlined.ViewQuilt, "task_view"), Cmd("Captura al móvil", Icons.Outlined.Screenshot, "screenshot"), Cmd("Recorte", Icons.Outlined.ContentCut, "snip"),
    Cmd("Copiar", Icons.Outlined.ContentCopy, "keys", "Control+c"), Cmd("Pegar", Icons.Outlined.ContentPaste, "keys", "Control+v"), Cmd("Deshacer", Icons.AutoMirrored.Outlined.Undo, "keys", "Control+z"),
    Cmd("Pantalla completa", Icons.Outlined.Fullscreen, "keys", "F11"), Cmd("Admin. tareas", Icons.Outlined.Monitor, "task_manager"), Cmd("Explorador", Icons.Outlined.Folder, "explorer"),
    Cmd("Spotify", Icons.Outlined.MusicNote, "open_app_name", "Spotify"), Cmd("Chrome", Icons.Outlined.Public, "open_app_name", "Chrome"), Cmd("Configuración", Icons.Outlined.Settings, "settings"),
    Cmd("Brillo −", Icons.Outlined.BrightnessLow, "brightness_down"), Cmd("Brillo +", Icons.Outlined.BrightnessHigh, "brightness_up"), Cmd("Hacer sonar", Icons.Outlined.NotificationsActive, "ring"),
    // v2.11: más funciones
    Cmd("Dejar de sonar", Icons.Outlined.NotificationsOff, "ring_stop"), Cmd("Hibernar", Icons.Outlined.ModeNight, "hibernate", confirm = true), Cmd("Cerrar sesión", Icons.AutoMirrored.Outlined.Logout, "logoff", confirm = true, danger = true),
    Cmd("Minimizar todo", Icons.Outlined.Minimize, "keys", "Meta+m"), Cmd("Buscar en Windows", Icons.Outlined.Search, "keys", "Meta+s"), Cmd("Ejecutar…", Icons.Outlined.Terminal, "keys", "Meta+r"),
    Cmd("Proyectar pantalla", Icons.Outlined.CastConnected, "keys", "Meta+p"), Cmd("Ajustes rápidos", Icons.Outlined.ToggleOn, "keys", "Meta+a"), Cmd("Notificaciones", Icons.Outlined.Notifications, "keys", "Meta+n"),
    Cmd("Lupa +", Icons.Outlined.ZoomIn, "keys", "Meta+Plus"), Cmd("Lupa −", Icons.Outlined.ZoomOut, "keys", "Meta+Minus"), Cmd("Cerrar lupa", Icons.Outlined.SearchOff, "keys", "Meta+Escape"),
    Cmd("Grabar pantalla", Icons.Outlined.FiberManualRecord, "keys", "Meta+Alt+r"), Cmd("Barra de juegos", Icons.Outlined.SportsEsports, "keys", "Meta+g"), Cmd("Captura en el PC", Icons.Outlined.Screenshot, "keys", "Meta+PrintScreen"),
    Cmd("Nueva pestaña", Icons.Outlined.Tab, "keys", "Control+t"), Cmd("Cerrar pestaña", Icons.Outlined.TabUnselected, "keys", "Control+w"), Cmd("Reabrir pestaña", Icons.Outlined.Restore, "keys", "Control+Shift+t"),
    Cmd("Recargar", Icons.Outlined.Refresh, "keys", "F5"), Cmd("Página atrás", Icons.AutoMirrored.Outlined.ArrowBack, "keys", "Alt+ArrowLeft"), Cmd("Página adelante", Icons.AutoMirrored.Outlined.ArrowForward, "keys", "Alt+ArrowRight"),
    Cmd("Zoom +", Icons.Outlined.Add, "keys", "Control+Plus"), Cmd("Zoom −", Icons.Outlined.Remove, "keys", "Control+Minus"), Cmd("Buscar en página", Icons.Outlined.FindInPage, "keys", "Control+f"),
    Cmd("Guardar", Icons.Outlined.Save, "keys", "Control+s"), Cmd("Seleccionar todo", Icons.Outlined.SelectAll, "keys", "Control+a"), Cmd("Rehacer", Icons.AutoMirrored.Outlined.Redo, "keys", "Control+y"),
    Cmd("Vaciar papelera", Icons.Outlined.DeleteSweep, "empty_bin", confirm = true, danger = true), Cmd("Calculadora", Icons.Outlined.Calculate, "open_app_name", "Calculadora"), Cmd("Bloc de notas", Icons.Outlined.EditNote, "open_app_name", "Bloc de notas"),
    Cmd("Ajustes Wi‑Fi", Icons.Outlined.Wifi, "ms_settings", "network-wifi"), Cmd("Ajustes Bluetooth", Icons.Outlined.Bluetooth, "ms_settings", "bluetooth"), Cmd("Luz nocturna", Icons.Outlined.NightsStay, "ms_settings", "nightlight"),
    Cmd("Pantalla", Icons.Outlined.DisplaySettings, "ms_settings", "display"), Cmd("Sonido", Icons.Outlined.SettingsVoice, "ms_settings", "sound"), Cmd("Windows Update", Icons.Outlined.SystemUpdate, "ms_settings", "windowsupdate"),
)

/** 30 comandos básicos para un teléfono o tablet. */
val PHONE_CMDS = listOf(
    Cmd("Bloquear", Icons.Outlined.Lock, "lock"), Cmd("Menú apagado", Icons.Outlined.PowerSettingsNew, "power"), Cmd("Hacer sonar", Icons.Outlined.NotificationsActive, "ring"),
    Cmd("Dejar de sonar", Icons.Outlined.NotificationsOff, "ring_stop"), Cmd("Linterna", Icons.Outlined.FlashlightOn, "torch"), Cmd("Captura", Icons.Outlined.Screenshot, "screenshot"),
    Cmd("Vol −", Icons.AutoMirrored.Outlined.VolumeDown, "vol_down"), Cmd("Silencio", Icons.AutoMirrored.Outlined.VolumeOff, "mute"), Cmd("Vol +", Icons.AutoMirrored.Outlined.VolumeUp, "vol_up"),
    Cmd("Anterior", Icons.Outlined.SkipPrevious, "prev"), Cmd("Play / pausa", Icons.Outlined.PlayCircle, "play"), Cmd("Siguiente", Icons.Outlined.SkipNext, "next"),
    Cmd("Vibrar / sonar", Icons.Outlined.Vibration, "ringer"), Cmd("No molestar", Icons.Outlined.DoNotDisturbOn, "dnd"), Cmd("Panel volumen", Icons.Outlined.Tune, "volume_panel"),
    Cmd("Inicio", Icons.Outlined.Home, "home"), Cmd("Atrás", Icons.AutoMirrored.Outlined.ArrowBack, "back"), Cmd("Recientes", Icons.Outlined.ViewCarousel, "recents"),
    Cmd("Notificaciones", Icons.Outlined.Notifications, "notifications"), Cmd("Ajustes rápidos", Icons.Outlined.ToggleOn, "quick"), Cmd("Pantalla dividida", Icons.Outlined.VerticalSplit, "split"),
    Cmd("Wi‑Fi", Icons.Outlined.Wifi, "wifi"), Cmd("Bluetooth", Icons.Outlined.Bluetooth, "bluetooth"), Cmd("Cámara", Icons.Outlined.PhotoCamera, "camera"),
    Cmd("Spotify", Icons.Outlined.MusicNote, "open_app_name", "Spotify"), Cmd("YouTube", Icons.Outlined.SmartDisplay, "open_app_name", "YouTube"), Cmd("WhatsApp", Icons.AutoMirrored.Outlined.Chat, "open_app_name", "WhatsApp"),
    Cmd("Brillo −", Icons.Outlined.BrightnessLow, "brightness_down"), Cmd("Brillo +", Icons.Outlined.BrightnessHigh, "brightness_up"), Cmd("Ajustes", Icons.Outlined.Settings, "settings"),
    // v2.11: más funciones
    Cmd("Encender pantalla", Icons.Outlined.LightMode, "wake_screen"), Cmd("Vibrar", Icons.Outlined.Vibration, "vibrate"), Cmd("Volumen máximo", Icons.AutoMirrored.Outlined.VolumeUp, "vol_max"),
    Cmd("Modo silencio", Icons.Outlined.NotificationsPaused, "ringer_silent"), Cmd("Modo sonido", Icons.Outlined.NotificationsActive, "ringer_normal"), Cmd("Girar pantalla auto", Icons.Outlined.ScreenRotation, "rotate"),
    Cmd("Internet", Icons.Outlined.SignalCellularAlt, "internet"), Cmd("Ubicación", Icons.Outlined.LocationOn, "location"), Cmd("Modo avión", Icons.Outlined.AirplanemodeActive, "airplane"),
    Cmd("NFC", Icons.Outlined.Nfc, "nfc"), Cmd("Zona Wi‑Fi y redes", Icons.Outlined.WifiTethering, "hotspot"), Cmd("Ahorro de batería", Icons.Outlined.BatterySaver, "battery_saver"),
    Cmd("Ajustes pantalla", Icons.Outlined.DisplaySettings, "display_settings"), Cmd("Ajustes sonido", Icons.Outlined.SettingsVoice, "sound_settings"), Cmd("Asistente", Icons.Outlined.Mic, "assistant"),
    Cmd("Marcador", Icons.Outlined.Dialpad, "dialer"), Cmd("Temporizador 5 min", Icons.Outlined.Timer, "timer", "300"), Cmd("Temporizador 15 min", Icons.Outlined.Timer, "timer", "900"),
    Cmd("Alarmas", Icons.Outlined.Alarm, "alarms"), Cmd("Maps", Icons.Outlined.Map, "open_app_name", "Maps"), Cmd("Calculadora", Icons.Outlined.Calculate, "open_app_name", "Calcul"),
    Cmd("Galería / Fotos", Icons.Outlined.PhotoLibrary, "open_app_name", "Fotos"), Cmd("Chrome", Icons.Outlined.Public, "open_app_name", "Chrome"), Cmd("Netflix", Icons.Outlined.Movie, "open_app_name", "Netflix"),
    // v2.12: más funciones
    Cmd("Dónde está", Icons.Outlined.MyLocation, "locate"),
    Cmd("Grabar video trasero", Icons.Outlined.Videocam, "video_back", "8"), Cmd("Grabar video frontal", Icons.Outlined.Videocam, "video_front", "8"),
    // v2.18: ~20 funciones nuevas del teléfono/tablet
    Cmd("Almacenamiento", Icons.Outlined.Storage, "storage_settings"), Cmd("Fecha y hora", Icons.Outlined.Event, "date_settings"), Cmd("Opciones de desarrollador", Icons.Outlined.DeveloperMode, "developer_settings"),
    Cmd("Seguridad", Icons.Outlined.Security, "security_settings"), Cmd("Privacidad", Icons.Outlined.PrivacyTip, "privacy_settings"), Cmd("VPN", Icons.Outlined.VpnLock, "vpn_settings"),
    Cmd("Impresión", Icons.Outlined.Print, "print_settings"), Cmd("Sincronización", Icons.Outlined.Sync, "sync_settings"), Cmd("Teclado e idiomas", Icons.Outlined.Keyboard, "input_settings"),
    Cmd("Uso de batería", Icons.Outlined.BatteryChargingFull, "battery_usage"), Cmd("Fondo de pantalla", Icons.Outlined.Wallpaper, "wallpaper"), Cmd("Añadir cuenta", Icons.Outlined.PersonAdd, "add_account"),
    Cmd("Red móvil", Icons.Outlined.NetworkCell, "mobile_network"), Cmd("Administrar apps", Icons.Outlined.Apps, "manage_apps"), Cmd("Acceso a uso", Icons.Outlined.HourglassBottom, "usage_access"),
    Cmd("Idioma del sistema", Icons.Outlined.Translate, "language_settings"), Cmd("Optimización de batería", Icons.Outlined.BatterySaver, "battery_optimization"),
    Cmd("Pantalla 30 s", Icons.Outlined.TimerOff, "screen_timeout_30s"), Cmd("Pantalla 1 min", Icons.Outlined.Timer, "screen_timeout_1m"), Cmd("Pantalla 5 min", Icons.Outlined.Timer, "screen_timeout_5m"),
    Cmd("Activar no molestar", Icons.Outlined.DoNotDisturbOn, "dnd_on"), Cmd("Desactivar no molestar", Icons.Outlined.DoNotDisturbOff, "dnd_off"),
    // v2.18: ~20 apps más, un toque para abrirlas (usa el mismo mecanismo que Spotify/YouTube/WhatsApp de arriba)
    Cmd("Instagram", Icons.Outlined.CameraAlt, "open_app_name", "Instagram"), Cmd("TikTok", Icons.Outlined.MusicVideo, "open_app_name", "TikTok"), Cmd("Facebook", Icons.Outlined.Groups, "open_app_name", "Facebook"),
    Cmd("X", Icons.Outlined.Tag, "open_app_name", "X"), Cmd("Telegram", Icons.AutoMirrored.Outlined.Send, "open_app_name", "Telegram"), Cmd("Messenger", Icons.Outlined.ChatBubble, "open_app_name", "Messenger"),
    Cmd("Gmail", Icons.Outlined.Email, "open_app_name", "Gmail"), Cmd("Outlook", Icons.Outlined.MailOutline, "open_app_name", "Outlook"), Cmd("Drive", Icons.Outlined.Cloud, "open_app_name", "Drive"),
    Cmd("Calendario", Icons.Outlined.CalendarMonth, "open_app_name", "Calendario"), Cmd("Uber", Icons.Outlined.LocalTaxi, "open_app_name", "Uber"), Cmd("Mercado Pago", Icons.Outlined.Payments, "open_app_name", "Mercado Pago"),
    Cmd("Disney+", Icons.Outlined.Movie, "open_app_name", "Disney"), Cmd("Prime Video", Icons.Outlined.OndemandVideo, "open_app_name", "Prime Video"), Cmd("Amazon", Icons.Outlined.ShoppingCart, "open_app_name", "Amazon"),
    Cmd("AliExpress", Icons.Outlined.LocalShipping, "open_app_name", "AliExpress"), Cmd("LinkedIn", Icons.Outlined.Work, "open_app_name", "LinkedIn"), Cmd("Discord", Icons.Outlined.Forum, "open_app_name", "Discord"),
    Cmd("Zoom", Icons.Outlined.VideoCall, "open_app_name", "Zoom"), Cmd("Meet", Icons.Outlined.VideoCameraFront, "open_app_name", "Meet"), Cmd("Play Store", Icons.Outlined.Shop, "open_app_name", "Play Store"),
)

/** Estado legible de una función según el último estado recibido del equipo: (texto, ¿activa?). null si no se conoce. */
fun cmdState(d: Device, c: String): Pair<String, Boolean>? {
    val x = d.status?.sx?.takeIf { d.online } ?: return null
    fun onOff(k: String, yes: String, no: String): Pair<String, Boolean>? = if (x.has(k)) (if (x.optBoolean(k)) yes to true else no to false) else null
    return when (c) {
        "torch" -> onOff("torch", "Encendida", "Apagada")
        "mute" -> onOff("muted", "Silenciado", "Con sonido")
        "vol_up", "vol_down" -> if (x.has("vol")) "${x.optInt("vol")} %" to false else null
        "ringer" -> if (x.has("ring")) listOf("Silencio", "Vibración", "Sonido").getOrElse(x.optInt("ring")) { "" } to (x.optInt("ring") != 2) else null
        "dnd" -> onOff("dnd", "Activado", "Desactivado")
        "wifi" -> onOff("wifi", "Encendido", "Apagado")
        "bluetooth" -> onOff("bt", "Encendido", "Apagado")
        "brightness_up", "brightness_down" -> if (x.has("bri")) "${x.optInt("bri")} %" to false else null
        "play", "pause", "play_only" -> onOff("play", "Reproduciendo", "En pausa")
        "lock" -> onOff("locked", "Bloqueado", "Desbloqueado")
        else -> null
    }
}

/** Resumen del estado actual del equipo, en frases cortas: (texto, ¿activo?). */
fun statePills(d: Device): List<Pair<String, Boolean>> {
    val x = d.status?.sx?.takeIf { d.online } ?: return emptyList()
    return buildList {
        if (x.has("torch")) add(if (x.optBoolean("torch")) "Linterna encendida" to true else "Linterna apagada" to false)
        if (x.has("muted") && x.optBoolean("muted")) add("Sonido silenciado" to true)
        else if (x.has("vol")) add("Volumen ${x.optInt("vol")} %" to false)
        if (x.has("ring")) add(listOf("Modo silencio", "Modo vibración", "Timbre activado")[x.optInt("ring").coerceIn(0, 2)] to (x.optInt("ring") != 2))
        if (x.has("bri")) add("Brillo ${x.optInt("bri")} %" to false)
        if (x.has("dnd")) add(if (x.optBoolean("dnd")) "No molestar activado" to true else "No molestar apagado" to false)
        if (x.has("wifi")) add(if (x.optBoolean("wifi")) "Wi‑Fi encendido" to true else "Wi‑Fi apagado" to false)
        if (x.has("bt")) add(if (x.optBoolean("bt")) "Bluetooth encendido" to true else "Bluetooth apagado" to false)
        if (x.has("screen")) add(if (x.optBoolean("screen")) "Pantalla encendida" to true else "Pantalla apagada" to false)
        if (x.has("locked")) add(if (x.optBoolean("locked")) "Bloqueado" to false else "Desbloqueado" to true)
        if (x.has("play")) add(if (x.optBoolean("play")) "Reproduciendo" to true else "Sin reproducir" to false)
    }
}

/** Sección “Comandos”: solo botones, para el equipo elegido. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CommandsScreen(go: (String) -> Unit) {
    val e = App.engine
    val st by e.state.collectAsStateWithLifecycle()
    val s = LocalSyn.current
    val haptic = LocalHapticFeedback.current
    val on = st.devices.filter { it.online && it.canCmd }
    var sel by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Cmd?>(null) }
    val d = on.firstOrNull { it.id == sel } ?: on.firstOrNull()
    ScreenColumn("Comandos", "Un toque y listo") {
        if (d == null) { SCard { EmptyText("Conecta tu PC, teléfono o tablet para ver sus comandos.") }; TvShortcuts(go); return@ScreenColumn }
        DevicePicker(on, d.id) { sel = it }
        ControlBanner(d.id, d)
        statePills(d).takeIf { it.isNotEmpty() }?.let { pills ->
            SCard {
                STitle(Icons.Outlined.Info, "Estado de ${d.name}")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    pills.forEach { (t, on) ->
                        Row(Modifier.clip(CircleShape).background(s.surface2).padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(if (on) Color(0xFF34D399) else s.muted))
                            Spacer(Modifier.width(6.dp))
                            Text(t, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
        val cmds = if (d.platform == "windows") PC_CMDS else PHONE_CMDS
        fun run(c: Cmd) {
            if (c.confirm) { confirm = c; return }
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            e.sendCmd(d.id, c.c, c.arg)
        }
        cmds.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { c ->
                    Column(Modifier.weight(1f).height(92.dp).clip(s.shapeSm).background(s.surface).clickable { run(c) }.padding(6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(c.icon, c.label, tint = if (c.danger) Color(0xFFF87171) else s.accent, modifier = Modifier.size(26.dp))
                        Spacer(Modifier.height(6.dp))
                        Text(c.label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        cmdState(d, c.c)?.let { (t, on) -> Text(t, style = MaterialTheme.typography.labelSmall, color = if (on) s.accent else s.muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
        SBtn("Más funciones de ${d.name}", Modifier.fillMaxWidth(), Icons.Outlined.Widgets) { go("ctl:${d.id}") }
        TvShortcuts(go)
    }
    confirm?.let { c ->
        AlertDialog(onDismissRequest = { confirm = null }, containerColor = s.surface, title = { Text("¿${c.label} ${d?.name ?: ""}?") },
            text = { Text("Se hará en 10 segundos. Puedes usar “Cancelar apagado”.") },
            confirmButton = { SBtn(c.label, primary = true) { d?.let { e.sendCmd(it.id, c.c, c.arg) }; confirm = null } },
            dismissButton = { SBtn("Cancelar") { confirm = null } })
    }
}
