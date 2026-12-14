package dev.pulsar.player

import org.junit.Assert.assertEquals
import org.junit.Test

class LanguagesTest {
    @Test
    fun `supported regional system languages use primary language`() {
        assertEquals("ru", effectiveLanguage("", "ru-RU"))
        assertEquals("en", effectiveLanguage("", "en-GB"))
        assertEquals("es", effectiveLanguage("", "es-MX"))
        assertEquals("de", effectiveLanguage("", "de-AT"))
    }

    @Test
    fun `unsupported or blank system languages fall back to english`() {
        assertEquals("en", effectiveLanguage("", "pt-BR"))
        assertEquals("en", effectiveLanguage("", "zh-CN"))
        assertEquals("en", effectiveLanguage("", ""))
    }

    @Test
    fun `override wins over system and empty selection restores automatic`() {
        assertEquals("de", effectiveLanguage("de", "en-US"))
        assertEquals("de", effectiveLanguage("de-AT", "en-US"))
        assertEquals("es", effectiveLanguage("es", "ru-RU"))
        assertEquals("ru", effectiveLanguage("", "ru-RU"))
        assertEquals("en", effectiveLanguage("", "pt-BR"))
    }
}
