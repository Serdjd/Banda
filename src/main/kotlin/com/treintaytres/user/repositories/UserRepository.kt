package com.treintaytres.user.repositories

import com.treintaytres.user.models.User
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

interface UserRepository : JpaRepository<User, Long> {

    fun findByEmail(email: String): User?

    @Query("select u from User u left join fetch u.person where u.id = :id")
    fun findByIdWithPerson(id: Long): User?

    @Query("select user from User user join RefreshToken refresToken on user.id = refresToken.user.id where user.email = :email and refresToken.token = :refreshToken")
    fun findByEmailAndRefreshToken(email: String, refreshToken: String): User?

}
