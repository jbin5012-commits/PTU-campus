package com.ptu.campus.ui

/** A legacy cache without explicit xnm/xqm cannot be attributed safely and is never displayed. */
object GradeCachePolicy {
    fun matches(cacheXnm: String, cacheXqm: String, selectedXnm: String, selectedXqm: String): Boolean =
        cacheXnm.isNotBlank() && cacheXqm.isNotBlank() && cacheXnm == selectedXnm && cacheXqm == selectedXqm

    fun shouldReplaceOnEmptyResponse(requestFailed: Boolean): Boolean = !requestFailed
}
