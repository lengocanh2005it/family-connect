package com.familyconnect.app.core.session

fun interface SessionCachePurger {
    suspend fun purgeAll()
}
