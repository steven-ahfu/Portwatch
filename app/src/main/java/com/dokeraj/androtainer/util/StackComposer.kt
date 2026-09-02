package com.dokeraj.androtainer.util

import com.dokeraj.androtainer.models.Kontainer
import com.dokeraj.androtainer.models.Stack
import com.dokeraj.androtainer.models.StackWithContainers

/**
 * Joins Portainer stacks to their containers.
 *
 * Portainer's stack object carries no container list; the only link is the
 * com.docker.compose.project label, matched case-insensitively against the stack
 * name. Containers started outside Compose (Portainer itself, one-off
 * `docker run`) carry no such label and are simply not stacks - they belong to
 * the container list, and bucketing them into a fake "(no stack)" row only put a
 * thing that cannot be redeployed, opened or reasoned about on a stacks screen.
 */
object StackComposer {

    fun compose(
        stacks: List<Stack>,
        containers: List<Kontainer>,
    ): List<StackWithContainers> {
        val byProject: Map<String, List<Kontainer>> = containers
            .filter { !it.stackName.isNullOrBlank() }
            .groupBy { it.stackName!!.lowercase() }

        val known = stacks.map { stack ->
            StackWithContainers(
                stack = stack,
                name = stack.name,
                containers = byProject[stack.name.lowercase()].orEmpty(),
            )
        }

        // Compose projects present on the host that Portainer has no stack for -
        // e.g. brought up with docker compose directly rather than through it.
        val knownNames = stacks.map { it.name.lowercase() }.toSet()
        val orphanProjects = byProject.keys
            .filter { it !in knownNames }
            .sorted()
            .map { StackWithContainers(null, it, byProject[it].orEmpty()) }

        return known.sortedBy { it.name.lowercase() } + orphanProjects
    }
}
