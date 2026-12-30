package com.suki.diary

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class AppProfile(val userId: Long, val nickname: String, val coupleId: Long?, val timeZone: String) {
    constructor(value: JSONObject) : this(
        value.getLong("userId"), value.getString("nickname"),
        if (value.isNull("coupleId")) null else value.getLong("coupleId"),
        value.optString("timeZone", "Asia/Shanghai").takeUnless { it == "null" } ?: "Asia/Shanghai",
    )
    fun json() = JSONObject().put("userId", userId).put("nickname", nickname)
        .put("coupleId", coupleId ?: JSONObject.NULL).put("timeZone", timeZone)
}

internal fun storageKey(value: String): String = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

internal class SavedLogin(val username: String, val password: String)

internal class AppSession(context: Context, val address: String) {
    private val mutex = Mutex()
    private val store = TokenFile(context, address)
    private val loginStore = TokenFile(context, address, prefix = "saved-login-")
    private var saved: JSONObject? = store.read()
    private var access = ""
    private var accessUntil = 0L
    val cachedProfile: AppProfile?
        get() = saved?.takeUnless { it.optBoolean("loginRequired") }?.optJSONObject("profile")?.let(::AppProfile)
    val isRemembered: Boolean get() = saved?.has("refreshToken") == true && !loginRequired
    val loginRequired: Boolean get() = saved?.optBoolean("loginRequired") == true
    val savedUsername: String get() = saved?.optString("username").orEmpty()

    suspend fun login(username: String, password: String, rememberLogin: Boolean): AppProfile = mutex.withLock {
        authenticate(username, password, rememberLogin)
    }

    suspend fun savedLogins(): List<SavedLogin> = mutex.withLock { readSavedLogins() }

    private suspend fun readSavedLogins(): List<SavedLogin> = withContext(Dispatchers.IO) {
        val value = loginStore.read() ?: return@withContext emptyList()
        val list = value.optJSONArray("logins") ?: JSONArray().put(value)
        (0 until minOf(list.length(), 5)).mapNotNull { index ->
            val entry = list.optJSONObject(index) ?: return@mapNotNull null
            val username = entry.optString("username")
            val password = entry.optString("password")
            if (username.isNotBlank() && password.isNotEmpty()) SavedLogin(username, password) else null
        }
    }

    private suspend fun writeSavedLogins(logins: List<SavedLogin>) {
        if (logins.isEmpty()) {
            loginStore.clear()
            return
        }
        val list = JSONArray()
        logins.take(5).forEach { list.put(JSONObject().put("username", it.username).put("password", it.password)) }
        loginStore.write(JSONObject().put("logins", list))
    }

    suspend fun register(username: String, password: String) {
        MediaApi.appJson(MediaConnection(address), "/auth/register", "POST",
            JSONObject().put("username", username).put("password", password))
    }

    suspend fun updateProfile(user: AppProfile) = mutex.withLock {
        saved?.let { value ->
            value.put("profile", user.json())
            store.write(value)
        }
    }

    suspend fun logout() = mutex.withLock {
        val value = saved
        saved = null
        access = ""
        accessUntil = 0
        store.clear()
        value?.optString("refreshToken")?.takeIf(String::isNotBlank)?.let {
            MediaApi.appJson(MediaConnection(address), "/auth/logout", "POST", JSONObject().put("refreshToken", it))
        }
        Unit
    }

    suspend fun keepAccessFresh(): Long? = mutex.withLock {
        if (!isRemembered) return@withLock null
        val remaining = accessUntil - System.currentTimeMillis() / 1000
        if (access.isNotEmpty() && remaining > REFRESH_THRESHOLD_SECONDS) {
            return@withLock ((remaining - REFRESH_THRESHOLD_SECONDS) * 1000).coerceAtMost(60_000L)
        }
        validAccess()
        null
    }

    suspend fun <T> use(action: suspend (MediaConnection) -> T): T {
        val token = mutex.withLock { validAccess() }
        return try {
            action(MediaConnection(address, token))
        } catch (error: MediaRequestException) {
            if (error.code != "ACCESS_INVALID") throw error
            val refreshed = mutex.withLock { if (access == token) refresh() else validAccess() }
            action(MediaConnection(address, refreshed))
        }
    }

    private suspend fun validAccess(): String =
        if (access.isNotEmpty() && accessUntil - System.currentTimeMillis() / 1000 > REFRESH_THRESHOLD_SECONDS) access else refresh()

    private suspend fun refresh(): String {
        val previous = saved?.takeIf { it.has("refreshToken") } ?: throw loginRequiredError()
        val pending = previous.optString("requestId").ifBlank {
            UUID.randomUUID().toString().also {
                previous.put("requestId", it)
                store.write(previous)
            }
        }
        val body = JSONObject().put("refreshToken", previous.getString("refreshToken")).put("requestId", pending)
        try {
            replace(json("/auth/refresh", "POST", body), cachedProfile)
        } catch (error: MediaRequestException) {
            if (error.code != "REFRESH_INVALID") throw error
            access = ""
            accessUntil = 0L
            val username = previous.optString("username")
            val history = readSavedLogins()
            val savedLogin = history.firstOrNull { it.username.equals(username, ignoreCase = true) }
            val password = savedLogin?.password ?: previous.optString("password")
            if (username.isBlank() || password.isEmpty()) {
                markLoginRequired(previous)
                throw loginRequiredError()
            }
            try {
                authenticate(username, password)
            } catch (loginError: MediaRequestException) {
                if (loginError.code != "LOGIN_INVALID") throw loginError
                if (savedLogin != null) writeSavedLogins(history - savedLogin)
                markLoginRequired(previous)
                throw MediaRequestException("保存的登录凭据已失效，请重新登录", 401, "LOGIN_REQUIRED")
            }
        }
        return access
    }

    private suspend fun authenticate(username: String, password: String, rememberLogin: Boolean? = null): AppProfile {
        val tokens = json("/auth/login", "POST", JSONObject().put("username", username).put("password", password))
        val user = AppProfile(tokens.optJSONObject("profile")
            ?: json("/auth/me", token = tokens.getString("accessToken")))
        if (rememberLogin != null) {
            val history = readSavedLogins()
            val others = history.filterNot { it.username.equals(username, ignoreCase = true) }
            if (rememberLogin) writeSavedLogins(listOf(SavedLogin(username, password)) + others)
            else if (others.size != history.size) writeSavedLogins(others)
        }
        // Existing sessions can still recover with their legacy credential until the next explicit login.
        val legacyPassword = saved?.optString("password")?.takeIf { rememberLogin == null && it.isNotEmpty() }
        replace(tokens, user, username, legacyPassword)
        return user
    }

    private suspend fun markLoginRequired(previous: JSONObject) {
        val next = JSONObject(previous.toString())
        next.remove("refreshToken")
        next.remove("refreshExpiresAt")
        next.remove("requestId")
        next.remove("password")
        next.put("loginRequired", true)
        saved = next
        access = ""
        accessUntil = 0L
        store.write(next)
    }

    private fun loginRequiredError() = MediaRequestException("请重新登录以恢复账号", 401, "LOGIN_REQUIRED")

    private suspend fun replace(tokens: JSONObject, profile: AppProfile?, username: String? = savedUsername.takeIf(String::isNotBlank), password: String? = saved?.optString("password")) {
        val next = JSONObject().put("refreshToken", tokens.getString("refreshToken"))
            .put("refreshExpiresAt", tokens.getLong("refreshExpiresAt")).put("profile", profile?.json())
        if (username != null) next.put("username", username)
        if (password != null) next.put("password", password)
        store.write(next)
        saved = next
        access = tokens.getString("accessToken")
        accessUntil = tokens.getLong("accessExpiresAt")
    }

    private suspend fun json(path: String, method: String = "GET", body: JSONObject? = null, token: String = "") =
        MediaApi.appJson(MediaConnection(address, token), path, method, body) as JSONObject

    private companion object {
        const val REFRESH_THRESHOLD_SECONDS = 600L
    }
}

private class TokenFile(context: Context, address: String, prefix: String = "session-") {
    private val file = AtomicFile(File(context.noBackupFilesDir, prefix + storageKey(address)))
    private val alias = "suki-app-session-v1"

    fun read(): JSONObject? = runCatching {
        val bytes = file.readFully()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        JSONObject(String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8))
    }.getOrNull()

    suspend fun write(value: JSONObject) = withContext(Dispatchers.IO) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val bytes = cipher.iv + cipher.doFinal(value.toString().toByteArray(Charsets.UTF_8))
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) { file.delete() }

    private fun key(): SecretKey = synchronized(TokenFile::class.java) {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply {
                init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).build())
            }.generateKey()
    }

}
