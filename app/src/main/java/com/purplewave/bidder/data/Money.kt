package com.purplewave.bidder.data

import java.text.NumberFormat
import java.util.Locale

private val usd: NumberFormat = NumberFormat.getCurrencyInstance(Locale.US).apply {
    maximumFractionDigits = 0
}

fun formatUsd(amount: Double): String = usd.format(amount)
