package com.treintaytres.inventory.repositories

import com.treintaytres.inventory.dtos.PeopleListDto
import com.treintaytres.user.models.Person
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

interface PersonRepository : JpaRepository<Person, Long> {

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
