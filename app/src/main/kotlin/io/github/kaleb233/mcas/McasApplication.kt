package io.github.kaleb233.mcas

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import io.github.kaleb233.mcas.data.backup.BackupWorker
import io.github.kaleb233.mcas.data.reminder.EnergyWorker

class McasApplication : Application(), Configuration.Provider {
    /** Set once at the start; tests put their own in its place. */
    lateinit var graph: AppGraph
        internal set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph.create(this)
    }

    /** WorkManager starts on demand (daily backups, an energy value that waits for the server) and builds its workers from the graph. */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(
            object : WorkerFactory() {
                override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker? =
                    when (workerClassName) {
                        BackupWorker::class.java.name -> BackupWorker(appContext, workerParameters, graph.backups::runAutomatic)
                        EnergyWorker::class.java.name -> EnergyWorker(appContext, workerParameters, graph.energy::deliver)
                        else -> null
                    }
            },
        ).build()
}
