package com.kkubunge.pinlog.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.kkubunge.pinlog.App

class MainActivity : ComponentActivity() {

    private val app: App
        get() = application as App

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PinLogApp(
                repository = app.repository,
                updater = app.updater,
            )
        }
    }

    override fun onResume() {
        super.onResume()
        // '출처를 알 수 없는 앱 설치' 권한 허용 후 복귀 시 즉시 설치 창을 연다.
        app.updater.resumePendingInstallIfPermitted()
    }
}
