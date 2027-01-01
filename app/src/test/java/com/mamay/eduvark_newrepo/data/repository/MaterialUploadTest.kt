package com.mamay.eduvark_newrepo.data.repository

import com.mamay.eduvark_newrepo.data.remote.ApiExecutor
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.UploadPayload
import com.mamay.eduvark_newrepo.view.lecturer.materials.snapshotUpload
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okio.Buffer
import okio.ForwardingSink
import okio.blackholeSink
import okio.buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MaterialUploadTest {
    @get:Rule
    val cache = TemporaryFolder()

    @Test
    fun snapshotReadsProviderOnceAndReplaysOriginalBytesEvenAfterSameSizeChange() = runTest {
        var opens = 0
        val provider = byteArrayOf(1, 2, 3)
        val original = provider.clone()
        val snapshot = snapshotUpload(cache.root, "modul.pdf", "application/pdf", declaredSize = 42) {
            check(++opens == 1)
            assertTrue(cache.root.listFiles()!!.isEmpty())
            provider.inputStream()
        }
        val body = snapshot.payload.toFilePart().body
        provider.fill(4)
        snapshot.use {
            assertEquals(3L, body.contentLength())
            repeat(2) {
                val sink = Buffer()
                body.writeTo(sink)
                assertArrayEquals(original, sink.readByteArray())
            }
        }
        assertEquals(1, opens)
        assertThrows(IOException::class.java) { body.writeTo(Buffer()) }
        assertTrue(cache.root.listFiles()!!.isEmpty())
    }

    @Test
    fun snapshotClosesInputOnCancellationOrReadFailureAndLeavesNoNamedFiles() = runTest {
        var closed = 0
        val job = launch {
            snapshotUpload(cache.root, "modul.pdf", "application/pdf") {
                object : ByteArrayInputStream(ByteArray(64_000)) {
                    override fun read(bytes: ByteArray, start: Int, length: Int): Int {
                        this@launch.cancel()
                        return super.read(bytes, start, length)
                    }
                    override fun close() { closed++ }
                }
            }
        }
        job.join()
        assertTrue(job.isCancelled)
        val failure = runCatching {
            snapshotUpload(cache.root, "modul.pdf", "application/pdf") {
                object : InputStream() {
                    override fun read(): Int = throw IOException()
                    override fun close() { closed++ }
                }
            }
        }.exceptionOrNull()
        assertTrue(failure is IOException)
        assertEquals(2, closed)
        assertTrue(cache.root.listFiles()!!.isEmpty())
    }

    @Test
    fun filePartOpensLazilyAndReplaysFromStartAfterSessionRefresh() {
        val bytes = ByteArray(48_123) { it.toByte() }
        var opened = 0
        var closed = 0
        val part = UploadPayload("modul.pdf", "application/pdf", bytes.size.toLong()) {
            opened++
            object : ByteArrayInputStream(bytes) {
                override fun close() { closed++ }
            }
        }.toFilePart()

        assertEquals("form-data; name=\"file\"; filename=\"modul.pdf\"", part.headers?.get("Content-Disposition"))
        assertEquals("application/pdf", part.body.contentType().toString())
        assertEquals(bytes.size.toLong(), part.body.contentLength())
        assertEquals(0, opened)
        repeat(2) {
            val sink = Buffer()
            part.body.writeTo(sink)
            assertArrayEquals(bytes, sink.readByteArray())
        }
        assertEquals(2, opened)
        assertEquals(2, closed)
    }

    @Test
    fun accepts100MiBWithoutReadingTheWholeFileBeforeWriting() {
        val size = 104_857_600L
        val input = GeneratedFile(size)
        var written = 0L
        val sink = object : ForwardingSink(blackholeSink()) {
            override fun write(source: Buffer, byteCount: Long) {
                assertTrue(input.consumed - written <= 64 * 1024)
                super.write(source, byteCount)
                written += byteCount
            }
        }.buffer()
        UploadPayload("demo.mp4", "video/mp4", size) { input }.toFilePart().body.writeTo(sink)
        sink.flush()
        assertEquals(size, written)
        assertTrue(input.closed)
    }

    @Test
    fun acceptsExactLimitAndStopsOneByteAboveLimitEvenWithNoSizeHint() = runTest {
        snapshotUpload(cache.root, "demo.mp4", "video/mp4") { GeneratedFile(104_857_600) }.use {
            assertEquals(104_857_600L, it.payload.toFilePart().body.contentLength())
        }
        val provider = GeneratedFile(Long.MAX_VALUE)
        snapshotUpload(cache.root, "demo.mp4", "video/mp4") { provider }.use {
            val failure = assertThrows(AppFailure.Api::class.java) { it.payload.toFilePart() }
            assertEquals("FILE_TOO_LARGE", failure.code)
            assertEquals(413, failure.statusCode)
        }
        assertEquals(104_857_601L, provider.consumed)
        assertTrue(provider.closed)
        assertTrue(cache.root.listFiles()!!.isEmpty())
    }

    @Test
    fun rejectsChangedFilesAndRevokedUrisWithoutTreatingThemAsNetworkFailures() = runTest {
        val executor = ApiExecutor(Json)
        for (size in listOf(11L, 13L)) {
            val input = GeneratedFile(size)
            val body = UploadPayload("modul.pdf", "application/pdf", 12) { input }.toFilePart().body
            val failure = runCatching { executor.executeUpload { body.writeTo(Buffer()) } }.exceptionOrNull()
            assertSame(AppFailure.UploadRead, failure)
            assertTrue(input.closed)
        }
        val revoked = UploadPayload("modul.pdf", "application/pdf", 12) {
            throw SecurityException()
        }.toFilePart().body
        val failure = runCatching { executor.executeUpload { revoked.writeTo(Buffer()) } }.exceptionOrNull()
        assertSame(AppFailure.UploadRead, failure)
        val brokenClose = UploadPayload("modul.pdf", "application/pdf", 12) {
            object : ByteArrayInputStream(ByteArray(12)) {
                override fun close(): Unit = throw IOException()
            }
        }.toFilePart().body
        val closeError = runCatching { executor.executeUpload { brokenClose.writeTo(Buffer()) } }.exceptionOrNull()
        assertSame(AppFailure.UploadRead, closeError)
    }

    @Test
    fun networkWriteFailureClosesTheStreamAndKeepsNetworkError() = runTest {
        val input = GeneratedFile(64_000)
        val body = UploadPayload("modul.pdf", "application/pdf", 64_000) { input }.toFilePart().body
        val sink = object : ForwardingSink(blackholeSink()) {
            override fun write(source: Buffer, byteCount: Long) { throw IOException() }
        }.buffer()
        val error = runCatching { ApiExecutor(Json).executeUpload { body.writeTo(sink) } }.exceptionOrNull()
        assertSame(AppFailure.Network, error)
        assertTrue(input.closed)
    }

    private class GeneratedFile(private val size: Long) : InputStream() {
        var consumed = 0L
        var closed = false
        override fun read() = error("Expected a bounded bulk read")
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (consumed == size) return -1
            val count = minOf(length.toLong(), size - consumed).toInt()
            consumed += count
            return count
        }
        override fun close() { closed = true }
    }
}
