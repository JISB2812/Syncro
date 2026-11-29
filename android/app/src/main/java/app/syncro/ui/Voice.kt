package app.syncro.ui

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.syncro.App
import app.syncro.core.*

private data class Hit(val title: String, val sub: String, val go: String? = null, val run: (() -> Unit)? = null)

/** Control por voz + búsqueda global (equipos, comandos, rutinas, botones, enlaces, actividad). */
@Composable
fun VoiceScreen(go: (String) -> Unit) {
    val e = App.engine; val s = LocalSyn.current
    val st by e.state.collectAsStateWithLifecycle()
    var q by remember { mutableStateOf("") }
    var said by remember { mutableStateOf("") }
    fun doVoice(t: String) {
        said = t
        when (val a = Voice.parse(t, st.devices, st.x.routines)) {
            is VoiceAction.Cmd -> { if (a.c in setOf("shutdown", "restart")) e.toast("Por seguridad, ${a.label.lowercase()} se hace desde Comandos") else { e.sendCmd(a.dev, a.c, a.arg); e.toast(a.label) } }
            is VoiceAction.Routine -> { e.runRoutine(a.id); e.toast("Ejecutando «${a.name}»") }
            is VoiceAction.Open -> { e.sendCmd(a.dev, "open_app_name", a.app); e.toast("Abriendo ${a.app}") }
            VoiceAction.None -> e.toast("No entendí: «$t»")
        }
    }
    val rec = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { doVoice(it) }
    }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    ScreenColumn("Voz y búsqueda", "Habla o escribe para controlar y encontrar") {
        SCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SBtn("Hablar", icon = Icons.Outlined.Mic, primary = true) {
                    val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, java.util.Locale.getDefault().toLanguageTag()).putExtra(RecognizerIntent.EXTRA_PROMPT, "Ej.: bloquea el PC")
                    runCatching { rec.launch(i) }.onFailure { e.toast("Este teléfono no tiene reconocimiento de voz") }
                }
                Spacer(Modifier.width(10.dp))
                Text(if (said.isEmpty()) "Ej.: «bloquea el PC», «sube el volumen del móvil», «abre Spotify en el PC», «modo película»" else "«$said»", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) { SField(q, { q = it }, "Escribe una orden o busca…", Modifier.weight(1f)); Spacer(Modifier.width(8.dp)); SBtn("Hacer", small = true) { if (q.isNotBlank()) doVoice(q) } }
        }
        val n = q.trim().lowercase()
        if (n.length >= 2) {
            val hits = buildList {
                st.devices.filter { it.name.lowercase().contains(n) }.forEach { add(Hit(it.name, "Equipo · ${if (it.online) "en línea" else "desconectado"}", "devices")) }
                (PC_CMDS + PHONE_CMDS).distinctBy { it.label }.filter { it.label.lowercase().contains(n) }.take(8).forEach { c -> add(Hit(c.label, "Comando", run = { st.devices.firstOrNull { it.online && it.canCmd }?.let { d -> e.sendCmd(d.id, c.c, c.arg) } })) }
                st.x.routines.filter { it.name.lowercase().contains(n) }.forEach { r -> add(Hit(r.name, "Rutina", run = { e.runRoutine(r.id) })) }
                st.x.buttons.filter { it.label.lowercase().contains(n) }.forEach { b -> add(Hit(b.label, "Botón", run = { e.runButton(b) })) }
                st.x.readLater.filter { !it.del && (it.title.lowercase().contains(n) || it.url.lowercase().contains(n)) }.take(6).forEach { add(Hit(it.title.ifEmpty { it.url }, "Leer después", "later")) }
                st.transfers.filter { it.name.lowercase().contains(n) }.take(5).forEach { add(Hit(it.name, "Transferencia · ${it.peer}", "files")) }
                st.activity.filter { (it.kind + it.detail + it.peer).lowercase().contains(n) }.take(4).forEach { add(Hit(it.kind, "Actividad · ${it.peer} ${it.detail}", "activity")) }
            }
            if (hits.isEmpty()) EmptyText("Sin resultados.")
            hits.forEach { h -> SCard(pad = 12, onClick = { h.run?.invoke() ?: h.go?.let(go) }) { Text(h.title, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(h.sub, style = MaterialTheme.typography.bodySmall, maxLines = 1) } }
        }
    }
}
