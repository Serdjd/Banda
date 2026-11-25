package com.treintaytres.user.models

import jakarta.persistence.Table
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class GroupPersistenceModelTest {
    @Test
    fun `group table identifier is quoted because GROUP is a reserved SQL keyword`() {
        val table = Group::class.java.getAnnotation(Table::class.java)

        assertEquals("\"group\"", table.name)
    }
}
