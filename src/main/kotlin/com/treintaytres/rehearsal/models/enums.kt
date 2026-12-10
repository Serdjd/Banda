package com.treintaytres.rehearsal.models

/**
 * What the musician said they would do about a rehearsal.
 *
 * This is the musician's own statement, and it is stored apart from [Attendance] because the
 * two record different acts by different people: answering is the member's, marking is the
 * leader's. `INVITED` doubles as "no answer recorded" — the value a convocation starts with
 * and the one a member returns to when they withdraw an answer — so every convocation carries
 * exactly one of these three, and a client can count who has not answered.
 */
enum class MemberResponse {
    INVITED,
    CONFIRMED,
    DENIED
}

/**
 * What the leader recorded about a rehearsal: did the member turn up?
 *
 * `PENDING` means the leader has not marked the row yet, and it is also a value the leader can
 * write, so a mark can be cleared. It never mixes with [MemberResponse]: clearing a mark does
 * not touch the answer, and answering does not touch the mark.
 */
enum class Attendance {
    PENDING,
    ATTENDED,
    MISSES
}

enum class State {
    SCHEDULED,
    IN_PROGRESS,
    FINALIZED,
    CANCELLED
}
