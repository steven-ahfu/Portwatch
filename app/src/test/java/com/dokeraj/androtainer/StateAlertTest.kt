package com.dokeraj.androtainer

import com.dokeraj.androtainer.globalvars.StatsHistoryStore
import com.dokeraj.androtainer.models.AlertState
import com.dokeraj.androtainer.models.StatsSeries
import com.dokeraj.androtainer.util.ThresholdEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StateAlertTest {

    private val now = 1_756_600_000L

    @Test
    fun `first sighting is not a transition`() {
        val state = AlertState()
        // Otherwise every container would alert the first time monitoring ran.
        assertNull(ThresholdEvaluator.evaluateStateTransition(
            "web", "EXITED", "Exited (1) 2 minutes ago", state, now))
    }

    @Test
    fun `running to exited with a non-zero code alerts`() {
        val state = AlertState()
        ThresholdEvaluator.evaluateStateTransition("web", "RUNNING", "Up 2 hours", state, now)
        val alert = ThresholdEvaluator.evaluateStateTransition(
            "web", "EXITED", "Exited (137) 1 second ago", state, now + 60)

        assertNotNull(alert)
        assertTrue(alert!!.message.contains("137"))
        assertEquals("exit:web", alert.key)
    }

    @Test
    fun `clean exit is silent by default`() {
        val state = AlertState()
        ThresholdEvaluator.evaluateStateTransition("web", "RUNNING", "Up 2 hours", state, now)
        assertNull(ThresholdEvaluator.evaluateStateTransition(
            "web", "EXITED", "Exited (0) 1 second ago", state, now + 60))
    }

    @Test
    fun `clean exit alerts when opted in`() {
        val state = AlertState()
        ThresholdEvaluator.evaluateStateTransition("web", "RUNNING", "Up 2 hours", state, now)
        assertNotNull(ThresholdEvaluator.evaluateStateTransition(
            "web", "EXITED", "Exited (0) 1 second ago", state, now + 60,
            notifyOnCleanExit = true))
    }

    @Test
    fun `staying exited does not re-alert`() {
        val state = AlertState()
        ThresholdEvaluator.evaluateStateTransition("web", "RUNNING", "Up 2 hours", state, now)
        ThresholdEvaluator.evaluateStateTransition(
            "web", "EXITED", "Exited (1) ago", state, now + 60)
        assertNull(ThresholdEvaluator.evaluateStateTransition(
            "web", "EXITED", "Exited (1) ago", state, now + 120))
    }

    @Test
    fun `starting up is not an alert`() {
        val state = AlertState()
        ThresholdEvaluator.evaluateStateTransition("web", "EXITED", "Exited (0)", state, now)
        assertNull(ThresholdEvaluator.evaluateStateTransition(
            "web", "RUNNING", "Up 1 second", state, now + 60))
    }

    // ---------- history ring buffer ----------

    @Test
    fun `series keeps only the newest window`() {
        val s = StatsSeries()
        val slots = StatsHistoryStore.MAX_SLOTS + 20
        repeat(slots) { i -> s.append(i.toLong(), i.toDouble(), i.toDouble()) }

        assertEquals(StatsHistoryStore.MAX_SLOTS, s.cpu.size)
        // oldest samples dropped, newest kept
        assertEquals((slots - 1).toFloat(), s.cpu.last())
    }

    @Test
    fun `a collection gap becomes NaN not a straight line`() {
        val s = StatsSeries()
        s.append(100L, 10.0, 10.0)
        s.append(105L, 20.0, 20.0)   // four slots missed

        assertEquals(6, s.cpu.size)
        assertTrue(s.cpu.subList(1, 5).all { it.isNaN() })
        assertEquals(20f, s.cpu.last())
    }

    @Test
    fun `two samples in the same slot keep the latest`() {
        val s = StatsSeries()
        s.append(100L, 10.0, 10.0)
        s.append(100L, 42.0, 42.0)
        assertEquals(1, s.cpu.size)
        assertEquals(42f, s.cpu.last())
    }

    @Test
    fun `a backwards clock is ignored`() {
        val s = StatsSeries()
        s.append(100L, 10.0, 10.0)
        s.append(99L, 99.0, 99.0)
        assertEquals(1, s.cpu.size)
        assertEquals(10f, s.cpu.last())
    }

    @Test
    fun `history needs two real samples before it can be drawn`() {
        val s = StatsSeries()
        s.append(100L, 10.0, 10.0)
        assertTrue(!s.toHistory().hasCpu)
        s.append(101L, 11.0, 11.0)
        assertTrue(s.toHistory().hasCpu)
    }

    /**
     * NetworkMapper folds Docker's "dead" into ERRORED because ContainerStateType
     * has no member for it, so an evaluator matching the literal "dead" could
     * never fire. A dead container is exactly the case worth waking someone for.
     */
    @Test
    fun `a container that goes dead is reported`() {
        val state = AlertState()
        val now = 1_000L
        ThresholdEvaluator.evaluateStateTransition("web", "RUNNING", "Up 2 hours", state, now)

        val alert = ThresholdEvaluator.evaluateStateTransition(
            "web", "ERRORED", "Dead", state, now + 60)
        assertNotNull(alert)
    }

    /** A container mid-deletion also maps to ERRORED, and is not news. */
    @Test
    fun `a container being removed is not reported as stopped`() {
        val state = AlertState()
        val now = 1_000L
        ThresholdEvaluator.evaluateStateTransition("web", "RUNNING", "Up 2 hours", state, now)

        assertNull(ThresholdEvaluator.evaluateStateTransition(
            "web", "ERRORED", "Removal In Progress", state, now + 60))
    }
}
