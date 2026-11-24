package com.treintaytres.user.repositories

import com.treintaytres.user.models.Group
import org.springframework.data.jpa.repository.JpaRepository

interface GroupRepository : JpaRepository<Group, Long>
