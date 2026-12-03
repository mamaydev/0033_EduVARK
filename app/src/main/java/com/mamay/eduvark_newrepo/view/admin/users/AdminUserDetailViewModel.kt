package com.mamay.eduvark_newrepo.view.admin.users

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.core.common.LoginIdRules
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.AdminAccountStatus
import com.mamay.eduvark_newrepo.domain.model.AdminUser
import com.mamay.eduvark_newrepo.domain.model.EnrollmentStatus
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.usecase.DeactivateAdminUserUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetAdminUserUseCase
import com.mamay.eduvark_newrepo.domain.usecase.ReactivateAdminUserUseCase
import com.mamay.eduvark_newrepo.domain.usecase.ResetAdminPasswordUseCase
import com.mamay.eduvark_newrepo.domain.usecase.UpdateAdminUserUseCase
import com.mamay.eduvark_newrepo.domain.usecase.UpdateEnrollmentUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AdminUserDetailUiState(
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val user: AdminUser? = null,
    val error: String? = null,
    @StringRes val errorRes: Int? = null,
    val actionMessage: String? = null,
    @StringRes val actionMessageRes: Int? = null,
    val actionError: String? = null,
    @StringRes val actionErrorRes: Int? = null,
    /** Increments once per finished action, including failures. */
    val actionEpoch: Int = 0,
)

@HiltViewModel
class AdminUserDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val getAdminUserUseCase: GetAdminUserUseCase,
    private val updateAdminUserUseCase: UpdateAdminUserUseCase,
    private val resetAdminPasswordUseCase: ResetAdminPasswordUseCase,
    private val deactivateAdminUserUseCase: DeactivateAdminUserUseCase,
    private val reactivateAdminUserUseCase: ReactivateAdminUserUseCase,
    private val updateEnrollmentUseCase: UpdateEnrollmentUseCase,
) : ViewModel() {

    private val userId: String = savedStateHandle.get<String>("userId").orEmpty()

    private val _state = MutableStateFlow(AdminUserDetailUiState())
    val state: StateFlow<AdminUserDetailUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        if (userId.isBlank()) {
            _state.value = AdminUserDetailUiState(
                isLoading = false,
                errorRes = R.string.admin_user_invalid,
            )
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null, errorRes = null) }
            try {
                val user = getAdminUserUseCase(userId)
                _state.value = AdminUserDetailUiState(isLoading = false, user = user)
            } catch (error: AppFailure) {
                _state.update {
                    it.copy(isLoading = false, error = error.message, errorRes = null)
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(isLoading = false, error = null, errorRes = R.string.admin_user_load_failed)
                }
            }
        }
    }

    fun updateProfile(fullName: String, role: UserRole, newLoginId: String = "") {
        if (fullName.trim().isEmpty()) {
            _state.update {
                it.copy(
                    actionError = null,
                    actionErrorRes = R.string.admin_name_required,
                    actionMessage = null,
                    actionMessageRes = null,
                )
            }
            return
        }
        val currentRole = _state.value.user?.role
        val crossesAdminBoundary =
            (currentRole == UserRole.ADMIN) != (role == UserRole.ADMIN)

        // Admin → academic needs an explicit target NIM/NIDN; academic → Admin
        // and admin → admin use the server-issued identity (FR-034).
        val targetLoginId: String? = when {
            !crossesAdminBoundary -> null
            role == UserRole.ADMIN -> null
            else -> newLoginId.trim().takeIf { LoginIdRules.isAcademicId(it) }
        }
        if (currentRole == UserRole.ADMIN && role != UserRole.ADMIN && targetLoginId == null) {
            _state.update { it.copy(actionError = LoginIdRules.ACADEMIC_ID_MESSAGE, actionErrorRes = null) }
            return
        }

        perform {
            val updated = updateAdminUserUseCase(
                userId,
                fullName.trim(),
                role,
                targetLoginId,
            )
            _state.update {
                it.copy(
                    user = updated,
                    actionMessage = null,
                    actionMessageRes = R.string.admin_profile_updated_message,
                    actionError = null,
                    actionErrorRes = null,
                )
            }
        }
    }

    fun resetPassword(temporaryPassword: String) {
        if (temporaryPassword.length < 6) {
            _state.update {
                it.copy(
                    actionError = null,
                    actionErrorRes = R.string.admin_password_min_length,
                    actionMessage = null,
                    actionMessageRes = null,
                )
            }
            return
        }
        perform {
            resetAdminPasswordUseCase(userId, temporaryPassword)
            _state.update {
                it.copy(
                    user = it.user?.copy(mustChangePassword = true),
                    actionMessage = null,
                    actionMessageRes = R.string.admin_password_reset_message,
                    actionError = null,
                    actionErrorRes = null,
                )
            }
        }
    }

    fun deactivate(actorUserId: String?) {
        val target = _state.value.user
        // Same gate as the screen: actor and target UUIDs must both exist,
        // differ, and the target must still be ACTIVE.
        val actions = adminAccountActions(target?.id, actorUserId, target?.status)
        if (!actions.canDeactivate) {
            _state.update {
                it.copy(
                    actionError = null,
                    actionErrorRes = if (actions.isSelf) {
                        R.string.admin_self_deactivate_blocked
                    } else {
                        R.string.admin_deactivate_unavailable
                    },
                    actionMessage = null,
                    actionMessageRes = null,
                )
            }
            return
        }
        perform {
            deactivateAdminUserUseCase(userId)
            _state.update {
                it.copy(
                    user = it.user?.copy(status = AdminAccountStatus.INACTIVE),
                    actionMessage = null,
                    actionMessageRes = R.string.admin_deactivated_message,
                    actionError = null,
                    actionErrorRes = null,
                )
            }
        }
    }

    fun reactivate() {
        perform {
            val updated = reactivateAdminUserUseCase(userId)
            _state.update {
                it.copy(
                    user = updated,
                    actionMessage = null,
                    actionMessageRes = R.string.admin_reactivated_message,
                    actionError = null,
                    actionErrorRes = null,
                )
            }
        }
    }

    fun setEnrollment(active: Boolean) {
        val enrollmentId = _state.value.user?.enrollmentId ?: return
        perform {
            val result = updateEnrollmentUseCase(enrollmentId, active)
            _state.update {
                it.copy(
                    user = it.user?.copy(enrollmentStatus = result.status),
                    actionMessage = null,
                    actionMessageRes = if (result.status == EnrollmentStatus.ACTIVE) {
                        R.string.admin_enrollment_activated_message
                    } else {
                        R.string.admin_enrollment_left_message
                    },
                    actionError = null,
                    actionErrorRes = null,
                )
            }
        }
    }

    fun clearAction() {
        _state.update {
            it.copy(
                actionMessage = null,
                actionMessageRes = null,
                actionError = null,
                actionErrorRes = null,
            )
        }
    }

    private fun perform(block: suspend () -> Unit) {
        if (_state.value.isSaving) return
        // Publish the busy state before launching, so two taps in the same
        // frame cannot both start an API call.
        _state.update {
            it.copy(
                isSaving = true,
                actionError = null,
                actionErrorRes = null,
                actionMessage = null,
                actionMessageRes = null,
            )
        }
        viewModelScope.launch {
            try {
                block()
            } catch (error: AppFailure) {
                _state.update {
                    it.copy(actionError = error.message, actionErrorRes = null)
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(actionError = null, actionErrorRes = R.string.admin_action_failed)
                }
            } finally {
                // The epoch lets the UI close a confirmation panel after the
                // request finishes without hiding the in-flight indicator.
                _state.update { it.copy(isSaving = false, actionEpoch = it.actionEpoch + 1) }
            }
        }
    }
}
