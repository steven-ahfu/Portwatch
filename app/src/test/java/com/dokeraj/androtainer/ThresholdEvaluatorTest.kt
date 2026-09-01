package com.dokeraj.androtainer

import com.dokeraj.androtainer.models.AlertState
import com.dokeraj.androtainer.models.ContainerThreshold
import com.dokeraj.androtainer.util.ThresholdEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThresholdEvaluatorTest {

    private val threshold = ContainerThreshold("app", cpuPct = 80.0, memMib = 500.0)

    private fun evaluate(
        state: AlertState,
        now: Long,
        cpuPct: Double? = 0.0,
        memMib: Double = 0.0,
        threshold: ContainerThreshold = this.threshold,
        cpuSustainPolls: Int = ThresholdEvaluator.DEFAULT_CPU_SUSTAIN_POLLS,
    ) = ThresholdEvaluator.evaluate("app", cpuPct, memMib, threshold, state, now,
        cpuSustainPolls = cpuSustainPolls)

    @Test
    fun `cpu alert fires on the first breaching interval`() {
        // The reading is an average over the whole gap since the last run, so a
        // single breach already means sustained load. Requiring three of them
        // meant no CPU alert could arrive for 45 minutes.
        val state = AlertState()
        val alerts = evaluate(state, 1000L, cpuPct = 95.0)
        assertEquals(1, alerts.size)
        assertEquals("cpu:app", alerts[0].key)
    }

    @Test
    fun `cpu message reports the interval average`() {
        val state = AlertState()
        val message = evaluate(state, 1000L, cpuPct = 95.0).single().message
        assertTrue(message, message.contains("averaged 95%"))
        assertTrue(message, message.contains("80%"))
        // No streak worth reporting when one interval was enough.
        assertFalse(message, message.contains("in a row"))
    }

    @Test
    fun `an unreadable cpu sample raises nothing and leaves the streak alone`() {
        // First run after a reboot, or a container that reset its counters.
        val state = AlertState()
        evaluate(state, 1000L, cpuPct = 95.0, cpuSustainPolls = 2)
        assertEquals(1, state.cpuStreakByName["app"])

        assertTrue(evaluate(state, 1100L, cpuPct = null, cpuSustainPolls = 2).isEmpty())
        assertEquals(1, state.cpuStreakByName["app"])

        // The streak survived the gap, so the next real breach still fires.
        assertEquals(1, evaluate(state, 1200L, cpuPct = 95.0, cpuSustainPolls = 2).size)
    }

    @Test
    fun `an unreadable cpu sample still evaluates memory`() {
        val state = AlertState()
        val alerts = evaluate(state, 1000L, cpuPct = null, memMib = 600.0)
        assertEquals(1, alerts.size)
        assertEquals("mem:app", alerts[0].key)
    }

    @Test
    fun `a sustain requirement above one is still honoured`() {
        val state = AlertState()
        assertTrue(evaluate(state, 1000L, cpuPct = 95.0, cpuSustainPolls = 3).isEmpty())
        assertTrue(evaluate(state, 1100L, cpuPct = 95.0, cpuSustainPolls = 3).isEmpty())
        assertEquals(1, evaluate(state, 1200L, cpuPct = 95.0, cpuSustainPolls = 3).size)
    }

    @Test
    fun `dip below threshold resets the cpu streak`() {
        val state = AlertState()
        evaluate(state, 1000L, cpuPct = 95.0, cpuSustainPolls = 3)
        evaluate(state, 1100L, cpuPct = 95.0, cpuSustainPolls = 3)
        evaluate(state, 1200L, cpuPct = 10.0, cpuSustainPolls = 3)
        // streak was reset — two more highs still are not enough
        assertTrue(evaluate(state, 1300L, cpuPct = 95.0, cpuSustainPolls = 3).isEmpty())
        assertTrue(evaluate(state, 1400L, cpuPct = 95.0, cpuSustainPolls = 3).isEmpty())
        assertEquals(1, evaluate(state, 1500L, cpuPct = 95.0, cpuSustainPolls = 3).size)
    }

    @Test
    fun `memory alert fires immediately`() {
        val state = AlertState()
        val alerts = evaluate(state, 1000L, memMib = 600.0)
        assertEquals(1, alerts.size)
        assertEquals("mem:app", alerts[0].key)
    }

    @Test
    fun `cooldown suppresses repeat alerts then expires`() {
        val state = AlertState()

        assertEquals(1, evaluate(state, 1000L, memMib = 600.0).size)
        // within cooldown (1800s) — suppressed
        assertTrue(evaluate(state, 1000L + 900L, memMib = 600.0).isEmpty())
        // after cooldown — fires again
        assertEquals(1, evaluate(state, 1000L + 1801L, memMib = 600.0).size)
    }

    @Test
    fun `both metrics can alert in one poll`() {
        val state = AlertState()
        val alerts = evaluate(state, 300L, cpuPct = 95.0, memMib = 600.0)
        assertEquals(2, alerts.size)
        assertEquals(setOf("cpu:app", "mem:app"), alerts.map { it.key }.toSet())
    }

    @Test
    fun `null metrics never alert`() {
        val state = AlertState()
        val alerts = evaluate(state, 1000L, cpuPct = 100.0, memMib = 10000.0,
            threshold = ContainerThreshold("app"))
        assertTrue(alerts.isEmpty())
    }

    @Test
    fun `health alert fires on transition only`() {
        val state = AlertState()
        assertNotNull(ThresholdEvaluator.evaluateHealthTransition("app", true, "unhealthy", state, 1000L))
        // still unhealthy — no repeat
        assertNull(ThresholdEvaluator.evaluateHealthTransition("app", true, "unhealthy", state, 5000L))
        // recovers, then fails again after cooldown — fires
        assertNull(ThresholdEvaluator.evaluateHealthTransition("app", false, "healthy", state, 6000L))
        assertNotNull(ThresholdEvaluator.evaluateHealthTransition("app", true, "unhealthy", state, 6000L + 1801L))
    }
}
