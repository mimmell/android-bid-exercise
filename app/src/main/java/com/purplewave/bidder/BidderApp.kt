package com.purplewave.bidder

import android.app.Application
import com.purplewave.bidder.notifications.Notifications

class BidderApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        container = AppContainer(this)
    }
}
