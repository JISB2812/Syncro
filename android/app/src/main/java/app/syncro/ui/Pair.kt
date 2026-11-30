package app.syncro.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.syncro.App
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions

fun qrBitmap(text: String, size: Int = 512): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val px = IntArray(size * size) { i -> if (m[i % size, i / size]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
}

@Composable
fun PairScreen() {
    val e = App.engine
    val st by e.state.collectAsStateWithLifecycle()
    val s = LocalSyn.current
    var busy by remember { mutableStateOf<String?>(null) }
    var showQr by remember { mutableStateOf<Bitmap?>(null) }
    var ip by remember { mutableStateOf("") }
    var failMsg by remember { mutableStateOf("") }
    val scan = rememberLauncherForActivityResultCompat(ScanContract()) { r ->
        val c = r.contents ?: return@rememberLauncherForActivityResultCompat
        if (!c.startsWith("syncro://pair")) { e.toast("Ese código no es de Syncro"); return@rememberLauncherForActivityResultCompat }
        busy = "Conectando…"
        e.pairWithUri(c) { ok, msg -> busy = null; if (!ok) { failMsg = msg; e.toast("No se pudo conectar") } else { failMsg = ""; e.toast("Vinculando con $msg…") } }
    }
    ScreenColumn("Vincular", "Conecta un equipo en segundos") {
        if (failMsg.isNotBlank()) SCard {
            STitle(Icons.Outlined.ErrorOutline, "No se pudo conectar")
            Text(failMsg, style = MaterialTheme.typography.bodyMedium)
        }
        SCard {
            STitle(Icons.Outlined.QrCodeScanner, "Escanear código QR")
            Text("En el PC abre Syncro → Vincular → Mostrar código. En otra tablet o teléfono, usa “Mostrar mi código”.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SBtn("Escanear", icon = Icons.Outlined.CameraAlt, primary = true) {
                    scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt("Apunta al código de Syncro").setBeepEnabled(false).setOrientationLocked(false))
                }
                SBtn("Mostrar mi código", icon = Icons.Outlined.QrCode) { showQr = qrBitmap(e.pairUri(e.newPairToken())) }
            }
            busy?.let { Spacer(Modifier.height(8.dp)); Text(it, color = s.accent) }
            showQr?.let { bmp ->
                Spacer(Modifier.height(14.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Image(bmp.asImageBitmap(), null, filterQuality = FilterQuality.None,
                        modifier = Modifier.size(240.dp).clip(s.shape).background(Color.White).padding(10.dp))
                }
                Text("Caduca en 10 minutos y sirve una sola vez.", style = MaterialTheme.typography.bodySmall)
            }
        }
        SCard {
            STitle(Icons.Outlined.Wifi, "Este equipo")
            val ips = remember { e.localAddrsForTv() }
            Text(if (ips.isEmpty()) "Sin red: conéctate al Wi‑Fi." else "Tu IP: " + ips.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium)
            Text("En el otro equipo escribe esta IP en «Por dirección IP». Los dos deben tener Syncro abierto.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            var left by remember { mutableStateOf(e.pairingLeft()) }
            if (left > 0) Text("Visible para vincular durante $left s", style = MaterialTheme.typography.bodySmall, color = s.accent)
            else SBtn("Permitir vincular (3 min)", small = true) { e.openPairing(180); left = e.pairingLeft() }
        }
        SCard {
            STitle(Icons.Outlined.WifiFind, "Detectados en tu red")
            if (st.discovered.isEmpty()) EmptyText("Buscando… abre Syncro en el otro equipo, en la misma Wi‑Fi.")
            st.discovered.forEach { d ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Icon(if (d.platform == "windows") Icons.Outlined.Computer else Icons.Outlined.PhoneAndroid, null, tint = s.accent)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) { Text(d.name); Text(d.addr, style = MaterialTheme.typography.bodySmall) }
                    SBtn("Vincular", small = true, primary = true) { e.pairWithAddr(d.addr, d.port) { c -> if (c == null) { failMsg = e.lastDialError; e.toast("No se pudo conectar") } } }
                }
            }
        }
        SCard {
            STitle(Icons.Outlined.Public, "Por dirección IP")
            Text("Escribe la IP del otro equipo: la del Wi‑Fi (192.168.x.x / 10.x.x.x, la ves en su pantalla Vincular) o la de Tailscale (100.x.x.x).", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SField(ip, { ip = it }, "100.101.102.103", Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                SBtn("Conectar") { if (ip.isNotBlank()) e.pairWithAddr(ip.trim()) { c -> if (c == null) { failMsg = e.lastDialError; e.toast("No se pudo conectar") } } }
            }
        }
    }
}

@Composable
fun <I, O> rememberLauncherForActivityResultCompat(contract: androidx.activity.result.contract.ActivityResultContract<I, O>, onResult: (O) -> Unit) =
    androidx.activity.compose.rememberLauncherForActivityResult(contract, onResult)
