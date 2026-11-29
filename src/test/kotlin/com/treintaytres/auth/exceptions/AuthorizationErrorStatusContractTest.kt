package com.treintaytres.auth.exceptions

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.inventory.controllers.ItemController
import com.treintaytres.inventory.dtos.InventoryItemResponse
import com.treintaytres.inventory.dtos.ItemUpdateRequest
import com.treintaytres.inventory.services.InventoryOperationsService
import com.treintaytres.inventory.services.ItemService
import com.treintaytres.user.models.Role
import jakarta.persistence.EntityNotFoundException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.MediaType
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

/**
 * Pins the HTTP status and error body a denied inventory write must produce.
 *
 * The direct-call authorization tests prove `@PreAuthorize` rejects a musician, but they
 * never cross the DispatcherServlet, so they cannot see what a client receives. A denied
 * write used to arrive as 500 because the exception advice matched the wrong
 * `AccessDeniedException` type and fell through to its catch-all branch.
 */
@SpringJUnitConfig(AuthorizationErrorStatusContractTest.Config::class)
class AuthorizationErrorStatusContractTest {

    @Autowired
    private lateinit var controller: ItemController

    @Autowired
    private lateinit var itemService: ItemService

    private lateinit var mvc: MockMvc

    private val updatePath = "/items/4"
    private val validBody = """
        {"name":"Bombardino","categoryId":3,"brand":"Yamaha YEP-321","locationId":2,"tagIds":[1]}
    """.trimIndent()

    @BeforeEach
    fun setUp() {
        Mockito.reset(itemService)
        mvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(MappingJackson2HttpMessageConverter(jacksonObjectMapper().findAndRegisterModules()))
            .build()
    }

    @AfterEach
    fun clearSecurityContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `a musician writing an item receives 403 with a stable error body`() {
        authenticateAs(Role.MUSICIAN)

        mvc.perform(
            put(updatePath)
                .contentType(MediaType.APPLICATION_JSON)
                .content(validBody)
        )
            .andExpect(status().isForbidden)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(403))
            .andExpect(jsonPath("$.detail").isNotEmpty)

        Mockito.verifyNoInteractions(itemService)
    }

    @Test
    fun `an admin writing an item receives 200 with the updated item`() {
        authenticateAs(Role.ADMIN)
        val request = expectedRequest()
        Mockito.`when`(itemService.updateItem(4L, request)).thenReturn(updatedItem())

        mvc.perform(
            put(updatePath)
                .contentType(MediaType.APPLICATION_JSON)
                .content(validBody)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.id").value(4))
            .andExpect(jsonPath("$.name").value("Bombardino"))
            .andExpect(jsonPath("$.tags[0].id").value(1L))

        Mockito.verify(itemService).updateItem(4L, request)
    }

    @Test
    fun `an unknown item receives 404 with a stable error body`() {
        authenticateAs(Role.GROUP_LEADER)
        Mockito.`when`(itemService.updateItem(4L, expectedRequest()))
            .thenThrow(EntityNotFoundException("Item 4 not found"))

        mvc.perform(
            put(updatePath)
                .contentType(MediaType.APPLICATION_JSON)
                .content(validBody)
        )
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.detail").isNotEmpty)
    }

    @Test
    fun `a non numeric item id receives 400 with a stable error body`() {
        authenticateAs(Role.ADMIN)

        mvc.perform(
            put("/items/not-a-number")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validBody)
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.detail").isNotEmpty)
    }

    private fun expectedRequest() = ItemUpdateRequest(
        name = "Bombardino",
        categoryId = 3,
        locationId = 2,
        tagIds = setOf(1),
        brand = "Yamaha YEP-321"
    )

    private fun updatedItem(): InventoryItemResponse = InventoryItemResponse(
        id = 4L,
        code = "ITM-4",
        name = "Bombardino",
        itemType = "instrument",
        categoryId = 3L,
        category = "Viento metal",
        statusId = 1L,
        status = "available",
        locationId = 2L,
        location = "Depósito",
        brand = "Yamaha YEP-321",
        size = null,
        tags = listOf(com.treintaytres.inventory.dtos.CatalogReferenceResponse(1L, "reparado")),
        assignedTo = null,
        assignedAt = null
    )

    private fun authenticateAs(role: Role) {
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
            "test-user",
            null,
            listOf(SimpleGrantedAuthority("ROLE_${role.name}"))
        )
    }

    @Configuration
    @EnableMethodSecurity
    class Config {
        @Bean
        fun itemService() = Mockito.mock(ItemService::class.java)

        @Bean
        fun controller(itemService: ItemService) = ItemController(
            itemService,
            Mockito.mock(InventoryOperationsService::class.java)
        )
    }
}
