package vn.atbm.park.core.network

import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import vn.atbm.park.core.network.dto.*
import vn.atbm.park.core.network.dto.AdminUserPatch
import vn.atbm.park.core.network.dto.AuditLogDto
import vn.atbm.park.core.network.dto.BookingDto
import vn.atbm.park.core.network.dto.BookingRequest
import vn.atbm.park.core.network.dto.ChangePasswordRequest
import vn.atbm.park.core.network.dto.ForgotPasswordRequest
import vn.atbm.park.core.network.dto.LoginRequest
import vn.atbm.park.core.network.dto.MessageResponse
import vn.atbm.park.core.network.dto.PurchaseRequest
import vn.atbm.park.core.network.dto.QrDto
import vn.atbm.park.core.network.dto.QueueCallDto
import vn.atbm.park.core.network.dto.QueueEntryDto
import vn.atbm.park.core.network.dto.QueueJoinRequest
import vn.atbm.park.core.network.dto.RefreshRequest
import vn.atbm.park.core.network.dto.RegisterRequest
import vn.atbm.park.core.network.dto.ResetPasswordRequest
import vn.atbm.park.core.network.dto.RideDto
import vn.atbm.park.core.network.dto.RidePatch
import vn.atbm.park.core.network.dto.RideQueueDto
import vn.atbm.park.core.network.dto.RideRequest
import vn.atbm.park.core.network.dto.ScanRequest
import vn.atbm.park.core.network.dto.ScanResponse
import vn.atbm.park.core.network.dto.ScheduleDto
import vn.atbm.park.core.network.dto.ScheduleRequest
import vn.atbm.park.core.network.dto.SlotDto
import vn.atbm.park.core.network.dto.SlotGenerateRequest
import vn.atbm.park.core.network.dto.StatsDto
import vn.atbm.park.core.network.dto.TicketDto
import vn.atbm.park.core.network.dto.TicketTypeDto
import vn.atbm.park.core.network.dto.TicketTypePatch
import vn.atbm.park.core.network.dto.TicketTypeRequest
import vn.atbm.park.core.network.dto.TokenResponse
import vn.atbm.park.core.network.dto.TransactionDto
import vn.atbm.park.core.network.dto.UpdateProfileRequest
import vn.atbm.park.core.network.dto.UserDto
import vn.atbm.park.core.network.dto.VerifyOtpRequest
import vn.atbm.park.core.network.dto.WalletDto

private const val IDEMPOTENCY = "Idempotency-Key"

interface ParkApi {
    @GET("api/v1/orders") suspend fun orders(): List<TicketOrder>

    @POST("api/v1/tickets/purchase")
    suspend fun cart(@Header(IDEMPOTENCY) key: String, @Body body: Cart): List<TicketDto>

    @POST("api/v1/tickets/batch-qr") suspend fun batch(@Body body: Map<String, List<Long>>): QrDto

    @POST("api/v1/rides/{id}/walk-up")
    suspend fun walk(
        @Path("id") id: Long,
        @Header(IDEMPOTENCY) key: String,
        @Body body: QueueJoinRequest,
    ): QueueEntryDto

    @GET("api/v1/staff/rides/{id}/board") suspend fun board(@Path("id") id: Long): BoardDto

    @GET("api/v1/payments/options") suspend fun paymentOptions(): PaymentOptionsDto

    @GET("api/v1/payments/methods") suspend fun channels(): List<ChannelDto>

    @GET("api/v1/payments/linked-methods") suspend fun links(): List<LinkedDto>

    @POST("api/v1/payments/linked-methods")
    suspend fun link(@Body body: Map<String, String>): LinkedDto

    @POST("api/v1/payments/linked-methods/{id}/verify")
    suspend fun verifyLink(@Path("id") id: Long, @Body body: Map<String, String>): LinkedDto

    @PATCH("api/v1/payments/linked-methods/{id}")
    suspend fun defaultLink(@Path("id") id: Long): LinkedDto

    @DELETE("api/v1/payments/linked-methods/{id}")
    suspend fun unlink(@Path("id") id: Long): LinkedDto

    @POST("api/v1/payments/intents")
    suspend fun pay(@Header(IDEMPOTENCY) key: String, @Body body: IntentRequest): IntentDto

    @GET("api/v1/payments/intents/{id}") suspend fun intent(@Path("id") id: Long): IntentDto

    @POST("api/v1/payments/intents/{id}/confirm-linked")
    suspend fun confirm(
        @Path("id") id: Long,
        @Header(IDEMPOTENCY) key: String,
        @Body body: Map<String, String>,
    ): IntentDto

    // ---- Xác thực
    @POST("api/v1/auth/register") suspend fun register(@Body body: RegisterRequest): UserDto

    @POST("api/v1/auth/login") suspend fun login(@Body body: LoginRequest): TokenResponse

    @POST("api/v1/auth/logout") suspend fun logout(@Body body: RefreshRequest)

    @POST("api/v1/auth/forgot-password")
    suspend fun forgotPassword(@Body body: ForgotPasswordRequest): MessageResponse

    @POST("api/v1/auth/verify-reset-code")
    suspend fun verifyResetCode(@Body body: VerifyOtpRequest): MessageResponse

    @POST("api/v1/auth/reset-password")
    suspend fun resetPassword(@Body body: ResetPasswordRequest): MessageResponse

    // ---- Hồ sơ
    @GET("api/v1/users/me") suspend fun me(): UserDto

    @PATCH("api/v1/users/me") suspend fun updateMe(@Body body: UpdateProfileRequest): UserDto

    @POST("api/v1/users/me/change-password")
    suspend fun changePassword(@Body body: ChangePasswordRequest): TokenResponse

    // ---- Ví
    @GET("api/v1/wallet") suspend fun wallet(): WalletDto

    @GET("api/v1/wallet/transactions")
    suspend fun transactions(
        @Query("limit") limit: Int = 50,
        @Query("offset") offset: Int = 0,
    ): List<TransactionDto>

    // ---- Vé
    @GET("api/v1/park/schedule")
    suspend fun schedule(@Query("day") day: String? = null): ScheduleDto

    @GET("api/v1/ticket-types") suspend fun ticketTypes(): List<TicketTypeDto>

    @POST("api/v1/tickets/purchase")
    suspend fun purchase(
        @Header(IDEMPOTENCY) key: String,
        @Body body: PurchaseRequest,
    ): List<TicketDto>

    @GET("api/v1/tickets")
    suspend fun tickets(
        @Query("limit") limit: Int = 100,
        @Query("offset") offset: Int = 0,
    ): List<TicketDto>

    @GET("api/v1/tickets/{id}") suspend fun ticket(@Path("id") id: Long): TicketDto

    @POST("api/v1/tickets/{id}/cancel") suspend fun cancelTicket(@Path("id") id: Long): TicketDto

    @GET("api/v1/tickets/{id}/qr") suspend fun ticketQr(@Path("id") id: Long): QrDto

    // ---- Trò chơi / đặt lịch / hàng đợi
    @GET("api/v1/rides") suspend fun rides(): List<RideDto>

    @GET("api/v1/rides/{id}") suspend fun ride(@Path("id") id: Long): RideDto

    @GET("api/v1/rides/{id}/slots")
    suspend fun slots(@Path("id") id: Long, @Query("day") day: String? = null): List<SlotDto>

    @POST("api/v1/bookings")
    suspend fun book(@Header(IDEMPOTENCY) key: String, @Body body: BookingRequest): BookingDto

    @GET("api/v1/bookings") suspend fun bookings(): List<BookingDto>

    @POST("api/v1/bookings/{id}/cancel") suspend fun cancelBooking(@Path("id") id: Long): BookingDto

    @GET("api/v1/bookings/{id}/qr") suspend fun bookingQr(@Path("id") id: Long): QrDto

    @POST("api/v1/queue")
    suspend fun joinQueue(
        @Header(IDEMPOTENCY) key: String,
        @Body body: QueueJoinRequest,
    ): QueueEntryDto

    @GET("api/v1/queue") suspend fun myQueue(): List<QueueEntryDto>

    @DELETE("api/v1/queue/{id}") suspend fun leaveQueue(@Path("id") id: Long)

    @GET("api/v1/queue/{id}/qr") suspend fun queueQr(@Path("id") id: Long): QrDto

    // ---- Nhân viên
    @POST("api/v1/staff/scan") suspend fun scan(@Body body: ScanRequest): ScanResponse

    @GET("api/v1/staff/rides/{id}/queue") suspend fun rideQueue(@Path("id") id: Long): RideQueueDto

    @POST("api/v1/staff/rides/{id}/call-next")
    suspend fun callNext(@Path("id") id: Long): QueueCallDto

    @PATCH("api/v1/staff/rides/{id}/crowd-level")
    suspend fun updateCrowdLevel(
        @Path("id") id: Long,
        @Body body: CrowdLevelRequest,
    ): RideDto

    // ---- Quản trị
    @GET("api/v1/admin/stats") suspend fun stats(): StatsDto

    @GET("api/v1/admin/users")
    suspend fun users(
        @Query("search") search: String? = null,
        @Query("limit") limit: Int = 100,
    ): List<UserDto>

    @PATCH("api/v1/admin/users/{id}")
    suspend fun patchUser(@Path("id") id: Long, @Body body: AdminUserPatch): UserDto

    @GET("api/v1/admin/ticket-types") suspend fun allTicketTypes(): List<TicketTypeDto>

    @POST("api/v1/admin/ticket-types")
    suspend fun createTicketType(@Body body: TicketTypeRequest): TicketTypeDto

    @PATCH("api/v1/admin/ticket-types/{id}")
    suspend fun patchTicketType(@Path("id") id: Long, @Body body: TicketTypePatch): TicketTypeDto

    @POST("api/v1/admin/rides") suspend fun createRide(@Body body: RideRequest): RideDto

    @PATCH("api/v1/admin/rides/{id}")
    suspend fun patchRide(@Path("id") id: Long, @Body body: RidePatch): RideDto

    @POST("api/v1/admin/rides/{id}/slots")
    suspend fun generateSlots(@Path("id") id: Long, @Body body: SlotGenerateRequest): List<SlotDto>

    @GET("api/v1/admin/schedules")
    suspend fun schedules(@Query("days") days: Int = 14): List<ScheduleDto>

    @PUT("api/v1/admin/schedules/{day}")
    suspend fun putSchedule(@Path("day") day: String, @Body body: ScheduleRequest): ScheduleDto

    @GET("api/v1/admin/tickets")
    suspend fun allTickets(@Query("limit") limit: Int = 100): List<TicketDto>

    @GET("api/v1/admin/transactions")
    suspend fun allTransactions(@Query("limit") limit: Int = 100): List<TransactionDto>

    @GET("api/v1/admin/audit-logs")
    suspend fun auditLogs(
        @Query("action") action: String? = null,
        @Query("limit") limit: Int = 100,
    ): List<AuditLogDto>
}

/** API làm mới token — dùng client riêng không có Authenticator để tránh vòng lặp. */
interface RefreshApi {
    @POST("api/v1/auth/refresh")
    fun refresh(@Body body: RefreshRequest): retrofit2.Call<TokenResponse>
}
