package com.purplewave.bidder.live

import kotlinx.coroutines.flow.Flow

/** Messages from the item's live channel. See docs/API.md. */
sealed interface LiveEvent {
    data class Price(val currentBid: Double, val minNextBid: Double, val highBidder: String?) : LiveEvent
    data class Outbid(val amount: Double) : LiveEvent
    data class Promo(val title: String, val body: String) : LiveEvent
    data class Closed(val winner: String?, val finalBid: Double) : LiveEvent
}

interface LiveUpdates {
    val events: Flow<LiveEvent>
    fun connect(itemId: String)
    fun disconnect()
}
