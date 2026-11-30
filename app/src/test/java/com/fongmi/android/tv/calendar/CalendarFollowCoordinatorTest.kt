package com.fongmi.android.tv.calendar

import com.fongmi.android.tv.api.TmdbLibraryApi
import com.fongmi.android.tv.bean.Vod
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

class CalendarFollowCoordinatorTest {
    private val entry = AiringCalendarEntry(Vod().apply { id = "tmdb:tv:8"; name = "Show" }, LocalDate.of(2026, 11, 29))
    @Test fun shouldKeepSuccessfulWritesAndRetryOnlyFailedTarget() {
        val writer = Writer()
        val values = mutableListOf<CalendarWriteResult>()
        val coordinator = CalendarFollowCoordinator(writer, values::add)
        coordinator.apply(entry, true, CalendarFollowTarget.entries.toSet())
        writer.success()
        writer.fail()
        writer.success()
        assertFalse(values.last().busy)
        assertEquals(CalendarWriteStatus.SAVED, values.last().targets[CalendarFollowTarget.LOCAL])
        assertEquals(CalendarWriteStatus.FAILED, values.last().targets[CalendarFollowTarget.TRAKT])
        assertEquals(CalendarWriteStatus.SAVED, values.last().targets[CalendarFollowTarget.BANGUMI])
        coordinator.retry()
        assertEquals(listOf(CalendarFollowTarget.LOCAL, CalendarFollowTarget.TRAKT, CalendarFollowTarget.BANGUMI, CalendarFollowTarget.TRAKT), writer.calls)
        writer.success()
        assertTrue(values.last().targets.values.all { it == CalendarWriteStatus.SAVED })
    }

    @Test fun shouldSkipDisconnectedAndUnmappedTargetsWithoutChangingSelectionOrOtherLists() {
        val writer = Writer().apply {
            unavailable[CalendarFollowTarget.TRAKT] = CalendarWriteStatus.DISCONNECTED
            unavailable[CalendarFollowTarget.BANGUMI] = CalendarWriteStatus.NO_LINK
        }
        val results = mutableListOf<CalendarWriteResult>()
        val coordinator = CalendarFollowCoordinator(writer, results::add)
        coordinator.apply(entry, true, CalendarFollowTarget.entries.toSet())
        writer.success()
        assertEquals(listOf(CalendarFollowTarget.LOCAL), writer.calls)
        assertEquals(3, results.last().targets.size)
        coordinator.retry()
        assertEquals(1, writer.calls.size)
    }

    @Test fun shouldIgnoreDoubleClickAndLateResponsesAfterCancellation() {
        val writer = Writer()
        val results = mutableListOf<CalendarWriteResult>()
        val coordinator = CalendarFollowCoordinator(writer, results::add)
        coordinator.apply(entry, true, CalendarFollowTarget.entries.toSet())
        coordinator.apply(entry, true, CalendarFollowTarget.entries.toSet())
        assertEquals(1, writer.calls.size)
        coordinator.cancel()
        val size = results.size
        writer.success()
        assertEquals(size, results.size)
        assertEquals(1, writer.calls.size)
    }

    @Test fun shouldRemoveOnlySelectedTargetsAndLeaveOtherFollowsIntact() {
        val writer = Writer().apply { followed.addAll(CalendarFollowTarget.entries) }
        val results = mutableListOf<CalendarWriteResult>()
        val coordinator = CalendarFollowCoordinator(writer, results::add)
        coordinator.apply(entry, false, setOf(CalendarFollowTarget.BANGUMI))
        writer.success()
        assertEquals(setOf(CalendarFollowTarget.LOCAL, CalendarFollowTarget.TRAKT), writer.followed)
        assertEquals(CalendarWriteStatus.REMOVED, results.last().targets[CalendarFollowTarget.BANGUMI])
    }

    private class Writer : CalendarFollowWriter {
        val calls = mutableListOf<CalendarFollowTarget>()
        val followed = mutableSetOf<CalendarFollowTarget>()
        val unavailable = mutableMapOf<CalendarFollowTarget, CalendarWriteStatus>()
        private lateinit var listener: TmdbLibraryApi.Listener<Boolean>
        private var value = true
        override fun status(entry: AiringCalendarEntry, target: CalendarFollowTarget) = unavailable[target]
        override fun followed(entry: AiringCalendarEntry, target: CalendarFollowTarget) = target in followed
        override fun write(entry: AiringCalendarEntry, target: CalendarFollowTarget, following: Boolean, listener: TmdbLibraryApi.Listener<Boolean>) {
            calls.add(target); value = following; this.listener = listener
        }
        fun success() { val target = calls.last(); if (value) followed.add(target) else followed.remove(target); listener.onSuccess(true) }
        fun fail() = listener.onError(IOException("offline"))
        override fun cancel() = Unit
    }
}
