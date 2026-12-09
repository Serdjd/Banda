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
    }

    @Test
    fun `persons of a rehearsal are read through person`() {
        val people = personRehearsalRepository.findPersonsByRehearsalId(REHEARSAL_ID)

        assertEquals(1, people.size)
        assertEquals(MEMBER_ID, people.single().id)
        assertEquals("Queried Member", people.single().name)
        assertEquals("CONFIRMED", people.single().response, "the projection reads the member's answer")
        assertEquals("ATTENDED", people.single().attendance, "and the leader's mark")
        assertEquals(REGISTERED_AT, people.single().registerAt)
    }

    @Test
    fun `rehearsals of a person are read through person`() {
        val rehearsals = personRehearsalRepository.findRehearsalsByPersonId(MEMBER_ID)

        assertEquals(1, rehearsals.size)
        assertEquals(REHEARSAL_ID, rehearsals.single().id)
        assertEquals("Queried Rehearsal", rehearsals.single().title)
        assertEquals("CONFIRMED", rehearsals.single().response, "the list carries the answer too")
        assertEquals("ATTENDED", rehearsals.single().attendance)
    }

    private companion object {
        const val GROUP_ID = 940001L
        const val MEMBER_ID = 940001L
        const val MEMBER_USER_ID = 940009L
        const val REHEARSAL_ID = 940001L
        val REGISTERED_AT: Instant = Instant.parse("2026-04-05T06:07:08Z")
    }
}
