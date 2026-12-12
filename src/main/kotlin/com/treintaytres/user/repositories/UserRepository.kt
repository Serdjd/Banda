package com.treintaytres.user.repositories

import com.treintaytres.user.models.User
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

interface UserRepository : JpaRepository<User, Long> {

    fun findByEmail(email: String): User?

    @Query("select u from User u left join fetch u.person where u.id = :id")
    fun findByIdWithPerson(id: Long): User?

    /**
     * Every login, with its person already fetched.
     *
     * The staff list answers people, and two things break without the fetch: `person` is a lazy
     * one-to-one that is never initialised for an account created before anybody linked it, and
     * a lazy person per row would be one query per login. The fetch joins for an account with no
     * person leave it uninitialised, which is exactly what `personOrNull()` reads as "nobody".
     */
    @Query("select u from User u left join fetch u.person")
    fun findAllWithPerson(): List<User>

    /**
     * The account attached to a member, if any.
     *
     * `person.user` cannot answer this reliably inside the transaction that just created the
     * account: the association is mapped by `user.person_id`, so a `Person` already in the
     * persistence context keeps the value it had when it was loaded and the constraint fires
     * instead of the check. Asking the `user` table is the only read that sees the row.
     */
    fun findByPersonId(personId: Long): User?

}
