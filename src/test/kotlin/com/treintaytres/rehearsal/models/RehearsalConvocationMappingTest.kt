package com.treintaytres.rehearsal.models

import com.treintaytres.user.models.Group
import jakarta.persistence.JoinTable
import jakarta.persistence.ManyToMany
import java.lang.reflect.ParameterizedType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

/**
 * The convocation maps `ensayo_group(ensayo_id, group_id)` and is unidirectional.
 *
 * A mapped collection that lies about its join table passes nothing at startup except a
 * concrete column mismatch, so the shape is pinned here: `Group` must not grow a
 * back-reference to every rehearsal it was invited to.
 */
class RehearsalConvocationMappingTest {

    @Test
    fun `the convocation is a join table over ensayo_group`() {
        val groups = Rehearsal::class.java.getDeclaredField("groups")

        assertNotNull(groups.getAnnotation(ManyToMany::class.java))
        val joinTable = groups.getAnnotation(JoinTable::class.java)
        assertNotNull(joinTable, "the convocation must declare its join table explicitly")
        assertEquals("ensayo_group", joinTable.name)
        assertEquals("ensayo_id", joinTable.joinColumns.single().name)
        assertEquals("group_id", joinTable.inverseJoinColumns.single().name)
        assertEquals(
            Group::class.java,
            (groups.genericType as ParameterizedType).actualTypeArguments.single(),
            "the convocation holds sections"
        )
    }

    @Test
    fun `the sections do not know about the rehearsals`() {
        assertFalse(
            Group::class.java.declaredFields.any { it.genericType.toString().contains("Rehearsal") },
            "the mapping is unidirectional: Group must not declare a collection of rehearsals"
        )
    }
}
