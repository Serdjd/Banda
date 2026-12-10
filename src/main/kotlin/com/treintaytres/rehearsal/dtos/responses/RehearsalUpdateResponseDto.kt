package com.treintaytres.rehearsal.dtos.responses

/**
 * What an edit answered: the rehearsal as it now is, plus what it did to the convocation.
 *
 * The recount is the whole reason the client asked for the operation: before, correcting a
 * rehearsal meant deleting it and losing every attendance mark, so the client has to be able to
 * tell a leader "these marks survived, these were lost, these people are new".
 */
data class RehearsalUpdateResponseDto(
    val rehearsal: RehearsalResponseDto,
    val convocation: ConvocationRecount
) {
    /**
     * `retained` kept their row and their attendance, `removed` lost theirs, `invited` are new
     * and start in `INVITED`.
     *
     * `removed` counts everyone who is no longer convoked, and that includes a person added
     * individually with `PUT /rehearsals/add/{id}` whose section the edit no longer convokes: the
     * convoked set after an edit is exactly the union of the submitted sections, so an individual
     * addition does not survive one. The client has to show that before it saves.
     */
    data class ConvocationRecount(
        val retained: Int,
        val removed: Int,
        val invited: Int
    )
}
