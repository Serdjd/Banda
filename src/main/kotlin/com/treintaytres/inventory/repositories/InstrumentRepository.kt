package com.treintaytres.inventory.repositories

import com.treintaytres.inventory.models.Instrument
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.util.Optional

interface InstrumentRepository : JpaRepository<Instrument, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select instrument from Instrument instrument where instrument.id = :id")
    fun findByIdForUpdate(@Param("id") id: Long): Optional<Instrument>
}
