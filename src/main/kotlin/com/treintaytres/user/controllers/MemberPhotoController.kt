package com.treintaytres.user.controllers

import com.treintaytres.auth.exceptions.InvalidRequestException
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.shared.service.ImageStorageService
import com.treintaytres.shared.utils.currentUser
import com.treintaytres.user.models.Role
import jakarta.persistence.EntityNotFoundException
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.access.AccessDeniedException
import org.slf4j.LoggerFactory
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile

/**
 * A member's photo, in the two directions it exists in (S9): the member writes their own,
 * and the profile reads it back.
 *
 * There is no route that writes somebody else's photo, whatever the caller's role: an
 * `ADMIN` administers sections, not faces. Reading follows S8's visibility rule — the
 * member, an `ADMIN` and a `GROUP_LEADER`; everybody else is refused, because a profile is
 * not public and this repository has no anonymous media route.
 *
 * The bytes are stored and served here and never derived from a URL: `person.photo_url`
 * holds the path relative to the configured storage root, and reading a photo is an
 * authenticated request like any other.
 */
@RestController
@RequestMapping("/members")
class MemberPhotoController(
    private val imageStorageService: ImageStorageService,
    private val personRepository: PersonRepository,
) {

    private val logger = LoggerFactory.getLogger(MemberPhotoController::class.java)

    /**
     * Stores the caller's own photo and answers where it landed.
     *
     * The order of the three writes is what makes a failed replacement harmless: the new
     * file is written first, then the row that names it, and only then is the previous file
     * removed. A failure before the row is written leaves the previous photo both referenced
     * and on disk, and the new file is dropped so the disk keeps the same accounting as the
     * table. There is no window in which the row names a file that does not exist.
     *
     * Removing the previous file is the one step that must not be able to fail the request:
     * by then the replacement has happened and the row names the new photo, so a cleanup that
     * fails changes nothing the client asked for. The failure is recorded instead of answered
     * — an operator can remove the old file later, and a retry does not leave the previous
     * upload orphaned behind a 500 the caller cannot act on.
     */
    @PutMapping("/me/photo", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun uploadOwnPhoto(
        @RequestParam("image", required = false) image: MultipartFile?
    ): ResponseEntity<MemberPhotoResponse> {

        // A multipart request that carries no `image` field is a client mistake, and it is
        // answered as one: the framework's own missing-part exception would reach the
        // catch-all branch and be reported as a server error.
        val upload = image ?: throw InvalidRequestException(
            "The request must carry the image in the multipart field 'image'"
        )

        val callerPersonId = currentUser().personOrNull()?.id
            ?: throw EntityNotFoundException(
                "The authenticated user has no member profile, so there is no photo to store"
            )

        val person = personRepository.findById(callerPersonId)
            .orElseThrow { EntityNotFoundException("Member with id $callerPersonId not found") }

        val stored = imageStorageService.store(upload.bytes, upload.contentType)
        val previous = person.photoUrl

        try {
            person.photoUrl = stored.relativePath
            personRepository.saveAndFlush(person)
        } catch (failure: RuntimeException) {
            // The row still names the previous photo, so nobody references the new file.
            imageStorageService.delete(stored.relativePath)
            throw failure
        }

        previous?.let { removePreviousPhoto(callerPersonId, it) }

        return ResponseEntity.ok(MemberPhotoResponse(stored.relativePath, stored.contentType, stored.size))
    }

    /**
     * Removes the photo a replacement superseded, and never lets that removal fail the request.
     *
     * The row already names the new file, so answering an error here would tell the client a
     * replacement failed when it did not, and a retry would only produce a second orphan.
     */
    private fun removePreviousPhoto(personId: Long, previousPath: String) {
        try {
            imageStorageService.delete(previousPath)
        } catch (failure: Exception) {
            logger.warn(
                "Member {} was given a new photo but the previous file {} could not be removed; " +
                    "it is no longer referenced and can be deleted by hand",
                personId, previousPath, failure
            )
        }
    }

    /**
     * Serves a member's photo: the bytes, with the content type they were accepted as.
     *
     * The checks run in this order on purpose. Visibility comes first, so a caller who may not
     * see this member's photo is refused whether or not the id names somebody: the refusal is
     * computed from the request id alone and never discloses existence. Only an authorised
     * caller reaches the lookup, where an unknown member is a 404 for them. "No photo" is 404
     * as well, and only for a caller who was already allowed: there is no placeholder image,
     * and NULL is the only thing "no photo" means.
     */
    @GetMapping("/{id}/photo")
    fun memberPhoto(@PathVariable id: Long): ResponseEntity<ByteArray> {

        val caller = currentUser()
        val isSelf = caller.personOrNull()?.id == id
        if (!isSelf && !caller.isAdmin() && caller.role != Role.GROUP_LEADER) {
            throw AccessDeniedException("You are not allowed to see the photo of member $id")
        }

        val person = personRepository.findById(id)
            .orElseThrow { EntityNotFoundException("Member with id $id not found") }

        val relativePath = person.photoUrl
            ?: throw EntityNotFoundException("Member with id $id has no photo")

        val content = imageStorageService.read(relativePath)

        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(content.contentType))
            .body(content.bytes)
    }
}

/**
 * What the uploader gets back: where the image landed relative to the storage root (the
 * value `person.photo_url` now holds), what it was recognised as, and its size in bytes.
 *
 * `photoPath` says what the value is — a path under the configured root, never a URL — so a
 * client cannot mistake it for something fetchable.
 */
data class MemberPhotoResponse(val photoPath: String, val contentType: String, val size: Long)
