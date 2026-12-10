package com.treintaytres.rehearsal.services

import com.treintaytres.rehearsal.dtos.requests.RehearsalRequestDto
import com.treintaytres.rehearsal.dtos.responses.PersonRehearsalResponseDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalPersonResponse
import com.treintaytres.rehearsal.dtos.responses.RehearsalResponseDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalUpdateResponseDto
import com.treintaytres.rehearsal.models.State

interface RehearsalService {

    fun save(rehearsalRequestDto: RehearsalRequestDto): RehearsalResponseDto

    fun delete(id: Long)

    /**
     * The month. `ADMIN` and `GROUP_LEADER` read every rehearsal; a `MUSICIAN` reads only the
     * ones their person is convoked to, and a login with no person reads nothing.
     */
    fun list(): List<PersonRehearsalResponseDto>

    /** One rehearsal in full, for any authenticated reader. */
    fun detail(id: Long): RehearsalResponseDto

    /** Full replace: the submitted sections become the whole convocation. */
    fun update(id: Long, rehearsalRequestDto: RehearsalRequestDto): RehearsalUpdateResponseDto

    fun changeState(id: Long, state: State): RehearsalResponseDto

    fun listPersons(id: Long): List<RehearsalPersonResponse>

    fun listExcludedPersons(id: Long): List<RehearsalPersonResponse>

    fun addPersons(id: Long, personIds: Set<Long>)

    fun removePersons(id: Long, personIds: Set<Long>)

}
