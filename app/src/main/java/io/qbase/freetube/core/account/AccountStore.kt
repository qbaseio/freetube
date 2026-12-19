package io.qbase.freetube.core.account

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dagger.hilt.android.qualifiers.ApplicationContext
import io.qbase.freetube.core.logging.appLog
import io.qbase.freetube.core.util.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

enum class AccountState { SignedOut, SignedIn, Expired }

/**
 * The optional YouTube login's cookies (DESIGN.md §5.3, signed-in fallback). Stored only on this device:
 * encrypted with an AES-GCM key that never leaves the Android Keystore, in `noBackupFilesDir` (also excluded
 * from backups by rule). Never log what it holds.
 */
@Singleton
class AccountStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:IoDispatcher private val io: CoroutineDispatcher,
) {
    private val file get() = File(context.noBackupFilesDir, "account/cookies.bin")

    private val _state = MutableStateFlow(if (file.exists()) AccountState.SignedIn else AccountState.SignedOut)
    val state: StateFlow<AccountState> = _state.asStateFlow()

    @Volatile private var cached: String? = null

    /** The stored cookies, or null when signed out (or the key is gone, which signs out). */
    suspend fun cookies(): String? = withContext(io) {
        cached ?: read()?.also { cached = it }
    }

    suspend fun save(cookies: String) = withContext(io) {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val encrypted = cipher.doFinal(cookies.toByteArray())
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeBytes(byteArrayOf(cipher.iv.size.toByte()) + cipher.iv + encrypted)
        tmp.renameTo(file)
        cached = cookies
        _state.value = AccountState.SignedIn
    }

    /** YouTube refused the stored login: keep nothing, and let the UI offer to sign in again. */
    suspend fun markExpired() {
        clear()
        _state.value = AccountState.Expired
    }

    suspend fun signOut() {
        clear()
        _state.value = AccountState.SignedOut
    }

    private suspend fun clear() = withContext(io) {
        cached = null
        file.delete()
        runCatching { keyStore().deleteEntry(KEY_ALIAS) }
    }

    private fun read(): String? {
        if (!file.exists()) return null
        return try {
            val bytes = file.readBytes()
            val ivSize = bytes[0].toInt()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, existingKey() ?: throw GeneralSecurityException("No key"),
                GCMParameterSpec(TAG_BITS, bytes, 1, ivSize))
            String(cipher.doFinal(bytes, 1 + ivSize, bytes.size - 1 - ivSize))
        } catch (e: Exception) {
            // The key went away (cleared credentials, restored file): the login can't be read back.
            appLog.info("Stored sign-in unreadable, signing out: ${e.javaClass.simpleName}")
            file.delete()
            _state.value = AccountState.SignedOut
            null
        }
    }

    private fun keyStore() = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    private fun existingKey(): SecretKey? = keyStore().getKey(KEY_ALIAS, null) as? SecretKey

    private fun key(): SecretKey = existingKey() ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        .apply {
            init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }
        .generateKey()

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "freetube.account"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
    }
}
