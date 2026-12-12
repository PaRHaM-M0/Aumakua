package com.aumakua.app.engine

import com.aumakua.app.core.AppError

/** Being logged in is NEVER sufficient reason to authenticate a public-content request. */
object InstagramAccessPolicy {
    enum class Route { GUEST, FOLLOWED_PRIVATE }
    fun route(privacyKnown: Boolean, isPrivate: Boolean, loggedIn: Boolean, following: Boolean,
              ownAccount: Boolean = false): Route {
        if (!privacyKnown) throw AppError.PublicAccessBlocked("privacy-not-confirmed")
        if (!isPrivate) return Route.GUEST
        if (!loggedIn) throw AppError.LoginRequired
        if (!following && !ownAccount) throw AppError.PrivateContent
        return Route.FOLLOWED_PRIVATE
    }
}
