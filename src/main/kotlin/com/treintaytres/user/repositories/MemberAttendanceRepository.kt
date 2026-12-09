package com.treintaytres.user.repositories

import com.treintaytres.rehearsal.models.PersonRehearsal
import com.treintaytres.rehearsal.models.PersonRehearsalId
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository
import org.springframework.data.repository.query.Param
import java.time.Instant

/**
 * A member's attendance rows, read-only, for the profile aggregate (S8, S10).
 *
 * Declared here and not in the `rehearsal` package because the profile is a member-facing
 * aggregate and this is the only query it needs; the `rehearsal` package keeps owning
 * attendance, and nothing here writes. The marker [Repository] is deliberate: a profile
 * reads attendance and has no business saving or deleting it.
 *
 * Both facts are selected because the counters now count both: `response` is the member's
 * answer and `attendance` is the leader's mark. The year is *not* computed here: the column is
 * a `timestamp with time zone`, so the database would answer the year in the session's time
 * zone, which is a property of the connection rather than of the band. The caller derives it
 * once, in one named calendar.
 */
interface MemberAttendanceRepository : Repository<PersonRehearsal, PersonRehearsalId> {

    @Query(
        "select pr.rehearsal.date, cast(pr.response as string), cast(pr.attendance as string) " +
            "from PersonRehearsal pr where pr.person.id = :personId"
    )
    fun findAttendanceByPersonId(@Param("personId") personId: Long): List<MemberAttendanceRecord>
}

/**
 * One convocation reduced to what the statistics count: when the rehearsal was, what the member
 * answered and what the leader marked.
 */
data class MemberAttendanceRecord(val date: Instant, val response: String, val attendance: String)
