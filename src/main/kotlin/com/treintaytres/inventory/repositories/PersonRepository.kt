package com.treintaytres.inventory.repositories

import com.treintaytres.inventory.dtos.PeopleListDto
import com.treintaytres.user.models.Person
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface PersonRepository : JpaRepository<Person, Long> {

    /**
     * Clears the primary instrument (S10) of every member who had [playedInstrumentTypeId] as
     * their primary, in one statement.
     *
     * The column is a foreign key, so it happily keeps pointing at a catalog entry that has been
     * deactivated: nothing in the schema ends the reference when the instrument is retired. The
     * application cannot silently promote a different instrument on the member's behalf, so
     * clearing to NULL is the honest answer, and it is a bulk update rather than a per-member
     * loop so the cost does not follow the size of the band.
     *
     * `flushAutomatically` puts the pending catalog change in the database first, so the two
     * writes are ordered inside the caller's transaction; `clearAutomatically` drops the
     * persistence context, which is the only way to stop a `Person` already loaded in it from
     * still reporting a primary this statement just removed.
     *
     * @return the number of members whose primary was cleared
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        """
        UPDATE person p
           SET p.primaryPlayedInstrumentType = NULL
         WHERE p.primaryPlayedInstrumentType.id = :playedInstrumentTypeId
        """
    )
    fun clearPrimaryPlayedInstrumentType(playedInstrumentTypeId: Long): Int

    @Query(
        value = """
            SELECT p.id AS id, p.fullname AS fullName,
                   COALESCE(MAX(CASE WHEN ii.id IS NOT NULL THEN it.name END), '') AS instrument,
                   COALESCE(MAX(CASE WHEN iu.id IS NOT NULL THEN it.name END), '') AS suit,
                   CAST(COUNT(ai.id) AS int) AS itemsAssigned
            FROM person p
            LEFT JOIN item_assignment ai ON ai.person_id = p.id AND ai.returned_at IS NULL
            LEFT JOIN item it ON it.id = ai.item_id
            LEFT JOIN item_instrument ii ON ii.id = it.id
            LEFT JOIN item_uniform iu ON iu.id = it.id
            GROUP BY p.id, p.fullname
        """,
        nativeQuery = true
    )
    fun getAll(): PeopleListDto

    /**
     * The members whose phone reads as [digits] once every non-digit is dropped.
     *
     * The phone is how a registration finds the member the administrator already created, and it
     * is typed by hand in two different places: `600 777 321`, `600-777-321` and `600777321` are
     * the same phone to a person and were three different phones to this query before it
     * normalised. It answers a list, not one row, because the column has no unique constraint yet
     * and the data already holds duplicates: the caller has to decide what a tie means instead of
     * this query hiding it behind `findFirst`.
     */
    @Query(
        value = "SELECT * FROM person p WHERE regexp_replace(p.phone, '[^0-9]', '', 'g') = :digits",
        nativeQuery = true
    )
    fun findByPhoneDigits(@Param("digits") digits: String): List<Person>

    /**
     * Serialises registrations for one phone, the way the invitation is serialised by its address.
     *
     * Registration either links an existing member or creates one; two simultaneous registrations
     * with a phone nobody holds yet would both find nothing and both create a member. The lock is
     * an advisory one held until the transaction ends, so it blocks no row, no reader and no other
     * phone — only the same number in the same instant.
     *
     * The wrapper is what makes this callable from Spring Data: `pg_advisory_xact_lock` returns
     * `void`, which comes back as an unmappable column, so it is taken inside a subquery and the
     * count is read instead — counting it has to evaluate it.
     */
    @Query(
        value = "SELECT count(*) FROM (SELECT pg_advisory_xact_lock(hashtext(:digits))) AS acquired",
        nativeQuery = true
    )
    fun lockMemberFor(@Param("digits") digits: String): Long

    @Query(
        value = """
            SELECT p.id AS id, p.fullname AS fullName,
                   COALESCE(MAX(CASE WHEN ii.id IS NOT NULL THEN it.name END), '') AS instrument,
                   COALESCE(MAX(CASE WHEN iu.id IS NOT NULL THEN it.name END), '') AS suit,
                   CAST(COUNT(ai.id) AS int) AS itemsAssigned
            FROM person p
            LEFT JOIN item_assignment ai ON ai.person_id = p.id AND ai.returned_at IS NULL
            LEFT JOIN item it ON it.id = ai.item_id
            LEFT JOIN item_instrument ii ON ii.id = it.id
            LEFT JOIN item_uniform iu ON iu.id = it.id
            WHERE p.group_id = :groupId
            GROUP BY p.id, p.fullname
        """,
        nativeQuery = true
    )
    fun getAllByGroupId(groupId: Long): PeopleListDto

    @Query(
        value = """
            SELECT p.id AS id, p.fullname AS fullName,
                   COALESCE(MAX(CASE WHEN ii.id IS NOT NULL THEN it.name END), '') AS instrument,
                   COALESCE(MAX(CASE WHEN iu.id IS NOT NULL THEN it.name END), '') AS suit,
                   CAST(COUNT(ai.id) AS int) AS itemsAssigned
            FROM person p
            LEFT JOIN item_assignment ai ON ai.person_id = p.id AND ai.returned_at IS NULL
            LEFT JOIN item it ON it.id = ai.item_id
            LEFT JOIN item_instrument ii ON ii.id = it.id
            LEFT JOIN item_uniform iu ON iu.id = it.id
            WHERE p.fullname LIKE CONCAT('%', :fullName, '%')
            GROUP BY p.id, p.fullname
        """,
        nativeQuery = true
    )
    fun findPeopleByFullName(fullName: String): PeopleListDto
}
