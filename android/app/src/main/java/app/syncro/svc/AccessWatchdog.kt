package app.syncro.svc

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context

/**
 * Red de seguridad para cuando algunas marcas (Xiaomi, Oppo, Vivo, Huawei…) matan el proceso entero de Syncro
 * pese a la excepción de batería: el sondeo cada 15 s de [SyncroService] y el [ContentObserver] de
 * [AccessGuard] dejan de correr si el proceso ya no existe. Este trabajo lo programa el propio sistema
 * operativo (JobScheduler, persistido: sobrevive a un reinicio) cada ~15 min —el mínimo que Android permite
 * para un trabajo periódico— y no depende de que ningún proceso de Syncro siga vivo para dispararse: arranca
 * el servicio si no está corriendo y reintenta reactivar la accesibilidad si hace falta y hay permiso.
 */
class AccessWatchdog : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        runCatching {
            if (!SyncroService.running) SyncroService.start(this)
            if (AccessGuard.wanted(this) && AccessGuard.canSelfEnable(this) && !AccessGuard.enabledInSettings(this)) AccessGuard.selfEnable(this)
        }
        jobFinished(params, false)
        return false
    }

    override fun onStopJob(params: JobParameters?) = false

    companion object {
        private const val JOB_ID = 4712

        fun schedule(ctx: Context) {
            val js = ctx.getSystemService(JobScheduler::class.java) ?: return
            if (runCatching { js.allPendingJobs.any { it.id == JOB_ID } }.getOrDefault(false)) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(ctx, AccessWatchdog::class.java))
                .setPeriodic(15 * 60_000L)
                .setPersisted(true)
                .build()
            runCatching { js.schedule(job) }
        }
    }
}
