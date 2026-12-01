package com.treintaytres.rehearsal.services

import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.rehearsal.dtos.requests.RehearsalRequestDto
import com.treintaytres.rehearsal.dtos.responses.PersonRehearsalResponseDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalPersonResponse
import com.treintaytres.rehearsal.dtos.responses.RehearsalResponseDto
import com.treintaytres.rehearsal.models.PersonRehearsal
import com.treintaytres.rehearsal.models.PersonRehearsalId
import com.treintaytres.rehearsal.models.Rehearsal
import com.treintaytres.rehearsal.repository.PersonRehearsalRepository
import com.treintaytres.rehearsal.repository.RehearsalRepository
import com.treintaytres.shared.utils.currentUser
import com.treintaytres.shared.service.MailService
import jakarta.persistence.EntityNotFoundException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class RehearsalServiceImpl(
    private val rehearsalRepository: RehearsalRepository,
    private val personRehearsalRepository: PersonRehearsalRepository,
    private val personRepository: PersonRepository,
    private val mailService: MailService,
) : RehearsalService {

    @Transactional
    override fun save(rehearsalRequestDto: RehearsalRequestDto): RehearsalResponseDto {

        rehearsalRequestDto.let {
            val end = it.date.plusSeconds(it.duration.toSecondOfDay().toLong())

            val res = rehearsalRepository.areRehearsalAtInterval(
                it.date,
                end
            )

            if (res) throw Exception("An existing rehearsal coincides with the new one.")
        }

        val user = currentUser()

        val rehearsal =  rehearsalRepository.save<Rehearsal>(
            Rehearsal().apply {
                title = rehearsalRequestDto.title
                comment = rehearsalRequestDto.comment
                date = rehearsalRequestDto.date
                initialDuration = rehearsalRequestDto.duration
                location = rehearsalRequestDto.location
                createdBy = user
            }
        )

        // The invited ids are person ids: attendance is recorded per member, not per login.
        val attendances = personRehearsalRepository.saveAll(
            rehearsalRequestDto.musicianIds.map { memberId ->
                PersonRehearsal().apply {
                    this.person = personRepository.getReferenceById(memberId)
                    this.rehearsal = rehearsal
                    id = PersonRehearsalId().apply {
                        personId = memberId
                        rehearsalId = rehearsal.id
                    }
                }
            }
        )

        // A person without a login has nobody to notify, so those members are skipped.
        val emails = attendances.mapNotNull { it.person.user?.email }

        CoroutineScope(Dispatchers.Default).launch {
            mailService.massiveSend(emails, "", "")
        }

        return RehearsalResponseDto(
            id = rehearsal.id!!,
            title = rehearsal.title,
            comment = rehearsal.comment ?: "",
            date = rehearsal.date,
            duration = rehearsal.initialDuration,
            location = rehearsal.location,
            state = rehearsal.state,
            musicians = attendances.map {
                RehearsalResponseDto.Member(
                    id = it.person.id,
                    name = it.person.fullName,
                    attendance = it.attendance
                )
            },
        )
    }

    override fun delete(id: Long) {

        if(!rehearsalRepository.existsById(id)) throw EntityNotFoundException()

        rehearsalRepository.deleteById(id)
    }

    override fun list(): List<PersonRehearsalResponseDto> {
        val personId = currentUser().personOrNull()?.id ?: throw EntityNotFoundException()
        return personRehearsalRepository.findRehearsalsByPersonId(personId)
    }

    override fun listPersons(id: Long): List<RehearsalPersonResponse> {
        return personRehearsalRepository.findPersonsByRehearsalId(id)
    }

    override fun listExcludedPersons(id: Long): List<RehearsalPersonResponse> {
        return personRehearsalRepository.findExcludedPersonsByRehearsalId(id)
    }

    override fun addPersons(id: Long, personIds: Set<Long>) {
        val rehearsal = rehearsalRepository.findById(id).orElseThrow { EntityNotFoundException() }

        val attendances = personIds.map { memberId ->
            PersonRehearsal().apply {
                this.person = personRepository.getReferenceById(memberId)
                this.rehearsal = rehearsal
                this.id = PersonRehearsalId().apply {
                    personId = memberId
                    rehearsalId = rehearsal.id
                }
            }
        }

        personRehearsalRepository.saveAll(attendances)
    }

    override fun removePersons(id: Long, personIds: Set<Long>) {
        val rehearsal = rehearsalRepository.findById(id).orElseThrow { EntityNotFoundException() }

        val ids = personIds.map { memberId ->
            PersonRehearsalId().apply {
                personId = memberId
                rehearsalId = rehearsal.id
            }
        }.asIterable()

        personRehearsalRepository.deleteAllByIdInBatch(ids)
    }
}
