package com.dokeraj.androtainer

import com.dokeraj.androtainer.models.retrofit.PContainerInspectResponse
import com.dokeraj.androtainer.models.retrofit.PContainerStatsResponse
import com.dokeraj.androtainer.models.retrofit.StatsNetworkMapper
import com.dokeraj.androtainer.util.CpuSampleStore
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsNetworkMapperTest {
    private val cpuSamples = CpuSampleStore()
    private val mapper = StatsNetworkMapper(cpuSamples)

    @Test
    fun `maps full inspect payload`() {
        val json = """
        {
          "RestartCount": 4,
          "State": {
            "Status": "exited",
            "OOMKilled": true,
            "ExitCode": 137,
            "StartedAt": "2026-07-15T10:00:00Z",
            "Health": {"Status": "unhealthy", "FailingStreak": 3}
          }
        }
        """.trimIndent()
        val info = mapper.mapInspect(Gson().fromJson(json, PContainerInspectResponse::class.java))

        assertEquals("unhealthy", info.healthStatus)
        assertEquals(3, info.failingStreak)
        assertTrue(info.oomKilled)
        assertEquals(137, info.exitCode)
        assertEquals(4, info.restartCount)
        assertEquals("2026-07-15T10:00:00Z", info.startedAt)
    }

    @Test
    fun `tolerates absent health block and defaults`() {
        val json = """{"State": {"Status": "running", "ExitCode": 0}}"""
        val info = mapper.mapInspect(Gson().fromJson(json, PContainerInspectResponse::class.java))

        assertNull(info.healthStatus)
        assertNull(info.failingStreak)
        assertFalse(info.oomKilled)
        assertEquals(0, info.restartCount)
    }

    /**
     * Docker's `precpu_stats` covers its own ~1s window; the mapper keeps the
     * raw counters so the next read is measured over the poll interval instead.
     */
    @Test
    fun `keeps a cpu baseline per container`() {
        val json = """
        {
          "cpu_stats": {
            "cpu_usage": {"total_usage": 2000},
            "system_cpu_usage": 50000,
            "online_cpus": 4
          },
          "precpu_stats": {
            "cpu_usage": {"total_usage": 1800},
            "system_cpu_usage": 49000
          },
          "memory_stats": {"usage": 1048576, "limit": 2097152, "stats": {}}
        }
        """.trimIndent()
        val dto = Gson().fromJson(json, PContainerStatsResponse::class.java)

        assertNull(cpuSamples.previous("abc"))
        mapper.mapStats("abc", dto)

        val sample = cpuSamples.previous("abc")
        assertNotNull(sample)
        assertEquals(2000L, sample!!.totalUsage)
        assertEquals(50000L, sample.systemUsage)
        assertEquals(4, sample.onlineCpus)
        // Another container's reads must not be measured against this one.
        assertNull(cpuSamples.previous("def"))
    }

    @Test
    fun `forgets containers that are gone`() {
        val json = """
        {
          "cpu_stats": {
            "cpu_usage": {"total_usage": 10},
            "system_cpu_usage": 100,
            "online_cpus": 1
          },
          "precpu_stats": {"cpu_usage": {"total_usage": 5}, "system_cpu_usage": 50},
          "memory_stats": {"usage": 1, "limit": 2, "stats": {}}
        }
        """.trimIndent()
        val dto = Gson().fromJson(json, PContainerStatsResponse::class.java)
        mapper.mapStats("keep", dto)
        mapper.mapStats("drop", dto)

        mapper.retainCpuSamples(setOf("keep"))

        assertNotNull(cpuSamples.previous("keep"))
        assertNull(cpuSamples.previous("drop"))
    }
}
