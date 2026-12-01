package com.treintaytres.user.controllers

import com.treintaytres.user.dtos.MemberProfileResponse
import com.treintaytres.user.dtos.PrimaryInstrumentRequest
import com.treintaytres.user.services.MemberProfileService
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * A member's profile, in its own and in somebody else's (S8), and the one thing the member
 * writes on it: their primary instrument (S10).
 *
 * Two routes, one shape: `/members/me/profile` resolves the member from the authenticated
 * user, and `/members/{id}/profile` names one. Neither carries a `@PreAuthorize` role list:
 * the rule is not a role, it is "yourself, `ADMIN` or `GROUP_LEADER`", and a leader is
 * allowed to read every profile, so the decision needs the target and lives in the service
 * where the target is known.
 *
 * The literal path wins over the templated one, so `me` is never parsed as an id.
 */
@RestController
@RequestMapping("/members")
class MemberProfileController(private val memberProfileService: MemberProfileService) {

    @GetMapping("/me/profile")
    fun ownProfile(): ResponseEntity<MemberProfileResponse> =
        ResponseEntity.ok(memberProfileService.ownProfile())

    @GetMapping("/{id}/profile")
    fun memberProfile(@PathVariable id: Long): ResponseEntity<MemberProfileResponse> =
        ResponseEntity.ok(memberProfileService.profileOf(id))

    /**
     * Names the caller's own primary instrument, or clears it by sending `null` (S10).
     *
     * There is no route that sets somebody else's primary instrument, whatever the caller's
     * role: a member's instrument is their own statement, the same way their photo is. That is
     * why the path carries no id — the person to write always comes from the authenticated user.
     *
     * No role annotation here either. Every caller who has a member may name their own primary
     * instrument, and a caller who has none is refused by the service with the same 4xx the
     * other `/members/me` routes answer, instead of a 500 that would report a broken server.
     */
    @PutMapping("/me/primary-instrument")
    fun setOwnPrimaryInstrument(
        @RequestBody request: PrimaryInstrumentRequest
    ): ResponseEntity<MemberProfileResponse> =
        ResponseEntity.ok(memberProfileService.setOwnPrimaryInstrument(request.playedInstrumentTypeId))
}
