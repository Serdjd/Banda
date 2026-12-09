package com.treintaytres.rehearsal.controllers

import com.treintaytres.rehearsal.dtos.requests.RehearsalRequestDto
import com.treintaytres.rehearsal.dtos.requests.RehearsalStateRequestDto
import com.treintaytres.rehearsal.dtos.responses.PersonRehearsalResponseDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalPersonResponse
import com.treintaytres.rehearsal.dtos.responses.RehearsalResponseDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalUpdateResponseDto
import com.treintaytres.rehearsal.services.RehearsalService
import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.*

/**
 * Rehearsals are readable by any authenticated user; only `ADMIN` and `GROUP_LEADER` may
 * create, modify or delete them.
 *
 * Every operation declares an explicit `operationId`: the client generates its names from the
 * document, and a name derived from the method would change with a refactor.
 */
@RestController
@RequestMapping("/rehearsals")
class RehearsalController(
    private val rehearsalService: RehearsalService
) {

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    @Operation(operationId = "createRehearsal")
    fun create(@RequestBody rehearsalRequestDto: RehearsalRequestDto): ResponseEntity<RehearsalResponseDto> {

        val response = rehearsalService.save(rehearsalRequestDto)

        return ResponseEntity.ok(response)
    }

    @PutMapping("/add/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    @Operation(operationId = "addRehearsalMembers")
    fun addPersons(
        @PathVariable id: Long,
        @RequestBody personIds: Set<Long>
    ): ResponseEntity<String> {
        rehearsalService.addPersons(id, personIds)
        return ResponseEntity.ok("Users added successfully")
    }

    @PutMapping("/remove/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    @Operation(operationId = "removeRehearsalMembers")
    fun removePersons(
        @PathVariable id: Long,
        @RequestBody personIds: Set<Long>
    ): ResponseEntity<String> {
        rehearsalService.removePersons(id, personIds)
        return ResponseEntity.ok("Users removed successfully")
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    @Operation(operationId = "deleteRehearsal")
    fun delete(@PathVariable id: Long): ResponseEntity<String> {
        rehearsalService.delete(id)
        return ResponseEntity.ok("Rehearsal with id $id has been deleted")
    }

    @GetMapping
    @Operation(
        operationId = "listRehearsals",
        summary = "Every rehearsal of the band, or the caller's own",
        description = "An ADMIN and a GROUP_LEADER read every rehearsal; a MUSICIAN reads only the " +
            "ones their person is convoked to. Each row carries the rehearsal, the caller's own " +
            "answer and mark when they have a row (`null` when they do not), and the rehearsal's " +
            "`convoked`/`marked` counts so the client knows which finished ones still have no " +
            "attendance registered without one detail read per row. Ordered by date."
    )
    fun list(): List<PersonRehearsalResponseDto> = rehearsalService.list()

    /**
     * The full detail: every convoked person with their own answer and their own mark, and the
     * sections the rehearsal was convoked over.
     *
     * Reading it needs no role: the sheet is read by an organiser who is not the musician, and
     * every authenticated user could already list rehearsals.
     */
    @GetMapping("/{id}")
    @Operation(
        operationId = "getRehearsal",
        summary = "One rehearsal in full",
        description = "Every convoked person with their own `response` (what the musician said) and " +
            "`attendance` (what the leader marked), plus `groupIds`, the sections the convocation " +
            "came from. Readable by any authenticated user: the sheet is read by an organiser who " +
            "is not the musician."
    )
    fun detail(@PathVariable id: Long): RehearsalResponseDto = rehearsalService.detail(id)

    /**
     * Full replace of the editable fields, reconciling the convocation (S4).
     *
     * `state` and `createdBy` are not the client's to write here: the state moves through
     * `PUT /rehearsals/{id}/state`, and whoever created the rehearsal did so once.
     */
    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    @Operation(
        operationId = "updateRehearsal",
        summary = "Replace a rehearsal and reconcile its convocation",
        description = "The body is the same as POST /rehearsals. After the edit the convoked set is " +
            "exactly the union of the submitted sections: a person still convoked keeps their row " +
            "and their answer and mark, a person who left loses the row, a newcomer starts INVITED " +
            "and PENDING. `state` and `createdBy` are preserved and nobody is notified. The answer " +
            "reports the recount, so the client can say what changed."
    )
    fun update(
        @PathVariable id: Long,
        @RequestBody rehearsalRequestDto: RehearsalRequestDto
    ): RehearsalUpdateResponseDto = rehearsalService.update(id, rehearsalRequestDto)

    @PutMapping("/{id}/state")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    @Operation(
        operationId = "updateRehearsalState",
        summary = "Move a rehearsal's state",
        description = "Allowed: SCHEDULED -> IN_PROGRESS or CANCELLED, IN_PROGRESS -> FINALIZED or " +
            "CANCELLED, FINALIZED -> IN_PROGRESS, CANCELLED -> SCHEDULED. Re-sending the current " +
            "state is a 200 no-op. Anything else answers 400 with the allowed targets in `detail`. " +
            "Attendance is never touched."
    )
    fun changeState(
        @PathVariable id: Long,
        @RequestBody request: RehearsalStateRequestDto
    ): RehearsalResponseDto = rehearsalService.changeState(id, request.state)

    /**
     * The members a rehearsal convoked, and with `excluded=true` the members it did not.
     *
     * Both carry people — id and name, plus the answer and the mark for the convoked ones — so
     * the route is named after members, the same word the `members` endpoints already use for a
     * person.
     */
    @GetMapping("/{id}/members")
    @Operation(operationId = "listRehearsalMembers")
    fun listPersons(
        @PathVariable id: Long,
        @RequestParam(required = false, defaultValue = "false") excluded: Boolean
    ): List<RehearsalPersonResponse> {
        return if (excluded) rehearsalService.listExcludedPersons(id)
        else rehearsalService.listPersons(id)
    }
}
