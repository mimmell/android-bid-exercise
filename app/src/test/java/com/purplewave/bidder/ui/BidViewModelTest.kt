package com.purplewave.bidder.ui

import com.purplewave.bidder.data.BidOutcome
import com.purplewave.bidder.data.BidRepository
import com.purplewave.bidder.data.Item
import com.purplewave.bidder.live.LiveEvent
import com.purplewave.bidder.live.LiveUpdates
import com.purplewave.bidder.notifications.BidNotifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BidViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `successful bid shows high bidder message`() = runTest(dispatcher) {
        val viewModel = BidViewModel("lot-4471", FakeBidRepository(BidOutcome.Placed), FakeLiveUpdates(), FakeNotifier())

        viewModel.onPlaceBid()

        backgroundScope.launch {
            viewModel.uiState.drop(1).collect { state ->
                assertEquals("You're the high bidder!", state.message)
            }
        }
    }

    @Test
    fun `failed bid tells the bidder to try again`() = runTest(dispatcher) {
        val viewModel = BidViewModel("lot-4471", FakeBidRepository(BidOutcome.NetworkError), FakeLiveUpdates(), FakeNotifier())

        viewModel.onPlaceBid()

        backgroundScope.launch {
            viewModel.uiState.drop(1).collect { state ->
                assertEquals("Bid failed. Tap to try again.", state.message)
            }
        }
    }
}

private val testItem = Item(
    id = "lot-4471",
    lot = "4471",
    title = "2016 John Deere 333G Compact Track Loader",
    location = "Hays, KS",
    currentBid = 41_250.0,
    minNextBid = 41_500.0,
    closesAt = 0L,
    status = "open",
)

private class FakeBidRepository(private val outcome: BidOutcome) : BidRepository {
    val placed = mutableListOf<Double>()
    override suspend fun loadItem(itemId: String): Item = testItem
    override suspend fun placeBid(itemId: String, amount: Double): BidOutcome {
        placed += amount
        return outcome
    }
}

private class FakeLiveUpdates : LiveUpdates {
    override val events: Flow<LiveEvent> = MutableSharedFlow()
    override fun connect(itemId: String) = Unit
    override fun disconnect() = Unit
}

private class FakeNotifier : BidNotifier {
    override fun outbid(itemTitle: String, amount: Double) = Unit
    override fun promotion(title: String, body: String) = Unit
}
