package com.purplewave.bidder

import android.content.Context
import com.purplewave.bidder.data.AuthRepository
import com.purplewave.bidder.data.BidApi
import com.purplewave.bidder.data.BidRepository
import com.purplewave.bidder.data.NetworkBidRepository
import com.purplewave.bidder.live.LiveUpdates
import com.purplewave.bidder.live.PriceSocket
import com.purplewave.bidder.notifications.AndroidBidNotifier
import com.purplewave.bidder.notifications.BidNotifier
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.create
import java.util.concurrent.TimeUnit

/** Hand-rolled dependency container. Swap for Hilt if you want; it isn't required. */
class AppContainer(context: Context) {

    val json = Json { ignoreUnknownKeys = true }

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .addInterceptor(HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC })
        .build()

    private val retrofit: Retrofit = Retrofit.Builder()
        .baseUrl(BuildConfig.API_BASE_URL)
        .client(okHttpClient)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()

    val api: BidApi = retrofit.create()

    val auth = AuthRepository(api)

    val bidRepository: BidRepository = NetworkBidRepository(api, auth)

    val liveUpdates: LiveUpdates = PriceSocket(okHttpClient, json, BuildConfig.API_BASE_URL, auth)

    val notifier: BidNotifier = AndroidBidNotifier(context.applicationContext)
}
