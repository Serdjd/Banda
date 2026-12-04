package com.treintaytres.user.dtos

/**
 * One member's profile, answered in the same shape by `GET /members/me/profile` and
 * `GET /members/{id}/profile` (S8).
 *
 * Every field is the member as stored, with nothing derived and nothing promised:
 *
 * - `photoUrl` is `person.photo_url` verbatim, and `null` when the member has no photo.
 *   There is no placeholder: "no photo" is not an image.
 * - `section` is a single name, because a person belongs to exactly one group.
 * - `playedInstruments` is unranked and sorted by name only so the response is stable.
 *   There is no primary instrument: that flag is deferred together with S10, and guessing
 *   one (or marking the first) would be inventing a decision nobody has taken.
 * - `attendance` holds one entry per year in which the member was convoked at least once,
 *   newest year first. A year with no convocation is absent rather than reported as zero.
 */
data class MemberProfileResponse(
    val id: Long,
    val fullName: String,
    val photoUrl: String?,
    val section: String,
    val playedInstruments: List<String>,
    val attendance: List<MemberAttendanceYearResponse>,
)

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
