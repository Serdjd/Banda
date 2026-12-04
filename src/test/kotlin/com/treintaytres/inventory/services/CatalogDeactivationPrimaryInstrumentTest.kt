package com.treintaytres.inventory.services

import com.treintaytres.inventory.dtos.CatalogEntryResponse
import jakarta.persistence.EntityManager
import jakarta.persistence.EntityNotFoundException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Transactional

/**
 * Deactivating a `PlayedInstrumentType` (S10).
 *
 * `person.primary_played_instrument_type_id` points at this catalogue, and nothing in the
 * schema ties the two lifetimes together: a foreign key accepts a row that is merely
 * `active = false`, so retiring an entry would leave every member who had it as primary
 * pointing at an instrument the application no longer offers. The column is the one the
 * profile reads, so that member would keep seeing a retired instrument flagged as primary.
 *
 * Clearing those primaries to NULL is the honest minimum, and it is what the service must do
 * in one statement rather than member by member — hence the checks below all read the rows
 * back through JDBC instead of trusting an entity in the persistence context.
 *
 * The three fixtures are the three shapes the write can meet: the only member with the
 * instrument as primary, a member who plays it but has another primary and must not be
 * touched, and a member with no instruments at all.
 */
@SpringBootTest
@Transactional
class CatalogDeactivationPrimaryInstrumentTest {

    @Autowired
    private lateinit var catalog: CatalogManagementService

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var entityManager: EntityManager

    @BeforeEach
    fun seed() {
        section(GROUP_ID, "Sección de prueba")

        member(ONLY_PRIMARY, "Ana Sólo A", "600000001", federated = true)
        member(PLAYS_BOTH, "Beto A y B", "600000002", federated = false)
        member(PLAYS_NOTHING, "Carla Sin Instrumentos", "600000003", federated = false)

        instrument(INSTRUMENT_A, "Instrumento de prueba A")
        instrument(INSTRUMENT_B, "Instrumento de prueba B")
        instrument(INSTRUMENT_UNUSED, "Instrumento de prueba C")

        plays(ONLY_PRIMARY, INSTRUMENT_A)
        plays(PLAYS_BOTH, INSTRUMENT_A)
        plays(PLAYS_BOTH, INSTRUMENT_B)

        // Both primaries are named out of id order on purpose: nothing about the column may
        // depend on the instrument ids lining up with the insert order.
        primary(ONLY_PRIMARY, INSTRUMENT_A)
        primary(PLAYS_BOTH, INSTRUMENT_B)
    }

    @Test
    fun `deactivating a played instrument type clears it as the primary of every member who had it`() {
        val anaBefore = personWithoutPrimary(ONLY_PRIMARY)
        val betoBefore = personWithoutPrimary(PLAYS_BOTH)
        val carlaBefore = personWithoutPrimary(PLAYS_NOTHING)

        val response = catalog.deactivatePlayedInstrumentType(INSTRUMENT_A)

        assertEquals(
            CatalogEntryResponse(INSTRUMENT_A, "Instrumento de prueba A", false, false),
            response,
            "the deactivation answers the same shape as the other catalog entries"
        )

        assertNull(
            storedPrimary(ONLY_PRIMARY),
            "the member whose primary was the retired instrument must not keep it as primary"
        )
        assertEquals(
            anaBefore,
            personWithoutPrimary(ONLY_PRIMARY),
            "clearing the primary must not touch anything else about the member"
        )
        assertEquals(
            listOf(INSTRUMENT_A),
            playedIds(ONLY_PRIMARY),
            "the member still plays the instrument; only the primary flag is cleared, " +
                "because the application cannot speak for the member and promote another one"
        )

        // The catalog row is written through the entity, so it reaches the database at flush.
        entityManager.flush()
        assertFalse(
            jdbc.queryForObject(
                "SELECT active FROM played_instrument_type WHERE id = ?",
                Boolean::class.java,
                INSTRUMENT_A
            )!!,
            "the catalog entry itself is deactivated"
        )
    }
    @Test
    fun `a member who plays the instrument but has another primary keeps that primary`() {
        val betoBefore = personWithoutPrimary(PLAYS_BOTH)

        catalog.deactivatePlayedInstrumentType(INSTRUMENT_A)

        assertEquals(
            INSTRUMENT_B,
            storedPrimary(PLAYS_BOTH),
            "only the members who had the retired instrument as primary are cleared"
        )
        assertEquals(betoBefore, personWithoutPrimary(PLAYS_BOTH), "nothing else about the member changes")
        assertEquals(
            listOf(INSTRUMENT_A, INSTRUMENT_B),
            playedIds(PLAYS_BOTH),
            "the played instruments are not rewritten by a catalog deactivation"
        )
        assertNull(storedPrimary(PLAYS_NOTHING), "a member with no primary keeps none")
        assertEquals(
            listOf<Long>(),
            playedIds(PLAYS_NOTHING),
            "a member who plays nothing gains nothing"
        )
    }

    @Test
    fun `deactivating an instrument nobody has as primary changes no person`() {
        val before = personSnapshot()

        val response = catalog.deactivatePlayedInstrumentType(INSTRUMENT_UNUSED)

        assertEquals(
            CatalogEntryResponse(INSTRUMENT_UNUSED, "Instrumento de prueba C", false, false),
            response
        )
        assertEquals(
            before,
            personSnapshot(),
            "a deactivation that clears nothing must leave every member row exactly as it was"
        )
    }

    /**
     * The neighbouring catalog deactivation, through the same service, must keep behaving exactly
     * as before: it deactivates its own entry and answers the same shape, and it does not reach
     * the primary instrument column at all.
     */
    @Test
    fun `deactivating another catalog entry loses none of its previous behaviour and clears no primary`() {
        jdbc.update(
            "INSERT INTO item_status (id, name, active, is_protected) VALUES (?, ?, true, false)",
            STATUS_ID, "ESTADO_DE_PRUEBA"
        )
        val before = personSnapshot()

        val response = catalog.deactivateStatus(STATUS_ID)

        assertEquals(CatalogEntryResponse(STATUS_ID, "ESTADO_DE_PRUEBA", false, false), response)
        assertEquals(before, personSnapshot(), "only the played instrument route touches the primary column")
    }

    @Test
    fun `an unknown played instrument type is refused before anyone is cleared`() {
        val before = personSnapshot()

        val refusal = assertThrows(EntityNotFoundException::class.java) {
            catalog.deactivatePlayedInstrumentType(UNKNOWN_INSTRUMENT)
        }

        assertEquals(
            "Played instrument type with id $UNKNOWN_INSTRUMENT not found",
            refusal.message,
            "an unknown id answers the same 404 message as the other catalog deactivations"
        )
        assertEquals(before, personSnapshot(), "nothing was written before the refusal")
        assertEquals(
            listOf(INSTRUMENT_A, INSTRUMENT_B, INSTRUMENT_UNUSED),
            jdbc.query(
                "SELECT id FROM played_instrument_type WHERE id IN (?, ?, ?) AND active ORDER BY id",
                { rs, _ -> rs.getLong(1) },
                INSTRUMENT_A,
                INSTRUMENT_B,
                INSTRUMENT_UNUSED
            ),
            "no catalog entry was deactivated by the refused call"
        )
    }

    /** Everything about the seeded members that a catalog deactivation must not disturb. */
    private fun personSnapshot(): List<String> = listOf(ONLY_PRIMARY, PLAYS_BOTH, PLAYS_NOTHING).map { id ->
        listOf(
            id,
            storedPrimary(id),
            personWithoutPrimary(id),
            playedIds(id)
        ).joinToString(prefix = "$id -> ", separator = " | ")
    }

    private fun personWithoutPrimary(personId: Long): Map<String, Any?> = jdbc.queryForMap(
        "SELECT fullname, phone, federated, group_id FROM person WHERE id = ?",
        personId
    )

    private fun storedPrimary(personId: Long): Long? = jdbc.query(
        "SELECT primary_played_instrument_type_id FROM person WHERE id = ?",
        { rs, _ -> rs.getObject(1) as Long? },
        personId
    ).single()

    private fun playedIds(personId: Long): List<Long> = jdbc.query(
        "SELECT played_instrument_type_id FROM person_played_instrument_type WHERE person_id = ? ORDER BY 1",
        { rs, _ -> rs.getLong(1) },
        personId
    )

    private fun section(id: Long, name: String) =
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", id, name)

    private fun member(id: Long, fullName: String, phone: String, federated: Boolean) =
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, ?, ?)",
            id, fullName, phone, federated, GROUP_ID
        )

    private fun instrument(id: Long, name: String) =
        jdbc.update("INSERT INTO played_instrument_type (id, name, active) VALUES (?, ?, true)", id, name)

    private fun plays(personId: Long, instrumentId: Long) =
        jdbc.update(
            "INSERT INTO person_played_instrument_type (person_id, played_instrument_type_id) VALUES (?, ?)",
            personId, instrumentId
        )

    private fun primary(personId: Long, instrumentId: Long) =
        jdbc.update(
            "UPDATE person SET primary_played_instrument_type_id = ? WHERE id = ?",
            instrumentId, personId
        )

    private companion object {
        const val GROUP_ID = 991001L

        const val ONLY_PRIMARY = 991101L
        const val PLAYS_BOTH = 991102L
        const val PLAYS_NOTHING = 991103L

        const val INSTRUMENT_A = 991401L
        const val INSTRUMENT_B = 991402L
        const val INSTRUMENT_UNUSED = 991403L

        const val STATUS_ID = 991501L

        const val UNKNOWN_INSTRUMENT = 999999L
    }
}
