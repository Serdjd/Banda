package com.treintaytres.inventory.services

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AssignmentActorMigrationContractTest {
    @Test
    fun `manual migration preserves legacy person actors and adds user provenance`() {
        val sql = Files.readString(Path.of("database/migrations/legacy/004_assignment_user_provenance.sql"))

        assertTrue(sql.contains("Create and verify a full database backup before applying"))
        assertTrue(sql.contains("ALTER TABLE public.person_instrument"))
        assertTrue(sql.contains("ALTER TABLE public.person_uniform"))
        assertTrue(sql.contains("ALTER COLUMN assigned_by DROP NOT NULL"))
        assertTrue(sql.contains("ADD COLUMN IF NOT EXISTS assigned_by_user_id BIGINT"))
        assertTrue(sql.contains("REFERENCES public.\"user\" (id)"))
    }
}
