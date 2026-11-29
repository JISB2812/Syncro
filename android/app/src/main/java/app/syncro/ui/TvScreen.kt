package app.syncro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.syncro.App
import app.syncro.core.Tv
import app.syncro.core.TvView

private val TV_APPS = mapOf(
    "com.google.android.youtube.tv" to "YouTube", "com.netflix.ninja" to "Netflix", "com.disney.disneyplus" to "Disney+",
    "com.amazon.amazonvideo.livingroom" to "Prime Video", "com.spotify.tv.android" to "Spotify", "com.google.android.tvlauncher" to "Pantalla de inicio",
    "com.android.tv.settings" to "Ajustes", "com.hbo.hbonow" to "Max", "com.wbd.stream" to "Max",
)
internal val TV_LAUNCH = listOf("YouTube" to "https://www.youtube.com", "Netflix" to "https://www.netflix.com/title", "Disney+" to "https://www.disneyplus.com",
    "Prime Video" to "https://app.primevideo.com", "Max" to "https://play.max.com", "Spotify" to "https://open.spotify.com")

/** Estado de una TV en frases cortas: (texto, ¿activo?). */
fun tvPills(v: TvView): List<Pair<String, Boolean>> {
    if (!v.dev.paired) return emptyList()
    if (!v.online) return listOf("Sin conexión (¿TV apagada o en otra red?)" to false)
    val st = v.st
    return buildList {
        add((if (st.on) "TV encendida" else "TV apagada / en espera") to st.on)
        if (st.hasVol) add((if (st.muted) "Sonido silenciado" else "Volumen ${st.vol}" + if (st.volMax > 0) " / ${st.volMax}" else "") to st.muted)
        if (st.app.isNotEmpty()) add("En: " + (TV_APPS[st.app] ?: st.app.split(".").takeLast(2).joinToString(".")) to true)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TvScreen(go: (String) -> Unit = {}) {
    val s = LocalSyn.current
    val e = App.engine
    val haptic = LocalHapticFeedback.current
    val tvs by Tv.state.collectAsStateWithLifecycle()
    var found by remember { mutableStateOf<List<app.syncro.core.TvFound>?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var host by rememberSaveable { mutableStateOf("") }
    val phase = remember { mutableStateMapOf<String, String>() }   // id → "starting" | "code"
    val codes = remember { mutableStateMapOf<String, String>() }
    val macs = remember { mutableStateMapOf<String, String>() }
    var del by remember { mutableStateOf<TvView?>(null) }

    // mantiene conectadas las TV emparejadas (reintenta solo) para mostrar su estado
    TvWatch()

    fun key(id: String, k: String) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); Tv.send(id, "key", k) }

    ScreenColumn("Televisor", "Controla tu Android TV sin instalar nada en ella") {
        tvs.forEach { v ->
            val id = v.dev.id
            SCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(v.dev.name, style = MaterialTheme.typography.titleMedium)
                        Text(v.dev.host + (if (v.st.model.isNotEmpty()) " · ${v.st.model}" else "") + (if (v.connecting) " · conectando…" else ""), style = MaterialTheme.typography.bodySmall, color = s.muted)
                    }
                    SBtn("Quitar", small = true) { del = v }
                }
                if (!v.dev.paired) {
                    Spacer(Modifier.height(8.dp))
                    if (phase[id] == "code") {
                        Text("Mira la pantalla de la TV: aparece un código de 6 caracteres (números y letras A–F). Escríbelo aquí.", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SField(codes[id] ?: "", { codes[id] = it.uppercase().take(6) }, "Código", Modifier.weight(1f))
                            Spacer(Modifier.width(8.dp))
                            SBtn("Confirmar", primary = true, small = true) {
                                Tv.pairFinish(id, codes[id] ?: "") { err -> if (err == null) { phase.remove(id); e.toast("TV emparejada") } else e.toast(err) }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        SBtn("Pedir otro código", small = true) { phase[id] = "starting"; Tv.pairStart(id) { err -> if (err == null) phase[id] = "code" else { phase.remove(id); e.toast(err) } } }
                    } else {
                        Text("Aún no está emparejada. Enciende la TV y pulsa Emparejar.", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(6.dp))
                        SBtn(if (phase[id] == "starting") "Conectando…" else "Emparejar", primary = true) {
                            phase[id] = "starting"
                            Tv.pairStart(id) { err -> if (err == null) phase[id] = "code" else { phase.remove(id); e.toast(err) } }
                        }
                    }
                    return@SCard
                }
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    tvPills(v).forEach { (t, on) ->
                        Row(Modifier.clip(CircleShape).background(s.surface2).padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(if (on) Color(0xFF34D399) else s.muted))
                            Spacer(Modifier.width(6.dp)); Text(t, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                SBtn("Abrir control completo", Modifier.fillMaxWidth(), icon = Icons.Outlined.SettingsRemote, primary = true) { go("tvr:$id") }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("power" to "Encender", "vol_down" to "Vol −", "mute" to "Silencio", "vol_up" to "Vol +").forEach { (k, l) ->
                        Box(Modifier.weight(1f).height(46.dp).clip(s.shapeSm).background(s.surface2).clickable { key(id, k) }, contentAlignment = Alignment.Center) {
                            Text(l, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, color = s.text)
                        }
                    }
                }
                if (!v.online) {
                    Spacer(Modifier.height(8.dp))
                    var diag by remember(id) { mutableStateOf<List<Pair<Boolean, String>>?>(null) }
                    var busy by remember(id) { mutableStateOf(false) }
                    SBtn(if (busy) "Revisando…" else "¿Por qué no conecta?", small = true, icon = Icons.Outlined.HealthAndSafety) { if (!busy) { busy = true; Tv.diagnose(id) { diag = it; busy = false } } }
                    diag?.forEach { (ok, t) -> Text((if (ok) "✓ " else "✗ ") + t, style = MaterialTheme.typography.bodySmall, color = if (ok) s.text else Color(0xFFF87171)) }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SField(macs[id] ?: v.dev.mac, { macs[id] = it }, "MAC para encender por red (TV: Ajustes → Red)", Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    SBtn("Guardar", small = true) { e.toast(Tv.setMac(id, macs[id] ?: v.dev.mac) ?: "MAC guardada"); macs.remove(id) }
                }
                if (v.dev.mac.isNotEmpty() && !v.online) { Spacer(Modifier.height(6.dp)); SBtn("Encender por red", Modifier.fillMaxWidth(), primary = true) { Tv.wake(id) } }
            }
        }
        SCard {
            STitle(Icons.Outlined.Tv, "Añadir televisor")
            Text("Funciona con Android TV y Google TV (TCL, Sony, Philips, Xiaomi…). No hay que instalar nada en la TV: enciéndela, conéctala a la misma Wi‑Fi y empareja una vez con el código que muestra la pantalla.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            SBtn(if (scanning) "Buscando…" else "Buscar en la red", small = true, icon = Icons.Outlined.Search) {
                if (!scanning) { scanning = true; found = null; Tv.scan(e.localAddrsForTv()) { l -> found = l; scanning = false } }
            }
            found?.let { l ->
                if (l.isEmpty()) Text("No se encontró ninguna TV nueva. Revisa que esté encendida y en la misma Wi‑Fi, o escribe su IP (en la TV: Ajustes → Red → Estado).", style = MaterialTheme.typography.bodySmall, color = s.muted)
                l.forEach { f ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(f.name); if (f.name != "TV ${f.host}") Text(f.host, style = MaterialTheme.typography.bodySmall, color = s.muted)
                        }
                        SBtn("Añadir", small = true, primary = true) {
                            val nm = if (f.name.startsWith("TV ")) "" else f.name
                            Tv.add(nm, f.host, if (nm.isEmpty()) "" else f.name)?.let { err -> e.toast(err) } ?: run { found = l - f }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            SField(name, { name = it }, "Nombre (ej. TV living)", Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SField(host, { host = it }, "IP de la TV, ej. 192.168.1.50", Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                SBtn("Añadir", small = true, primary = true) { Tv.add(name, host)?.let { err -> e.toast(err) } ?: run { name = ""; host = ""; e.toast("TV añadida") } }
            }
        }
    }
    del?.let { v ->
        AlertDialog(onDismissRequest = { del = null }, containerColor = s.surface, title = { Text("¿Quitar ${v.dev.name}?") },
            text = { Text("Tendrás que emparejarla de nuevo para volver a controlarla.") },
            confirmButton = { TextButton({ Tv.remove(v.dev.id); del = null }) { Text("Quitar") } },
            dismissButton = { TextButton({ del = null }) { Text("Cancelar") } })
    }
}
