package com.sendify.platform

import com.sendify.model.DevicePlatform
import com.sendify.model.OutgoingPayload

interface PlatformBridge {
    val platform: DevicePlatform
    fun defaultDeviceAlias(): String
    fun defaultDownloadDir(): String
    fun configDir(): String

    suspend fun pickFiles(): List<OutgoingPayload>
    suspend fun pickFolder(): List<OutgoingPayload>
    suspend fun pickDownloadDirectory(): String?

    fun readClipboardText(): String?
    fun writeClipboardText(text: String)

    fun openFileOrFolder(path: String)
    fun openUrl(url: String)
    fun triggerHaptic(strong: Boolean = false)

    fun openInputStream(sourceRef: String): Any?

    /**
     * Finalizes a received file (e.g. publishes to Android MediaStore Gallery / Downloads/Sendify).
     * Returns the final path or content:// URI that can be opened directly.
     */
    fun finalizeReceivedFile(
        tempOrSavedPath: String,
        relativePath: String,
        fileName: String,
        mimeType: String
    ): String = tempOrSavedPath
}
