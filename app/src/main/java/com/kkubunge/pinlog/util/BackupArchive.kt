package com.kkubunge.pinlog.util

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 통합 백업 ZIP(`pinlog_data.json` + `media/<파일>`) 쓰기/읽기 순수 JVM 유틸.
 * Android 의존성이 없어 단위 테스트로 라운드트립을 검증한다.
 *
 * 보안: 복원 시 엔트리 이름은 경로 구성요소를 모두 버리고 파일명만 사용하며(Zip Slip 방지),
 * `..`·경로 구분자·허용되지 않은 문자가 포함된 이름은 건너뛴다.
 */
object BackupArchive {
    const val DB_ENTRY_NAME = "pinlog_data.json"
    const val MEDIA_ENTRY_PREFIX = "media/"

    private val SAFE_FILE_NAME = Regex("^[A-Za-z0-9._-]{1,120}$")
    private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)

    data class WriteStats(
        val mediaWritten: Int,
        val mediaMissing: Int,
        val bytesWritten: Long,
    )

    data class ReadResult(
        val databaseJson: String,
        val extractedFiles: List<File>,
        val skippedEntries: Int,
    )

    /** 스트림 선두 4바이트가 ZIP 로컬 파일 헤더(`PK`)인지 판별한다. */
    fun isZipHeader(head: ByteArray): Boolean {
        if (head.size < ZIP_MAGIC.size) return false
        for (i in ZIP_MAGIC.indices) {
            if (head[i] != ZIP_MAGIC[i]) return false
        }
        return true
    }

    /**
     * 엔트리 이름에서 안전한 파일명만 추출한다. 디렉터리 엔트리·경로 탈출·비허용 문자는 null.
     */
    fun safeMediaFileName(entryName: String): String? {
        val normalized = entryName.replace('\\', '/')
        if (normalized.endsWith("/")) return null
        if (!normalized.startsWith(MEDIA_ENTRY_PREFIX)) return null
        if (normalized.split('/').any { it == ".." }) return null
        val base = normalized.substringAfterLast('/')
        if (base.isBlank() || base == "." || base == "..") return null
        if (!SAFE_FILE_NAME.matches(base)) return null
        return base
    }

    /**
     * [databaseJson]과 [mediaFiles]를 ZIP으로 기록한다. 존재하지 않는 미디어 파일은 건너뛰고 개수만 집계한다.
     * 사진·동영상은 이미 압축된 포맷이므로 속도 우선(`BEST_SPEED`)으로 기록한다.
     */
    fun write(output: OutputStream, databaseJson: String, mediaFiles: List<File>): WriteStats {
        var written = 0
        var missing = 0
        var bytes = 0L
        val buffer = ByteArray(64 * 1024)

        ZipOutputStream(BufferedOutputStream(output)).use { zos ->
            zos.setLevel(Deflater.BEST_SPEED)

            zos.putNextEntry(ZipEntry(DB_ENTRY_NAME))
            val jsonBytes = databaseJson.toByteArray(Charsets.UTF_8)
            zos.write(jsonBytes)
            zos.closeEntry()
            bytes += jsonBytes.size

            val seen = HashSet<String>()
            for (file in mediaFiles) {
                if (!seen.add(file.name)) continue
                if (!file.isFile) {
                    missing++
                    continue
                }
                zos.putNextEntry(ZipEntry(MEDIA_ENTRY_PREFIX + file.name))
                file.inputStream().buffered().use { fis ->
                    var read: Int
                    while (fis.read(buffer).also { read = it } != -1) {
                        zos.write(buffer, 0, read)
                        bytes += read
                    }
                }
                zos.closeEntry()
                written++
            }
            zos.finish()
        }
        return WriteStats(mediaWritten = written, mediaMissing = missing, bytesWritten = bytes)
    }

    /**
     * ZIP을 읽어 DB JSON 문자열과 [mediaOutDir]에 풀어낸 미디어 파일 목록을 돌려준다.
     * DB JSON 엔트리가 없으면 [IllegalArgumentException].
     */
    fun read(input: InputStream, mediaOutDir: File): ReadResult {
        var databaseJson: String? = null
        val extracted = ArrayList<File>()
        var skipped = 0
        val buffer = ByteArray(64 * 1024)
        mediaOutDir.mkdirs()

        ZipInputStream(BufferedInputStream(input)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name.replace('\\', '/')
                when {
                    entry.isDirectory -> Unit
                    name == DB_ENTRY_NAME || name.endsWith("/$DB_ENTRY_NAME") -> {
                        databaseJson = zis.readBytes().toString(Charsets.UTF_8)
                    }
                    else -> {
                        val safeName = safeMediaFileName(name)
                        if (safeName == null) {
                            skipped++
                        } else {
                            val outFile = File(mediaOutDir, safeName)
                            outFile.outputStream().buffered().use { fos ->
                                var len: Int
                                while (zis.read(buffer).also { len = it } != -1) {
                                    fos.write(buffer, 0, len)
                                }
                            }
                            extracted.add(outFile)
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val json = databaseJson
            ?: throw IllegalArgumentException("백업 파일에 $DB_ENTRY_NAME 이(가) 없습니다.")
        return ReadResult(databaseJson = json, extractedFiles = extracted, skippedEntries = skipped)
    }
}
