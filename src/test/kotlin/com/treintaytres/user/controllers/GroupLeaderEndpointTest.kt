package com.treintaytres.user.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.user.models.Role
import com.treintaytres.user.services.GroupManagementService
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional

/**
 * S5: the business-rule refusals of appointing a section leader are client errors with a
 * detail on the wire, not server faults.
 */
@SpringBootTest
@Transactional
class GroupLeaderEndpointTest {

    @Autowired
    private lateinit var groupService: GroupManagementService

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var entityManager: EntityManager

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun seed() {
        group(GROUP_WITH_LEADER, "Sección Con Referente", active = true)
        group(GROUP_FREE, "Sección Libre", active = true)
        group(GROUP_INACTIVE, "Sección Inactiva", active = false)
        group(GROUP_OTHER, "Sección Ajena", active = true)

        person(PERSON_EXISTING_LEADER, "Referente Existente", "600000001", GROUP_WITH_LEADER)
        person(PERSON_SECOND, "Segundo Candidato", "600000002", GROUP_WITH_LEADER)
        person(PERSON_CANDIDATE, "Persona Candidata", "600000003", GROUP_FREE)
        person(PERSON_LEADING_ELSEWHERE, "Ya Lidera Otra", "600000004", GROUP_FREE)
        person(PERSON_ROLE_ONLY, "Solo Rol Lider", "600000005", GROUP_FREE)
        person(PERSON_OUTSIDE, "Fuera De Seccion", "600000006", GROUP_WITH_LEADER)
        person(PERSON_NO_ACCOUNT, "Sin Cuenta", "600000007", GROUP_FREE)
        person(PERSON_INACTIVE, "De Seccion Inactiva", "600000008", GROUP_INACTIVE)

        actor(USER_EXISTING_LEADER, "existing@group.test", Role.GROUP_LEADER, PERSON_EXISTING_LEADER)
        actor(USER_SECOND, "second@group.test", Role.MUSICIAN, PERSON_SECOND)
        actor(USER_CANDIDATE, "candidate@group.test", Role.MUSICIAN, PERSON_CANDIDATE)
        actor(USER_LEADING_ELSEWHERE, "leading@group.test", Role.GROUP_LEADER, PERSON_LEADING_ELSEWHERE)
        actor(USER_ROLE_ONLY, "roleonly@group.test", Role.GROUP_LEADER, PERSON_ROLE_ONLY)
        actor(USER_INACTIVE, "inactive@group.test", Role.MUSICIAN, PERSON_INACTIVE)

        leader(GROUP_WITH_LEADER, USER_EXISTING_LEADER)
        leader(GROUP_OTHER, USER_LEADING_ELSEWHERE)

        mvc = MockMvcBuilders.standaloneSetup(GroupController(groupService))
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(
                MappingJackson2HttpMessageConverter(jacksonObjectMapper().findAndRegisterModules())
            )
            .build()
    }

    @Test
    fun `appointing a second leader answers 400 with the rule detail and stores nothing`() {
        val refusal = bodyOf(performPutLeader(GROUP_WITH_LEADER, PERSON_SECOND), 400)

        assertBadRequest(refusal, "Group $GROUP_WITH_LEADER already has a leader")
        assertEquals(USER_EXISTING_LEADER, storedLeader(GROUP_WITH_LEADER))
        assertEquals("MUSICIAN", storedRole(USER_SECOND))
    }

    @Test
    fun `appointing a user who already leads another group answers 400`() {
        val refusal = bodyOf(performPutLeader(GROUP_FREE, PERSON_LEADING_ELSEWHERE), 400)

        assertBadRequest(refusal, "User $USER_LEADING_ELSEWHERE is already a group leader")
        assertEquals(null, storedLeader(GROUP_FREE))
        assertEquals("GROUP_LEADER", storedRole(USER_LEADING_ELSEWHERE))
    }

    @Test
    fun `appointing a user who already has the group leader role answers 400`() {
        val refusal = bodyOf(performPutLeader(GROUP_FREE, PERSON_ROLE_ONLY), 400)

        assertBadRequest(refusal, "User $USER_ROLE_ONLY already has the GROUP_LEADER role")
        assertEquals(null, storedLeader(GROUP_FREE))
        assertEquals("GROUP_LEADER", storedRole(USER_ROLE_ONLY))
    }

    @Test
    fun `an inactive group answers 400 and keeps its empty leader column`() {
        val refusal = bodyOf(performPutLeader(GROUP_INACTIVE, PERSON_INACTIVE), 400)

        assertBadRequest(refusal, "Inactive groups cannot have a leader")
        assertEquals(null, storedLeader(GROUP_INACTIVE))
    }

    @Test
    fun `a person outside the group answers 400`() {
        val refusal = bodyOf(performPutLeader(GROUP_FREE, PERSON_OUTSIDE), 400)

        assertBadRequest(refusal, "Person $PERSON_OUTSIDE does not belong to group $GROUP_FREE")
        assertEquals(null, storedLeader(GROUP_FREE))
    }

    @Test
    fun `a person without an account answers 400`() {
        val refusal = bodyOf(performPutLeader(GROUP_FREE, PERSON_NO_ACCOUNT), 400)

        assertBadRequest(refusal, "Person $PERSON_NO_ACCOUNT does not have a user account")
        assertEquals(null, storedLeader(GROUP_FREE))
    }

    @Test
    fun `an admin can appoint a leader and remove them through the endpoint`() {
        val appointed = bodyOf(performPutLeader(GROUP_FREE, PERSON_CANDIDATE), 200)

        assertEquals(GROUP_FREE, appointed.get("id").asLong())
        assertEquals("Sección Libre", appointed.get("name").asText())
        assertTrue(appointed.get("active").asBoolean())
        assertEquals(PERSON_CANDIDATE, appointed.get("leaderPersonId").asLong())
        assertEquals("Persona Candidata", appointed.get("leaderName").asText())
        entityManager.flush()
        assertEquals(USER_CANDIDATE, storedLeader(GROUP_FREE))
        assertEquals("GROUP_LEADER", storedRole(USER_CANDIDATE))

        val removed = bodyOf(performDeleteLeader(GROUP_FREE), 200)

        assertTrue(removed.get("leaderPersonId").isNull, "the leader is cleared: $removed")
        assertTrue(removed.get("leaderName").isNull, "the leader name is cleared: $removed")
        entityManager.flush()
        assertEquals(null, storedLeader(GROUP_FREE))
        assertEquals("MUSICIAN", storedRole(USER_CANDIDATE))
    }

    private fun assertBadRequest(refusal: JsonNode, expectedDetail: String) {
        assertEquals(400, refusal.get("status").asInt())
        assertEquals("Bad Request", refusal.get("title").asText())
        assertEquals(expectedDetail, refusal.get("detail").asText())
        assertEquals("The request is not valid", refusal.get("properties").get("description").asText())
    }

    private fun bodyOf(result: MvcResult, expectedStatus: Int): JsonNode {
        assertEquals(expectedStatus, result.response.status, result.response.contentAsString)
        if (expectedStatus >= 400) {
            assertEquals(
                MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                result.response.contentType,
                "every refusal keeps the handler's problem-detail shape"
            )
        }
        return jacksonObjectMapper().readTree(result.response.contentAsString)
    }

    private fun performPutLeader(groupId: Long, personId: Long): MvcResult =
        mvc.perform(
            MockMvcRequestBuilders.put("/groups/{id}/leader", groupId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"personId":$personId}""")
        ).andReturn()

    private fun performDeleteLeader(groupId: Long): MvcResult =
        mvc.perform(MockMvcRequestBuilders.delete("/groups/{id}/leader", groupId)).andReturn()

    private fun storedLeader(groupId: Long): Long? = jdbc.query(
        "SELECT leader_user_id FROM \"group\" WHERE id = ?",
        { rs, _ -> rs.getObject(1) as Long? },
        groupId
    ).single()

    private fun storedRole(userId: Long): String =
        jdbc.queryForObject("SELECT role::text FROM \"user\" WHERE id = ?", String::class.java, userId)!!

    private fun group(id: Long, name: String, active: Boolean) =
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, ?)", id, name, active)

    private fun person(id: Long, fullName: String, phone: String, groupId: Long) =
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            id, fullName, phone, groupId
        )

    private fun actor(userId: Long, email: String, role: Role, personId: Long) =
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), CAST(? AS role), true, ?)",
            userId, email, role.name, personId
        )

    private fun leader(groupId: Long, userId: Long) =
        jdbc.update("UPDATE \"group\" SET leader_user_id = ? WHERE id = ?", userId, groupId)

    private companion object {
        const val GROUP_WITH_LEADER = 994001L
        const val GROUP_FREE = 994002L
        const val GROUP_INACTIVE = 994003L
        const val GROUP_OTHER = 994004L

        const val PERSON_EXISTING_LEADER = 994101L
        const val PERSON_SECOND = 994102L
        const val PERSON_CANDIDATE = 994103L
        const val PERSON_LEADING_ELSEWHERE = 994104L
        const val PERSON_ROLE_ONLY = 994105L
        const val PERSON_OUTSIDE = 994106L
        const val PERSON_NO_ACCOUNT = 994107L
        const val PERSON_INACTIVE = 994108L

        const val USER_EXISTING_LEADER = 994201L
        const val USER_SECOND = 994202L
        const val USER_CANDIDATE = 994203L
        const val USER_LEADING_ELSEWHERE = 994204L
        const val USER_ROLE_ONLY = 994205L
        const val USER_INACTIVE = 994206L
    }
}
