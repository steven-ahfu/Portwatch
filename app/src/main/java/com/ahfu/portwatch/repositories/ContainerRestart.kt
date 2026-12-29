package com.ahfu.portwatch.repositories

import com.ahfu.portwatch.models.KontainerInspectInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import retrofit2.HttpException

data class RestartResult(
    val outcome: Outcome,
    val inspect: KontainerInspectInfo? = null,
    val httpCode: Int? = null,
) {
    enum class Outcome { RESTARTED, INSPECT_FAILED, REJECTED, STOPPED, UNCONFIRMED }
}

/** Issue at most one restart. A lost POST response can still mean Docker restarted it. */
internal suspend fun verifyRestart(
    inspect: suspend () -> KontainerInspectInfo,
    restart: suspend () -> Int,
    pollMillis: Long = 1_000L,
): RestartResult {
    val before = try {
        withTimeoutOrNull(15_000L) { inspect().startedAt }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        return RestartResult(RestartResult.Outcome.INSPECT_FAILED, httpCode = (e as? HttpException)?.code())
    }
    if (before.isNullOrBlank()) return RestartResult(RestartResult.Outcome.INSPECT_FAILED)

    val code = try {
        withTimeoutOrNull(155_000L) { restart() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        (e as? HttpException)?.code()
    }
    if (code != null && code in 400..499 && code != 408) {
        return RestartResult(RestartResult.Outcome.REJECTED, httpCode = code)
    }

    var last: KontainerInspectInfo? = null
    var inspectCode: Int? = null
    val verified = withTimeoutOrNull(20_000L) {
        repeat(20) { attempt ->
            if (attempt > 0) delay(pollMillis)
            try {
                val live = inspect()
                last = live
                inspectCode = null
                if (!live.startedAt.isNullOrBlank() && live.startedAt != before && live.status == "running") {
                    return@withTimeoutOrNull live
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                inspectCode = (e as? HttpException)?.code()
            }
        }
        null
    }
    if (verified != null) return RestartResult(RestartResult.Outcome.RESTARTED, verified)
    val outcome = when (last?.status) {
        "exited", "dead" -> RestartResult.Outcome.STOPPED
        else -> RestartResult.Outcome.UNCONFIRMED
    }
    return RestartResult(outcome, last, code?.takeUnless { it == 204 } ?: inspectCode)
}
