package com.sluggyard.tv.ui.app.debrid

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.sluggyard.tv.core.debrid.DebridProviders
import com.sluggyard.tv.core.streamresolution.DebridService
import com.sluggyard.tv.core.sync.ProviderCredentialSyncBridge
import com.sluggyard.tv.core.sync.SyncMutationRecorder
import com.sluggyard.tv.core.sync.adapter.ProviderCredentialSyncAdapter
import com.sluggyard.tv.core.sync.auth.CredentialVault
import com.sluggyard.tv.core.sync.model.SyncDomain
import com.sluggyard.tv.core.sync.model.ProviderCredentialRecord
import com.sluggyard.tv.core.sync.remote.SyncMutation
import com.sluggyard.tv.data.local.DebridSettingsDataStore
import kotlinx.coroutines.flow.first

/**
 * Keeps the debrid keys on this TV and the locked copies in the account the same.
 *
 * One key per service for the whole account: it is saved from, and restored to, the profile in use.
 */
class DataStoreProviderCredentialSyncBridge(
    private val dataStore: DataStore<Preferences>,
    private val mutationRecorder: SyncMutationRecorder,
    private val debridSettings: DebridSettingsDataStore,
    private val activeProfileId: suspend () -> String,
    private val nowEpochMs: () -> Long = { System.currentTimeMillis() },
) : ProviderCredentialSyncBridge {
    private val adapter = ProviderCredentialSyncAdapter()

    override suspend fun snapshot(): List<ProviderCredentialRecord> {
        val vaultKey = mutationRecorder.vaultKey() ?: return emptyList()
        return DebridService.entries.mapNotNull { service ->
            val providerId = service.providerId() ?: return@mapNotNull null
            val plaintext = localPlaintext(service) ?: return@mapNotNull null
            adapter.fromPlaintext(vaultKey, providerId, plaintext, changedAt(service, vaultKey))
        }
    }

    override suspend fun apply(records: List<ProviderCredentialRecord>) {
        val vaultKey = mutationRecorder.vaultKey() ?: return
        records.sortedBy(ProviderCredentialRecord::changedAtEpochMs).forEach { record ->
            val service = serviceForProviderId(record.providerId) ?: return@forEach
            val plaintext = adapter.toPlaintext(vaultKey, record)?.trim()?.takeIf(String::isNotEmpty) ?: return@forEach
            val local = localPlaintext(service)
            if (local == plaintext) return@forEach
            if (local != null && record.changedAtEpochMs <= (dataStore.data.first()[changedKey(service)] ?: 0L)) {
                return@forEach
            }
            val profileId = activeProfileId()
            val encrypted = CredentialCipher.encrypt(plaintext)
            dataStore.edit { preferences ->
                preferences[credentialKey(profileId, service)] = encrypted
                preferences[changedKey(service)] = record.changedAtEpochMs
                preferences[vaultUsedKey(service)] = CredentialVault.fingerprint(vaultKey)
                val activeKey = stringPreferencesKey("app_debrid_active_v1_$profileId")
                if (preferences[activeKey].isNullOrBlank()) preferences[activeKey] = service.name
            }
            legacyDualWriteProfileId(profileId)?.let {
                debridSettings.setProviderApiKey(record.providerId, plaintext, profileId = it)
            }
        }
    }

    override suspend fun flushPending() {
        snapshot().forEach { record -> mutationRecorder.record(SyncMutation.ProviderCredential(record)) }
    }

    override suspend fun recordLocalConnect(profileId: String, service: DebridService, apiKey: String) {
        val providerId = service.providerId() ?: return
        val normalized = apiKey.trim()
        if (normalized.isBlank()) return
        // Skip legacy dual-write when profileId is not an Int — never fall back to active.
        legacyDualWriteProfileId(profileId)?.let {
            debridSettings.setProviderApiKey(providerId, normalized, profileId = it)
        }
        val now = nowEpochMs()
        dataStore.edit { it[changedKey(service)] = now }
        // Signed out: the key stays on this TV and is saved to the account after the next sign-in.
        val vaultKey = mutationRecorder.vaultKey() ?: return
        mutationRecorder.record(
            SyncMutation.ProviderCredential(adapter.fromPlaintext(vaultKey, providerId, normalized, now)),
        )
    }

    override suspend fun recordLocalDisconnect(service: DebridService) {
        val providerId = service.providerId() ?: return
        dataStore.edit { it.remove(changedKey(service)) }
        mutationRecorder.recordDelete(SyncDomain.PROVIDER_CREDENTIALS, null, providerId, nowEpochMs())
    }

    private suspend fun localPlaintext(service: DebridService): String? {
        val blob = dataStore.data.first()[credentialKey(activeProfileId(), service)] ?: return null
        return CredentialCipher.decrypt(blob)?.trim()?.takeIf(String::isNotEmpty)
    }

    /**
     * When this key was entered. Stable between syncs, so an old key on one TV never replaces a newer
     * one from another; renewed when the lock changes, so the account gets a copy it can open.
     */
    private suspend fun changedAt(service: DebridService, vaultKey: ByteArray): Long {
        val lock = CredentialVault.fingerprint(vaultKey)
        val stored = dataStore.data.first()
        stored[changedKey(service)]?.takeIf { stored[vaultUsedKey(service)] == lock }?.let { return it }
        val now = nowEpochMs()
        dataStore.edit { preferences ->
            preferences[changedKey(service)] = now
            preferences[vaultUsedKey(service)] = lock
        }
        return now
    }

    private fun credentialKey(profileId: String, service: DebridService) =
        stringPreferencesKey("app_debrid_v2_${profileId}_${service.name.lowercase()}")

    private fun changedKey(service: DebridService) = longPreferencesKey("app_debrid_changed_v1_${service.name.lowercase()}")

    private fun vaultUsedKey(service: DebridService) = stringPreferencesKey("app_debrid_lock_v1_${service.name.lowercase()}")
}

private fun DebridService.providerId(): String? = when (this) {
    DebridService.TORBOX -> DebridProviders.TORBOX_ID
    DebridService.PREMIUMIZE -> DebridProviders.PREMIUMIZE_ID
    DebridService.REAL_DEBRID -> DebridProviders.REAL_DEBRID_ID
}

private fun serviceForProviderId(providerId: String): DebridService? = when (providerId) {
    DebridProviders.TORBOX_ID -> DebridService.TORBOX
    DebridProviders.PREMIUMIZE_ID -> DebridService.PREMIUMIZE
    DebridProviders.REAL_DEBRID_ID -> DebridService.REAL_DEBRID
    else -> null
}

/**
 * Resolves the Int profile id for a legacy [DebridSettingsDataStore] dual-write.
 *
 * Returns null when the target cannot be mapped — callers must **not** fall back to the
 * active profile (that was the cross-profile leak).
 */
internal fun legacyDualWriteProfileId(targetProfileId: String?): Int? =
    targetProfileId?.toIntOrNull()
