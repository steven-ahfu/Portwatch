package com.dokeraj.androtainer

import com.dokeraj.androtainer.models.ContainerStateType
import com.dokeraj.androtainer.models.HealthState
import com.dokeraj.androtainer.models.HostConfig
import com.dokeraj.androtainer.models.Kontainer
import com.dokeraj.androtainer.models.MaintainerInfo
import com.dokeraj.androtainer.models.Stack
import com.dokeraj.androtainer.models.StackSortField
import com.dokeraj.androtainer.models.StackStateFilter
import com.dokeraj.androtainer.models.StackWithContainers
import com.dokeraj.androtainer.util.StackListOrganizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StackListOrganizerTest {

    private fun container(
        name: String,
        state: ContainerStateType = ContainerStateType.RUNNING,
        health: HealthState = HealthState.NONE,
    ) = Kontainer(
        id = name,
        name = name,
        status = "Up 1 hour",
        state = state,
        created = 0L,
        pulledImage = "img",
        maintainerInfo = MaintainerInfo(null, null),
        hostConfig = HostConfig("bridge"),
        mounts = emptyList(),
        ports = emptyList(),
        stackName = null,
        health = health,
    )

    private fun stack(name: String, active: Boolean = true, updated: Long = 0L) = Stack(
        id = name.hashCode(), name = name, endpointId = 2, isActive = active, isSwarm = false,
        gitUrl = null, gitBranch = null, gitCredentialId = 0, updateDate = updated,
        env = emptyList())

    private fun group(
        name: String,
        containers: List<Kontainer>,
        managed: Boolean = true,
        active: Boolean = true,
        updated: Long = 0L,
    ) = StackWithContainers(
        stack = if (managed) stack(name, active, updated) else null,
        name = name,
        containers = containers)

    private fun names(list: List<StackWithContainers>) = list.map { it.name }

    /* --------------------------------- filtering -------------------------------- */

    @Test
    fun `no filter keeps everything`() {
        val list = listOf(group("a", listOf(container("a1"))), group("b", emptyList()))
        assertEquals(2, StackListOrganizer.filter(list, emptySet(), null).size)
    }

    @Test
    fun `running only keeps fully-running stacks`() {
        val list = listOf(
            group("all-up", listOf(container("x"), container("y"))),
            group("half-up", listOf(container("x"), container("y", ContainerStateType.EXITED))),
            group("down", listOf(container("x", ContainerStateType.EXITED))))

        val result = StackListOrganizer.filter(list, setOf(StackStateFilter.RUNNING), null)
        assertEquals(listOf("all-up"), names(result))
    }

    @Test
    fun `partial and stopped are distinct buckets`() {
        val list = listOf(
            group("half-up", listOf(container("x"), container("y", ContainerStateType.EXITED))),
            group("down", listOf(container("x", ContainerStateType.EXITED))))

        assertEquals(listOf("half-up"),
            names(StackListOrganizer.filter(list, setOf(StackStateFilter.PARTIAL), null)))
        assertEquals(listOf("down"),
            names(StackListOrganizer.filter(list, setOf(StackStateFilter.STOPPED), null)))
    }

    /**
     * Unhealthy is additive, not exclusive: a stack that is up but sick belongs
     * to both RUNNING and UNHEALTHY, and picking either has to surface it.
     */
    @Test
    fun `an unhealthy stack matches both its state and unhealthy`() {
        val list = listOf(group("sick",
            listOf(container("x", health = HealthState.UNHEALTHY))))

        assertEquals(1, StackListOrganizer.filter(list, setOf(StackStateFilter.RUNNING), null).size)
        assertEquals(1,
            StackListOrganizer.filter(list, setOf(StackStateFilter.UNHEALTHY), null).size)
    }

    @Test
    fun `inactive and unmanaged are their own buckets`() {
        val list = listOf(
            group("paused", listOf(container("x")), active = false),
            group("handrolled", listOf(container("y")), managed = false),
            group("normal", listOf(container("z"))))

        assertEquals(listOf("paused"),
            names(StackListOrganizer.filter(list, setOf(StackStateFilter.INACTIVE), null)))
        assertEquals(listOf("handrolled"),
            names(StackListOrganizer.filter(list, setOf(StackStateFilter.UNMANAGED), null)))
    }

    @Test
    fun `multiple selections combine with or`() {
        val list = listOf(
            group("all-up", listOf(container("x"))),
            group("down", listOf(container("y", ContainerStateType.EXITED))),
            group("half-up", listOf(container("a"), container("b", ContainerStateType.EXITED))))

        val result = StackListOrganizer.filter(
            list, setOf(StackStateFilter.RUNNING, StackStateFilter.STOPPED), null)
        assertEquals(setOf("all-up", "down"), names(result).toSet())
    }

    @Test
    fun `a stack with no containers matches no state bucket`() {
        val list = listOf(group("empty", emptyList()))
        StackStateFilter.entries
            .filterNot { it == StackStateFilter.INACTIVE || it == StackStateFilter.UNMANAGED }
            .forEach { f ->
                assertTrue("$f should not match an empty stack",
                    StackListOrganizer.filter(list, setOf(f), null).isEmpty())
            }
    }

    /* ---------------------------------- search ---------------------------------- */

    @Test
    fun `search matches a substring of the name`() {
        val list = listOf(group("immich", emptyList()), group("komga", emptyList()))
        assertEquals(listOf("immich"),
            names(StackListOrganizer.filter(list, emptySet(), "mmi")))
    }

    @Test
    fun `search combines with the state filter`() {
        val list = listOf(
            group("immich", listOf(container("x"))),
            group("immich-old", listOf(container("y", ContainerStateType.EXITED))))

        val result = StackListOrganizer.filter(
            list, setOf(StackStateFilter.RUNNING), "immich")
        assertEquals(listOf("immich"), names(result))
    }

    /* ----------------------------------- sort ----------------------------------- */

    @Test
    fun `name sorts case-insensitively and reverses`() {
        val list = listOf(group("Zulu", emptyList()), group("alpha", emptyList()))

        assertEquals(listOf("alpha", "Zulu"),
            names(StackListOrganizer.sort(list, StackSortField.NAME, true)))
        assertEquals(listOf("Zulu", "alpha"),
            names(StackListOrganizer.sort(list, StackSortField.NAME, false)))
    }

    @Test
    fun `container count sorts by size`() {
        val list = listOf(
            group("big", listOf(container("a"), container("b"), container("c"))),
            group("small", listOf(container("d"))))

        assertEquals(listOf("small", "big"),
            names(StackListOrganizer.sort(list, StackSortField.CONTAINERS, true)))
        assertEquals(listOf("big", "small"),
            names(StackListOrganizer.sort(list, StackSortField.CONTAINERS, false)))
    }

    @Test
    fun `running count ignores stopped members`() {
        val list = listOf(
            group("mostly-down", listOf(
                container("a"), container("b", ContainerStateType.EXITED),
                container("c", ContainerStateType.EXITED))),
            group("all-up", listOf(container("d"), container("e"))))

        assertEquals(listOf("all-up", "mostly-down"),
            names(StackListOrganizer.sort(list, StackSortField.RUNNING, false)))
    }

    /**
     * An unmanaged compose project has no deploy timestamp at all. Sorting it as
     * though it deployed at the epoch would put it first on "oldest deploy",
     * claiming something the app does not know.
     */
    @Test
    fun `stacks with no deploy date stay last in both directions`() {
        val list = listOf(
            group("unknown", emptyList(), managed = false),
            group("old", emptyList(), updated = 1_000L),
            group("new", emptyList(), updated = 9_000L))

        assertEquals(listOf("old", "new", "unknown"),
            names(StackListOrganizer.sort(list, StackSortField.UPDATED, true)))
        assertEquals(listOf("new", "old", "unknown"),
            names(StackListOrganizer.sort(list, StackSortField.UPDATED, false)))
    }

    @Test
    fun `ties fall back to name so the order never shuffles between renders`() {
        val list = listOf(
            group("charlie", listOf(container("a"))),
            group("alpha", listOf(container("b"))),
            group("bravo", listOf(container("c"))))

        assertEquals(listOf("alpha", "bravo", "charlie"),
            names(StackListOrganizer.sort(list, StackSortField.CONTAINERS, true)))
    }
}
