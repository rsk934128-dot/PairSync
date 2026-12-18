package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class SyncRequestType(val label: String, val defaultTitle: String, val defaultPayload: String) {
    PERMISSION(
        label = "Permission",
        defaultTitle = "Approve Session Access",
        defaultPayload = "Allow paired device to sync session permissions"
    ),
    DATA_SYNC(
        label = "Data Sync",
        defaultTitle = "Instant Clipboard Sync",
        defaultPayload = "SYNC_TOKEN: verified-handover-payload"
    ),
    ACTION_TRIGGER(
        label = "Action",
        defaultTitle = "Confirm Remote Trigger",
        defaultPayload = "Execute paired workspace action immediately"
    );

    companion object {
        fun safeValueOf(raw: String?): SyncRequestType =
            entries.firstOrNull { it.name == raw } ?: PERMISSION
    }
}

@Keep
@IgnoreExtraProperties
data class PairingSession(
    @DocumentId val id: String = "",
    val syncCode: String = "",
    val hostUid: String = "",
    val hostDeviceId: String = "",
    val hostDeviceName: String = "",
    val peerDeviceId: String? = null,
    val peerDeviceName: String? = null,
    val memberUids: List<String> = emptyList(),
    val status: String = "waiting",
    val expiresAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SyncRequest(
    @DocumentId val id: String = "",
    val sessionId: String = "",
    val senderUid: String = "",
    val senderDeviceId: String = "",
    val senderDeviceName: String = "",
    val memberUids: List<String> = emptyList(),
    val requestType: String = SyncRequestType.PERMISSION.name,
    val title: String = "",
    val payload: String = "",
    val status: String = "pending",
    val respondedByDeviceId: String? = null,
    val responseNote: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DeviceNode(
    @DocumentId val id: String = "",
    val deviceId: String = "",
    val deviceName: String = "",
    val lastPairedCode: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class DeviceIdentity(
    val deviceId: String = "",
    val deviceName: String = "Android Terminal"
) {
    val shortTag: String
        get() = deviceId.take(8).uppercase()
}
