package com.treintaytres.inventory.services

import com.treintaytres.inventory.dtos.PeopleListResponse
import com.treintaytres.inventory.dtos.PersonOverviewResponse
import com.treintaytres.inventory.dtos.PersonToAddDto
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.user.models.Person
import org.springframework.stereotype.Service

@Service
class PersonService (
    val personRepository : PersonRepository
) {

    fun listAll() : PeopleListResponse {
        val people = personRepository.getAll()
            .map {
                PersonOverviewResponse(
                    id = it.id,
                    fullName = it.fullName,
                    instrument = it.instrument,
                    suit = it.suit,
                    itemsAssigned = it.itemsAssigned
                )
            }

        return people;
    }

    fun filterByGroup(groupId: Long) : PeopleListResponse {
        val people = personRepository.getAllByGroupId(groupId)
            .map {
                PersonOverviewResponse(
                    id = it.id,
                    fullName = it.fullName,
                    instrument = it.instrument,
                    suit = it.suit,
                    itemsAssigned = it.itemsAssigned
                )
            }

        return people;
    }

    fun filterByName(name: String) : PeopleListResponse {
        val people = personRepository.findPeopleByFullName(name)
            .map {
                PersonOverviewResponse(
                    id = it.id,
                    fullName = it.fullName,
                    instrument = it.instrument,
                    suit = it.suit,
                    itemsAssigned = it.itemsAssigned
                )
            }

        return people;
    }

    fun addPerson(person: PersonToAddDto) {
        val person = personRepository.save(
            Person().apply {
                fullName = person.fullName
                phone = person.phone
                federated = person.federated
            }
        )
    }

}