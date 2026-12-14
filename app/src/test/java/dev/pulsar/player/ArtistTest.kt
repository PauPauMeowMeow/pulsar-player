package dev.pulsar.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistTest {
    private fun track(
        id: String = "content://media/external/audio/media/1",
        name: String = "song.mp3",
        artist: String = "Source Artist",
        volume: String = "external_primary"
    ) = Track(id, name, artist, "album", "Music/", 1000L, 10L, 1L, volume)

    @Test
    fun `artist normalization trims unicode and rejects blank control and long values`() {
        assertEquals("Мой Артист ♪", normalizedArtist("  Мой Артист ♪  "))
        assertNull(normalizedArtist("   "))
        assertNull(normalizedArtist("bad\u0007artist"))
        assertNull(normalizedArtist("x".repeat(241)))
        assertEquals("x".repeat(240), normalizedArtist("x".repeat(240)))
    }

    @Test
    fun `overrides are scoped by id even when names match`() {
        val first = track(id = "one", name = "same.mp3")
        val second = track(id = "two", name = "same.mp3")
        val overrides = mapOf("one" to "First Artist")
        assertEquals("First Artist", first.withArtistState(overrides).artist)
        assertEquals("Source Artist", second.withArtistState(overrides).artist)
        assertNotEquals(first.withArtistState(overrides).artist, second.withArtistState(overrides).artist)
    }

    @Test
    fun `local override and reset preserve source and unrelated fields`() {
        val original = track().copy(album = "Original Album", durationMs = 1234L)
        val effective = original.withArtistState(mapOf(original.id to "Local Artist"))
        assertEquals("Local Artist", effective.artist)
        assertEquals("Source Artist", effective.sourceArtist)
        assertEquals("Original Album", effective.album)
        assertEquals(1234L, effective.durationMs)
        val reset = effective.withArtistState(emptyMap())
        assertEquals("Source Artist", reset.artist)
        assertEquals("Source Artist", reset.sourceArtist)
        assertEquals("Original Album", reset.album)
    }

    @Test
    fun `rename and move keep override when media id is unchanged`() {
        val original = track()
        val moved = original.copy(name = "renamed.mp3", folder = "Music/Moved/")
        val effective = moved.withArtistState(mapOf(original.id to "Stable Artist"))
        assertEquals(original.id, moved.id)
        assertEquals("Stable Artist", effective.artist)
    }

    @Test
    fun `tag eligibility requires indexed supported audio`() {
        assertTrue(track().canWriteArtist())
        assertTrue(track(name = "song.flac").canWriteArtist())
        assertTrue(track(name = "song.m4a").canWriteArtist())
        assertTrue(track(name = "song.ogg").canWriteArtist())
        assertTrue(track(name = "song.opus").canWriteArtist())
        assertFalse(track(volume = "").canWriteArtist())
        assertFalse(track(name = "song.wav").canWriteArtist())
        assertFalse(track(name = "song.aac").canWriteArtist())
    }

    @Test
    fun `artist keys remap across saf and mediastore identities`() {
        val saf = "content://com.android.providers.media.documents/document/audio%3A10"
        val media = "content://media/external/audio/media/10"
        val values = mapOf(saf to "Aliased Artist")
        assertEquals(mapOf(media to "Aliased Artist"), remappedArtistKeys(values, mapOf(saf to media)))
        assertEquals(values, remappedArtistKeys(values, emptyMap()))
    }
}
