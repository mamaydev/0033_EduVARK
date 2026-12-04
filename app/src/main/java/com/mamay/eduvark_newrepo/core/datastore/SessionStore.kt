package com.mamay.eduvark_newrepo.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mamay.eduvark_newrepo.domain.model.AuthSession
import com.mamay.eduvark_newrepo.domain.model.UserProfile
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

private const val SESSION_MARKER_FILE = "eduvark_session.marker"

private val Context.sessionDataStore by preferencesDataStore(name = "eduvark_session")

private val KEY_ACCESS_TOKEN = stringPreferencesKey("access_token")
private val KEY_REFRESH_TOKEN = stringPreferencesKey("refresh_token")
private val KEY_USER_ID = stringPreferencesKey("user_id")
private val KEY_FULL_NAME = stringPreferencesKey("full_name")
private val KEY_ROLE = stringPreferencesKey("role")
private val KEY_ACTIVE_VARK = stringPreferencesKey("active_vark")
private val KEY_MUST_CHANGE = booleanPreferencesKey("must_change_password")
private val KEY_VARK_REQUIRED = booleanPreferencesKey("vark_required")
private val KEY_EPOCH = stringPreferencesKey("session_epoch")
private val KEY_END_REASON = stringPreferencesKey("session_end_reason")
private val KEY_CREDENTIAL_VERSION = stringPreferencesKey("credential_version")
private val KEY_CONTEXT_VERSION = stringPreferencesKey("profile_context_version")

/**
 * Internal credentials paired with the snapshot from the same Preferences read.
 * They never leave the data/network layer and are never written to a log.
 */
internal data class StoredSession(
    val snapshot: SessionSnapshot,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val credentialVersion: Long = 0L,
    val contextVersion: Long = 0L,
)

/**
 * Proves that the session in DataStore was created by this installation.
 * [Context.noBackupFilesDir] is excluded from Auto Backup and device transfer,
 * so a restored DataStore arrives without a marker and must be discarded.
 */
internal interface SessionMarker {
    fun exists(): Boolean

    fun mark()

    fun clear()
}

private class FileSessionMarker(private val file: File) : SessionMarker {
    override fun exists(): Boolean = file.exists()

    override fun mark() {
        file.parentFile?.mkdirs()
        file.createNewFile()
    }

    override fun clear() {
        file.delete()
    }
}

@Singleton
class SessionStore internal constructor(
    private val dataStore: DataStore<Preferences>,
    private val sessionMarker: SessionMarker? = null,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        dataStore = context.sessionDataStore,
        sessionMarker = FileSessionMarker(File(context.noBackupFilesDir, SESSION_MARKER_FILE)),
    )

    /**
     * The single UI/observer source. Loading is emitted before the first read so
     * the app can distinguish "not read yet" from "no active session".
     */
    val session: Flow<SessionSnapshot> = dataStore.data
        .map { preferences -> preferences.toSessionSnapshot() }
        .onStart {
            emit(SessionSnapshot.Loading)
            discardRestoredSession()
        }
        .catch { failure ->
            // A corrupt/unreadable store must end in Login, never leave the
            // splash as the last frame. Cancellation is rethrown by `catch`.
            if (failure is IOException) {
                emit(SessionSnapshot.Ended(SessionEndReason.LOGGED_OUT))
            } else {
                throw failure
            }
        }

    internal suspend fun readStoredSession(): StoredSession =
        dataStore.data.first().toStoredSession()

    suspend fun saveSession(session: AuthSession) {
        dataStore.edit { preferences ->
            val previousEpoch = preferences.sessionEpoch()
            preferences[KEY_EPOCH] = (previousEpoch + 1L).toString()
            preferences[KEY_ACCESS_TOKEN] = session.accessToken
            preferences[KEY_REFRESH_TOKEN] = session.refreshToken
            preferences[KEY_USER_ID] = session.user.id
            preferences[KEY_FULL_NAME] = session.user.fullName
            preferences[KEY_ROLE] = session.user.role.wireValue
            preferences[KEY_MUST_CHANGE] = session.user.mustChangePassword
            preferences[KEY_VARK_REQUIRED] = session.varkRequired
            session.activeVark?.let { preferences[KEY_ACTIVE_VARK] = it.wireValue }
                ?: preferences.remove(KEY_ACTIVE_VARK)
            preferences[KEY_CREDENTIAL_VERSION] = "0"
            preferences[KEY_CONTEXT_VERSION] = "0"
            preferences.remove(KEY_END_REASON)
        }
        try {
            sessionMarker?.mark()
        } catch (_: IOException) {
            // The next launch will treat the session as restored and require login.
        }
    }

    private suspend fun discardRestoredSession() {
        val marker = sessionMarker ?: return
        val snapshot = dataStore.data.first().toSessionSnapshot()
        if (snapshot is SessionSnapshot.Active) {
            if (!marker.exists()) {
                endSession(expectedEpoch = null, reason = SessionEndReason.LOGGED_OUT)
            }
        } else if (marker.exists()) {
            marker.clear()
        }
    }

    /**
     * Compare-and-write refresh result. A response produced for an older session
     * (or for a refresh token that has already rotated) is dropped atomically.
     */
    suspend fun saveRefreshedTokens(
        expectedEpoch: Long,
        expectedRefreshToken: String,
        expectedCredentialVersion: Long,
        accessToken: String,
        refreshToken: String,
    ): Boolean {
        var changed = false
        dataStore.edit { preferences ->
            if (!preferences.isActiveAt(expectedEpoch, expectedCredentialVersion)) return@edit
            if (preferences[KEY_REFRESH_TOKEN] != expectedRefreshToken) return@edit
            preferences[KEY_ACCESS_TOKEN] = accessToken
            preferences[KEY_REFRESH_TOKEN] = refreshToken
            preferences[KEY_CREDENTIAL_VERSION] =
                (preferences.credentialVersion() + 1L).toString()
            changed = true
        }
        return changed
    }

    /**
     * Compare-and-write of a profile response. The profile context (role,
     * password gate, VARK) is versioned: a response written for an older context
     * is rejected instead of overwriting a newer role/gate/VARK. Only a real
     * context change bumps the version, so two identical reads stay stable.
     */
    suspend fun updateUser(
        expectedEpoch: Long,
        expectedContextVersion: Long,
        user: UserProfile,
    ): Boolean {
        var changed = false
        dataStore.edit { preferences ->
            if (!preferences.isActiveAt(expectedEpoch, expectedCredentialVersion = null)) return@edit
            if (preferences.contextVersion() != expectedContextVersion) return@edit
            val previousRole = preferences[KEY_ROLE]
            val previousMustChange = preferences[KEY_MUST_CHANGE] ?: false
            val previousVark = preferences[KEY_ACTIVE_VARK]
            val nextRole = user.role.wireValue
            val nextVark = user.activeVark?.wireValue
            val contextChanged = previousRole != nextRole ||
                previousMustChange != user.mustChangePassword ||
                previousVark != nextVark
            preferences[KEY_USER_ID] = user.id
            preferences[KEY_FULL_NAME] = user.fullName
            preferences[KEY_ROLE] = nextRole
            preferences[KEY_MUST_CHANGE] = user.mustChangePassword
            if (nextVark != null) {
                preferences[KEY_ACTIVE_VARK] = nextVark
            } else {
                preferences.remove(KEY_ACTIVE_VARK)
            }
            if (contextChanged) {
                preferences[KEY_CONTEXT_VERSION] = (preferences.contextVersion() + 1L).toString()
            }
            changed = true
        }
        return changed
    }

    /**
     * Compare-and-write of an explicit VARK selection. An identical selection is
     * still a successful no-op and does not bump the context version, so a
     * retried/repeated profile read cannot create a refresh loop.
     */
    suspend fun updateActiveVark(
        expectedEpoch: Long,
        expectedContextVersion: Long,
        vark: VarkType,
    ): Boolean {
        var changed = false
        dataStore.edit { preferences ->
            if (!preferences.isActiveAt(expectedEpoch, expectedCredentialVersion = null)) return@edit
            if (preferences.contextVersion() != expectedContextVersion) return@edit
            val previous = preferences[KEY_ACTIVE_VARK]
            preferences[KEY_ACTIVE_VARK] = vark.wireValue
            if (previous != vark.wireValue) {
                preferences[KEY_CONTEXT_VERSION] = (preferences.contextVersion() + 1L).toString()
            }
            changed = true
        }
        return changed
    }

    /**
     * Ends one concrete session. The identity check and the clear happen in one
     * edit, so a stale logout/401 cannot erase a newer login. The epoch is bumped
     * and a terminal reason is persisted, making the logout observable again on
     * process recreation.
     */
    suspend fun endSession(
        expectedEpoch: Long?,
        reason: SessionEndReason,
        expectedCredentialVersion: Long? = null,
    ): Boolean {
        var changed = false
        dataStore.edit { preferences ->
            if (expectedEpoch != null && preferences.sessionEpoch() != expectedEpoch) {
                return@edit
            }
            if (
                expectedCredentialVersion != null &&
                preferences.credentialVersion() != expectedCredentialVersion
            ) {
                return@edit
            }
            if (preferences[KEY_END_REASON] != null) return@edit
            changed = true
            preferences[KEY_EPOCH] = (preferences.sessionEpoch() + 1L).toString()
            preferences.remove(KEY_ACCESS_TOKEN)
            preferences.remove(KEY_REFRESH_TOKEN)
            preferences.remove(KEY_USER_ID)
            preferences.remove(KEY_FULL_NAME)
            preferences.remove(KEY_ROLE)
            preferences.remove(KEY_ACTIVE_VARK)
            preferences.remove(KEY_MUST_CHANGE)
            preferences.remove(KEY_VARK_REQUIRED)
            preferences[KEY_CREDENTIAL_VERSION] = "0"
            preferences[KEY_CONTEXT_VERSION] = "0"
            preferences[KEY_END_REASON] = reason.name
        }
        if (changed) sessionMarker?.clear()
        return changed
    }

    /** Compatibility entry point used by existing logout/change-password paths. */
    suspend fun clear() {
        endSession(expectedEpoch = null, reason = SessionEndReason.LOGGED_OUT)
    }
}

internal fun Preferences.sessionEpoch(): Long = this[KEY_EPOCH]?.toLongOrNull() ?: 0L

internal fun Preferences.credentialVersion(): Long =
    this[KEY_CREDENTIAL_VERSION]?.toLongOrNull() ?: 0L

internal fun Preferences.contextVersion(): Long =
    this[KEY_CONTEXT_VERSION]?.toLongOrNull() ?: 0L

internal fun Preferences.toStoredSession(): StoredSession {
    val snapshot = toSessionSnapshot()
    return StoredSession(
        snapshot = snapshot,
        accessToken = this[KEY_ACCESS_TOKEN],
        refreshToken = this[KEY_REFRESH_TOKEN],
        credentialVersion = credentialVersion(),
        contextVersion = contextVersion(),
    )
}

/**
 * Legacy preferences written before this revision have tokens/role but no epoch.
 * They stay usable with the stable epoch 0, without writing a new identity just
 * because the app was reopened.
 */
internal fun Preferences.toSessionSnapshot(): SessionSnapshot {
    val endReason = this[KEY_END_REASON]?.let { raw ->
        SessionEndReason.entries.firstOrNull { it.name == raw }
    }
    if (endReason != null) return SessionSnapshot.Ended(endReason)

    val accessToken = this[KEY_ACCESS_TOKEN]
    val refreshToken = this[KEY_REFRESH_TOKEN]
    val role = this[KEY_ROLE]?.let(UserRole::fromWire)
    if (accessToken.isNullOrBlank() || refreshToken.isNullOrBlank() || role == null) {
        return SessionSnapshot.Ended(SessionEndReason.LOGGED_OUT)
    }

    val activeVark = this[KEY_ACTIVE_VARK]?.let(VarkType::fromWire)
    return SessionSnapshot.Active(
        epoch = sessionEpoch(),
        role = role,
        userId = this[KEY_USER_ID].orEmpty(),
        fullName = this[KEY_FULL_NAME].orEmpty(),
        mustChangePassword = this[KEY_MUST_CHANGE] ?: false,
        varkRequired = this[KEY_VARK_REQUIRED]
            ?: (role == UserRole.STUDENT && activeVark == null),
        activeVark = activeVark,
    )
}

private fun Preferences.isActiveAt(
    expectedEpoch: Long,
    expectedCredentialVersion: Long?,
): Boolean =
    this[KEY_END_REASON] == null &&
        sessionEpoch() == expectedEpoch &&
        (expectedCredentialVersion == null || credentialVersion() == expectedCredentialVersion) &&
        !this[KEY_ACCESS_TOKEN].isNullOrBlank() &&
        !this[KEY_REFRESH_TOKEN].isNullOrBlank()
