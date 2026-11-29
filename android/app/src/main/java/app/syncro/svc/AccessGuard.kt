package app.syncro.svc

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import app.syncro.App
import app.syncro.R

/**
 * Vigila que la accesibilidad de Syncro siga activa.
 * Android la apaga si el proceso se cierra de golpe, al actualizar en algunas marcas (Xiaomi, Samsung, Oppo…)
 * o por el ahorro de batería del fabricante.
 *  - Con el permiso WRITE_SECURE_SETTINGS (se concede una sola vez por cable, ver INSTALAR.md) la vuelve a activar sola.
 *  - Sin él, avisa con una notificación que abre directamente el ajuste.
 */
object AccessGuard {
    private const val PREFS = "access_guard"
    private const val NOTIF_ID = 4711
    private var missingSince = 0L
    private var lastFix = 0L
    @Volatile var lastEvent = ""; private set

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun me(c: Context) = ComponentName(c, SyncroAccess::class.java)

    /** El usuario la quiere activa (se marca al activarse; se desmarca con «No vigilar»). */
    fun wanted(c: Context) = prefs(c).getBoolean("wanted", false)
    fun setWanted(c: Context, on: Boolean) { prefs(c).edit().putBoolean("wanted", on).apply(); if (!on) cancelNotif(c) }
    fun fixes(c: Context) = prefs(c).getInt("fixes", 0)

    fun canSelfEnable(c: Context) = c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun enabledInSettings(c: Context): Boolean {
        val cr = c.contentResolver
        val list = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        val on = runCatching { Settings.Secure.getInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED) == 1 }.getOrDefault(false)
        return on && list.split(':').any { ComponentName.unflattenFromString(it) == me(c) }
    }

    /** Escribe la lista de servicios activos con o sin Syncro (requiere WRITE_SECURE_SETTINGS). */
    private fun write(c: Context, include: Boolean): Boolean = runCatching {
        val cr = c.contentResolver
        val cur = (Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
            .split(':').filter { it.isNotBlank() && ComponentName.unflattenFromString(it) != me(c) }
        val list = if (include) cur + me(c).flattenToString() else cur
        Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, list.joinToString(":"))
        if (include) Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        true
    }.getOrDefault(false)

    /** Reactiva ahora. Si figuraba activa pero sin funcionar (tras un cierre), la apaga y enciende para que Android la vuelva a enlazar. */
    fun selfEnable(c: Context): Boolean {
        if (!canSelfEnable(c)) return false
        if (enabledInSettings(c)) { write(c, false); SystemClock.sleep(400) }
        val ok = write(c, true)
        if (ok) { lastFix = SystemClock.elapsedRealtime(); prefs(c).edit().putInt("fixes", fixes(c) + 1).apply(); lastEvent = "reactivada automáticamente" }
        return ok
    }

    /** Llamado al conectarse el servicio. */
    fun onConnected(c: Context) { missingSince = 0; setWanted(c, true); cancelNotif(c) }

    /** Revisión periódica (cada ~15 s desde el servicio en primer plano). */
    fun check(c: Context) {
        if (SyncroAccess.instance != null) { missingSince = 0; cancelNotif(c); return }
        if (!wanted(c)) return
        val now = SystemClock.elapsedRealtime()
        if (missingSince == 0L) { missingSince = now; return }          // margen: Android puede tardar en enlazarla al arrancar
        if (now - missingSince < 20_000) return
        if (canSelfEnable(c)) {
            if (now - lastFix > 30_000 && selfEnable(c)) return
            if (now - missingSince < 120_000) return                     // dale tiempo a enlazarse antes de avisar
        }
        notifyLost(c)
    }

    fun settingsIntent(c: Context): Intent {
        val comp = me(c).flattenToString()
        return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(":settings:fragment_args_key", comp)
            .putExtra(":settings:show_fragment_args", android.os.Bundle().apply { putString(":settings:fragment_args_key", comp) })
    }

    private fun notifyLost(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val open = PendingIntent.getActivity(c, 71, settingsIntent(c), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getBroadcast(c, 72, Intent(c, AccessGuardReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, App.CH_EVENTS)
            .setSmallIcon(R.drawable.ic_stat).setContentTitle("Android apagó la accesibilidad de Syncro")
            .setContentText("Toca para reactivarla. Para que no vuelva a pasar: Ajustes de Syncro → Conexión → «Accesibilidad siempre activa».")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Sin ella no se puede controlar el teléfono ni copiar el portapapeles solo. Toca para reactivarla.\n\nPara que se reactive sola: Ajustes de Syncro → Conexión → «Accesibilidad siempre activa»."))
            .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true)
            .addAction(0, "No vigilar", stop)
            .build()
        runCatching { nm.notify(NOTIF_ID, n) }
    }

    private fun cancelNotif(c: Context) { runCatching { c.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID) } }

    /** Pantalla de inicio automático del fabricante (Xiaomi, Huawei, Oppo, Vivo…); null si no hay. */
    fun autostartIntent(c: Context): Intent? {
        val cands = listOf(
            "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
            "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity",
            "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
            "com.oplus.safecenter" to "com.oplus.safecenter.permission.startup.StartupAppListActivity",
            "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
            "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
            "com.letv.android.letvsafe" to "com.letv.android.letvsafe.AutobootManageActivity",
            "com.asus.mobilemanager" to "com.asus.mobilemanager.entry.FunctionActivity",
            "com.samsung.android.lool" to "com.samsung.android.sm.battery.ui.BatteryActivity",
        )
        return cands.map { (p, a) -> Intent().setComponent(ComponentName(p, a)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            .firstOrNull { c.packageManager.resolveActivity(it, 0) != null }
    }

    const val ADB_CMD = "adb shell pm grant app.syncro android.permission.WRITE_SECURE_SETTINGS"
}

class AccessGuardReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) { AccessGuard.setWanted(context, false) }
}
