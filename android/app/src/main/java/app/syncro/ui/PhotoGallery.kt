package app.syncro.ui

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Foto del historial: recibida de otro equipo (Descargas/Syncro/Fotos) o tomada aquí (Imágenes/Syncro). */
data class GPhoto(val uri: Uri, val name: String, val ts: Long, val mine: Boolean)

/** Lee del almacenamiento las fotos de Syncro (solo las que creó la propia app), de la más nueva a la más antigua. */
fun loadPhotoHistory(ctx: Context, limit: Int = 90): List<GPhoto> {
    val out = ArrayList<GPhoto>()
    fun q(coll: Uri, path: String, mine: Boolean) {
        runCatching {
            ctx.contentResolver.query(coll, arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_ADDED),
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.MIME_TYPE} LIKE ?", arrayOf("$path%", "image/%"),
                "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
                while (c.moveToNext() && out.size < limit * 2)
                    out.add(GPhoto(ContentUris.withAppendedId(coll, c.getLong(0)), c.getString(1) ?: "foto.jpg", c.getLong(2) * 1000, mine))
            }
        }
    }
    q(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "Pictures/Syncro/", true)
    q(MediaStore.Downloads.EXTERNAL_CONTENT_URI, "Download/Syncro/Fotos/", false)
    val mineNames = out.filter { it.mine }.map { it.name }.toSet()
    return out.filter { it.mine || it.name !in mineNames }.sortedByDescending { it.ts }.take(limit)
}

/** Borra fotos del historial (solo las que creó Syncro, así no pide permiso). Devuelve cuántas se borraron. */
fun deletePhotos(ctx: Context, list: List<GPhoto>): Int =
    list.count { runCatching { ctx.contentResolver.delete(it.uri, null, null) > 0 }.getOrDefault(false) }

/** Miniatura cuadrada de una foto del historial; `marked` dibuja la marca de selección. */
@Composable
fun UriThumb(uri: Uri, modifier: Modifier = Modifier, marked: Boolean? = null) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.loadThumbnail(uri, android.util.Size(360, 360), null).asImageBitmap() }.getOrNull() }
    }
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (marked != null) {
            if (marked) Box(Modifier.fillMaxSize().background(Color(0x66000000)))
            Icon(if (marked) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked, null,
                Modifier.align(androidx.compose.ui.Alignment.TopEnd).padding(6.dp).size(22.dp), tint = Color.White)
        }
    }
}

/** Visor a pantalla completa con Compartir, Abrir, Descargar (si se tomó aquí) y Borrar. */
@Composable
fun PhotoViewer(p: GPhoto, onClose: () -> Unit, onDeleted: () -> Unit, onMsg: (String) -> Unit) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, p.uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, p.uri)) { dec, info, _ ->
                    dec.setTargetSampleSize(maxOf(1, maxOf(info.size.width, info.size.height) / 2200))
                }.asImageBitmap()
            }.getOrNull()
        }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize().systemBarsPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(p.name, color = Color.White, style = MaterialTheme.typography.titleSmall)
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } ?: Text("Cargando…", color = Color.White)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SBtn("Compartir", Modifier.weight(1f), icon = Icons.Outlined.Share, primary = true) {
                        runCatching {
                            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, p.uri)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Compartir foto").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }
                    SBtn("Abrir", Modifier.weight(1f), icon = Icons.AutoMirrored.Outlined.OpenInNew) {
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(p.uri, "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (p.mine) SBtn("Copiar a Descargas", Modifier.weight(1f), icon = Icons.Outlined.Download) {
                        val b = runCatching { ctx.contentResolver.openInputStream(p.uri)!!.use { it.readBytes() } }.getOrNull()
                        onMsg(if (b != null && app.syncro.svc.PhotoShot.saveToDownloads(ctx, p.name, b)) "Copiada a Descargas/Syncro/Fotos" else "No se pudo copiar")
                    }
                    SBtn("Borrar del teléfono", Modifier.weight(1f), icon = Icons.Outlined.Delete) {
                        val ok = runCatching { ctx.contentResolver.delete(p.uri, null, null) > 0 }.getOrDefault(false)
                        if (ok) { onDeleted(); onClose() } else onMsg("No se pudo borrar (bórrala desde la Galería)")
                    }
                    SBtn("Cerrar", Modifier.weight(1f), icon = Icons.Outlined.Close, onClick = onClose)
                }
            }
        }
    }
}
