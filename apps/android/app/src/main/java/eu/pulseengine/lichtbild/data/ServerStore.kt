package eu.pulseengine.lichtbild.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/**
 * A server this phone signed in to. The token is encrypted with a key that
 * never leaves the Android Keystore, so a copy of the app's files is no key
 * to the photos.
 */
@Serializable
data class SavedServer(
    val url: String,
    val name: String,
    val user: String = "",
    /** Base64 of IV + ciphertext; empty when signed out. */
    val sealedToken: String = "",
    val expires: Long = 0,
)

/** Seals tokens with an AES-GCM key kept in the Android Keystore. */
object TokenCipher {
    private const val ALIAS = "lichtbild-token"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    fun seal(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val out = c.iv + c.doFinal(plain.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    fun open(sealed: String): String? = runCatching {
        val raw = Base64.decode(sealed, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
        String(c.doFinal(raw, 12, raw.size - 12))
    }.getOrNull()
}

private val Context.store by preferencesDataStore("servers")

/** The servers signed in to, and which one is open. */
class ServerStore(private val context: Context) {
    private val serversKey = stringPreferencesKey("servers")
    private val currentKey = stringPreferencesKey("current")
    private val listSer = ListSerializer(SavedServer.serializer())

    val servers: Flow<List<SavedServer>> = context.store.data.map { p ->
        p[serversKey]?.let { runCatching { ApiJson.decodeFromString(listSer, it) }.getOrNull() } ?: emptyList()
    }

    val current: Flow<String?> = context.store.data.map { it[currentKey] }

    suspend fun put(s: SavedServer, open: Boolean) {
        context.store.edit { p ->
            val list = p[serversKey]?.let { runCatching { ApiJson.decodeFromString(listSer, it) }.getOrNull() }
                ?: emptyList()
            val next = listOf(s) + list.filter { it.url != s.url }
            p[serversKey] = ApiJson.encodeToString(listSer, next)
            if (open) p[currentKey] = s.url
        }
    }

    suspend fun open(url: String?) {
        context.store.edit { p -> if (url == null) p.remove(currentKey) else p[currentKey] = url }
    }

    /** Forget the token (signed out), keep the server in the list. */
    suspend fun signOut(url: String) {
        (context.applicationContext as? eu.pulseengine.lichtbild.LichtbildApp)?.forgetPictures()
        val list = servers.first()
        list.find { it.url == url }?.let { put(it.copy(sealedToken = "", expires = 0), open = false) }
        open(null)
    }

    suspend fun remove(url: String) {
        (context.applicationContext as? eu.pulseengine.lichtbild.LichtbildApp)?.forgetPictures()
        context.store.edit { p ->
            val list = p[serversKey]?.let { runCatching { ApiJson.decodeFromString(listSer, it) }.getOrNull() }
                ?: emptyList()
            p[serversKey] = ApiJson.encodeToString(listSer, list.filter { it.url != url })
            if (p[currentKey] == url) p.remove(currentKey)
        }
    }
}
