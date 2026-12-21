package com.treintaytres.auth.configs

import com.treintaytres.auth.services.JwtService
import com.treintaytres.inventory.controllers.CatalogController
import com.treintaytres.inventory.dtos.CatalogEntryRequest
import com.treintaytres.inventory.dtos.CatalogEntryResponse
import com.treintaytres.inventory.services.CatalogManagementService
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
 * The registration page reads the played instrument types before the visitor has a session (S1),
 * and that read must be the only thing that opens (S2).
 *
 * The defect lives in the security filter chain, not in the controller: the endpoint already
 * carries no `@PreAuthorize` and the service already answers only active entries, so the check
 * has to go through the real [SecurityConfiguration] chain — a controller-level assertion would
 * pass both before and after the change. The slice keeps the chain, the JWT filter and the
 * controller and replaces the database with a mocked service, so no database is needed.
 */
@SpringJUnitConfig(CatalogReadAuthorizationFilterChainTest.Config::class)
@WebAppConfiguration
class CatalogReadAuthorizationFilterChainTest {

    @Autowired
    private lateinit var context: WebApplicationContext

    @Autowired
    private lateinit var catalogService: CatalogManagementService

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

        Mockito.reset(catalogService)
        Mockito.`when`(catalogService.listPlayedInstrumentTypes()).thenReturn(ACTIVE_PLAYED_INSTRUMENT_TYPES)
    }

    @Test
    fun `an anonymous request reads the played instrument types`() {
        mvc.perform(get("/played-instrument-types"))
            .andExpect(status().isOk)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$[0].id").value(7))
            .andExpect(jsonPath("$[0].name").value("Guitar"))
            .andExpect(jsonPath("$[0].active").value(true))

        Mockito.verify(catalogService, Mockito.times(1)).listPlayedInstrumentTypes()
    }

    @Test
    fun `the anonymous read answers the list a non-admin session gets`() {
        authenticateAsMusician()

        val authenticated = mvc.perform(get("/played-instrument-types").header("Authorization", "Bearer $TOKEN"))
            .andExpect(status().isOk)
            .andReturn()
            .response
            .contentAsString

        val anonymous = mvc.perform(get("/played-instrument-types"))
            .andExpect(status().isOk)
            .andReturn()
            .response
            .contentAsString

        assertEquals(authenticated, anonymous, "an anonymous request sees the same list a musician session sees")
    }

    @Test
    fun `a sibling catalog read still refuses an anonymous request`() {
        mvc.perform(get("/tags"))
            .andExpect(status().isUnauthorized)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.detail").value("Authentication is required"))

        Mockito.verify(catalogService, Mockito.never()).listTags()
    }

    @Test
    fun `every other catalog path keeps its authentication rule`() {
        listOf("/locations", "/statuses", "/played-instrument-types/7").forEach { path ->
            mvc.perform(get(path))
                .andExpect(status().isUnauthorized)
                .andExpect(jsonPath("$.detail").value("Authentication is required"))
        }

        Mockito.verify(catalogService, Mockito.never()).listLocations()
        Mockito.verify(catalogService, Mockito.never()).listStatuses()
    }

    @Test
    fun `the catalog writes keep requiring an admin`() {
        mvc.perform(
            post("/played-instrument-types")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"Drums"}""")
        )
            .andExpect(status().isUnauthorized)

        authenticateAsMusician()

        mvc.perform(
            post("/played-instrument-types")
                .header("Authorization", "Bearer $TOKEN")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"Drums"}""")
        )
            .andExpect(status().isForbidden)

        Mockito.verify(catalogService, Mockito.never()).createPlayedInstrumentType(DRUMS_REQUEST)
    }

    private fun authenticateAsMusician() {
        Mockito.`when`(jwtService.extractUserName(TOKEN)).thenReturn(MUSICIAN_EMAIL)
        Mockito.`when`(jwtService.isTokenValid(TOKEN, MUSICIAN)).thenReturn(true)
        Mockito.`when`(userDetailsService.loadUserByUsername(MUSICIAN_EMAIL)).thenReturn(MUSICIAN)
    }

    @Configuration
    @EnableWebMvc
    @Import(SecurityConfiguration::class, JwtAuthenticationFilter::class, AccessLogFilter::class, CatalogController::class)
    class Config {
        @Bean
        fun jwtService(): JwtService = Mockito.mock(JwtService::class.java)

        @Bean
        fun userDetailsService(): UserDetailsService = Mockito.mock(UserDetailsService::class.java)

        @Bean
        fun authenticationProvider(): AuthenticationProvider = Mockito.mock(AuthenticationProvider::class.java)

        @Bean
        fun catalogManagementService(): CatalogManagementService =
            Mockito.mock(CatalogManagementService::class.java)
    }

    private companion object {
        const val TOKEN = "a-token"
        const val MUSICIAN_EMAIL = "musician@test.test"
        val DRUMS_REQUEST = CatalogEntryRequest("Drums")

        val MUSICIAN = User.withUsername(MUSICIAN_EMAIL)
            .password("irrelevant")
            .authorities(SimpleGrantedAuthority("ROLE_MUSICIAN"))
            .build()

        val ACTIVE_PLAYED_INSTRUMENT_TYPES = listOf(
            CatalogEntryResponse(id = 7, name = "Guitar", active = true, protected = false)
        )
    }
}
