package com.treintaytres.inventory.repositories

import com.treintaytres.inventory.dtos.PeopleListDto
import com.treintaytres.user.models.Person
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

interface PersonRepository : JpaRepository<Person, Long> {

    @Query("SELECT p.id as id, p.fullName as fullName, COALESCE(instrument.name, '') as instrument, COALESCE(jacket.name, '') as suit, (size(p.instrumentAssignments) + size(p.uniformAssignments)) as itemsAssigned From person p LEFT JOIN p.mainInstrument instrument LEFT JOIN p.jacket jacket")
    fun getAll(): PeopleListDto

    @Query("SELECT p.id as id, p.fullName as fullName, COALESCE(instrument.name, '') as instrument, COALESCE(jacket.name, '') as suit, (size(p.instrumentAssignments) + size(p.uniformAssignments)) as itemsAssigned From person p LEFT JOIN p.mainInstrument instrument LEFT JOIN p.jacket jacket where p.group.id = :groupId")
    fun getAllByGroupId(groupId: Long): PeopleListDto

    @Query("SELECT p.id as id, p.fullName as fullName, COALESCE(instrument.name, '') as instrument, COALESCE(jacket.name, '') as suit, (size(p.instrumentAssignments) + size(p.uniformAssignments)) as itemsAssigned From person p LEFT JOIN p.mainInstrument instrument LEFT JOIN p.jacket jacket where p.fullName like CONCAT('%', :fullName, '%')")
    fun findPeopleByFullName(fullName: String): PeopleListDto

}
