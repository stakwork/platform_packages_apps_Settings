package com.android.settings.system.stadeumvoice

import android.content.Context
import android.net.Uri
import android.util.Log
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Reads StadeumVoice's append-only, SHA-256 hash-chained local audit log via its read-only
 * `ContentProvider` (`content://com.stadeum.voice.audit`) with zero compile-time dependency
 * on `StadeumVoice`, and independently verifies the SHA-256 chain.
 */
object StadeumVoiceAuditReader {

    private const val TAG = "StadeumVoiceAuditReader"
    private const val AUTHORITY = "com.stadeum.voice.audit"
    private val ENTRIES_URI: Uri = Uri.parse("content://$AUTHORITY/entries")
    private val GENESIS_HASH: String = "0".repeat(64)

    data class AuditRecord(
        val sequence: Long,
        val timestampMs: Long,
        val actor: String,
        val actionId: String,
        val paramsJson: String,
        val safetyTier: String,
        val outcome: String,
        val detail: String,
        val prevHash: String,
        val entryHash: String,
    )

    sealed class IntegrityStatus {
        data class Valid(val entryCount: Int, val headHash: String) : IntegrityStatus()
        data class Tampered(val sequence: Long, val reason: String) : IntegrityStatus()
        object Unavailable : IntegrityStatus()
    }

    fun verify(context: Context): IntegrityStatus {
        return try {
            val bundle = context.contentResolver.call(ENTRIES_URI, "verify", null, null)
                ?: return IntegrityStatus.Unavailable
            if (bundle.getBoolean("valid", false)) {
                IntegrityStatus.Valid(
                    entryCount = bundle.getInt("entry_count", 0),
                    headHash = bundle.getString("head_hash", GENESIS_HASH),
                )
            } else {
                IntegrityStatus.Tampered(
                    sequence = bundle.getLong("tampered_sequence", -1L),
                    reason = bundle.getString("tampered_reason", "Hash mismatch"),
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to verify StadeumVoice audit log", e)
            IntegrityStatus.Unavailable
        }
    }

    fun query(context: Context, searchQuery: String = "", limit: Int = 500): List<AuditRecord> {
        val uri = ENTRIES_URI.buildUpon().apply {
            if (searchQuery.isNotBlank()) appendQueryParameter("q", searchQuery.trim())
            appendQueryParameter("limit", limit.toString())
        }.build()

        return try {
            val out = ArrayList<AuditRecord>()
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idxSeq = c.getColumnIndexOrThrow("sequence")
                val idxTs = c.getColumnIndexOrThrow("timestamp_ms")
                val idxActor = c.getColumnIndexOrThrow("actor")
                val idxAction = c.getColumnIndexOrThrow("action_id")
                val idxParams = c.getColumnIndexOrThrow("params_json")
                val idxTier = c.getColumnIndexOrThrow("safety_tier")
                val idxOutcome = c.getColumnIndexOrThrow("outcome")
                val idxDetail = c.getColumnIndexOrThrow("detail")
                val idxPrev = c.getColumnIndexOrThrow("prev_hash")
                val idxHash = c.getColumnIndexOrThrow("entry_hash")
                while (c.moveToNext()) {
                    out.add(
                        AuditRecord(
                            sequence = c.getLong(idxSeq),
                            timestampMs = c.getLong(idxTs),
                            actor = c.getString(idxActor).orEmpty(),
                            actionId = c.getString(idxAction).orEmpty(),
                            paramsJson = c.getString(idxParams).orEmpty(),
                            safetyTier = c.getString(idxTier).orEmpty(),
                            outcome = c.getString(idxOutcome).orEmpty(),
                            detail = c.getString(idxDetail).orEmpty(),
                            prevHash = c.getString(idxPrev).orEmpty(),
                            entryHash = c.getString(idxHash).orEmpty(),
                        )
                    )
                }
            }
            out
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query StadeumVoice audit log", e)
            emptyList()
        }
    }

    /**
     * Independently verifies SHA-256 chain links across a complete list of records (in any order).
     */
    fun verifyRecordsClientSide(records: List<AuditRecord>): IntegrityStatus {
        val ordered = records.sortedBy { it.sequence }
        var expectedSeq = 1L
        var expectedPrev = GENESIS_HASH
        for (r in ordered) {
            if (r.sequence != expectedSeq) {
                return IntegrityStatus.Tampered(r.sequence, "Expected sequence $expectedSeq, got ${r.sequence}")
            }
            if (r.prevHash != expectedPrev) {
                return IntegrityStatus.Tampered(r.sequence, "prevHash mismatch")
            }
            val recomputed = computeHash(r)
            if (r.entryHash != recomputed) {
                return IntegrityStatus.Tampered(r.sequence, "entryHash mismatch")
            }
            expectedSeq++
            expectedPrev = r.entryHash
        }
        return IntegrityStatus.Valid(ordered.size, expectedPrev)
    }

    private fun computeHash(r: AuditRecord): String {
        val payload = listOf(
            r.sequence.toString(),
            r.timestampMs.toString(),
            r.actor,
            r.actionId,
            r.paramsJson,
            r.safetyTier,
            r.outcome,
            r.detail,
            r.prevHash,
        ).joinToString(separator = "|")
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(payload.toByteArray(StandardCharsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format("%02x", b.toInt() and 0xff))
        }
        return sb.toString()
    }
}
