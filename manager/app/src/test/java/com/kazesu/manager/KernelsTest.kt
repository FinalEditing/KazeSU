package com.kazesu.manager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KernelsTest {

    @Test
    fun spoofedObsidianUnameResolvesAsGkiUnlessRealConfigHeaderIsPresent() {
        val spoofed = parseKernelVersion("5.15.207-Obsidian")
        assertEquals(KernelVersion(5, 15, 207), spoofed)
        assertTrue(spoofed.isGKI())

        val header = """
            #
            # Automatically generated file; DO NOT EDIT.
            # Linux/arm64 4.14.357 Kernel Configuration
            #
            CONFIG_ARM64=y
        """.trimIndent()
        val real = parseKernelVersionFromProcConfigHeader(header)
        assertEquals(KernelVersion(4, 14, 357), real)
        assertFalse(real!!.isGKI())
        assertTrue(real.isSupported())
    }

    @Test
    fun invalidProcConfigHeaderReturnsNull() {
        assertNull(parseKernelVersionFromProcConfigHeader("# not a kernel config header"))
    }
}
