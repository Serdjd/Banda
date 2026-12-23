package com.treintaytres.auth.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import jakarta.persistence.EntityManager
import java.sql.Timestamp
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.context.WebApplicationContext

/**
 * S1/S2 over HTTP: `GET /invites` answers every invitation with its derived state and
 * `DELETE /invites/{id}` undoes one, refuses an accepted or already revoked invitation with a
 * clear 400, answers 404 for an unknown id, and only ADMIN/GROUP_LEADER may call either route.
 */
@SpringBootTest
@Transactional
class InvitationManagementEndpointTest {

    @Autowired
    private lateinit var webContext: WebApplicationContext

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var entityManager: EntityManager

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun seed() {
        jdbc.update(
            "INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)",
            SECTION, "QA Inv Endpoint Section"
        )
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            ISSUER_PERSON, "QA Inv Endpoint Issuer", "696 000 111", SECTION
        )
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), CAST('ADMIN' AS role), true, ?)",
            ISSUER, ISSUER_EMAIL, ISSUER_PERSON
        )

        val builder: DefaultMockMvcBuilder = MockMvcBuilders.webAppContextSetup(webContext)
        mvc = builder.apply<DefaultMockMvcBuilder>(springSecurity()).build()
    }

    @Test
    fun `list over HTTP answers the summary fields and statuses in newest first order`() {
        val now = Instant.now().truncatedTo(ChronoUnit.MICROS)
        insertInvitation(
            id = LIST_PENDING_ID,
            token = UUID.randomUUID(),
            email = "qa.inv.http.pending@banda.test",
            createdAt = now.minusSeconds(10),
            expiresAt = now.plusSeconds(86_400)
        )
        insertInvitation(
            id = LIST_ACCEPTED_ID,
            token = UUID.randomUUID(),
            email = "qa.inv.http.accepted@banda.test",
            createdAt = now.minusSeconds(20),
            expiresAt = now.plusSeconds(86_400),
            usedAt = now.minusSeconds(15)
        )
        insertInvitation(
            id = LIST_EXPIRED_ID,
            token = UUID.randomUUID(),
            email = "qa.inv.http.expired@banda.test",
            createdAt = now.minusSeconds(30),
            expiresAt = now.minusSeconds(3_600)
        )
        insertInvitation(
            id = LIST_REVOKED_ID,
            token = UUID.randomUUID(),
            email = "qa.inv.http.revoked@banda.test",
            createdAt = now.minusSeconds(40),
            expiresAt = now.plusSeconds(86_400),
            revokedAt = now.minusSeconds(35)
        )

        val body = bodyOf(
            perform(get("/invites"), Role.ADMIN),
            200
        )
        val ourIds = setOf(LIST_PENDING_ID, LIST_ACCEPTED_ID, LIST_EXPIRED_ID, LIST_REVOKED_ID)
        val ours = body.filter { it.get("id").asLong() in ourIds }

        assertEquals(
            listOf(LIST_PENDING_ID, LIST_ACCEPTED_ID, LIST_EXPIRED_ID, LIST_REVOKED_ID),
            ours.map { it.get("id").asLong() },
            "newest first: $body"
        )
        assertEquals(
            setOf(
                "id", "token", "inviteeMail", "groupId", "groupName", "createdBy",
                "createdAt", "expiresAt", "acceptedAt", "revokedAt", "status"
            ),
            fieldNames(ours.first()),
            "the summary carries every documented field"
        )

        val pending = ours.single { it.get("id").asLong() == LIST_PENDING_ID }
        assertEquals("PENDING", pending.get("status").asText())
        assertEquals("qa.inv.http.pending@banda.test", pending.get("inviteeMail").asText())
        assertEquals(SECTION, pending.get("groupId").asLong())
        assertEquals("QA Inv Endpoint Section", pending.get("groupName").asText())
        assertEquals(ISSUER_EMAIL, pending.get("createdBy").asText())
        assertTrue(pending.get("acceptedAt").isNull)
        assertTrue(pending.get("revokedAt").isNull)

        assertEquals("ACCEPTED", ours.single { it.get("id").asLong() == LIST_ACCEPTED_ID }.get("status").asText())
        assertEquals("EXPIRED", ours.single { it.get("id").asLong() == LIST_EXPIRED_ID }.get("status").asText())
        val revoked = ours.single { it.get("id").asLong() == LIST_REVOKED_ID }
        assertEquals("REVOKED", revoked.get("status").asText())
        assertTrue(revoked.get("acceptedAt").isNull, "acceptedAt stays null")
        assertTrue(!revoked.get("revokedAt").isNull, "revokedAt is present")
    }

    @Test
    fun `deleting a pending invitation answers 200 with its revoked summary and stores revoked_at`() {
        val now = Instant.now().truncatedTo(ChronoUnit.MICROS)
        insertInvitation(
            id = PENDING_ID,
            token = PENDING_TOKEN,
            email = "qa.inv.http.revoke.pending@banda.test",
            createdAt = now.minusSeconds(10),
            expiresAt = now.plusSeconds(86_400)
        )

        val body = bodyOf(perform(delete("/invites/$PENDING_ID"), Role.ADMIN), 200)
        entityManager.flush()

        assertEquals(PENDING_ID, body.get("id").asLong())
        assertEquals(PENDING_TOKEN.toString(), body.get("token").asText())
        assertEquals("REVOKED", body.get("status").asText())
        assertTrue(body.get("acceptedAt").isNull)
        assertNotNull(body.get("revokedAt").textValue(), "the summary carries revokedAt: $body")
        val stored = jdbc.queryForMap("SELECT used_at, revoked_at FROM token WHERE id = ?", PENDING_ID)
        assertNull(stored["used_at"])
        assertEquals(
            Instant.parse(body.get("revokedAt").asText()),
            (stored["revoked_at"] as Timestamp).toInstant()
        )
    }

    @Test
    fun `deleting an expired unused invitation works`() {
        val now = Instant.now().truncatedTo(ChronoUnit.MICROS)
        insertInvitation(
            id = EXPIRED_ID,
            token = UUID.randomUUID(),
            email = "qa.inv.http.revoke.expired@banda.test",
            createdAt = now.minusSeconds(86_500),
            expiresAt = now.minusSeconds(100)
        )

        val body = bodyOf(perform(delete("/invites/$EXPIRED_ID"), Role.GROUP_LEADER), 200)

        assertEquals("REVOKED", body.get("status").asText())
        assertTrue(!body.get("revokedAt").isNull)
    }

    @Test
    fun `deleting an accepted invitation answers 400 with detail and leaves the row untouched`() {
        val now = Instant.now().truncatedTo(ChronoUnit.MICROS)
        val usedAt = now.minusSeconds(20)
        insertInvitation(
            id = ACCEPTED_ID,
            token = UUID.randomUUID(),
            email = "qa.inv.http.accepted.revoke@banda.test",
            createdAt = now.minusSeconds(40),
            expiresAt = now.plusSeconds(86_400),
            usedAt = usedAt
        )

        val result = perform(delete("/invites/$ACCEPTED_ID"), Role.ADMIN)
            .andReturn()

        assertEquals(400, result.response.status)
        val body = jacksonObjectMapper().readTree(result.response.contentAsString)
        assertEquals(
            "Invitation $ACCEPTED_ID was already accepted and cannot be revoked",
            body.get("detail").asText()
        )
        val stored = jdbc.queryForMap("SELECT used_at, revoked_at FROM token WHERE id = ?", ACCEPTED_ID)
        assertEquals(usedAt, (stored["used_at"] as Timestamp).toInstant())
        assertNull(stored["revoked_at"])
    }

    @Test
    fun `deleting an already revoked invitation answers 400 with detail and keeps its instant`() {
        val now = Instant.now().truncatedTo(ChronoUnit.MICROS)
        val originalRevokedAt = now.minusSeconds(30)
        insertInvitation(
            id = REVOKED_ID,
            token = UUID.randomUUID(),
            email = "qa.inv.http.revoke.twice@banda.test",
            createdAt = now.minusSeconds(60),
            expiresAt = now.plusSeconds(86_400),
            revokedAt = originalRevokedAt
        )

        val result = perform(delete("/invites/$REVOKED_ID"), Role.ADMIN).andReturn()

        assertEquals(400, result.response.status)
        val body = jacksonObjectMapper().readTree(result.response.contentAsString)
        assertEquals("Invitation $REVOKED_ID was already revoked", body.get("detail").asText())
        val stored = jdbc.queryForObject(
            "SELECT revoked_at FROM token WHERE id = ?",
            Timestamp::class.java,
            REVOKED_ID
        )
        assertEquals(originalRevokedAt, requireNotNull(stored).toInstant())
    }

    @Test
    fun `deleting an unknown invitation answers 404 with detail`() {
        val result = perform(delete("/invites/$UNKNOWN_ID"), Role.ADMIN).andReturn()

        assertEquals(404, result.response.status)
        val body = jacksonObjectMapper().readTree(result.response.contentAsString)
        assertEquals("Invitation with id $UNKNOWN_ID not found", body.get("detail").asText())
    }

    @Test
    fun `after revoking a token signup with it is refused and creates no account`() {
        val now = Instant.now().truncatedTo(ChronoUnit.MICROS)
        val email = "qa.inv.http.revoked.signup@banda.test"
        insertInvitation(
            id = SIGNUP_REVOKED_ID,
            token = SIGNUP_REVOKED_TOKEN,
            email = email,
            createdAt = now.minusSeconds(10),
            expiresAt = now.plusSeconds(86_400)
        )

        bodyOf(perform(delete("/invites/$SIGNUP_REVOKED_ID"), Role.ADMIN), 200)
        entityManager.flush()

        val result = mvc.perform(
            post("/auth/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "email": "$email",
                      "password": "plain-password",
                      "username": "QA",
                      "surnames": "Revoked",
                      "invitationToken": "$SIGNUP_REVOKED_TOKEN",
                      "phone": "696000999",
                      "playedInstrumentTypeIds": [],
                      "groupId": null
                    }
                    """.trimIndent()
                )
        ).andReturn()

        assertEquals(400, result.response.status, result.response.contentAsString)
        val body = jacksonObjectMapper().readTree(result.response.contentAsString)
        assertEquals("The invitation token is not valid", body.get("detail").asText())
        assertEquals(
            0L,
            jdbc.queryForObject(
                "SELECT count(*) FROM \"user\" WHERE email = ?",
                Long::class.java,
                email
            ),
            "a refused signup creates no account"
        )
    }

    @Test
    fun `admins and group leaders can list invitations while musicians get 403`() {
        listOf(Role.ADMIN, Role.GROUP_LEADER).forEach { role ->
            val result = perform(get("/invites"), role).andReturn()
            assertEquals(200, result.response.status, "$role must read invitations: ${result.response.contentAsString}")
        }

        val denied = perform(get("/invites"), Role.MUSICIAN).andReturn()
        assertEquals(403, denied.response.status)
    }

    @Test
    fun `admins and group leaders can revoke while musicians get 403 and nothing changes`() {
        val now = Instant.now().truncatedTo(ChronoUnit.MICROS)
        insertInvitation(
            id = ROLE_ADMIN_REVOKE_ID,
            token = UUID.randomUUID(),
            email = "qa.inv.http.role.admin@banda.test",
            createdAt = now.minusSeconds(10),
            expiresAt = now.plusSeconds(86_400)
        )
        insertInvitation(
            id = ROLE_LEADER_REVOKE_ID,
            token = UUID.randomUUID(),
            email = "qa.inv.http.role.leader@banda.test",
            createdAt = now.minusSeconds(20),
            expiresAt = now.plusSeconds(86_400)
        )
        insertInvitation(
            id = ROLE_MUSICIAN_REVOKE_ID,
            token = UUID.randomUUID(),
            email = "qa.inv.http.role.musician@banda.test",
            createdAt = now.minusSeconds(30),
            expiresAt = now.plusSeconds(86_400)
        )

        assertEquals(
            200,
            perform(delete("/invites/$ROLE_ADMIN_REVOKE_ID"), Role.ADMIN).andReturn().response.status
        )
        assertEquals(
            200,
            perform(delete("/invites/$ROLE_LEADER_REVOKE_ID"), Role.GROUP_LEADER).andReturn().response.status
        )

        val denied = perform(delete("/invites/$ROLE_MUSICIAN_REVOKE_ID"), Role.MUSICIAN).andReturn()
        assertEquals(403, denied.response.status)
        assertNull(
            jdbc.queryForObject(
                "SELECT revoked_at FROM token WHERE id = ?",
                Timestamp::class.java,
                ROLE_MUSICIAN_REVOKE_ID
            ),
            "a forbidden revoke changes nothing"
        )
    }

    private fun perform(request: org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder, role: Role): org.springframework.test.web.servlet.ResultActions =
        mvc.perform(request.with(authentication(authenticationFor(role))))

    private fun authenticationFor(role: Role): UsernamePasswordAuthenticationToken {
        val principal = User().apply {
            id = when (role) {
                Role.ADMIN -> ROLE_ADMIN_USER
                Role.GROUP_LEADER -> ROLE_LEADER_USER
                Role.MUSICIAN -> ROLE_MUSICIAN_USER
            }
            email = "qa.inv.http.${role.name.lowercase()}@banda.test"
            this.role = role
        }
        return UsernamePasswordAuthenticationToken(principal, null, principal.authorities)
    }

    private fun bodyOf(actions: ResultActions, expectedStatus: Int): JsonNode {
        val result: MvcResult = actions.andReturn()
        assertEquals(expectedStatus, result.response.status, result.response.contentAsString)
        return jacksonObjectMapper().readTree(result.response.contentAsString)
    }

    private fun fieldNames(node: JsonNode): Set<String> {
        val names = mutableSetOf<String>()
        node.fieldNames().forEachRemaining { names += it }
        return names
    }

    private fun insertInvitation(
        id: Long,
        token: UUID,
        email: String?,
        createdAt: Instant,
        expiresAt: Instant,
        usedAt: Instant? = null,
        revokedAt: Instant? = null
    ) {
        jdbc.update(
            "INSERT INTO token (id, token, invitee_email, group_id, created_by, " +
                "created_at, expired_at, used_at, revoked_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
            id,
            token,
            email,
            SECTION,
            ISSUER,
            Timestamp.from(createdAt),
            Timestamp.from(expiresAt),
            usedAt?.let(Timestamp::from),
            revokedAt?.let(Timestamp::from)
        )
    }

    private companion object {
        const val SECTION = 975_101L
        const val ISSUER_PERSON = 975_201L
        const val ISSUER = 975_301L
        const val ISSUER_EMAIL = "qa.inv.http.issuer@banda.test"

        const val ROLE_ADMIN_USER = 975_311L
        const val ROLE_LEADER_USER = 975_312L
        const val ROLE_MUSICIAN_USER = 975_313L

        const val LIST_PENDING_ID = 975_401L
        const val LIST_ACCEPTED_ID = 975_402L
        const val LIST_EXPIRED_ID = 975_403L
        const val LIST_REVOKED_ID = 975_404L

        const val PENDING_ID = 975_411L
        const val EXPIRED_ID = 975_412L
        const val ACCEPTED_ID = 975_413L
        const val REVOKED_ID = 975_414L
        const val UNKNOWN_ID = 975_999L
        const val SIGNUP_REVOKED_ID = 975_415L

        const val ROLE_ADMIN_REVOKE_ID = 975_421L
        const val ROLE_LEADER_REVOKE_ID = 975_422L
        const val ROLE_MUSICIAN_REVOKE_ID = 975_423L

        val PENDING_TOKEN: UUID = UUID.fromString("0a4f3c5e-0002-4a11-8b10-000000000001")
        val SIGNUP_REVOKED_TOKEN: UUID = UUID.fromString("0a4f3c5e-0002-4a11-8b10-000000000015")
    }
}
