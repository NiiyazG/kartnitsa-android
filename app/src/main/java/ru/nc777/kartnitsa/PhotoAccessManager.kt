package ru.nc777.kartnitsa

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import ru.nc777.kartnitsa.data.CardEntity
import ru.nc777.kartnitsa.domain.PhotoCleanupPolicy

class PhotoAccessManager(private val context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private var activeDraftUris = emptySet<String>()
    private var activePendingUris = emptySet<String>()

    // --- Durable draft journal (TTL only for process-death recovery) ---
    @Synchronized
    fun updateDraft(uris: Set<String>): Boolean = storeTimed(DRAFT_URIS, DRAFT_UPDATED_AT, uris).also {
        if (it) activeDraftUris = uris
    }

    @Synchronized fun clearDraft() {
        activeDraftUris = emptySet()
        preferences.edit().remove(DRAFT_URIS).remove(DRAFT_UPDATED_AT).commit()
    }

    // --- Durable pending camera capture journal (TTL only for process-death recovery) ---
    @Synchronized fun addPendingCapture(uri: String): Boolean {
        val updated = stringSet(PENDING_URIS) + uri
        return storeTimed(PENDING_URIS, PENDING_UPDATED_AT, updated).also {
            if (it) activePendingUris = updated
        }
    }

    @Synchronized fun removePendingCapture(uri: String?) {
        if (uri == null) return
        val updated = stringSet(PENDING_URIS) - uri
        if (storeTimed(PENDING_URIS, PENDING_UPDATED_AT, updated)) activePendingUris = updated
    }

    // --- Undo retention: per-URI refcount, finalized by the actual Snackbar result. ---
    // The durable journal + single stamp act only as a process-death backstop; in the
    // live path the ViewModel drives releaseUndo/finalizeDelete from the Snackbar result.
    @Synchronized fun retainForUndo(card: CardEntity): Boolean {
        val counts = PhotoCleanupPolicy.retainUris(readRefCounts(), card.photoUris())
        return preferences.edit()
            .putString(UNDO_REFS, json.encodeToString(counts))
            .putLong(UNDO_STAMP, System.currentTimeMillis())
            .commit()
    }

    @Synchronized fun releaseUndo(card: CardEntity): Boolean {
        val counts = PhotoCleanupPolicy.releaseUris(readRefCounts(), card.photoUris())
        return preferences.edit().putString(UNDO_REFS, json.encodeToString(counts)).commit()
    }

    // --- Persistable SAF grants ---
    // A durable pending entry is written BEFORE takePersistableUriPermission so a grant
    // acquired right before process death is finalized (adopted) by the next reconcile.
    @Synchronized fun recordPendingGrant(uri: String): Boolean =
        preferences.edit().putStringSet(PENDING_GRANTS, stringSet(PENDING_GRANTS) + uri).commit()

    @Synchronized fun confirmGrant(uri: String): Boolean =
        preferences.edit()
            .putStringSet(MANAGED_GRANTS, stringSet(MANAGED_GRANTS) + uri)
            .putStringSet(PENDING_GRANTS, stringSet(PENDING_GRANTS) - uri)
            .commit()

    @Synchronized fun cancelPendingGrant(uri: String) {
        preferences.edit().putStringSet(PENDING_GRANTS, stringSet(PENDING_GRANTS) - uri).commit()
    }

    fun hasPersistedReadGrant(uri: String): Boolean = uri in persistedReadUris()

    @Synchronized fun reconcile(cards: List<CardEntity>, additionallyRetained: Set<String> = emptySet()) {
        val referenced = cards.flatMapTo(mutableSetOf()) { it.photoUris() }
        referenced += activeJournalUris()
        referenced += activeDraftUris
        referenced += activePendingUris
        referenced += additionallyRetained

        val authority = "${context.packageName}.fileprovider"
        PhotoCleanupPolicy.unusedOwnedFiles(PhotoStorage.existingNames(context), referenced, authority)
            .forEach { PhotoStorage.deleteName(context, it) }

        val resolver = context.contentResolver
        val persisted = persistedReadUris()

        // One-time migration: adopt only grants provably owned by the photo workflow
        // (referenced by a card or a durable journal) — never the whole app's grants.
        var managed = if (preferences.getBoolean(GRANTS_INITIALIZED, false)) {
            stringSet(MANAGED_GRANTS)
        } else {
            val adopted = stringSet(MANAGED_GRANTS) + PhotoCleanupPolicy.adoptablePersistedGrants(persisted, referenced)
            preferences.edit().putStringSet(MANAGED_GRANTS, adopted).putBoolean(GRANTS_INITIALIZED, true).commit()
            adopted
        }

        // Finalize any grant whose confirm was lost to process death (pending entry now persisted).
        val pending = stringSet(PENDING_GRANTS)
        val newlyConfirmed = pending intersect persisted
        if (pending.isNotEmpty()) {
            managed = managed + newlyConfirmed
            preferences.edit().putStringSet(MANAGED_GRANTS, managed).putStringSet(PENDING_GRANTS, emptySet()).commit()
        }

        var remaining = managed
        PhotoCleanupPolicy.unusedPersistedGrants(persisted intersect managed, referenced + newlyConfirmed).forEach { value ->
            if (runCatching {
                resolver.releasePersistableUriPermission(Uri.parse(value), Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }.isSuccess) remaining -= value
        }
        if (remaining != managed) preferences.edit().putStringSet(MANAGED_GRANTS, remaining).commit()
    }

    private fun activeJournalUris(): Set<String> {
        val now = System.currentTimeMillis()
        val draft = timedUris(DRAFT_URIS, DRAFT_UPDATED_AT, now, DRAFT_RETENTION_MS)
        val pending = timedUris(PENDING_URIS, PENDING_UPDATED_AT, now, PENDING_RETENTION_MS)
        val undo = if (now - preferences.getLong(UNDO_STAMP, 0L) > UNDO_MAX_RETENTION_MS) {
            preferences.edit().remove(UNDO_REFS).remove(UNDO_STAMP).commit()
            emptySet()
        } else {
            readRefCounts().keys
        }
        return draft + pending + undo
    }

    private fun timedUris(key: String, timeKey: String, now: Long, retention: Long): Set<String> {
        val values = stringSet(key)
        if (values.isEmpty()) return emptySet()
        if (now - preferences.getLong(timeKey, 0L) <= retention) return values
        preferences.edit().remove(key).remove(timeKey).commit()
        return emptySet()
    }

    private fun storeTimed(key: String, timeKey: String, values: Set<String>): Boolean {
        val now = System.currentTimeMillis()
        if (stringSet(key) == values && now - preferences.getLong(timeKey, 0L) < JOURNAL_TOUCH_INTERVAL_MS) return true
        val editor = preferences.edit()
        if (values.isEmpty()) editor.remove(key).remove(timeKey)
        else editor.putStringSet(key, values).putLong(timeKey, now)
        return editor.commit()
    }

    private fun readRefCounts(): Map<String, Int> =
        preferences.getString(UNDO_REFS, null)
            ?.let { runCatching { json.decodeFromString<Map<String, Int>>(it) }.getOrNull() }
            ?: emptyMap()

    private fun stringSet(key: String): Set<String> = preferences.getStringSet(key, emptySet()).orEmpty().toSet()

    private fun persistedReadUris(): Set<String> = context.contentResolver.persistedUriPermissions
        .filter { it.isReadPermission }
        .mapTo(mutableSetOf()) { it.uri.toString() }

    private fun CardEntity.photoUris(): Set<String> = setOfNotNull(frontPhotoUri, backPhotoUri)

    companion object {
        const val RECONCILIATION_INTERVAL_MS = 15 * 60 * 1000L
        private const val UNDO_MAX_RETENTION_MS = 5 * 60 * 1000L
        private const val DRAFT_RETENTION_MS = 24 * 60 * 60 * 1000L
        private const val PENDING_RETENTION_MS = 60 * 60 * 1000L
        private const val JOURNAL_TOUCH_INTERVAL_MS = 5 * 60 * 1000L
        private const val PREFERENCES = "photo_access"
        private const val DRAFT_URIS = "draft_uris"
        private const val DRAFT_UPDATED_AT = "draft_updated_at"
        private const val PENDING_URIS = "pending_uris"
        private const val PENDING_UPDATED_AT = "pending_updated_at"
        private const val UNDO_REFS = "undo_refs"
        private const val UNDO_STAMP = "undo_stamp"
        private const val MANAGED_GRANTS = "managed_grants"
        private const val PENDING_GRANTS = "pending_grants"
        private const val GRANTS_INITIALIZED = "grants_initialized"
    }
}
