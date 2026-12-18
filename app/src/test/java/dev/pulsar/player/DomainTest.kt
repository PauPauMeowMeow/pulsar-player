package dev.pulsar.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DomainTest {
    private fun track(
        id: String = "content://media/external/audio/media/1",
        name: String = "song.mp3",
        folder: String = "Music/",
        volume: String = "external_primary"
    ) = Track(id, name, "artist", "album", folder, 1000, 10, 1, volume)

    @Test
    fun `edit validation accepts unchanged and real move`() {
        val item = track()
        assertNull(validateEdit(item, "song.mp3", "Music/", emptyList()))
        assertNull(validateEdit(item, "song.mp3", "Music/Rock/Live/", emptyList()))
        assertNull(validateEdit(item, "песня номер один.mp3", "Music/Музыка/", emptyList()))
    }

    @Test
    fun `edit validation preserves extension`() {
        val item = track(name = "song.flac")
        assertNotNull(validateEdit(item, "song.mp3", "Music/", emptyList()))
        assertNotNull(validateEdit(item, "song", "Music/", emptyList()))
        assertNull(validateEdit(item, "song.FLAC", "Music/", emptyList()))
    }

    @Test
    fun `edit validation rejects traversal invalid empty and unsafe names`() {
        val item = track()
        assertNotNull(validateEdit(item, "", "Music/", emptyList()))
        assertNotNull(validateEdit(item, "../song.mp3", "Music/", emptyList()))
        assertNotNull(validateEdit(item, "a/b.mp3", "Music/", emptyList()))
        assertNotNull(validateEdit(item, "bad:name.mp3", "Music/", emptyList()))
        assertNotNull(validateEdit(item, " song.mp3", "Music/", emptyList()))
        assertNotNull(validateEdit(item, "song.mp3 ", "Music/", emptyList()))
        assertNotNull(validateEdit(item, ".hidden.mp3", "Music/", emptyList()))
        assertNotNull(validateEdit(item, "song.mp3", "../Music/", emptyList()))
        assertNotNull(validateEdit(item, "song.mp3", "Music//", emptyList()))
        assertNotNull(validateEdit(item, "song.mp3", "Music", emptyList()))
    }

    @Test
    fun `folder rules allow Download rename but moves only inside Music`() {
        val downloaded = track(folder = "Download/")
        assertNull(validateEdit(downloaded, "renamed.mp3", "Download/", emptyList()))
        assertNull(validateEdit(downloaded, "renamed.mp3", "Music/Incoming/", emptyList()))
        assertEquals(
            R.string.error_choose_music_folder,
            validateEdit(track(), "song.mp3", "Download/", emptyList())
        )
        assertNotNull(validateEdit(track(), "song.mp3", "Music/.hidden/", emptyList()))
        assertNotNull(validateEdit(track(), "song.mp3", "Music/" + "я".repeat(128) + "/", emptyList()))
        assertNotNull(validateEdit(track(), "song .mp3", "Music/", emptyList()))
    }

    @Test
    fun `edit validation enforces utf8 byte limit and allows unicode`() {
        val item = track()
        val tooLong = "я".repeat(128) + ".mp3"
        assertTrue(tooLong.toByteArray(Charsets.UTF_8).size > 255)
        assertNotNull(validateEdit(item, tooLong, "Music/", emptyList()))
        assertNull(validateEdit(item, "Музыка ♪.mp3", "Music/", emptyList()))
    }

    @Test
    fun `collision is case insensitive only in same volume and folder`() {
        val item = track(id = "1")
        val sameVolume = track(id = "2", name = "SONG.mp3")
        val otherVolume = sameVolume.copy(id = "3", volume = "usb")
        val otherFolder = sameVolume.copy(id = "4", folder = "Music/Other/")
        assertNotNull(validateEdit(item, "song.MP3", "Music/", listOf(item, sameVolume)))
        assertNull(validateEdit(item, "song.MP3", "Music/", listOf(item, otherVolume)))
        assertNull(validateEdit(item, "song.MP3", "Music/Other/", listOf(item, sameVolume)))
        assertNotNull(validateEdit(item, "song.MP3", "music/other/", listOf(item, otherFolder)))
    }

    @Test
    fun `saf tracks cannot be physically edited`() {
        assertNotNull(validateEdit(track(volume = ""), "song.mp3", "Music/", emptyList()))
    }

    @Test
    fun `playlist names are unique case insensitive and membership ordered`() {
        val playlists = listOf(Playlist("1", "Вечер", listOf("a")))
        assertNotNull(normalizedUniquePlaylistName("вечер", playlists))
        assertNull(normalizedUniquePlaylistName("Дорога", playlists))
        assertNull(normalizedUniquePlaylistName("Вечер 2", playlists, ignoreId = "1"))
        assertEquals(listOf("a", "b"), membershipToggled(listOf("a"), "b", true))
        assertEquals(listOf("a"), membershipToggled(listOf("a"), "a", true))
        assertEquals(listOf("a", "c"), membershipToggled(listOf("a", "b", "c"), "b", false))
    }

    @Test
    fun `automatic playback transitions honor repeat`() {
        assertEquals(1, QueueRules.autoAdvance(3, 0, Loop.OFF))
        assertEquals(null, QueueRules.autoAdvance(3, 2, Loop.OFF))
        assertEquals(0, QueueRules.autoAdvance(3, 2, Loop.ALL))
        assertEquals(2, QueueRules.autoAdvance(3, 2, Loop.ONE))
        assertEquals(Loop.ALL, QueueRules.nextLoop(Loop.OFF))
        assertEquals(Loop.ONE, QueueRules.nextLoop(Loop.ALL))
        assertEquals(Loop.OFF, QueueRules.nextLoop(Loop.ONE))
    }

    @Test
    fun `manual controls are independent of repeat one`() {
        assertEquals(0, QueueRules.manualNext(3, 2))
        assertEquals(2, QueueRules.manualNext(3, 1))
        assertEquals(1 to true, QueueRules.manualPrevious(3, 1, 3001))
        assertEquals(0 to false, QueueRules.manualPrevious(3, 1, 1000))
        assertEquals(0 to true, QueueRules.manualPrevious(3, 0, 0))
    }

    @Test
    fun `remove and enqueue preserve active position`() {
        assertEquals(1 to false, QueueRules.removeIndex(4, 2, 1))
        assertEquals(2 to true, QueueRules.removeIndex(4, 2, 2))
        assertEquals(2 to true, QueueRules.removeIndex(4, 3, 3))
        assertEquals(0 to true, QueueRules.removeIndex(1, 0, 0))
        assertEquals(3, QueueRules.insertedIndex(2, 1))
        assertEquals(2, QueueRules.insertedIndex(2, 4))
    }

    @Test
    fun `shuffle keeps current first and unshuffle restores order`() {
        val items = (1..6).map { track(id = it.toString(), name = "$it.mp3") }
        val (shuffled, index) = QueueRules.shuffled(items, 3, Random(7))
        assertEquals(0, index)
        assertEquals(items[3].id, shuffled.first().id)
        assertEquals(items.map { it.id }.toSet(), shuffled.map { it.id }.toSet())
        val (restored, restoredIndex) = QueueRules.restoreOrder(items, shuffled, index)
        assertEquals(items.map { it.id }, restored.map { it.id })
        assertEquals(3, restoredIndex)
        assertFalse(shuffled == items to index)
    }

    @Test
    fun `remove occurrence removes only the selected duplicate`() {
        val first = track(id = "a", name = "a.mp3").copy(added = 1)
        val second = first.copy(added = 2)
        val b = track(id = "b", name = "b.mp3")
        assertEquals(listOf(second, b), QueueRules.removeOccurrence(listOf(first, second, b), "a", 0))
        assertEquals(listOf(first, b), QueueRules.removeOccurrence(listOf(first, second, b), "a", 1))
    }

    @Test
    fun `unshuffle is occurrence aware and does not resurrect removed duplicates`() {
        val a = track(id = "a", name = "a.mp3")
        val b = track(id = "b", name = "b.mp3")

        val removedDuplicate = QueueRules.restoreOrder(listOf(a, a, b), listOf(a, b), 0)
        assertEquals(listOf("a", "b"), removedDuplicate.first.map { it.id })

        val withExtra = QueueRules.restoreOrder(listOf(a, b), listOf(b, a, a), 2)
        assertEquals(listOf("a", "b", "a"), withExtra.first.map { it.id })
        assertEquals(2, withExtra.second)
    }

    @Test
    fun `swiping follows queue order in both directions and wraps`() {
        assertEquals(2, QueueRules.swipeTarget(3, 1, true))
        assertEquals(0, QueueRules.swipeTarget(3, 1, false))
        assertEquals(2, QueueRules.swipeTarget(3, 0, false))
        assertEquals(0, QueueRules.swipeTarget(3, 2, true))
    }

    @Test
    fun `swiping cannot restart a singleton or invalid queue`() {
        assertNull(QueueRules.swipeTarget(1, 0, true))
        assertNull(QueueRules.swipeTarget(1, 0, false))
        assertNull(QueueRules.swipeTarget(0, 0, true))
        assertNull(QueueRules.swipeTarget(3, -1, false))
    }

    @Test
    fun `reorder moves an item across the playlist both ways`() {
        val ids = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), reorderMoved(ids, 0, 2))
        assertEquals(listOf("a", "d", "b", "c"), reorderMoved(ids, 3, 1))
        assertEquals(listOf("d", "a", "b", "c"), reorderMoved(ids, 3, 0))
    }

    @Test
    fun `reorder rejects invalid or unchanged positions`() {
        val ids = listOf("a", "b", "c")
        assertEquals(ids, reorderMoved(ids, 1, 1))
        assertEquals(ids, reorderMoved(ids, -1, 2))
        assertEquals(ids, reorderMoved(ids, 0, 3))
        assertEquals(emptyList<String>(), reorderMoved(emptyList<String>(), 0, 0))
    }

    @Test
    fun `reorder validation requires the same membership`() {
        val ids = listOf("a", "b", "c")
        assertTrue(reorderMatches(ids, listOf("c", "a", "b")))
        assertFalse(reorderMatches(ids, listOf("a", "b")))
        assertFalse(reorderMatches(ids, listOf("a", "b", "x")))
        assertFalse(reorderMatches(ids, listOf("a", "b", "c", "c")))
    }
}