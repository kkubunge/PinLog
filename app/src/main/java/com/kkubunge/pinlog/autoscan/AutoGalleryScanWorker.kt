package com.kkubunge.pinlog.autoscan

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.kkubunge.pinlog.App

/**
 * 예약된 시각에 백그라운드에서 갤러리를 자동 스캔하고,
 * 여전히 활성화되어 있으면 다음 주기의 일회성 워커를 재예약한다.
 */
class AutoGalleryScanWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? App ?: return Result.failure()
        val currentSettings = app.repository.database.value.settings.autoScan
        if (!currentSettings.enabled) {
            return Result.success()
        }

        try {
            app.autoScanEngine.runScan(isManual = false)
        } finally {
            val latestSettings = app.repository.database.value.settings.autoScan
            if (latestSettings.enabled) {
                AutoScanScheduler.syncSchedule(applicationContext, latestSettings)
            }
        }
        return Result.success()
    }
}
