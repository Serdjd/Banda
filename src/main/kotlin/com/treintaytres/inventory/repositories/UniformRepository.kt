package com.treintaytres.inventory.repositories

import com.treintaytres.inventory.models.Uniform
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.util.Optional

interface UniformRepository : JpaRepository<Uniform, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select uniform from Uniform uniform where uniform.id = :id")
    fun findByIdForUpdate(@Param("id") id: Long): Optional<Uniform>
}
