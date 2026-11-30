package com.purplewave.bidder.data

/**
 * Holds the bidder's session. There's no login screen yet, so we sign in as the demo bidder.
 */
class AuthRepository(private val api: BidApi) {

    @Volatile
    private var session: TokenResponse? = null

    val bidderId: String?
        get() = session?.bidderId

    suspend fun accessToken(): String {
        session?.let { return it.accessToken }
        val fresh = api.login(LoginRequest(DEMO_USER))
        session = fresh
        return fresh.accessToken
    }

    suspend fun refresh(): String {
        val current = session ?: return accessToken()
        val fresh = api.refresh(RefreshRequest(current.refreshToken))
        session = fresh
        return fresh.accessToken
    }

    private companion object {
        const val DEMO_USER = "demo-bidder"
    }
}
