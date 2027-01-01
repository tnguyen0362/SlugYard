package com.sluggyard.tv.core.sync.auth

import com.sluggyard.tv.core.sync.adapter.ProviderCredentialSyncAdapter
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class CredentialVaultTest {
    private fun key(password: String, user: String = "user-1") = CredentialVault.deriveKey(password, user, iterations = 50)

    @Test
    fun `signing in on another TV opens the saved key`() {
        val saved = CredentialVault.encrypt(key("password"), "torbox", "tb-secret")
        assertFalse("tb-secret" in saved)
        assertEquals("tb-secret", CredentialVault.decrypt(key("password"), "torbox", saved))
    }

    @Test
    fun `nothing else opens it`() {
        val saved = CredentialVault.encrypt(key("password"), "torbox", "tb-secret")
        assertNull(CredentialVault.decrypt(key("other"), "torbox", saved))
        assertNull(CredentialVault.decrypt(key("password", "user-2"), "torbox", saved))
        assertNull(CredentialVault.decrypt(key("password"), "premiumize", saved))
        assertNull(CredentialVault.decrypt(key("password"), "torbox", "v1:AAAA:BBBB"))
        assertNotEquals(CredentialVault.fingerprint(key("password")), CredentialVault.fingerprint(key("other")))
    }

    @Test
    fun `derivation matches the platform implementation`() {
        val salt = "slugyard-credential-vault:user-1".encodeToByteArray()
        val spec = javax.crypto.spec.PBEKeySpec("password".toCharArray(), salt, 50, 256)
        val expected = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        assertContentEquals(expected, key("password"))
    }

    @Test
    fun `records are saved for the account, as the server requires`() {
        val adapter = ProviderCredentialSyncAdapter()
        val record = adapter.fromPlaintext(key("password"), "torbox", "tb-secret", 5L)
        assertNull(record.profileId)
        assertEquals("tb-secret", adapter.toPlaintext(key("password"), record))
    }
}
