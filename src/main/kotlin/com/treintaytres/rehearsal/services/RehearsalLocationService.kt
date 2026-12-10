package com.treintaytres.rehearsal.services

import com.treintaytres.rehearsal.dtos.requests.RehearsalLocationRequestDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalLocationResponse

interface RehearsalLocationService {

    fun list(): List<RehearsalLocationResponse>

    fun create(request: RehearsalLocationRequestDto): RehearsalLocationResponse

    fun update(id: Long, request: RehearsalLocationRequestDto): RehearsalLocationResponse
}
