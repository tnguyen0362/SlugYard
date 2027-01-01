package com.sluggyard.tv.ui.app.details

import org.junit.Assert.assertEquals
import org.junit.Test

class FuseRelatedTest {
    @Test
    fun `titles both sources agree on lead, then each source's best`() {
        val merged = fuseRelated(listOf(listOf("a", "b", "c", "x"), listOf("d", "x", "e")), { it })
        assertEquals("x", merged.first())
        assertEquals(listOf("a", "d", "b"), merged.drop(1).take(3))
        assertEquals(6, merged.size)
    }

    @Test
    fun `one source alone keeps its order`() {
        assertEquals(listOf("a", "b"), fuseRelated(listOf(listOf("a", "b"), emptyList()), { it }))
    }
}
