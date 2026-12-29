package com.ahfu.portwatch

import com.ahfu.portwatch.models.KontainerInspectInfo
import com.ahfu.portwatch.repositories.RestartResult.Outcome
import com.ahfu.portwatch.repositories.verifyRestart
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ContainerRestartTest {
    private fun state(start: String?, status: String = "running") =
        KontainerInspectInfo(null, null, false, null, 0, start, status)

    @Test
    fun waitsForNewRunningInstance() = runBlocking {
        val samples = listOf(state("old"), state("old"), state("new", "exited"), state("new")).iterator()
        val result = verifyRestart({ samples.next() }, { 204 }, 0)
        assertEquals(Outcome.RESTARTED, result.outcome)
        assertEquals("new", result.inspect?.startedAt)
    }

    @Test
    fun unchangedStartDoesNotConfirmSuccess() = runBlocking {
        assertEquals(Outcome.UNCONFIRMED, verifyRestart({ state("old") }, { 204 }, 0).outcome)
    }

    @Test
    fun lostResponseAndTransientInspectFailureDoNotRepeatPost() = runBlocking {
        var calls = 0
        var posts = 0
        val result = verifyRestart({
            when (calls++) {
                0 -> state("old")
                1 -> throw SocketTimeoutException()
                else -> state("new")
            }
        }, {
            posts++
            throw SocketTimeoutException()
        }, 0)
        assertEquals(Outcome.RESTARTED, result.outcome)
        assertEquals(1, posts)
    }

    @Test
    fun missingBaselineDoesNotSendRestart() = runBlocking {
        val result = verifyRestart({ state(null) }, { throw AssertionError() }, 0)
        assertEquals(Outcome.INSPECT_FAILED, result.outcome)
    }

    @Test
    fun keepsHttpRejection() = runBlocking {
        val result = verifyRestart({ state("old") }, { 403 }, 0)
        assertEquals(Outcome.REJECTED, result.outcome)
        assertEquals(403, result.httpCode)
    }

    @Test
    fun exitedAfterRestartIsFailure() = runBlocking {
        var sent = false
        val result = verifyRestart({ if (sent) state("new", "exited") else state("old") },
            { sent = true; 204 }, 0)
        assertEquals(Outcome.STOPPED, result.outcome)
    }

    @Test(expected = CancellationException::class)
    fun propagatesCancellation() {
        runBlocking { verifyRestart({ state("old") }, { throw CancellationException() }, 0) }
    }
}
