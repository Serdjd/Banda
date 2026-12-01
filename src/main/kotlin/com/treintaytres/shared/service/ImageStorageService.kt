package com.treintaytres.shared.service

import com.treintaytres.auth.exceptions.InvalidRequestException
import jakarta.persistence.EntityNotFoundException
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.nio.charset.StandardCharsets.US_ASCII
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.nio.file.Paths
import java.util.UUID

/**
 * The only place member images touch the disk (S9).
 *
 * Three properties are deliberate and none of them is negotiable at the call site:
 *
 * 1. **The root is configuration.** The path comes from `spring.app.storage.images-root`, which a
 *    deployment points at the volume it mounts. No absolute path is baked in, because the
 *    repository carries no Dockerfile and no compose file in which to declare the volume:
 *    the configurability is the whole repository-side requirement.
 * 2. **The name is generated.** No method here accepts a client-provided file name, so a
 *    `../` in an upload cannot reach the filesystem by construction rather than by being
 *    sanitised. Every stored name is a fresh UUID plus an extension taken from the sniffed
 *    content type, which is also why the same image uploaded twice lands twice: the name
 *    says nothing about the uploader.
 * 3. **The bytes decide.** A declared content type that is not an image type is refused,
 *    but the accepted format and the stored extension come from the file's own signature:
 *    a text file named `.png` and announced as `image/png` is still not an image.
 *
 * The value returned to the caller is the path relative to the root — the same shape
 * `person.photo_url` stores — and never an absolute path or a URL: profiles are not public,
 * so there is nothing for a public URL to point at.
 */
@Service
class ImageStorageService(
    @param:Value("\${spring.app.storage.images-root}") private val imagesRoot: String
) {

    private val root: Path = Paths.get(imagesRoot).toAbsolutePath().normalize()

    /**
     * Stores an image and answers where it landed, relative to the root.
     *
     * Validation runs in full before the first byte is written, so a rejected upload leaves
     * the disk exactly as it found it: no directory, no file, and nothing for a caller to
     * clean up afterwards.
     */
    fun store(bytes: ByteArray, declaredContentType: String?): StoredImage {

        if (bytes.isEmpty()) throw InvalidRequestException("The uploaded image is empty")

        if (bytes.size > MAX_BYTES) {
            throw InvalidRequestException(
                "The image is too large: ${bytes.size} bytes exceeds the maximum of " +
                    "$MAX_BYTES bytes ($MAX_SIZE_LABEL)"
            )
        }

        // The signature is the authority. The declared type is only a claim, and the one
        // case where it matters — an announced image that is not one — is this one.
        val type = sniff(bytes) ?: throw InvalidRequestException(
            "The uploaded file is not a JPEG, PNG or WebP image: its bytes match none of those formats" +
                declaredTypeSuffix(declaredContentType)
        )

        requireSupportedDeclaredType(declaredContentType)

        val relativePath = "$PHOTO_DIRECTORY/${UUID.randomUUID()}.${type.extension}"
        val target = root.resolve(relativePath)
        Files.createDirectories(root.resolve(PHOTO_DIRECTORY))
        Files.write(target, bytes)

        return StoredImage(relativePath, type.contentType, bytes.size.toLong())
    }

    /**
     * Reads a stored image back, with the content type its extension was minted for.
     *
     * A path that resolves outside the root, or a file that is no longer there, is answered
     * as an absent resource rather than served: the caller asked for a photo and there is
     * none, and neither case may expose anything else on the filesystem.
     */
    fun read(relativePath: String): StoredImageContent {

        val path = resolveWithinRoot(relativePath)
            ?: throw EntityNotFoundException("The stored photo is not available")

        if (!Files.isRegularFile(path)) throw EntityNotFoundException("The stored photo is not available")

        val contentType = imageTypeOf(path)?.contentType
            ?: throw EntityNotFoundException("The stored photo is not available")

        return StoredImageContent(Files.readAllBytes(path), contentType)
    }

    /**
     * Removes a stored image, and nothing else.
     *
     * A path outside the root removes nothing at all; deleting is the one operation where a
     * wrong path would be destructive, so it is a no-op rather than an error: the only
     * producer of these paths is [store], and a missing file is already the desired state.
     */
    fun delete(relativePath: String) {
        resolveWithinRoot(relativePath)?.let { Files.deleteIfExists(it) }
    }

    /**
     * The one place a stored path becomes a filesystem path, which is why there is only one
     * of them: `photo_url` is read back from the database, and a stored value that someone
     * edited must not be able to read or delete `/etc/passwd`.
     */
    private fun resolveWithinRoot(relativePath: String): Path? {
        val resolved = try {
            root.resolve(relativePath).normalize()
        } catch (e: InvalidPathException) {
            return null
        }

        return resolved.takeIf { it != root && it.startsWith(root) }
    }

    private fun requireSupportedDeclaredType(declaredContentType: String?) {
        val declared = normalizedType(declaredContentType) ?: return
        if (declared in UNSPECIFIC_TYPES) return

        if (declared !in SUPPORTED_CONTENT_TYPES) {
            throw InvalidRequestException(
                "Unsupported image content type '$declared': only $SUPPORTED_NAMES are accepted"
            )
        }
    }

    private fun declaredTypeSuffix(declaredContentType: String?): String {
        val declared = normalizedType(declaredContentType) ?: return ""
        return " (it declares '$declared')"
    }

    /** Strips parameters and normalises case: `Image/PNG; charset=binary` is `image/png`. */
    private fun normalizedType(declaredContentType: String?): String? =
        declaredContentType?.substringBefore(';')?.trim()?.lowercase()?.takeIf(String::isNotEmpty)

    private fun imageTypeOf(path: Path): ImageType? {
        val extension = path.fileName.toString().substringAfterLast('.', "").lowercase()

        return ImageType.entries.firstOrNull { it.extension == extension }
    }

    /**
     * Recognises the three accepted formats by signature. Deliberately a signature check and
     * not a decoder: the question this answers is "is this an image at all", and a decoder
     * would add a dependency and an attack surface for no answer the caller needs.
     */
    private fun sniff(bytes: ByteArray): ImageType? = when {
        startsWith(bytes, PNG_SIGNATURE, 0) -> ImageType.PNG
        startsWith(bytes, JPEG_SIGNATURE, 0) -> ImageType.JPEG
        startsWith(bytes, RIFF_SIGNATURE, 0) && startsWith(bytes, WEBP_SIGNATURE, 8) -> ImageType.WEBP
        else -> null
    }

    private fun startsWith(bytes: ByteArray, signature: ByteArray, offset: Int): Boolean =
        bytes.size >= offset + signature.size &&
            signature.indices.all { bytes[offset + it] == signature[it] }

    private enum class ImageType(val extension: String, val contentType: String) {
        JPEG("jpg", "image/jpeg"),
        PNG("png", "image/png"),
        WEBP("webp", "image/webp")
    }

    companion object {
        /** The largest accepted upload, in bytes. Also used in the rejection message. */
        const val MAX_BYTES: Long = 5L * 1024 * 1024

        /** The same limit as the caller is told about it. */
        const val MAX_SIZE_LABEL: String = "5 MB"

        /** Stored images live in one directory under the root, never at the root itself. */
        const val PHOTO_DIRECTORY: String = "photos"

        private val SUPPORTED_CONTENT_TYPES = setOf(
            "image/jpeg",
            "image/jpg",
            "image/png",
            "image/webp"
        )

        /**
         * A client that could not identify its upload is not claiming anything, so there is
         * nothing to contradict; the bytes are then the only evidence and they are enough.
         */
        private val UNSPECIFIC_TYPES = setOf("application/octet-stream")

        private val SUPPORTED_NAMES = "JPEG, PNG and WebP"

        private val PNG_SIGNATURE = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
        )
        private val JPEG_SIGNATURE = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
        private val RIFF_SIGNATURE = "RIFF".toByteArray(US_ASCII)
        private val WEBP_SIGNATURE = "WEBP".toByteArray(US_ASCII)
    }
}

/** A stored image: the relative path, the content type its extension implies, and its size. */
data class StoredImage(val relativePath: String, val contentType: String, val size: Long)

/** An image read back from disk: the bytes and the content type to answer with. */
data class StoredImageContent(val bytes: ByteArray, val contentType: String)
