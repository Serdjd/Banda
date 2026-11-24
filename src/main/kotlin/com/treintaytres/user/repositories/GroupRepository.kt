package com.treintaytres.user.repositories

import com.treintaytres.user.models.Group
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.util.Optional

interface GroupRepository : JpaRepository<Group, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from Group g where g.id = :id")
    fun findByIdForUpdate(@Param("id") id: Long): Optional<Group>

    @Query("select case when count(g) > 0 then true else false end from Group g where g.leader.id = :userId")
    fun existsByLeaderId(@Param("userId") userId: Long): Boolean
}
