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
    val email: String?,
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
 * The body of `PUT /members/me/played-instruments` (S1).
 *
 * Both fields are nullable on purpose: a body of `{}` is not "leave the set alone", it is the
 * same refusal as an empty `playedInstrumentTypeIds` list, because this route always names the
 * complete set and a set with no instruments names no primary. `primaryPlayedInstrumentTypeId`
 * being absent means "keep the member's current primary if it is still in this set, otherwise
 * the lowest id of the set" — the set is always stored with a primary, so the field is a choice
 * of which one, never an option to have none.
 */
data class PlayedInstrumentsRequest(
    val playedInstrumentTypeIds: List<Long>? = null,
    val primaryPlayedInstrumentTypeId: Long? = null,
)

/**
 * The body of `PUT /members/me/profile` (S2).
 *
 * Every field is required and non-null on the wire on purpose: this route replaces the
 * member's name, phone and the email of their linked account, and an absent field is not
 * "leave it alone" — the service refuses a blank name or phone, and validates the email.
 */
data class SelfProfileRequest(
    val fullName: String,
    val phone: String,
    val email: String,
)

/**
 * One year of a member's attendance and answers.
 *
 * The year holds two independent facts per convocation, so it reports them apart and counts the
 * pair the owner asked for:
 *
 * - `convoked` counts the member's `person_ensayo` rows.
 * - `confirmed`, `denied` and `noAnswer` split those rows by the member's `response`. `INVITED`
 *   is both the initial state and "no answer recorded", so every row lands in exactly one of
 *   the three: `confirmed + denied + noAnswer = convoked`.
 * - `attended`, `missed` and `unmarked` split the same rows by the leader's `attendance`.
 *   `PENDING` means not marked yet, so `attended + missed + unmarked = convoked`.
 * - `confirmedButMissed` counts rows where both facts say something different — the member said
 *   they would come and the leader recorded that they did not. That is the number the owner
 *   asked for, counted instead of left to the client as a cross-tab.
 *
 * The four original counters keep counting exactly what they counted before the columns were
 * split: a row's `response` is what its single old value said when that value was an answer.
 */
data class MemberAttendanceYearResponse(
    val year: Int,
    val convoked: Int,
    val confirmed: Int,
    val denied: Int,
    val attended: Int,
    val missed: Int,
    val noAnswer: Int,
    val unmarked: Int,
    val confirmedButMissed: Int,
)
