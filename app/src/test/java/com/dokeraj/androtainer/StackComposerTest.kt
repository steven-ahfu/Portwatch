package com.dokeraj.androtainer

import com.dokeraj.androtainer.models.ContainerStateType
import com.dokeraj.androtainer.models.HostConfig
import com.dokeraj.androtainer.models.Kontainer
import com.dokeraj.androtainer.models.MaintainerInfo
import com.dokeraj.androtainer.models.Port
import com.dokeraj.androtainer.models.Stack
import com.dokeraj.androtainer.util.StackComposer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StackComposerTest {

    private fun container(
        name: String,
        stack: String? = null,
        state: ContainerStateType = ContainerStateType.RUNNING,
        ports: List<Port> = emptyList(),
        network: String = "bridge",
    ) = Kontainer(
        id = name,
        name = name,
        status = "Up 1 hour",
        state = state,
        created = 0L,
        pulledImage = "img",
        maintainerInfo = MaintainerInfo(null, null),
        hostConfig = HostConfig(network),
        mounts = emptyList(),
        ports = ports,
        stackName = stack,
    )

    private fun stack(id: Int, name: String) = Stack(
        id = id, name = name, endpointId = 2, isActive = true, isSwarm = false,
        gitUrl = null, gitBranch = null, gitCredentialId = 0, updateDate = 0L, env = emptyList())

    @Test
    fun `containers group under their compose project`() {
        val result = StackComposer.compose(
            listOf(stack(1, "immich")),
            listOf(container("immich_server", "immich"), container("immich_pg", "immich")))

        assertEquals(1, result.size)
        assertEquals("immich", result[0].name)
        assertEquals(2, result[0].totalCount)
    }

    @Test
    fun `label match is case-insensitive against the stack name`() {
        val result = StackComposer.compose(
            listOf(stack(1, "Immich")),
            listOf(container("immich_server", "immich")))
        assertEquals(1, result[0].totalCount)
    }

    @Test
    fun `containers with no compose project are left off the stacks list`() {
        val result = StackComposer.compose(
            listOf(stack(1, "immich")),
            listOf(container("immich_server", "immich"), container("portainer")))

        assertEquals(1, result.size)
        assertEquals("immich", result[0].name)
        assertEquals(1, result[0].totalCount)
        assertTrue(result.none { it.containers.any { c -> c.name == "portainer" } })
    }

    @Test
    fun `a blank compose label counts as no stack`() {
        val result = StackComposer.compose(
            emptyList(),
            listOf(container("odd", stack = "   ")))
        assertTrue(result.isEmpty())
    }

    @Test
    fun `compose projects portainer does not manage still appear`() {
        val result = StackComposer.compose(
            emptyList(),
            listOf(container("web", "handrolled")))

        assertEquals(1, result.size)
        assertEquals("handrolled", result[0].name)
        // no Stack object means redeploy is not offered
        assertNull(result[0].stack)
    }

    @Test
    fun `a stack with no running containers reports zero`() {
        val result = StackComposer.compose(
            listOf(stack(1, "komga")),
            listOf(container("komga", "komga", state = ContainerStateType.EXITED)))
        assertEquals(0, result[0].runningCount)
        assertEquals(1, result[0].totalCount)
    }

    @Test
    fun `published ports are aggregated deduplicated and sorted`() {
        val result = StackComposer.compose(
            listOf(stack(1, "immich")),
            listOf(
                container("a", "immich", ports = listOf(
                    Port("2283", "2283", "tcp"), Port("2283", "2283", "tcp"))),
                container("b", "immich", ports = listOf(
                    Port("5432", "5432", "tcp"), Port("80", null, "tcp"))),
            ))

        assertEquals(listOf("2283", "5432"), result[0].publishedPorts)
    }

    @Test
    fun `networks are deduplicated across the stack`() {
        val result = StackComposer.compose(
            listOf(stack(1, "immich")),
            listOf(
                container("a", "immich", network = "immich_default"),
                container("b", "immich", network = "immich_default"),
                container("c", "immich", network = "bridge"),
            ))
        assertEquals(setOf("immich_default", "bridge"), result[0].networks.toSet())
    }

    @Test
    fun `empty input yields no groups`() {
        assertTrue(StackComposer.compose(emptyList(), emptyList()).isEmpty())
    }
}
