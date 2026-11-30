package com.purplewave.bidder.data

import android.util.Log
import java.io.IOException

sealed interface BidOutcome {
    data object Placed : BidOutcome
    data object SessionExpired : BidOutcome
    data object NetworkError : BidOutcome
}

interface BidRepository {
    suspend fun loadItem(itemId: String): Item
    suspend fun placeBid(itemId: String, amount: Double): BidOutcome
}

class NetworkBidRepository(
    private val api: BidApi,
    private val auth: AuthRepository,
) : BidRepository {

    override suspend fun loadItem(itemId: String): Item = api.getItem(itemId)

    override suspend fun placeBid(itemId: String, amount: Double): BidOutcome {
        return try {
            val token = auth.accessToken()
            val response = api.placeBid(itemId, BidRequest(amount), "Bearer $token")
            when {
                response.code() == 401 -> BidOutcome.SessionExpired
                response.code() < 500 -> BidOutcome.Placed
                else -> BidOutcome.NetworkError
            }
        } catch (e: IOException) {
            Log.w(TAG, "placeBid failed", e)
            BidOutcome.NetworkError
        }
    }

    private companion object {
        const val TAG = "BidRepository"
    }
}
