package com.treintaytres.inventory.repositories

import com.treintaytres.user.models.PersonUniform
import org.springframework.data.jpa.repository.JpaRepository

interface UniformAssignmentRepository : JpaRepository<PersonUniform, Long> {
    fun findByUniform_IdAndReturnedAtIsNull(uniformId: Long): PersonUniform?
    fun existsByUniform_IdAndReturnedAtIsNull(uniformId: Long): Boolean
}
