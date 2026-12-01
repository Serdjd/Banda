package com.treintaytres.user.services

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GroupLeaderMigrationContractTest {
    @Test
    fun `manual migration enforces one leader assignment per group and user`() {
        val sql = Files.readString(Path.of("database/migrations/legacy/003_group_leader_assignment.sql"))

        assertTrue(sql.contains("leader_user_id BIGINT"))
        assertTrue(sql.contains("group_leader_user_uq"))
        assertTrue(sql.contains("ON public.\"group\" (leader_user_id)"))
        assertTrue(sql.contains("FOREIGN KEY (leader_user_id) REFERENCES public.\"user\" (id)"))
        assertTrue(sql.contains("Create and verify a full database backup before applying"))
    }
}
