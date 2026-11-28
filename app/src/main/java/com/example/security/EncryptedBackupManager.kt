package com.example.security

import android.content.Context
import android.net.Uri
import com.example.data.db.DailyStatEntity
import com.example.data.db.LimitRuleEntity
import com.example.data.db.LockStateEntity
import com.example.data.db.UsageSessionEntity
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@JsonClass(generateAdapter = true)
data class ScrollGuardBackupPayload(
    val schemaVersion: Int = 1,
    val exportedAtEpochMs: Long,
    val sessions: List<UsageSessionEntity>,
    val dailyStats: List<DailyStatEntity>,
    val rules: List<LimitRuleEntity>,
    val lockStates: List<LockStateEntity>,
)

class EncryptedBackupManager(
    private val context: Context? = null,
) {
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val adapter = moshi.adapter(ScrollGuardBackupPayload::class.java)
    private val secureRandom = SecureRandom()

    fun encryptPayload(payload: ScrollGuardBackupPayload, passphrase: CharArray): ByteArray {
        require(passphrase.size >= MIN_PASSPHRASE_LENGTH) {
            "Passphrase must be at least $MIN_PASSPHRASE_LENGTH characters."
        }
        val jsonBytes = adapter.toJson(payload).toByteArray(Charsets.UTF_8)
        val compressed = ByteArrayOutputStream().use { bos ->
            GZIPOutputStream(bos).use { gzip -> gzip.write(jsonBytes) }
            bos.toByteArray()
        }

        val salt = ByteArray(SALT_LENGTH)
        val iv = ByteArray(IV_LENGTH)
        secureRandom.nextBytes(salt)
        secureRandom.nextBytes(iv)

        val keyBytes = deriveKey(passphrase, salt)
        return try {
            val header = buildHeader(salt, iv)
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, iv)
            )
            cipher.updateAAD(header)
            val encrypted = cipher.doFinal(compressed)

            ByteArrayOutputStream(header.size + encrypted.size).use { out ->
                out.write(header)
                out.write(encrypted)
                out.toByteArray()
            }
        } finally {
            keyBytes.fill(0)
        }
    }

    fun decryptPayload(archiveBytes: ByteArray, passphrase: CharArray): ScrollGuardBackupPayload {
        require(archiveBytes.size > HEADER_SIZE + GCM_TAG_BYTES) {
            "Invalid or truncated backup file."
        }
        require(archiveBytes.size <= MAX_ARCHIVE_BYTES) {
            "Backup file exceeds maximum permitted size."
        }

        val dis = DataInputStream(ByteArrayInputStream(archiveBytes))
        val magic = ByteArray(MAGIC_BYTES.size)
        dis.readFully(magic)
        require(magic.contentEquals(MAGIC_BYTES)) {
            "Unrecognized backup file format."
        }

        val version = dis.readInt()
        require(version == FORMAT_VERSION) {
            "Unsupported backup format version: $version"
        }

        val salt = ByteArray(SALT_LENGTH)
        val iv = ByteArray(IV_LENGTH)
        dis.readFully(salt)
        dis.readFully(iv)

        val ciphertext = ByteArray(archiveBytes.size - HEADER_SIZE)
        dis.readFully(ciphertext)

        val header = archiveBytes.copyOfRange(0, HEADER_SIZE)
        val keyBytes = deriveKey(passphrase, salt)
        val compressed = try {
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, iv)
            )
            cipher.updateAAD(header)
            cipher.doFinal(ciphertext)
        } finally {
            keyBytes.fill(0)
        }

        val jsonBytes = decompressBounded(compressed, MAX_DECOMPRESSED_BYTES)
        val payload = adapter.fromJson(String(jsonBytes, Charsets.UTF_8))
            ?: throw IllegalArgumentException("Malformed backup payload.")
        require(payload.schemaVersion == 1) {
            "Unsupported payload schema version: ${payload.schemaVersion}"
        }
        return payload
    }

    fun exportToUri(
        uri: Uri,
        payload: ScrollGuardBackupPayload,
        passphrase: CharArray,
    ) {
        val resolver = requireNotNull(context?.contentResolver) { "Context required for URI export." }
        val encryptedBytes = encryptPayload(payload, passphrase)
        resolver.openOutputStream(uri, "wt")?.use { stream ->
            stream.write(encryptedBytes)
            stream.flush()
        } ?: throw IllegalStateException("Unable to open destination file stream.")
    }

    fun importFromUri(
        uri: Uri,
        passphrase: CharArray,
    ): ScrollGuardBackupPayload {
        val resolver = requireNotNull(context?.contentResolver) { "Context required for URI import." }
        val bytes = resolver.openInputStream(uri)?.use { input ->
            readBounded(input, MAX_ARCHIVE_BYTES)
        } ?: throw IllegalStateException("Unable to open backup file stream.")
        return decryptPayload(bytes, passphrase)
    }

    private fun buildHeader(salt: ByteArray, iv: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream(HEADER_SIZE)
        DataOutputStream(bos).use { dos ->
            dos.write(MAGIC_BYTES)
            dos.writeInt(FORMAT_VERSION)
            dos.write(salt)
            dos.write(iv)
        }
        return bos.toByteArray()
    }

    private fun deriveKey(passphrase: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(passphrase, salt, KDF_ITERATIONS, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun decompressBounded(compressed: ByteArray, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        GZIPInputStream(ByteArrayInputStream(compressed)).use { gzip ->
            while (true) {
                val read = gzip.read(buffer)
                if (read == -1) break
                total += read
                require(total <= maxBytes) {
                    "Decompressed backup exceeds safe size limit."
                }
                out.write(buffer, 0, read)
            }
        }
        return out.toByteArray()
    }

    private fun readBounded(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            total += read
            require(total <= maxBytes) {
                "Selected file exceeds maximum backup archive size."
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    companion object {
        const val MIN_PASSPHRASE_LENGTH = 8
        private val MAGIC_BYTES = byteArrayOf('S'.code.toByte(), 'G'.code.toByte(), 'R'.code.toByte(), 'D'.code.toByte(), '1'.code.toByte())
        private const val FORMAT_VERSION = 1
        private const val SALT_LENGTH = 16
        private const val IV_LENGTH = 12
        private const val HEADER_SIZE = 5 + 4 + SALT_LENGTH + IV_LENGTH
        private const val AES_GCM = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val GCM_TAG_BYTES = 16
        private const val KDF_ITERATIONS = 210_000
        private const val MAX_ARCHIVE_BYTES = 8 * 1024 * 1024
        private const val MAX_DECOMPRESSED_BYTES = 16 * 1024 * 1024
    }
}
