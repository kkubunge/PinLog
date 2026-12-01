package com.kkubunge.pinlog

import android.app.Application
import com.kkubunge.pinlog.data.PinLogRepository
import com.kkubunge.pinlog.update.AppUpdater

class App : Application() {
    lateinit var repository: PinLogRepository
        private set

    lateinit var updater: AppUpdater
        private set

    override fun onCreate() {
        super.onCreate()
        repository = PinLogRepository(applicationContext)
        updater = AppUpdater(applicationContext)

        if (repository.database.value.settings.autoCheckUpdateOnLaunch) {
            updater.checkForUpdate(silentIfUpToDate = true)
        }
    }
}
