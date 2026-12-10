package com.treintaytres.rehearsal.repository

import com.treintaytres.rehearsal.models.Rehearsal
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant

interface RehearsalRepository : JpaRepository<Rehearsal, Long> {
    @Query(
        "SELECT exists(Select 1 FROM ensayo WHERE date < CAST(:endTime AS timestamptz) AND (date + initial_duration::INTERVAL) > CAST(:startTime as timestamptz) Limit 1) as are_conflics",
        nativeQuery = true
    )
    fun areRehearsalAtInterval(
        @Param("startTime") start: Instant,
        @Param("endTime") end: Instant
    ): Boolean

    /**
     * The same overlap rule, ignoring one rehearsal.
     *
     * An edit must not find the rehearsal it is editing, which still holds its own slot until the
     * change is written. A separate method with a non-null id keeps the creation path from being
     * able to say "exclude nothing" by accident: there is no rehearsal to exclude when creating.
     */
    @Query(
        "SELECT exists(Select 1 FROM ensayo WHERE id <> :excludeId AND date < CAST(:endTime AS timestamptz) AND (date + initial_duration::INTERVAL) > CAST(:startTime as timestamptz) Limit 1) as are_conflics",
        nativeQuery = true
    )
    fun areRehearsalAtIntervalExcluding(
        @Param("excludeId") excludeId: Long,
        @Param("startTime") start: Instant,
        @Param("endTime") end: Instant
    ): Boolean
}