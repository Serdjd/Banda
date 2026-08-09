package com.treintaytres.rehearsal.models

import com.treintaytres.shared.types.EnumBdType
import com.treintaytres.user.models.User
import jakarta.persistence.*
import org.hibernate.annotations.ColumnDefault
import org.hibernate.annotations.Type
import java.time.Instant

@Entity
@Table(name = "user_ensayo")
class UserRehearsal {
    @EmbeddedId
    lateinit var id: UserRehearsalId

    @MapsId("userId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "id_user", nullable = false)
    lateinit var user: User

    @MapsId("rehearsalId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "id_ensayo", nullable = false)
    lateinit var rehearsal: Rehearsal

    @Column(name = "register_at")
    var registerAt: Instant? = null

    @ColumnDefault("'invited'")
    @Enumerated(EnumType.STRING)
    @Type(EnumBdType.AttendanceUserType::class)
    @Column(name = "attendance", nullable = false, columnDefinition = "attendance")
    var attendance: Attendance = Attendance.INVITED
}