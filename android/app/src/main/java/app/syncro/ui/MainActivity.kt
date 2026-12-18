package app.syncro.ui

import android.Manifest
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.togetherWith
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.syncro.App
import app.syncro.svc.SyncroService

data class Dest(val id: String, val label: String, val icon: ImageVector)

val DESTS = listOf(
    Dest("home", "Inicio", Icons.Outlined.Home), Dest("cmds", "Comandos", Icons.Outlined.Gamepad), Dest("devices", "Equipos", Icons.Outlined.Devices),
    Dest("files", "Archivos", Icons.Outlined.FolderOpen), Dest("clip", "Portapapeles", Icons.Outlined.ContentPaste),
    Dest("cont", "Continuidad", Icons.Outlined.Sync), Dest("notifs", "Notificaciones", Icons.Outlined.Notifications),
    Dest("remote", "Control remoto", Icons.AutoMirrored.Outlined.ScreenShare), Dest("fs", "Explorador", Icons.Outlined.Folder),
    Dest("gallery", "Galería", Icons.Outlined.Image), Dest("health", "Salud", Icons.Outlined.MonitorHeart), Dest("routines", "Rutinas", Icons.Outlined.Bolt),
    Dest("later", "Leer después", Icons.Outlined.BookmarkBorder), Dest("pad", "Mando", Icons.Outlined.Slideshow), Dest("voice", "Voz y búsqueda", Icons.Outlined.Mic),
    Dest("security", "Seguridad", Icons.Outlined.Security), Dest("activity", "Actividad", Icons.Outlined.History), Dest("diag", "Diagnóstico", Icons.Outlined.HealthAndSafety), Dest("photo", "Foto", Icons.Outlined.PhotoCamera), Dest("tv", "Televisor", Icons.Outlined.Tv), Dest("tvr", "Control TV", Icons.Outlined.SettingsRemote), Dest("sync", "Sincronizar", Icons.Outlined.FolderShared), Dest("pair", "Vincular", Icons.Outlined.QrCodeScanner),
    Dest("style", "Personalizar", Icons.Outlined.Palette), Dest("settings", "Ajustes", Icons.Outlined.Settings),
    Dest("applock", "Apps ocultas", Icons.Outlined.VisibilityOff),
)
val BOTTOM = listOf("home", "cmds", "devices", "files", "more")

/** Secciones del menú «Más» y de la barra lateral: título, destinos y una línea de descripción. */
val NAV_GROUPS: List<Pair<String, List<String>>> = listOf(
    "Compartir" to listOf("sync", "clip", "notifs", "cont", "later", "fs", "gallery"),
    "Controlar" to listOf("tvr", "remote", "pad", "photo", "tv", "voice"),
    "Automatizar" to listOf("routines"),
    "Equipos y conexión" to listOf("pair", "health", "activity", "diag"),
    "Seguridad y privacidad" to listOf("security", "applock"),
    "Aplicación" to listOf("style", "settings"),
)
val NAV_HINT = mapOf(
    "clip" to "Texto e imágenes entre equipos", "notifs" to "Avisos de tus otros equipos", "cont" to "Sigue en otro equipo lo que abres",
    "later" to "Enlaces guardados para después", "fs" to "Carpetas de tus otros equipos", "gallery" to "Fotos de tus otros equipos",
    "remote" to "Ver y controlar otro equipo", "pad" to "Mando para presentaciones", "photo" to "Cámara trasera o frontal, sin avisos", "tv" to "Añadir, emparejar y revisar tus TV", "tvr" to "Control remoto completo de tu Android TV", "sync" to "Una carpeta igual en el teléfono y el PC",
    "voice" to "Órdenes por voz y búsqueda", "routines" to "Acciones automáticas y disparadores",
    "security" to "Quién puede conectarse, permisos y revocar", "pair" to "Añadir un equipo nuevo", "health" to "Batería, espacio y estado", "activity" to "Quién hizo qué en tus equipos",
    "diag" to "Revisar la conexión", "style" to "Temas, colores y widgets", "settings" to "Permisos, privacidad y actualizaciones",
    "applock" to "Pide huella o PIN para abrir ciertas apps en este teléfono",
)

class MainActivity : androidx.fragment.app.FragmentActivity() {
    private val locked = mutableStateOf(false)

    override fun onStart() {
        super.onStart()
        if (AppLock.needed(this)) locked.value = true
    }

    override fun onStop() {
        super.onStop()
        if (!locked.value) AppLock.touch(this)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        val pp = getSharedPreferences("app", MODE_PRIVATE)
        if (code == 1 && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED && !pp.getBoolean("askedBg", false)) {
            pp.edit().putBoolean("askedBg", true).apply()
            requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 2)
        }
    }

    fun unlock() = AppLock.prompt(this, "Desbloquear Syncro") { locked.value = false; AppLock.touch(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        SyncroService.start(this)
        val need = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            need += Manifest.permission.POST_NOTIFICATIONS
        val pp = getSharedPreferences("app", MODE_PRIVATE)
        if (!pp.getBoolean("askedLoc", false) && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            need += Manifest.permission.ACCESS_FINE_LOCATION; need += Manifest.permission.ACCESS_COARSE_LOCATION
            pp.edit().putBoolean("askedLoc", true).apply()
        }
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 1)
        val start = intent?.getStringExtra("route") ?: "home"
        setContent {
            SyncroTheme {
                ThemedBackground {
                    val onboarded = remember { mutableStateOf(getSharedPreferences("app", MODE_PRIVATE).getBoolean("onboarded", false)) }
                    when {
                        locked.value -> LockScreen { unlock() }
                        !onboarded.value -> Onboarding { getSharedPreferences("app", MODE_PRIVATE).edit().putBoolean("onboarded", true).apply(); onboarded.value = true }
                        else -> AppShell(start)
                    }
                }
            }
        }
        if (locked.value) window.decorView.post { unlock() }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) runCatching {
            // Con la app en primer plano también podemos leer el portapapeles.
            if (!locked.value) app.syncro.svc.ClipUtil.readAndSend(this)
        }
    }
}

@Composable
fun AppShell(start: String) {
    val e = App.engine
    val st by e.state.collectAsStateWithLifecycle()
    val s = LocalSyn.current
    var route by rememberSaveable { mutableStateOf(start) }
    val wide = LocalConfiguration.current.screenWidthDp >= 720
    val ctx = LocalContext.current

    I18n.lang = st.x.lang
    val tts = remember { arrayOfNulls<android.speech.tts.TextToSpeech>(1) }
    DisposableEffect(Unit) { onDispose { tts[0]?.shutdown() } }
    LaunchedEffect(st.toast) { st.toast?.let { t ->
        Toast.makeText(ctx, t, Toast.LENGTH_SHORT).show()
        if (st.x.speak) { if (tts[0] == null) tts[0] = android.speech.tts.TextToSpeech(ctx) { r -> if (r == 0) tts[0]?.language = java.util.Locale.forLanguageTag(st.x.lang) }
            tts[0]?.speak(t, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "syncro") }
        e.consumeToast() } }
    BackHandler(route != "home") { if (route.startsWith("view:")) e.viewStop(); route = "home" }

    // Pantalla de control remoto a pantalla completa.
    if (route.startsWith("view:")) { RemoteViewer(route.removePrefix("view:")) { e.viewStop(); route = "remote" }; PromptDialogs(); return }
    if (route.startsWith("ctl:") && !wide) {
        Box(Modifier.fillMaxSize()) {
            ControlScreen(route.removePrefix("ctl:"), { route = "devices" }) { route = it }
            Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) { CmdFeedback() }
        }
        PromptDialogs(); return
    }

    val go: (String) -> Unit = { route = it }
    Row(Modifier.fillMaxSize()) {
        if (wide) {
            // Ancho fijo: antes el riel con scroll ocupaba toda la pantalla y el contenido quedaba con ancho 0 (tablet).
            Surface(color = s.surface, modifier = Modifier.fillMaxHeight().width(88.dp)) {
              Column(Modifier.fillMaxHeight().statusBarsPadding().verticalScrollable().padding(bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(24.dp))
                Logo(); Spacer(Modifier.height(12.dp))
                (BOTTOM.dropLast(1).map { listOf(it) } + NAV_GROUPS.map { it.second }).forEachIndexed { gi, ids ->
                    if (gi >= BOTTOM.size - 1) HorizontalDivider(Modifier.padding(horizontal = 14.dp, vertical = 4.dp), color = s.line)
                    ids.mapNotNull { id -> DESTS.firstOrNull { it.id == id } }.forEach { d ->
                    NavigationRailItem(selected = route == d.id || (d.id == "tvr" && route.startsWith("tvr")) || (d.id == "devices" && route.startsWith("ctl:")), onClick = { route = d.id }, icon = { Icon(d.icon, null) },
                        label = { Text(d.label, fontSize = 10.sp, maxLines = 1) },
                        colors = NavigationRailItemDefaults.colors(selectedIconColor = s.onAccent, indicatorColor = s.accent,
                            unselectedIconColor = s.muted, selectedTextColor = s.text, unselectedTextColor = s.muted))
                    }
                }
              }
            }
        }
        Scaffold(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            bottomBar = {
                if (!wide) NavigationBar(containerColor = s.surface) {
                    BOTTOM.forEach { id ->
                        val d = DESTS.firstOrNull { it.id == id } ?: Dest("more", "Más", Icons.Outlined.Apps)
                        val sel = route == id || (id == "more" && route !in BOTTOM)
                        NavigationBarItem(selected = sel, onClick = { route = id }, icon = { Icon(d.icon, null) }, label = { Text(d.label) },
                            colors = NavigationBarItemDefaults.colors(selectedIconColor = s.onAccent, indicatorColor = s.accent,
                                unselectedIconColor = s.muted, selectedTextColor = s.text, unselectedTextColor = s.muted))
                    }
                }
            },
        ) { pad ->
            val rm = st.x.reducedMotion // Animación #3 del plan 360: apaga las transiciones propias de Syncro
            androidx.compose.animation.AnimatedContent(route, Modifier.padding(pad).fillMaxSize(), label = "ruta", transitionSpec = {
                if (rm) androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(0)).togetherWith(androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(0)))
                else (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)) +
                    androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(220)) { it / 24 })
                    .togetherWith(androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120)))
            }) { route ->
                if (route.startsWith("ctl:")) {
                    // Tablet: lista de equipos a la izquierda y control del elegido a la derecha (dos paneles).
                    Row(Modifier.fillMaxSize()) {
                        Box(Modifier.width(380.dp).fillMaxHeight()) { DevicesScreen(go) }
                        VerticalDivider(color = s.line)
                        Box(Modifier.weight(1f).fillMaxHeight()) { ControlScreen(route.removePrefix("ctl:"), { go("devices") }, go) }
                    }
                    return@AnimatedContent
                }
                if (route.startsWith("tvr")) { TvRemoteScreen(route.removePrefix("tvr").removePrefix(":"), go); return@AnimatedContent }
                when (route) {
                    "home" -> HomeScreen(go)
                    "cmds" -> CommandsScreen(go)
                    "devices" -> DevicesScreen(go)
                    "files" -> FilesScreen()
                    "clip" -> ClipScreen()
                    "cont" -> ContinuityScreen()
                    "notifs" -> NotifsScreen()
                    "remote" -> RemoteList(go)
                    "fs" -> ExplorerScreen()
                    "gallery" -> GalleryScreen()
                    "health" -> HealthScreen()
                    "routines" -> RoutinesScreen()
                    "later" -> LaterScreen()
                    "pad" -> PresenterScreen()
                    "voice" -> VoiceScreen(go)
                    "activity" -> ActivityScreen()
                    "security" -> SecurityScreen()
                    "diag" -> DiagScreen()
                    "photo" -> PhotoScreen()
                    "tv" -> TvScreen(go)
                    "sync" -> SyncScreen()
                    "pair" -> PairScreen()
                    "style" -> CustomizeScreen()
                    "settings" -> SettingsScreen()
                    "applock" -> AppLockScreen()
                    else -> MoreScreen(go)
                }
            }
        }
    }
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 80.dp), contentAlignment = Alignment.BottomCenter) { CmdFeedback() }
    ControlLiveBanner()
    PromptDialogs()
}

/** Aviso permanente cuando otro equipo controla este teléfono, con botón de pánico. */
@Composable
fun ControlLiveBanner() {
    val st by App.engine.state.collectAsStateWithLifecycle()
    if (st.controlling.isEmpty()) return
    Box(Modifier.fillMaxSize().statusBarsPadding().padding(8.dp), contentAlignment = Alignment.TopCenter) {
        Row(Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(24.dp)).background(Color(0xFFB91C1C)).padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("● ${st.controlling.joinToString(", ")} controla este teléfono", color = Color.White, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.width(8.dp))
            Text("CORTAR", color = Color(0xFFB91C1C), style = MaterialTheme.typography.labelMedium, modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp)).background(Color.White).clickable { App.engine.panic() }.padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }
}

@Composable
fun Logo() {
    val s = LocalSyn.current
    androidx.compose.foundation.Canvas(Modifier.size(34.dp)) {
        val r = size.minDimension * 0.27f; val w = size.minDimension * 0.1f
        drawCircle(s.accent, r, center.copy(x = center.x - r * 0.55f), style = androidx.compose.ui.graphics.drawscope.Stroke(w))
        drawCircle(s.accent2, r, center.copy(x = center.x + r * 0.55f), style = androidx.compose.ui.graphics.drawscope.Stroke(w))
    }
}

@Composable
fun MoreScreen(go: (String) -> Unit) {
    val s = LocalSyn.current
    ScreenColumn("Más", "Todas las funciones de Syncro") {
        NAV_GROUPS.forEach { (title, ids) ->
            Text(title.uppercase(), style = MaterialTheme.typography.labelMedium, color = s.muted, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
            SCard {
                ids.mapNotNull { id -> DESTS.firstOrNull { it.id == id } }.forEachIndexed { i, d ->
                    if (i > 0) HorizontalDivider(color = s.line)
                    Row(Modifier.fillMaxWidth().clickable { go(d.id) }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(d.icon, null, tint = s.accent, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(d.label, style = MaterialTheme.typography.titleMedium)
                            NAV_HINT[d.id]?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = s.muted) }
                        }
                        Icon(Icons.Outlined.ChevronRight, null, tint = s.muted)
                    }
                }
            }
        }
    }
}

@Composable
fun PromptDialogs() {
    val e = App.engine
    val st by e.state.collectAsStateWithLifecycle()
    val s = LocalSyn.current
    st.prompts.firstOrNull()?.let { p ->
        AlertDialog(onDismissRequest = {}, containerColor = s.surface,
            title = { Text("Solicitud de vinculación") },
            text = {
                Column {
                    Text("${p.name} quiere vincularse. Acepta solo si este código aparece también en ese equipo.")
                    Text(p.code, fontFamily = FontFamily.Monospace, fontSize = 34.sp, color = s.accent, textAlign = TextAlign.Center,
                        letterSpacing = 6.sp, modifier = Modifier.fillMaxWidth().padding(top = 16.dp))
                }
            },
            confirmButton = { SBtn("Aceptar", primary = true) { e.answerPrompt(p.id, true) } },
            dismissButton = { SBtn("Rechazar") { e.answerPrompt(p.id, false) } })
    }
    st.pairCode?.let { code ->
        AlertDialog(onDismissRequest = {}, containerColor = s.surface, title = { Text("Confirma en el otro equipo") },
            text = {
                Column {
                    Text("Comprueba que este código aparece también allí y acéptalo.")
                    Text(code, fontFamily = FontFamily.Monospace, fontSize = 34.sp, color = s.accent, textAlign = TextAlign.Center,
                        letterSpacing = 6.sp, modifier = Modifier.fillMaxWidth().padding(top = 16.dp))
                }
            }, confirmButton = {})
    }
}

@Composable
fun ScreenColumn(title: String, sub: String? = null, trailing: @Composable (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val s = LocalSyn.current
    // En tablet el contenido no se estira más de ~1000 dp: se centra (líneas legibles, tarjetas proporcionadas).
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Column(
        Modifier.widthIn(max = 1000.dp).fillMaxSize().verticalScrollable().statusBarsPadding().padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(s.gap),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.headlineMedium)
                if (sub != null) Text(sub, style = MaterialTheme.typography.bodyMedium, color = s.muted)
            }
            trailing?.invoke()
        }
        content()
        Spacer(Modifier.height(24.dp))
    }
    }
}

@Composable
fun Modifier.verticalScrollable(): Modifier = this.verticalScroll(rememberScrollState())

@Composable
fun EmptyText(t: String) { Text(t, color = LocalSyn.current.muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 6.dp)) }

@Composable
fun clickableRow(onClick: () -> Unit) = Modifier.fillMaxWidth().clickable(onClick = onClick)

@Composable
fun Dot(on: Boolean) { val s = LocalSyn.current; Box(Modifier.size(8.dp).background(if (on) s.accent else s.muted, androidx.compose.foundation.shape.CircleShape)) }
