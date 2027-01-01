package com.mamay.eduvark_newrepo.core.session

import com.mamay.eduvark_newrepo.domain.model.AdminAccountStatus
import com.mamay.eduvark_newrepo.domain.model.AdminUserPage
import com.mamay.eduvark_newrepo.domain.model.CaseStudy
import com.mamay.eduvark_newrepo.domain.model.StudentDashboard
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.model.UserProfile
import com.mamay.eduvark_newrepo.domain.model.UserRole
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val MAX_ADMIN_PAGES = 32

/** Distinguishes a cached `null` from a value that has never been loaded. */
sealed interface CacheLookup<out T> {
    data object Missing : CacheLookup<Nothing>
    data class Present<T>(val value: T) : CacheLookup<T>
}

/** Exact identity of one Admin user-list page in the session cache. */
data class AdminUsersCacheKey(
    val query: String?,
    val role: UserRole?,
    val status: AdminAccountStatus?,
    val page: Int,
    val pageSize: Int,
)

/**
 * In-memory snapshot of the data the shell needs immediately after login.
 *
 * This is not an offline cache: it is reset at the start of every preparation
 * and invalidated as a whole by every successful mutation. The cache never
 * outlives the current session. [generation] lets list screens detect that a
 * mutation happened while they were not visible.
 */
@Singleton
class SessionDataCache @Inject constructor() {

    private class KeyLock {
        val mutex = Mutex()
        // Count the loader and every waiter until each has left withLock.
        var users = 0
        // Only one loader per key can run. Access this flag under the cache lock.
        var invalidated = false
    }

    private val lock = Any()
    private val keyLocks = mutableMapOf<String, KeyLock>()

    private var me: UserProfile? = null
    private var topics: List<Topic>? = null
    private var studentDashboard: StudentDashboard? = null
    private val studentCases = mutableMapOf<String, CaseStudy>()
    private val lecturerCases = mutableMapOf<String, CaseStudy?>()
    // Keep recent searches without retaining every query for the entire session.
    private val adminUsers = LinkedHashMap<AdminUsersCacheKey, AdminUserPage>(16, 0.75f, true)
    private var generationValue = 0L

    fun lookupMe(): CacheLookup<UserProfile> = synchronized(lock) {
        me?.let { CacheLookup.Present(it) } ?: CacheLookup.Missing
    }

    fun putMe(value: UserProfile) = synchronized(lock) {
        me = value
    }

    fun lookupTopics(): CacheLookup<List<Topic>> = synchronized(lock) {
        topics?.let { CacheLookup.Present(it) } ?: CacheLookup.Missing
    }

    fun putTopics(value: List<Topic>) = synchronized(lock) {
        topics = value.toList()
    }

    fun lookupStudentDashboard(): CacheLookup<StudentDashboard> = synchronized(lock) {
        studentDashboard?.let { CacheLookup.Present(it) } ?: CacheLookup.Missing
    }

    fun putStudentDashboard(value: StudentDashboard) = synchronized(lock) {
        studentDashboard = value
    }

    fun lookupStudentCase(topicId: String): CacheLookup<CaseStudy> = synchronized(lock) {
        studentCases[topicId]?.let { CacheLookup.Present(it) } ?: CacheLookup.Missing
    }

    fun putStudentCase(topicId: String, value: CaseStudy) = synchronized(lock) {
        studentCases[topicId] = value
    }

    internal fun studentCaseKey(topicId: String) = "student-case:$topicId"

    internal fun invalidateStudentCase(topicId: String) = synchronized(lock) {
        studentCases.remove(topicId)
        keyLocks[studentCaseKey(topicId)]?.invalidated = true
    }

    fun lookupLecturerCase(topicId: String): CacheLookup<CaseStudy?> = synchronized(lock) {
        if (lecturerCases.containsKey(topicId)) {
            CacheLookup.Present(lecturerCases[topicId])
        } else {
            CacheLookup.Missing
        }
    }

    fun putLecturerCase(topicId: String, value: CaseStudy?) = synchronized(lock) {
        lecturerCases[topicId] = value
    }

    internal fun lecturerCaseKey(topicId: String) = "lecturer-case:$topicId"

    internal fun invalidateLecturerCase(topicId: String) = synchronized(lock) {
        // A cached null also opens the editor. Discard only this topic's pending read.
        lecturerCases.remove(topicId)
        keyLocks[lecturerCaseKey(topicId)]?.invalidated = true
    }

    fun lookupAdminUsers(key: AdminUsersCacheKey): CacheLookup<AdminUserPage> =
        synchronized(lock) {
            adminUsers[key]?.let { CacheLookup.Present(it) } ?: CacheLookup.Missing
        }

    fun putAdminUsers(key: AdminUsersCacheKey, value: AdminUserPage) = synchronized(lock) {
        adminUsers[key] = value
        if (adminUsers.size > MAX_ADMIN_PAGES) {
            adminUsers.remove(adminUsers.keys.first())
        }
    }

    fun currentGeneration(): Long = synchronized(lock) { generationValue }

    /**
     * Clears every cached value and advances [generationValue]. Serialized behind
     * the same lock as the store methods so a list screen cannot miss a
     * generation bump between its read and its next revalidation.
     */
    fun invalidateAll() = synchronized(lock) {
        me = null
        topics = null
        studentDashboard = null
        studentCases.clear()
        lecturerCases.clear()
        adminUsers.clear()
        generationValue += 1L
    }

    /**
     * Returns the cached value, or loads it once per key. Concurrent callers for
     * the same key share the load instead of duplicating the network request.
     *
     * A result produced before a mutation is not written back: the generation
     * check prevents a slower prefetch from resurrecting data that the mutation
     * already invalidated.
     */
    suspend fun <T> getOrLoad(
        key: String,
        forceRefresh: Boolean,
        lookup: () -> CacheLookup<T>,
        store: (T) -> Unit,
        loader: suspend () -> T,
    ): T {
        if (!forceRefresh) {
            val hit = lookup()
            if (hit is CacheLookup.Present) return hit.value
        }
        val keyLock = synchronized(lock) {
            keyLocks.getOrPut(key) { KeyLock() }.also { it.users++ }
        }
        try {
            return keyLock.mutex.withLock {
                if (!forceRefresh) {
                    val hit = lookup()
                    if (hit is CacheLookup.Present) return@withLock hit.value
                }
                val generationAtStart = synchronized(lock) {
                    keyLock.invalidated = false
                    generationValue
                }
                val value = loader()
                synchronized(lock) {
                    if (generationAtStart == generationValue && !keyLock.invalidated) store(value)
                }
                value
            }
        } finally {
            synchronized(lock) {
                keyLock.users--
                if (keyLock.users == 0) keyLocks.remove(key)
            }
        }
    }
}
