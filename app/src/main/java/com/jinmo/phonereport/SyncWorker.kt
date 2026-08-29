package com.jinmo.phonereport

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * 밀린 문자와 녹음을 올린다.
 *
 * 문자는 도착 즉시 예약되고, 녹음은 언제 생겼는지 알 수 없으므로
 * 주기적으로 훑는다. 실패하면 WorkManager 가 알아서 다시 시도한다.
 */
class SyncWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val context = applicationContext
        val settings = Settings(context)
        if (!settings.isReady) {
            return@withContext Result.success()   // 설정 전이면 조용히 넘어간다
        }

        val db = Db.get(context)

        // 1. 문자 - 여러 건을 한 번에 보낸다
        while (true) {
            val batch = db.pendingSms()
            if (batch.isEmpty()) break

            val result = Uploader.uploadSms(settings, batch)
            if (!result.ok) return@withContext Result.retry()

            db.markSmsSynced(batch.map { it.id })
        }

        // 2. 녹음 - 파일이 크므로 한 건씩 보낸다
        for (recording in CallScanner.findNew(context)) {
            val result = Uploader.uploadCall(context, settings, recording)
            if (!result.ok) return@withContext Result.retry()

            db.markCallUploaded(recording.mediaId, recording.fileName)
        }

        Result.success()
    }
}

object SyncScheduler {

    private const val ONE_SHOT = "sync_now"
    private const val PERIODIC = "sync_periodic"

    private val constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    /** 문자가 왔을 때처럼 지금 바로 올려야 할 때 */
    fun requestSync(context: Context) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()

        WorkManager.getInstance(context)
            .enqueueUniqueWork(ONE_SHOT, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    /**
     * 녹음 파일을 놓치지 않기 위한 주기 실행.
     * 안드로이드가 허용하는 최소 주기가 15분이다.
     */
    fun schedulePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }
}
