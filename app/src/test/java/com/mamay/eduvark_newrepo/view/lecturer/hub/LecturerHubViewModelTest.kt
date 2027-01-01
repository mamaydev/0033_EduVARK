package com.mamay.eduvark_newrepo.view.lecturer.hub

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.CaseStudy
import com.mamay.eduvark_newrepo.domain.model.SubmissionStatus
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.model.TopicStatus
import com.mamay.eduvark_newrepo.domain.repository.CaseRepository
import com.mamay.eduvark_newrepo.domain.repository.TopicRepository
import com.mamay.eduvark_newrepo.domain.usecase.GetLecturerCaseUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetTopicsUseCase
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LecturerHubViewModelTest {

    @Test
    fun analyticsStartLoadsTopicsAndMakesZeroCaseRequests() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val topics = FakeTopicRepository()
            val cases = FakeCaseRepository()
            val viewModel = viewModel(topics, cases)

            viewModel.start(LecturerHubMode.ANALYTICS)
            runCurrent()

            assertEquals(1, topics.calls)
            assertTrue(cases.requestedTopicIds.isEmpty())
            assertEquals(
                listOf("topic-1", "topic-2"),
                viewModel.state.value.topics.map { it.topic.id },
            )
            assertTrue(viewModel.state.value.topics.all { it.caseId == null })
            assertFalse(viewModel.state.value.isLoading)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun analyticsRefreshReloadsTopicsWithoutRequestingCases() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val topics = FakeTopicRepository()
            val cases = FakeCaseRepository()
            val viewModel = viewModel(topics, cases)

            viewModel.start(LecturerHubMode.ANALYTICS)
            runCurrent()
            viewModel.refresh()
            runCurrent()

            // A refresh must bypass the session cache, but it still has no
            // reason to touch the per-topic case endpoint.
            assertEquals(2, topics.calls)
            assertTrue(cases.requestedTopicIds.isEmpty())
            assertFalse(viewModel.state.value.isRefreshing)
            assertEquals(2, viewModel.state.value.topics.size)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun analyticsWithNoTopicsStillMakesZeroCaseRequests() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val topics = FakeTopicRepository { emptyList() }
            val cases = FakeCaseRepository()
            val viewModel = viewModel(topics, cases)

            viewModel.start(LecturerHubMode.ANALYTICS)
            runCurrent()

            assertTrue(viewModel.state.value.topics.isEmpty())
            assertTrue(cases.requestedTopicIds.isEmpty())
            assertFalse(viewModel.state.value.isLoading)
            assertNull(viewModel.state.value.error)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun gradingStartResolvesTheCaseForEveryTopic() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val topics = FakeTopicRepository()
            val cases = FakeCaseRepository { topicId ->
                caseFor(topicId, submissionCount = if (topicId == "topic-1") 0 else 3)
            }
            val viewModel = viewModel(topics, cases)

            viewModel.start(LecturerHubMode.GRADING)
            runCurrent()

            assertEquals(2, cases.requestedTopicIds.size)
            assertEquals(1, cases.requestedTopicIds.count { it == "topic-1" })
            assertEquals(1, cases.requestedTopicIds.count { it == "topic-2" })
            assertEquals(
                listOf("case-topic-1", "case-topic-2"),
                viewModel.state.value.topics.map { it.caseId },
            )
            assertEquals(
                listOf(0, 3),
                viewModel.state.value.topics.map { it.submissionCount },
            )
            assertFalse(viewModel.state.value.isLoading)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun gradingRefreshRefetchesEveryCase() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val topics = FakeTopicRepository()
            val cases = FakeCaseRepository { topicId -> caseFor(topicId, submissionCount = 1) }
            val viewModel = viewModel(topics, cases)

            viewModel.start(LecturerHubMode.GRADING)
            runCurrent()
            viewModel.refresh()
            runCurrent()

            assertEquals(2, topics.calls)
            assertEquals(4, cases.requestedTopicIds.size)
            assertEquals(2, cases.requestedTopicIds.count { it == "topic-1" })
            assertEquals(2, cases.requestedTopicIds.count { it == "topic-2" })
            assertEquals(
                listOf(1, 1),
                viewModel.state.value.topics.map { it.submissionCount },
            )
            assertFalse(viewModel.state.value.isRefreshing)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun gradingKeepsATopicWhenOnlyItsCaseRequestFails() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val topics = FakeTopicRepository()
            val cases = FakeCaseRepository { topicId ->
                if (topicId == "topic-1") throw AppFailure.Network
                caseFor(topicId, submissionCount = 2)
            }
            val viewModel = viewModel(topics, cases)

            viewModel.start(LecturerHubMode.GRADING)
            runCurrent()

            assertEquals(2, viewModel.state.value.topics.size)
            assertNull(viewModel.state.value.topics[0].caseId)
            assertNotNull(viewModel.state.value.topics[0].caseError)
            assertFalse(viewModel.state.value.topics[0].caseLoading)
            assertEquals("case-topic-2", viewModel.state.value.topics[1].caseId)
            assertEquals(2, viewModel.state.value.topics[1].submissionCount)
            assertNull(viewModel.state.value.error)
            assertFalse(viewModel.state.value.isLoading)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun gradingPublishesTopicsBeforeEveryCaseFinishes() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val gate = CompletableDeferred<Unit>()
            val topics = FakeTopicRepository()
            val cases = FakeCaseRepository { topicId ->
                if (topicId == "topic-1") gate.await()
                caseFor(topicId, submissionCount = 0)
            }
            val viewModel = viewModel(topics, cases)

            viewModel.start(LecturerHubMode.GRADING)
            runCurrent()

            val loading = viewModel.state.value
            assertFalse(loading.isLoading)
            assertFalse(loading.isRefreshing)
            assertEquals(listOf("topic-1", "topic-2"), loading.topics.map { it.topic.id })
            assertTrue(loading.topics[0].caseLoading)
            assertNull(loading.topics[0].caseId)
            assertFalse(loading.topics[1].caseLoading)
            assertEquals("case-topic-2", loading.topics[1].caseId)

            gate.complete(Unit)
            runCurrent()

            val resolved = viewModel.state.value
            assertFalse(resolved.topics[0].caseLoading)
            assertEquals("case-topic-1", resolved.topics[0].caseId)
            assertEquals(0, resolved.topics[0].submissionCount)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun gradingBoundsCaseRequestsAtThreeAndDeduplicatesPerTopic() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val gate = CompletableDeferred<Unit>()
            val topics = FakeTopicRepository { manyTopics(5) }
            val cases = FakeCaseRepository { topicId ->
                gate.await()
                caseFor(topicId, submissionCount = 1)
            }
            val viewModel = viewModel(topics, cases)

            viewModel.start(LecturerHubMode.GRADING)
            runCurrent()

            assertEquals(3, cases.maxActive)
            assertEquals(5, viewModel.state.value.topics.size)
            assertTrue(viewModel.state.value.topics.all { it.caseLoading })

            gate.complete(Unit)
            runCurrent()

            assertEquals(5, cases.requestedTopicIds.size)
            assertEquals(5, cases.requestedTopicIds.toSet().size)
            assertEquals(3, cases.maxActive)
            assertTrue(
                viewModel.state.value.topics.all {
                    !it.caseLoading && it.caseId != null
                },
            )
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun gradingBoundsScheduledWorkAsTheClassGrows() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val scheduled = listOf(20, 100, 500).map { size ->
                val gate = CompletableDeferred<Unit>()
                val cases = FakeCaseRepository { id ->
                    gate.await()
                    caseFor(id, submissionCount = 0)
                }
                val model = viewModel(FakeTopicRepository { manyTopics(size) }, cases)
                model.start(LecturerHubMode.GRADING)
                runCurrent()

                // Count waiting coroutines too. Limiting just the HTTP calls still
                // schedules one task per topic when hundreds of rows are pending.
                val jobs = model.viewModelScope.coroutineContext.job.children.count()
                assertEquals(3, cases.active)
                gate.complete(Unit)
                runCurrent()

                assertEquals(size, cases.requestedTopicIds.size)
                assertEquals(size, cases.requestedTopicIds.toSet().size)
                assertTrue(model.state.value.topics.all { it.caseId == "case-${it.topic.id}" })
                assertEquals(0, model.viewModelScope.coroutineContext.job.children.count())
                jobs
            }
            assertEquals(listOf(3, 3, 3), scheduled)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun queuedTapsShareOneResultAndUpdateTheCardWithoutReplacingTheList() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val firstSlot = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val cases = FakeCaseRepository { id ->
                when (id) {
                    "topic-1" -> firstSlot.await()
                    "topic-8" -> Unit
                    else -> gate.await()
                }
                caseFor(id, submissionCount = 9)
            }
            val model = viewModel(FakeTopicRepository { manyTopics(8) }, cases)
            model.start(LecturerHubMode.GRADING)
            runCurrent()
            val rows = model.state.value.topics
            val first = async { model.resolveGradingTarget("topic-8") }
            val second = async { model.resolveGradingTarget("topic-8") }
            runCurrent()
            assertFalse(first.isCompleted)
            assertFalse(second.isCompleted)
            assertEquals(3, cases.active)
            firstSlot.complete(Unit)
            runCurrent()
            val completedBeforeBackgroundWork = first.isCompleted && second.isCompleted
            gate.complete(Unit)
            runCurrent()

            assertTrue(completedBeforeBackgroundWork)
            assertEquals(GradingNavigation.OpenSubmissions("case-topic-8"), first.await())
            assertEquals(first.await(), second.await())
            assertEquals(1, cases.requestedTopicIds.count { it == "topic-8" })
            assertSame(rows, model.state.value.topics)
            assertEquals(9, rows.last().submissionCount)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun cancelledIndividualLookupsDoNotStrandTheRemainingQueueOrTap() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val gate = CompletableDeferred<Unit>()
            val cases = FakeCaseRepository { id ->
                if (id in setOf("topic-1", "topic-2", "topic-3")) gate.await()
                caseFor(id, submissionCount = 1)
            }
            val model = viewModel(FakeTopicRepository { manyTopics(4) }, cases)
            model.start(LecturerHubMode.GRADING)
            runCurrent()
            val tap = async { model.resolveGradingTarget("topic-1") }
            runCurrent()
            gate.cancel()
            runCurrent()
            try {
                assertTrue(tap.isCancelled)
                assertTrue(model.state.value.topics.take(3).all { it.caseError != null })
                assertEquals("case-topic-4", model.state.value.topics.last().caseId)
            } finally {
                tap.cancel()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun leavingTheSessionCancelsQueuedTapsAndDropsResolvedDestinations() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val gate = CompletableDeferred<Unit>()
            val cases = FakeCaseRepository { id ->
                if (id != "topic-1") gate.await()
                caseFor(id, submissionCount = 1)
            }
            val model = viewModel(FakeTopicRepository { manyTopics(8) }, cases)
            ViewModelProvider(
                store,
                object : ViewModelProvider.Factory {
                    override fun <T : ViewModel> create(modelClass: Class<T>): T =
                        requireNotNull(modelClass.cast(model))
                },
            ).get(LecturerHubViewModel::class.java)
            model.start(LecturerHubMode.GRADING)
            runCurrent()
            assertEquals(
                GradingNavigation.OpenSubmissions("case-topic-1"),
                model.resolveGradingTarget("topic-1"),
            )
            val tap = async { model.resolveGradingTarget("topic-8") }
            runCurrent()
            store.clear()
            gate.complete(Unit)
            runCurrent()
            try {
                assertTrue(tap.isCancelled)
                assertEquals(0, cases.active)
                assertFalse("topic-8" in cases.requestedTopicIds)
                assertEquals(GradingNavigation.Unavailable, model.resolveGradingTarget("topic-1"))
            } finally {
                tap.cancel()
            }
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun failedRefreshDoesNotLeavePreviouslyPendingCardsLoadingForever() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var offline = false
            val gate = CompletableDeferred<Unit>()
            val topics = FakeTopicRepository {
                if (offline) throw AppFailure.Network
                manyTopics(6)
            }
            val cases = FakeCaseRepository { id ->
                gate.await()
                caseFor(id, submissionCount = 2)
            }
            val model = viewModel(topics, cases)
            model.start(LecturerHubMode.GRADING)
            runCurrent()
            offline = true
            model.refresh()
            runCurrent()
            assertEquals(AppFailure.Network.message, model.state.value.refreshError)
            gate.complete(Unit)
            runCurrent()

            assertEquals(6, model.state.value.topics.size)
            assertTrue(model.state.value.topics.none { it.caseLoading })
            assertTrue(model.state.value.topics.all { it.caseId != null || it.caseError != null })
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun tappingALoadingTopicWaitsForTheSingleInFlightCaseRequest() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val gate = CompletableDeferred<Unit>()
            val topics = FakeTopicRepository()
            val cases = FakeCaseRepository { topicId ->
                if (topicId == "topic-1") gate.await()
                caseFor(topicId, submissionCount = 0)
            }
            val viewModel = viewModel(topics, cases)

            viewModel.start(LecturerHubMode.GRADING)
            runCurrent()

            val waiter = async { viewModel.resolveGradingTarget("topic-1") }
            runCurrent()

            assertEquals(1, cases.requestedTopicIds.count { it == "topic-1" })
            assertEquals(1, cases.maxActiveByTopic["topic-1"])
            assertFalse(waiter.isCompleted)

            gate.complete(Unit)

            assertEquals(
                GradingNavigation.OpenSubmissions("case-topic-1"),
                waiter.await(),
            )
            assertEquals(1, cases.requestedTopicIds.count { it == "topic-1" })
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun tappingALoadingTopicOpensTheCaseEditorOnlyAfterANullCase() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val gate = CompletableDeferred<Unit>()
            val topics = FakeTopicRepository()
            val cases = FakeCaseRepository { topicId ->
                if (topicId == "topic-1") {
                    gate.await()
                    null
                } else {
                    caseFor(topicId, submissionCount = 0)
                }
            }
            val viewModel = viewModel(topics, cases)

            viewModel.start(LecturerHubMode.GRADING)
            runCurrent()

            val waiter = async { viewModel.resolveGradingTarget("topic-1") }
            runCurrent()
            assertFalse(waiter.isCompleted)

            gate.complete(Unit)

            assertEquals(GradingNavigation.OpenCase("topic-1"), waiter.await())
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun tappingAResolvedTopicWithZeroSubmissionsOpensSubmissionsWithoutAnotherRequest() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            try {
                val topics = FakeTopicRepository()
                val cases = FakeCaseRepository { topicId ->
                    caseFor(topicId, submissionCount = 0)
                }
                val viewModel = viewModel(topics, cases)

                viewModel.start(LecturerHubMode.GRADING)
                runCurrent()

                assertEquals(
                    GradingNavigation.OpenSubmissions("case-topic-1"),
                    viewModel.resolveGradingTarget("topic-1"),
                )
                assertEquals(1, cases.requestedTopicIds.count { it == "topic-1" })
            } finally {
                Dispatchers.resetMain()
            }
        }

    @Test
    fun caseFailureDoesNotNavigateAndRetryResolvesIt() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var fail = true
            val topics = FakeTopicRepository()
            val cases = FakeCaseRepository { topicId ->
                if (topicId == "topic-1" && fail) throw AppFailure.Network
                if (topicId == "topic-1") null else caseFor(topicId, submissionCount = 1)
            }
            val viewModel = viewModel(topics, cases)

            viewModel.start(LecturerHubMode.GRADING)
            runCurrent()

            val failed = viewModel.state.value.topics.first { it.topic.id == "topic-1" }
            assertNull(failed.caseId)
            assertFalse(failed.caseLoading)
            assertNotNull(failed.caseError)

            assertEquals(
                GradingNavigation.Unavailable,
                viewModel.resolveGradingTarget("topic-1"),
            )
            assertEquals(2, cases.requestedTopicIds.count { it == "topic-1" })

            fail = false
            assertEquals(
                GradingNavigation.OpenCase("topic-1"),
                viewModel.resolveGradingTarget("topic-1"),
            )
            assertEquals(3, cases.requestedTopicIds.count { it == "topic-1" })
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun gradingRefreshClearsOldCaseDataWhileNewLookupsArePending() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var gateRefresh = false
            val refreshGate = CompletableDeferred<Unit>()
            val topics = FakeTopicRepository()
            val cases = FakeCaseRepository { topicId ->
                if (gateRefresh) refreshGate.await()
                caseFor(topicId, submissionCount = 1)
            }
            val viewModel = viewModel(topics, cases)

            viewModel.start(LecturerHubMode.GRADING)
            runCurrent()
            assertTrue(viewModel.state.value.topics.all { it.caseId != null })

            gateRefresh = true
            viewModel.refresh()
            runCurrent()

            val refreshing = viewModel.state.value
            assertFalse(refreshing.isRefreshing)
            assertTrue(refreshing.topics.all { it.caseLoading })
            assertTrue(refreshing.topics.all { it.caseId == null })

            refreshGate.complete(Unit)
            runCurrent()

            assertTrue(
                viewModel.state.value.topics.all {
                    !it.caseLoading && it.caseId != null
                },
            )
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun lateCaseResultFromThePreviousLoadIsNotPublishedAfterRefresh() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val oldGate = CompletableDeferred<Unit>()
            val calls = mutableMapOf<String, Int>()
            val topics = FakeTopicRepository()
            val cases = FakeCaseRepository { topicId ->
                val call = (calls[topicId] ?: 0) + 1
                calls[topicId] = call
                if (topicId == "topic-1" && call == 1) {
                    withContext(NonCancellable) { oldGate.await() }
                    caseFor(topicId, submissionCount = 1)
                } else {
                    caseFor(topicId, submissionCount = 9)
                }
            }
            val viewModel = viewModel(topics, cases)

            viewModel.start(LecturerHubMode.GRADING)
            runCurrent()
            assertTrue(
                viewModel.state.value.topics.first { it.topic.id == "topic-1" }.caseLoading,
            )

            viewModel.refresh()
            runCurrent()
            val pending = viewModel.state.value.topics.first { it.topic.id == "topic-1" }
            assertTrue(pending.caseLoading)
            assertNull(pending.submissionCount)

            // The old loader ignores cancellation and still holds the cache
            // mutex. Once it finishes, the new generation must win.
            oldGate.complete(Unit)
            runCurrent()

            assertEquals(
                9,
                viewModel.state.value.topics.first { it.topic.id == "topic-1" }.submissionCount,
            )
            assertEquals(2, cases.requestedTopicIds.count { it == "topic-1" })
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun cancellingATapBeforeTheCaseResolvesDoesNotNavigate() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val gate = CompletableDeferred<Unit>()
            val topics = FakeTopicRepository()
            val cases = FakeCaseRepository { topicId ->
                if (topicId == "topic-1") {
                    gate.await()
                    null
                } else {
                    caseFor(topicId, submissionCount = 0)
                }
            }
            val viewModel = viewModel(topics, cases)

            viewModel.start(LecturerHubMode.GRADING)
            runCurrent()

            var target: GradingNavigation? = null
            val waiter = launch {
                target = viewModel.resolveGradingTarget("topic-1")
            }
            runCurrent()

            waiter.cancel()
            gate.complete(Unit)
            runCurrent()

            assertNull(target)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun topicsFailureShowsAnErrorWithoutRequestingCases() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val topics = FakeTopicRepository { throw AppFailure.Network }
            val cases = FakeCaseRepository()
            val viewModel = viewModel(topics, cases)

            viewModel.start(LecturerHubMode.GRADING)
            runCurrent()

            assertEquals(AppFailure.Network.message, viewModel.state.value.error)
            assertTrue(viewModel.state.value.topics.isEmpty())
            assertTrue(cases.requestedTopicIds.isEmpty())
            assertFalse(viewModel.state.value.isLoading)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun retryAfterATopicsFailureLoadsTheHubAgain() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var fail = true
            val topics = FakeTopicRepository {
                if (fail) throw AppFailure.Network
                defaultTopics
            }
            val cases = FakeCaseRepository()
            val viewModel = viewModel(topics, cases)

            viewModel.start(LecturerHubMode.ANALYTICS)
            runCurrent()
            assertEquals(AppFailure.Network.message, viewModel.state.value.error)

            fail = false
            viewModel.retry()
            runCurrent()

            assertEquals(2, topics.calls)
            assertNull(viewModel.state.value.error)
            assertEquals(2, viewModel.state.value.topics.size)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun loadBeforeStartDoesNothingUntilTheScreenSuppliesAMode() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val topics = FakeTopicRepository()
            val cases = FakeCaseRepository()
            val viewModel = viewModel(topics, cases)

            viewModel.load()
            viewModel.refresh()
            viewModel.retry()
            runCurrent()

            assertEquals(0, topics.calls)
            assertTrue(cases.requestedTopicIds.isEmpty())
            assertTrue(viewModel.state.value.isLoading)

            viewModel.start(LecturerHubMode.ANALYTICS)
            runCurrent()

            assertEquals(1, topics.calls)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun aSecondStartKeepsTheFirstModeAndDoesNotLoadAgain() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val topics = FakeTopicRepository()
            val cases = FakeCaseRepository()
            val viewModel = viewModel(topics, cases)

            viewModel.start(LecturerHubMode.ANALYTICS)
            runCurrent()
            viewModel.start(LecturerHubMode.GRADING)
            runCurrent()

            assertEquals(1, topics.calls)
            assertTrue(cases.requestedTopicIds.isEmpty())
            assertTrue(viewModel.state.value.topics.all { it.caseId == null })
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun aLoadWhileTheFirstRequestIsInFlightIsIgnored() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val gate = CompletableDeferred<Unit>()
            val topics = FakeTopicRepository {
                gate.await()
                defaultTopics
            }
            val cases = FakeCaseRepository()
            val viewModel = viewModel(topics, cases)

            viewModel.start(LecturerHubMode.ANALYTICS)
            runCurrent()
            assertEquals(1, topics.calls)

            viewModel.load()
            viewModel.refresh()
            viewModel.retry()
            runCurrent()
            assertEquals(1, topics.calls)

            gate.complete(Unit)
            runCurrent()

            assertEquals(1, topics.calls)
            assertFalse(viewModel.state.value.isLoading)
            assertEquals(2, viewModel.state.value.topics.size)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun viewModel(
        topics: TopicRepository,
        cases: CaseRepository,
    ): LecturerHubViewModel {
        val cache = SessionDataCache()
        return LecturerHubViewModel(
            GetTopicsUseCase(topics, cache),
            GetLecturerCaseUseCase(cases, cache),
        )
    }

    private class FakeTopicRepository(
        private val responder: suspend () -> List<Topic> = { defaultTopics },
    ) : TopicRepository by unused<TopicRepository>() {
        var calls = 0
            private set

        override suspend fun listTopics(): List<Topic> {
            calls += 1
            return responder()
        }
    }

    private class FakeCaseRepository(
        private val responder: suspend (String) -> CaseStudy? = { topicId ->
            caseFor(topicId, submissionCount = 0)
        },
    ) : CaseRepository by unused<CaseRepository>() {
        val requestedTopicIds = mutableListOf<String>()
        var active = 0
            private set
        var maxActive = 0
            private set
        private val activeByTopic = mutableMapOf<String, Int>()
        val maxActiveByTopic = mutableMapOf<String, Int>()

        override suspend fun getLecturerCase(topicId: String): CaseStudy? {
            requestedTopicIds += topicId
            active += 1
            maxActive = maxOf(maxActive, active)
            val topicActive = (activeByTopic[topicId] ?: 0) + 1
            activeByTopic[topicId] = topicActive
            maxActiveByTopic[topicId] = maxOf(maxActiveByTopic[topicId] ?: 0, topicActive)
            return try {
                responder(topicId)
            } finally {
                active -= 1
                activeByTopic[topicId] = (activeByTopic[topicId] ?: 1) - 1
            }
        }
    }
}

private val defaultTopics = manyTopics(2)

private fun manyTopics(count: Int) = (1..count).map { index ->
    topic(id = "topic-$index", sortOrder = index)
}

private fun topic(id: String, sortOrder: Int) = Topic(
    id = id,
    title = "Topik $sortOrder",
    description = null,
    sortOrder = sortOrder,
    status = TopicStatus.PUBLISHED,
    materialAvailable = true,
    caseAvailable = true,
)

private fun caseFor(topicId: String, submissionCount: Int) = CaseStudy(
    id = "case-$topicId",
    topicId = topicId,
    theory = null,
    instructions = "Instruksi",
    deadlineAt = "2026-12-31T16:59:00.000Z",
    deadlineWib = "2026-12-31 23:59",
    status = SubmissionStatus.BELUM_MENGUMPULKAN,
    submittedAt = null,
    score = null,
    comment = null,
    submissionCount = submissionCount,
)

private inline fun <reified T : Any> unused(): T = requireNotNull(T::class.java.cast(
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
        error("Unexpected call to ${method.name}")
    },
))
