package com.treintaytres.user.controllers

import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.shared.service.ImageStorageService
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.mock.web.MockMultipartFile
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.Optional

/**
 * What a replacement that fails halfway leaves behind (S9).
 *
 * Replacing a photo writes a new file and then the row that names it. The interesting
 * failure is the one in between: if the row cannot be written, nobody references the new
 * file, and the previous photo is the one the member still has. Both halves are asserted
 * here — the previous file survives *and* the new one is not left orphaned — because either
 * one alone would make the disk and the table disagree.
 */
class MemberPhotoReplaceFailureTest {

    @TempDir
    lateinit var base: Path

    private lateinit var root: Path
    private lateinit var storage: ImageStorageService
    private lateinit var repository: PersonRepository
    private lateinit var member: Person

    @BeforeEach
    fun setUp() {
        root = base.resolve("images")
        storage = ImageStorageService(root.toString())
        repository = Mockito.mock(PersonRepository::class.java)
        member = Person().apply {
            id = PERSON_ID
            fullName = "Photo Owner"
        }
    }

    @AfterEach
    fun clearSecurityContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `a failed replace keeps the previous photo and leaves no orphan file`() {
        val previous = storage.store(png(), "image/png")
        member.photoUrl = previous.relativePath
        Mockito.`when`(repository.findById(PERSON_ID)).thenReturn(Optional.of(member))
        Mockito.`when`(repository.saveAndFlush(any(Person::class.java)))
            .thenThrow(DataIntegrityViolationException("the row was rejected"))
        authenticateAsOwner()

        val controller = MemberPhotoController(storage, repository)

        assertThrows(DataIntegrityViolationException::class.java) {
            controller.uploadOwnPhoto(MockMultipartFile("image", "new.png", "image/png", png()))
        }

        assertTrue(
            Files.isRegularFile(root.resolve(previous.relativePath)),
            "the previous photo must survive a replacement that did not reach the row"
        )
        assertEquals(
            listOf(previous.relativePath),
            storedFiles(),
            "the new file must not be left behind as an orphan"
        )
    }

    @Test
    fun `a previous photo that cannot be deleted does not fail the replacement`() {
        // A non-empty directory is a stored path that cannot be unlinked, so the cleanup of
        // the previous photo fails for real instead of being simulated. The replacement is
        // already committed by then: the client gets its success and the row names the new file.
        val undeletable = root.resolve(ImageStorageService.PHOTO_DIRECTORY).resolve("undeletable")
        Files.createDirectories(undeletable)
        Files.write(undeletable.resolve("kept.png"), png())
        val previous = "${ImageStorageService.PHOTO_DIRECTORY}/undeletable"
        member.photoUrl = previous
        Mockito.`when`(repository.findById(PERSON_ID)).thenReturn(Optional.of(member))
        Mockito.`when`(repository.saveAndFlush(any(Person::class.java))).thenReturn(member)
        authenticateAsOwner()

        val controller = MemberPhotoController(storage, repository)

        val response = controller.uploadOwnPhoto(MockMultipartFile("image", "new.png", "image/png", png()))

        assertEquals(200, response.statusCode.value(), "a failed cleanup must not turn a committed replacement into a fault")
        val stored = member.photoUrl
        assertNotEquals(previous, stored, "the row must point at the new file")
        assertTrue(Files.isRegularFile(root.resolve(stored!!)), "the new file must be on disk and referenced")
        assertTrue(Files.isDirectory(undeletable), "the cleanup failed for real, so the old path survives")
    }

    @Test
    fun `a refused upload is not written at all`() {
        member.photoUrl = null
        Mockito.`when`(repository.findById(PERSON_ID)).thenReturn(Optional.of(member))
        authenticateAsOwner()

        val controller = MemberPhotoController(storage, repository)

        assertThrows(Exception::class.java) {
            controller.uploadOwnPhoto(MockMultipartFile("image", "notes.png", "image/png", "not an image".toByteArray()))
        }

        assertEquals(null, member.photoUrl)
        assertFalse(Files.exists(root), "a refused upload must not create the storage root")
    }

    private fun storedFiles(): List<String> {
        val photos = root.resolve(ImageStorageService.PHOTO_DIRECTORY)
        if (!Files.isDirectory(photos)) return emptyList()

        return Files.list(photos).use { files ->
            files.map { "${ImageStorageService.PHOTO_DIRECTORY}/${it.fileName}" }.toList()
        }.sorted()
    }

    private fun authenticateAsOwner() {
        val user = User().apply {
            id = 1L
            email = "owner@photo.test"
            role = Role.MUSICIAN
            this.person = Person().apply { id = PERSON_ID }
        }
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(user, null, user.authorities)
    }

    private companion object {
        const val PERSON_ID = 7L
        const val PNG_BASE64 =
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8DwHwAFAAH/q842iQAAAABJRU5ErkJggg=="

        fun png(): ByteArray = Base64.getDecoder().decode(PNG_BASE64)
    }
}
