package com.treintaytres.rehearsal.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.user.models.Group
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import org.hibernate.resource.jdbc.spi.StatementInspector
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional
import java.sql.Timestamp
import java.time.Instant
import java.util.TreeSet
import java.util.concurrent.atomic.AtomicInteger

/**
 * The month, as one read (S11, S14).
 *
 * `GET /rehearsals` answers the whole month to the people who run the sheet and only the
 * caller's own convocations to a musician, and every row says how many people it convoked and
 * how many marks it already has — so the client can tell which finished rehearsals still have
 * no attendance registered without one detail read per rehearsal.
 *
 * The listing is measured, not read: [CountingStatementInspector] records every JDBC statement
 * the request issues, and the check compares the count for three rehearsals with the count for
 * four. A per-rehearsal query would make the second number grow with the fixture.
 */
@SpringBootTest(
    properties = [
        "spring.jpa.properties.hibernate.session_factory.statement_inspector=" +
            "com.treintaytres.rehearsal.controllers.CountingStatementInspector"
    ]
)
@Transactional
class RehearsalListingRouteTest {

    @Autowired
    private lateinit var controller: RehearsalController

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun seed() {
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", SECTION_A, "Listing A")
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", SECTION_B, "Listing B")

        person(PERSON_A1, "Listing Uno", SECTION_A)
        person(PERSON_A2, "Listing Dos", SECTION_A)
        person(PERSON_A3, "Listing Tres", SECTION_A)
        person(PERSON_LEADER, "Listing Líder", SECTION_B)

        login(LEADER_LOGIN, "listing-leader@listing.test", "GROUP_LEADER", PERSON_LEADER)
        login(MUSICIAN_LOGIN, "listing-musician@listing.test", "MUSICIAN", PERSON_A1)
        login(NO_PERSON_LOGIN, "listing-nobody@listing.test", "MUSICIAN", null)
        login(NO_PERSON_ADMIN, "listing-admin@listing.test", "ADMIN", null)

        rehearsal(CONVOKED_AND_MARKED, "Listing cerrado", DATE_1, SECTION_A)
        rehearsal(CONVOKED_NOT_MARKED, "Listing sin marcar", DATE_2, SECTION_A)
        rehearsal(FOREIGN_ONLY, "Listing ajeno", DATE_3, SECTION_A)

        // Three convoked, two of them marked: the counts are the rehearsal's, not the caller's.
        convoked(CONVOKED_AND_MARKED, PERSON_A1, "CONFIRMED", "ATTENDED")
        convoked(CONVOKED_AND_MARKED, PERSON_A2, "INVITED", "MISSES")
        convoked(CONVOKED_AND_MARKED, PERSON_A3, "INVITED", "PENDING")

        // Two convoked, none marked.
        convoked(CONVOKED_NOT_MARKED, PERSON_A1, "INVITED", "PENDING")
        convoked(CONVOKED_NOT_MARKED, PERSON_A2, "INVITED", "PENDING")

        // The musician is not convoked here, so it must not reach their listing.
        convoked(FOREIGN_ONLY, PERSON_A2, "INVITED", "PENDING")
        convoked(FOREIGN_ONLY, PERSON_A3, "INVITED", "PENDING")

        mvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(
                MappingJackson2HttpMessageConverter(jacksonObjectMapper().findAndRegisterModules())
            )
            .build()
    }

    @AfterEach
    fun clearState() {
        SecurityContextHolder.clearContext()
        CountingStatementInspector.reset()
    }

    @Test
    fun `a leader outside the convocation sees every rehearsal and can read it`() {
        // The leader's own section is not convoked to any of them: the old caller-scoped filter
        // answered an empty month here, and the leader could not run the sheet.
        authenticateAs(LEADER_LOGIN)

        val listed = listing().map { it.get("id").asLong() }.toSet()

        assertTrue(
            listed.containsAll(setOf(CONVOKED_AND_MARKED, CONVOKED_NOT_MARKED, FOREIGN_ONLY)),
            "an organiser reads the whole month, got $listed"
        )
        assertEquals(
            storedRehearsalIds(),
            listed,
            "every stored rehearsal, and not only the ones the caller is convoked to"
        )

        mvc.perform(get("/rehearsals/$CONVOKED_AND_MARKED"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.musicians.length()").value(3))

        // The leader has no row of their own in a rehearsal they were not convoked to, and the
        // row says so instead of claiming an answer and a mark nobody gave.
        val foreign = listing().single { it.get("id").asLong() == FOREIGN_ONLY }
        assertTrue(foreign.get("response").isNull, "no answer of the caller's to report")
        assertTrue(foreign.get("attendance").isNull, "and no mark of the caller's either")
    }

    @Test
    fun `a musician sees only the rehearsals they are convoked to`() {
        authenticateAs(MUSICIAN_LOGIN)

        val rows = listing().associateBy { it.get("id").asLong() }

        assertEquals(
            setOf(CONVOKED_AND_MARKED, CONVOKED_NOT_MARKED),
            rows.keys,
            "a musician reads only their own month"
        )

        val own = rows.getValue(CONVOKED_AND_MARKED)
        assertEquals("CONFIRMED", own.get("response").asText(), "the row carries the caller's own answer")
        assertEquals("ATTENDED", own.get("attendance").asText(), "and the caller's own mark")
        assertEquals(3, own.get("convoked").asInt(), "the counts are the rehearsal's, not the caller's")
        assertEquals(2, own.get("marked").asInt())
    }

    @Test
    fun `an admin without a linked person still reads the whole month`() {
        // The role is what lets an administrator run the band, and an account created before
        // anybody linked it to a person is still an administrator: answering an empty month would
        // hide every rehearsal from the one role that is allowed to see them all.
        authenticateAs(NO_PERSON_ADMIN, Role.ADMIN, null, null)

        assertEquals(
            storedRehearsalIds(),
            listing().map { it.get("id").asLong() }.toSet(),
            "an admin reads every rehearsal without needing a person"
        )
    }

    @Test
    fun `an account with no linked person reads an empty month`() {
        authenticateAs(NO_PERSON_LOGIN)

        assertEquals(0, listing().size, "a login without a person is convoked to nothing")
    }

    @Test
    fun `each rehearsal says how many it convoked and how many marks it has`() {
        authenticateAs(LEADER_LOGIN)

        val rows = listing().associateBy { it.get("id").asLong() }

        val marked = rows.getValue(CONVOKED_AND_MARKED)
        assertEquals(
            setOf("id", "title", "date", "state", "response", "attendance", "convoked", "marked", "attendanceRecorded"),
            fieldNames(marked),
            "the row carries the rehearsal, the caller's own row and the counts"
        )
        assertEquals(3, marked.get("convoked").asInt(), "three people were convoked")
        assertEquals(2, marked.get("marked").asInt(), "two of them already carry a mark")
        assertTrue(marked.get("attendanceRecorded").asBoolean(), "so the attendance is registered")

        val unmarked = rows.getValue(CONVOKED_NOT_MARKED)
        assertEquals(2, unmarked.get("convoked").asInt())
        assertEquals(0, unmarked.get("marked").asInt())
        assertFalse(unmarked.get("attendanceRecorded").asBoolean(), "a rehearsal nobody marked is still open")
    }

    @Test
    fun `the listing issues no per-rehearsal query`() {
        authenticateAs(LEADER_LOGIN)

        val before = listing().size
        CountingStatementInspector.reset()
        assertEquals(before, listing().size)
        val beforeStatements = CountingStatementInspector.count()

        rehearsal(SECOND_PAGE, "Listing nuevo", DATE_4, SECTION_A)
        convoked(SECOND_PAGE, PERSON_A1, "INVITED", "PENDING")

        CountingStatementInspector.reset()
        assertEquals(before + 1, listing().size, "the extra rehearsal is part of the month")
        val afterStatements = CountingStatementInspector.count()

        assertEquals(
            beforeStatements,
            afterStatements,
            "a rehearsal costs no extra statement: $beforeStatements statements for $before, " +
                "$afterStatements for ${before + 1}"
        )
        assertTrue(
            beforeStatements in 1..4,
            "the listing is drawn in a constant number of statements, got $beforeStatements"
        )
    }

    private fun storedRehearsalIds(): Set<Long> =
        jdbc.queryForList("SELECT id FROM ensayo", Long::class.java).mapNotNull { it }.toSet()

    private fun listing(): List<JsonNode> {
        val result: MvcResult = mvc.perform(get("/rehearsals")).andExpect(status().isOk).andReturn()
        return jacksonObjectMapper().readTree(result.response.contentAsString).toList()
    }

    private fun fieldNames(node: JsonNode): Set<String> {
        val names = TreeSet<String>()
        node.fieldNames().forEachRemaining { names.add(it) }
        return names
    }

    private fun person(id: Long, fullName: String, sectionId: Long) {
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            id, fullName, "600000000", sectionId
        )
    }

    private fun login(id: Long, email: String, role: String, personId: Long?) {
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), CAST(? AS role), true, ?)",
            id, email, role, personId
        )
    }

    private fun rehearsal(id: Long, title: String, date: Instant, sectionId: Long) {
        jdbc.update(
            "INSERT INTO ensayo (id, title, comment, date, location, created_by, state, initial_duration) " +
                "VALUES (?, ?, '', ?, NULL, ?, 'SCHEDULED', '01:00:00')",
            id, title, Timestamp.from(date), LEADER_LOGIN
        )
        jdbc.update("INSERT INTO ensayo_group (ensayo_id, group_id) VALUES (?, ?)", id, sectionId)
    }

    private fun convoked(rehearsalId: Long, personId: Long, response: String, attendance: String) {
        jdbc.update(
            "INSERT INTO person_ensayo (person_id, ensayo_id, response, attendance, register_at) " +
                "VALUES (?, ?, CAST(? AS public.member_response), CAST(? AS public.attendance_mark), now())",
            personId, rehearsalId, response, attendance
        )
    }

    private fun authenticateAs(loginId: Long, role: Role, personId: Long?, sectionId: Long?) {
        val user = User().apply {
            id = loginId
            email = "listing@listing.test"
            this.role = role
            personId?.let {
                this.person = Person().apply {
                    id = it
                    fullName = "Listing"
                    sectionId?.let { section -> this.group = Group().apply { id = section } }
                }
            }
        }
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(user, null, user.authorities)
    }

    private fun authenticateAs(loginId: Long) {
        when (loginId) {
            LEADER_LOGIN -> authenticateAs(LEADER_LOGIN, Role.GROUP_LEADER, PERSON_LEADER, SECTION_B)
            MUSICIAN_LOGIN -> authenticateAs(MUSICIAN_LOGIN, Role.MUSICIAN, PERSON_A1, SECTION_A)
            else -> authenticateAs(NO_PERSON_LOGIN, Role.MUSICIAN, null, null)
        }
    }

    private companion object {
        const val SECTION_A = 970_001L
        const val SECTION_B = 970_002L

        const val PERSON_A1 = 971_001L
        const val PERSON_A2 = 971_002L
        const val PERSON_A3 = 971_003L
        const val PERSON_LEADER = 971_010L

        const val LEADER_LOGIN = 972_001L
        const val MUSICIAN_LOGIN = 972_002L
        const val NO_PERSON_LOGIN = 972_003L
        const val NO_PERSON_ADMIN = 972_004L

        const val CONVOKED_AND_MARKED = 973_001L
        const val CONVOKED_NOT_MARKED = 973_002L
        const val FOREIGN_ONLY = 973_003L
        const val SECOND_PAGE = 973_004L

        val DATE_1: Instant = Instant.parse("2027-05-01T18:00:00Z")
        val DATE_2: Instant = Instant.parse("2027-05-08T18:00:00Z")
        val DATE_3: Instant = Instant.parse("2027-05-15T18:00:00Z")
        val DATE_4: Instant = Instant.parse("2027-05-22T18:00:00Z")
    }
}

/**
 * Counts the JDBC statements the session issues, so the listing's round trips can be asserted.
 *
 * Hibernate instantiates it by class name from the property the test sets, which is why it is a
 * plain class with a no-argument constructor and a static counter.
 */
class CountingStatementInspector : StatementInspector {

    override fun inspect(sql: String): String {
        COUNTER.incrementAndGet()
        return sql
    }

    companion object {
        private val COUNTER = AtomicInteger()

        fun reset() = COUNTER.set(0)

        fun count(): Int = COUNTER.get()
    }
}
