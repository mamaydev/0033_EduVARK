package com.mamay.eduvark_newrepo.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.mamay.eduvark_newrepo.domain.model.AuthSession
import com.mamay.eduvark_newrepo.domain.model.UserProfile
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SessionStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var store: SessionStore
    private lateinit var marker: FakeSessionMarker

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + Job())
        dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(folder.root, "session.preferences_pb") },
        )
        marker = FakeSessionMarker()
        store = SessionStore(dataStore, marker)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun initialFlowIsLoadingThenEnded() = runBlocking {
        assertEquals(SessionSnapshot.Loading, store.session.first())
        assertEquals(
            SessionSnapshot.Ended(SessionEndReason.LOGGED_OUT),
            settled(),
        )
    }

    @Test
    fun anUnreadableDataStoreEndsAsLoggedOutInsteadOfHanging() = runBlocking {
        val failingDataStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow { throw IOException("unreadable") }

            override suspend fun updateData(
                transform: suspend (t: Preferences) -> Preferences,
            ): Preferences = error("updateData must not run")
        }
        val failingStore = SessionStore(failingDataStore, sessionMarker = null)

        val snapshots = failingStore.session.take(2).toList()

        assertEquals(SessionSnapshot.Loading, snapshots[0])
        assertEquals(
            SessionSnapshot.Ended(SessionEndReason.LOGGED_OUT),
            snapshots[1],
        )
    }

    @Test
    fun restoredSessionWithoutLocalMarkerIsDiscarded() = runBlocking {
        store.saveSession(activeSession().copy(varkRequired = true, activeVark = null))
        marker.present = false

        val restarted = SessionStore(dataStore, marker)

        assertEquals(
            SessionSnapshot.Ended(SessionEndReason.LOGGED_OUT),
            restarted.session.drop(1).first(),
        )
        assertTrue(restarted.readStoredSession().snapshot is SessionSnapshot.Ended)
    }

    @Test
    fun localSessionWithMarkerSurvivesRestart() = runBlocking {
        store.saveSession(activeSession())
        assertTrue(marker.present)

        val restarted = SessionStore(dataStore, marker)
        val snapshot = restarted.session.drop(1).first()

        assertTrue(snapshot is SessionSnapshot.Active)
        assertEquals(VarkType.VISUAL, (snapshot as SessionSnapshot.Active).activeVark)
    }

    @Test
    fun logoutClearsLocalMarker() = runBlocking {
        store.saveSession(activeSession())
        val active = store.readStoredSession().snapshot as SessionSnapshot.Active

        assertTrue(store.endSession(active.epoch, SessionEndReason.LOGGED_OUT))
        assertFalse(marker.present)
    }

    @Test
    fun everySuccessfulLoginGetsANewEpochEvenForTheSameAccount() = runBlocking {
        store.saveSession(activeSession("old-access", "old-refresh"))
        val first = store.readStoredSession().snapshot as SessionSnapshot.Active
        store.saveSession(activeSession("new-access", "new-refresh"))
        val second = store.readStoredSession().snapshot as SessionSnapshot.Active
        assertNotEquals(first.epoch, second.epoch)
        assertEquals(UserRole.STUDENT, second.role)
        assertEquals(VarkType.VISUAL, second.activeVark)
    }

    @Test
    fun refreshWriteIsCompareAndWriteForEpochAndRotatedToken() = runBlocking {
        store.saveSession(activeSession())
        val active = store.readStoredSession().snapshot as SessionSnapshot.Active

        assertFalse(
            store.saveRefreshedTokens(
                expectedEpoch = active.epoch + 1,
                expectedRefreshToken = "refresh-token",
                expectedCredentialVersion = 0L,
                accessToken = "stale",
                refreshToken = "stale",
            ),
        )
        assertFalse(
            store.saveRefreshedTokens(
                expectedEpoch = active.epoch,
                expectedRefreshToken = "already-rotated",
                expectedCredentialVersion = 0L,
                accessToken = "stale",
                refreshToken = "stale",
            ),
        )
        assertTrue(
            store.saveRefreshedTokens(
                expectedEpoch = active.epoch,
                expectedRefreshToken = "refresh-token",
                expectedCredentialVersion = 0L,
                accessToken = "rotated-access",
                refreshToken = "rotated-refresh",
            ),
        )
        val after = store.readStoredSession()
        assertEquals("rotated-access", after.accessToken)
        assertEquals(active.epoch, (after.snapshot as SessionSnapshot.Active).epoch)
        assertEquals(1L, after.credentialVersion)
        assertEquals("a token refresh must not write profile context", 0L, after.contextVersion)
        assertEquals(UserRole.STUDENT, (after.snapshot as SessionSnapshot.Active).role)
        assertEquals(VarkType.VISUAL, (after.snapshot as SessionSnapshot.Active).activeVark)
        assertFalse(
            store.saveRefreshedTokens(
                expectedEpoch = active.epoch,
                expectedRefreshToken = "rotated-refresh",
                expectedCredentialVersion = 0L,
                accessToken = "stale-double-refresh",
                refreshToken = "stale-double-refresh",
            ),
        )
        assertEquals("rotated-access", store.readStoredSession().accessToken)
    }

    @Test
    fun profileAndVarkWritesRejectAStaleEpoch() = runBlocking {
        store.saveSession(activeSession())
        val active = store.readStoredSession().snapshot as SessionSnapshot.Active
        assertFalse(store.updateActiveVark(active.epoch + 1, 0L, VarkType.AURAL))
        assertFalse(store.updateActiveVark(active.epoch, 99L, VarkType.AURAL))
        assertTrue(store.updateActiveVark(active.epoch, 0L, VarkType.AURAL))
        assertFalse(
            store.updateUser(
                active.epoch + 1,
                1L,
                UserProfile(
                    id = "someone-else",
                    loginId = "x",
                    fullName = "Stale",
                    role = UserRole.ADMIN,
                    mustChangePassword = false,
                    activeVark = null,
                ),
            ),
        )
        val after = store.readStoredSession().snapshot as SessionSnapshot.Active
        assertEquals(UserRole.STUDENT, after.role)
        assertEquals(VarkType.AURAL, after.activeVark)
    }

    @Test
    fun profileContextVersionRejectsStaleRoleAndVarkOnlyAfterARealChange() = runBlocking {
        store.saveSession(activeSession())
        val active = store.readStoredSession().snapshot as SessionSnapshot.Active
        val student = UserProfile(
            id = "student-id",
            loginId = "student",
            fullName = "Student",
            role = UserRole.STUDENT,
            mustChangePassword = false,
            activeVark = VarkType.VISUAL,
        )
        assertEquals(0L, store.readStoredSession().contextVersion)
        assertTrue(store.updateUser(active.epoch, 0L, student))
        assertEquals(0L, store.readStoredSession().contextVersion)

        val promoted = student.copy(mustChangePassword = true)
        assertTrue(store.updateUser(active.epoch, 0L, promoted))
        assertEquals(1L, store.readStoredSession().contextVersion)
        assertFalse(store.updateUser(active.epoch, 0L, student))
        assertEquals(
            true,
            (store.readStoredSession().snapshot as SessionSnapshot.Active).mustChangePassword,
        )

        assertTrue(store.updateActiveVark(active.epoch, 1L, VarkType.KINESTHETIC))
        assertEquals(2L, store.readStoredSession().contextVersion)
        assertTrue(store.updateActiveVark(active.epoch, 2L, VarkType.KINESTHETIC))
        assertEquals(2L, store.readStoredSession().contextVersion)
        assertFalse(store.updateActiveVark(active.epoch, 1L, VarkType.READ_WRITE))
        assertEquals(
            VarkType.KINESTHETIC,
            (store.readStoredSession().snapshot as SessionSnapshot.Active).activeVark,
        )
    }

    @Test
    fun terminalWriteCanRequireTheExactCredentialVersion() = runBlocking {
        store.saveSession(activeSession())
        val active = store.readStoredSession().snapshot as SessionSnapshot.Active
        assertTrue(
            store.saveRefreshedTokens(
                expectedEpoch = active.epoch,
                expectedRefreshToken = "refresh-token",
                expectedCredentialVersion = 0L,
                accessToken = "rotated-access",
                refreshToken = "rotated-refresh",
            ),
        )
        assertFalse(
            store.endSession(
                active.epoch,
                SessionEndReason.SESSION_EXPIRED,
                expectedCredentialVersion = 0L,
            ),
        )
        assertTrue(store.readStoredSession().snapshot is SessionSnapshot.Active)
        assertTrue(
            store.endSession(
                active.epoch,
                SessionEndReason.SESSION_EXPIRED,
                expectedCredentialVersion = 1L,
            ),
        )
        assertTrue(store.readStoredSession().snapshot is SessionSnapshot.Ended)
    }

    @Test
    fun staleTerminalWriteDoesNotEraseANewerLogin() = runBlocking {
        store.saveSession(activeSession("old-access", "old-refresh"))
        val old = store.readStoredSession().snapshot as SessionSnapshot.Active
        store.saveSession(activeSession("new-access", "new-refresh"))

        assertFalse(store.endSession(old.epoch, SessionEndReason.SESSION_EXPIRED))
        val newer = store.readStoredSession().snapshot as SessionSnapshot.Active
        assertEquals(UserRole.STUDENT, newer.role)
        assertEquals("new-access", store.readStoredSession().accessToken)

        assertTrue(store.endSession(newer.epoch, SessionEndReason.LOGGED_OUT))
        assertEquals(
            SessionSnapshot.Ended(SessionEndReason.LOGGED_OUT),
            settled(),
        )
        val afterLogout = store.readStoredSession()
        assertEquals(null, afterLogout.accessToken)
        assertEquals(null, afterLogout.refreshToken)
    }

    @Test
    fun terminalStateIsStableAcrossReadsAndANewLoginRecovers() = runBlocking {
        store.saveSession(activeSession())
        val active = store.readStoredSession().snapshot as SessionSnapshot.Active
        assertTrue(store.endSession(active.epoch, SessionEndReason.PASSWORD_CHANGED))
        assertEquals(
            SessionSnapshot.Ended(SessionEndReason.PASSWORD_CHANGED),
            settled(),
        )
        assertEquals(
            SessionSnapshot.Ended(SessionEndReason.PASSWORD_CHANGED),
            settled(),
        )

        store.saveSession(activeSession("recovered-access", "recovered-refresh"))
        val recovered = store.readStoredSession().snapshot as SessionSnapshot.Active
        assertTrue(recovered.epoch > active.epoch)
    }

    @Test
    fun legacyPreferencesWithoutEpochRemainActiveAtEpochZero() {
        val preferences = androidx.datastore.preferences.core.mutablePreferencesOf(
            androidx.datastore.preferences.core.stringPreferencesKey("access_token") to "a",
            androidx.datastore.preferences.core.stringPreferencesKey("refresh_token") to "r",
            androidx.datastore.preferences.core.stringPreferencesKey("role") to "STUDENT",
            androidx.datastore.preferences.core.stringPreferencesKey("active_vark") to "VISUAL",
        )

        val snapshot = preferences.toSessionSnapshot()
        assertTrue(snapshot is SessionSnapshot.Active)
        val active = snapshot as SessionSnapshot.Active
        assertEquals(0L, active.epoch)
        assertEquals(UserRole.STUDENT, active.role)
        assertFalse(active.varkRequired)
        assertEquals(VarkType.VISUAL, active.activeVark)
    }

    @Test
    fun endedMarkerWinsEvenIfLegacyTokensRemain() {
        val preferences = androidx.datastore.preferences.core.mutablePreferencesOf(
            androidx.datastore.preferences.core.stringPreferencesKey("access_token") to "a",
            androidx.datastore.preferences.core.stringPreferencesKey("refresh_token") to "r",
            androidx.datastore.preferences.core.stringPreferencesKey("role") to "STUDENT",
            androidx.datastore.preferences.core.stringPreferencesKey("session_end_reason") to
                SessionEndReason.REFRESH_REJECTED.name,
        )

        assertEquals(
            SessionSnapshot.Ended(SessionEndReason.REFRESH_REJECTED),
            preferences.toSessionSnapshot(),
        )
    }

    private suspend fun settled(): SessionSnapshot = store.session.drop(1).first()

    private class FakeSessionMarker(var present: Boolean = false) : SessionMarker {
        override fun exists(): Boolean = present

        override fun mark() {
            present = true
        }

        override fun clear() {
            present = false
        }
    }

    private fun activeSession(
        access: String = "access-token",
        refresh: String = "refresh-token",
    ): AuthSession = AuthSession(
        accessToken = access,
        refreshToken = refresh,
        user = UserProfile(
            id = "student-id",
            loginId = "student",
            fullName = "Student",
            role = UserRole.STUDENT,
            mustChangePassword = false,
            activeVark = VarkType.VISUAL,
        ),
        varkRequired = false,
        activeVark = VarkType.VISUAL,
    )
}
