package com.purplewave.bidder.data

import kotlinx.serialization.Serializable

@Serializable
data class Item(
    val id: String,
    val lot: String,
    val title: String,
    val location: String,
    val currentBid: Double,
    val minNextBid: Double,
    val highBidder: String? = null,
    /** Epoch millis. */
    val closesAt: Long,
    val status: String,
)

@Serializable
data class BidRequest(val amount: Double)

@Serializable
data class BidResponse(
    val bidId: String,
    val itemId: String,
    val amount: Double,
    val status: String,
    val highBidder: Boolean = false,
    val replayed: Boolean = false,
)

@Serializable
data class MyBid(
    val bidId: String,
    val amount: Double,
    val idempotencyKey: String? = null,
    val receivedAt: String,
)

@Serializable
data class LoginRequest(val username: String)

@Serializable
data class RefreshRequest(val refreshToken: String)

@Serializable
data class TokenResponse(
    val accessToken: String,
    val refreshToken: String,
    /** Seconds. */
    val expiresIn: Long,
    val bidderId: String,
)
