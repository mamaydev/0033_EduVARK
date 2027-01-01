package com.mamay.eduvark_newrepo.data.repository

import com.mamay.eduvark_newrepo.core.network.EduVarkApi
import com.mamay.eduvark_newrepo.core.session.CacheLookup
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.data.remote.ApiExecutor
import com.mamay.eduvark_newrepo.data.remote.dto.ApiErrorDto
import com.mamay.eduvark_newrepo.data.remote.dto.MetaDto
import com.mamay.eduvark_newrepo.data.remote.dto.TopicDto
import com.mamay.eduvark_newrepo.data.remote.dto.TopicListResponse
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.usecase.GetTopicsUseCase
import java.lang.reflect.Proxy
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class TopicRepositoryImplTest {
    @Test
    fun emptyAndFullListsPreserveTheCompleteServerOrder() = runTest {
        for (total in listOf(0, 100, 101, 10_000)) {
            val topics = repository { page -> response(page, total) }.listTopics()
            assertEquals((1..total).map { "topic-$it" }, topics.map { it.id })
        }
    }

    @Test
    fun anEmptyListStillRequiresCompletePaginationFromTheWire() = runTest {
        for (meta in listOf(
            """{"pageSize":100,"total":0}""",
            """{"page":1,"pageSize":100}""",
            """{"page":1,"total":0}""",
        )) {
            val cache = SessionDataCache()
            val api = repository {
                Json.decodeFromString<TopicListResponse>("""{"data":[],"meta":$meta}""")
            }
            val topics = GetTopicsUseCase(api, cache)
            assertSame(meta, AppFailure.Unknown, runCatching { topics() }.exceptionOrNull())
            assertSame(CacheLookup.Missing, cache.lookupTopics())
        }
        val empty = repository {
            Json.decodeFromString<TopicListResponse>("""{"data":[],"meta":{"page":1,"pageSize":100,"total":0}}""")
        }
        assertEquals(0, empty.listTopics().size)
    }

    @Test
    fun incompleteOrDriftingPagesNeverPopulateTheSessionCache() = runTest {
        val last = response(2, 101)
        val invalidPages = listOf(
            last.copy(data = null),
            last.copy(data = emptyList()),
            last.copy(meta = null),
            last.copy(meta = MetaDto(1, 100, 101)),
            last.copy(meta = MetaDto(2, 20, 101)),
            response(2, 102),
            last.copy(data = listOf(TopicDto("TOPIC-1", "Duplicate"))),
            last.copy(data = listOf(TopicDto(" ", "Missing ID"))),
            last.copy(error = ApiErrorDto("ERROR", "Invalid response")),
        )
        for (invalid in invalidPages) {
            val cache = SessionDataCache()
            val topics = GetTopicsUseCase(repository { if (it == 1) response(1, 101) else invalid }, cache)
            assertSame(AppFailure.Unknown, runCatching { topics() }.exceptionOrNull())
            assertSame(CacheLookup.Missing, cache.lookupTopics())
        }
    }

    @Test
    fun pageLimitDoesNotTurnAnIncompleteListIntoASuccess() = runTest {
        val topics = repository { response(it, 10_001) }
        assertSame(AppFailure.Unknown, runCatching { topics.listTopics() }.exceptionOrNull())
    }

    @Test
    fun rowCountMustMatchPaginationEvenWhenTheFinalTotalWouldMatch() = runTest {
        val topics = repository { page ->
            val ids = if (page == 1) 1..99 else 100..101
            response(page, 101).copy(data = ids.map { TopicDto("topic-$it", "Title") })
        }
        assertSame(AppFailure.Unknown, runCatching { topics.listTopics() }.exceptionOrNull())
    }

    private fun response(page: Int, total: Int): TopicListResponse {
        val start = (page - 1) * 100 + 1
        return TopicListResponse(
            data = (start..minOf(page * 100, total)).map { TopicDto("topic-$it", "Title") },
            meta = MetaDto(page, 100, total),
        )
    }

    private fun repository(response: (Int) -> TopicListResponse): TopicRepositoryImpl {
        val api = Proxy.newProxyInstance(
            EduVarkApi::class.java.classLoader,
            arrayOf(EduVarkApi::class.java),
        ) { _, method, args ->
            check(method.name == "listTopics" && args[1] == 100)
            response(args[0] as Int)
        } as EduVarkApi
        return TopicRepositoryImpl(api, ApiExecutor(Json), Json)
    }
}
