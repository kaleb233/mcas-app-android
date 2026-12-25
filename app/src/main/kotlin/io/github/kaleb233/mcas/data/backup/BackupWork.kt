package io.github.kaleb233.mcas.data.backup

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/** When automatic backups run; WorkManager on the phone, a fake in tests. */
interface BackupScheduler {
    /** The daily job; one that exists is kept (with its timing). */
    fun schedule()

    /** One backup now, also when the last one is younger than 20 hours (a new folder). */
    fun runNow()

    fun cancel()
}

/**
 * The daily backup as a periodic WorkManager job: only with enough battery and storage. WorkManager starts on demand
 * (the manifest removes its start-up initializer), so the screenshot tests never start it, nor does client mode without
 * an energy value that waits.
 */
class WorkManagerScheduler(private val context: Context) : BackupScheduler {
    private val work: WorkManager get() = WorkManager.getInstance(context)

    override fun schedule() {
        val request = PeriodicWorkRequestBuilder<BackupWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).build())
            .build()
        work.enqueueUniquePeriodicWork(DAILY, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    override fun runNow() {
        val request = OneTimeWorkRequestBuilder<BackupWorker>().setInputData(workDataOf(BackupWorker.FORCE to true)).build()
        work.enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, request)
    }

    override fun cancel() {
        work.cancelUniqueWork(DAILY)
        work.cancelUniqueWork(NOW)
    }

    companion object {
        const val DAILY = "backup-daily"
        const val NOW = "backup-now"
    }
}

/**
 * One run of [BackupService.runAutomatic] ([backup]). Always succeeds: a failure is recorded and shown, and the next
 * day tries again.
 */
class BackupWorker(context: Context, params: WorkerParameters, private val backup: suspend (force: Boolean) -> Unit) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        backup(inputData.getBoolean(FORCE, false))
        return Result.success()
    }

    companion object {
        const val FORCE = "force"
    }
}
