package com.treintaytres.rehearsal.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import java.sql.Timestamp
import java.time.Instant
import java.util.TreeSet
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping

/**
 * The members of a rehearsal are answered under `/members`, not under `/users`.
 *
 * The route said "users" and returned persons: the id in the body is a `person.id`, and the
 * body carries the person's name and attendance. The `members` endpoints already name a person
 * in this API, so the rehearsal route follows them.
 *
 * The fixture keeps a login whose id differs from the person's, so a response that leaked a
 * login id — or a body that documented itself as a user — would fail these assertions instead
 * of passing them.
 */
@SpringBootTest
@Transactional
class RehearsalMembersRouteTest {

    @Autowired
    private lateinit var controller: RehearsalController

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var handlerMapping: RequestMappingHandlerMapping

    @Autowired
    private lateinit var webContext: WebApplicationContext

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun seed() {
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", GROUP_ID, "Members Section")
        listOf(
            Triple(CONVOKED_PERSON, "Convocada Miembro", GROUP_ID),
            Triple(EXCLUDED_PERSON, "Excluido Miembro", GROUP_ID)
        ).forEach { (personId, fullName, groupId) ->
            jdbc.update(
                "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
                personId, fullName, "600000000", groupId
            )
        }

        // The login id is deliberately a different number from the person's.
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), 'ADMIN', true, ?)",
            CREATOR_LOGIN, "members-creator@members.test", CONVOKED_PERSON
        )
        jdbc.update(
            "INSERT INTO ensayo (id, title, comment, date, location, created_by, state, initial_duration) " +
                "VALUES (?, 'Sectional', '', ?, point(0,0), ?, 'SCHEDULED', '01:00:00')",
            REHEARSAL_ID, Timestamp.from(DATE), CREATOR_LOGIN
        )
        // A rehearsal that can actually exist records the section it was created over: the
        // invited person belongs to it, and the excluded person was dropped from it afterwards.
        jdbc.update(
            "INSERT INTO ensayo_group (ensayo_id, group_id) VALUES (?, ?)",
            REHEARSAL_ID, GROUP_ID
        )
        jdbc.update(
            "INSERT INTO person_ensayo (person_id, ensayo_id, response, attendance, register_at) "
                + "VALUES (?, ?, 'INVITED', 'PENDING', ?)",
            CONVOKED_PERSON, REHEARSAL_ID, Timestamp.from(DATE)
        )

        mvc = MockMvcBuilders.standaloneSetup(controller)
            .setMessageConverters(
                MappingJackson2HttpMessageConverter(jacksonObjectMapper().findAndRegisterModules())
            )
            .build()
    }

    @Test
    fun `the members route answers with the persons the rehearsal convoked`() {
        val result = mvc.perform(get("/rehearsals/$REHEARSAL_ID/members"))
            .andExpect(status().isOk)
            .andReturn()

        val body = body(result)
        assertEquals(1, body.size(), "only the convoked member is listed")
        val member = body[0]
        assertEquals(
            setOf("id", "name", "response", "attendance", "registerAt"),
            fieldNames(member),
            "the row carries a person's identifier, name, answer and mark"
        )
        assertEquals(CONVOKED_PERSON, member.get("id").asLong(), "the id is the person's")
        assertNotEquals(CREATOR_LOGIN, member.get("id").asLong(), "and never the login's")
        assertEquals(personFullName(CONVOKED_PERSON), member.get("name").asText(), "the name is the person's")
        assertEquals("INVITED", member.get("response").asText(), "the answer is the member's")
        assertEquals("PENDING", member.get("attendance").asText(), "the mark is the leader's, and nobody has marked it")
    }

    @Test
    fun `the excluded branch answers with the persons the rehearsal did not convoke`() {
        val result = mvc.perform(get("/rehearsals/$REHEARSAL_ID/members").param("excluded", "true"))
            .andExpect(status().isOk)
            .andReturn()

        val body = body(result)
        val excluded = body.firstOrNull { it.get("id").asLong() == EXCLUDED_PERSON }
            ?: throw AssertionError("the excluded member is missing from ${result.response.contentAsString}")

        assertEquals(setOf("id", "name"), fieldNames(excluded), "an excluded person carries id and name only")
        assertEquals(personFullName(EXCLUDED_PERSON), excluded.get("name").asText(), "the name is the person's")
        assertTrue(
            body.none { it.get("id").asLong() == CONVOKED_PERSON },
            "a convoked member is not excluded"
        )
    }

    @Test
    fun `the members route is mapped and the users route is not`() {
        val patterns = handlerMapping.handlerMethods.keys
            .flatMap { it.patternValues.toList() }
            .toSet()

        assertTrue(MEMBERS_PATTERN in patterns, "the members route must be mapped, patterns were $patterns")
        assertFalse(USERS_PATTERN in patterns, "the users route must be gone, patterns were $patterns")

        // A path with no controller is null here and falls through to the static-resource
        // handler at request time, which is why the assertion is made on the mapping itself.
        assertNull(
            handlerMapping.getHandler(MockHttpServletRequest(webContext.servletContext, "GET", "/rehearsals/$REHEARSAL_ID/users")),
            "the old path must not resolve to a handler"
        )
    }

    private fun body(result: MvcResult): JsonNode =
        jacksonObjectMapper().readTree(result.response.contentAsString)

    private fun personFullName(personId: Long): String =
        jdbc.queryForObject("SELECT fullname FROM person WHERE id = ?", String::class.java, personId)!!

    private fun fieldNames(node: JsonNode): Set<String> {
        val names = TreeSet<String>()
        node.fieldNames().forEachRemaining { names.add(it) }
        return names
    }

    private companion object {
        const val GROUP_ID = 980001L
        const val CONVOKED_PERSON = 980001L
        const val EXCLUDED_PERSON = 980002L
        const val CREATOR_LOGIN = 980009L
        const val REHEARSAL_ID = 980001L

        const val MEMBERS_PATTERN = "/rehearsals/{id}/members"
        const val USERS_PATTERN = "/rehearsals/{id}/users"

        val DATE: Instant = Instant.parse("2027-03-01T18:00:00Z")
    }
}
