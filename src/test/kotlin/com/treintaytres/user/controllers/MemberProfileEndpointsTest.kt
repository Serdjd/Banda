package com.treintaytres.user.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.rehearsal.models.Attendance
import com.treintaytres.rehearsal.models.MemberResponse
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

/**
 * The profile aggregate and who may read it (S8).
 *
 * The fixture is hand-computed and kept deliberately small, so every number in the response
 * can be counted by eye. Each row carries the answer and the mark a row of the old single
 * column would get from `V7`, so the four original counters read exactly what they read before
 * and the three new ones are the addition (S10):
 *
 * - 2026: three rows — `DENIED`/`PENDING`, `CONFIRMED`/`PENDING`, `INVITED`/`ATTENDED` — so
 *   convoked 3, confirmed 1, denied 1, attended 1, missed 0, plus noAnswer 1, unmarked 2,
 *   confirmedButMissed 0.
 * - 2025: four rows — `INVITED`/`ATTENDED`, `CONFIRMED`/`PENDING`, `INVITED`/`MISSES`,
 *   `INVITED`/`PENDING` — so convoked 4, confirmed 1, denied 0, attended 1, missed 1, plus
 *   noAnswer 3, unmarked 2, confirmedButMissed 0.
 *
 * A colleague keeps one row in 2026 as well, so a query that forgot to filter by person would
 * move the numbers and fail the assertions instead of passing them.
 */
@SpringBootTest
@Transactional
class MemberProfileEndpointsTest {

    @Autowired
    private lateinit var controller: MemberProfileController

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun seed() {
        section(GROUP_ID, "Sección de Cuerda")
        section(OTHER_GROUP_ID, "Sección de Percusión")

        member(PERSON_WITH_STATS, "Ana Dos Años", GROUP_ID, "photos/ana-dos-anos.png")
        member(PERSON_NO_ATTENDANCE, "Beto Sin Ensayos", OTHER_GROUP_ID, null)
        member(PERSON_COLLEAGUE, "Carla Instrumentista", GROUP_ID, "photos/carla.png")
        member(PERSON_NEW_YEAR, "Dora Nochevieja", GROUP_ID, null)

        instrument(INSTRUMENT_A, "Instrumento de prueba A")
        instrument(INSTRUMENT_B, "Instrumento de prueba B")
        // Linked in reverse alphabetical order on purpose: the profile sorts them by name,
        // and nothing about the link order may show through.
        plays(PERSON_WITH_STATS, INSTRUMENT_B)
        plays(PERSON_WITH_STATS, INSTRUMENT_A)
        // The primary is the lowest id's *opposite*, so the flag cannot be passed by the
        // order of the join rows, by the name order or by the lowest id: it is the column.
        primaryInstrument(PERSON_WITH_STATS, INSTRUMENT_B)

        actor(USER_SELF, "self@profile.test", Role.MUSICIAN, PERSON_WITH_STATS)
        actor(USER_COLLEAGUE, "colleague@profile.test", Role.MUSICIAN, PERSON_COLLEAGUE)
        actor(USER_ADMIN, "admin@profile.test", Role.ADMIN, null)
        actor(USER_LEADER, "leader@profile.test", Role.GROUP_LEADER, null)
        actor(USER_WITHOUT_PERSON, "no-person@profile.test", Role.MUSICIAN, null)

        rehearsal(REHEARSAL_2025_ATTENDED, Instant.parse("2025-03-10T20:00:00Z"))
        rehearsal(REHEARSAL_2025_CONFIRMED, Instant.parse("2025-05-20T20:00:00Z"))
        rehearsal(REHEARSAL_2025_MISSES, Instant.parse("2025-09-12T20:00:00Z"))
        rehearsal(REHEARSAL_2025_INVITED, Instant.parse("2025-11-20T20:00:00Z"))
        rehearsal(REHEARSAL_2026_DENIED, Instant.parse("2026-02-05T20:00:00Z"))
        rehearsal(REHEARSAL_2026_CONFIRMED, Instant.parse("2026-04-15T20:00:00Z"))
        rehearsal(REHEARSAL_2026_ATTENDED, Instant.parse("2026-06-30T20:00:00Z"))
        // 23:30 UTC on 31 December is already 00:30 on 1 January in the band's calendar.
        rehearsal(REHEARSAL_NEW_YEAR, Instant.parse("2025-12-31T23:30:00Z"))

        convoke(PERSON_WITH_STATS, REHEARSAL_2025_ATTENDED, MemberResponse.INVITED, Attendance.ATTENDED)
        convoke(PERSON_WITH_STATS, REHEARSAL_2025_CONFIRMED, MemberResponse.CONFIRMED, Attendance.PENDING)
        convoke(PERSON_WITH_STATS, REHEARSAL_2025_MISSES, MemberResponse.INVITED, Attendance.MISSES)
        convoke(PERSON_WITH_STATS, REHEARSAL_2025_INVITED, MemberResponse.INVITED, Attendance.PENDING)
        convoke(PERSON_WITH_STATS, REHEARSAL_2026_DENIED, MemberResponse.DENIED, Attendance.PENDING)
        convoke(PERSON_WITH_STATS, REHEARSAL_2026_CONFIRMED, MemberResponse.CONFIRMED, Attendance.PENDING)
        convoke(PERSON_WITH_STATS, REHEARSAL_2026_ATTENDED, MemberResponse.INVITED, Attendance.ATTENDED)

        // Another member's row in the same year: it must not be counted for anybody else.
        convoke(PERSON_COLLEAGUE, REHEARSAL_2026_ATTENDED, MemberResponse.INVITED, Attendance.ATTENDED)

        convoke(PERSON_NEW_YEAR, REHEARSAL_NEW_YEAR, MemberResponse.INVITED, Attendance.ATTENDED)

        mvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(
                MappingJackson2HttpMessageConverter(jacksonObjectMapper().findAndRegisterModules())
            )
            .build()
    }

    @AfterEach
    fun clearSecurityContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `the profile response is exactly the documented shape`() {
        authenticateAs(USER_ADMIN, null, Role.ADMIN)

        val expected = """
            {"id":980101,"fullName":"Ana Dos Años","photoPath":"photos/ana-dos-anos.png","email":"self@profile.test","section":"Sección de Cuerda","playedInstruments":[{"id":980401,"name":"Instrumento de prueba A","primary":false},{"id":980402,"name":"Instrumento de prueba B","primary":true}],"attendance":[{"year":2026,"convoked":3,"confirmed":1,"denied":1,"attended":1,"missed":0,"noAnswer":1,"unmarked":2,"confirmedButMissed":0},{"year":2025,"convoked":4,"confirmed":1,"denied":0,"attended":1,"missed":1,"noAnswer":3,"unmarked":2,"confirmedButMissed":0}]}
        """.trimIndent()

        assertEquals(
            expected,
            performGet("/members/{id}/profile", PERSON_WITH_STATS).response.contentAsString
        )
    }

    @Test
    fun `attendance statistics cover both years newest first with both facts`() {
        authenticateAs(USER_SELF, PERSON_WITH_STATS, Role.MUSICIAN)

        val profile = bodyOf(performGet("/members/{id}/profile", PERSON_WITH_STATS), 200)
        val statistics = profile.get("attendance")

        assertEquals(2, statistics.size(), "only the two convoked years may appear: $statistics")

        statistics.get(0).let { year ->
            assertEquals(2026, year.get("year").asInt(), "the newest year comes first")
            assertEquals(3, year.get("convoked").asInt(), "three rows in 2026")
            assertEquals(1, year.get("confirmed").asInt(), "one CONFIRMED in 2026")
            assertEquals(1, year.get("denied").asInt(), "one DENIED in 2026")
            assertEquals(1, year.get("attended").asInt(), "one ATTENDED in 2026")
            assertEquals(0, year.get("missed").asInt(), "no MISSES in 2026")
            assertEquals(1, year.get("noAnswer").asInt(), "one row nobody answered in 2026")
            assertEquals(2, year.get("unmarked").asInt(), "two rows the leader has not marked in 2026")
            assertEquals(0, year.get("confirmedButMissed").asInt(), "nobody confirmed and then missed in 2026")
        }

        statistics.get(1).let { year ->
            assertEquals(2025, year.get("year").asInt(), "the older year comes second")
            assertEquals(4, year.get("convoked").asInt(), "four rows in 2025")
            assertEquals(1, year.get("confirmed").asInt(), "one CONFIRMED in 2025")
            assertEquals(0, year.get("denied").asInt(), "no DENIED in 2025")
            assertEquals(1, year.get("attended").asInt(), "one ATTENDED in 2025")
            assertEquals(1, year.get("missed").asInt(), "one MISSES in 2025")
            assertEquals(3, year.get("noAnswer").asInt(), "three rows nobody answered in 2025")
            assertEquals(2, year.get("unmarked").asInt(), "two rows the leader has not marked in 2025")
            assertEquals(0, year.get("confirmedButMissed").asInt(), "no row confirms and misses in 2025")
        }
    }

    @Test
    fun `a member with no attendance gets an empty statistics list and the rest of the profile`() {
        authenticateAs(USER_ADMIN, null, Role.ADMIN)

        val profile = bodyOf(performGet("/members/{id}/profile", PERSON_NO_ATTENDANCE), 200)
        val statistics = profile.get("attendance")

        assertTrue(statistics.isArray, "the statistics are a list, never null: $profile")
        assertEquals(0, statistics.size(), "no fabricated zeroed year: $statistics")
        assertEquals(PERSON_NO_ATTENDANCE, profile.get("id").asLong())
        assertEquals("Beto Sin Ensayos", profile.get("fullName").asText())
        assertEquals("Sección de Percusión", profile.get("section").asText())
        assertTrue(profile.get("playedInstruments").isArray)
        assertEquals(0, profile.get("playedInstruments").size(), "no instruments is an empty list, not null")
    }

    @Test
    fun `the profile carries the section and each played instrument with its id, name and primary flag`() {
        authenticateAs(USER_SELF, PERSON_WITH_STATS, Role.MUSICIAN)

        val profile = bodyOf(performGet("/members/{id}/profile", PERSON_WITH_STATS), 200)

        assertEquals("Sección de Cuerda", profile.get("section").asText(), "a person belongs to exactly one section")

        val instruments = profile.get("playedInstruments")
        assertEquals(2, instruments.size(), "both played instruments are reported: $instruments")
        assertEquals(
            listOf(
                Triple(INSTRUMENT_A, "Instrumento de prueba A", false),
                Triple(INSTRUMENT_B, "Instrumento de prueba B", true)
            ),
            instruments.map {
                Triple(it.get("id").asLong(), it.get("name").asText(), it.get("primary").asBoolean())
            },
            "an id to send back, a name to render and exactly one flag: $instruments"
        )
        assertEquals(1, instruments.count { it.get("primary").asBoolean() }, "exactly one instrument is primary")
    }

    @Test
    fun `the photo is returned exactly as stored and null when the member has none`() {
        authenticateAs(USER_ADMIN, null, Role.ADMIN)

        val profile = bodyOf(performGet("/members/{id}/profile", PERSON_WITH_STATS), 200)

        assertEquals("photos/ana-dos-anos.png", profile.get("photoPath").asText())
        assertFalse(profile.has("photoUrl"), "the field is a path, so the wire must not promise a URL: $profile")

        val photoless = bodyOf(performGet("/members/{id}/profile", PERSON_NO_ATTENDANCE), 200).get("photoPath")
        assertTrue(photoless.isNull, "a member without a photo has no photoPath, not a placeholder: $photoless")
    }

    @Test
    fun `the profile carries the linked account email and null when the member has no account`() {
        authenticateAs(USER_ADMIN, null, Role.ADMIN)

        val withAccount = bodyOf(performGet("/members/{id}/profile", PERSON_WITH_STATS), 200)
        assertEquals(
            "self@profile.test",
            withAccount.get("email").asText(),
            "the profile reports the email of the member's linked account: $withAccount"
        )

        val withoutAccount = bodyOf(performGet("/members/{id}/profile", PERSON_NO_ATTENDANCE), 200)
        val missingEmail = withoutAccount.get("email")
        assertTrue(
            missingEmail.isNull,
            "a member with no user account has no email to report, not a placeholder: $withoutAccount"
        )

        authenticateAs(USER_SELF, PERSON_WITH_STATS, Role.MUSICIAN)
        val own = bodyOf(performGet("/members/me/profile"), 200)
        assertEquals(
            "self@profile.test",
            own.get("email").asText(),
            "the own profile reports the caller's own account email: $own"
        )
    }

    @Test
    fun `a musician reading another member profile is refused and every allowed reader passes`() {
        authenticateAs(USER_COLLEAGUE, PERSON_COLLEAGUE, Role.MUSICIAN)
        val refusal = bodyOf(performGet("/members/{id}/profile", PERSON_WITH_STATS), 403)

        assertEquals(403, refusal.get("status").asInt())
        assertEquals("Forbidden", refusal.get("title").asText())
        assertEquals(
            "You are not allowed to see the profile of member $PERSON_WITH_STATS",
            refusal.get("detail").asText()
        )
        assertEquals("You are not allowed to access this resource", refusal.get("properties").get("description").asText())

        // The owner, an administrator and a group leader all read the same target.
        listOf(
            Actor(USER_SELF, PERSON_WITH_STATS, Role.MUSICIAN),
            Actor(USER_ADMIN, null, Role.ADMIN),
            Actor(USER_LEADER, null, Role.GROUP_LEADER)
        ).forEach { actor ->
            authenticateAs(actor.userId, actor.personId, actor.role)
            val profile = bodyOf(performGet("/members/{id}/profile", PERSON_WITH_STATS), 200)
            assertEquals(PERSON_WITH_STATS, profile.get("id").asLong(), "${actor.role} may read any profile")
        }
    }

    @Test
    fun `a musician asking for an unknown id is refused without learning whether it exists`() {
        authenticateAs(USER_SELF, PERSON_WITH_STATS, Role.MUSICIAN)

        // The caller is measured against the id before the member is resolved, so the refusal
        // is the same whether or not the id exists: a musician probing ids cannot read the
        // status as an existence oracle. An existing id answers exactly this 403 too.
        val refusal = bodyOf(performGet("/members/{id}/profile", UNKNOWN_PERSON), 403)

        assertEquals(
            403,
            refusal.get("status").asInt(),
            "the refusal does not depend on the id existing"
        )
        assertEquals("Forbidden", refusal.get("title").asText())
        assertEquals(
            "You are not allowed to see the profile of member $UNKNOWN_PERSON",
            refusal.get("detail").asText()
        )
        assertEquals("You are not allowed to access this resource", refusal.get("properties").get("description").asText())
        assertFalse(refusal.has("fullName"), "the refusal leaks no member data: $refusal")
        assertFalse(refusal.has("photoPath"), "the refusal leaks no member data: $refusal")
        assertFalse(refusal.has("attendance"), "the refusal leaks no member data: $refusal")

        // A caller who may read anybody does reach the lookup, so the missing id is a 404.
        authenticateAs(USER_ADMIN, null, Role.ADMIN)
        val notFound = bodyOf(performGet("/members/{id}/profile", UNKNOWN_PERSON), 404)

        assertEquals(404, notFound.get("status").asInt())
        assertEquals("Not Found", notFound.get("title").asText())
        assertEquals("Member with id $UNKNOWN_PERSON not found", notFound.get("detail").asText())
        assertFalse(notFound.has("fullName"), "the 404 leaks no member data: $notFound")
        assertFalse(notFound.has("photoPath"), "the 404 leaks no member data: $notFound")
        assertFalse(notFound.has("attendance"), "the 404 leaks no member data: $notFound")
    }

    @Test
    fun `the own profile answers the same shape as the other member route`() {
        authenticateAs(USER_SELF, PERSON_WITH_STATS, Role.MUSICIAN)

        val own = bodyOf(performGet("/members/me/profile"), 200)
        val byId = bodyOf(performGet("/members/{id}/profile", PERSON_WITH_STATS), 200)

        assertEquals(byId, own, "both routes answer the same profile in the same shape")
        assertEquals(PERSON_WITH_STATS, own.get("id").asLong())
        assertEquals("Ana Dos Años", own.get("fullName").asText())
    }

    @Test
    fun `a caller without a linked member gets a client error instead of a server error`() {
        authenticateAs(USER_WITHOUT_PERSON, null, Role.MUSICIAN)

        val refusal = bodyOf(performGet("/members/me/profile"), 404)

        assertEquals(404, refusal.get("status").asInt(), "a caller with no profile is not a server fault")
        assertEquals(
            "The authenticated user has no member profile, so there is no profile to show",
            refusal.get("detail").asText()
        )
    }

    @Test
    fun `the year of a rehearsal is read in the band calendar and not in UTC`() {
        authenticateAs(USER_ADMIN, null, Role.ADMIN)

        val statistics = bodyOf(performGet("/members/{id}/profile", PERSON_NEW_YEAR), 200).get("attendance")

        assertEquals(1, statistics.size())
        assertEquals(
            2026,
            statistics.get(0).get("year").asInt(),
            "23:30 UTC on 31 December is 00:30 on 1 January in Europe/Madrid, so the rehearsal belongs to 2026"
        )
        assertEquals(1, statistics.get(0).get("convoked").asInt())
        assertEquals(1, statistics.get(0).get("attended").asInt())
    }

    private fun bodyOf(result: MvcResult, expectedStatus: Int): JsonNode {
        assertEquals(expectedStatus, result.response.status, result.response.contentAsString)
        if (expectedStatus >= 400) {
            assertEquals(
                MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                result.response.contentType,
                "every refusal keeps the handler's problem-detail shape"
            )
        }
        return jacksonObjectMapper().readTree(result.response.contentAsString)
    }

    private fun performGet(path: String, vararg pathVariables: Any): MvcResult =
        mvc.perform(MockMvcRequestBuilders.get(path, *pathVariables)).andReturn()

    private fun section(id: Long, name: String) =
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", id, name)

    private fun member(id: Long, fullName: String, groupId: Long, photoPath: String?) =
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id, photo_url) VALUES (?, ?, ?, false, ?, ?)",
            id, fullName, "600000000", groupId, photoPath
        )

    private fun instrument(id: Long, name: String) =
        jdbc.update("INSERT INTO played_instrument_type (id, name, active) VALUES (?, ?, true)", id, name)

    private fun plays(personId: Long, instrumentId: Long) =
        jdbc.update(
            "INSERT INTO person_played_instrument_type (person_id, played_instrument_type_id) VALUES (?, ?)",
            personId, instrumentId
        )

    private fun primaryInstrument(personId: Long, instrumentId: Long) =
        jdbc.update(
            "UPDATE person SET primary_played_instrument_type_id = ? WHERE id = ?",
            instrumentId, personId
        )

    private fun actor(userId: Long, email: String, role: Role, personId: Long?) =
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), CAST(? AS role), true, ?)",
            userId, email, role.name, personId
        )

    /**
     * The date is bound as an offset date-time, never as a bare `Timestamp`: the column is a
     * `timestamp with time zone`, and a `Timestamp` would be rendered in the JVM's default
     * zone while PostgreSQL reads it in the session's, which is exactly the shift the
     * year-boundary test is about.
     */
    private fun rehearsal(id: Long, date: Instant) =
        jdbc.update(
            "INSERT INTO ensayo (id, title, comment, date, location, created_by, state, initial_duration) " +
                "VALUES (?, 'Ensayo', '', ?, point(0,0), ?, 'SCHEDULED', '01:00:00')",
            id, OffsetDateTime.ofInstant(date, ZoneOffset.UTC), USER_ADMIN
        )

    private fun convoke(personId: Long, rehearsalId: Long, response: MemberResponse, attendance: Attendance) =
        jdbc.update(
            "INSERT INTO person_ensayo (person_id, ensayo_id, response, attendance, register_at) " +
                "VALUES (?, ?, CAST(? AS member_response), CAST(? AS attendance_mark), NULL)",
            personId, rehearsalId, response.name, attendance.name
        )

    private fun authenticateAs(userId: Long, personId: Long?, role: Role) {
        val user = User().apply {
            id = userId
            email = "user-$userId@profile.test"
            this.role = role
            if (personId != null) person = Person().apply { id = personId }
        }
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(user, null, user.authorities)
    }

    private data class Actor(val userId: Long, val personId: Long?, val role: Role)

    private companion object {
        const val GROUP_ID = 980001L
        const val OTHER_GROUP_ID = 980002L

        const val PERSON_WITH_STATS = 980101L
        const val PERSON_NO_ATTENDANCE = 980102L
        const val PERSON_COLLEAGUE = 980103L
        const val PERSON_NEW_YEAR = 980104L
        const val UNKNOWN_PERSON = 989999L

        const val USER_SELF = 980201L
        const val USER_COLLEAGUE = 980202L
        const val USER_ADMIN = 980203L
        const val USER_LEADER = 980204L
        const val USER_WITHOUT_PERSON = 980205L

        const val REHEARSAL_2025_ATTENDED = 980301L
        const val REHEARSAL_2025_CONFIRMED = 980302L
        const val REHEARSAL_2025_MISSES = 980303L
        const val REHEARSAL_2025_INVITED = 980304L
        const val REHEARSAL_2026_DENIED = 980305L
        const val REHEARSAL_2026_CONFIRMED = 980306L
        const val REHEARSAL_2026_ATTENDED = 980307L
        const val REHEARSAL_NEW_YEAR = 980308L

        const val INSTRUMENT_A = 980401L
        const val INSTRUMENT_B = 980402L
    }
}
