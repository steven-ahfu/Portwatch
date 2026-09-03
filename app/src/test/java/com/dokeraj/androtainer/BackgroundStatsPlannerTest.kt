package com.dokeraj.androtainer

import com.dokeraj.androtainer.models.ContainerStateType
import com.dokeraj.androtainer.models.ContainerThreshold
import com.dokeraj.androtainer.models.HealthState
import com.dokeraj.androtainer.models.HostConfig
import com.dokeraj.androtainer.models.Kontainer
import com.dokeraj.androtainer.models.MaintainerInfo
import com.dokeraj.androtainer.util.BackgroundStatsPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackgroundStatsPlannerTest {

    private fun kontainer(
        name: String,
        state: ContainerStateType = ContainerStateType.RUNNING,
    ) = Kontainer(
        id = "id-$name",
        name = name,
        status = "Up 1 hour",
        state = state,
        created = 1_000L,
        pulledImage = "image",
        maintainerInfo = MaintainerInfo(null, null),
        hostConfig = HostConfig("bridge"),
        mounts = emptyList(),
        ports = emptyList(),
        health = HealthState.NONE,
    )

    @Test
    fun `every running container is sampled even without an alert threshold`() {
        val targets = BackgroundStatsPlanner.plan(
            containers = listOf(
                kontainer("watched"),
                kontainer("history-only"),
                kontainer("stopped", ContainerStateType.EXITED),
            ),
            thresholds = listOf(ContainerThreshold("watched", cpuPct = 80.0)),
        )

        assertEquals(listOf("watched", "history-only"), targets.map { it.container.name })
        assertEquals(80.0, targets.first().threshold?.cpuPct)
        assertNull(targets.last().threshold)
    }

    @Test
    fun `threshold matching remains case insensitive`() {
        val target = BackgroundStatsPlanner.plan(
            containers = listOf(kontainer("Postgres")),
            thresholds = listOf(ContainerThreshold("POSTGRES", memMib = 512.0)),
        ).single()

        assertEquals(512.0, target.threshold?.memMib)
    }
}
