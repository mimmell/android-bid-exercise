package com.purplewave.bidder.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.purplewave.bidder.data.Item
import com.purplewave.bidder.data.formatUsd
import kotlinx.coroutines.delay

@Composable
fun ItemScreen(viewModel: BidViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val item = state.item
            when {
                item != null -> ItemDetails(item, state, onPlaceBid = viewModel::onPlaceBid)
                state.loadError != null -> {
                    Text(state.loadError!!, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = viewModel::onRetryLoad) { Text("Try again") }
                }
                else -> CircularProgressIndicator()
            }
        }
    }
}

@Composable
private fun ItemDetails(item: Item, state: BidUiState, onPlaceBid: () -> Unit) {
    Text("Lot ${item.lot} · ${item.location}", style = MaterialTheme.typography.labelLarge)
    Text(item.title, style = MaterialTheme.typography.headlineSmall)
    Spacer(Modifier.height(8.dp))
    Text("Current bid", style = MaterialTheme.typography.labelMedium)
    Text(formatUsd(item.currentBid), style = MaterialTheme.typography.displaySmall)
    Text(
        if (item.highBidder == null) "No bids yet" else "High bidder: ${item.highBidder}",
        style = MaterialTheme.typography.bodyMedium,
    )
    Countdown(closesAt = item.closesAt, closed = item.status == "closed")
    Spacer(Modifier.height(8.dp))
    Button(
        onClick = onPlaceBid,
        enabled = item.status != "closed",
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("Bid ${formatUsd(item.minNextBid)}")
    }
    state.message?.let {
        Text(
            it,
            color = if (state.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

@Composable
private fun Countdown(closesAt: Long, closed: Boolean) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(closesAt) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val remaining = ((closesAt - now) / 1000).coerceAtLeast(0)
    val text = if (closed || remaining == 0L) {
        "Bidding closed"
    } else {
        "Closes in %d:%02d".format(remaining / 60, remaining % 60)
    }
    Text(text, style = MaterialTheme.typography.titleSmall)
}
