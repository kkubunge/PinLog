package com.kkubunge.pinlog.autoscan

import android.content.Context
import com.kkubunge.pinlog.model.AutoScanRunSummary
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
private data class AutoScanPersistedState(
    val processedMediaKeys: List<String> = emptyList(),
    val lastRun: AutoScanRunSummary? = null,
    /** 수동 스캔 날짜 커서(다음 수동 스캔 구간의 마지막 날, yyyy-MM-dd). 빈 값이면 오늘부터 시작. */
    val manualCursorEndDate: String = "",
)

/**
 * 백업 JSON(pinlog_data.json)을 비대화하지 않도록 자동 스캔 처리 완료 미디어 키와
 * 최근 실행 이력을 별도 경량 파일(auto_scan_state.json)에 저장한다.
 */
class AutoScanStateStore(appContext: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val stateFile = File(appContext.filesDir, "auto_scan_state.json")
    private var cached: AutoScanPersistedState = loadState()

    private fun loadState(): AutoScanPersistedState {
        if (!stateFile.exists()) return AutoScanPersistedState()
        return runCatching {
            json.decodeFromString<AutoScanPersistedState>(stateFile.readText(Charsets.UTF_8))
        }.getOrDefault(AutoScanPersistedState())
    }

    private fun persist(updated: AutoScanPersistedState) {
        cached = updated
        runCatching {
            val tmp = File(stateFile.parentFile, "${stateFile.name}.tmp")
            tmp.writeText(json.encodeToString(updated), Charsets.UTF_8)
            if (!tmp.renameTo(stateFile)) {
                tmp.copyTo(stateFile, overwrite = true)
                tmp.delete()
            }
        }
    }

    @Synchronized
    fun getProcessedKeySet(): Set<String> = cached.processedMediaKeys.toHashSet()

    @Synchronized
    fun getLastRun(): AutoScanRunSummary? = cached.lastRun

    @Synchronized
    fun getManualCursorEndDate(): String = cached.manualCursorEndDate

    @Synchronized
    fun setManualCursorEndDate(value: String) {
        if (cached.manualCursorEndDate == value) return
        persist(cached.copy(manualCursorEndDate = value))
    }

    @Synchronized
    fun recordRun(
        newProcessedKeys: Collection<String>,
        summary: AutoScanRunSummary,
        manualCursorEndDate: String = cached.manualCursorEndDate,
    ) {
        val merged = LinkedHashSet<String>(cached.processedMediaKeys.size + newProcessedKeys.size)
        merged.addAll(cached.processedMediaKeys)
        merged.addAll(newProcessedKeys)
        val trimmed = if (merged.size > MAX_PROCESSED_KEYS) {
            merged.toList().takeLast(MAX_PROCESSED_KEYS)
        } else {
            merged.toList()
        }
        persist(
            AutoScanPersistedState(
                processedMediaKeys = trimmed,
                lastRun = summary,
                manualCursorEndDate = manualCursorEndDate,
            ),
        )
    }

    /** 처리 완료 키와 수동 스캔 날짜 커서를 함께 비운다(다음 수동 스캔은 오늘부터). */
    @Synchronized
    fun clearProcessedHistory() {
        persist(cached.copy(processedMediaKeys = emptyList(), manualCursorEndDate = ""))
    }

    companion object {
        const val MAX_PROCESSED_KEYS = 30_000
    }
}
