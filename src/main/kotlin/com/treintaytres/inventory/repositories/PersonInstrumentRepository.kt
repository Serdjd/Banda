package com.treintaytres.inventory.repositories

import com.treintaytres.inventory.models.PersonInstrument
import com.treintaytres.inventory.models.PersonInstrumentId
import org.springframework.data.jpa.repository.JpaRepository

interface PersonInstrumentRepository: JpaRepository<PersonInstrument, PersonInstrumentId> {
}