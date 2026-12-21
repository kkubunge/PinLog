package com.kkubunge.pinlog.autoscan

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.kkubunge.pinlog.model.AutoScanSettings
import java.util.concurrent.TimeUnit

/**
 * WorkManager 체이닝 일회성 지연 작업(OneTimeWorkRequest)으로
 * 매일/매주 지정 시각에 자동 스캔 워커를 예약·취소하는 스케줄러.
 */
object AutoScanScheduler {

    const val UNIQUE_WORK_NAME = "pinlog_auto_gallery_scan"

    /**
     * 사용자가 설정을 변경했거나 워커가 완료된 뒤 다음 실행 시각으로 즉시 교체 예약한다.
     */
    fun syncSchedule(context: Context, settings: AutoScanSettings) {
        val wm = WorkManager.getInstance(context)
        if (!settings.enabled) {
            wm.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }
        val delayMs = AutoScanScheduleCalculator.computeInitialDelayMillis(
            settings = settings,
            nowMillis = System.currentTimeMillis(),
        )
        val request = OneTimeWorkRequestBuilder<AutoGalleryScanWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .addTag(UNIQUE_WORK_NAME)
            .build()
        wm.enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    /**
     * 앱 시작 시 기존 예약 시각이 밀리지 않도록 KEEP 정책으로 예약 상태를 점검·유지한다.
     */
    fun ensureScheduledIfEnabled(context: Context, settings: AutoScanSettings) {
        val wm = WorkManager.getInstance(context)
        if (!settings.enabled) {
            wm.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }
        val delayMs = AutoScanScheduleCalculator.computeInitialDelayMillis(
            settings = settings,
            nowMillis = System.currentTimeMillis(),
        )
        val request = OneTimeWorkRequestBuilder<AutoGalleryScanWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .addTag(UNIQUE_WORK_NAME)
            .build()
        wm.enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.KEEP, request)
    }
}
