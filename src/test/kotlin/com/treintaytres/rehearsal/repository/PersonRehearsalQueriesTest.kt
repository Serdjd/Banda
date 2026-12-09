package com.treintaytres.rehearsal.repository

import java.sql.Timestamp
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Transactional

/**
 * The two rewritten projection queries still answer through `person`.
 *
 * Both used to read attendance through `ur.user`; after the re-key they read `pr.person`.
 * A projection that stops matching its select list fails at query execution time, not at
 * startup, so each is exercised against real rows.
 */
@SpringBootTest
@Transactional
class PersonRehearsalQueriesTest {

    @Autowired
    private lateinit var personRehearsalRepository: PersonRehearsalRepository

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @BeforeEach
    fun seed() {
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", GROUP_ID, "Query Section")
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            MEMBER_ID, "Queried Member", "600000001", GROUP_ID
        )
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), 'MUSICIAN', true, ?)",
            MEMBER_USER_ID, "queried@example.test", MEMBER_ID
        )
        jdbc.update(
            "INSERT INTO ensayo (id, title, comment, date, location, created_by, state, initial_duration) " +
                "VALUES (?, 'Queried Rehearsal', '', now(), point(1,2), ?, 'SCHEDULED', '01:00:00')",
            REHEARSAL_ID, MEMBER_USER_ID
        )
        jdbc.update(
            "INSERT INTO person_ensayo (person_id, ensayo_id, response, attendance, register_at) "
                + "VALUES (?, ?, 'CONFIRMED', 'ATTENDED', ?)",
            MEMBER_ID, REHEARSAL_ID, Timestamp.from(REGISTERED_AT)
        )
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            SECOND_MEMBER_ID, "Queried Colleague", "600000002", GROUP_ID
        )
        jdbc.update(
            "INSERT INTO person_ensayo (person_id, ensayo_id, response, attendance, register_at) "
                + "VALUES (?, ?, 'INVITED', 'PENDING', ?)",
            SECOND_MEMBER_ID, REHEARSAL_ID, Timestamp.from(REGISTERED_AT)
        )
    }

    @Test
    fun `persons of a rehearsal are read through person`() {
        val people = personRehearsalRepository.findPersonsByRehearsalId(REHEARSAL_ID)

        assertEquals(2, people.size, "both convoked people are read")
        val member = people.single { it.id == MEMBER_ID }
        assertEquals("Queried Member", member.name)
        assertEquals("CONFIRMED", member.response, "the projection reads the member's answer")
        assertEquals("ATTENDED", member.attendance, "and the leader's mark")
        assertEquals(REGISTERED_AT, member.registerAt)
    }

    @Test
    fun `rehearsals of a person are read through person`() {
        val rehearsals = personRehearsalRepository.findRehearsalRowsByPersonId(MEMBER_ID)

        assertEquals(1, rehearsals.size)
        assertEquals(REHEARSAL_ID, rehearsals.single().id)
        assertEquals("Queried Rehearsal", rehearsals.single().title)
        assertEquals("SCHEDULED", rehearsals.single().state)
        assertEquals("CONFIRMED", rehearsals.single().response, "the list carries the answer too")
        assertEquals("ATTENDED", rehearsals.single().attendance)
    }

    /**
     * The listing's counts, in one grouped query (S14).
     *
     * The rehearsal has two convoked people and one mark, so the aggregate has to answer the
     * rehearsal's numbers and not the caller's.
     */
    @Test
    fun `the counts group the marks by rehearsal`() {
        val counts = personRehearsalRepository.countMarksByRehearsalIds(listOf(REHEARSAL_ID))

        assertEquals(1, counts.size)
        assertEquals(REHEARSAL_ID, counts.single().rehearsalId)
        assertEquals(2L, counts.single().convoked, "two people are convoked")
        assertEquals(1L, counts.single().marked, "one of them is no longer PENDING")
    }

    private companion object {
        const val GROUP_ID = 940001L
        const val MEMBER_ID = 940001L
        const val SECOND_MEMBER_ID = 940002L
        const val MEMBER_USER_ID = 940009L
        const val REHEARSAL_ID = 940001L
        val REGISTERED_AT: Instant = Instant.parse("2026-04-05T06:07:08Z")
    }
}
