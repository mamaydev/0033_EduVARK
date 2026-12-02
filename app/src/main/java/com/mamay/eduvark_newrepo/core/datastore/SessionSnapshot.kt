package com.mamay.eduvark_newrepo.core.datastore

import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType

/**
 * One consistent view of the persisted session.
 *
 * Every field comes from the same Preferences read, so the UI never sees a role
 * from one write combined with a VARK/epoch from another. [epoch] is a local,
 * non-secret identity: it changes on every completed login and on every terminal
 * transition, but not on routine token refresh. Requests and view models use it
 * to discard results that belong to a session that has already ended.
 */
sealed interface SessionSnapshot {
    /** The first DataStore read has not completed yet. */
    data object Loading : SessionSnapshot

    data class Active(
        val epoch: Long,
        val role: UserRole,
        val userId: String,
        val fullName: String,
        val mustChangePassword: Boolean,
        val varkRequired: Boolean,
        val activeVark: VarkType?,
    ) : SessionSnapshot

    data class Ended(val reason: SessionEndReason) : SessionSnapshot
}

enum class SessionEndReason {
    LOGGED_OUT,
    SESSION_EXPIRED,
    REFRESH_REJECTED,
    PASSWORD_CHANGED,
}
