package com.rxdev.automate.blocker

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class BlockerQuestItem(
    val id: String,
    val title: String,
    val dueLabel: String = "",
    val dueEpochMs: Long = 0L,
    val importance: Int = 2,
    val locationLabel: String = "",
    val isActive: Boolean = false,
)

@Serializable
private data class QuestSnapshotPayload(
    val activeQuest: BlockerQuestItem? = null,
    val topQuests: List<BlockerQuestItem> = emptyList(),
)

data class BlockerQuestSnapshot(
    val available: Boolean = false,
    val installed: Boolean = false,
    val activeQuest: BlockerQuestItem? = null,
    val topQuests: List<BlockerQuestItem> = emptyList(),
    val statusMessage: String? = null,
)

object ClairvoyanceQuestBridge {
    const val MAX_DISPLAY_QUESTS = 8
    private const val TAG = "CvQuestBridge"
    const val CLAIRVOYANCE_PACKAGE = "com.rxdev.clairvoyance"
    private const val CLAIRVOYANCE_MAIN_ACTIVITY = "com.rxdev.clairvoyance.ClairvoyanceMainActivity"
    private const val AUTHORITY_URI = "content://com.rxdev.clairvoyance.context"
    private const val METHOD_GET_QUEST_SNAPSHOT = "get_quest_snapshot"
    private const val KEY_QUEST_SNAPSHOT_JSON = "quest_snapshot_json"
    private const val EXTRA_OPEN_QUEST_ID = "open_quest_id"

    private val json = Json { ignoreUnknownKeys = true }

    fun isInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(CLAIRVOYANCE_PACKAGE, 0)
        true
    }.getOrDefault(false)

    fun fetchSnapshot(context: Context): BlockerQuestSnapshot {
        if (!isInstalled(context)) {
            return BlockerQuestSnapshot(
                available = false,
                installed = false,
                statusMessage = "Install Clairvoyance to show your quests here.",
            )
        }
        return runCatching {
            val bundle = context.contentResolver.call(
                Uri.parse(AUTHORITY_URI),
                METHOD_GET_QUEST_SNAPSHOT,
                null,
                null,
            )
            val raw = bundle?.getString(KEY_QUEST_SNAPSHOT_JSON)
            if (raw.isNullOrBlank()) {
                BlockerQuestSnapshot(
                    available = false,
                    installed = true,
                    statusMessage = "Update Clairvoyance to v2.12.0+ to sync quests.",
                )
            } else {
                val dto = json.decodeFromString<QuestSnapshotPayload>(raw)
                val maxUpNext = if (dto.activeQuest != null) MAX_DISPLAY_QUESTS - 1 else MAX_DISPLAY_QUESTS
                BlockerQuestSnapshot(
                    available = true,
                    installed = true,
                    activeQuest = dto.activeQuest,
                    topQuests = dto.topQuests.take(maxUpNext),
                )
            }
        }.onFailure { err ->
            Log.w(TAG, "Unable to query Clairvoyance quest snapshot: ${err.message}")
        }.getOrElse {
            BlockerQuestSnapshot(
                available = false,
                installed = true,
                statusMessage = "Update Clairvoyance to v2.12.0+ to link quests.",
            )
        }
    }

    fun openQuestInClairvoyance(context: Context, questId: String?): Boolean {
        val explicit = Intent().apply {
            component = ComponentName(CLAIRVOYANCE_PACKAGE, CLAIRVOYANCE_MAIN_ACTIVITY)
            if (!questId.isNullOrBlank()) {
                putExtra(EXTRA_OPEN_QUEST_ID, questId)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val launched = runCatching {
            context.startActivity(explicit)
            true
        }.getOrDefault(false)
        if (launched) return true

        val fallback = context.packageManager.getLaunchIntentForPackage(CLAIRVOYANCE_PACKAGE)?.apply {
            if (!questId.isNullOrBlank()) {
                putExtra(EXTRA_OPEN_QUEST_ID, questId)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return false
        return runCatching {
            context.startActivity(fallback)
            true
        }.getOrDefault(false)
    }
}
