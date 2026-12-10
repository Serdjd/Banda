package com.treintaytres.user.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.TreeSet
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional

/**
 * A year of the profile counts both facts, one row per combination (S10).
 *
 * The member's year is seeded with exactly one convocation for each of the nine pairs of
 * `response` x `attendance`, so every counter is hand-computable and no counter can be passed
 * by accident:
 *
 * | response   | attendance | counts towards                     |
 * |------------|------------|------------------------------------|
 * | `INVITED`  | `PENDING`  | noAnswer, unmarked                 |
 * | `INVITED`  | `ATTENDED` | noAnswer, attended                 |
 * | `INVITED`  | `MISSES`   | noAnswer, missed                   |
 * | `CONFIRMED`| `PENDING`  | confirmed, unmarked                |
 * | `CONFIRMED`| `ATTENDED` | confirmed, attended                |
 * | `CONFIRMED`| `MISSES`   | confirmed, missed, confirmedButMissed |
 * | `DENIED`   | `PENDING`  | denied, unmarked                   |
 * | `DENIED`   | `ATTENDED` | denied, attended                   |
 * | `DENIED`   | `MISSES`   | denied, missed                     |
 *
 * So `convoked = 9`, `confirmed = denied = noAnswer = 3`, `attended = missed = unmarked = 3`
 * and `confirmedButMissed = 1` — "said they would come and did not" is one number.
 *
 * A colleague holds a `CONFIRMED` + `MISSES` row in the same year, which is the row that would
 * move three counters if the query stopped filtering by person.
 */
@SpringBootTest
@Transactional
class MemberAttendanceCountersTest {

    @Autowired
    private lateinit var controller: MemberProfileController

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun seed() {
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", GROUP_ID, "Sección de Cuerda")
        listOf(
            Triple(PERSON, "Eva Dos Hechos", GROUP_ID),
            Triple(COLLEAGUE, "Extraño Dos Hechos", GROUP_ID)
        ).forEach { (personId, fullName, groupId) ->
            jdbc.update(
                "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
                personId, fullName, "600000000", groupId
            )
        }
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), CAST(? AS role), true, NULL)",
            ADMIN_USER, "counters-admin@profile.test", Role.ADMIN.name
        )

        COMBINATIONS.forEachIndexed { index, (response, attendance) ->
            val rehearsalId = FIRST_REHEARSAL + index
            rehearsal(rehearsalId, DATE.plusSeconds(index * 86_400L))
            convoke(PERSON, rehearsalId, response, attendance)
        }

        // The same pair as combination 6, on another member: a query that forgot the person
        // would report confirmedButMissed = 2 and confirmed = 4.
        convoke(COLLEAGUE, FIRST_REHEARSAL, "CONFIRMED", "MISSES")

        mvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(
                MappingJackson2HttpMessageConverter(jacksonObjectMapper().findAndRegisterModules())
            )
            .build()

        authenticateAsAdmin()
    }

    @AfterEach
    fun clearSecurityContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `one row per combination matches every counter`() {
        val year = onlyYear()

        assertEquals(
            setOf("year", "convoked", "confirmed", "denied", "attended", "missed", "noAnswer", "unmarked", "confirmedButMissed"),
            fieldNames(year),
            "a year reports both facts and the pair that only exists between them"
        )
        assertEquals(2026, year.get("year").asInt())
        assertEquals(9, year.get("convoked").asInt(), "nine convocations")
        assertEquals(3, year.get("confirmed").asInt(), "three rows answered CONFIRMED")
        assertEquals(3, year.get("denied").asInt(), "three rows answered DENIED")
        assertEquals(3, year.get("noAnswer").asInt(), "three rows nobody answered")
        assertEquals(3, year.get("attended").asInt(), "three rows marked ATTENDED")
        assertEquals(3, year.get("missed").asInt(), "three rows marked MISSES")
        assertEquals(3, year.get("unmarked").asInt(), "three rows the leader has not marked yet")
        assertEquals(1, year.get("confirmedButMissed").asInt(), "confirmed and then missed: exactly one row")
    }

    @Test
    fun `each fact partitions the convocations`() {
        val year = onlyYear()

        assertEquals(
            year.get("convoked").asInt(),
            year.get("confirmed").asInt() + year.get("denied").asInt() + year.get("noAnswer").asInt(),
            "every convocation carries exactly one answer, so the three answers add up to convoked"
        )
        assertEquals(
            year.get("convoked").asInt(),
            year.get("attended").asInt() + year.get("missed").asInt() + year.get("unmarked").asInt(),
            "every convocation carries exactly one mark, so the three marks add up to convoked"
        )
        assertTrue(
            year.get("confirmedButMissed").asInt() <= year.get("confirmed").asInt(),
            "a confirmed-but-missed row is also a confirmed row"
        )
    }

    private fun onlyYear(): JsonNode {
        val result: MvcResult = mvc.perform(MockMvcRequestBuilders.get("/members/{id}/profile", PERSON))
            .andReturn()
        assertEquals(200, result.response.status, result.response.contentAsString)

        val attendance = jacksonObjectMapper().readTree(result.response.contentAsString).get("attendance")
        assertEquals(1, attendance.size(), "only one year was seeded: $attendance")
        return attendance[0]
    }

    private fun fieldNames(node: JsonNode): Set<String> {
        val names = TreeSet<String>()
        node.fieldNames().forEachRemaining { names.add(it) }
        return names
    }

    /**
     * The date is bound as an offset date-time, never as a bare `Timestamp`: the column is a
     * `timestamp with time zone`, and a `Timestamp` would be rendered in the JVM's default zone
     * while PostgreSQL reads it in the session's.
     */
    private fun rehearsal(id: Long, date: Instant) =
        jdbc.update(
            "INSERT INTO ensayo (id, title, comment, date, location, created_by, state, initial_duration) " +
                "VALUES (?, 'Ensayo', '', ?, point(0,0), ?, 'SCHEDULED', '01:00:00')",
            id, OffsetDateTime.ofInstant(date, ZoneOffset.UTC), ADMIN_USER
        )

    private fun convoke(personId: Long, rehearsalId: Long, response: String, attendance: String) =
        jdbc.update(
            "INSERT INTO person_ensayo (person_id, ensayo_id, response, attendance, register_at) " +
                "VALUES (?, ?, CAST(? AS member_response), CAST(? AS attendance_mark), NULL)",
            personId, rehearsalId, response, attendance
        )

    private fun authenticateAsAdmin() {
        val user = User().apply {
            id = ADMIN_USER
            email = "counters-admin@profile.test"
            role = Role.ADMIN
        }
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(user, null, user.authorities)
    }

    private companion object {
        const val GROUP_ID = 985001L
        const val PERSON = 985101L
        const val COLLEAGUE = 985102L
        const val ADMIN_USER = 985201L

        const val FIRST_REHEARSAL = 985301L

        val DATE: Instant = Instant.parse("2026-01-10T20:00:00Z")

        /** The nine pairs, in the order the year table above lists them. */
        val COMBINATIONS: List<Pair<String, String>> = listOf(
            "INVITED" to "PENDING",
            "INVITED" to "ATTENDED",
            "INVITED" to "MISSES",
            "CONFIRMED" to "PENDING",
            "CONFIRMED" to "ATTENDED",
            "CONFIRMED" to "MISSES",
            "DENIED" to "PENDING",
            "DENIED" to "ATTENDED",
            "DENIED" to "MISSES"
        )
    }
}
