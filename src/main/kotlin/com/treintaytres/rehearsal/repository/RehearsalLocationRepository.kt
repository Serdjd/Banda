package com.treintaytres.rehearsal.repository

import com.treintaytres.rehearsal.models.RehearsalLocation
import org.springframework.data.jpa.repository.JpaRepository

interface RehearsalLocationRepository : JpaRepository<RehearsalLocation, Long> {

    /**
     * The catalog is a set of names, so the duplicate check is a lookup by name.
     *
     * Case-insensitive: "Sala A" and "sala a" are the same venue typed twice, and the client
     * would show two identical buttons. The table's unique constraint stays case-sensitive, so
     * this rule is enforced here and the constraint is the last line of defence.
     */
    fun findByNameIgnoreCase(name: String): RehearsalLocation?
}
