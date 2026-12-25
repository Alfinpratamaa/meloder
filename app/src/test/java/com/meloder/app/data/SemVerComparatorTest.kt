package com.meloder.app.data

import com.meloder.app.data.update.SemVerComparator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SemVerComparatorTest {

    @Test
    fun `compares core versions with optional v prefix`() {
        assertTrue(SemVerComparator.isNewer("v0.2.0", "0.1.0"))
        assertTrue(SemVerComparator.isNewer("1.0.0", "v0.9.9"))
        assertFalse(SemVerComparator.isNewer("v0.1.0", "0.1.0"))
        assertFalse(SemVerComparator.isNewer("0.0.9", "0.1.0"))
        assertEquals(0, SemVerComparator.compare("v1.2.3", "1.2.3"))
    }

    @Test
    fun `handles prerelease precedence per semver`() {
        assertTrue(SemVerComparator.isNewer("1.0.0", "1.0.0-beta.1"))
        assertFalse(SemVerComparator.isNewer("1.0.0-beta.1", "1.0.0"))
        assertTrue(SemVerComparator.isNewer("1.0.0-beta.2", "1.0.0-beta.1"))
        assertTrue(SemVerComparator.isNewer("1.0.0-rc.1", "1.0.0-beta.10"))
    }

    @Test
    fun `ignores malformed version strings safely`() {
        assertNull(SemVerComparator.parse("nightly-latest"))
        assertFalse(SemVerComparator.isNewer("nightly", "0.1.0"))
        assertEquals(0, SemVerComparator.compare("not-a-version", "1.0.0"))
    }
}
