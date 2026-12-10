package com.treintaytres.rehearsal.repository

import com.treintaytres.rehearsal.dtos.responses.RehearsalPersonResponse
import com.treintaytres.rehearsal.models.PersonRehearsal
import com.treintaytres.rehearsal.models.PersonRehearsalId
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant

/**
 * One rehearsal of a month row, before the counts are attached.
 *
 * `response` and `attendance` are the caller's own row. Nothing here is answered to the client:
 * the service turns the row and its counts into `PersonRehearsalResponseDto`, so the listing can
 * be drawn with one query for the rehearsals and one grouped query for the counts, in any order.
 */
data class RehearsalListingRow(
    val id: Long,
    val title: String,
    val date: Instant,
    val state: String,
    val response: String?,
    val attendance: String?,
)

/**
 * How many people one rehearsal convoked, and how many of them the leader already marked.
 *
 * `marked` counts the rows whose mark is not `PENDING`, which is what "the attendance is
 * registered" means to the client.
 */
data class RehearsalMarkCount(
    val rehearsalId: Long,
    val convoked: Long,
    val marked: Long,
)

interface PersonRehearsalRepository: JpaRepository<PersonRehearsal, PersonRehearsalId> {

    fun findPersonRehearsalById(id: PersonRehearsalId):PersonRehearsal?

    /**
     * Every attendance row of one rehearsal, as managed rows.
     *
     * Deleting them through their own entities (and not through a bulk statement) is what
     * makes them leave the persistence context together with the rehearsal: a still-managed
     * row that points at a removed rehearsal trips Hibernate's transient-reference check at
     * flush.
     */
    @Query("select pr from PersonRehearsal pr where pr.rehearsal.id = :rehearsalId")
    fun findAllByRehearsalId(@Param("rehearsalId") rehearsalId: Long): List<PersonRehearsal>

    /**
     * The rehearsals one person is convoked to, with their own answer and their own mark.
     *
     * A musician's listing is exactly this; an organiser's listing reads it too, to know which
     * of the month's rehearsals they have a row in.
     */
    @Query(
        "Select pr.rehearsal.id as id," +
                " pr.rehearsal.title as title," +
                " pr.rehearsal.date as date," +
                " cast(pr.rehearsal.state as string) as state," +
                " cast(pr.response as string) as response," +
                " cast(pr.attendance as string) as attendance " +
            "from PersonRehearsal pr where pr.person.id=:personId"
    )
    fun findRehearsalRowsByPersonId(@Param("personId") personId: Long): List<RehearsalListingRow>

    /**
     * The counts of a whole listing, in one grouped query.
     *
     * The listing cannot issue one query per rehearsal: a month is drawn in one read, and a
     * per-row count would turn that read into one statement per rehearsal on the screen. The
     * mark is compared as text so the aggregate needs no mapping of the enum type.
     */
    @Query(
        "Select pr.rehearsal.id as rehearsalId," +
                " count(pr) as convoked," +
                " sum(case when cast(pr.attendance as string) <> 'PENDING' then 1 else 0 end) as marked " +
            "from PersonRehearsal pr where pr.rehearsal.id in :rehearsalIds group by pr.rehearsal.id"
    )
    fun countMarksByRehearsalIds(@Param("rehearsalIds") rehearsalIds: Collection<Long>): List<RehearsalMarkCount>

    @Query(
        "Select pr.person.id," +
                " pr.person.fullName, " +
                " cast(pr.response as string), " +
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
