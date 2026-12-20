package com.treintaytres.user.controllers

import com.treintaytres.user.dtos.MemberProfileResponse
import com.treintaytres.user.dtos.PlayedInstrumentsRequest
import com.treintaytres.user.dtos.PrimaryInstrumentRequest
import com.treintaytres.user.dtos.SelfProfileRequest
import com.treintaytres.user.services.MemberProfileService
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * A member's profile, in its own and in somebody else's (S8), and what the member writes on
 * it: the set of instruments they play and their primary instrument (S10, S1).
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
     * Replaces the caller's own name, phone and email (S2).
     *
     * Same rule as the other `/members/me` writes: the path carries no id because the member
     * to write always comes from the authenticated user, and no role annotation because every
     * caller who has a member may edit their own details. A caller with no linked member is
     * refused by the service with the same 4xx the sibling routes answer.
     */
    @PutMapping("/me/profile")
    fun updateOwnProfile(@RequestBody request: SelfProfileRequest): ResponseEntity<MemberProfileResponse> =
        ResponseEntity.ok(memberProfileService.updateOwnProfile(request.fullName, request.phone, request.email))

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

    /**
     * Replaces the whole set of instruments the caller plays and names which of them is
     * primary (S1).
     *
     * Same rule as the primary-instrument route: the path carries no id because the member to
     * write always comes from the authenticated user, and no role annotation because every
     * caller who has a member may state what they play. A caller with no linked member is
     * refused by the service with the same 4xx the other `/members/me` routes answer.
     */
    @PutMapping("/me/played-instruments")
    fun setOwnPlayedInstruments(
        @RequestBody request: PlayedInstrumentsRequest
    ): ResponseEntity<MemberProfileResponse> =
        ResponseEntity.ok(
            memberProfileService.setOwnPlayedInstruments(
                request.playedInstrumentTypeIds,
                request.primaryPlayedInstrumentTypeId,
            )
        )
}
