package app.syncro.svc

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.syncro.App
import app.syncro.ui.*

/** Destino de “Compartir”: enviar archivos, abrir un enlace en otro equipo (continuidad) o copiarlo en su portapapeles. */
class ShareActivity : androidx.fragment.app.FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SyncroService.start(this)
        val uris = mutableListOf<Uri>()
        @Suppress("DEPRECATION")
        when (intent.action) {
            Intent.ACTION_SEND -> (intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))?.let { uris.add(it) }
            Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris.addAll(it) }
        }
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: ""
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: ""
        val url = Regex("https?://\\S+").find(text)?.value ?: ""
        val show = { setContent { SyncroTheme { ShareSheet(uris, text, subject, url) { finish() } } } }
        if (AppLock.needed(this)) AppLock.prompt(this, "Desbloquear Syncro") { AppLock.touch(this); show() } else show()
    }

    @Composable
    fun ShareSheet(uris: List<Uri>, text: String, subject: String, url: String, close: () -> Unit) {
        val st by App.engine.state.collectAsStateWithLifecycle()
        val on = st.devices.filter { it.online }
        var target by remember { mutableStateOf<String?>(null) }
        var pos by remember { mutableStateOf("") }
        val ctx = this
        fun done(msg: String) { Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show(); close() }
        Box(Modifier.fillMaxWidth().padding(16.dp)) {
            SCard(Modifier.fillMaxWidth()) {
                STitle(Icons.Outlined.Share, "Enviar con Syncro")
                when {
                    uris.isNotEmpty() -> Text(app.syncro.core.plural(uris.size, "archivo"), style = MaterialTheme.typography.bodyMedium)
                    else -> Text(subject.ifBlank { text }, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(12.dp))
                if (on.isEmpty()) { EmptyText("No hay equipos conectados. Abre Syncro en el PC."); SBtn("Cerrar") { close() }; return@SCard }
                DevicePicker(on, target) { target = it }
                Spacer(Modifier.height(12.dp))
                val t = target ?: return@SCard
                if (uris.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SBtn("Enviar", primary = true, icon = Icons.Outlined.Upload) { sendUris(ctx, t, uris); done("Enviando…") }
                        if (uris.size == 1) SBtn("Enviar y abrir allí", icon = Icons.AutoMirrored.Outlined.OpenInNew) { sendUris(ctx, t, uris, true); done("Abriendo en el otro equipo…") }
                    }
                } else {
                    if (url.isNotEmpty()) {
                        SField(pos, { pos = it }, "Minuto del video (mm:ss, opcional)", Modifier.fillMaxWidth())
                        Spacer(Modifier.height(10.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (url.isNotEmpty()) SBtn("Continuar allí", primary = true, icon = Icons.Outlined.Sync) {
                            val p = pos.split(":").mapNotNull { it.trim().toLongOrNull() }.let { if (it.size >= 2) it[0] * 60 + it[1] else (it.firstOrNull() ?: 0) * 60 }
                            App.engine.sendOpen(t, url, subject, p); done("Abriendo en el otro equipo")
                        }
                        SBtn("Copiar allí", icon = Icons.Outlined.ContentPaste) { App.engine.sendClipTo(t, text); done("Copiado en el otro equipo") }
                    }
                }
            }
        }
    }
}
