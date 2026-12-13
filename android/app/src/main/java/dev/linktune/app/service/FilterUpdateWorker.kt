package dev.linktune.app.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.linktune.app.LinkTuneApp

class FilterUpdateWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? LinkTuneApp ?: return Result.failure()
        val res = app.filterManager.updateAllEnabled()
        return if (res.isSuccess) Result.success() else Result.retry()
    }
}
