package com.kkubunge.pinlog

import com.kkubunge.pinlog.update.AppUpdater
import com.kkubunge.pinlog.update.RemoteVersionInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun detectsNewerVersionByCodeOrBuildId() {
        val sameCodeSameBuild = RemoteVersionInfo(
            versionCode = 105,
            versionName = "1.0.5",
            buildId = "abc1234",
            apkUrl = "https://example.com/PinLog-debug.apk",
        )
        assertFalse(AppUpdater.isNewerVersion(105, "abc1234", sameCodeSameBuild))

        val higherCode = sameCodeSameBuild.copy(versionCode = 106, versionName = "1.0.6")
        assertTrue(AppUpdater.isNewerVersion(105, "abc1234", higherCode))

        val sameCodeDifferentBuild = sameCodeSameBuild.copy(buildId = "def5678")
        assertTrue(AppUpdater.isNewerVersion(105, "abc1234", sameCodeDifferentBuild))
        assertFalse(AppUpdater.isNewerVersion(105, "local", sameCodeDifferentBuild))
    }
}
