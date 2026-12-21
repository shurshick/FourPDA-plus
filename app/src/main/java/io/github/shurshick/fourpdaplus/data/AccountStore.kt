package io.github.shurshick.fourpdaplus.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import okhttp3.Cookie
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class SavedAccount(val id: String, val name: String, val cookies: List<Cookie>)

internal class AccountStore(context: Context, alias: String = "fourpda.forum.session") {
    private val secret = PrivateText(context, alias)

    fun read(): SavedAccount? {
        val value = secret.read() ?: return null
        return try {
            val data = JSONObject(value)
            val list = data.getJSONArray("cookies")
            val cookies = (0 until list.length()).mapNotNull { index -> Cookie.parse(forumHome, list.getString(index)) }
            SavedAccount(data.getString("id"), data.getString("name"), cookies)
        } catch (_: JSONException) {
            null
        }
    }

    fun save(account: SavedAccount) {
        val data = JSONObject().put("id", account.id).put("name", account.name)
            .put("cookies", JSONArray(account.cookies.map(Cookie::toString)))
        secret.save(data.toString())
    }

    fun clear() = secret.clear()
}

internal class PrivateText(context: Context, private val alias: String) {
    private val file = AtomicFile(File(context.noBackupFilesDir, alias))

    fun read(): String? {
        return try {
            val bytes = file.readFully()
            if (bytes.size !in 29..65536) return null
            val key = keyStore().getKey(alias, null) as? SecretKey ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
            cipher.doFinal(bytes, 12, bytes.size - 12).toString(Charsets.UTF_8)
        } catch (_: IOException) {
            null
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    fun save(value: String) {
        val key = keyStore().getKey(alias, null) as? SecretKey ?: newKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val bytes = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val output = file.startWrite()
        try {
            output.write(bytes)
            file.finishWrite(output)
        } catch (e: IOException) {
            file.failWrite(output)
            throw e
        }
    }

    fun clear() {
        file.delete()
        keyStore().deleteEntry(alias)
    }

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun newKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
        init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        generateKey()
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
