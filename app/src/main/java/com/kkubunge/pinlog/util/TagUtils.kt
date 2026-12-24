package com.kkubunge.pinlog.util

/**
 * 사용자 입력 커스텀 태그 정규화.
 * - 앞뒤 공백·선행 `#` 제거, 연속 공백 1칸으로 축약, 최대 [MAX_TAG_LENGTH]자.
 * - 쉼표(`,`)·`#` 로 여러 태그를 한 번에 입력할 수 있다(예: `"#제주올레, 오름"` → `[제주올레, 오름]`).
 */
object TagUtils {
    const val MAX_TAG_LENGTH = 20

    fun normalizeTag(raw: String): String? {
        val cleaned = raw.trim()
            .trimStart('#')
            .trim()
            .replace(Regex("\\s+"), " ")
        if (cleaned.isBlank()) return null
        return cleaned.take(MAX_TAG_LENGTH).trim().takeIf { it.isNotBlank() }
    }

    fun parseTags(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return raw.split(',', '#')
            .mapNotNull { normalizeTag(it) }
            .distinct()
    }
}
