package com.mamay.eduvark_newrepo.core.session

import com.mamay.eduvark_newrepo.domain.model.AdminUserPage
import com.mamay.eduvark_newrepo.domain.model.CaseStudy
import com.mamay.eduvark_newrepo.domain.model.SubmissionStatus
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.model.TopicStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionDataCacheTest {
    @Test
    fun searchingManyAccountsKeepsRecentlyUsedResultsButReleasesOldQueries() {
        val cache = SessionDataCache()
        fun key(index: Int) = AdminUsersCacheKey("lookup-$index", null, null, 1, 20)
        val page = AdminUserPage(emptyList(), total = 0, page = 1, pageSize = 20)
        cache.putAdminUsers(key(0), page)
        repeat(1_000) { index ->
            cache.putAdminUsers(key(index + 1), page)
            assertEquals(CacheLookup.Present(page), cache.lookupAdminUsers(key(0)))
        }
        assertSame(CacheLookup.Missing, cache.lookupAdminUsers(key(1)))
        assertEquals(CacheLookup.Present(page), cache.lookupAdminUsers(key(1_000)))
        cache.invalidateAll()
        assertSame(CacheLookup.Missing, cache.lookupAdminUsers(key(0)))
    }

    @Test
    fun cancellationOfOneWaiterDoesNotSplitTheOtherRequestsForTheSameKey() = runTest {
        val cache = SessionDataCache()
        val gate = CompletableDeferred<Unit>()
        val active = launch { cachedTopics(cache) { gate.await() } }
        val cancelled = launch { cachedTopics(cache) { error("cancelled waiter ran") } }
        runCurrent()
        cancelled.cancel()
        cancelled.join()
        val next = async { cachedTopics(cache) { error("duplicate request") } }
        runCurrent()
        assertTrue(next.isActive)
        gate.complete(Unit)
        active.join()
        assertEquals(listOf(topic("shared")), next.await())
    }


    @Test
    fun missingAndPresentNullAreDistinctForLecturerCases() {
        val cache = SessionDataCache()

        assertSame(CacheLookup.Missing, cache.lookupLecturerCase("topic"))

        cache.putLecturerCase("topic", null)

        val hit = cache.lookupLecturerCase("topic")
        assertTrue(hit is CacheLookup.Present)
        assertEquals(null, (hit as CacheLookup.Present).value)
    }

    @Test
    fun getOrLoadLoadsOnceAndServesTheCachedValue() = runTest {
        val cache = SessionDataCache()
        var loads = 0

        suspend fun topics(): List<Topic> = cache.getOrLoad(
            key = "topics",
            forceRefresh = false,
            lookup = cache::lookupTopics,
            store = cache::putTopics,
            loader = {
                loads += 1
                delay(10)
                listOf(topic("first"))
            },
        )

        assertEquals(listOf(topic("first")), topics())
        assertEquals(listOf(topic("first")), topics())
        assertEquals(1, loads)
        assertTrue(cache.lookupTopics() is CacheLookup.Present)
    }

    @Test
    fun concurrentCallersForTheSameKeyShareOneLoad() = runTest {
        val cache = SessionDataCache()
        var loads = 0

        val first = async { cachedTopics(cache) { loads += 1; delay(50) } }
        val second = async { cachedTopics(cache) { loads += 1; delay(50) } }
        runCurrent()

        assertEquals(listOf(topic("shared")), first.await())
        assertEquals(listOf(topic("shared")), second.await())
        assertEquals(1, loads)
    }

    @Test
    fun forceRefreshBypassesTheCachedValue() = runTest {
        val cache = SessionDataCache()
        var loads = 0
        suspend fun topics(forceRefresh: Boolean): List<Topic> = cache.getOrLoad(
            key = "topics",
            forceRefresh = forceRefresh,
            lookup = cache::lookupTopics,
            store = cache::putTopics,
            loader = {
                loads += 1
                listOf(topic("v$loads"))
            },
        )

        assertEquals(listOf(topic("v1")), topics(forceRefresh = false))
        assertEquals(listOf(topic("v1")), topics(forceRefresh = false))

        val refreshed = topics(forceRefresh = true)

        assertEquals(listOf(topic("v2")), refreshed)
        assertEquals(2, loads)
    }

    @Test
    fun invalidateAllAdvancesTheGenerationAndClearsValues() = runTest {
        val cache = SessionDataCache()
        cache.getOrLoad(
            key = "topics",
            forceRefresh = false,
            lookup = cache::lookupTopics,
            store = cache::putTopics,
            loader = { emptyList() },
        )
        val before = cache.currentGeneration()

        cache.invalidateAll()

        assertEquals(before + 1, cache.currentGeneration())
        assertSame(CacheLookup.Missing, cache.lookupTopics())
    }

    @Test
    fun aLoadThatFinishesAfterInvalidationDoesNotResurrectData() = runTest {
        val cache = SessionDataCache()
        val gate = CompletableDeferred<CaseStudy>()
        val case = caseStudy("topic")

        val job = launch {
            cache.getOrLoad<CaseStudy>(
                key = cache.studentCaseKey("topic"),
                forceRefresh = false,
                lookup = { cache.lookupStudentCase("topic") },
                store = { cache.putStudentCase("topic", it) },
                loader = { gate.await() },
            )
        }
        runCurrent()

        cache.invalidateAll()
        gate.complete(case)
        job.join()

        assertSame(CacheLookup.Missing, cache.lookupStudentCase("topic"))
    }

    @Test
    fun revokingAStudentCaseEvictsItAndRejectsOnlyItsPendingRefresh() = runTest {
        val cache = SessionDataCache()
        cache.putStudentCase("revoked", caseStudy("revoked"))
        val gate = CompletableDeferred<Unit>()
        val reads = listOf("revoked", "allowed").map { topicId ->
            launch {
                cache.getOrLoad<CaseStudy>(
                    key = cache.studentCaseKey(topicId),
                    forceRefresh = true,
                    lookup = { cache.lookupStudentCase(topicId) },
                    store = { cache.putStudentCase(topicId, it) },
                    loader = {
                        gate.await()
                        caseStudy(topicId)
                    },
                )
            }
        }
        runCurrent()

        cache.invalidateStudentCase("revoked")
        assertSame(CacheLookup.Missing, cache.lookupStudentCase("revoked"))
        gate.complete(Unit)
        reads.forEach { it.join() }

        assertSame(CacheLookup.Missing, cache.lookupStudentCase("revoked"))
        assertEquals(CacheLookup.Present(caseStudy("allowed")), cache.lookupStudentCase("allowed"))
    }

    @Test
    fun invalidatingAnUncachedLecturerCaseRejectsItsPendingRead() = runTest {
        val cache = SessionDataCache()
        val response = CompletableDeferred<CaseStudy?>()
        val read = launch { loadLecturerCase(cache, "revoked", response) }
        runCurrent()

        cache.invalidateLecturerCase("revoked")
        response.complete(null)
        read.join()

        assertSame(CacheLookup.Missing, cache.lookupLecturerCase("revoked"))
    }

    @Test
    fun invalidatingCachedAbsenceDiscardsOnlyTheRevokedTopicsPendingRefresh() = runTest {
        val cache = SessionDataCache()
        cache.putLecturerCase("revoked", null)
        val revoked = CompletableDeferred<CaseStudy?>()
        val allowed = CompletableDeferred<CaseStudy?>()
        val first = launch { loadLecturerCase(cache, "revoked", revoked) }
        val second = launch { loadLecturerCase(cache, "allowed", allowed) }
        runCurrent()

        cache.invalidateLecturerCase("revoked")
        assertSame(CacheLookup.Missing, cache.lookupLecturerCase("revoked"))
        revoked.complete(caseStudy("revoked"))
        allowed.complete(caseStudy("allowed"))
        first.join()
        second.join()

        assertSame(CacheLookup.Missing, cache.lookupLecturerCase("revoked"))
        assertEquals(CacheLookup.Present(caseStudy("allowed")), cache.lookupLecturerCase("allowed"))
    }

    private suspend fun loadLecturerCase(
        cache: SessionDataCache,
        topicId: String,
        response: CompletableDeferred<CaseStudy?>,
    ) = cache.getOrLoad(
        key = cache.lecturerCaseKey(topicId),
        forceRefresh = true,
        lookup = { cache.lookupLecturerCase(topicId) },
        store = { cache.putLecturerCase(topicId, it) },
        loader = { response.await() },
    )

    private suspend fun cachedTopics(
        cache: SessionDataCache,
        loader: suspend () -> Unit,
    ): List<Topic> = cache.getOrLoad(
        key = "topics",
        forceRefresh = false,
        lookup = cache::lookupTopics,
        store = cache::putTopics,
        loader = {
            loader()
            listOf(topic("shared"))
        },
    )

    private fun topic(title: String) = Topic(
        id = title,
        title = title,
        description = null,
        sortOrder = 1,
        status = TopicStatus.PUBLISHED,
        materialAvailable = true,
    )

    private fun caseStudy(topicId: String) = CaseStudy(
        id = "case-$topicId",
        topicId = topicId,
        theory = null,
        instructions = "Instructions",
        deadlineAt = "2026-12-31T17:00:00.000Z",
        deadlineWib = "2026-12-31 24:00",
        status = SubmissionStatus.BELUM_MENGUMPULKAN,
        submittedAt = null,
        score = null,
        comment = null,
    )
}
