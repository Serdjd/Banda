package com.treintaytres.shared.repositories

import com.treintaytres.shared.models.Tag
import org.springframework.data.jpa.repository.JpaRepository

interface TagRepository : JpaRepository<Tag, Long> {
    fun findByNameAndActiveTrue(name: String): Tag?
}
