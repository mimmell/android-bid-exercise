package com.purplewave.bidder.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.purplewave.bidder.BidderApp
import com.purplewave.bidder.data.BidOutcome
import com.purplewave.bidder.data.BidRepository
import com.purplewave.bidder.data.Item
import com.purplewave.bidder.live.LiveEvent
import com.purplewave.bidder.live.LiveUpdates
import com.purplewave.bidder.notifications.BidNotifier
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BidUiState(
    val item: Item? = null,
    val loadError: String? = null,
    val message: String? = null,
    val isError: Boolean = false,
)

class BidViewModel(
    private val itemId: String,
    private val repository: BidRepository,
    private val liveUpdates: LiveUpdates,
    private val notifier: BidNotifier,
) : ViewModel() {

    private val _uiState = MutableStateFlow(BidUiState())
    val uiState: StateFlow<BidUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch { loadItem() }
        viewModelScope.launch { liveUpdates.events.collect(::onLiveEvent) }
        liveUpdates.connect(itemId)
    }

    fun onPlaceBid() {
        _uiState.update { it.copy(message = "Bid placed!", isError = false) }
        viewModelScope.launch {
            when (submitBid()) {
                BidOutcome.Placed ->
                    _uiState.update { it.copy(message = "You're the high bidder!", isError = false) }
                BidOutcome.SessionExpired -> Unit // We sign in again on the next launch.
                BidOutcome.NetworkError ->
                    _uiState.update { it.copy(message = "Bid failed. Tap to try again.", isError = true) }
            }
        }
    }

    /** Bids the current asking price, retrying on bad connections. */
    private suspend fun submitBid(): BidOutcome {
        repeat(MAX_ATTEMPTS) {
            val amount = _uiState.value.item?.minNextBid ?: return BidOutcome.NetworkError
            val outcome = repository.placeBid(itemId, amount)
            if (outcome != BidOutcome.NetworkError) return outcome
            delay(RETRY_DELAY_MS)
        }
        return BidOutcome.NetworkError
    }

    fun onRetryLoad() {
        viewModelScope.launch { loadItem() }
    }

    private suspend fun loadItem() {
        try {
            val item = repository.loadItem(itemId)
            _uiState.update { it.copy(item = item, loadError = null) }
        } catch (e: Exception) {
            _uiState.update { it.copy(loadError = "Couldn't load this item.") }
        }
    }

    private fun onLiveEvent(event: LiveEvent) {
        when (event) {
            is LiveEvent.Price -> _uiState.update { state ->
                state.copy(
                    item = state.item?.copy(
                        currentBid = event.currentBid,
                        minNextBid = event.minNextBid,
                        highBidder = event.highBidder,
                    ),
                )
            }
            is LiveEvent.Outbid -> notifier.outbid(_uiState.value.item?.title ?: "Your item", event.amount)
            is LiveEvent.Promo -> notifier.promotion(event.title, event.body)
            is LiveEvent.Closed -> _uiState.update { state ->
                state.copy(item = state.item?.copy(status = "closed", currentBid = event.finalBid, highBidder = event.winner))
            }
        }
    }

    override fun onCleared() {
        liveUpdates.disconnect()
    }

    companion object {
        const val ITEM_ID = "lot-4471"
        private const val MAX_ATTEMPTS = 3
        private const val RETRY_DELAY_MS = 1_000L

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as BidderApp).container
                BidViewModel(ITEM_ID, container.bidRepository, container.liveUpdates, container.notifier)
            }
        }
    }
}
