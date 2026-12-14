package com.treintaytres.auth.controllers

import com.fasterxml.jackson.databind.ObjectMapper
import java.util.Base64
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.context.WebApplicationContext
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The unit of `AuthResponse.tokenExpiresIn`.
 *
 * A client that reads the field as seconds multiplies by 1000 and records an expiry forty-one
 * days out, so it never rotates proactively and eats a 401 on the first request of every hour.
 * The number is milliseconds by construction — the token is signed as
 * `Date(now + spring.security.jwt.expiration-time)` — so the wire value and the document have to
 * say the same thing, and this test pins both.
 */
@SpringBootTest
@Transactional
class AuthTokenExpiryUnitTest {

    @Autowired
    private lateinit var webApplicationContext: WebApplicationContext

    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var encoder: PasswordEncoder

    @BeforeEach
    fun seedLogin() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).build()

        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            990_001L, "Expiry Member", "5599000099", 1L
        )
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, ?, now(), now(), CAST('MUSICIAN' AS role), true, ?)",
            990_001L, "expiry@unit.test", encoder.encode("expiry-password"), 990_001L
        )
    }

    @Test
    fun `tokenExpiresIn answers milliseconds, which is what the token's exp - iat says in seconds`() {
        val body = mockMvc.perform(
            post("/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"email":"expiry@unit.test","password":"expiry-password"}""")
        )
            .andExpect(status().isOk)
            .andReturn()
            .response
            .contentAsString

        val json = ObjectMapper().readTree(body)
        val announced = json.get("tokenExpiresIn").asLong()
        val claims = ObjectMapper().readTree(
            Base64.getUrlDecoder().decode(json.get("token").asText().split(".")[1]).toString(Charsets.UTF_8)
        )
        val lifetimeInSeconds = claims.get("exp").asLong() - claims.get("iat").asLong()

        assertTrue(announced > 0, "the announced expiry has to be positive, got $announced")
        assertEquals(
            lifetimeInSeconds * 1000,
            announced,
            "tokenExpiresIn must be the token's lifetime in MILLISECONDS " +
                "(exp - iat = $lifetimeInSeconds s), got $announced"
        )
    }

    @Test
    fun `the document states the unit and the example`() {
        val document = mockMvc.perform(get("/v3/api-docs"))
            .andExpect(status().isOk)
            .andReturn()
            .response
            .contentAsString

        val expiry = ObjectMapper().readTree(document)
            .at("/components/schemas/AuthResponse/properties/tokenExpiresIn")

        assertEquals(3600000, expiry.get("example").asLong(), "the example has to be the ms value a one-hour token answers")
        val description = expiry.get("description").asText()
        assertTrue(
            description.contains("Milliseconds", ignoreCase = true),
            "the description must name the unit so no client reads it as seconds: $description"
        )
        assertTrue(
            description.contains("3600", ignoreCase = false),
            "the description must say the token lifetime in seconds, so the two units cannot be confused: $description"
        )
    }
}
