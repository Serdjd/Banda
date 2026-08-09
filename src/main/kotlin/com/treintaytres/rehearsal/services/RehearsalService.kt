package com.treintaytres.rehearsal.services

import com.treintaytres.rehearsal.dtos.requests.RehearsalRequestDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalResponseDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalUserResponse
import com.treintaytres.rehearsal.dtos.responses.UserRehearsalResponseDto

interface RehearsalService {

    fun save(rehearsalRequestDto: RehearsalRequestDto): RehearsalResponseDto

    fun delete(id: Long)

    fun list(): List<UserRehearsalResponseDto>

    fun listUsers(id: Long): List<RehearsalUserResponse>

    fun listExcludedUsers(id: Long): List<RehearsalUserResponse>

    fun addUsers(id: Long, users: Set<Long>)

    fun removeUsers(id: Long, users: Set<Long>)

}