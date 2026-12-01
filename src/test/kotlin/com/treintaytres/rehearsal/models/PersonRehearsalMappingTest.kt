package com.treintaytres.rehearsal.models

import com.treintaytres.user.models.Person
import jakarta.persistence.Column
import jakarta.persistence.EmbeddedId
import jakarta.persistence.JoinColumn
import jakarta.persistence.MapsId
import jakarta.persistence.Table
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

/**
 * The attendance entity must map `person_ensayo` over `person`.
 *
 * This project has already been burned by mappings that lie about their column: the entity
 * used to be called `UserRehearsal` while its rows are attendance of a person. Schema
 * validation catches a missing table or column, but not a name that describes the wrong
 * owner, so the mapping contract is pinned here.
 */
class PersonRehearsalMappingTest {
    @Test
    fun `attendance rows map the person_ensayo table`() {
        val table = PersonRehearsal::class.java.getAnnotation(Table::class.java)

        assertNotNull(table)
        assertEquals("person_ensayo", table.name)
    }

    @Test
    fun `the composite key is person_id plus ensayo_id`() {
        assertNotNull(PersonRehearsal::class.java.getDeclaredField("id").getAnnotation(EmbeddedId::class.java))
        assertEquals(
            "person_id",
            PersonRehearsalId::class.java.getDeclaredField("personId").getAnnotation(Column::class.java).name
        )
        assertEquals(
            "ensayo_id",
            PersonRehearsalId::class.java.getDeclaredField("rehearsalId").getAnnotation(Column::class.java).name
        )
    }

    @Test
    fun `the owning side of the key is a person and a rehearsal`() {
        val person = PersonRehearsal::class.java.getDeclaredField("person")
        val rehearsal = PersonRehearsal::class.java.getDeclaredField("rehearsal")

        assertEquals(Person::class.java, person.type)
        assertEquals("person_id", person.getAnnotation(JoinColumn::class.java).name)
        assertEquals("personId", person.getAnnotation(MapsId::class.java).value)
        assertEquals("ensayo_id", rehearsal.getAnnotation(JoinColumn::class.java).name)
        assertEquals("rehearsalId", rehearsal.getAnnotation(MapsId::class.java).value)
    }
}
