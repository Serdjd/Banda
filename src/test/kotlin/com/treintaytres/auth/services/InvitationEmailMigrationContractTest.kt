package com.treintaytres.auth.services

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class InvitationEmailMigrationContractTest {
    @Test
    fun `manual migration adds nullable invitation recipient without guessing legacy emails`() {
        val sql = Files.readString(Path.of("database/migrations/legacy/005_invitation_email_binding.sql"))

        assertTrue(sql.contains("Create and verify a full database backup before applying"))
        assertTrue(sql.contains("ALTER TABLE public.token"))
        assertTrue(sql.contains("ADD COLUMN IF NOT EXISTS invitee_email TEXT"))
        assertTrue(sql.contains("Existing tokens retain NULL"))
        assertTrue(sql.contains("signup rejects those legacy invitations"))
    }
}
