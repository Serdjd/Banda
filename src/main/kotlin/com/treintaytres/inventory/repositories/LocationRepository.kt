package com.treintaytres.inventory.repositories

import com.treintaytres.inventory.models.Location
import org.springframework.data.jpa.repository.JpaRepository

interface LocationRepository : JpaRepository<Location, Long> {
    fun findByNameAndActiveTrue(name: String): Location?
}
