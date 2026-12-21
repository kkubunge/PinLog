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
    fun recordRun(newProcessedKeys: Collection<String>, summary: AutoScanRunSummary) {
        val merged = LinkedHashSet<String>(cached.processedMediaKeys.size + newProcessedKeys.size)
        merged.addAll(cached.processedMediaKeys)
        merged.addAll(newProcessedKeys)
        val trimmed = if (merged.size > MAX_PROCESSED_KEYS) {
            merged.toList().takeLast(MAX_PROCESSED_KEYS)
        } else {
            merged.toList()
        }
        persist(AutoScanPersistedState(processedMediaKeys = trimmed, lastRun = summary))
    }

    @Synchronized
    fun clearProcessedHistory() {
        persist(cached.copy(processedMediaKeys = emptyList()))
    }

    companion object {
        const val MAX_PROCESSED_KEYS = 30_000
    }
}
