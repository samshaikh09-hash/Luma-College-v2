package io.github.impostor343.luma

import androidx.compose.ui.graphics.Color
import io.github.impostor343.luma.data.model.AccentPreset
import io.github.impostor343.luma.data.model.ColorMixPreset
import io.github.impostor343.luma.data.model.FontStylePreset
import io.github.impostor343.luma.domain.SubjectVisuals
import io.github.impostor343.luma.ui.theme.refinedAccentTriple
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LumaBugfixAndPolicyTest {

    @Test
    fun subjectVisuals_andExpandedThemePresetsResolveCleanly() {
        assertEquals("", SubjectVisuals.optionForKey("nonexistent").key)
        assertEquals("code", SubjectVisuals.optionForKey("CODE").key)
        assertEquals(Color.White, SubjectVisuals.resolveIconTint("", Color(0xFF1E293B)))
        assertEquals(Color(0xFF111318), SubjectVisuals.resolveIconTint("", Color(0xFFFEF08A)))
        assertEquals(Color(0xFFFEF08A), SubjectVisuals.resolveIconTint("#FEF08A", Color(0xFF1E293B)))

        assertTrue(AccentPreset.entries.size >= 12)
        assertTrue(FontStylePreset.entries.size >= 13)
        assertTrue(ColorMixPreset.entries.size >= 22)
        AccentPreset.entries.forEach { preset ->
            assertNotNull(refinedAccentTriple(preset, isDark = false))
            assertNotNull(refinedAccentTriple(preset, isDark = true))
        }
    }
}
