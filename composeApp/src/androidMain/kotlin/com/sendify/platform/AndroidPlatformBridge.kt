package com.sendify.platform

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.sendify.model.DevicePlatform
import com.sendify.model.OutgoingPayload
import com.sendify.model.TransferKind
import kotlinx.coroutines.CompletableDeferred
import java.io.File
import java.util.UUID

class AndroidPlatformBridge(
    private val context: Context,
    private val launchFilePicker: () -> Unit,
    private val launchFolderPicker: () -> Unit
) : PlatformBridge {

    private var pendingFilePick: CompletableDeferred<List<OutgoingPayload>>? = null
    private var pendingFolderPick: CompletableDeferred<List<OutgoingPayload>>? = null

    override val platform: DevicePlatform = DevicePlatform.ANDROID

    override fun defaultDeviceAlias(): String {
        val model = Build.MODEL?.trim().orEmpty()
        val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
        return if (model.isNotEmpty()) {
            if (model.startsWith(manufacturer, ignoreCase = true)) model else "$manufacturer $model"
        } else {
            "Android Sendify"
        }
    }

    override fun defaultDownloadDir(): String {
        val downloads = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.filesDir, "Downloads")
        val target = File(downloads, "Sendify")
        target.mkdirs()
        return target.absolutePath
    }

    override fun configDir(): String {
        val dir = File(context.filesDir, "sendify_config")
        dir.mkdirs()
        return dir.absolutePath
    }

    override suspend fun pickFiles(): List<OutgoingPayload> {
        val deferred = CompletableDeferred<List<OutgoingPayload>>()
        pendingFilePick = deferred
        launchFilePicker()
        return deferred.await()
    }

    override suspend fun pickFolder(): List<OutgoingPayload> {
        val deferred = CompletableDeferred<List<OutgoingPayload>>()
        pendingFolderPick = deferred
        launchFolderPicker()
        return deferred.await()
    }

    override suspend fun pickDownloadDirectory(): String? {
        // On Android, scoped storage saves directly into app-accessible Downloads/Sendify
        return defaultDownloadDir()
    }

    fun onFilesPicked(uris: List<Uri>) {
        val payloads = uris.mapNotNull { uriToPayload(it) }
        pendingFilePick?.complete(payloads)
        pendingFilePick = null
    }

    fun onFolderPicked(treeUri: Uri?) {
        if (treeUri == null) {
            pendingFolderPick?.complete(emptyList())
            pendingFolderPick = null
            return
        }
        val payloads = mutableListOf<OutgoingPayload>()
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
        if (rootDoc != null && rootDoc.isDirectory) {
            val rootName = rootDoc.name ?: "Dossier"
            collectFolderFiles(rootDoc, rootName, payloads)
        }
        pendingFolderPick?.complete(payloads)
        pendingFolderPick = null
    }

    fun uriToPayload(uri: Uri): OutgoingPayload? {
        return try {
            var displayName = "fichier"
            var size = 0L
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                    if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
                }
            }
            val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
            OutgoingPayload(
                id = UUID.randomUUID().toString(),
                name = displayName,
                relativePath = displayName,
                sizeBytes = size.coerceAtLeast(1L),
                kind = TransferKind.FILE,
                mimeType = mime,
                sourceRef = uri.toString()
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun collectFolderFiles(dir: DocumentFile, prefix: String, out: MutableList<OutgoingPayload>) {
        for (child in dir.listFiles()) {
            val childName = child.name ?: continue
            if (child.isDirectory) {
                collectFolderFiles(child, "$prefix/$childName", out)
            } else if (child.isFile) {
                out.add(
                    OutgoingPayload(
                        id = UUID.randomUUID().toString(),
                        name = childName,
                        relativePath = "$prefix/$childName",
                        sizeBytes = child.length().coerceAtLeast(1L),
                        kind = TransferKind.FILE,
                        mimeType = child.type ?: "application/octet-stream",
                        sourceRef = child.uri.toString()
                    )
                )
            }
        }
    }

    override fun readClipboardText(): String? {
        return try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
        } catch (_: Exception) {
            null
        }
    }

    override fun writeClipboardText(text: String) {
        try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Sendify", text))
        } catch (_: Exception) {
        }
    }

    override fun openFileOrFolder(path: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.fromFile(File(path)), "*/*")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    override fun openUrl(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    override fun triggerHaptic(strong: Boolean) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            val duration = if (strong) 45L else 18L
            val amp = if (strong) VibrationEffect.DEFAULT_AMPLITUDE else 90
            vibrator.vibrate(VibrationEffect.createOneShot(duration, amp))
        } catch (_: Exception) {
        }
    }

    override fun openInputStream(sourceRef: String): Any? {
        return try {
            val uri = Uri.parse(sourceRef)
            if (uri.scheme == "content" || uri.scheme == "file") {
                context.contentResolver.openInputStream(uri)
            } else {
                File(sourceRef).takeIf { it.exists() }?.inputStream()
            }
        } catch (_: Exception) {
            null
        }
    }
}
