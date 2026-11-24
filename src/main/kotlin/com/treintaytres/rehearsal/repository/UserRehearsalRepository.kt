package com.treintaytres.rehearsal.repository

import com.treintaytres.rehearsal.dtos.responses.RehearsalUserResponse
import com.treintaytres.rehearsal.dtos.responses.UserRehearsalResponseDto
import com.treintaytres.rehearsal.models.UserRehearsal
import com.treintaytres.rehearsal.models.UserRehearsalId
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

interface UserRehearsalRepository: JpaRepository<UserRehearsal, UserRehearsalId> {

    fun findUserRehearsalById(id: UserRehearsalId):UserRehearsal?

    @Query(
        "Select ur.rehearsal.id," +
                " ur.rehearsal.title," +
                " ur.rehearsal.date," +
                " cast(ur.rehearsal.state as string)," +
                " cast(ur.attendance as string) " +
            "from UserRehearsal ur where ur.user.id=:userId"
    )
    fun findRehearsalsByUserId(userId: Long): List<UserRehearsalResponseDto>

    @Query(
        "Select ur.user.id," +
                " cast(ur.attendance as string), " +
                " coalesce(person.fullName, ur.user.email), " +
                " ur.registerAt " +
                "from UserRehearsal ur left join ur.user.person person where ur.rehearsal.id=:rehearsalId"
    )
    fun findUsersByRehearsalId(rehearsalId: Long): List<RehearsalUserResponse.RehearsalUserResponseDto>

    @Query(
        "Select user.id," +
                " coalesce(person.fullName, user.email) " +
                "from User user left join user.person person left join UserRehearsal ur ON user.id = ur.user.id and ur.rehearsal.id = :rehearsalId " +
                "where ur is null"
    )
    fun findExcludedUsersByRehearsalId(rehearsalId: Long): List<RehearsalUserResponse.Summary>
}