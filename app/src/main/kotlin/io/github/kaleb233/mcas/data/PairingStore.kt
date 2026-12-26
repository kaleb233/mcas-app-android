package io.github.kaleb233.mcas.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.kaleb233.mcas.client.Paired
import io.github.kaleb233.mcas.client.ServerAddress
import io.github.kaleb233.mcas.client.TrustMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** What the app keeps of a pairing: where the server is, how its certificate is checked and the device token. */
@Serializable
data class StoredPairing(
    val baseUrl: String,
    val trust: TrustMode,
    val deviceId: String,
    val token: String,
    val deviceName: String,
    val serverVersion: String,
    val serverZone: String,
    val pairedAt: Long,
    /** The person wants the data on this phone, too (ADR 0022): as long as it is not there, it has to be loaded. */
    val sync: Boolean = false,
    /**
     * Paired by a phone that keeps its data to itself: nothing is joined, loaded or sent before the person starts it
     * ([Session.join]).
     */
    val waiting: Boolean = false,
    /** When the person joined the phone's own data with the server's (epoch ms). */
    val joinedAt: Long? = null,
) {
    val address: ServerAddress get() = ServerAddress.parse(baseUrl) ?: error("stored address unreadable")

    /** Since when changes could go to this server: what is older than that did not wait for it. */
    val since: Long get() = joinedAt ?: pairedAt

    companion object {
        fun of(paired: Paired, deviceName: String, pairedAt: Long, sync: Boolean = false) = StoredPairing(
            paired.address.baseUrl, paired.trust, paired.deviceId, paired.token, deviceName, paired.info.version, paired.info.timeZone, pairedAt, sync,
        )
    }
}

interface PairingStore {
    /** The pairing, or null when there is none or it cannot be read any more (then the app pairs again). */
    suspend fun load(): StoredPairing?

    suspend fun save(pairing: StoredPairing)

    suspend fun clear()
}

/** The key that protects the pairing; on the phone it lives in the Android Keystore and never leaves it. */
fun interface PairingKey {
    fun get(): SecretKey
}

/**
 * The pairing as one encrypted file in `noBackupFilesDir` (never in a backup or a device transfer): AES-GCM with the
 * server address as associated data, so the address cannot be swapped without the token becoming unreadable.
 * Layout: version, IV, address, ciphertext.
 */
class EncryptedPairingStore(private val file: File, private val key: PairingKey) : PairingStore {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun load(): StoredPairing? = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext null
        runCatching {
            DataInputStream(file.inputStream().buffered()).use { input ->
                check(input.readByte().toInt() == VERSION) { "unknown format" }
                val iv = ByteArray(input.readUnsignedShort()).also(input::readFully)
                val address = input.readUTF()
                val sealed = input.readBytes()
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key.get(), GCMParameterSpec(TAG_BITS, iv))
                cipher.updateAAD(address.toByteArray(Charsets.UTF_8))
                val pairing = json.decodeFromString(StoredPairing.serializer(), String(cipher.doFinal(sealed), Charsets.UTF_8))
                check(pairing.baseUrl == address) { "address does not match" }
                pairing
            }
        }.getOrElse {
            // A key lost with a restored phone or a damaged file: pairing again is the only way.
            file.delete()
            null
        }
    }

    override suspend fun save(pairing: StoredPairing) = withContext(Dispatchers.IO) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key.get())
        cipher.updateAAD(pairing.baseUrl.toByteArray(Charsets.UTF_8))
        val sealed = cipher.doFinal(json.encodeToString(StoredPairing.serializer(), pairing).toByteArray(Charsets.UTF_8))
        val bytes = ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).use { out ->
                out.writeByte(VERSION)
                out.writeShort(cipher.iv.size)
                out.write(cipher.iv)
                out.writeUTF(pairing.baseUrl)
                out.write(sealed)
            }
        }.toByteArray()
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeBytes(bytes)
        check(temp.renameTo(file)) { "cannot store the pairing" }
    }

    override suspend fun clear() {
        withContext(Dispatchers.IO) { file.delete() }
    }

    private companion object {
        const val VERSION = 1
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
    }
}

/** An AES key in the Android Keystore, created on first use. */
class KeystorePairingKey(private val alias: String = "mcas.pairing") : PairingKey {
    override fun get(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }
}
