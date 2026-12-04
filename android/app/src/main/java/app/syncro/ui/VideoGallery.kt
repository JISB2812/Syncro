package app.syncro.ui

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Video del historial: recibido de otro equipo (Descargas/Syncro/Videos) o grabado aquí (Películas/Syncro). */
data class GVideo(val uri: Uri, val name: String, val ts: Long, val mine: Boolean, val durMs: Long)

/** Lee del almacenamiento los videos de Syncro (solo los que creó la propia app), del más nuevo al más antiguo. */
fun loadVideoHistory(ctx: Context, limit: Int = 200): List<GVideo> {
    val out = ArrayList<GVideo>()
    fun q(coll: Uri, path: String, mine: Boolean) {
        runCatching {
            ctx.contentResolver.query(coll,
                arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_ADDED, MediaStore.Video.VideoColumns.DURATION),
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.MIME_TYPE} LIKE ?", arrayOf("$path%", "video/%"),
                "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
                while (c.moveToNext() && out.size < limit * 2)
                    out.add(GVideo(ContentUris.withAppendedId(coll, c.getLong(0)), c.getString(1) ?: "video.mp4", c.getLong(2) * 1000,
                        mine, runCatching { c.getLong(3) }.getOrDefault(0L)))
            }
        }
    }
    q(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "Movies/Syncro/", true)
    q(MediaStore.Downloads.EXTERNAL_CONTENT_URI, "Download/Syncro/Videos/", false)
    val mineNames = out.filter { it.mine }.map { it.name }.toSet()
    return out.filter { it.mine || it.name !in mineNames }.sortedByDescending { it.ts }.take(limit)
}

/** Borra videos del historial (solo los que creó Syncro, así no pide permiso). Devuelve cuántos se borraron. */
fun deleteVideos(ctx: Context, list: List<GVideo>): Int =
    list.count { runCatching { ctx.contentResolver.delete(it.uri, null, null) > 0 }.getOrDefault(false) }

private fun fmtDur(ms: Long): String {
    if (ms <= 0) return ""
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

/** Abre el reproductor del sistema para un video del historial. */
fun openVideo(ctx: Context, v: GVideo) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(v.uri, "video/*")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** Miniatura cuadrada de un video del historial con ícono de reproducir y duración; `marked` dibuja la marca de selección. */
@Composable
fun VideoThumb(v: GVideo, modifier: Modifier = Modifier, marked: Boolean? = null) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, v.uri) {
        value = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.loadThumbnail(v.uri, android.util.Size(360, 360), null).asImageBitmap() }.getOrNull() }
    }
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Icon(Icons.Outlined.PlayCircle, null, Modifier.align(Alignment.Center).size(30.dp), tint = Color.White)
        if (v.durMs > 0) Text(fmtDur(v.durMs), color = Color.White, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp))
        if (marked != null) {
            if (marked) Box(Modifier.fillMaxSize().background(Color(0x66000000)))
            Icon(if (marked) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked, null,
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp), tint = Color.White)
        }
    }
}
