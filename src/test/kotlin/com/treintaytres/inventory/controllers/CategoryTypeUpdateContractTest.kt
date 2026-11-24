package com.treintaytres.inventory.controllers

import com.treintaytres.inventory.services.CategoryService
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.KotlinModule
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.http.MediaType
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

class CategoryTypeUpdateContractTest {
    @Test
    fun `category update rejects explicitly supplied immutable type`() {
        val categoryService = Mockito.mock(CategoryService::class.java)
        val mapper = ObjectMapper()
            .registerModule(KotlinModule.Builder().build())
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
        val mockMvc: MockMvc = MockMvcBuilders.standaloneSetup(CategoryController(categoryService))
            .setMessageConverters(MappingJackson2HttpMessageConverter(mapper))
            .build()

        mockMvc.perform(
            put("/categories/1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"code":"CL","name":"Clarinets","active":true,"type":"UNIFORM"}""")
        ).andExpect(status().isBadRequest)

        Mockito.verifyNoInteractions(categoryService)
    }
}
