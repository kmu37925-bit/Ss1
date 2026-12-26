package com.dayflow.app.data

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Fixed v1 header: magic, 16 byte salt, 12 byte IV. Never accept file-selected KDF costs. */
internal object Vault {
    private val magic = "DFLOW001".toByteArray()
    private const val HEADER = 36
    private fun cipher(mode: Int, password: CharArray, header: ByteArray): Cipher {
        require(password.size in 8..256)
        val spec = PBEKeySpec(password, header.copyOfRange(8, 24), 600_000, 256)
        val bytes = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally { spec.clearPassword() }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(bytes, "AES"), GCMParameterSpec(128, header, 24, 12))
                updateAAD(header)
            }
        } finally { bytes.fill(0) }
    }

    fun seal(data: ByteArray, password: CharArray): ByteArray {
        require(data.size in 1..DataLimits.MAX_JSON_BYTES)
        val header = magic + ByteArray(28).also { SecureRandom().nextBytes(it) }
        return header + cipher(Cipher.ENCRYPT_MODE, password, header).doFinal(data)
    }

    fun open(data: ByteArray, password: CharArray): ByteArray {
        require(data.size in (HEADER + 17)..(HEADER + 16 + DataLimits.MAX_JSON_BYTES))
        require(data.copyOfRange(0, 8).contentEquals(magic))
        return cipher(Cipher.DECRYPT_MODE, password, data.copyOfRange(0, HEADER))
            .doFinal(data, HEADER, data.size - HEADER)
    }
}

