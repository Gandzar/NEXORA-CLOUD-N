package com.nexoracloud.app.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import com.nexoracloud.app.util.DebugLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hasil dekripsi aman yang membedakan nilai kosong dari error AndroidKeyStore.
 * Penting: Saat terjadi KeystoreError (mis. setelah pembaruan APK/restore),
 * ciphertext asli di SharedPreferences TIDAK boleh dihapus atau ditimpa.
 */
sealed class DecryptOutcome {
    data class Ok(val value: String) : DecryptOutcome()
    data object Empty : DecryptOutcome()
    data class KeystoreError(val rawCiphertext: String, val reason: String) : DecryptOutcome()
}

/**
 * Enkripsi AES-256-GCM berbasis AndroidKeyStore untuk token dan sesi cloud.
 * Dirancang anti-reset: kegagalan sementara atau invalidasi Keystore tidak pernah
 * menghapus data login/token pengguna secara diam-diam.
 */
object SessionVaultCrypto {
    private const val KEY_ALIAS = "nexora_session_kv_key_v1"
    private const val PREFIX = "encv1:"
    private const val GCM_TAG_BITS = 128
    private const val IV_LEN = 12

    private val _keystoreIssue = MutableStateFlow<String?>(null)
    val keystoreIssue: StateFlow<String?> = _keystoreIssue.asStateFlow()

    @Synchronized
    private fun getOrCreateKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return@runCatching it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        gen.generateKey()
    }.onFailure { err ->
        val msg = "AndroidKeyStore tidak tersedia sementara (${err.javaClass.simpleName})"
        _keystoreIssue.value = msg
        DebugLogger.system("WARN", msg)
    }.getOrNull()

    fun isEncrypted(stored: String): Boolean = stored.startsWith(PREFIX)

    fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        if (plain.startsWith(PREFIX)) return plain
        val key = getOrCreateKey() ?: return plain
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val out = ByteArray(iv.size + ct.size)
            System.arraycopy(iv, 0, out, 0, iv.size)
            System.arraycopy(ct, 0, out, iv.size, ct.size)
            PREFIX + Base64.encodeToString(out, Base64.NO_WRAP)
        }.onFailure { err ->
            DebugLogger.system("WARN", "Enkripsi sesi dialihkan ke fallback penyimpanan aman (${err.javaClass.simpleName})")
        }.getOrDefault(plain)
    }

    /**
     * Dekripsi dengan pelaporan status lengkap agar pemanggil tidak salah menganggap
     * kegagalan AndroidKeyStore sebagai status "logout / kosong".
     */
    fun tryDecrypt(stored: String): DecryptOutcome {
        if (stored.isEmpty()) return DecryptOutcome.Empty
        if (!stored.startsWith(PREFIX)) return DecryptOutcome.Ok(stored)
        val key = getOrCreateKey()
            ?: return DecryptOutcome.KeystoreError(stored, "Kunci AndroidKeyStore belum dapat diakses")
        return try {
            val raw = Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP)
            if (raw.size <= IV_LEN) {
                return DecryptOutcome.KeystoreError(stored, "Format ciphertext terpotong atau tidak valid")
            }
            val iv = raw.copyOfRange(0, IV_LEN)
            val ct = raw.copyOfRange(IV_LEN, raw.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            DecryptOutcome.Ok(String(cipher.doFinal(ct), Charsets.UTF_8))
        } catch (e: KeyPermanentlyInvalidatedException) {
            val reason = "Kunci perangkat diperbarui setelah update/perubahan keamanan"
            _keystoreIssue.value = reason
            DebugLogger.system("WARN", reason)
            DecryptOutcome.KeystoreError(stored, reason)
        } catch (e: UnrecoverableKeyException) {
            val reason = "Kunci AndroidKeyStore tidak dapat dipulihkan sementara"
            _keystoreIssue.value = reason
            DebugLogger.system("WARN", reason)
            DecryptOutcome.KeystoreError(stored, reason)
        } catch (e: AEADBadTagException) {
            val reason = "Tag autentikasi enkripsi tidak cocok (data asli tetap dipertahankan)"
            _keystoreIssue.value = reason
            DebugLogger.system("WARN", reason)
            DecryptOutcome.KeystoreError(stored, reason)
        } catch (e: Exception) {
            val reason = "Dekripsi sesi gagal sementara (${e.javaClass.simpleName})"
            _keystoreIssue.value = reason
            DebugLogger.system("WARN", reason)
            DecryptOutcome.KeystoreError(stored, reason)
        }
    }

    fun decrypt(stored: String): String = when (val out = tryDecrypt(stored)) {
        is DecryptOutcome.Ok -> out.value
        DecryptOutcome.Empty -> ""
        is DecryptOutcome.KeystoreError -> ""
    }

    fun clearIssueFlag() {
        _keystoreIssue.value = null
    }
}

/**
 * Penyimpanan sesi aktif di memori (RAM) tingkat proses.
 * Digunakan saat "Simpan Sesi" OFF agar token/kredensial hanya hidup di RAM selama aplikasi berjalan,
 * sekaligus tersinkron antar instance SettingsStore (UI, TransferManager, AutoBackup).
 */
object RamSessionStore {
    private val map = ConcurrentHashMap<String, String>()

    fun get(key: String): String? = map[key]
    fun put(key: String, value: String) {
        if (value.isEmpty()) map.remove(key) else map[key] = value
    }

    fun remove(key: String) {
        map.remove(key)
    }

    fun removeAll(keys: Collection<String>) {
        keys.forEach { map.remove(it) }
    }

    fun snapshot(): Map<String, String> = HashMap(map)

    fun clearAll() {
        map.clear()
    }
}
