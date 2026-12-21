package com.treintaytres.auth.configs

import com.treintaytres.auth.services.JwtService
import com.treintaytres.inventory.dtos.GroupRequest
import com.treintaytres.inventory.dtos.GroupResponse
import com.treintaytres.user.controllers.GroupController
import com.treintaytres.user.services.GroupManagementService
import jakarta.servlet.Filter
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.security.authentication.AuthenticationProvider
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.userdetails.User
import org.springframework.security.core.userdetails.UserDetailsService
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig
import org.springframework.test.context.web.WebAppConfiguration
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.servlet.config.annotation.EnableWebMvc
import kotlin.test.assertEquals

/**
 * The signup wizard reads the active sections before the visitor has a session (S3), and that
 * read must be the only thing that opens (S1/S2 keep every other path authenticated).
 *
 * The defect lives in the security filter chain: `GroupController.groups()` already carries no
 * `@PreAuthorize` and `GroupManagementService.listGroups()` already answers active groups only, so
 * the check has to go through the real [SecurityConfiguration] chain. The slice keeps the chain,
 * the JWT filter and the controller and replaces the database with a mocked service, so no
 * database is needed.
 */
@SpringJUnitConfig(GroupReadAuthorizationFilterChainTest.Config::class)
@WebAppConfiguration
class GroupReadAuthorizationFilterChainTest {

    @Autowired
    private lateinit var context: WebApplicationContext

    @Autowired
    private lateinit var groupService: GroupManagementService

    @Autowired
    private lateinit var jwtService: JwtService

    @Autowired
    private lateinit var userDetailsService: UserDetailsService

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun setUp() {
        val filterChain = context.getBean("springSecurityFilterChain", Filter::class.java)
        val builder: DefaultMockMvcBuilder = MockMvcBuilders.webAppContextSetup(context)
        builder.addFilters<DefaultMockMvcBuilder>(filterChain)
        mvc = builder.build()

        Mockito.reset(groupService)
        Mockito.`when`(groupService.listGroups()).thenReturn(ACTIVE_SECTIONS)
    }

    @Test
    fun `an anonymous request reads the active sections`() {
        mvc.perform(get("/groups"))
            .andExpect(status().isOk)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$[0].id").value(3))
            .andExpect(jsonPath("$[0].name").value("Winds"))
            .andExpect(jsonPath("$[0].active").value(true))

        Mockito.verify(groupService, Mockito.times(1)).listGroups()
        Mockito.verify(groupService, Mockito.never()).listGroups(includeInactive = true)
    }

    @Test
    fun `the anonymous read answers the list a non-admin session gets`() {
        authenticateAsMusician()

        val authenticated = mvc.perform(get("/groups").header("Authorization", "Bearer $TOKEN"))
            .andExpect(status().isOk)
            .andReturn()
            .response
            .contentAsString

        val anonymous = mvc.perform(get("/groups"))
            .andExpect(status().isOk)
            .andReturn()
            .response
            .contentAsString

        assertEquals(authenticated, anonymous, "an anonymous request sees the same list a musician session sees")
    }

    @Test
    fun `the admin listing still refuses an anonymous request`() {
        mvc.perform(get("/admin/groups"))
            .andExpect(status().isUnauthorized)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.detail").value("Authentication is required"))

        Mockito.verify(groupService, Mockito.never()).listGroups(includeInactive = true)
    }

    @Test
    fun `a non-admin session still cannot read the admin listing`() {
        authenticateAsMusician()

        mvc.perform(get("/admin/groups").header("Authorization", "Bearer $TOKEN"))
            .andExpect(status().isForbidden)

        Mockito.verify(groupService, Mockito.never()).listGroups(includeInactive = true)
    }

    @Test
    fun `the section writes keep requiring a session and an admin`() {
        mvc.perform(
            post("/groups")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"Brass"}""")
        )
            .andExpect(status().isUnauthorized)

        mvc.perform(delete("/groups/3"))
            .andExpect(status().isUnauthorized)

        authenticateAsMusician()

        mvc.perform(
            post("/groups")
                .header("Authorization", "Bearer $TOKEN")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"Brass"}""")
        )
            .andExpect(status().isForbidden)

        Mockito.verify(groupService, Mockito.never()).createGroup(GroupRequest("Brass"))
        Mockito.verify(groupService, Mockito.never()).deactivateGroup(3L)
    }

    private fun authenticateAsMusician() {
        Mockito.`when`(jwtService.extractUserName(TOKEN)).thenReturn(MUSICIAN_EMAIL)
        Mockito.`when`(jwtService.isTokenValid(TOKEN, MUSICIAN)).thenReturn(true)
        Mockito.`when`(userDetailsService.loadUserByUsername(MUSICIAN_EMAIL)).thenReturn(MUSICIAN)
    }

    @Configuration
    @EnableWebMvc
    @Import(SecurityConfiguration::class, JwtAuthenticationFilter::class, AccessLogFilter::class, GroupController::class)
    class Config {
        @Bean
        fun jwtService(): JwtService = Mockito.mock(JwtService::class.java)

        @Bean
        fun userDetailsService(): UserDetailsService = Mockito.mock(UserDetailsService::class.java)

        @Bean
        fun authenticationProvider(): AuthenticationProvider = Mockito.mock(AuthenticationProvider::class.java)

        @Bean
        fun groupManagementService(): GroupManagementService =
            Mockito.mock(GroupManagementService::class.java)
    }

    private companion object {
        const val TOKEN = "a-token"
        const val MUSICIAN_EMAIL = "musician@test.test"

        val MUSICIAN = User.withUsername(MUSICIAN_EMAIL)
            .password("irrelevant")
            .authorities(SimpleGrantedAuthority("ROLE_MUSICIAN"))
            .build()

        val ACTIVE_SECTIONS = listOf(GroupResponse(id = 3, name = "Winds", active = true))
    }
}
