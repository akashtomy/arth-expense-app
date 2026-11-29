package com.arth.core.io

import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Passphrase-protected backup file: "ARTH1" | salt(16) | iv(12) | AES-256-GCM(ciphertext).
 * Key = PBKDF2-HMAC-SHA256(passphrase, salt, 210,000 rounds). Only the passphrase opens it.
 */
object BackupCrypto {
    private val MAGIC = "ARTH1".toByteArray()
    private const val ROUNDS = 210_000

    class WrongPassphrase : Exception("Wrong passphrase or damaged backup file")

    private fun key(pass: CharArray, salt: ByteArray): SecretKeySpec {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val bytes = f.generateSecret(PBEKeySpec(pass, salt, ROUNDS, 256)).encoded
        return SecretKeySpec(bytes, "AES")
    }

    fun encrypt(plain: String, pass: CharArray): ByteArray {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(pass, salt), GCMParameterSpec(128, iv))
        return MAGIC + salt + iv + c.doFinal(plain.toByteArray(Charsets.UTF_8))
    }

    fun decrypt(data: ByteArray, pass: CharArray): String {
        if (data.size < MAGIC.size + 28 || !data.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) throw WrongPassphrase()
        var o = MAGIC.size
        val salt = data.copyOfRange(o, o + 16); o += 16
        val iv = data.copyOfRange(o, o + 12); o += 12
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(pass, salt), GCMParameterSpec(128, iv))
        try {
            return String(c.doFinal(data, o, data.size - o), Charsets.UTF_8)
        } catch (e: AEADBadTagException) {
            throw WrongPassphrase()
        }
    }
}
