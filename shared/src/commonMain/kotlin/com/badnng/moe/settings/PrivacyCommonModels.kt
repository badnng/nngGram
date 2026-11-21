package com.badnng.moe.settings

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf

@Immutable
data class PrivacyCommonToken(val generation: Long = 0, val owner: Long = 0)
enum class PrivacyCommonField { TOP_PEERS, ARCHIVE, ARCHIVE_CAPABILITY, ACCOUNT_TTL }
enum class PrivacyArchiveCapability { UNKNOWN, ALLOWED, DENIED }
@Immutable
data class PrivacyArchiveSettings(
    val archiveAndMuteNewChats: Boolean,
    val keepUnmutedChatsArchived: Boolean,
    val keepChatsFromFoldersArchived: Boolean,
)
@Immutable
data class PrivacyCommonData(
    val topPeersEnabled: Boolean? = null,
    val archive: PrivacyArchiveSettings? = null,
    val archiveCapability: PrivacyArchiveCapability = PrivacyArchiveCapability.UNKNOWN,
    val accountTtlDays: Int? = null,
)
data class PrivacyCommonRead(val data: PrivacyCommonData, val errors: Map<PrivacyCommonField, SettingsError> = emptyMap())
data class PrivacyCommonUpdate(val field: PrivacyCommonField, val booleanValue: Boolean?)
@Immutable
data class PrivacyCommonSnapshot(
    val token: PrivacyCommonToken = PrivacyCommonToken(), val opened: Boolean = false,
    val loading: Boolean = false, val busy: Boolean = false,
    val data: PrivacyCommonData = PrivacyCommonData(),
    val loaded: PersistentSet<PrivacyCommonField> = persistentSetOf(), val errors: PersistentMap<PrivacyCommonField, SettingsError> = persistentMapOf(),
    val refreshRequired: PersistentSet<PrivacyCommonField> = persistentSetOf(), val operation: PrivacyCommonField? = null,
    val acceptedRevision: Long = 0, val failedRevision: Long = 0,
) { override fun toString() = "PrivacyCommonSnapshot(opened=$opened, loading=$loading, busy=$busy)" }

data class PrivacyCommonActions(
    val open: (SettingsToken, () -> Boolean) -> Unit = { _, _ -> },
    val close: (PrivacyCommonToken) -> Unit = {},
    val refresh: (PrivacyCommonToken) -> Unit = {},
    val setTopPeers: (PrivacyCommonToken, Boolean, Boolean) -> Unit = { _, _, _ -> },
    val setArchive: (PrivacyCommonToken, PrivacyArchiveSettings, PrivacyArchiveSettings) -> Unit = { _, _, _ -> },
    val setAccountTtl: (PrivacyCommonToken, Int, Int) -> Unit = { _, _, _ -> },
)
