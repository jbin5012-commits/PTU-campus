package com.ptu.campus.util

import com.ptu.campus.data.Assignment

data class SubjectGroup(val subject: String, val all: List<Assignment>, val pending: List<Assignment>) {
    val nearest: Long? get() = pending.minOfOrNull { it.dueAt }
}

fun groupAssignments(list: List<Assignment>): List<SubjectGroup> =
    list.groupBy { it.subject }
        .map { (subject, items) ->
            SubjectGroup(
                subject = subject,
                all = items.sortedBy { it.dueAt },
                pending = items.filter { !it.submitted }.sortedBy { it.dueAt },
            )
        }
        .sortedWith(compareBy({ it.pending.isEmpty() }, { it.nearest ?: Long.MAX_VALUE }))
