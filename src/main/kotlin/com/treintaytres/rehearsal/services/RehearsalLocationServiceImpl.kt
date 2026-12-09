package com.treintaytres.rehearsal.services

import com.treintaytres.auth.exceptions.InvalidRequestException
import com.treintaytres.rehearsal.dtos.requests.RehearsalLocationRequestDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalLocationResponse
import com.treintaytres.rehearsal.models.RehearsalLocation
import com.treintaytres.rehearsal.repository.RehearsalLocationRepository
import jakarta.persistence.EntityNotFoundException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * The rehearsal venue catalog.
 *
 * Kept apart from `inventory`'s catalog service on purpose: the two catalogs are different
 * things — a venue is a place a rehearsal happens, an item location is a shelf — and one service
 * writing both would be the first step towards mixing them.
 */
@Service
class RehearsalLocationServiceImpl(
    private val rehearsalLocationRepository: RehearsalLocationRepository
) : RehearsalLocationService {

    /**
     * Every venue, retired ones included.
     *
     * The list is a picker, and a leader has to be able to find a retired venue again to bring it
     * back: filtering it out would make `active` a one-way door with no route left to reopen it.
     */
    @Transactional(readOnly = true)
    override fun list(): List<RehearsalLocationResponse> = rehearsalLocationRepository.findAll()
        .sortedBy { it.name.lowercase() }
        .map { it.toResponse() }

    @Transactional
    override fun create(request: RehearsalLocationRequestDto): RehearsalLocationResponse {
        val name = requireName(request.name)
        requireNameIsFree(name, exceptId = null)

        val saved = rehearsalLocationRepository.save(
            RehearsalLocation().apply {
                this.name = name
                point = request.point
                active = request.active ?: true
            }
        )

        return saved.toResponse()
    }

    @Transactional
    override fun update(id: Long, request: RehearsalLocationRequestDto): RehearsalLocationResponse {
        val venue = rehearsalLocationRepository.findById(id).orElseThrow { notFound(id) }
        val name = requireName(request.name)
        requireNameIsFree(name, exceptId = id)

        venue.name = name
        // A full replace, not a patch: an omitted point clears the stored one, and an omitted
        // `active` leaves the flag alone so a rename cannot silently reactivate a retired venue.
        venue.point = request.point
        request.active?.let { venue.active = it }

        return rehearsalLocationRepository.save(venue).toResponse()
    }

    private fun requireName(name: String): String {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) throw InvalidRequestException("Rehearsal location name must not be blank")
        return trimmed
    }

    private fun requireNameIsFree(name: String, exceptId: Long?) {
        val existing = rehearsalLocationRepository.findByNameIgnoreCase(name) ?: return
        if (existing.id != exceptId) {
            throw InvalidRequestException("A rehearsal location named '$name' already exists")
        }
    }

    private fun notFound(id: Long) = EntityNotFoundException("Rehearsal location with id $id not found")

    private fun RehearsalLocation.toResponse() = RehearsalLocationResponse(
        id = id!!,
        name = name,
        point = point,
        active = active
    )
}
