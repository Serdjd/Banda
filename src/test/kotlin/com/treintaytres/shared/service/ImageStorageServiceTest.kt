package com.treintaytres.shared.service

import com.treintaytres.auth.exceptions.InvalidRequestException
import jakarta.persistence.EntityNotFoundException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.UUID

/**
 * What the storage service guarantees on its own, without an endpoint in front of it (S9).
 *
 * The three properties asserted here are the ones the whole feature leans on: the name is
 * generated rather than sanitised, the bytes decide the format, and nothing can be written
 * or read outside the configured root. A path is exercised against a directory *next to*
 * the root, so "inside the root" is a real boundary and not a claim.
 */
class ImageStorageServiceTest {

    @TempDir
    lateinit var base: Path

    private lateinit var root: Path
    private lateinit var storage: ImageStorageService

    @BeforeEach
    fun setUp() {
        root = base.resolve("images")
        storage = ImageStorageService(root.toString())
    }

    @Test
    fun `each accepted format is stored with the extension and content type of its bytes`() {
        listOf(
            png() to ("png" to "image/png"),
            jpeg() to ("jpg" to "image/jpeg"),
            webp() to ("webp" to "image/webp")
        ).forEach { (bytes, expected) ->
            val (extension, contentType) = expected

            val stored = storage.store(bytes, null)

            assertEquals(contentType, stored.contentType)
            assertEquals(bytes.size.toLong(), stored.size)
            assertTrue(
                stored.relativePath.matches(Regex("photos/[0-9a-f-]{36}\\.$extension")),
                "unexpected stored name ${stored.relativePath}"
            )
            assertTrue(Files.isRegularFile(root.resolve(stored.relativePath)), "file was not written under the root")
            assertTrue(Files.readAllBytes(root.resolve(stored.relativePath)).contentEquals(bytes))
        }
    }

    @Test
    fun `the stored name is a generated uuid and carries nothing from the caller`() {
        val stored = storage.store(png(), "image/png")

        val name = stored.relativePath.substringAfterLast('/').substringBeforeLast('.')
        // Throws unless the name is a UUID: the name cannot be chosen, only generated.
        UUID.fromString(name)
        assertFalse(stored.relativePath.contains("member"), "the name must not be derived from the member")
    }

    @Test
    fun `a declared content type that is not an image is rejected`() {
        val thrown = assertThrows(InvalidRequestException::class.java) {
            storage.store(png(), "text/plain")
        }

        assertTrue(thrown.message!!.contains("text/plain"), thrown.message)
        assertTrue(thrown.message!!.contains("JPEG, PNG and WebP"), thrown.message)
        assertFalse(Files.exists(root), "a rejected upload must not create the storage root")
    }

    @Test
    fun `the bytes decide, so a text file announced as an image is rejected`() {
        val thrown = assertThrows(InvalidRequestException::class.java) {
            storage.store("this is not an image".toByteArray(), "image/png")
        }

        assertTrue(thrown.message!!.contains("not a JPEG, PNG or WebP image"), thrown.message)
        assertFalse(Files.exists(root), "a rejected upload must not create the storage root")
    }

    @Test
    fun `an empty upload is rejected`() {
        val thrown = assertThrows(InvalidRequestException::class.java) {
            storage.store(ByteArray(0), "image/png")
        }

        assertTrue(thrown.message!!.contains("empty"), thrown.message)
        assertFalse(Files.exists(root), "a rejected upload must not create the storage root")
    }

    @Test
    fun `an oversized image is rejected and the message names the limit`() {
        val oversized = ByteArray(ImageStorageService.MAX_BYTES.toInt() + 1).also { png().copyInto(it) }

        val thrown = assertThrows(InvalidRequestException::class.java) {
            storage.store(oversized, "image/png")
        }

        assertTrue(thrown.message!!.contains("5242880"), thrown.message)
        assertTrue(thrown.message!!.contains(ImageStorageService.MAX_SIZE_LABEL), thrown.message)
        assertFalse(Files.exists(root), "a rejected upload must not create the storage root")
    }

    @Test
    fun `a stored image is read back with the content type its extension was minted for`() {
        val bytes = png()
        val stored = storage.store(bytes, "image/png")

        val content = storage.read(stored.relativePath)

        assertEquals("image/png", content.contentType)
        assertTrue(content.bytes.contentEquals(bytes))
    }

    @Test
    fun `reading a path that resolves outside the root is refused`() {
        Files.createDirectories(base)
        Files.write(base.resolve("outside.png"), png())

        assertThrows(EntityNotFoundException::class.java) { storage.read("../outside.png") }
    }

    @Test
    fun `deleting a path that resolves outside the root removes nothing`() {
        Files.createDirectories(base)
        val outside = base.resolve("outside.png")
        Files.write(outside, png())

        storage.delete("../outside.png")

        assertTrue(Files.isRegularFile(outside), "a path outside the root must not delete anything")
    }

    @Test
    fun `deleting a stored image removes its file`() {
        val stored = storage.store(png(), "image/png")
        assertTrue(Files.isRegularFile(root.resolve(stored.relativePath)))

        storage.delete(stored.relativePath)

        assertFalse(Files.exists(root.resolve(stored.relativePath)))
    }

    private companion object {
        /** A real 1x1 RGBA PNG, so the sniffed signature is not a stand-in. */
        const val PNG_BASE64 =
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8DwHwAFAAH/q842iQAAAABJRU5ErkJggg=="

        fun png(): ByteArray = Base64.getDecoder().decode(PNG_BASE64)

        fun jpeg(): ByteArray = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
            0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01
        )

        fun webp(): ByteArray =
            "RIFF".toByteArray(Charsets.US_ASCII) +
                byteArrayOf(0x1A, 0x00, 0x00, 0x00) +
                "WEBP".toByteArray(Charsets.US_ASCII) +
                byteArrayOf(0x56, 0x50, 0x38, 0x20)
    }
}
