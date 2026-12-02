package app.syncro.svc

import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.content.Context
import android.os.Build
import app.syncro.R
import app.syncro.ui.MainActivity

/**
 * Acceso directo en el Inicio del teléfono que abre Syncro directo en «Control TV» (sin pasar por el panel
 * principal), para la TV emparejada. Funciona en cualquier launcher que soporte accesos directos fijados (Android 8+).
 */
object TvShortcut {
    private const val ID = "tv_remote_shortcut"

    fun canPin(ctx: Context): Boolean = Build.VERSION.SDK_INT >= 26 &&
        runCatching { ctx.getSystemService(ShortcutManager::class.java)?.isRequestPinShortcutSupported == true }.getOrDefault(false)

    /** Pide al launcher que fije el acceso directo. Devuelve false si el launcher del teléfono no lo soporta. */
    fun pin(ctx: Context): Boolean {
        if (!canPin(ctx)) return false
        val sm = ctx.getSystemService(ShortcutManager::class.java) ?: return false
        val intent = Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("route", "tvr")
        val info = ShortcutInfo.Builder(ctx, ID)
            .setShortLabel("Control TV").setLongLabel("Control remoto de TV (Syncro)")
            .setIcon(Icon.createWithResource(ctx, R.mipmap.ic_launcher))
            .setIntent(intent).build()
        return runCatching { sm.requestPinShortcut(info, null) }.getOrDefault(false)
    }
}
