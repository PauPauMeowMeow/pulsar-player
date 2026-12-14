package dev.pulsar.player

internal fun normalizedArtist(input: String): String? =
    input.trim().takeIf { it.isNotBlank() && it.length <= 240 && it.none(Char::isISOControl) }

internal fun Track.canWriteArtist(): Boolean =
    volume.isNotBlank() && extension.lowercase() in setOf("mp3", "flac", "m4a", "ogg", "opus")

internal fun Track.withArtistState(overrides: Map<String, String>, tagArtists: Map<String, String> = emptyMap()): Track {
    val source = tagArtists[id] ?: sourceArtist
    val display = overrides[id] ?: source
    return if (display == artist && source == sourceArtist) this else copy(artist = display, sourceArtist = source)
}

internal fun remappedArtistKeys(values: Map<String, String>, resolution: Map<String, String>): Map<String, String> =
    if (resolution.isEmpty() || values.isEmpty()) values else values.mapKeys { (id, _) -> resolution[id] ?: id }
