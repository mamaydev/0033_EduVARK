package com.mamay.eduvark_newrepo.view.navigation

import android.Manifest
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import com.mamay.eduvark_newrepo.MainActivity
import com.mamay.eduvark_newrepo.core.datastore.SessionSnapshot
import com.mamay.eduvark_newrepo.core.datastore.SessionStore
import com.mamay.eduvark_newrepo.core.datastore.SettingsStore
import com.mamay.eduvark_newrepo.domain.model.AuthSession
import com.mamay.eduvark_newrepo.domain.model.UserProfile
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Production-wiring recreation proof. MainActivity + Hilt + DataStore are the
 * real graph; only the backend is replaced by a local fixture. The fixture
 * counts /auth/me calls, so a recreated HomeViewModel would be visible even if
 * the screen happened to look the same. State restoration (process death) is
 * covered separately by SessionOwnershipInstrumentedTest.
 */
@RunWith(AndroidJUnit4::class)
class MainActivityRecreationInstrumentedTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var server: AuthFixtureServer
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var ownerKey: String

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.executeShellCommand(
            "pm grant ${instrumentation.targetContext.packageName} ${Manifest.permission.ACCESS_LOCAL_NETWORK}",
        ).close()
        server = AuthFixtureServer()
        val context = instrumentation.targetContext
        runBlocking {
            val store = SessionStore(context)
            store.saveSession(
                AuthSession(
                    accessToken = "fixture-access",
                    refreshToken = "fixture-refresh",
                    user = UserProfile(
                        id = "fixture-user",
                        loginId = "fixture",
                        fullName = "Fixture Student",
                        role = UserRole.STUDENT,
                        mustChangePassword = false,
                        activeVark = VarkType.VISUAL,
                    ),
                    varkRequired = false,
                    activeVark = VarkType.VISUAL,
                ),
            )
            SettingsStore(context).saveBaseUrl(server.baseUrl)
            val active = store.session.first { it is SessionSnapshot.Active }
            ownerKey = SessionNavOwner.from(active).key
        }
        scenario = ActivityScenario.launch(
            Intent(context, MainActivity::class.java)
                .putExtra("api_base_url", server.baseUrl),
        )
        compose.waitUntil(timeoutMillis = 20_000) { server.meRequests.get() >= 1 }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        if (::scenario.isInitialized) scenario.close()
        if (::server.isInitialized) server.close()
    }

    @Test
    fun recreateKeepsTheSameShellStoreAndDoesNotReloadHome() {
        val firstOwner = ownerStore()
        val firstProbe = ViewModelProvider(firstOwner)[RetentionProbeViewModel::class.java]
        assertEquals(1, server.meRequests.get())
        assertHomeErrorVisible()

        scenario.recreate()
        compose.waitForIdle()
        // Give a wrongly recreated HomeViewModel a chance to issue its load.
        Thread.sleep(1_500)
        compose.waitForIdle()

        val secondOwner = ownerStore()
        assertSame(
            "the same owner key must keep its ViewModelStore across Activity recreation",
            firstOwner,
            secondOwner,
        )
        assertSame(
            "ViewModels in the retained shell store must keep their identity",
            firstProbe,
            ViewModelProvider(secondOwner)[RetentionProbeViewModel::class.java],
        )
        assertEquals(
            "Activity recreation must not trigger another Home load",
            1,
            server.meRequests.get(),
        )
        assertHomeErrorVisible()
        val snapshot = runBlocking {
            SessionStore(target()).session.first { it !is SessionSnapshot.Loading }
        }
        assertTrue("the session must stay active", snapshot is SessionSnapshot.Active)
    }

    private fun assertHomeErrorVisible() {
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText("Permintaan gagal.").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun target() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun ownerStore(): SessionViewModelStoreOwner {
        lateinit var owner: SessionViewModelStoreOwner
        scenario.onActivity { activity ->
            val host = ViewModelProvider(activity)[SessionViewModelStoreHost::class.java]
            owner = host.ownerFor(ownerKey)
        }
        return owner
    }

    class RetentionProbeViewModel : ViewModel()

    /** HTTP fixture; 500 keeps Home in a stable error state without a backend. */
    private class AuthFixtureServer : AutoCloseable {
        private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val baseUrl = "http://127.0.0.1:${socket.localPort}/api/v1/"
        val meRequests = AtomicInteger()
        private val thread = Thread {
            try {
                while (!socket.isClosed) {
                    socket.accept().use { connection ->
                        val reader = connection.getInputStream().bufferedReader()
                        val requestLine = reader.readLine().orEmpty()
                        var line = reader.readLine()
                        while (line != null && !line.isEmpty()) line = reader.readLine()
                        if (requestLine.contains("/auth/me")) meRequests.incrementAndGet()
                        val body = "{}".toByteArray()
                        val head = "HTTP/1.1 500 Internal Server Error\r\n" +
                            "Content-Type: application/json\r\n" +
                            "Content-Length: ${body.size}\r\n" +
                            "Connection: close\r\n\r\n"
                        connection.getOutputStream().apply {
                            write(head.toByteArray())
                            write(body)
                            flush()
                        }
                    }
                }
            } catch (_: IOException) {
                // close() interrupts accept().
            }
        }.apply { isDaemon = true; start() }

        override fun close() {
            socket.close()
            thread.join(2_000)
        }
    }
}
