package com.sluggyard.tv.ui.app.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsSectionTest {
    @Test
    fun `every settings category is shown in exactly one section`() {
        val shown = SettingsSection.entries.flatMap { it.categories }
        assertEquals(SettingsCategory.entries.sorted(), shown.sorted())
    }
}
