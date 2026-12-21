package com.dparadox.vaultx.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.io.InputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** AES-256-GCM with a non-exportable key in the Android Keystore. */
object Crypto {
    private const val ALIAS = "vaultx_master"
    private const val T = "AES/GCM/NoPadding"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build()
        )
        return g.generateKey()
    }

    fun encryptString(s: String): String {
        val c = Cipher.getInstance(T); c.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(c.iv + c.doFinal(s.toByteArray()), Base64.NO_WRAP)
    }

    fun decryptString(s: String): String {
        val b = Base64.decode(s, Base64.NO_WRAP)
        val c = Cipher.getInstance(T); c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b.copyOfRange(0, 12)))
        return String(c.doFinal(b, 12, b.size - 12))
    }

    fun encryptStream(input: InputStream, dst: File) {
        val c = Cipher.getInstance(T); c.init(Cipher.ENCRYPT_MODE, key())
        // Write to a temp file first so a failure never leaves a half-written vault file behind.
        val tmp = File(dst.parentFile, dst.name + ".vxtmp")
        try {
            tmp.outputStream().use { out ->
                out.write(c.iv)
                CipherOutputStream(out, c).use { input.copyTo(it) }
            }
            if (!tmp.renameTo(dst)) { tmp.copyTo(dst, overwrite = true); tmp.delete() }
        } catch (e: Exception) { tmp.delete(); throw e }
    }

    fun decryptFile(src: File, dst: File) {
        // Decrypt to a temp file and only move it into place after the GCM tag has verified,
        // so tampered data never leaves partial plaintext at the destination.
        val tmp = File(dst.parentFile, dst.name + ".vxtmp")
        try {
            src.inputStream().use { i ->
                val iv = ByteArray(12)
                var got = 0
                while (got < 12) { val n = i.read(iv, got, 12 - got); if (n < 0) break; got += n }
                require(got == 12) { "Corrupt vault file" }
                val c = Cipher.getInstance(T); c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
                CipherInputStream(i, c).use { cis -> tmp.outputStream().use { cis.copyTo(it) } }
            }
            if (!tmp.renameTo(dst)) { tmp.copyTo(dst, overwrite = true); tmp.delete() }
        } catch (e: Exception) { tmp.delete(); throw e }
    }
}
