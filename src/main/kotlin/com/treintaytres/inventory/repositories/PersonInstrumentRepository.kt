package com.treintaytres.inventory.repositories

import com.treintaytres.inventory.models.PersonInstrument
import org.springframework.data.jpa.repository.JpaRepository

interface PersonInstrumentRepository: JpaRepository<PersonInstrument, Long> {
}
