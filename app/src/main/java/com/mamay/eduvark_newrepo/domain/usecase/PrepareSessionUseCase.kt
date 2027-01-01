package com.mamay.eduvark_newrepo.domain.usecase

import com.mamay.eduvark_newrepo.domain.model.TopicStatus
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

private const val MAX_CONCURRENCY = 4
private const val PREPARATION_TIMEOUT_MS = 20_000L
private const val MAX_ADMIN_SUMMARY_PAGES = 10_000

data class PreparationFailure(
    val task: String,
    val message: String,
)

data class PreparationResult(
    val timedOut: Boolean,
    val failures: List<PreparationFailure>,
)

/**
 * Warms the session cache for every bottom-navigation tab of [role].
 *
 * Tasks run in parallel with a small concurrency ceiling. A failure is isolated
 * per task and never prevents Home from opening; the affected tab retries when
 * it becomes visible. The whole preparation is bounded so a slow or partial
 * backend cannot trap the user on the loading screen.
 */
class PrepareSessionUseCase @Inject constructor(
    private val getMeUseCase: GetMeUseCase,
    private val getTopicsUseCase: GetTopicsUseCase,
    private val getStudentDashboardUseCase: GetStudentDashboardUseCase,
    private val getStudentCaseUseCase: GetStudentCaseUseCase,
    private val getLecturerCaseUseCase: GetLecturerCaseUseCase,
    private val listAdminUsersUseCase: ListAdminUsersUseCase,
) {

    suspend operator fun invoke(
        role: UserRole,
        activeVark: VarkType?,
    ): PreparationResult {
        val failures = ConcurrentLinkedQueue<PreparationFailure>()
        val runner = TaskRunner(Semaphore(MAX_CONCURRENCY), failures)
        val completed = withTimeoutOrNull(PREPARATION_TIMEOUT_MS) {
            coroutineScope {
                val me = async {
                    runner.run("me") { getMeUseCase(forceRefresh = true) }
                }
                when (role) {
                    UserRole.STUDENT -> prepareStudent(activeVark, runner)
                    UserRole.LECTURER -> prepareLecturer(runner)
                    UserRole.ADMIN -> prepareAdmin(runner)
                }
                me.await()
            }
            true
        } ?: false

        return PreparationResult(
            timedOut = !completed,
            failures = failures.toList(),
        )
    }

    private suspend fun prepareStudent(
        activeVark: VarkType?,
        runner: TaskRunner,
    ): Unit = coroutineScope {
        val dashboard = async {
            runner.run("student-dashboard") { getStudentDashboardUseCase(forceRefresh = true) }
        }
        val topics = async {
            runner.run("topics") { getTopicsUseCase(forceRefresh = true) }
        }

        val topicsValue = topics.await().getOrNull()
        if (activeVark == VarkType.KINESTHETIC && topicsValue != null) {
            // Beranda memilih dua kartu terbit sebelum memeriksa ketersediaan kasus.
            topicsValue
                .filter { it.status == TopicStatus.PUBLISHED }
                .sortedBy { it.sortOrder }
                .take(2)
                .filter { it.caseAvailable != false }
                .map { topic ->
                    async {
                        runner.run("student-case:${topic.id}") {
                            getStudentCaseUseCase(topic.id, forceRefresh = true)
                        }
                    }
                }
                .awaitAll()
        }
        dashboard.await()
        Unit
    }

    private suspend fun prepareLecturer(runner: TaskRunner): Unit = coroutineScope {
        val topics = runner.run("topics") {
            getTopicsUseCase(forceRefresh = true)
        }.getOrNull() ?: return@coroutineScope

        // Bound waiting jobs as well as network calls. Each free worker takes
        // the next topic immediately, without waiting for a slower batch.
        val next = AtomicInteger()
        List(minOf(MAX_CONCURRENCY, topics.size)) {
            async {
                while (true) {
                    ensureActive()
                    val topic = topics.getOrNull(next.getAndIncrement()) ?: break
                    runner.run("lecturer-case:${topic.id}") {
                        getLecturerCaseUseCase(topic.id, forceRefresh = true)
                    }
                }
            }
        }.awaitAll()
        Unit
    }

    private suspend fun prepareAdmin(runner: TaskRunner) {
        // The Users tab opens with page 1 at the default size.
        val users = runner.run("admin-users:list") {
            listAdminUsersUseCase(
                query = null,
                role = null,
                status = null,
                page = 1,
                pageSize = ADMIN_LIST_PAGE_SIZE,
                forceRefresh = true,
            )
        }.getOrNull()
        if (users?.coversAdminSummary() == true) return

        // A partial or failed Users request must not prevent a complete summary.
        val first = runner.run("admin-users:summary:1") {
            listAdminUsersUseCase(
                query = null,
                role = null,
                status = null,
                page = 1,
                pageSize = ADMIN_SUMMARY_PAGE_SIZE,
                forceRefresh = true,
            )
        }.getOrNull() ?: return

        val seen = first.items.mapTo(mutableSetOf()) { it.id }
        var page = 1
        while (seen.size < first.total) {
            page += 1
            if (page > MAX_ADMIN_SUMMARY_PAGES) {
                runner.recordFailure(
                    "admin-users:summary",
                    "Batas halaman ringkasan Admin terlampaui.",
                )
                break
            }
            val next = runner.run("admin-users:summary:$page") {
                listAdminUsersUseCase(
                    query = null,
                    role = null,
                    status = null,
                    page = page,
                    pageSize = ADMIN_SUMMARY_PAGE_SIZE,
                    forceRefresh = true,
                )
            }.getOrNull() ?: break
            if (next.items.isEmpty() || next.total != first.total) {
                runner.recordFailure(
                    "admin-users:summary:$page",
                    "Metadata halaman ringkasan Admin tidak konsisten.",
                )
                break
            }
            val added = next.items.count { seen.add(it.id) }
            if (added == 0) {
                runner.recordFailure(
                    "admin-users:summary:$page",
                    "Halaman ringkasan Admin tidak menambah akun baru.",
                )
                break
            }
        }
    }
}

private class TaskRunner(
    private val semaphore: Semaphore,
    private val failures: ConcurrentLinkedQueue<PreparationFailure>,
) {
    suspend fun <T> run(name: String, block: suspend () -> T): Result<T> =
        semaphore.withPermit {
            try {
                Result.success(block())
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                recordFailure(name, error.message ?: "Gagal")
                Result.failure(error)
            }
        }

    fun recordFailure(name: String, message: String) {
        failures += PreparationFailure(task = name, message = message)
    }
}
