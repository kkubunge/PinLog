package com.kkubunge.pinlog

import android.app.Application
import com.kkubunge.pinlog.autoscan.AutoScanScheduler
import com.kkubunge.pinlog.autoscan.GalleryAutoScanEngine
import com.kkubunge.pinlog.data.PinLogRepository
import com.kkubunge.pinlog.update.AppUpdater

class App : Application() {
    lateinit var repository: PinLogRepository
        private set

    lateinit var updater: AppUpdater
        private set

    lateinit var autoScanEngine: GalleryAutoScanEngine
        private set

    override fun onCreate() {
        super.onCreate()
        repository = PinLogRepository(applicationContext)
        updater = AppUpdater(applicationContext)
        autoScanEngine = GalleryAutoScanEngine(applicationContext, repository)

        // 앱 시작 시 자동 스캔 예약 상태를 기존 시각이 밀리지 않도록 유지(KEEP)
        AutoScanScheduler.ensureScheduledIfEnabled(
            applicationContext,
            repository.database.value.settings.autoScan,
        )

        if (repository.database.value.settings.autoCheckUpdateOnLaunch) {
            updater.checkForUpdate(silentIfUpToDate = true)
        }
    }
}
