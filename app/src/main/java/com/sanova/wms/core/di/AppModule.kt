package com.sanova.wms.core.di

import android.content.Context
import androidx.room.Room
import com.sanova.wms.BuildConfig
import com.sanova.wms.core.data.db.SanovaDatabase
import com.sanova.wms.core.data.net.ApiJson
import com.sanova.wms.core.data.net.SanovaApi
import com.sanova.wms.core.data.session.SessionManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): SanovaDatabase =
        Room.databaseBuilder(context, SanovaDatabase::class.java, "sanova.db").build()

    @Provides
    @Singleton
    fun okHttp(session: Provider<SessionManager>): OkHttpClient {
        val auth = Interceptor { chain ->
            val original = chain.request()
            val b = original.newBuilder().header("X-Correlation-Id", UUID.randomUUID().toString().replace("-", ""))
            if (!original.url.encodedPath.contains("/auth/login") && !original.url.encodedPath.contains("/auth/refresh")) {
                session.get().accessToken()?.let { b.header("Authorization", "Bearer $it") }
            }
            chain.proceed(b.build())
        }
        // Hết hạn access token: làm mới một lần rồi gửi lại; không biến 401 thành lỗi hàng hóa.
        val authenticator = object : Authenticator {
            override fun authenticate(route: Route?, response: Response): Request? {
                val path = response.request.url.encodedPath
                if (path.contains("/auth/") || responseCount(response) >= 2) return null
                val failed = response.request.header("Authorization")?.removePrefix("Bearer ")
                val token = runBlocking { session.get().refreshTokens(failed) } ?: return null
                return response.request.newBuilder().header("Authorization", "Bearer $token").build()
            }
        }
        val builder = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(auth)
            .authenticator(authenticator)
        if (BuildConfig.DIAGNOSTICS) {
            // Chỉ log dòng yêu cầu/trạng thái; không log header Authorization hay nội dung.
            val logging = okhttp3.logging.HttpLoggingInterceptor().apply {
                level = okhttp3.logging.HttpLoggingInterceptor.Level.BASIC
                redactHeader("Authorization")
            }
            builder.addInterceptor(logging)
        }
        return builder.build()
    }

    private fun responseCount(response: Response): Int {
        var r: Response? = response
        var count = 1
        while (r?.priorResponse != null) { count++; r = r.priorResponse }
        return count
    }

    @Provides
    @Singleton
    fun api(client: OkHttpClient): SanovaApi = Retrofit.Builder()
        .baseUrl(BuildConfig.API_BASE_URL)
        .client(client)
        .addConverterFactory(ApiJson.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(SanovaApi::class.java)
}
