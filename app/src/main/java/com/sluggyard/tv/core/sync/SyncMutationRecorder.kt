package com.sluggyard.tv.core.sync

import com.sluggyard.tv.core.sync.auth.SupabaseSessionState
import com.sluggyard.tv.core.sync.auth.SupabaseSessionStore
import com.sluggyard.tv.core.sync.auth.SyncFailureKind
import com.sluggyard.tv.core.sync.auth.SyncResult
import com.sluggyard.tv.core.sync.model.SyncDomain
import com.sluggyard.tv.core.sync.model.SyncMutationEnvelope
import com.sluggyard.tv.core.sync.model.SyncOperation
import com.sluggyard.tv.core.sync.remote.SyncMutation

/** Account-binds local mutations before they enter the durable outbox. */
class SyncMutationRecorder(
    private val sessions: SupabaseSessionStore,
    private val local: LocalSyncStore,
) {
    /** Key for locking service credentials; null when signed out or not signed in since an update. */
    suspend fun vaultKey(): ByteArray? =
        (sessions.read() as? SupabaseSessionState.Active)?.session?.let { sessions.readVaultKey(it.userId) }

    suspend fun record(mutation: SyncMutation): SyncResult<Unit> {
        val session = (sessions.read() as? SupabaseSessionState.Active)?.session
            ?: return SyncResult.Failure(SyncFailureKind.Unauthorized)
        (local as? AccountBoundLocalSyncStore)?.bindOwner(session.userId)
        local.record(mutation)
        return SyncResult.Success(Unit)
    }

    suspend fun recordDelete(
        domain: SyncDomain,
        profileId: Int?,
        recordKey: String,
        changedAtEpochMs: Long,
    ): SyncResult<Unit> {
        val session = (sessions.read() as? SupabaseSessionState.Active)?.session
            ?: return SyncResult.Failure(SyncFailureKind.Unauthorized)
        (local as? AccountBoundLocalSyncStore)?.bindOwner(session.userId)
        local.record(
            SyncMutation.Delete(
                SyncMutationEnvelope.create(
                    ownerUserId = session.userId,
                    domain = domain,
                    profileId = profileId,
                    recordKey = recordKey,
                    operation = SyncOperation.DELETE,
                    clientChangedAtEpochMs = changedAtEpochMs,
                    payloadJson = null,
                ),
            ),
        )
        return SyncResult.Success(Unit)
    }
}
