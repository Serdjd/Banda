package com.treintaytres.user.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.shared.service.ImageStorageService
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.http.converter.ByteArrayHttpMessageConverter
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockMultipartFile
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.HttpMediaTypeNotSupportedException
import org.springframework.web.HttpRequestMethodNotSupportedException
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.Comparator

/**
 * The two photo routes and every way they can refuse (S9).
 *
 * The storage root is a directory created for this run, outside the repository, so a test
 * can assert what is on disk without the repository ever accumulating an upload; it is
 * removed when the class ends. Each test starts with an empty storage, because a file is
 * not a database row and does not roll back with the transaction.
 *
 * Every rejection is asserted together with the row and the directory: answering 400 after
 * having written the file — or the path — is still broken, so each case proves that nothing
 * changed as well as what the client received.
 */
@SpringBootTest
@Transactional
class MemberPhotoEndpointsTest {

    @Autowired
    private lateinit var controller: MemberPhotoController

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var handlerMapping: RequestMappingHandlerMapping

    @Autowired
    private lateinit var webContext: WebApplicationContext

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun seed() {
        clearStorage()

        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", GROUP_ID, "Photo Section")
        listOf(
            Triple(PERSON_OWNER, "Photo Owner", GROUP_ID),
            Triple(PERSON_COLLEAGUE, "Photo Colleague", GROUP_ID),
            Triple(PERSON_PHOTOLESS, "Photo Less", GROUP_ID)
        ).forEach { (personId, fullName, groupId) ->
            jdbc.update(
                "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
                personId, fullName, "600000000", groupId
            )
        }

        listOf(
            Actor(USER_OWNER, "owner@photo.test", Role.MUSICIAN, PERSON_OWNER),
            Actor(USER_COLLEAGUE, "colleague@photo.test", Role.MUSICIAN, PERSON_COLLEAGUE),
            // Administrators and leaders read anybody's profile; neither of them needs a person.
            Actor(USER_ADMIN, "admin@photo.test", Role.ADMIN, null),
            Actor(USER_LEADER, "leader@photo.test", Role.GROUP_LEADER, null)
        ).forEach { actor ->
            jdbc.update(
                "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                    "VALUES (?, ?, 'secret', now(), now(), CAST(? AS role), true, ?)",
                actor.userId, actor.email, actor.role.name, actor.personId
            )
        }

        mvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(
                ByteArrayHttpMessageConverter(),
                MappingJackson2HttpMessageConverter(jacksonObjectMapper().findAndRegisterModules())
            )
            .build()
    }

    @AfterEach
    fun clearSecurityContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `a png upload is stored under the configured root and recorded on the member`() {
        authenticateAs(USER_OWNER, PERSON_OWNER, Role.MUSICIAN)

        val body = upload("my-photo.png", "image/png", png(), expectedStatus = 200)

        assertEquals(
            setOf("photoPath", "contentType", "size"),
            body.fieldNames().asSequence().toSet(),
            "the photo response carries the path, not a URL: $body"
        )
        val photoPath = body.get("photoPath").asText()
        assertTrue(photoPath.matches(Regex("photos/[0-9a-f-]{36}\\.png")), "unexpected stored path $photoPath")
        assertFalse(photoPath.contains("my-photo"), "the client's file name must not reach the filesystem")
        assertEquals("image/png", body.get("contentType").asText())
        assertEquals(png().size.toLong(), body.get("size").asLong())

        assertTrue(Files.isRegularFile(storageRoot.resolve(photoPath)), "the file is not under the configured root")
        assertTrue(Files.readAllBytes(storageRoot.resolve(photoPath)).contentEquals(png()))
        assertEquals(photoPath, storedPhotoPath(PERSON_OWNER))
        assertEquals(1, storedFiles().size)
    }

    @Test
    fun `a text file named png is rejected and nothing is written`() {
        authenticateAs(USER_OWNER, PERSON_OWNER, Role.MUSICIAN)

        upload("notes.png", "image/png", "this is not an image".toByteArray(), expectedStatus = 400)
            .also {
                assertEquals(
                    "The uploaded file is not a JPEG, PNG or WebP image: its bytes match none of those formats " +
                        "(it declares 'image/png')",
                    it.get("detail").asText()
                )
            }

        assertEquals(null, storedPhotoPath(PERSON_OWNER))
        assertFalse(Files.exists(storageRoot), "a rejected upload must not create the storage root")
    }

    @Test
    fun `an oversized image is rejected and the message names the limit`() {
        authenticateAs(USER_OWNER, PERSON_OWNER, Role.MUSICIAN)
        val oversized = ByteArray(ImageStorageService.MAX_BYTES.toInt() + 1).also { png().copyInto(it) }

        upload("huge.png", "image/png", oversized, expectedStatus = 400)
            .also {
                assertEquals(
                    "The image is too large: ${oversized.size} bytes exceeds the maximum of " +
                        "${ImageStorageService.MAX_BYTES} bytes (${ImageStorageService.MAX_SIZE_LABEL})",
                    it.get("detail").asText()
                )
                assertFalse(
                    it.get("detail").asText().contains("5 MB"),
                    "5 MiB must not be labelled with the decimal unit: ${it.get("detail").asText()}"
                )
            }

        assertEquals(null, storedPhotoPath(PERSON_OWNER))
        assertFalse(Files.exists(storageRoot), "a rejected upload must not create the storage root")
    }

    @Test
    fun `an uploaded name containing traversal cannot escape the storage root`() {
        authenticateAs(USER_OWNER, PERSON_OWNER, Role.MUSICIAN)

        val body = upload("../../escaped.png", "image/png", png(), expectedStatus = 200)

        val photoPath = body.get("photoPath").asText()
        assertFalse(photoPath.contains(".."), "the stored path must be generated, not sanitised: $photoPath")
        assertTrue(Files.isRegularFile(storageRoot.resolve(photoPath)))
        assertEquals(1, storedFiles().size)
        assertFalse(Files.exists(storageBase.resolve("escaped.png")), "a file escaped the storage root")
        assertFalse(Files.exists(storageBase.getParent().resolve("escaped.png")), "a file escaped the storage root")
    }

    @Test
    fun `the photo is served with the bytes and content type that were stored`() {
        authenticateAs(USER_OWNER, PERSON_OWNER, Role.MUSICIAN)
        upload("avatar.png", "image/png", png(), expectedStatus = 200)

        mvc.perform(get("/members/{id}/photo", PERSON_OWNER))
            .andExpect(status().isOk)
            .andExpect(header().string("Content-Type", "image/png"))
            .andExpect(content().bytes(png()))
    }

    @Test
    fun `a member without a photo is not found`() {
        authenticateAs(USER_ADMIN, null, Role.ADMIN)

        mvc.perform(get("/members/{id}/photo", PERSON_PHOTOLESS))
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.title").value("Not Found"))
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.detail").value("Member with id $PERSON_PHOTOLESS has no photo"))
    }

    @Test
    fun `an unknown member is not found even for an administrator`() {
        authenticateAs(USER_ADMIN, null, Role.ADMIN)

        mvc.perform(get("/members/{id}/photo", UNKNOWN_PERSON))
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.detail").value("Member with id $UNKNOWN_PERSON not found"))
    }

    @Test
    fun `a musician asking for an unknown member photo is refused without learning whether it exists`() {
        authenticateAs(USER_COLLEAGUE, PERSON_COLLEAGUE, Role.MUSICIAN)

        mvc.perform(get("/members/{id}/photo", UNKNOWN_PERSON))
            .andExpect(status().isForbidden)
            .andExpect(jsonPath("$.title").value("Forbidden"))
            .andExpect(jsonPath("$.status").value(403))
            .andExpect(jsonPath("$.detail").value("You are not allowed to see the photo of member $UNKNOWN_PERSON"))
            .andExpect(jsonPath("$.properties.description").value("You are not allowed to access this resource"))
    }

    @Test
    fun `a musician reading another member photo is refused`() {
        authenticateAs(USER_OWNER, PERSON_OWNER, Role.MUSICIAN)
        val photoPath = upload("avatar.png", "image/png", png(), expectedStatus = 200).get("photoPath").asText()

        authenticateAs(USER_COLLEAGUE, PERSON_COLLEAGUE, Role.MUSICIAN)
        mvc.perform(get("/members/{id}/photo", PERSON_OWNER))
            .andExpect(status().isForbidden)
            .andExpect(jsonPath("$.title").value("Forbidden"))
            .andExpect(jsonPath("$.status").value(403))
            .andExpect(jsonPath("$.detail").value("You are not allowed to see the photo of member $PERSON_OWNER"))
            .andExpect(jsonPath("$.properties.description").value("You are not allowed to access this resource"))

        // The owner, an administrator and a leader all read the same bytes.
        listOf(
            Actor(USER_OWNER, "owner@photo.test", Role.MUSICIAN, PERSON_OWNER),
            Actor(USER_ADMIN, "admin@photo.test", Role.ADMIN, null),
            Actor(USER_LEADER, "leader@photo.test", Role.GROUP_LEADER, null)
        ).forEach { actor ->
            authenticateAs(actor.userId, actor.personId, actor.role)
            val result = mvc.perform(get("/members/{id}/photo", PERSON_OWNER))
                .andExpect(status().isOk)
                .andReturn()

            assertTrue(result.response.contentAsByteArray.contentEquals(png()))
            assertEquals("image/png", result.response.contentType)
        }

        assertEquals(photoPath, storedPhotoPath(PERSON_OWNER))
    }

    @Test
    fun `a photo whose file vanished is not found instead of a server error`() {
        authenticateAs(USER_OWNER, PERSON_OWNER, Role.MUSICIAN)
        val photoPath = upload("vanishing.png", "image/png", png(), expectedStatus = 200).get("photoPath").asText()

        // The row still names the photo and the file is gone: that is an absent photo, not a fault.
        assertTrue(Files.deleteIfExists(storageRoot.resolve(photoPath)), "the stored file must be there to delete")

        mvc.perform(get("/members/{id}/photo", PERSON_OWNER))
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.title").value("Not Found"))
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.detail").value("The stored photo is not available"))

        assertEquals(photoPath, storedPhotoPath(PERSON_OWNER), "reading must not rewrite the row")
    }

    @Test
    fun `replacing a photo deletes the previous file`() {
        authenticateAs(USER_OWNER, PERSON_OWNER, Role.MUSICIAN)

        val first = upload("first.png", "image/png", png(), expectedStatus = 200).get("photoPath").asText()
        val second = upload("second.png", "image/png", png(), expectedStatus = 200).get("photoPath").asText()

        assertNotEquals(first, second)
        assertFalse(Files.exists(storageRoot.resolve(first)), "the replaced file survived on disk")
        assertTrue(Files.isRegularFile(storageRoot.resolve(second)))
        assertEquals(second, storedPhotoPath(PERSON_OWNER))
        assertEquals(1, storedFiles().size)
    }

    @Test
    fun `an administrator cannot upload on behalf of another member`() {
        // There is no such route: the only write takes the caller's own photo.
        assertTrue(isMapped("PUT", "/members/me/photo", MULTIPART), "the own-photo route must be mapped")
        assertTrue(isMapped("GET", "/members/$PERSON_OWNER/photo"), "the read route must be mapped")
        assertFalse(
            isMapped("PUT", "/members/$PERSON_COLLEAGUE/photo", MULTIPART),
            "writing another member's photo must not be mapped"
        )
    }

    @Test
    fun `a multipart request without the image field is rejected as a client mistake`() {
        authenticateAs(USER_OWNER, PERSON_OWNER, Role.MUSICIAN)

        val result = mvc.perform(
            multipart(HttpMethod.PUT, "/members/me/photo")
                .file(MockMultipartFile("photo", "avatar.png", "image/png", png()))
        ).andExpect(status().isBadRequest).andReturn()

        val body = jacksonObjectMapper().readTree(result.response.contentAsString)
        assertEquals("The request must carry the image in the multipart field 'image'", body.get("detail").asText())
        assertEquals(null, storedPhotoPath(PERSON_OWNER))
        assertFalse(Files.exists(storageRoot), "a refused upload must not create the storage root")
    }

    @Test
    fun `a caller without a member profile cannot upload`() {
        authenticateAs(USER_ADMIN, null, Role.ADMIN)

        upload("avatar.png", "image/png", png(), expectedStatus = 404)
            .also {
                assertEquals(404, it.get("status").asInt())
                assertEquals(
                    "The authenticated user has no member profile, so there is no photo to store",
                    it.get("detail").asText()
                )
            }

        assertFalse(Files.exists(storageRoot), "a refused upload must not create the storage root")
    }

    @Test
    fun `a request that is not multipart is refused as an unsupported media type`() {
        authenticateAs(USER_OWNER, PERSON_OWNER, Role.MUSICIAN)

        mvc.perform(
            put("/members/me/photo")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"photo":"base64"}""")
        ).andExpect(status().isUnsupportedMediaType)

        assertEquals(null, storedPhotoPath(PERSON_OWNER))
        assertFalse(Files.exists(storageRoot), "a refused upload must not create the storage root")
    }

    private fun upload(name: String, contentType: String, bytes: ByteArray, expectedStatus: Int): JsonNode {
        val result: MvcResult = mvc.perform(
            multipart(HttpMethod.PUT, "/members/me/photo")
                .file(MockMultipartFile("image", name, contentType, bytes))
        ).andExpect(status().`is`(expectedStatus)).andReturn()

        return jacksonObjectMapper().readTree(result.response.contentAsString)
    }

    private fun storedPhotoPath(personId: Long): String? =
        jdbc.queryForObject("SELECT photo_url FROM person WHERE id = ?", String::class.java, personId)

    private fun storedFiles(): List<Path> {
        val photos = storageRoot.resolve(ImageStorageService.PHOTO_DIRECTORY)
        if (!Files.isDirectory(photos)) return emptyList()

        return Files.list(photos).use { files -> files.toList() }
    }

    private fun clearStorage() {
        if (!Files.exists(storageRoot)) return

        Files.walk(storageRoot).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }

    private fun authenticateAs(userId: Long, personId: Long?, role: Role) {
        val user = User().apply {
            id = userId
            email = "user-$userId@photo.test"
            this.role = role
            if (personId != null) person = Person().apply { id = personId }
        }
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(user, null, user.authorities)
    }

    /**
     * Whether a path answers this method, asked of the running handler mapping.
     *
     * A path that exists only under another HTTP method, or another content type, is not
     * mapped for this one; the mapping reports both as an exception rather than as a
     * missing handler, so both mean "not mapped".
     */
    private fun isMapped(method: String, path: String, contentType: String? = null): Boolean = try {
        handlerMapping.getHandler(
            MockHttpServletRequest(webContext.servletContext, method, path).also { request ->
                request.contentType = contentType
            }
        ) != null
    } catch (ex: HttpRequestMethodNotSupportedException) {
        false
    } catch (ex: HttpMediaTypeNotSupportedException) {
        false
    }

    private data class Actor(val userId: Long, val email: String, val role: Role, val personId: Long?)

    companion object {
        /** A directory for this run only: the repository never accumulates an upload. */
        private val storageBase: Path = Files.createTempDirectory("banda-member-photo-")
        private val storageRoot: Path = storageBase.resolve("images")

        @JvmStatic
        @DynamicPropertySource
        fun storageProperties(registry: DynamicPropertyRegistry) {
            registry.add("spring.app.storage.images-root") { storageRoot.toString() }
        }

        @JvmStatic
        @AfterAll
        fun removeStorage() {
            if (!Files.exists(storageBase)) return

            Files.walk(storageBase).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
            }
        }

        const val PNG_BASE64 =
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8DwHwAFAAH/q842iQAAAABJRU5ErkJggg=="

        const val MULTIPART = "multipart/form-data"

        fun png(): ByteArray = Base64.getDecoder().decode(PNG_BASE64)

        const val GROUP_ID = 970001L
        const val PERSON_OWNER = 971001L
        const val PERSON_COLLEAGUE = 971002L
        const val PERSON_PHOTOLESS = 971003L
        const val UNKNOWN_PERSON = 979999L
        const val USER_OWNER = 972001L
        const val USER_COLLEAGUE = 972002L
        const val USER_ADMIN = 972003L
        const val USER_LEADER = 972004L
    }
}
