package dev.letsmoe.wayfare.app.storage

import android.content.Context
import android.util.Base64
import androidx.core.content.edit
import dev.letsmoe.wayfare.session.Settings
import dev.letsmoe.wayfare.storage.KeyCipher

/** [Settings] in SharedPreferences; the identity key is sealed by [cipher] first. */
class AndroidSettings(
    context: Context,
    private val cipher: KeyCipher,
) : Settings {
    private val preferences = context.getSharedPreferences("wayfare", Context.MODE_PRIVATE)

    override suspend fun identityKey(): ByteArray? =
        preferences.getString(IDENTITY, null)?.let { cipher.open(Base64.decode(it, Base64.NO_WRAP)) }

    override suspend fun saveIdentityKey(key: ByteArray) {
        preferences.edit { putString(IDENTITY, Base64.encodeToString(cipher.seal(key), Base64.NO_WRAP)) }
    }

    override suspend fun name(): String? = preferences.getString(NAME, null)

    override suspend fun saveName(name: String) {
        preferences.edit { putString(NAME, name) }
    }

    override suspend fun relays(): List<String>? = preferences.getString(RELAYS, null)?.split('\n')?.filter { it.isNotBlank() }

    override suspend fun saveRelays(relays: List<String>) {
        preferences.edit { putString(RELAYS, relays.joinToString("\n")) }
    }

    private companion object {
        const val IDENTITY = "identity"
        const val NAME = "name"
        const val RELAYS = "relays"
    }
}
