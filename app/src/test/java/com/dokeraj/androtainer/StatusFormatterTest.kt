package com.dokeraj.androtainer

import com.dokeraj.androtainer.util.StatusFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StatusFormatterTest {

    @Test
    fun `health suffix is stripped so the chip can own it`() {
        assertEquals("Up 3 hours", StatusFormatter.uptimeLine("Up 3 hours (unhealthy)"))
        assertEquals("Up 2 days", StatusFormatter.uptimeLine("Up 2 days (healthy)"))
        assertEquals("Up 9 seconds", StatusFormatter.uptimeLine("Up 9 seconds (health: starting)"))
    }

    @Test
    fun `status without a health suffix is untouched apart from casing`() {
        assertEquals("Up 12 hours", StatusFormatter.uptimeLine("Up 12 hours"))
        // the exit code moves to the state chip, so the line must not repeat it
        assertEquals("Exited 5 minutes ago", StatusFormatter.uptimeLine("Exited (0) 5 minutes ago"))
        assertEquals("Exited 2 hours ago", StatusFormatter.uptimeLine("Exited (137) 2 hours ago"))
    }

    @Test
    fun `exit code is parsed out of the status string`() {
        assertEquals(137, StatusFormatter.exitCode("Exited (137) 5 minutes ago"))
        assertEquals(0, StatusFormatter.exitCode("Exited (0) 2 hours ago"))
    }

    @Test
    fun `running containers have no exit code`() {
        assertNull(StatusFormatter.exitCode("Up 3 hours (healthy)"))
        assertNull(StatusFormatter.exitCode("Created"))
    }

    @Test
    fun `card stats are compact and locale stable`() {
        assertEquals("CPU 22.9%    MEM 3186 MiB", StatusFormatter.cardStats(22.94, 3186.4))
        assertEquals("CPU 4.2%    MEM 962 MiB", StatusFormatter.cardStats(4.15, 961.6))
    }
}
