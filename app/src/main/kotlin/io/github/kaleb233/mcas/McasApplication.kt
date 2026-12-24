package io.github.kaleb233.mcas

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import io.github.kaleb233.mcas.data.backup.BackupWorker

class McasApplication : Application(), Configuration.Provider {
    /** Set once at the start; tests put their own in its place. */
    lateinit var graph: AppGraph
        internal set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph.create(this)
    }

    /** WorkManager starts on demand (standalone mode's backups) and builds its workers from the graph. */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(
            object : WorkerFactory() {
                override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker? =
                    if (workerClassName == BackupWorker::class.java.name) BackupWorker(appContext, workerParameters, graph.backups::runAutomatic) else null
            },
        ).build()
}
