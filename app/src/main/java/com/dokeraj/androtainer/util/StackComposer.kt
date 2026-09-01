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
 * `docker run`) carry no such label and are bucketed under "(no stack)" rather
 * than silently dropped - on a real host that is a meaningful slice of them.
 */
object StackComposer {

    const val NO_STACK_KEY = "\u0000none"

    fun compose(
        stacks: List<Stack>,
        containers: List<Kontainer>,
        noStackLabel: String,
    ): List<StackWithContainers> {
        val byProject: Map<String, List<Kontainer>> =
            containers.groupBy { it.stackName?.lowercase()?.takeIf { p -> p.isNotBlank() } ?: NO_STACK_KEY }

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
            .filter { it != NO_STACK_KEY && it !in knownNames }
            .sorted()
            .map { StackWithContainers(null, it, byProject[it].orEmpty()) }

        val unlabelled = byProject[NO_STACK_KEY].orEmpty()
        val noStack = if (unlabelled.isEmpty()) emptyList()
        else listOf(StackWithContainers(null, noStackLabel, unlabelled))

        return known.sortedBy { it.name.lowercase() } + orphanProjects + noStack
    }
}
