package com.sanova.wms.core.data.session

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lưu token/grant đã mã hóa AES-GCM bằng khóa không xuất được trong Android Keystore.
 * Không lưu mật khẩu đăng nhập máy chủ. Không ghi giá trị vào log.
 */
@Singleton
class SecureStore @Inject constructor(@ApplicationContext context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("sanova_secure", Context.MODE_PRIVATE)
    private val plain: SharedPreferences = context.getSharedPreferences("sanova_device", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    @Synchronized
    fun put(name: String, value: String?) {
        if (value == null) {
            prefs.edit().remove(name).apply()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val enc = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val blob = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(enc, Base64.NO_WRAP)
        prefs.edit().putString(name, blob).apply()
    }

    @Synchronized
    fun get(name: String): String? {
        val blob = prefs.getString(name, null) ?: return null
        return try {
            val (iv, data) = blob.split(':').let { Base64.decode(it[0], Base64.NO_WRAP) to Base64.decode(it[1], Base64.NO_WRAP) }
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(data), Charsets.UTF_8)
        } catch (e: Exception) {
            prefs.edit().remove(name).apply()
            null
        }
    }

    /** Định danh cài đặt (không bí mật) gửi kèm phiên; mã thiết bị ngắn dùng trong số phiếu tạm. */
    val deviceId: String
        @Synchronized get() = plain.getString("device_id", null) ?: UUID.randomUUID().toString().also { plain.edit().putString("device_id", it).apply() }

    val deviceTag: String get() = deviceId.replace("-", "").uppercase().filter { it.isLetterOrDigit() }.take(3)

    fun getPlain(name: String): String? = plain.getString(name, null)
    fun putPlain(name: String, value: String?) = plain.edit().apply { if (value == null) remove(name) else putString(name, value) }.apply()

    /** Số thứ tự phiếu tạm theo ngày trên máy (không dùng làm khóa giao dịch). */
    @Synchronized
    fun nextLocalSequence(day: String): Int {
        val k = "seq_$day"
        val next = plain.getInt(k, 0) + 1
        plain.edit().putInt(k, next).apply()
        return next
    }

    private companion object {
        const val ALIAS = "sanova_secure_v1"
        const val TRANSFORM = "AES/GCM/NoPadding"
    }
}

/** Mã mở khóa offline: PBKDF2-HMAC-SHA256 có muối; không lưu dạng đọc được; không có mật khẩu cố định trong code. */
object PinHasher {
    private const val ITERATIONS = 120_000
    private val random = SecureRandom()

    fun hash(pin: String, salt: ByteArray = ByteArray(16).also { random.nextBytes(it) }): String {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return Base64.encodeToString(salt, Base64.NO_WRAP) + ":" + Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    fun verify(pin: String, stored: String): Boolean {
        val parts = stored.split(':')
        if (parts.size != 2) return false
        val expected = hash(pin, Base64.decode(parts[0], Base64.NO_WRAP))
        return java.security.MessageDigest.isEqual(expected.toByteArray(), stored.toByteArray())
    }

    fun isValidFormat(pin: String) = pin.length in 6..8 && pin.all { it.isDigit() } && pin.toSet().size > 1
}
