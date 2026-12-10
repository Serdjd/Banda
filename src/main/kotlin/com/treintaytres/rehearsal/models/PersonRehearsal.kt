package com.treintaytres.rehearsal.models

import com.treintaytres.shared.types.EnumBdType
import com.treintaytres.user.models.Person
import jakarta.persistence.*
import org.hibernate.annotations.ColumnDefault
import org.hibernate.annotations.Type
import java.time.Instant

/**
 * One member's answer and attendance at one rehearsal, keyed by
 * `person_ensayo(person_id, ensayo_id)`.
 *
 * The row hangs off `person` and not off `"user"`: the member is who gets marked, and a
 * login is only how that member signs in. Keying attendance by the login made the actor's
 * id land in every row of a batch.
 *
 * The two facts are stored apart on purpose. [response] is what the musician said, written by
 * the member through `PUT /rehearsals/{id}/response`; [attendance] is what the leader recorded,
 * written through `PUT /rehearsals/{id}/attendance`. One column with five values used to hold
 * both, so a mark erased the answer — the fact that somebody had said they would come — and an
 * answer erased the mark. Each writer now owns exactly one column.
 *
 * `V7` adds both columns; the old five-valued column is kept as `attendance_legacy`, nullable
 * and unmapped, because it is the only record of what the rows used to say.
 */
@Entity
@Table(name = "person_ensayo")
class PersonRehearsal {
    @EmbeddedId
    lateinit var id: PersonRehearsalId

    @MapsId("personId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "person_id", nullable = false)
    lateinit var person: Person

    @MapsId("rehearsalId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ensayo_id", nullable = false)
    lateinit var rehearsal: Rehearsal

    @Column(name = "register_at")
    var registerAt: Instant? = null

    /**
     * The musician's answer. `INVITED` is both the initial state and "no answer recorded", so a
     * convocation nobody answered is readable without a null.
     */
    @ColumnDefault("'INVITED'")
    @Enumerated(EnumType.STRING)
    @Type(EnumBdType.MemberResponseUserType::class)
    @Column(name = "response", nullable = false, columnDefinition = "member_response")
    var response: MemberResponse = MemberResponse.INVITED

    /**
     * The leader's mark. `PENDING` is the initial state and the value that clears a mark.
     */
    @ColumnDefault("'PENDING'")
    @Enumerated(EnumType.STRING)
    @Type(EnumBdType.AttendanceUserType::class)
    @Column(name = "attendance", nullable = false, columnDefinition = "attendance_mark")
    var attendance: Attendance = Attendance.PENDING
}
