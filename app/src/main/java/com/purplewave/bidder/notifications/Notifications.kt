package com.purplewave.bidder.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.purplewave.bidder.data.formatUsd

object Notifications {
    const val CHANNEL_UPDATES = "pw_updates"

    fun createChannels(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_UPDATES,
            "Purple Wave updates",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Auction news, promotions and bid activity"
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }
}

interface BidNotifier {
    fun outbid(itemTitle: String, amount: Double)
    fun promotion(title: String, body: String)
}

class AndroidBidNotifier(private val context: Context) : BidNotifier {

    override fun outbid(itemTitle: String, amount: Double) {
        show(
            id = OUTBID_ID,
            title = "You've been outbid",
            body = "$itemTitle is now at ${formatUsd(amount)}.",
        )
    }

    override fun promotion(title: String, body: String) {
        show(id = PROMO_ID, title = title, body = body)
    }

    private fun show(id: Int, title: String, body: String) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return
        val notification = NotificationCompat.Builder(context, Notifications.CHANNEL_UPDATES)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(id, notification)
    }

    private companion object {
        const val OUTBID_ID = 1
        const val PROMO_ID = 2
    }
}
