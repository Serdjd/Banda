package com.treintaytres.rehearsal.repository

import com.treintaytres.rehearsal.dtos.responses.PersonRehearsalResponseDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalPersonResponse
import com.treintaytres.rehearsal.models.PersonRehearsal
import com.treintaytres.rehearsal.models.PersonRehearsalId
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

interface PersonRehearsalRepository: JpaRepository<PersonRehearsal, PersonRehearsalId> {

    fun findPersonRehearsalById(id: PersonRehearsalId):PersonRehearsal?

    @Query(
        "Select pr.rehearsal.id," +
                " pr.rehearsal.title," +
                " pr.rehearsal.date," +
                " cast(pr.rehearsal.state as string)," +
                " cast(pr.attendance as string) " +
            "from PersonRehearsal pr where pr.person.id=:personId"
    )
    fun findRehearsalsByPersonId(personId: Long): List<PersonRehearsalResponseDto>

    @Query(
        "Select pr.person.id," +
                " pr.person.fullName, " +
                " cast(pr.attendance as string), " +
                " pr.registerAt " +
                "from PersonRehearsal pr where pr.rehearsal.id=:rehearsalId"
    )
    fun findPersonsByRehearsalId(rehearsalId: Long): List<RehearsalPersonResponse.RehearsalPersonResponseDto>

    @Query(
        "Select p.id," +
                " p.fullName " +
                "from person p left join PersonRehearsal pr ON p.id = pr.person.id and pr.rehearsal.id = :rehearsalId " +
                "where pr is null"
    )
    fun findExcludedPersonsByRehearsalId(rehearsalId: Long): List<RehearsalPersonResponse.Summary>
}
