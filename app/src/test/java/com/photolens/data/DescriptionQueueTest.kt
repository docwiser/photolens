package com.photolens.data.repository

import com.photolens.data.repository.DescriptionQueue.Kind
import org.junit.Assert.*
import org.junit.Test

class DescriptionQueueTest {
    private fun queueWithGallery(vararg ids: Long) = DescriptionQueue().apply {
        setGalleryActive("home", true)
        setVisible("home", ids.toList())
    }

    @Test fun autoFollowsScreenOrder() {
        val q = queueWithGallery(3, 1, 2)
        assertEquals(listOf(3L, 1L, 2L), q.autoCandidates())
    }

    @Test fun autoPausesWhenGalleryHidden() {
        val q = queueWithGallery(1, 2)
        q.setGalleryActive("home", false)
        assertTrue(q.autoCandidates().isEmpty())
        q.setGalleryActive("home", true)
        assertEquals(listOf(1L, 2L), q.autoCandidates())
    }

    @Test fun manualPreemptsRunningAuto() {
        val q = queueWithGallery(1, 2, 3)
        assertEquals(Kind.AUTO, q.claimAuto(1)!!.kind)
        assertTrue("manual should pre-empt auto", q.addManual(9, front = true))
        q.finish(preempted = true)
        assertEquals(Task(9, Kind.MANUAL), q.takeManual())
        q.finish(preempted = false)
        // The pre-empted photo resumes first, ahead of the rest of the screen.
        assertEquals(1L, q.autoCandidates().first())
    }

    @Test fun manualDoesNotPreemptManual() {
        val q = DescriptionQueue()
        q.addManual(1, front = true)
        q.takeManual()
        assertFalse(q.addManual(2, front = true))
    }

    @Test fun singleRequestsAreNewestFirstAndBulkIsInOrder() {
        val q = DescriptionQueue()
        listOf(1L, 2L, 3L).forEach { q.addManual(it, front = false) }
        q.addManual(9, front = true)
        val order = generateSequence { q.takeManual()?.id.also { q.finish(false) } }.toList()
        assertEquals(listOf(9L, 1L, 2L, 3L), order)
    }

    @Test fun claimAutoRefusedWhileManualWaits() {
        val q = queueWithGallery(1)
        q.addManual(5, front = true)
        assertNull(q.claimAuto(1))
    }

    @Test fun requestForRunningAutoPhotoPromotesIt() {
        val q = queueWithGallery(1)
        q.claimAuto(1)
        assertFalse(q.addManual(1, front = true))
        assertEquals(Kind.MANUAL, q.running!!.kind)
        assertNull(q.takeManual())
    }

    @Test fun cancelledPhotoIsNotAutoDescribedAgain() {
        val q = queueWithGallery(1, 2)
        q.claimAuto(1)
        assertTrue(q.cancel(1))
        q.finish(preempted = false)
        assertEquals(listOf(2L), q.autoCandidates())
        q.addManual(1, front = true) // asking again clears the skip
        assertEquals(1L, q.takeManual()!!.id)
    }

    @Test fun classifyIsLowestPriorityAndResumesAfterPreemption() {
        val q = DescriptionQueue()
        q.addClassify(4)
        assertEquals(Kind.CLASSIFY, q.takeClassify()!!.kind)
        assertTrue(q.addManual(7, front = true))
        q.finish(preempted = true)
        q.takeManual(); q.finish(false)
        assertEquals(4L, q.takeClassify()!!.id)
    }

    @Test fun preemptedManualGoesBackToFront() {
        val q = DescriptionQueue()
        q.addManual(1, front = false); q.addManual(2, front = false)
        q.takeManual()
        q.finish(preempted = true) // e.g. the chat opened
        assertEquals(1L, q.takeManual()!!.id)
    }

    private fun Task(id: Long, kind: Kind) = DescriptionQueue.Task(id, kind)
}
