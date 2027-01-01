package com.mamay.eduvark_newrepo.core.files

import android.content.ContextWrapper
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MaterialFileStoreInstrumentedTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    // Isolate the test under the existing FileProvider path, outside user downloads.
    private val scratch = File(app.cacheDir, "materials/test-${UUID.randomUUID()}")
    private val store = AndroidMaterialFileStore(object : ContextWrapper(app) {
        override fun getCacheDir(): File = scratch
    })
    private val directory = File(scratch, "materials")

    @After
    fun cleanup() {
        scratch.deleteRecursively()
    }

    @Test
    fun completedDownloadsStayBoundedWithoutRemovingAnActiveDownload() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val slow = async {
            store.saveTempFile("slow", "same.pdf", "application/pdf") {
                it.write(41)
                started.complete(Unit)
                finish.await()
                it.write(42)
            }
        }
        started.await()
        try {
            repeat(12) { n ->
                val uri = store.saveTempFile("fast", "same.pdf", "application/pdf") {
                    it.write(n)
                }
                assertEquals(n, app.contentResolver.openInputStream(Uri.parse(uri))!!.use { it.read() })
            }
        } finally {
            finish.complete(Unit)
        }
        val uri = slow.await()
        val bytes = app.contentResolver.openInputStream(Uri.parse(uri))!!.use { it.readBytes() }
        assertEquals(listOf<Byte>(41, 42), bytes.toList())
        assertEquals(10, directory.listFiles()!!.size)
    }

    @Test
    fun failedDownloadLeavesNoPartialFile() = runBlocking {
        try {
            store.saveTempFile("partial", "case.pdf", "application/pdf") {
                it.write(42)
                throw IOException("interrupted")
            }
            fail("Expected the download to fail")
        } catch (failure: IOException) {
            assertEquals("interrupted", failure.message)
        }
        assertTrue(directory.listFiles().isNullOrEmpty())
    }
}
