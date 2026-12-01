package com.treintaytres.rehearsal.repository

import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.transaction.annotation.Transactional

/**
 * Pins the projection contract of the excluded-persons query.
 *
 * The query selects only (id, name), so its declared return type must be an instantiable
 * class with exactly those constructor parameters. Returning the sealed base class makes
 * Spring Data try to instantiate an abstract type when the query actually runs, which
 * schema validation alone cannot detect.
 *
 * The assertions hold no assumption about row counts: with no matching persons the call
 * must still succeed, and every returned row must carry a usable identifier and name.
 */
@SpringBootTest
@Transactional(readOnly = true)
class RehearsalExcludedPersonsProjectionTest {

    @Autowired
    private lateinit var personRehearsalRepository: PersonRehearsalRepository

    @Test
    fun `excluded persons query instantiates its projection`() {
        // No rehearsal uses this identifier, so every person is excluded from it.
        val excluded = personRehearsalRepository.findExcludedPersonsByRehearsalId(-1L)

        assertNotNull(excluded)
        assertTrue(excluded.all { it.id > 0 }, "every excluded person must carry an identifier")
        assertTrue(excluded.all { it.name.isNotBlank() }, "every excluded person must carry a name")
    }
}
