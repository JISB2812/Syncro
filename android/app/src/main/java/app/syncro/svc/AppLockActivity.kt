package app.syncro.svc

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import app.syncro.ui.AppLock

/** Pantalla que pide huella/PIN antes de reabrir una app marcada como «oculta». */
class AppLockActivity : FragmentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val pkg = intent?.getStringExtra("pkg")
        if (pkg == null) { finish(); return }
        val label = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault("esta app")
        fun unlock() {
            AppLock.prompt(this, "Abrir $label") {
                AppGuard.grant(pkg)
                packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                finish()
            }
        }
        setContent {
            LaunchedEffect(Unit) { unlock() }
            Box(Modifier.fillMaxSize().background(Color(0xFF0E1020)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Outlined.Lock, null, tint = Color.White, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(16.dp))
                    Text(label, color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Text("Bloqueada por Syncro", color = Color(0xFFB0B3C7), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(24.dp))
                    Row {
                        OutlinedButton({ unlock() }) { Text("Reintentar", color = Color.White) }
                        Spacer(Modifier.width(12.dp))
                        TextButton({ finish() }) { Text("Cancelar", color = Color.White) }
                    }
                }
            }
        }
    }

    companion object {
        fun start(ctx: Context, pkg: String) {
            ctx.startActivity(Intent(ctx, AppLockActivity::class.java).putExtra("pkg", pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
        }
    }
}
