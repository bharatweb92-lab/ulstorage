package com.teledrive.my.data

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Chunked AES-256-GCM file encryption/decryption (V2 feature).
 * Streams files in 1 MB chunks so large videos/ZIPs encrypt without running out of memory.
 *
 * File format:
 *   [4 bytes magic "MTD1"] [16 bytes PBKDF2 salt]
 *   Repeated chunks: [4 bytes chunk cipher len] [12 bytes IV] [ciphertext + 16-byte GCM tag]
 */
object CryptoHelper {

    private val MAGIC = byteArrayOf('M'.code.toByte(), 'T'.code.toByte(), 'D'.code.toByte(), '1'.code.toByte())
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val TAG_BITS = 128
    private const val KEY_BITS = 256
    private const val PBKDF2_ITERATIONS = 100_000
    private const val CHUNK_SIZE = 1024 * 1024 // 1 MB

    private fun deriveKey(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val keyBytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(keyBytes, "AES")
    }

    fun encryptFile(inputFile: File, outputFile: File, password: String) {
        val random = SecureRandom()
        val salt = ByteArray(SALT_LEN).also { random.nextBytes(it) }
        val key = deriveKey(password, salt)
        val buffer = ByteArray(CHUNK_SIZE)

        FileInputStream(inputFile).use { fis ->
            DataOutputStream(FileOutputStream(outputFile).buffered()).use { dos ->
                dos.write(MAGIC)
                dos.write(salt)
                while (true) {
                    val read = fis.read(buffer)
                    if (read <= 0) break
                    val iv = ByteArray(IV_LEN).also { random.nextBytes(it) }
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
                    val encrypted = cipher.doFinal(buffer, 0, read)
                    dos.writeInt(encrypted.size)
                    dos.write(iv)
                    dos.write(encrypted)
                }
                dos.flush()
            }
        }
    }

    fun decryptFile(inputFile: File, outputFile: File, password: String) {
        DataInputStream(FileInputStream(inputFile).buffered()).use { dis ->
            val magic = ByteArray(MAGIC.size)
            dis.readFully(magic)
            if (!magic.contentEquals(MAGIC)) {
                throw IllegalArgumentException("File is not a valid MyTeleDrive encrypted file")
            }
            val salt = ByteArray(SALT_LEN)
            dis.readFully(salt)
            val key = deriveKey(password, salt)

            FileOutputStream(outputFile).buffered().use { fos ->
                while (dis.available() > 0) {
                    val len = try {
                        dis.readInt()
                    } catch (_: Exception) {
                        break
                    }
                    require(len in 1..(CHUNK_SIZE + 1024)) { "Corrupted encrypted chunk length" }
                    val iv = ByteArray(IV_LEN)
                    dis.readFully(iv)
                    val cipherBytes = ByteArray(len)
                    dis.readFully(cipherBytes)

                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
                    val plain = cipher.doFinal(cipherBytes)
                    fos.write(plain)
                }
                fos.flush()
            }
        }
    }

    fun isEncryptedFileName(fileName: String): Boolean = fileName.endsWith(".enc", ignoreCase = true)
}
