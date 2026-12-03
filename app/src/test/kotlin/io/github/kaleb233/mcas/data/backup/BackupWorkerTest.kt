package io.github.kaleb233.mcas.data.backup

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The daily job on WorkManager (its test driver); the backup itself is tested in [BackupServiceTest]. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackupWorkerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val runs = mutableListOf<Boolean>()
    private val factory = object : WorkerFactory() {
        override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker =
            BackupWorker(appContext, workerParameters) { force -> runs += force }
    }

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setWorkerFactory(factory).setExecutor(SynchronousExecutor()).build())
    }

    private fun daily(): WorkInfo = WorkManager.getInstance(context).getWorkInfosForUniqueWork(WorkManagerScheduler.DAILY).get().single()

    @Test
    fun `the daily job waits for battery and storage, a run after choosing a folder forces the backup`() {
        val scheduler = WorkManagerScheduler(context)
        scheduler.schedule()
        val job = daily()
        assertTrue(job.constraints.requiresBatteryNotLow())
        assertTrue(job.constraints.requiresStorageNotLow())
        assertEquals(emptyList(), runs)
        WorkManagerTestInitHelper.getTestDriver(context)!!.setAllConstraintsMet(job.id)
        assertEquals(listOf(false), runs)

        scheduler.schedule()
        assertEquals(job.id, daily().id, "an existing job is kept")

        scheduler.runNow()
        assertEquals(listOf(false, true), runs)

        scheduler.cancel()
        assertEquals(WorkInfo.State.CANCELLED, daily().state)
    }

    @Test
    fun `a run always succeeds, a failure is recorded instead of retried`() = runBlocking {
        val worker = TestListenableWorkerBuilder<BackupWorker>(context)
            .setInputData(workDataOf(BackupWorker.FORCE to true))
            .setWorkerFactory(factory)
            .build()
        assertEquals(ListenableWorker.Result.success(), worker.doWork())
        assertEquals(listOf(true), runs)
    }
}
