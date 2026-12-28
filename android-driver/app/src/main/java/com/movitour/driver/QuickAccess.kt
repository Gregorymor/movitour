package com.movitour.driver

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import java.security.KeyPairGenerator
import java.security.KeyStore
import javax.crypto.Cipher
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

// Only the public key can be used unattended (including during refresh).
// Each use of the private key requires a new strong biometric match.
internal class QuickAccess(private val activity: MainActivity) {
    private val prefs = activity.getSharedPreferences("driver_access", 0)
    private val alias = "movitour.quick.v1"
    private val store get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    // Android Keystore uses SHA-1 for MGF1 on older devices. Match both providers explicitly.
    private val oaep = javax.crypto.spec.OAEPParameterSpec("SHA-256", "MGF1",
        java.security.spec.MGF1ParameterSpec.SHA1, javax.crypto.spec.PSource.PSpecified.DEFAULT)
    private fun cipher() = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding")
    fun exists() = prefs.contains("sealed") && !prefs.getBoolean("pending", false)
    fun saveRenewal(token: String) {
        check(exists())
        rotate(checkNotNull(prefs.getString("driver", null)), token)
    }
    fun matches(driver: String) = exists() && prefs.getString("driver", null) == driver
    suspend fun activate(driver: String, token: String) {
        try {
            enroll(driver, token)
            val verified = kotlinx.coroutines.suspendCancellableCoroutine<Boolean> { continuation ->
                unlock("Activar huella en Movitour") { recovered ->
                    if (continuation.isActive) continuation.resumeWith(Result.success(recovered == token))
                }
            }
            check(verified)
            check(prefs.edit().remove("pending").commit())
        } catch (failure: Exception) {
            clear()
            throw failure
        }
    }
    fun supported() = BiometricManager.from(activity).canAuthenticate(
        BiometricManager.Authenticators.BIOMETRIC_STRONG
    ) == BiometricManager.BIOMETRIC_SUCCESS

    fun clear() {
        prefs.edit().clear().apply()
        runCatching { store.deleteEntry(alias) }
    }

    fun rotate(driver: String, token: String) {
        if (prefs.getString("driver", null) != driver) return
        require(token.isNotBlank())
        val sealed = cipher().run {
            init(Cipher.ENCRYPT_MODE, store.getCertificate(alias).publicKey, oaep)
            doFinal(token.toByteArray())
        }
        check(prefs.edit().putString("sealed", Base64.encodeToString(sealed, Base64.NO_WRAP)).commit())
    }

    private fun enroll(driver: String, token: String) {
        check(supported())
        clear()
        KeyPairGenerator.getInstance("RSA", "AndroidKeyStore").apply {
            initialize(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(2048)
                .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA1)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
                .setUserAuthenticationRequired(true)
                .setInvalidatedByBiometricEnrollment(true)
                .build())
            generateKeyPair()
        }
        prefs.edit().putBoolean("pending", true).putString("driver", driver).apply()
        rotate(driver, token)
    }

    fun unlock(title: String = "Entrar a Movitour",
        onUnavailable: (String) -> Unit = {}, result: (String?) -> Unit) {
        runCatching {
            val encrypted = Base64.decode(checkNotNull(prefs.getString("sealed", null)), Base64.NO_WRAP)
            val operation = cipher().apply { init(Cipher.DECRYPT_MODE, store.getKey(alias, null), oaep) }
            val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(auth: BiometricPrompt.AuthenticationResult) {
                        val token = runCatching { String(checkNotNull(auth.cryptoObject?.cipher).doFinal(encrypted)) }
                            .getOrNull()?.takeIf { it.isNotBlank() }
                        if (token == null) clear()
                        result(token)
                    }
                    override fun onAuthenticationError(code: Int, message: CharSequence) {
                        onUnavailable(message.toString())
                        result(null)
                    }
                })
            prompt.authenticate(BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setNegativeButtonText("Cancelar").build(), BiometricPrompt.CryptoObject(operation))
        }.onFailure { failure ->
            if (failure is java.security.InvalidKeyException || failure is java.security.UnrecoverableKeyException ||
                failure is IllegalArgumentException || failure is IllegalStateException) clear()
            else onUnavailable("Android no pudo iniciar la verificación. Inténtalo de nuevo.")
            result(null)
        }
    }
}

internal const val AUTH_HOST = "https://proqjyarbrwqfzoottng.supabase.co"

// The bundled SDK's OTP sender cannot specify WhatsApp. Never fall back to SMS.
internal suspend fun requestWhatsApp(number: String, key: String, linkToken: String? = null): Boolean = withContext(Dispatchers.IO) {
    require(number.matches(Regex("\\+[1-9][0-9]{7,14}")))
    fun connection(path: String) = (java.net.URL("$AUTH_HOST/auth/v1/$path").openConnection() as HttpsURLConnection).apply {
        connectTimeout = 10000
        readTimeout = 12000
        instanceFollowRedirects = false
        setRequestProperty("apikey", key)
    }
    val settings = connection("settings")
    val enabled = try {
        val json = JSONObject(settings.inputStream.bufferedReader().use { it.readText() })
        json.getJSONObject("external").optBoolean("phone") && !json.optBoolean("phone_autoconfirm", true) &&
            json.optString("sms_provider") in setOf("twilio", "twilio_verify")
    } finally { settings.disconnect() }
    if (!enabled) return@withContext false
    val send = connection(if (linkToken == null) "otp" else "user")
    try {
        send.requestMethod = if (linkToken == null) "POST" else "PUT"
        if (linkToken != null) send.setRequestProperty("Authorization", "Bearer $linkToken")
        send.doOutput = true
        send.setRequestProperty("Content-Type", "application/json")
        send.outputStream.bufferedWriter().use {
            it.write(JSONObject().put("phone", number).put("channel", "whatsapp")
                .apply { if (linkToken == null) put("create_user", false) }.toString())
        }
        check(send.responseCode in 200..299)
        true
    } finally { send.disconnect() }
}

// Confirm the change without replacing the signed-in driver's session.
internal suspend fun confirmPhone(key: String, phone: String, code: String) = withContext(Dispatchers.IO) {
    val verify = java.net.URL("$AUTH_HOST/auth/v1/verify").openConnection() as HttpsURLConnection
    try {
        verify.connectTimeout = 10000
        verify.readTimeout = 12000
        verify.instanceFollowRedirects = false
        verify.requestMethod = "POST"
        verify.doOutput = true
        verify.setRequestProperty("apikey", key)
        verify.setRequestProperty("Content-Type", "application/json")
        verify.outputStream.bufferedWriter().use {
            it.write(JSONObject().put("phone", phone).put("type", "phone_change")
                .put("token", code).toString())
        }
        check(verify.responseCode in 200..299)
    } finally { verify.disconnect() }
}
