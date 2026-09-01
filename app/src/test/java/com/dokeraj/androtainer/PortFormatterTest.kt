package com.dokeraj.androtainer

import com.dokeraj.androtainer.models.Port
import com.dokeraj.androtainer.util.PortFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PortFormatterTest {

    private fun port(private_: String, public_: String? = null, type: String = "tcp") =
        Port(privatePort = private_, publicPort = public_, type = type)

    @Test
    fun `no ports renders nothing`() {
        assertNull(PortFormatter.format(emptyList()))
    }

    @Test
    fun `published ports are shown with a leading colon`() {
        assertEquals(":8080", PortFormatter.format(listOf(port("80", "8080"))))
    }

    @Test
    fun `duplicate bindings collapse`() {
        // Docker emits one entry per host address, so the same published port
        // routinely arrives two or three times.
        val ports = listOf(port("80", "8080"), port("80", "8080"), port("80", "8080"))
        assertEquals(":8080", PortFormatter.format(ports))
    }

    @Test
    fun `published ports win over internal ones`() {
        val ports = listOf(port("5432"), port("80", "8080"))
        assertEquals(":8080", PortFormatter.format(ports))
    }

    @Test
    fun `internal only ports still render`() {
        assertEquals("5432", PortFormatter.format(listOf(port("5432"))))
    }

    @Test
    fun `overflow beyond three is summarised`() {
        val ports = listOf(
            port("1", "8080"), port("2", "2283"), port("3", "9000"),
            port("4", "9090"), port("5", "7878"),
        )
        assertEquals(":8080  ·  :2283  ·  :9000  +2", PortFormatter.format(ports))
    }

    @Test
    fun `blank public port counts as unpublished`() {
        assertEquals("5432", PortFormatter.format(listOf(port("5432", ""))))
    }

    @Test
    fun `detailed mapping shows host arrow container with protocol`() {
        val ports = listOf(port("2283", "2283"), port("5432"))
        assertEquals(
            listOf("2283 → 2283/tcp", "5432/tcp"),
            PortFormatter.formatDetailed(ports),
        )
    }
}
