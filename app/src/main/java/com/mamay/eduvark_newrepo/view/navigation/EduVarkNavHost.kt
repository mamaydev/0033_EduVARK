package com.mamay.eduvark_newrepo.view.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.mamay.eduvark_newrepo.core.datastore.SessionEndReason
import com.mamay.eduvark_newrepo.core.datastore.SessionSnapshot
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.ui.components.EduBottomNavBar
import com.mamay.eduvark_newrepo.view.account.AccountScreen
import com.mamay.eduvark_newrepo.view.admin.users.AdminCreateUserScreen
import com.mamay.eduvark_newrepo.view.admin.users.AdminUserDetailScreen
import com.mamay.eduvark_newrepo.view.admin.users.AdminUserDetailViewModel
import com.mamay.eduvark_newrepo.view.admin.users.AdminUsersScreen
import com.mamay.eduvark_newrepo.view.auth.ChangePasswordScreen
import com.mamay.eduvark_newrepo.view.auth.LoginScreen
import com.mamay.eduvark_newrepo.view.home.HomeScreen
import com.mamay.eduvark_newrepo.view.lecturer.analytics.LecturerAnalyticsScreen
import com.mamay.eduvark_newrepo.view.lecturer.archive.LecturerArchiveScreen
import com.mamay.eduvark_newrepo.view.lecturer.assessments.LecturerGradeScreen
import com.mamay.eduvark_newrepo.view.lecturer.assessments.LecturerSubmissionsScreen
import com.mamay.eduvark_newrepo.view.lecturer.cases.LecturerCaseScreen
import com.mamay.eduvark_newrepo.view.lecturer.hub.LecturerHubMode
import com.mamay.eduvark_newrepo.view.lecturer.hub.LecturerHubScreen
import com.mamay.eduvark_newrepo.view.lecturer.materials.LecturerMaterialsScreen
import com.mamay.eduvark_newrepo.view.lecturer.topics.LecturerTopicsScreen
import com.mamay.eduvark_newrepo.view.preparation.SessionPreparationScreen
import com.mamay.eduvark_newrepo.view.preparation.SessionPreparationUiState
import com.mamay.eduvark_newrepo.view.preparation.SessionPreparationViewModel
import com.mamay.eduvark_newrepo.view.splash.SplashGate
import com.mamay.eduvark_newrepo.view.student.archive.StudentArchiveResultScreen
import com.mamay.eduvark_newrepo.view.student.archive.StudentArchiveScreen
import com.mamay.eduvark_newrepo.view.student.cases.StudentCaseScreen
import com.mamay.eduvark_newrepo.view.student.materials.StudentMaterialsScreen
import com.mamay.eduvark_newrepo.view.student.topics.StudentTopicDestination
import com.mamay.eduvark_newrepo.view.student.topics.StudentTopicsScreen
import com.mamay.eduvark_newrepo.view.vark.VarkPreferenceScreen
import com.mamay.eduvark_newrepo.view.vark.VarkSelectionScreen

/** Test-only tag for the neutral surface shown while the first session read is pending. */
internal const val SESSION_LOADING_TEST_TAG = "session-loading-neutral"

/**
 * Root of the signed-in app.
 *
 * State ownership is derived from the persisted session, not inferred from the
 * destination that happens to be visible. A new login epoch (or a change of
 * role/gate) gets a fresh NavHostController and a fresh ViewModelStore, so a
 * HOME -> HOME relogin cannot keep the previous shell entries or view models.
 */
@Composable
fun EduVarkApp(session: SessionSnapshot) {
    SplashGate(session = session) {
        EduVarkApp(session = session, destinationOverride = null)
    }
}

/**
 * [destinationOverride] is an instrumentation-only seam. It replaces the real
 * destination graph with one screen for the owner's start route, so ownership,
 * the neutral Loading surface, and the password gate -> VARK -> shell order can
 * be exercised without Hilt/network setup. Production callers pass `null`.
 */
@Composable
internal fun EduVarkApp(
    session: SessionSnapshot,
    destinationOverride: (@Composable (String) -> Unit)?,
) {
    if (session == SessionSnapshot.Loading) {
        Box(modifier = Modifier.fillMaxSize().testTag(SESSION_LOADING_TEST_TAG))
        return
    }

    val owner = SessionNavOwner.from(session)
    // The preparation ViewModel is Activity-scoped on purpose: a configuration
    // change must not repeat the one preparation per session owner. The
    // instrumentation destination seam bypasses Hilt and this gate.
    val preparationViewModel: SessionPreparationViewModel? =
        if (destinationOverride == null) hiltViewModel() else null
    val preparationState: SessionPreparationUiState? =
        if (preparationViewModel != null) {
            val state by preparationViewModel.state.collectAsStateWithLifecycle()
            state
        } else {
            null
        }

    LaunchedEffect(session, preparationViewModel) {
        val viewModel = preparationViewModel ?: return@LaunchedEffect
        when (session) {
            SessionSnapshot.Loading -> Unit
            is SessionSnapshot.Ended -> viewModel.onSessionEnded()
            is SessionSnapshot.Active -> {
                if (owner.startRoute == Routes.HOME && owner.role != null) {
                    viewModel.prepare(
                        ownerKey = owner.key,
                        role = owner.role,
                        activeVark = session.activeVark,
                    )
                }
            }
        }
    }

    if (
        shouldShowSessionPreparation(
            session = session,
            startRoute = owner.startRoute,
            ownerKey = owner.key,
            hasDestinationOverride = destinationOverride != null,
            state = preparationState,
        )
    ) {
        SessionPreparationScreen()
        return
    }

    key(owner.key) {
        SessionOwnedShell(owner = owner, destinationOverride = destinationOverride)
    }
}

/**
 * The loading screen covers only an active session whose first shell screen is
 * HOME. The password and VARK gates keep their own screens, and an ended or
 * loading snapshot never reaches this gate. Preparation is complete only for
 * the same owner key, so an owner change starts a fresh preparation.
 */
internal fun shouldShowSessionPreparation(
    session: SessionSnapshot,
    startRoute: String,
    ownerKey: String,
    hasDestinationOverride: Boolean,
    state: SessionPreparationUiState?,
): Boolean {
    if (hasDestinationOverride) return false
    if (session !is SessionSnapshot.Active) return false
    if (startRoute != Routes.HOME) return false
    return state !is SessionPreparationUiState.Ready || state.ownerKey != ownerKey
}

internal data class SessionNavOwner(
    val key: String,
    val startRoute: String,
    val role: UserRole?,
    val epoch: Long?,
    val active: SessionSnapshot.Active?,
) {
    companion object {
        fun from(session: SessionSnapshot): SessionNavOwner = when (session) {
            SessionSnapshot.Loading -> error("Loading has no nav owner")
            is SessionSnapshot.Ended -> SessionNavOwner(
                key = "visitor:${session.reason.name}",
                startRoute = Routes.LOGIN,
                role = null,
                epoch = null,
                active = null,
            )
            is SessionSnapshot.Active -> SessionNavOwner(
                // The gate and VARK are part of the owner identity: changing
                // either discards the old shell instead of letting Home/Topik
                // keep content that belongs to the previous VARK context.
                key = "active:${session.epoch}:${session.role.name}:" +
                    "${session.gateRoute()}:${session.activeVark?.wireValue ?: "-"}",
                startRoute = session.gateRoute(),
                role = session.role,
                epoch = session.epoch,
                active = session,
            )
        }
    }
}

/**
 * Parent store for every NavBackStackEntry of one shell owner. Navigation
 * Compose creates entry ViewModels through the local [ViewModelStoreOwner]; when
 * the owner key changes this store is cleared, which calls `onCleared()` on all
 * entry ViewModels even when the restart destination is still HOME.
 */
internal class SessionViewModelStoreOwner : ViewModelStoreOwner {
    private val store = ViewModelStore()
    override val viewModelStore: ViewModelStore get() = store

    fun clear() {
        store.clear()
    }
}

/**
 * Activity-scoped home for owner stores. A configuration change recreates the
 * composition but not the Activity's ViewModelStore, so the same owner key must
 * receive the same store to keep its entry ViewModels and content. Retiring any
 * other key still releases the previous session even when HOME stays visible.
 */
internal class SessionViewModelStoreHost : ViewModel() {
    private val stores = linkedMapOf<String, SessionViewModelStoreOwner>()

    fun ownerFor(key: String): SessionViewModelStoreOwner =
        stores.getOrPut(key) { SessionViewModelStoreOwner() }

    fun retainOnly(key: String) {
        val stale = stores.keys.filter { it != key }
        stale.forEach { staleKey -> stores.remove(staleKey)?.clear() }
    }

    override fun onCleared() {
        stores.values.forEach { it.clear() }
        stores.clear()
    }
}

@Composable
private fun SessionOwnedShell(
    owner: SessionNavOwner,
    destinationOverride: (@Composable (String) -> Unit)?,
) {
    val storeHost: SessionViewModelStoreHost = viewModel()
    val shellViewModelStoreOwner = remember(storeHost, owner.key) {
        storeHost.ownerFor(owner.key)
    }
    // Retire stores only after a newer owner has composed. A plain
    // DisposableEffect would also run during Activity recreation and clear the
    // very store this change is meant to retain.
    LaunchedEffect(storeHost, owner.key) {
        storeHost.retainOnly(owner.key)
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val sessionRole = owner.role
    val sessionEpoch = owner.epoch
    var instantHomePop by remember { mutableStateOf<InstantHomePop?>(null) }

    // A running Home transition is valid only while Home is the destination.
    LaunchedEffect(currentRoute) {
        if (instantHomePop != null && currentRoute != Routes.HOME) instantHomePop = null
    }

    CompositionLocalProvider(LocalViewModelStoreOwner provides shellViewModelStoreOwner) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (destinationOverride != null) {
                NavHost(
                    navController = navController,
                    startDestination = owner.startRoute,
                    modifier = Modifier.weight(1f),
                ) {
                    composable(owner.startRoute) {
                        destinationOverride(owner.startRoute)
                    }
                }
            } else {
                val tabs = sessionRole?.let(::shellTabsFor).orEmpty()
                val selectedTab = sessionRole?.let { shellTabFor(it, currentRoute) }

                NavHost(
                    navController = navController,
                    startDestination = owner.startRoute,
                    modifier = Modifier.weight(1f),
                    enterTransition = {
                        if (
                            shouldUseInstantRootTransition(
                                initialRoute = initialState.destination.route,
                                targetRoute = targetState.destination.route,
                                role = sessionRole,
                            )
                        ) {
                            EnterTransition.None
                        } else {
                            fadeIn(animationSpec = tween(700))
                        }
                    },
                    exitTransition = {
                        if (
                            shouldUseInstantRootTransition(
                                initialRoute = initialState.destination.route,
                                targetRoute = targetState.destination.route,
                                role = sessionRole,
                            )
                        ) {
                            ExitTransition.None
                        } else {
                            fadeOut(animationSpec = tween(700))
                        }
                    },
                    popEnterTransition = {
                        if (
                            isInstantHomePopTransition(
                                marker = instantHomePop,
                                initialEntryId = initialState.id,
                                targetEntryId = targetState.id,
                                sessionEpoch = sessionEpoch,
                                role = sessionRole,
                            )
                        ) {
                            EnterTransition.None
                        } else {
                            fadeIn(animationSpec = tween(700))
                        }
                    },
                    popExitTransition = {
                        if (
                            isInstantHomePopTransition(
                                marker = instantHomePop,
                                initialEntryId = initialState.id,
                                targetEntryId = targetState.id,
                                sessionEpoch = sessionEpoch,
                                role = sessionRole,
                            )
                        ) {
                            ExitTransition.None
                        } else {
                            fadeOut(animationSpec = tween(700))
                        }
                    },
                ) {
        composable(Routes.LOGIN) {
            LoginScreen(
                // The persisted session snapshot is the single routing
                // authority. Navigating here as well raced the owner switch and
                // could compose/load the destination twice.
                onLoginSuccess = { _, _ -> },
            )
        }

        composable(Routes.CHANGE_PASSWORD) {
            ChangePasswordScreen(
                // Success ends the persisted session; the session observer owns
                // the Login transition so a newer login cannot be overwritten.
                onSuccess = {},
            )
        }

        composable(Routes.VARK) {
            VarkSelectionScreen(
                // Same authority rule as Login: the VARK snapshot update
                // switches the owner exactly once.
                onSelected = {},
                onBack = {
                    navController.openLoginAfterSessionEnd()
                },
            )
        }

        composable(Routes.HOME) {
            HomeScreen(
                onOpenStudentTopics = { navController.openRoot(Routes.STUDENT_TOPICS, sessionRole) },
                onOpenLecturerTopics = { navController.openRoot(Routes.LECTURER_TOPICS, sessionRole) },
                onOpenAccount = { navController.openRoot(Routes.ACCOUNT, sessionRole) },
                onOpenAnalytics = { navController.openRoot(Routes.LECTURER_ANALYTICS_HUB, sessionRole) },
                onCreateTopic = { navController.openRoot(Routes.LECTURER_TOPICS, sessionRole) },
                onOpenAdminAccounts = { navController.openRoot(Routes.ADMIN_USERS, sessionRole) },
                // The persisted terminal snapshot owns the Login transition.
                // A transient 401 must not be able to call this callback.
                onLoggedOut = {},
            )
        }

        composable(Routes.ACCOUNT) {
            AccountScreen(
                onBack = { navController.popBackStack() },
                onLoggedOut = {},
                onOpenChangePassword = { navController.navigate(Routes.CHANGE_PASSWORD_SELF) },
                onOpenVarkPreference = {
                    navController.navigate(Routes.ACCOUNT_VARK_PREFERENCE)
                },
            )
        }

        composable(Routes.ACCOUNT_VARK_PREFERENCE) {
            VarkPreferenceScreen(
                currentVark = owner.active?.activeVark,
                // The SessionStore write changes the owner key; the root then
                // rebuilds at Beranda so old VARK content is not retained.
                onSaved = {},
                onBack = { navController.popBackStack() },
            )
        }

        composable(Routes.CHANGE_PASSWORD_SELF) {
            ChangePasswordScreen(
                onBack = { navController.popBackStack() },
                onSuccess = {},
                forced = false,
            )
        }

        composable(Routes.STUDENT_TOPICS) {
            StudentTopicsScreen(
                onBack = { navController.popBackStack() },
                onOpenTopic = { topicId, destination ->
                    navController.navigate(
                        when (destination) {
                            StudentTopicDestination.CASE -> Routes.studentCase(topicId)
                            StudentTopicDestination.MATERIALS -> Routes.studentMaterials(topicId)
                        },
                    )
                },
                onOpenArchive = { navController.navigate(Routes.STUDENT_ARCHIVE) },
            )
        }

        composable(Routes.STUDENT_ARCHIVE) {
            StudentArchiveScreen(
                onBack = { navController.popBackStack() },
                onOpenResult = { submissionId ->
                    navController.navigate(Routes.studentArchiveResult(submissionId))
                },
            )
        }

        composable(
            route = Routes.STUDENT_ARCHIVE_RESULT,
            arguments = listOf(navArgument("submissionId") { type = NavType.StringType }),
        ) {
            StudentArchiveResultScreen(
                onBack = { navController.popBackStack() },
            )
        }

        composable(
            route = Routes.STUDENT_MATERIALS,
            arguments = listOf(navArgument("topicId") { type = NavType.StringType }),
        ) {
            StudentMaterialsScreen(
                onBack = { navController.popBackStack() },
                onOpenTopics = { navController.openRoot(Routes.STUDENT_TOPICS, sessionRole) },
                onSessionExpired = {},
            )
        }

        composable(
            route = Routes.STUDENT_CASE,
            arguments = listOf(navArgument("topicId") { type = NavType.StringType }),
        ) {
            StudentCaseScreen(
                onBack = { navController.popBackStack() },
                onSessionExpired = {},
                onOpenTopics = { navController.openRoot(Routes.STUDENT_TOPICS, sessionRole) },
            )
        }

        composable(Routes.LECTURER_TOPICS) {
            LecturerTopicsScreen(
                onBack = { navController.popBackStack() },
                onOpenMaterials = { topicId ->
                    navController.navigate(Routes.lecturerMaterials(topicId))
                },
                onOpenCase = { topicId -> navController.navigate(Routes.lecturerCase(topicId)) },
                onOpenAnalytics = { topicId ->
                    navController.navigate(Routes.lecturerAnalytics(topicId))
                },
            )
        }

        composable(Routes.LECTURER_GRADING) {
            LecturerHubScreen(
                mode = LecturerHubMode.GRADING,
                onBack = { navController.popBackStack() },
                onOpenSubmissions = { caseId ->
                    navController.navigate(Routes.lecturerSubmissions(caseId))
                },
                onOpenCase = { topicId ->
                    navController.navigate(Routes.lecturerCase(topicId))
                },
                onOpenArchive = { navController.navigate(Routes.LECTURER_ARCHIVE) },
            )
        }

        composable(Routes.LECTURER_ARCHIVE) {
            LecturerArchiveScreen(
                onBack = { navController.popBackStack() },
                onOpenSubmissions = { caseId ->
                    navController.navigate(Routes.lecturerSubmissions(caseId))
                },
            )
        }

        composable(Routes.LECTURER_ANALYTICS_HUB) {
            LecturerHubScreen(
                mode = LecturerHubMode.ANALYTICS,
                onBack = { navController.popBackStack() },
                onOpenAnalytics = { topicId ->
                    navController.navigate(Routes.lecturerAnalytics(topicId))
                },
            )
        }

        composable(
            route = Routes.LECTURER_MATERIALS,
            arguments = listOf(navArgument("topicId") { type = NavType.StringType }),
        ) {
            LecturerMaterialsScreen(
                onBack = { navController.popBackStack() },
            )
        }

        composable(
            route = Routes.LECTURER_CASE,
            arguments = listOf(navArgument("topicId") { type = NavType.StringType }),
        ) {
            LecturerCaseScreen(
                onBack = { navController.popBackStack() },
                onOpenSubmissions = { caseId ->
                    navController.navigate(Routes.lecturerSubmissions(caseId))
                },
                onOpenMaterials = { topicId ->
                    navController.navigate(Routes.lecturerMaterials(topicId))
                },
            )
        }

        composable(
            route = Routes.LECTURER_SUBMISSIONS,
            arguments = listOf(navArgument("caseId") { type = NavType.StringType }),
        ) {
            LecturerSubmissionsScreen(
                onBack = { navController.popBackStack() },
                onOpenSubmission = { submissionId ->
                    navController.navigate(Routes.lecturerGrade(submissionId))
                },
            )
        }

        composable(
            route = Routes.LECTURER_GRADE,
            arguments = listOf(navArgument("submissionId") { type = NavType.StringType }),
        ) {
            LecturerGradeScreen(
                onBack = { navController.popBackStack() },
            )
        }

        composable(
            route = Routes.LECTURER_ANALYTICS,
            arguments = listOf(navArgument("topicId") { type = NavType.StringType }),
        ) {
            LecturerAnalyticsScreen(
                onBack = { navController.popBackStack() },
            )
        }

        composable(Routes.ADMIN_USERS) {
            AdminUsersScreen(
                onBack = { navController.popBackStack() },
                onOpenUser = { userId -> navController.navigate(Routes.adminUserDetail(userId)) },
                onCreateUser = { navController.navigate(Routes.ADMIN_CREATE_USER) },
            )
        }

        composable(Routes.ADMIN_CREATE_USER) {
            AdminCreateUserScreen(
                onBack = { navController.popBackStack() },
                onCreated = { navController.popBackStack() },
            )
        }

        composable(
            route = Routes.ADMIN_USER_DETAIL,
            arguments = listOf(navArgument("userId") { type = NavType.StringType }),
        ) {
            AdminUserDetailDestination(
                navController = navController,
                session = owner.active,
            )
        }
                }

                if (sessionRole != null && selectedTab != null && tabs.contains(selectedTab)) {
                    EduBottomNavBar(
                        tabs = tabs,
                        selectedTab = selectedTab,
                        onSelect = { tab ->
                            val route = shellRouteFor(sessionRole, tab) ?: return@EduBottomNavBar
                            navController.openRoot(
                                route = route,
                                role = sessionRole,
                                sessionEpoch = sessionEpoch,
                                onInstantHomePop = { marker -> instantHomePop = marker },
                            )
                        },
                    )
                }
            }
        }
    }
}

/**
 * Destinations that own a bottom-bar tab for [role], derived from the same
 * source of truth as the bar itself. A route is a root only for a role whose
 * shell actually contains it, so a route valid for another role cannot bypass
 * the transition.
 */
internal fun shellRootRoutesFor(role: UserRole?): Set<String> =
    role?.let { signedInRole ->
        shellTabsFor(signedInRole)
            .mapNotNull { tab -> shellRouteFor(signedInRole, tab) }
            .toSet()
    }.orEmpty()

/**
 * True only for a forward navigation between two different roots that are both
 * valid for the signed-in role. Reselect, detail screens, the auth flow,
 * foreign-role routes, and [null] routes keep the default transition.
 */
internal fun shouldUseInstantRootTransition(
    initialRoute: String?,
    targetRoute: String?,
    role: UserRole?,
): Boolean {
    if (initialRoute == null || targetRoute == null || initialRoute == targetRoute) {
        return false
    }
    val roots = shellRootRoutesFor(role)
    return initialRoute in roots && targetRoute in roots
}

/** One live entry of the Compose navigator, including its real entry id. */
internal data class ShellBackStackEntry(
    val id: String,
    val route: String,
)

/**
 * A valid shell stack is exactly `HOME` at index 0, an optional second shell
 * root at index 1, and details above it. A missing Home, a duplicate root, a
 * second non-Home root, a root after a detail, or a detail below Home is
 * abnormal. The caller rebuilds a fresh Home anchor instead of trusting the
 * order of the tab list.
 */
internal fun isCanonicalRootStack(
    backStack: List<ShellBackStackEntry>,
    roots: Set<String>,
): Boolean {
    if (backStack.isEmpty() || backStack.first().route != Routes.HOME) return false
    backStack.forEachIndexed { index, entry ->
        if (entry.route !in roots) return@forEachIndexed
        when (index) {
            0 -> if (entry.route != Routes.HOME) return false
            1 -> if (entry.route == Routes.HOME) return false
            else -> return false
        }
    }
    return true
}

/**
 * Pure plan for a root-tab tap. [backStack] must be the live ComposeNavigator
 * stack in order: the retained Home id and the owning root come from real
 * entries, never from the tab map. [popToRoute] is kept for post-pop
 * verification, while [popToEntryId] is what the production pop uses.
 */
internal data class RootTabNavigationPlan(
    val sourceEntryId: String? = null,
    val popToEntryId: String? = null,
    val popToRoute: String? = null,
    val retainedHomeEntryId: String? = null,
    val navigateToRoute: String? = null,
    val rebuildHomeAnchor: Boolean = false,
    val savePopState: Boolean = false,
    val changed: Boolean = true,
)

internal fun planRootTabNavigation(
    targetRoute: String,
    role: UserRole?,
    backStack: List<ShellBackStackEntry>,
): RootTabNavigationPlan {
    val signedInRole = role ?: return RootTabNavigationPlan(changed = false)
    val roots = shellRootRoutesFor(signedInRole)
    if (targetRoute !in roots) return RootTabNavigationPlan(changed = false)

    if (!isCanonicalRootStack(backStack, roots)) {
        return RootTabNavigationPlan(
            navigateToRoute = targetRoute.takeIf { it != Routes.HOME },
            rebuildHomeAnchor = true,
        )
    }

    val current = backStack.last()
    val homeEntry = backStack.first()
    if (current.route == targetRoute) return RootTabNavigationPlan(changed = false)

    if (targetRoute == Routes.HOME) {
        // Both a root and a detail pop straight to the retained Home entry. A
        // root source also publishes the one-shot instant-pop marker; a detail
        // source is an ordinary Back-like transition.
        return RootTabNavigationPlan(
            sourceEntryId = current.id.takeIf { current.route in roots },
            popToEntryId = homeEntry.id,
            popToRoute = Routes.HOME,
            retainedHomeEntryId = homeEntry.id,
            savePopState = current.route in roots,
        )
    }

    if (current.route in roots) {
        return RootTabNavigationPlan(navigateToRoute = targetRoute)
    }

    // The real owner is the only non-Home root on the canonical stack (or Home
    // when the detail was opened directly from Home).
    val owner = backStack.getOrNull(1)?.takeIf { it.route in roots } ?: homeEntry
    return RootTabNavigationPlan(
        popToEntryId = owner.id,
        popToRoute = owner.route,
        navigateToRoute = targetRoute.takeIf { it != owner.route },
    )
}

/**
 * Admin detail receives the signed-in user's UUID from the persisted session
 * snapshot. Kept as a pure function so the NavHost wiring can be tested
 * without constructing the whole authenticated graph.
 */
internal fun adminDetailActorUserId(session: SessionSnapshot.Active?): String? =
    session?.userId

/**
 * Production Admin detail destination. The route owns the back stack; the
 * actor UUID comes from the persisted session snapshot, and the ViewModel can
 * be injected by tests without constructing the whole signed-in graph.
 */
@Composable
internal fun AdminUserDetailDestination(
    navController: NavHostController,
    session: SessionSnapshot.Active?,
    viewModel: AdminUserDetailViewModel = hiltViewModel(),
) {
    AdminUserDetailScreen(
        onBack = { navController.popBackStack() },
        actorUserId = adminDetailActorUserId(session),
        viewModel = viewModel,
    )
}

/**
 * Decides what a same-epoch content change means for the open shell. Retained
 * for the content-change regression tests; r4 derives ownership directly from
 * the session owner key, so VARK/gate changes recreate the shell.
 */
internal enum class SessionContentChange { NONE, REBUILD_SHELL, REENTER_GATE }

internal fun sessionContentChange(
    previousVark: String?,
    session: SessionSnapshot.Active,
    insideShell: Boolean,
): SessionContentChange {
    if (!insideShell || previousVark == session.activeVark?.wireValue) {
        return SessionContentChange.NONE
    }
    return if (session.activeVark == null && session.varkRequired) {
        SessionContentChange.REENTER_GATE
    } else {
        SessionContentChange.REBUILD_SHELL
    }
}

internal data class InstantHomePop(
    val sourceEntryId: String,
    val homeEntryId: String,
    val epoch: Long,
    val role: UserRole,
)

internal data class RootNavigationResult(
    val changed: Boolean,
    val instantHomePop: InstantHomePop? = null,
)

/**
 * True only for the exact root -> Beranda pop that was initiated as a tab
 * change. The marker carries the role as well as the epoch, so a same-epoch
 * foreign or recreated shell cannot reuse it. Both pop callbacks read the same
 * marker without consuming it; the next effective selection, leaving Home, or
 * owner disposal clears/replaces it.
 */
internal fun isInstantHomePopTransition(
    marker: InstantHomePop?,
    initialEntryId: String,
    targetEntryId: String,
    sessionEpoch: Long?,
    role: UserRole?,
): Boolean = marker != null &&
    sessionEpoch != null &&
    role != null &&
    marker.epoch == sessionEpoch &&
    marker.role == role &&
    marker.sourceEntryId == initialEntryId &&
    marker.homeEntryId == targetEntryId &&
    initialEntryId != targetEntryId

/**
 * Production root-tab navigation.
 *
 * The marker is published before the pop is dispatched, so the pop transitions
 * can observe it. Every effective path verifies the actual retained entry ids
 * and the canonical stack; any mismatch clears the marker, invalidates saved
 * root snapshots, and rebuilds a non-restoring Home anchor instead of reviving
 * an older detail stack.
 *
 * [popRoot] is a test seam for the otherwise synchronous pop result.
 */
internal fun NavHostController.openRoot(
    route: String,
    role: UserRole?,
    sessionEpoch: Long? = null,
    popRoot: ((String, Boolean) -> Boolean)? = null,
    onInstantHomePop: ((InstantHomePop?) -> Unit)? = null,
): RootNavigationResult {
    if (role == null) return RootNavigationResult(changed = false)
    val roots = shellRootRoutesFor(role)
    if (route !in roots) return RootNavigationResult(changed = false)

    val plan = planRootTabNavigation(
        targetRoute = route,
        role = role,
        backStack = shellBackStackEntries(),
    )
    if (!plan.changed) return RootNavigationResult(changed = false)

    // An effective selection always replaces/clears the previous one-shot
    // marker. Reselect returns above and therefore keeps a running transition.
    onInstantHomePop?.invoke(null)

    if (plan.rebuildHomeAnchor) {
        fallbackRootNavigation(route = route, roots = roots)
        return RootNavigationResult(changed = true)
    }

    val marker = buildInstantHomePop(plan, sessionEpoch, role)
    onInstantHomePop?.invoke(marker)

    val homeBefore = entryOrNull(Routes.HOME)?.id
    if (plan.popToEntryId != null) {
        val targetId = plan.popToEntryId
        val targetRoute = plan.popToRoute
        // NavController only exposes route-based popping, not entry-id popping.
        // The planner still chooses and verifies real entry ids: the route is
        // resolved only after confirming it still maps to the planned entry.
        val targetIsStillOnStack = shellBackStackEntries().any { entry ->
            entry.id == targetId && entry.route == targetRoute
        }
        val popped = targetRoute != null &&
            targetIsStillOnStack &&
            if (popRoot != null) {
                popRoot(targetRoute, plan.savePopState)
            } else {
                popBackStack(targetRoute, inclusive = false, saveState = plan.savePopState)
            }
        val poppedEntry = currentBackStackEntry
        val popIsVerified = popped &&
            poppedEntry?.id == targetId &&
            poppedEntry.destination.route == plan.popToRoute &&
            (plan.retainedHomeEntryId == null ||
                entryOrNull(Routes.HOME)?.id == plan.retainedHomeEntryId)
        if (!popIsVerified) {
            onInstantHomePop?.invoke(null)
            fallbackRootNavigation(route = route, roots = roots)
            return RootNavigationResult(changed = true)
        }
    }

    val destination = plan.navigateToRoute
    if (destination != null) {
        navigateRoot(destination, restoreState = true)
        val verifiedHomeId = plan.retainedHomeEntryId ?: homeBefore
        val valid = currentDestination?.route == destination &&
            isCanonicalRootStack(shellBackStackEntries(), roots) &&
            (verifiedHomeId == null || entryOrNull(Routes.HOME)?.id == verifiedHomeId)
        if (!valid) {
            onInstantHomePop?.invoke(null)
            fallbackRootNavigation(route = route, roots = roots)
            return RootNavigationResult(changed = true)
        }
    } else if (!isCanonicalRootStack(shellBackStackEntries(), roots)) {
        onInstantHomePop?.invoke(null)
        fallbackRootNavigation(route = route, roots = roots)
        return RootNavigationResult(changed = true)
    }

    return RootNavigationResult(changed = true, instantHomePop = marker)
}

private fun buildInstantHomePop(
    plan: RootTabNavigationPlan,
    sessionEpoch: Long?,
    role: UserRole,
): InstantHomePop? {
    val source = plan.sourceEntryId ?: return null
    val home = plan.retainedHomeEntryId ?: return null
    val epoch = sessionEpoch ?: return null
    if (source == home) return null
    return InstantHomePop(
        sourceEntryId = source,
        homeEntryId = home,
        epoch = epoch,
        role = role,
    )
}

/**
 * Recreates the Beranda anchor after invalidating saved root snapshots. The
 * target root is entered without `restoreState`, so a pre-repair detail cannot
 * come back from the saved back stack.
 */
private fun NavHostController.fallbackRootNavigation(route: String, roots: Set<String>) {
    invalidateSavedRootState(route)
    rebuildHomeAnchor()
    if (route == Routes.HOME) {
        if (currentDestination?.route != Routes.HOME) rebuildHomeAnchor()
        return
    }
    navigateRoot(route, restoreState = false)
    if (
        currentDestination?.route != route ||
        !isCanonicalRootStack(shellBackStackEntries(), roots)
    ) {
        invalidateSavedRootState(route)
        rebuildHomeAnchor()
        navigateRoot(route, restoreState = false)
    }
}

/**
 * Recreates the Beranda anchor after a non-saving clear. Every root switch
 * anchors on Beranda, so a stack without it would keep stacking roots and make
 * Back return to the previous root instead of leaving the shell.
 */
private fun NavHostController.rebuildHomeAnchor() {
    navigate(Routes.HOME) {
        popUpTo(0) { inclusive = true }
        launchSingleTop = true
        restoreState = false
    }
}

private fun NavHostController.invalidateSavedRootState(targetRoute: String) {
    clearSavedNonHomeRootState()
    if (targetRoute != Routes.HOME) {
        runCatching { clearBackStack(targetRoute) }
    }
}

private fun NavHostController.clearSavedNonHomeRootState() {
    UserRole.entries.forEach { role ->
        shellRootRoutesFor(role)
            .filter { route -> route != Routes.HOME }
            .forEach { route ->
                runCatching { clearBackStack(route) }
            }
    }
}

private fun NavHostController.navigateRoot(route: String, restoreState: Boolean): Boolean {
    if (currentDestination?.route == route) return true
    navigate(route) {
        // save/restore keeps the root ViewModel and its loaded content alive;
        // popUpTo(HOME) still prevents duplicate root entries.
        popUpTo(Routes.HOME) { saveState = true }
        launchSingleTop = true
        this.restoreState = restoreState
    }
    return currentDestination?.route == route
}

private fun NavHostController.entryOrNull(route: String): androidx.navigation.NavBackStackEntry? =
    try {
        getBackStackEntry(route)
    } catch (_: IllegalArgumentException) {
        null
    }

/** Live ordered entries, including the real ids used for save/restore. */
private fun NavHostController.shellBackStackEntries(): List<ShellBackStackEntry> =
    try {
        navigatorProvider.getNavigator(ComposeNavigator::class.java)
            .backStack.value
            .map { entry ->
                ShellBackStackEntry(
                    id = entry.id,
                    route = entry.destination.route.orEmpty(),
                )
            }
    } catch (_: IllegalStateException) {
        emptyList()
    }

private fun SessionSnapshot.Active.gateRoute(): String = when {
    mustChangePassword -> Routes.CHANGE_PASSWORD
    varkRequired && activeVark == null -> Routes.VARK
    else -> Routes.HOME
}

/**
 * Role-observer fallback retained for regression tests. r4 no longer uses a
 * role observer for ownership: the session owner key handles epoch, role, gate,
 * and VARK changes.
 */
internal fun shouldResetRootState(previousRole: UserRole?, currentRole: UserRole?): Boolean =
    previousRole != null && previousRole != currentRole

/**
 * The active bar tab is a mapping, not proof that its root is on the stack.
 * Retained for the pure role-scoping test.
 */
internal fun shellRootsPresent(
    role: UserRole?,
    hasEntry: (String) -> Boolean,
): List<String> = role?.let { shellRootRoutesFor(it).filter(hasEntry) } ?: emptyList()

/**
 * Exits to Login and drops every saved root tab. Used by the VARK back action and
 * safe to call from a screen callback; when Login is already current it only
 * performs the idempotent saved-state cleanup.
 */
private fun NavHostController.openLoginAfterSessionEnd() {
    if (currentDestination?.route != Routes.LOGIN) {
        navigate(Routes.LOGIN) {
            popUpTo(0) { inclusive = true }
            launchSingleTop = true
        }
    }
    clearSavedRootState()
}

private fun NavHostController.clearSavedRootState() {
    UserRole.entries.forEach { role ->
        shellRootRoutesFor(role).forEach { route -> clearBackStack(route) }
    }
}
