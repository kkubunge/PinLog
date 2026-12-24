package com.kkubunge.pinlog.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.kkubunge.pinlog.App
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SharedMediaPayload(
    val requestId: Long,
    val uris: List<Uri>,
)

class MainActivity : ComponentActivity() {

    private val app: App
        get() = application as App

    private val _sharedMedia = MutableStateFlow<SharedMediaPayload?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 프로세스 재생성(savedInstanceState != null) 시에는 이미 처리한 공유 인텐트를 다시 열지 않는다.
        if (savedInstanceState == null) {
            handleShareIntent(intent)
        }

        setContent {
            PinLogApp(
                repository = app.repository,
                updater = app.updater,
                autoScanEngine = app.autoScanEngine,
                sharedMediaFlow = _sharedMedia.asStateFlow(),
                onConsumeSharedMedia = { _sharedMedia.value = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // '출처를 알 수 없는 앱 설치' 권한 허용 후 복귀 시 즉시 설치 창을 연다.
        app.updater.resumePendingInstallIfPermitted()
    }

    /**
     * 외부 갤러리 `공유 → PinLog` 인텐트를 1회만 소비한다.
     * - 최근 앱 목록에서 복귀(`FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY`)한 경우는 과거 공유 인텐트가 재전달되므로 무시.
     * - 처리 후 `action`/`EXTRA_STREAM`/`clipData`를 비워 같은 인텐트 객체가 다시 평가돼도 재진입하지 않게 한다.
     */
    private fun handleShareIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) {
            clearShareIntent(intent)
            return
        }

        val uris = LinkedHashSet<Uri>()
        when (action) {
            Intent.ACTION_SEND -> {
                val single = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (single != null) uris.add(single)
            }

            Intent.ACTION_SEND_MULTIPLE -> {
                val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                list?.forEach { uris.add(it) }
            }
        }

        // 일부 갤러리 앱은 clipData에 URI를 담아 전달하므로 함께 확인
        val clip = intent.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { uris.add(it) }
            }
        }

        if (uris.isNotEmpty()) {
            _sharedMedia.value = SharedMediaPayload(
                requestId = System.currentTimeMillis(),
                uris = uris.toList().take(20),
            )
        }
        clearShareIntent(intent)
    }

    private fun clearShareIntent(intent: Intent) {
        intent.action = null
        intent.removeExtra(Intent.EXTRA_STREAM)
        intent.clipData = null
    }
}
