# R8 rules for the release build. Compose and AndroidX bring their own consumer rules; add app rules here when
# reflection or serialization needs them (from phase 3c on).

# WorkManager stores the worker's class name with each job; it must stay the same across updates (our own factory
# creates it, so WorkManager's rule for workers with the default constructor does not cover it).
-keepnames class io.github.kaleb233.mcas.data.backup.BackupWorker
-keepnames class io.github.kaleb233.mcas.data.reminder.EnergyWorker
