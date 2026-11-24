package com.treintaytres.user.repositories

import com.treintaytres.user.models.PlayedInstrumentType
import org.springframework.data.jpa.repository.JpaRepository

interface PlayedInstrumentTypeRepository : JpaRepository<PlayedInstrumentType, Long> {
    fun findByNameAndActiveTrue(name: String): PlayedInstrumentType?
}
