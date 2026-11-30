package app.syncro.ui

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/** Bloqueo de la app con huella, rostro o PIN del teléfono. */
object AppLock {
    private fun prefs(c: Context) = c.getSharedPreferences("app", Context.MODE_PRIVATE)
    fun enabled(c: Context) = prefs(c).getBoolean("lock", false)
    fun available(c: Context) = BiometricManager.from(c).canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS
    fun needed(c: Context) = enabled(c) && System.currentTimeMillis() - prefs(c).getLong("unlocked", 0) > 60_000
    fun touch(c: Context) = prefs(c).edit().putLong("unlocked", System.currentTimeMillis()).apply()
    fun set(c: Context, on: Boolean) = prefs(c).edit().putBoolean("lock", on).putLong("unlocked", System.currentTimeMillis()).apply()

    // Protección extra: pide huella para ver el Historial de fotos o para limpiarlo, aunque Syncro ya esté abierto.
    fun histProtected(c: Context) = prefs(c).getBoolean("lockHist", false)
    fun setHistProtected(c: Context, on: Boolean) = prefs(c).edit().putBoolean("lockHist", on).apply()

    fun prompt(a: FragmentActivity, title: String, ok: () -> Unit) {
        val p = BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = ok()
        })
        runCatching {
            p.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setSubtitle("Usa tu huella, rostro o PIN")
                .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL).build())
        }
    }
}

@Composable
fun LockScreen(onUnlock: () -> Unit) {
    val s = LocalSyn.current
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(84.dp).clip(CircleShape).background(Brush.linearGradient(listOf(s.accent, s.accent2))), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Lock, null, tint = s.onAccent, modifier = Modifier.size(38.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text("Syncro está bloqueado", style = MaterialTheme.typography.titleLarge)
        Text("Solo tú puedes abrirlo.", style = MaterialTheme.typography.bodyMedium, color = s.muted)
        Spacer(Modifier.height(24.dp))
        SBtn("Desbloquear", icon = Icons.Outlined.Fingerprint, primary = true, onClick = onUnlock)
    }
}

private data class Step(val icon: ImageVector, val title: String, val text: String)

@Composable
fun Onboarding(done: () -> Unit) {
    val s = LocalSyn.current
    val steps = listOf(
        Step(Icons.Outlined.Devices, "Todos tus equipos, uno solo", "Controla tu PC desde el teléfono, envía archivos sin cables y copia aquí para pegar allá."),
        Step(Icons.Outlined.QrCodeScanner, "Vincula en segundos", "Abre Syncro en tu PC → Vincular → Mostrar código, y escanéalo desde aquí."),
        Step(Icons.Outlined.Shield, "Privado y cifrado", "Todo viaja cifrado de extremo a extremo y solo entre tus equipos. Activa los permisos en Ajustes para usar todas las funciones."),
    )
    var i by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(1f))
        AnimatedContent(i, label = "paso") { k ->
            val st = steps[k]
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(120.dp).clip(CircleShape).background(Brush.linearGradient(listOf(s.accent, s.accent2))), contentAlignment = Alignment.Center) {
                    Icon(st.icon, null, tint = s.onAccent, modifier = Modifier.size(56.dp))
                }
                Spacer(Modifier.height(28.dp))
                Text(st.title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
                Text(st.text, style = MaterialTheme.typography.bodyLarge, color = s.muted, textAlign = TextAlign.Center)
            }
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            steps.indices.forEach { k -> Box(Modifier.size(if (k == i) 22.dp else 8.dp, 8.dp).clip(CircleShape).background(if (k == i) s.accent else s.line)) }
        }
        Spacer(Modifier.height(24.dp))
        SBtn(if (i < steps.lastIndex) "Siguiente" else "Empezar", Modifier.fillMaxWidth(), primary = true) { if (i < steps.lastIndex) i++ else done() }
        if (i < steps.lastIndex) { Spacer(Modifier.height(8.dp)); SBtn("Saltar", Modifier.fillMaxWidth()) { done() } }
    }
}
