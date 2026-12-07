package com.companionlink.app

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

data class User(val id: Long, val full_name: String, val email: String, val role: String, val is_verified: Boolean)
data class AuthResponse(val token: String, val user: User)
data class LoginBody(val email: String, val password: String)
data class RegisterBody(val full_name: String, val email: String, val password: String, val role: String)

data class Companion(
    val id: Long, val name: String, val headline: String, val bio: String, val city: String,
    val hourly_rate: Double, val currency: String, val activities: List<String>,
    val languages: List<String>, val is_available: Boolean, val avg_rating: Double,
    val review_count: Int, val is_verified: Boolean
)
data class CompanionList(val companions: List<Companion>)
data class Review(val rating: Int, val comment: String?, val created_at: String, val client_name: String)
data class CompanionDetail(val companion: Companion, val reviews: List<Review>)

data class BookingBody(
    val companion_id: Long, val start_time: String, val duration_hours: Double,
    val activity: String, val meeting_place: String, val notes: String?
)
data class BookingCreated(val booking_id: Long, val total_amount: Double, val status: String)
data class Booking(
    val id: Long, val start_time: String, val duration_hours: Double, val activity: String,
    val meeting_place: String, val total_amount: String, val status: String,
    val other_name: String, val reviewed: Boolean
)
data class BookingList(val bookings: List<Booking>)
data class StatusResponse(val status: String)
data class ReviewBody(val booking_id: Long, val rating: Int, val comment: String?)
data class Ok(val ok: Boolean)

data class ProfileBody(
    val headline: String, val bio: String, val city: String, val hourly_rate: Double,
    val activities: List<String>, val languages: List<String>, val is_available: Boolean
)

interface CompanionApi {
    @POST("auth/login") suspend fun login(@Body b: LoginBody): AuthResponse
    @POST("auth/register") suspend fun register(@Body b: RegisterBody): AuthResponse
    @GET("companions") suspend fun companions(
        @Query("city") city: String? = null, @Query("max_rate") maxRate: Double? = null,
        @Query("min_rating") minRating: Double? = null
    ): CompanionList
    @GET("companions/{id}") suspend fun companion(@Path("id") id: Long): CompanionDetail
    @PUT("companions/me") suspend fun saveProfile(@Body b: ProfileBody): Ok
    @POST("bookings") suspend fun book(@Body b: BookingBody): BookingCreated
    @GET("bookings") suspend fun bookings(): BookingList
    @POST("bookings/{id}/{action}") suspend fun act(@Path("id") id: Long, @Path("action") action: String): StatusResponse
    @POST("reviews") suspend fun review(@Body b: ReviewBody): Ok
}

object Session {
    var token: String? = null
    var user: User? = null
}

object Net {
    private val client = OkHttpClient.Builder()
        .addInterceptor(Interceptor { chain ->
            val req = chain.request().newBuilder().apply {
                Session.token?.let { header("Authorization", "Bearer $it") }
            }.build()
            chain.proceed(req)
        }).build()

    val api: CompanionApi = Retrofit.Builder()
        .baseUrl(BuildConfig.API_BASE)
        .client(client)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(CompanionApi::class.java)
}

/** Turns Retrofit/HTTP failures into a readable message using the API's {"error": "..."} body. */
fun Throwable.friendly(): String = when (this) {
    is retrofit2.HttpException -> try {
        com.google.gson.JsonParser.parseString(response()?.errorBody()?.string() ?: "")
            .asJsonObject.get("error").asString
    } catch (_: Exception) { "Request failed (${code()})" }
    is java.io.IOException -> "Cannot reach the server. Check your connection."
    else -> message ?: "Something went wrong"
}
