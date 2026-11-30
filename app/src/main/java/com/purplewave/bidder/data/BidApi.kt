package com.purplewave.bidder.data

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path

/** See docs/API.md. */
interface BidApi {

    @POST("auth/login")
    suspend fun login(@Body body: LoginRequest): TokenResponse

    @POST("auth/refresh")
    suspend fun refresh(@Body body: RefreshRequest): TokenResponse

    @GET("items/{itemId}")
    suspend fun getItem(@Path("itemId") itemId: String): Item

    @POST("items/{itemId}/bids")
    suspend fun placeBid(
        @Path("itemId") itemId: String,
        @Body body: BidRequest,
        @Header("Authorization") authorization: String,
    ): Response<BidResponse>

    @GET("items/{itemId}/my-bids")
    suspend fun myBids(
        @Path("itemId") itemId: String,
        @Header("Authorization") authorization: String,
    ): List<MyBid>
}
