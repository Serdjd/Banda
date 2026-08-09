package com.treintaytres.rehearsal.services

import com.treintaytres.rehearsal.dtos.requests.RehearsalRequestDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalResponseDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalUserResponse
import com.treintaytres.rehearsal.dtos.responses.UserRehearsalResponseDto
import com.treintaytres.rehearsal.models.Rehearsal
import com.treintaytres.rehearsal.models.UserRehearsal
import com.treintaytres.rehearsal.models.UserRehearsalId
import com.treintaytres.rehearsal.repository.RehearsalRepository
import com.treintaytres.rehearsal.repository.UserRehearsalRepository
import com.treintaytres.shared.utils.currentUser
import com.treintaytres.shared.service.MailService
import com.treintaytres.user.repositories.UserRepository
import jakarta.persistence.EntityNotFoundException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class RehearsalServiceImpl(
    private val rehearsalRepository: RehearsalRepository,
    private val userRehearsalRepository: UserRehearsalRepository,
    private val userRepository: UserRepository,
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

        val userRehearsal = userRehearsalRepository.saveAll(
            rehearsalRequestDto.musicianIds.map {
                UserRehearsal().apply {
                    this.user = userRepository.getReferenceById(it)
                    this.rehearsal = rehearsal
                    id = UserRehearsalId().apply {
                        userId = it
                        rehearsalId = rehearsal.id
                    }
                }
            }
        )

        CoroutineScope(Dispatchers.Default).launch {
            mailService.massiveSend(userRehearsal.map { it.user.email!! }, "", "")
        }

        return RehearsalResponseDto(
            id = rehearsal.id!!,
            title = rehearsal.title,
            comment = rehearsal.comment ?: "",
            date = rehearsal.date,
            duration = rehearsal.initialDuration,
            location = rehearsal.location,
            state = rehearsal.state,
            musicians = userRehearsal.map {
                RehearsalResponseDto.User(
                    id = it.user.id!!,
                    name = it.user.name,
                    attendance = it.attendance
                )
            },
        )
    }

    override fun delete(id: Long) {

        if(!rehearsalRepository.existsById(id)) throw EntityNotFoundException()

        rehearsalRepository.deleteById(id)
    }

    override fun list(): List<UserRehearsalResponseDto> {
        val userId = currentUser().id ?: throw EntityNotFoundException()
        return userRehearsalRepository.findRehearsalsByUserId(userId)
    }

    override fun listUsers(id: Long): List<RehearsalUserResponse> {
        return userRehearsalRepository.findUsersByRehearsalId(id)
    }

    override fun listExcludedUsers(id: Long): List<RehearsalUserResponse> {
        return userRehearsalRepository.findExcludedUsersByRehearsalId(id)
    }

    override fun addUsers(id: Long, users: Set<Long>) {
        val rehearsal = rehearsalRepository.findById(id).orElseThrow { EntityNotFoundException() }

        val usersRehearsal = users.map { id ->
            UserRehearsal().apply {
                this.id = UserRehearsalId().apply {
                    this.userId = id
                    this.rehearsalId = rehearsal.id
                }
            }
        }

        userRehearsalRepository.saveAll(usersRehearsal)
    }

    override fun removeUsers(id: Long, users: Set<Long>) {
        val rehearsal = rehearsalRepository.findById(id).orElseThrow { EntityNotFoundException() }

        val usersRehearsal = users.map { id ->
            UserRehearsalId().apply {
                this.userId = id
                this.rehearsalId = rehearsal.id
            }
        }.asIterable()

        userRehearsalRepository.deleteAllByIdInBatch(usersRehearsal)
    }
}