// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/storage/PasswordCipher.kt
package cz.radvansky.modbusstudio.storage

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val KEY_STORE = "AndroidKeyStore"
private const val KEY_NAME = "smtp-password"
private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val IV_BYTES = 12
private const val TAG_BITS = 128

/** The key never leaves Android Keystore, so a copied settings file is useless elsewhere. */
object PasswordCipher {
    fun encrypt(text: String): String = try {
        encrypt(text, savedKey() ?: newKey())
    } catch (_: GeneralSecurityException) {
        encrypt(text, newKey())
    } catch (_: ProviderException) {
        // A damaged key would fail forever, and it protects only the password being replaced now
        encrypt(text, newKey())
    }

    fun decrypt(text: String): String = decrypt(text, savedKey() ?: throw GeneralSecurityException("The key is missing"))

    private fun savedKey() = KeyStore.getInstance(KEY_STORE).apply { load(null) }.getKey(KEY_NAME, null) as SecretKey?

    /** Replaces the key of the same name. */
    private fun newKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEY_STORE).run {
        init(
            KeyGenParameterSpec.Builder(KEY_NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        generateKey()
    }
}

/** Base64 of the random IV chosen by the cipher followed by the encrypted text. */
internal fun encrypt(text: String, key: SecretKey): String {
    val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key) }
    return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()))
}

internal fun decrypt(text: String, key: SecretKey): String {
    val data = Base64.getDecoder().decode(text)
    val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, data, 0, IV_BYTES)) }
    return cipher.doFinal(data, IV_BYTES, data.size - IV_BYTES).decodeToString()
}
