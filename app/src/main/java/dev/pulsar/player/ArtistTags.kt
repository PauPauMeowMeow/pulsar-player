package dev.pulsar.player

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.kyant.taglib.Picture
import com.kyant.taglib.TagLib
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

internal class ArtistEditException(message: String, cause: Throwable? = null) : Exception(message, cause)

internal data class StagedArtistEdit(
    val backup: File,
    val staged: File,
    val originalHash: String,
    val stagedHash: String
)

internal object ArtistTags {
    val writeMutex = Mutex()

    private fun File.tagFd(mode: Int = ParcelFileDescriptor.MODE_READ_ONLY): Int =
        ParcelFileDescriptor.open(this, mode).detachFd()

    suspend fun prepare(context: Context, uri: Uri, extension: String, artist: String, expectedSize: Long): StagedArtistEdit =
        withContext(Dispatchers.IO) {
            val dir = context.noBackupFilesDir
            if (expectedSize > 0L && dir.usableSpace < expectedSize * 2L + 2L * 1024L * 1024L) {
                throw ArtistEditException(context.localizedString(R.string.not_enough_space_backup))
            }
            val suffix = extension.ifBlank { "audio" }
            val token = UUID.randomUUID().toString()
            val backup = File(dir, "artist-backup-$token.$suffix")
            val staged = File(dir, "artist-staged-$token.$suffix")
            try {
                val copied = copyUriToFile(context, uri, backup)
                if (copied.bytes <= 0L) throw ArtistEditException(context.localizedString(R.string.source_read_failed))
                if (dir.usableSpace < copied.bytes + 1024L * 1024L) {
                    throw ArtistEditException(context.localizedString(R.string.not_enough_space_staged))
                }
                copyFile(backup, staged)
                verifyTaggedCopy(context, staged, artist)
                StagedArtistEdit(
                    backup = backup,
                    staged = staged,
                    originalHash = copied.sha256,
                    stagedHash = sha256(staged)
                )
            } catch (e: CancellationException) {
                backup.delete()
                staged.delete()
                throw e
            } catch (e: ArtistEditException) {
                backup.delete()
                staged.delete()
                throw e
            } catch (e: LinkageError) {
                backup.delete()
                staged.delete()
                throw ArtistEditException(context.localizedString(R.string.taglib_unavailable), e)
            } catch (e: Exception) {
                backup.delete()
                staged.delete()
                throw ArtistEditException(context.localizedString(R.string.unsupported_tag_format), e)
            }
        }

    suspend fun originalHash(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        hashUri(context, uri)
    }

    suspend fun commit(context: Context, uri: Uri, edit: StagedArtistEdit) {
        withContext(NonCancellable + Dispatchers.IO) {
            try {
                writeFileToUri(context, uri, edit.staged)
                if (hashUri(context, uri) != edit.stagedHash) {
                    throw IOException(context.localizedString(R.string.staged_hash_mismatch))
                }
                edit.staged.delete()
                edit.backup.delete()
            } catch (error: Exception) {
                val rollbackError = try {
                    writeFileToUri(context, uri, edit.backup)
                    if (hashUri(context, uri) != edit.originalHash) {
                        throw IOException(context.localizedString(R.string.rollback_hash_mismatch))
                    }
                    null
                } catch (rollback: Exception) {
                    rollback
                }
                if (rollbackError == null) {
                    edit.staged.delete()
                    edit.backup.delete()
                    throw ArtistEditException(context.localizedString(R.string.write_failed_restored), error)
                }
                throw ArtistEditException(
                    context.localizedString(R.string.write_failed_backup, edit.backup.name),
                    rollbackError
                )
            }
        }
    }

    fun cancelPrepared(edit: StagedArtistEdit?) {
        edit?.staged?.delete()
        edit?.backup?.delete()
    }

    private fun verifyTaggedCopy(context: Context, staged: File, artist: String) {
        val beforeMetadata = requireNotNull(TagLib.getMetadata(staged.tagFd(), readPictures = false))
        val beforeAudio = requireNotNull(TagLib.getAudioProperties(staged.tagFd()))
        val beforePictures = pictureSignatures(TagLib.getPictures(staged.tagFd()))
        val properties = HashMap(beforeMetadata.propertyMap).apply { put("ARTIST", arrayOf(artist)) }
        if (!TagLib.savePropertyMap(staged.tagFd(ParcelFileDescriptor.MODE_READ_WRITE), properties)) {
            throw ArtistEditException(context.localizedString(R.string.taglib_save_failed))
        }
        val afterMetadata = requireNotNull(TagLib.getMetadata(staged.tagFd(), readPictures = false))
        val afterAudio = requireNotNull(TagLib.getAudioProperties(staged.tagFd()))
        val afterPictures = pictureSignatures(TagLib.getPictures(staged.tagFd()))
        if (afterMetadata.propertyMap["ARTIST"]?.singleOrNull() != artist) {
            throw ArtistEditException(context.localizedString(R.string.artist_verify_failed))
        }
        if (beforeAudio.length != afterAudio.length || beforeAudio.sampleRate != afterAudio.sampleRate || beforeAudio.channels != afterAudio.channels) {
            throw ArtistEditException(context.localizedString(R.string.audio_properties_changed))
        }
        if (propertiesWithoutArtist(beforeMetadata.propertyMap) != propertiesWithoutArtist(afterMetadata.propertyMap)) {
            throw ArtistEditException(context.localizedString(R.string.other_tags_changed))
        }
        if (beforePictures != afterPictures) throw ArtistEditException(context.localizedString(R.string.cover_changed))
    }

    private fun propertiesWithoutArtist(map: HashMap<String, Array<String>>): Map<String, List<String>> =
        map.entries
            .filter { !it.key.equals("ARTIST", ignoreCase = true) }
            .associate { it.key.uppercase() to it.value.toList() }

    private fun pictureSignatures(pictures: Array<Picture>): List<List<Any?>> =
        pictures.map { picture ->
            listOf(
                sha256(picture.data),
                picture.description,
                picture.pictureType,
                picture.mimeType
            )
        }

    private data class CopiedFile(val bytes: Long, val sha256: String)

    private fun copyUriToFile(context: Context, uri: Uri, target: File): CopiedFile {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException(context.localizedString(R.string.file_unreadable))
        val digest = MessageDigest.getInstance("SHA-256")
        var bytes = 0L
        input.use { source ->
            target.outputStream().use { output ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    val read = source.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                    bytes += read
                }
            }
        }
        return CopiedFile(bytes, digest.digest().toHex())
    }

    private fun copyFile(source: File, target: File) {
        source.inputStream().use { input ->
            target.outputStream().use { output -> input.copyTo(output, 128 * 1024) }
        }
    }

    private fun writeFileToUri(context: Context, uri: Uri, source: File) {
        val descriptor = context.contentResolver.openFileDescriptor(uri, "rw")
            ?: throw IOException(context.localizedString(R.string.file_unwritable))
        val output = ParcelFileDescriptor.AutoCloseOutputStream(descriptor)
        try {
            output.channel.position(0)
            source.inputStream().use { input -> input.copyTo(output, 128 * 1024) }
            output.channel.truncate(source.length())
            output.channel.force(true)
            output.flush()
        } finally {
            try {
                output.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun hashUri(context: Context, uri: Uri): String {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException(context.localizedString(R.string.file_unavailable_check))
        val digest = MessageDigest.getInstance("SHA-256")
        input.use { source ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val read = source.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
