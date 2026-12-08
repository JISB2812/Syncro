package app.syncro.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

data class Palette(
    val name: String, val bg: Int, val surface: Int, val surface2: Int, val line: Int, val text: Int, val muted: Int,
    val accent: Int, val accent2: Int, val onAccent: Int, val radius: Int, val font: String, val bgStyle: String,
) {
    fun get(k: String) = when (k) {
        "bg" -> bg; "surface" -> surface; "surface2" -> surface2; "line" -> line; "text" -> text; "muted" -> muted
        "accent" -> accent; "accent2" -> accent2; else -> onAccent
    }
    fun with(k: String, v: Int) = when (k) {
        "bg" -> copy(bg = v); "surface" -> copy(surface = v); "surface2" -> copy(surface2 = v); "line" -> copy(line = v)
        "text" -> copy(text = v); "muted" -> copy(muted = v); "accent" -> copy(accent = v); "accent2" -> copy(accent2 = v)
        else -> copy(onAccent = v)
    }
}

private fun c(s: String) = android.graphics.Color.parseColor(s)

val PRESETS = linkedMapOf(
    "aurora" to Palette("Aurora", c("#0E1020"), c("#161931"), c("#1F2342"), c("#2A2F55"), c("#E8E9F5"), c("#8C90B3"), c("#22D3EE"), c("#A78BFA"), c("#0E1020"), 18, "sans", "glow"),
    "grafito" to Palette("Grafito", c("#F4F4F2"), c("#FFFFFF"), c("#EEEEEC"), c("#DDDDDA"), c("#111111"), c("#6B6B68"), c("#111111"), c("#6B6B68"), c("#FFFFFF"), 12, "sans", "solid"),
    "terminal" to Palette("Terminal", c("#050505"), c("#0D0D0D"), c("#161616"), c("#262626"), c("#D9D9D9"), c("#7A7A7A"), c("#B6F23A"), c("#5EEAD4"), c("#050505"), 6, "mono", "grid"),
    "arena" to Palette("Arena", c("#FBF3EA"), c("#FFFFFF"), c("#F5E9DC"), c("#EAD9C6"), c("#3B2A22"), c("#8A7363"), c("#E0674A"), c("#F2A65A"), c("#FFFFFF"), 22, "rounded", "dots"),
    // v2.12: 4 temas nuevos
    "oceano" to Palette("Océano", c("#071A24"), c("#0D2733"), c("#123342"), c("#1C4458"), c("#E3F2F7"), c("#7FA8B8"), c("#2DD4BF"), c("#38BDF8"), c("#071A24"), 16, "sans", "glow"),
    "bosque" to Palette("Bosque", c("#0E1A10"), c("#152516"), c("#1D331F"), c("#2A4A2D"), c("#E7F3E6"), c("#8CAE8E"), c("#84CC16"), c("#34D399"), c("#0E1A10"), 14, "rounded", "solid"),
    "lava" to Palette("Lava", c("#1A0C08"), c("#24120C"), c("#331A11"), c("#4A2718"), c("#FBEAE3"), c("#B98F80"), c("#F97316"), c("#EF4444"), c("#1A0C08"), 10, "sans", "grid"),
    "pastel" to Palette("Pastel", c("#FDF6FB"), c("#FFFFFF"), c("#FBEAF6"), c("#F3D9EC"), c("#4A2B40"), c("#9C7E93"), c("#F472B6"), c("#A78BFA"), c("#FFFFFF"), 24, "rounded", "dots"),
    // v2.28: tema con más carácter — fondo mesh en vez de glow plano, paleta más saturada.
    "synth" to Palette("Synth", c("#140B22"), c("#1D1033"), c("#281745"), c("#3A2060"), c("#F3EAFF"), c("#A78FC9"), c("#F0459D"), c("#38E0D8"), c("#140B22"), 20, "rounded", "mesh"),
)

val COLOR_KEYS = listOf("bg" to "Fondo", "surface" to "Tarjetas", "surface2" to "Controles", "line" to "Bordes", "text" to "Texto",
    "muted" to "Texto secundario", "accent" to "Acento", "accent2" to "Acento 2", "onAccent" to "Texto sobre acento")

/** Temas especiales: siguen al sistema o a los colores del fondo de pantalla (Material You). */
val SPECIAL_THEMES = linkedMapOf("auto" to "Automático", "dinamico" to "Dinámico")

val WIDGET_NAMES = linkedMapOf("devices" to "Mis equipos", "pcactions" to "Acciones del PC", "send" to "Envío rápido", "clipboard" to "Portapapeles", "continuity" to "Continuidad",
    "notifs" to "Notificaciones", "transfers" to "Transferencias", "remote" to "Conexión remota", "me" to "Este equipo",
    "photo" to "Tomar foto", "favs" to "Mis botones", "routines" to "Rutinas", "state" to "Estado de un equipo", "tv" to "Mando de TV",
    "shortcuts" to "Accesos directos", "battery" to "Batería de todos", "sync" to "Carpeta sincronizada", "later" to "Leer después",
    "security" to "Seguridad", "note" to "Nota rápida")

/** Widgets con opciones (⚙ en modo Editar): equipo, TV o lista de accesos. */
val WIDGET_OPTS = setOf("state", "tv", "shortcuts", "pcactions", "send")

/** opt: opción propia del widget (id de equipo/TV o lista de destinos separada por comas). */
data class WidgetCfg(val id: String, val size: Int, val on: Boolean, val opt: String = "", val accent: String = "")

data class ThemeConfig(
    val preset: String = "aurora", val overrides: Map<String, Int> = emptyMap(), val radius: Int? = null,
    val font: String? = null, val bgStyle: String? = null, val density: String = "comfy",
    val widgets: List<WidgetCfg> = defaultWidgets(),
    /** Saludo del inicio ("" = «Hola»). */
    val homeTitle: String = "",
) {
    fun palette(dark: Boolean = true, ctx: Context? = null): Palette {
        var p = when (preset) {
            "auto" -> PRESETS.getValue(if (dark) "aurora" else "grafito")
            "dinamico" -> (if (ctx != null && android.os.Build.VERSION.SDK_INT >= 31) dynamicPalette(ctx, dark) else null) ?: PRESETS.getValue("aurora")
            else -> PRESETS[preset] ?: PRESETS.getValue("aurora")
        }
        overrides.forEach { (k, v) -> p = p.with(k, v) }
        return p.copy(radius = radius ?: p.radius, font = font ?: p.font, bgStyle = bgStyle ?: p.bgStyle)
    }

    fun toJson(): String = JSONObject().apply {
        put("preset", preset); put("overrides", JSONObject(overrides.mapValues { it.value })); put("radius", radius ?: JSONObject.NULL)
        put("font", font ?: JSONObject.NULL); put("bgStyle", bgStyle ?: JSONObject.NULL); put("density", density)
        put("widgets", JSONArray(widgets.map { JSONObject().put("id", it.id).put("size", it.size).put("on", it.on).put("opt", it.opt).put("accent", it.accent) }))
        put("homeTitle", homeTitle)
    }.toString()

    companion object {
        fun defaultWidgets() = listOf(WidgetCfg("photo", 2, true), WidgetCfg("devices", 2, true), WidgetCfg("pcactions", 2, true), WidgetCfg("send", 1, true), WidgetCfg("clipboard", 1, true),
            WidgetCfg("transfers", 2, true), WidgetCfg("continuity", 2, false), WidgetCfg("notifs", 2, false),
            WidgetCfg("remote", 1, true), WidgetCfg("me", 1, true),
            WidgetCfg("favs", 2, true), WidgetCfg("routines", 2, true), WidgetCfg("state", 2, false), WidgetCfg("tv", 2, true),
            WidgetCfg("shortcuts", 2, false, "tv,photo,sync,routines"), WidgetCfg("battery", 1, false), WidgetCfg("sync", 1, false),
            WidgetCfg("later", 2, false), WidgetCfg("security", 1, false), WidgetCfg("note", 2, false))

        fun parse(s: String?): ThemeConfig = runCatching {
            val o = JSONObject(s!!)
            val ov = o.optJSONObject("overrides")?.let { j -> j.keys().asSequence().associateWith { j.getInt(it) } } ?: emptyMap()
            val ws = o.optJSONArray("widgets")?.let { a -> List(a.length()) { a.getJSONObject(it).let { w -> WidgetCfg(w.getString("id"), w.optInt("size", 1), w.optBoolean("on", true), w.optString("opt"), w.optString("accent")) } } }
                ?: defaultWidgets()
            val known = ws.filter { it.id in WIDGET_NAMES }
            val missing = defaultWidgets().filter { d -> known.none { it.id == d.id } }
            ThemeConfig(o.optString("preset", "aurora"), ov, if (o.isNull("radius")) null else o.optInt("radius"),
                if (o.isNull("font")) null else o.optString("font"), if (o.isNull("bgStyle")) null else o.optString("bgStyle"),
                o.optString("density", "comfy"), known + missing, o.optString("homeTitle"))
        }.getOrDefault(ThemeConfig())
    }
}

object ThemeStore {
    private lateinit var prefs: SharedPreferences
    private val _cfg = MutableStateFlow(ThemeConfig())
    val cfg: StateFlow<ThemeConfig> = _cfg

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("theme", Context.MODE_PRIVATE)
        appCtx = ctx.applicationContext
        _cfg.value = ThemeConfig.parse(prefs.getString("cfg", null))
    }

    fun update(f: (ThemeConfig) -> ThemeConfig) {
        _cfg.value = f(_cfg.value)
        prefs.edit().putString("cfg", _cfg.value.toJson()).apply()
    }

    private var appCtx: Context? = null
    fun colors(): Palette {
        val dark = appCtx?.let { (it.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES } ?: true
        return _cfg.value.palette(dark, appCtx)
    }
}

// ---------- Compose ----------

data class Syn(
    val bg: Color, val surface: Color, val surface2: Color, val line: Color, val text: Color, val muted: Color,
    val accent: Color, val accent2: Color, val onAccent: Color, val radius: Dp, val font: FontFamily, val bgStyle: String,
    val gap: Dp, val dark: Boolean,
) {
    val shape get() = RoundedCornerShape(radius)
    val shapeSm get() = RoundedCornerShape(radius * 0.6f)
}

val LocalSyn = staticCompositionLocalOf<Syn> { error("sin tema") }

fun fontFor(k: String) = when (k) { "mono" -> FontFamily.Monospace; "serif" -> FontFamily.Serif; else -> FontFamily.SansSerif }

fun Palette.toSyn(density: String) = Syn(Color(bg), Color(surface), Color(surface2), Color(line), Color(text), Color(muted),
    Color(accent), Color(accent2), Color(onAccent), radius.dp, fontFor(font), bgStyle, if (density == "compact") 10.dp else 14.dp,
    Color(bg).luminance() < 0.4f)

@Composable
fun SyncroTheme(content: @Composable () -> Unit) {
    val cfg by ThemeStore.cfg.collectAsState()
    val sysDark = androidx.compose.foundation.isSystemInDarkTheme()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val ext by app.syncro.App.engine.state.collectAsState()
    var s = cfg.palette(sysDark, ctx).toSyn(cfg.density)
    // Alto contraste: texto y bordes al máximo contraste con el fondo.
    if (ext.x.contrast) s = s.copy(text = if (s.dark) Color.White else Color.Black, muted = if (s.dark) Color(0xFFE0E0E0) else Color(0xFF202020),
        line = if (s.dark) Color(0xFF9A9A9A) else Color(0xFF555555))
    val scheme = if (s.dark) darkColorScheme(primary = s.accent, onPrimary = s.onAccent, secondary = s.accent2, background = s.bg,
        surface = s.surface, surfaceVariant = s.surface2, onBackground = s.text, onSurface = s.text, onSurfaceVariant = s.muted, outline = s.line,
        surfaceContainer = s.surface, surfaceContainerHigh = s.surface2, surfaceContainerLow = s.surface)
    else lightColorScheme(primary = s.accent, onPrimary = s.onAccent, secondary = s.accent2, background = s.bg,
        surface = s.surface, surfaceVariant = s.surface2, onBackground = s.text, onSurface = s.text, onSurfaceVariant = s.muted, outline = s.line,
        surfaceContainer = s.surface, surfaceContainerHigh = s.surface2, surfaceContainerLow = s.surface)
    val base = TextStyle(fontFamily = s.font, color = s.text)
    val typo = Typography(
        headlineMedium = base.copy(fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
        titleLarge = base.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = base.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = base.copy(fontSize = 15.sp), bodyMedium = base.copy(fontSize = 14.sp),
        bodySmall = base.copy(fontSize = 12.sp, color = s.muted), labelLarge = base.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
        labelMedium = base.copy(fontSize = 12.sp), labelSmall = base.copy(fontSize = 11.sp),
    )
    val dens = androidx.compose.ui.platform.LocalDensity.current
    CompositionLocalProvider(LocalSyn provides s,
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(dens.density, dens.fontScale * ext.x.fontScale.coerceIn(0.8f, 1.6f))) {
        MaterialTheme(colorScheme = scheme, typography = typo, shapes = Shapes(small = s.shapeSm, medium = s.shape, large = s.shape), content = content)
    }
}

@Composable
fun ThemedBackground(content: @Composable BoxScope.() -> Unit) {
    val s = LocalSyn.current
    Box(Modifier.fillMaxSize().background(s.bg).drawBehind {
        when (s.bgStyle) {
            "glow" -> {
                drawRect(Brush.radialGradient(listOf(s.accent2.copy(alpha = .22f), Color.Transparent), center = Offset(size.width * .9f, 0f), radius = size.maxDimension * .6f))
                drawRect(Brush.radialGradient(listOf(s.accent.copy(alpha = .16f), Color.Transparent), center = Offset(0f, size.height), radius = size.maxDimension * .55f))
            }
            "grid" -> {
                val step = 28.dp.toPx(); val col = s.line.copy(alpha = .45f)
                var x = 0f; while (x < size.width) { drawLine(col, Offset(x, 0f), Offset(x, size.height)); x += step }
                var y = 0f; while (y < size.height) { drawLine(col, Offset(0f, y), Offset(size.width, y)); y += step }
            }
            "dots" -> {
                val step = 18.dp.toPx(); val r = 1.2.dp.toPx()
                var y = step / 2; while (y < size.height) { var x = step / 2; while (x < size.width) { drawCircle(s.line, r, Offset(x, y)); x += step }; y += step }
            }
            "mesh" -> {
                // Tres manchas de color grandes y superpuestas, más vivo y editorial que "glow" (que solo usa dos).
                drawRect(Brush.radialGradient(listOf(s.accent.copy(alpha = .30f), Color.Transparent), center = Offset(size.width * .12f, size.height * .08f), radius = size.maxDimension * .55f))
                drawRect(Brush.radialGradient(listOf(s.accent2.copy(alpha = .26f), Color.Transparent), center = Offset(size.width * .95f, size.height * .25f), radius = size.maxDimension * .5f))
                drawRect(Brush.radialGradient(listOf(s.surface2.copy(alpha = .35f), Color.Transparent), center = Offset(size.width * .4f, size.height * 1.05f), radius = size.maxDimension * .6f))
            }
            "noise" -> {
                // Grano fino y estático (semilla fija, no se recalcula en cada recomposición) para dar textura sin distraer.
                val rnd = java.util.Random(42)
                val col = s.line.copy(alpha = .5f)
                repeat(900) { drawCircle(col, 0.7.dp.toPx(), Offset(rnd.nextFloat() * size.width, rnd.nextFloat() * size.height)) }
            }
        }
    }, content = content)
}


/** Paleta Material You a partir del fondo de pantalla (Android 12+). */
@androidx.annotation.RequiresApi(31)
fun dynamicPalette(ctx: Context, dark: Boolean): Palette {
    fun r(id: Int) = ctx.getColor(id)
    return if (dark) Palette("Dinámico", r(android.R.color.system_neutral1_900), r(android.R.color.system_neutral1_800), r(android.R.color.system_neutral2_700),
        r(android.R.color.system_neutral2_600), r(android.R.color.system_neutral1_50), r(android.R.color.system_neutral2_300),
        r(android.R.color.system_accent1_200), r(android.R.color.system_accent3_200), r(android.R.color.system_accent1_800), 22, "sans", "glow")
    else Palette("Dinámico", r(android.R.color.system_neutral1_50), r(android.R.color.system_neutral1_10), r(android.R.color.system_neutral2_100),
        r(android.R.color.system_neutral2_200), r(android.R.color.system_neutral1_900), r(android.R.color.system_neutral2_600),
        r(android.R.color.system_accent1_600), r(android.R.color.system_accent3_500), r(android.R.color.system_accent1_0), 22, "sans", "glow")
}
