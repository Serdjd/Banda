package com.treintaytres.user.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpMethod
import org.springframework.http.converter.ByteArrayHttpMessageConverter
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.mock.web.MockMultipartFile
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.Comparator

/**
 * The two routes that describe a member's photo agree on one field name (S8, S9).
 *
 * The stored value is a path relative to the storage root, and the wire says so: the upload
 * answers `photoPath`, the profile answers `photoPath`, and neither answers `photoUrl`. The
 * test uploads through the real route and then reads the profile back, so the agreement is
 * observed between two responses rather than between two declarations.
 */
@SpringBootTest
@Transactional
class MemberPhotoProfileAgreementTest {

    @Autowired
    private lateinit var photoController: MemberPhotoController

    @Autowired
    private lateinit var profileController: MemberProfileController

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun seed() {
        clearStorage()

        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", GROUP_ID, "Agreement Section")
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            PERSON_ID, "Agreement Member", "600000000", GROUP_ID
        )
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), 'MUSICIAN', true, ?)",
            USER_ID, "agreement@photo.test", PERSON_ID
        )

        mvc = MockMvcBuilders.standaloneSetup(photoController, profileController)
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(
                ByteArrayHttpMessageConverter(),
                MappingJackson2HttpMessageConverter(jacksonObjectMapper().findAndRegisterModules())
            )
            .build()

        val user = User().apply {
            id = USER_ID
            email = "agreement@photo.test"
            role = Role.MUSICIAN
            this.person = Person().apply { id = PERSON_ID }
        }
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(user, null, user.authorities)
    }

    @AfterEach
    fun clearSecurityContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `the upload and the profile name the stored file photoPath and agree on its value`() {
        val upload: JsonNode = json(
            mvc.perform(
                multipart(HttpMethod.PUT, "/members/me/photo")
                    .file(MockMultipartFile("image", "agreement.png", "image/png", png()))
            ).andExpect(status().isOk).andReturn()
        )

        assertEquals(
            setOf("photoPath", "contentType", "size"),
            upload.fieldNames().asSequence().toSet(),
            "the photo response is exactly the documented shape: $upload"
        )
        assertFalse(upload.has("photoUrl"), "the field is a path, so the name must not promise a URL: $upload")
        val photoPath = upload.get("photoPath").asText()
        assertTrue(photoPath.matches(Regex("photos/[0-9a-f-]{36}\\.png")), "unexpected stored path $photoPath")
        assertTrue(Files.isRegularFile(storageRoot.resolve(photoPath)))

        val profile: JsonNode = json(mvc.perform(get("/members/me/profile")).andExpect(status().isOk).andReturn())

        assertTrue(profile.has("photoPath"), "the profile carries the same field name: $profile")
        assertFalse(profile.has("photoUrl"), "the profile carries no photoUrl: $profile")
        assertEquals(photoPath, profile.get("photoPath").asText(), "both routes answer the same stored path")

        val served = mvc.perform(get("/members/{id}/photo", PERSON_ID)).andExpect(status().isOk).andReturn()
        assertTrue(served.response.contentAsByteArray.contentEquals(png()), "the path the profile names is the served photo")
    }

    private fun json(result: MvcResult): JsonNode =
        jacksonObjectMapper().readTree(result.response.contentAsString)

    private fun clearStorage() {
        if (!Files.exists(storageRoot)) return
        Files.walk(storageRoot).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }

    private companion object {
        /** A directory for this run only: the repository never accumulates an upload. */
        private val storageBase: Path = Files.createTempDirectory("banda-photo-profile-agreement-")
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

        fun png(): ByteArray = Base64.getDecoder().decode(PNG_BASE64)

        const val GROUP_ID = 975001L
        const val PERSON_ID = 976001L
        const val USER_ID = 977001L
    }
}
