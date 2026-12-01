package com.treintaytres.rehearsal.services

import com.treintaytres.rehearsal.dtos.requests.RehearsalRequestDto
import com.treintaytres.rehearsal.dtos.responses.PersonRehearsalResponseDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalPersonResponse
import com.treintaytres.rehearsal.dtos.responses.RehearsalResponseDto

interface RehearsalService {

    fun save(rehearsalRequestDto: RehearsalRequestDto): RehearsalResponseDto

    fun delete(id: Long)

    fun list(): List<PersonRehearsalResponseDto>

    fun listPersons(id: Long): List<RehearsalPersonResponse>

    fun listExcludedPersons(id: Long): List<RehearsalPersonResponse>

    fun addPersons(id: Long, personIds: Set<Long>)

    fun removePersons(id: Long, personIds: Set<Long>)

}
