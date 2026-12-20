package com.treintaytres.user.services

import com.treintaytres.auth.exceptions.InvalidRequestException
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.user.models.Group
import com.treintaytres.user.models.Role
import com.treintaytres.user.repositories.GroupRepository
import com.treintaytres.inventory.dtos.GroupRequest
import com.treintaytres.inventory.dtos.GroupResponse
import jakarta.persistence.EntityNotFoundException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class GroupManagementService(
    private val groupRepository: GroupRepository,
    private val personRepository: PersonRepository
) {
    @Transactional(readOnly = true)
    fun listGroups(includeInactive: Boolean = false): List<GroupResponse> = groupRepository.findAll()
        .asSequence()
        .filter { includeInactive || it.active }
        .map(::toResponse)
        .toList()

    @Transactional
    fun createGroup(request: GroupRequest): GroupResponse {
        val name = requireName(request.name)
        val group = groupRepository.save(Group().apply {
            this.name = name
            active = request.active ?: true
        })
        return toResponse(group)
    }

    @Transactional
    fun updateGroup(id: Long, request: GroupRequest): GroupResponse {
        val group = groupRepository.findById(id).orElseThrow {
            EntityNotFoundException("Group with id $id not found")
        }
        group.name = requireName(request.name)
        request.active?.let { group.active = it }
        return toResponse(groupRepository.save(group))
    }

    @Transactional
    fun deactivateGroup(id: Long): GroupResponse {
        val group = groupRepository.findById(id).orElseThrow {
            EntityNotFoundException("Group with id $id not found")
        }
        group.active = false
        return toResponse(groupRepository.save(group))
    }

    @Transactional
    fun appointLeader(groupId: Long, personId: Long): GroupResponse {
        val group = groupRepository.findByIdForUpdate(groupId).orElseThrow {
            EntityNotFoundException("Group with id $groupId not found")
        }
        if (!group.active) throw IllegalArgumentException("Inactive groups cannot have a leader")

        val person = personRepository.findById(personId).orElseThrow {
            EntityNotFoundException("Person with id $personId not found")
        }
        if (person.group.id != group.id) {
            throw IllegalArgumentException("Person $personId does not belong to group $groupId")
        }
        val user = person.user ?: throw IllegalArgumentException("Person $personId does not have a user account")
        if (group.leader?.id == user.id) return toResponse(group)
        if (group.leader != null) throw InvalidRequestException("Group $groupId already has a leader")
        if (user.id != null && groupRepository.existsByLeaderId(user.id!!)) {
            throw InvalidRequestException("User ${user.id} is already a group leader")
        }
        if (user.role == Role.GROUP_LEADER) {
            throw InvalidRequestException("User ${user.id} already has the GROUP_LEADER role")
        }

        group.leader = user
        if (user.role != Role.ADMIN) user.role = Role.GROUP_LEADER
        return toResponse(groupRepository.save(group))
    }

    @Transactional
    fun removeLeader(groupId: Long): GroupResponse {
        val group = groupRepository.findByIdForUpdate(groupId).orElseThrow {
            EntityNotFoundException("Group with id $groupId not found")
        }
        val leader = group.leader
        if (leader != null) {
            group.leader = null
            if (leader.role == Role.GROUP_LEADER) leader.role = Role.MUSICIAN
            groupRepository.save(group)
        }
        return toResponse(group)
    }

    private fun toResponse(group: Group): GroupResponse {
        val leaderPerson = group.leader?.personOrNull()
        return GroupResponse(
            id = group.id,
            name = group.name,
            active = group.active,
            leaderPersonId = leaderPerson?.id,
            leaderName = leaderPerson?.fullName
        )
    }

    private fun requireName(name: String): String {
        require(name.isNotBlank()) { "Group name must not be blank" }
        return name.trim()
    }
}
