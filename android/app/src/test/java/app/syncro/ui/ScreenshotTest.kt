package app.syncro.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import app.syncro.App
import app.syncro.core.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Renderiza cada pantalla con datos de ejemplo: detecta errores de composición y genera capturas para revisar el diseño. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h1400dp-xxhdpi")
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun demo() {
        val now = System.currentTimeMillis() / 1000
        App.engine.debugState {
            it.copy(
                devices = listOf(
                    Device("pc1", "PC de Jeremías", "windows", "PC", true, DevStatus(-1, true, 210L shl 30, 475L shl 30, 41, "lan"), listOf("192.168.1.20", "100.84.10.2"), now,
                        true, true, true, rtt = 4, via = "lan", ver = "1.1.0", canCmd = true, displays = 2, canWake = true),
                    Device("tab1", "Galaxy Tab S9", "android", "Samsung SM-X710 (Tablet)", true, DevStatus(12, false, 38L shl 30, 128L shl 30, 55, "wifi", "100.70.1.9"), listOf("100.70.1.9"), now,
                        true, true, false, rtt = 63, via = "tailscale", ver = "1.1.0", canCmd = true),
                    Device("ph2", "Teléfono antiguo", "android", "Motorola", false, null, listOf("192.168.1.33"), now - 7200, true, true, false),
                ),
                clip = listOf(ClipItem("https://www.youtube.com/watch?v=dQw4w9WgXcQ", "PC de Jeremías", now - 30), ClipItem("Reunión a las 18:30 en la sala 4", "Galaxy Tab S9", now - 600)),
                notifs = listOf(NotifItem("k1", "WhatsApp", "Ana", "¿Llegas a la reunión?", "Galaxy Tab S9", "tab1", now - 60, listOf(NotifAction(0, "Responder", true), NotifAction(1, "Marcar como leído", false)))),
                transfers = listOf(
                    Transfer("s1", false, "Informe final.pdf", "PC de Jeremías", 24L shl 20, 11L shl 20, "run", ts = now, speed = 18L shl 20),
                    Transfer("r1", true, "Fotos vacaciones.zip", "PC de Jeremías", 380L shl 20, 380L shl 20, "ok", ts = now - 300, verified = true)),
                handoffs = listOf(Handoff("Cómo funciona WireGuard", "https://example.com/wg", "PC de Jeremías", now - 120, 0)),
                update = UpdateInfo("1.2.0", 4, "Mejoras de rendimiento y nuevas acciones rápidas.", "2026-11-20", "", 0),
            )
        }
    }

    private fun shot(name: String, preset: String = "aurora", content: @Composable () -> Unit) {
        ThemeStore.update { ThemeConfig(preset = preset) }
        demo()
        rule.setContent { SyncroTheme { ThemedBackground { Box(Modifier.fillMaxSize()) { content() } } } }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1500)
        val view = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bmp))
        val dir = File("build/shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun home() = shot("01_inicio") { HomeScreen {} }
    @Test fun homeArena() = shot("02_inicio_arena", "arena") { HomeScreen {} }
    @Test fun devices() = shot("03_equipos") { DevicesScreen {} }
    @Test fun files() = shot("04_archivos", "grafito") { FilesScreen() }
    @Test fun clip() = shot("05_portapapeles", "terminal") { ClipScreen() }
    @Test fun notifs() = shot("06_notificaciones") { NotifsScreen() }
    @Test fun custom() = shot("07_personalizar") { CustomizeScreen() }
    @Test fun settings() = shot("08_ajustes") { SettingsScreen() }
    @Test fun onboarding() = shot("09_bienvenida") { Onboarding {} }
    @Test fun lock() = shot("10_bloqueo", "arena") { LockScreen {} }
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
    @Test fun tabletHome() = shot("40_tablet_inicio") { AppShell("home") }
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
    @Test fun tabletPair() = shot("41_tablet_vincular") { AppShell("pair") }
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
    @Test fun tabletTwoPane() = shot("42_tablet_dos_paneles") { AppShell("ctl:tab1") }
    @Test fun syncScreen() = shot("43_carpeta_sincronizada") { SyncScreen() }
    @Test fun shell() = shot("11_app_completa") { AppShell("home") }
    private fun extra() = App.engine.debugState {
        it.copy(apps = mapOf("pc1" to listOf("Spotify", "Google Chrome", "Discord", "Steam", "Visual Studio Code", "Word", "Excel", "VLC").map { n -> RemoteApp(n, n) },
            "tab1" to listOf("YouTube", "Spotify", "WhatsApp", "Netflix", "Cámara", "Chrome").map { n -> RemoteApp(n, n) }),
            wins = mapOf("pc1" to listOf(RemoteWin("1", "Informe final.docx - Word", "WINWORD.EXE"), RemoteWin("2", "Spotify Premium", "Spotify.exe"))),
            media = mapOf("tab1" to MediaInfo("Blinding Lights", "The Weeknd", "Spotify", true, 0, 200000)))
    }

    private fun v2() = App.engine.debugState { st -> val now = System.currentTimeMillis() / 1000
        st.copy(devices = st.devices.map { it.copy(canRpc = true, perms = if (it.id == "tab1") mapOf("files" to false) else emptyMap()) },
            x = ExtData(routines = listOf(ARoutine("r1", "Modo película", "🎬", listOf(AStep("pc1", "brightness_down"), AStep("local", "mute"), AStep("pc1", "open_app_name", "Netflix")))),
                triggers = listOf(ATrigger("t1", "time", "22:00", routine = "r1"), ATrigger("t2", "peer_battery", "tab1", 20, "r1")),
                buttons = listOf(AButton("b1", "Bloquear PC", "🔒", kind = "cmd", dev = "pc1", arg = "lock")), favs = listOf("b1"),
                readLater = listOf(RLItem("1", "https://example.com/articulo", "Cómo funciona WireGuard", "Una guía corta sobre túneles y claves.", ts = now, from = "PC de Jeremías"), RLItem("2", "https://example.com/b", "Receta de pan", ts = now - 100, done = true))),
            activity = listOf(ActItem(now - 30, "PC de Jeremías", "ver pantalla", ""), ActItem(now - 200, "PC de Jeremías", "control", "toques y teclado"), ActItem(now - 900, "Galaxy Tab S9", "denegado", "fs_list")),
            controlling = listOf("PC de Jeremías")) }
    @Test fun routines() { shot("20_rutinas") { v2(); RoutinesScreen() } }
    @Test fun later() { shot("21_leer_despues") { v2(); LaterScreen() } }
    @Test fun pad() { shot("22_mando") { v2(); PresenterScreen() } }
    @Test fun voice() { shot("23_voz") { v2(); VoiceScreen {} } }
    @Test fun activity() { shot("24_actividad") { v2(); ActivityScreen() } }
    @Test fun explorer() { shot("25_explorador") { v2(); ExplorerScreen() } }
    @Test fun diag() { shot("26_diagnostico") { v2(); DiagScreen() } }
    @Test fun health() { shot("27_salud") { v2(); HealthScreen() } }
    @Test fun settingsEn() { shot("28_ajustes_en") { v2(); App.engine.debugState { it.copy(x = it.x.copy(lang = "en")) }; I18n.lang = "en"; CommandsScreen {} }; I18n.lang = "es" }
    @Test fun more() = shot("30_mas") { MoreScreen {} }
    @Test fun photoScreen() { shot("31_foto") { v2(); PhotoScreen() } }
    @Test fun tvScreen() {
        val d = java.io.File.createTempFile("tvshot", "").let { it.delete(); it.mkdirs(); it }
        java.io.File(d, "tvs.json").writeText("""[{"id":"tvA","name":"TV living","host":"192.168.1.50","paired":true},{"id":"tvB","name":"TV pieza","host":"192.168.1.51","paired":false}]""")
        app.syncro.core.Tv.init(d, force = true)
        shot("32_tv") { v2(); TvScreen() }
    }
    @Test fun tvRemote() {
        val d = java.io.File.createTempFile("tvshot", "").let { it.delete(); it.mkdirs(); it }
        java.io.File(d, "tvs.json").writeText("""[{"id":"tvA","name":"TV living","host":"192.168.1.50","paired":true,"mac":"AA:BB:CC:DD:EE:FF"}]""")
        app.syncro.core.Tv.init(d, force = true)
        shot("33_tvremote") { v2(); TvRemoteScreen("tvA") {} }
    }
    @Test fun favWidget() {
        App.engine.extUpdate { d -> d.copy(buttons = listOf(app.syncro.core.AButton("b1", "Linterna", "🔦", kind = "cmd", dev = "tab1", arg = "torch")), favs = listOf("b1")) }
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val mgr = android.appwidget.AppWidgetManager.getInstance(ctx)
        val id = org.robolectric.Shadows.shadowOf(mgr).createWidget(app.syncro.svc.SyncroFavWidget::class.java, app.syncro.R.layout.widget_favs)
        app.syncro.svc.SyncroFavWidget.render(ctx, mgr, intArrayOf(id))
        val v = org.robolectric.Shadows.shadowOf(mgr).getViewFor(id)
        assertEquals("🔦\nLinterna", (v.findViewById<android.widget.TextView>(app.syncro.R.id.f1)).text.toString())
        assertEquals(android.view.View.INVISIBLE, v.findViewById<android.view.View>(app.syncro.R.id.f2).visibility)
    }

    @Test fun allWidgets() {
        demo()
        App.engine.debugState { st -> st.copy(devices = st.devices.map { if (it.id == "tab1") it.copy(canCmd = true, status = it.status?.copy(sx = app.syncro.core.StableJson("""{"torch":true,"vol":60,"muted":false}"""))) else it }) }
        App.engine.extUpdate { d -> d.copy(routines = listOf(app.syncro.core.ARoutine("r1", "Modo película", "🎬"), app.syncro.core.ARoutine("r2", "Dormir", "🌙")),
            readLater = listOf(app.syncro.core.RLItem("x", "https://example.com/articulo", "Un artículo para leer", ts = 1))) }
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val mgr = android.appwidget.AppWidgetManager.getInstance(ctx)
        val sh = org.robolectric.Shadows.shadowOf(mgr)
        val dir = java.io.File("build/shots").apply { mkdirs() }
        app.syncro.svc.Widgets.ALL.forEachIndexed { n, mk ->
            val w = mk()
            val layout = if (w.view(ctx) is app.syncro.svc.WView.Grid) app.syncro.R.layout.widget_favs else app.syncro.R.layout.widget_lines
            val id = sh.createWidget(w.javaClass, layout)
            app.syncro.svc.Widgets.render(ctx, w, mgr, intArrayOf(id))
            val v = sh.getViewFor(id)
            val title = v.findViewById<android.widget.TextView>(app.syncro.R.id.title).text.toString()
            assertTrue("título vacío en ${w.javaClass.simpleName}", title.isNotBlank())
            v.measure(android.view.View.MeasureSpec.makeMeasureSpec(900, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED))
            v.layout(0, 0, v.measuredWidth, v.measuredHeight)
            val bmp = Bitmap.createBitmap(v.measuredWidth, maxOf(1, v.measuredHeight), Bitmap.Config.ARGB_8888)
            bmp.eraseColor(0xFF111827.toInt()); v.draw(android.graphics.Canvas(bmp))
            java.io.File(dir, "w%02d_%s.png".format(n, w.javaClass.simpleName)).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        // acción «copiar» del widget de portapapeles
        app.syncro.svc.WidgetAct().onReceive(ctx, android.content.Intent("app.syncro.W.copy").putExtra("a", "texto de prueba"))
        assertEquals("texto de prueba", ctx.getSystemService(android.content.ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text.toString())
    }

    @Config(sdk = [34], qualifiers = "w411dp-h2600dp-xxhdpi")
    @Test fun homeAllWidgets() = shot("44_inicio_todos") {
        androidx.compose.runtime.remember {
        App.engine.extUpdate { d -> d.copy(routines = listOf(app.syncro.core.ARoutine("r1", "Modo película", "🎬"), app.syncro.core.ARoutine("r2", "Dormir", "🌙")),
            buttons = listOf(app.syncro.core.AButton("b1", "Linterna", "🔦", kind = "cmd", dev = "tab1", arg = "torch")), favs = listOf("b1")) }
        App.engine.debugState { st -> st.copy(devices = st.devices.map { if (it.id == "tab1") it.copy(canCmd = true, status = it.status?.copy(sx = app.syncro.core.StableJson("""{"torch":true,"vol":60,"muted":false,"ring":2}"""))) else it }) }
        ThemeStore.update { c -> c.copy(homeTitle = "Hola, Jeremías", widgets = ThemeConfig.defaultWidgets().filter { it.id in setOf("photo", "favs", "routines", "state", "shortcuts", "battery", "security", "note") }.map { it.copy(on = true, opt = if (it.id == "state") "tab1" else it.opt) }) }
        0 }
        HomeScreen {}
    }

    @Test fun commandsState() = shot("33_comandos_estado") {
        App.engine.debugState { st -> st.copy(devices = st.devices.map { if (it.id == "tab1") it.copy(canControl = false, status = it.status?.copy(sx = app.syncro.core.StableJson("""{"torch":true,"vol":60,"muted":false,"ring":1,"bri":45,"dnd":false,"wifi":true,"bt":false,"screen":true,"locked":false}"""))) else it.copy(online = false) }) }
        CommandsScreen {}
    }
    @Test fun commandsPc() = shot("15_comandos_pc") { CommandsScreen {} }
    @Test fun commandsPhone() = shot("16_comandos_tablet_sin_accesibilidad") {
        App.engine.debugState { st -> st.copy(devices = st.devices.map { if (it.id == "tab1") it.copy(canControl = false) else it.copy(online = it.id == "tab1") }) }
        CommandsScreen {}
    }
    @Test fun controlPc() = shot("13_funciones_pc") { extra(); ControlScreen("pc1", {}) {} }
    @Test fun controlPhone() = shot("14_funciones_tablet") { extra(); ControlScreen("tab1", {}) {} }
    @Test fun viewer() {
        val bmp = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(bmp).apply {
            drawColor(android.graphics.Color.rgb(20, 60, 110))
            val p = android.graphics.Paint().apply { color = android.graphics.Color.WHITE; textSize = 90f }
            drawText("Escritorio del PC", 560f, 560f, p)
        }
        val out = java.io.ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.JPEG, 80, out)
        App.engine.frames.tryEmit(out.toByteArray())
        shot("12_control_remoto") {
            App.engine.debugState { it.copy(viewDisplays = 2) }
            RemoteViewer("pc1") {}
            androidx.compose.runtime.LaunchedEffect(Unit) { App.engine.frames.emit(out.toByteArray()); App.engine.debugState { it.copy(viewDisplays = 2) } }
        }
    }
}
