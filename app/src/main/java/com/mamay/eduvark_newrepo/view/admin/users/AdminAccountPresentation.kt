package com.mamay.eduvark_newrepo.view.admin.users

import com.mamay.eduvark_newrepo.domain.model.AdminAccountStatus
import com.mamay.eduvark_newrepo.domain.model.EnrollmentStatus
import com.mamay.eduvark_newrepo.domain.model.UserRole

/**
 * Account-level actions available on the Admin detail screen.
 *
 * [canDeactivate] is the single gate shared by both deactivation entry points
 * (the status dropdown and the action button) and by the confirmation view. An
 * unknown actor id is never enough: the current session UUID must be available
 * and must differ from the target account UUID.
 */
internal data class AdminAccountActions(
    val isSelf: Boolean,
    val canDeactivate: Boolean,
)

internal fun adminAccountActions(
    targetUserId: String?,
    actorUserId: String?,
    status: AdminAccountStatus?,
): AdminAccountActions {
    val actorKnown = !actorUserId.isNullOrBlank()
    val isSelf = actorKnown && !targetUserId.isNullOrBlank() && targetUserId == actorUserId
    return AdminAccountActions(
        isSelf = isSelf,
        canDeactivate = actorKnown && !isSelf && status == AdminAccountStatus.ACTIVE,
    )
}

/** Membership shown next to the account status for students. */
internal enum class AdminMembershipState { NONE, ACTIVE, LEFT }

internal fun adminMembershipState(
    role: UserRole?,
    enrollmentStatus: EnrollmentStatus?,
): AdminMembershipState {
    if (role != UserRole.STUDENT) return AdminMembershipState.NONE
    return when (enrollmentStatus) {
        EnrollmentStatus.ACTIVE -> AdminMembershipState.ACTIVE
        EnrollmentStatus.LEFT -> AdminMembershipState.LEFT
        null -> AdminMembershipState.NONE
    }
}
