package com.treintaytres.user.dtos

/**
 * One member's profile, answered in the same shape by `GET /members/me/profile` and
 * `GET /members/{id}/profile` (S8).
 *
 * Every field is the member as stored, with nothing derived and nothing promised:
 *
 * - `photoPath` is `person.photo_url` verbatim, and `null` when the member has no photo. It is
 *   a path relative to the configured storage root and not a URL, and the name says so: there
 *   is nothing fetchable in it, and reading it is an authenticated request like any other.
 *   There is no placeholder: "no photo" is not an image.
 * - `section` is a single name, because a person belongs to exactly one group.
 * - `playedInstruments` carries one entry per instrument the member plays, sorted by name only
 *   so the response is stable, and each entry is `{id, name, primary}` (S10). The id is what
 *   the client sends back to `PUT /members/me/primary-instrument`, and `primary` is read from
 *   `person.primary_played_instrument_type_id`: at most one entry can be flagged, because the
 *   column holds at most one instrument. When the member has a primary instrument they no
 *   longer play, it is not listed here — the profile lists what the member plays, and the
 *   service already refuses keeping such a pair.
 * - `attendance` holds one entry per year in which the member was convoked at least once,
 *   newest year first. A year with no convocation is absent rather than reported as zero.
 */
data class MemberProfileResponse(
    val id: Long,
    val fullName: String,
    val photoPath: String?,
    val section: String,
    val playedInstruments: List<MemberProfileInstrumentResponse>,
    val attendance: List<MemberAttendanceYearResponse>,
)

/**
 * One instrument a member plays, as the profile reports it (S10).
 *
 * `primary` is a rendering of `person.primary_played_instrument_type_id`, not a separate
 * fact: it is `true` for exactly the instrument that column names.
 */
data class MemberProfileInstrumentResponse(
    val id: Long,
    val name: String,
    val primary: Boolean,
)

/**
 * The body of `PUT /members/me/primary-instrument` (S10).
 *
 * `playedInstrumentTypeId` is nullable on purpose: `null` clears the member's primary
 * instrument, and a body of `{}` means the same thing, because "no primary" is a legitimate
 * answer and not the absence of a request.
 */
data class PrimaryInstrumentRequest(val playedInstrumentTypeId: Long? = null)

/**
 * One year of a member's attendance.
 *
 * `convoked` counts the member's `person_ensayo` rows, and the four answers count each value
 * of the `attendance` enum that is an answer. A row still `INVITED` therefore counts towards
 * `convoked` and towards none of the four, which is what it is: a convocation nobody answered
 * yet.
 */
data class MemberAttendanceYearResponse(
    val year: Int,
    val convoked: Int,
    val confirmed: Int,
    val denied: Int,
    val attended: Int,
    val missed: Int,
)
