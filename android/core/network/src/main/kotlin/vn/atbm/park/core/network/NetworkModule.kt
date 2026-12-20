package vn.atbm.park.core.network

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.ConnectionSpec
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.TlsVersion
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton

/** OkHttpClient nền: TLS 1.2/1.3 + CA pinning, không tự gắn Bearer token hay viết lại URL. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class BaseClient

@Qualifier
@Retention(AnnotationRetention.BINARY)
internal annotation class DynamicClient

@Module
@InstallIn(SingletonComponent::class)
internal object NetworkModule {

    @Provides @Singleton
    fun json(): Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
    }

    @Provides @Singleton
    fun serverConfigStore(impl: DataStoreServerConfigStore): ServerConfigStore = impl

    /** Client nền: TLS 1.2+/1.3, chỉ tin CA dự án, timeout hợp lý, log ẩn token. */
    @Provides @Singleton @BaseClient
    fun baseClient(@ApplicationContext context: Context): OkHttpClient {
        val (socketFactory, trustManager) = ParkTrust.create(context)
        val tls = ConnectionSpec.Builder(ConnectionSpec.RESTRICTED_TLS)
            .tlsVersions(TlsVersion.TLS_1_3, TlsVersion.TLS_1_2)
            .build()
        return OkHttpClient.Builder()
            .sslSocketFactory(socketFactory, trustManager)
            .connectionSpecs(listOf(tls)) // không có CLEARTEXT
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .apply {
                if (BuildConfig.DEBUG) {
                    addInterceptor(
                        HttpLoggingInterceptor().apply {
                            level = HttpLoggingInterceptor.Level.BASIC
                            redactHeader("Authorization")
                        },
                    )
                }
            }
            .build()
    }

    @Provides @Singleton @DynamicClient
    fun dynamicClient(
        @BaseClient base: OkHttpClient,
        dynamicBaseUrl: DynamicBaseUrlInterceptor,
    ): OkHttpClient = base.newBuilder()
        .addInterceptor(dynamicBaseUrl)
        .build()

    @Provides @Singleton
    fun refreshApi(@DynamicClient client: OkHttpClient, json: Json): RefreshApi =
        retrofit(client, json).create(RefreshApi::class.java)

    @Provides @Singleton
    fun apiClient(
        @DynamicClient base: OkHttpClient,
        authInterceptor: AuthInterceptor,
        authenticator: TokenAuthenticator,
    ): OkHttpClient = base.newBuilder()
        .addInterceptor(authInterceptor)
        .authenticator(authenticator)
        .build()

    @Provides @Singleton
    fun parkApi(client: OkHttpClient, json: Json): ParkApi =
        retrofit(client, json).create(ParkApi::class.java)

    private fun retrofit(client: OkHttpClient, json: Json): Retrofit = Retrofit.Builder()
        .baseUrl(BuildConfig.BASE_URL)
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
}
