package com.sendify.model

import kotlinx.serialization.Serializable

@Serializable
enum class DevicePlatform {
    ANDROID,
    WINDOWS,
    MACOS,
    LINUX,
    UNKNOWN
}

@Serializable
data class PeerDevice(
    val id: String,
    val alias: String,
    val platform: DevicePlatform,
    val ip: String,
    val port: Int,
    val lastSeenMs: Long = 0L,
    val isTrusted: Boolean = false
)

@Serializable
enum class TransferKind {
    FILE,
    TEXT
}

@Serializable
data class FileManifestItem(
    val id: String,
    val name: String,
    val relativePath: String,
    val sizeBytes: Long,
    val kind: TransferKind = TransferKind.FILE,
    val mimeType: String = "application/octet-stream"
)

data class OutgoingPayload(
    val id: String,
    val name: String,
    val relativePath: String,
    val sizeBytes: Long,
    val kind: TransferKind,
    val mimeType: String = "application/octet-stream",
    val sourceRef: String? = null,
    val textContent: String? = null
) {
    fun toManifestItem() = FileManifestItem(
        id = id,
        name = name,
        relativePath = relativePath,
        sizeBytes = sizeBytes,
        kind = kind,
        mimeType = mimeType
    )
}

@Serializable
data class DiscoveryPacket(
    val app: String = "Sendify",
    val version: Int = 1,
    val id: String,
    val alias: String,
    val platform: DevicePlatform,
    val port: Int,
    val announce: Boolean = true
)

@Serializable
data class PrepareRequest(
    val sessionId: String,
    val senderId: String,
    val senderAlias: String,
    val senderPlatform: DevicePlatform,
    val files: List<FileManifestItem>,
    val textPreview: String? = null,
    val pin: String? = null
)

@Serializable
data class PrepareResponse(
    val accepted: Boolean,
    val autoAccepted: Boolean = false,
    val pinRequired: Boolean = false,
    val reason: String? = null
)

@Serializable
data class DeviceInfoResponse(
    val id: String,
    val alias: String,
    val platform: DevicePlatform,
    val port: Int
)

enum class PortalDirection {
    SENDING,
    RECEIVING
}

enum class PortalPhase {
    OPENING,
    TRANSFERRING,
    COMPLETED,
    FAILED,
    CANCELLED
}

@Serializable
enum class AccentTheme(val label: String) {
    AMBER("Ambre"),
    SAPPHIRE("Saphir"),
    EMERALD("Émeraude"),
    AMETHYST("Améthyste")
}

data class RecentReceivedNotice(
    val id: String,
    val title: String,
    val kind: TransferKind,
    val savedPath: String? = null,
    val textContent: String? = null
)

data class ActivePortalTransfer(
    val sessionId: String,
    val direction: PortalDirection,
    val peerAlias: String,
    val peerPlatform: DevicePlatform,
    val items: List<FileManifestItem>,
    val currentItemIndex: Int = 0,
    val currentItemName: String = "",
    val currentItemKind: TransferKind = TransferKind.FILE,
    val previewText: String? = null,
    val receivedText: String? = null,
    val receivedPath: String? = null,
    val bytesTransferred: Long = 0L,
    val totalBytes: Long = 1L,
    val speedBytesPerSec: Long = 0L,
    val phase: PortalPhase = PortalPhase.OPENING,
    val errorMessage: String? = null,
    val isDemo: Boolean = false
) {
    val progress: Float
        get() = if (totalBytes <= 0L) 1f else (bytesTransferred.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
}

data class IncomingTransferRequest(
    val sessionId: String,
    val senderId: String,
    val senderAlias: String,
    val senderPlatform: DevicePlatform,
    val senderIp: String,
    val files: List<FileManifestItem>,
    val totalBytes: Long,
    val textPreview: String? = null
)

data class PendingPinChallenge(
    val peer: PeerDevice,
    val payloads: List<OutgoingPayload>,
    val clearStagedOnSuccess: Boolean,
    val errorMessage: String? = null
)

@Serializable
data class ReceivedHistoryItem(
    val id: String,
    val title: String,
    val savedPath: String? = null,
    val sizeBytes: Long,
    val kind: TransferKind,
    val textContent: String? = null,
    val peerAlias: String,
    val direction: String, // "SENT" or "RECEIVED"
    val timestampMs: Long
)

@Serializable
data class AppSettings(
    val deviceId: String,
    val deviceAlias: String,
    val trustedDeviceIds: Set<String> = emptySet(),
    val darkTheme: Boolean = true,
    val accentTheme: AccentTheme = AccentTheme.AMBER,
    val downloadDir: String = "",
    val port: Int = 53318,
    val requirePin: Boolean = false,
    val pinCode: String = "1234"
)

object FunNicknames {
    private val names = listOf(
        "Petit Scarabée",
        "Lama Cosmique",
        "Renard Agile",
        "Tortue Turbo",
        "Hibou Nocturne",
        "Loutre Rapide",
        "Colibri Doré",
        "Lynx Silencieux",
        "Caméléon Zen",
        "Panda Express",
        "Pingouin Malin",
        "Faucon Solaire",
        "Koala Futé",
        "Dauphin Astral",
        "Écureuil Supersonique",
        "Castor Ingénieux",
        "Poulpe Quantique",
        "Hérisson Éclair",
        "Toucan Curieux",
        "Alpaga Royal"
    )

    fun random(excluding: String? = null): String {
        val pool = if (excluding != null) names.filterNot { it.equals(excluding, ignoreCase = true) } else names
        return pool.random()
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes o"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "${formatDecimal(kb)} Ko"
    val mb = kb / 1024.0
    if (mb < 1024.0) return "${formatDecimal(mb)} Mo"
    val gb = mb / 1024.0
    return "${formatDecimal(gb)} Go"
}

fun formatSpeed(bytesPerSec: Long): String {
    if (bytesPerSec <= 0L) return "0 Mo/s"
    if (bytesPerSec < 1024L * 1024L) {
        return "${formatDecimal(bytesPerSec / 1024.0)} Ko/s"
    }
    return "${formatDecimal(bytesPerSec / (1024.0 * 1024.0))} Mo/s"
}

private fun formatDecimal(value: Double): String {
    val rounded = (value * 10.0).toLong() / 10.0
    return if (rounded % 1.0 == 0.0) "${rounded.toLong()}" else "$rounded"
}
