package com.kkubunge.pinlog

import com.kkubunge.pinlog.util.BackupArchive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupArchiveTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun roundTripWritesJsonAndMediaAndSkipsMissingFiles() {
        val mediaDir = tmp.newFolder("media")
        val photo = File(mediaDir, "pin_1_abc.jpg").apply { writeBytes(ByteArray(3000) { (it % 251).toByte() }) }
        val video = File(mediaDir, "pin_2_def.mp4").apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5)) }
        val missing = File(mediaDir, "pin_3_ghi.jpg")
        val json = """{"version":1,"logs":[],"customRegions":[],"settings":{}}"""

        val out = ByteArrayOutputStream()
        val stats = BackupArchive.write(out, json, listOf(photo, video, missing, photo))
        assertEquals(2, stats.mediaWritten)
        assertEquals(1, stats.mediaMissing)
        assertTrue(BackupArchive.isZipHeader(out.toByteArray().copyOf(4)))

        val restoreDir = tmp.newFolder("restore")
        val result = BackupArchive.read(ByteArrayInputStream(out.toByteArray()), restoreDir)
        assertEquals(json, result.databaseJson)
        assertEquals(listOf("pin_1_abc.jpg", "pin_2_def.mp4"), result.extractedFiles.map { it.name })
        assertArrayEquals(photo.readBytes(), File(restoreDir, "pin_1_abc.jpg").readBytes())
        assertArrayEquals(video.readBytes(), File(restoreDir, "pin_2_def.mp4").readBytes())
        assertEquals(0, result.skippedEntries)
    }

    @Test
    fun rejectsPathTraversalAndUnknownEntriesButKeepsNestedJson() {
        val bytes = ByteArrayOutputStream().also { bos ->
            ZipOutputStream(bos).use { zos ->
                zos.putNextEntry(ZipEntry("backup/pinlog_data.json"))
                zos.write("{}".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("media/../evil.jpg"))
                zos.write(byteArrayOf(9))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("media/sub/"))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("other/readme.txt"))
                zos.write(byteArrayOf(9))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("media/ok_file-1.heic"))
                zos.write(byteArrayOf(7))
                zos.closeEntry()
            }
        }.toByteArray()

        val outDir = tmp.newFolder("out")
        val result = BackupArchive.read(ByteArrayInputStream(bytes), outDir)
        assertEquals("{}", result.databaseJson)
        assertEquals(listOf("ok_file-1.heic"), result.extractedFiles.map { it.name })
        assertEquals(2, result.skippedEntries)
        assertFalse(File(outDir.parentFile, "evil.jpg").exists())

        assertNull(BackupArchive.safeMediaFileName("media/"))
        assertNull(BackupArchive.safeMediaFileName("media/.."))
        assertNull(BackupArchive.safeMediaFileName("media/a b.jpg"))
        assertNull(BackupArchive.safeMediaFileName("pin_1.jpg"))
        assertEquals("pin_1.jpg", BackupArchive.safeMediaFileName("media\\nested\\pin_1.jpg"))
    }

    @Test
    fun failsWhenDatabaseJsonMissingAndDetectsNonZipHeader() {
        val bytes = ByteArrayOutputStream().also { bos ->
            ZipOutputStream(bos).use { zos ->
                zos.putNextEntry(ZipEntry("media/pin_1.jpg"))
                zos.write(byteArrayOf(1))
                zos.closeEntry()
            }
        }.toByteArray()

        val outDir = tmp.newFolder("out2")
        val error = runCatching { BackupArchive.read(ByteArrayInputStream(bytes), outDir) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)

        assertFalse(BackupArchive.isZipHeader("{\"version\":1}".toByteArray()))
        assertFalse(BackupArchive.isZipHeader(byteArrayOf(0x50, 0x4B)))
    }
}
