package com.sendify.platform

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.sendify.model.DevicePlatform
import com.sendify.model.OutgoingPayload
import com.sendify.model.TransferKind
import kotlinx.coroutines.CompletableDeferred
import java.io.File
import java.io.FileInputStream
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
        return "Galerie (Images) & Téléchargements/Sendify"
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
            val mime = context.contentResolver.getType(uri) ?: resolveMimeType(displayName)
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
                        mimeType = child.type ?: resolveMimeType(childName),
                        sourceRef = child.uri.toString()
                    )
                )
            }
        }
    }

    /**
     * Publishes received files to Android MediaStore:
     * - Images -> Pictures/Sendify (appears immediately in Gallery Recents)
     * - Videos -> Movies/Sendify (appears immediately in Gallery Recents)
     * - Docs & other files -> Downloads/Sendify[/subfolders] (visible in any File Manager)
     */
    override fun finalizeReceivedFile(
        tempOrSavedPath: String,
        relativePath: String,
        fileName: String,
        mimeType: String
    ): String {
        val sourceFile = File(tempOrSavedPath)
        if (!sourceFile.exists() || !sourceFile.isFile) return tempOrSavedPath

        val resolvedMime = if (mimeType.isBlank() || mimeType == "application/octet-stream") {
            resolveMimeType(fileName)
        } else {
            mimeType
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val resolver = context.contentResolver
                val nowMs = System.currentTimeMillis()
                val nowSec = nowMs / 1000L

                val isImage = resolvedMime.startsWith("image/")
                val isVideo = resolvedMime.startsWith("video/")

                val collectionUri: Uri
                val relDir: String

                if (isImage) {
                    collectionUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    relDir = "${Environment.DIRECTORY_PICTURES}/Sendify"
                } else if (isVideo) {
                    collectionUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    relDir = "${Environment.DIRECTORY_MOVIES}/Sendify"
                } else {
                    collectionUri = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                    val subPath = extractSubfolder(relativePath)
                    relDir = if (subPath.isNotEmpty()) {
                        "${Environment.DIRECTORY_DOWNLOADS}/Sendify/$subPath"
                    } else {
                        "${Environment.DIRECTORY_DOWNLOADS}/Sendify"
                    }
                }

                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, resolvedMime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relDir)
                    put(MediaStore.MediaColumns.DATE_ADDED, nowSec)
                    put(MediaStore.MediaColumns.DATE_MODIFIED, nowSec)
                    if (isImage || isVideo) {
                        put(MediaStore.MediaColumns.DATE_TAKEN, nowMs)
                    }
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }

                val insertedUri = resolver.insert(collectionUri, values)
                if (insertedUri != null) {
                    resolver.openOutputStream(insertedUri)?.use { outStream ->
                        FileInputStream(sourceFile).use { inStream ->
                            inStream.copyTo(outStream, bufferSize = 64 * 1024)
                        }
                        outStream.flush()
                    }
                    val doneValues = ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }
                    resolver.update(insertedUri, doneValues, null, null)
                    sourceFile.delete()
                    return insertedUri.toString()
                }
            } catch (_: Exception) {
                // Fallback to local file path if MediaStore insert fails
            }
        } else {
            try {
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(sourceFile.absolutePath),
                    arrayOf(resolvedMime),
                    null
                )
            } catch (_: Exception) {
            }
        }

        return tempOrSavedPath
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
            val uri: Uri
            val mime: String

            if (path.startsWith("content://")) {
                uri = Uri.parse(path)
                mime = context.contentResolver.getType(uri) ?: "*/*"
            } else {
                val file = File(path)
                if (!file.exists()) return
                uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
                mime = resolveMimeType(file.name)
            }

            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            try {
                context.startActivity(viewIntent)
            } catch (_: Exception) {
                val chooser = Intent.createChooser(viewIntent, "Ouvrir avec").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(chooser)
            }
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

    private fun extractSubfolder(relativePath: String): String {
        val parts = relativePath.replace('\\', '/').split('/').filter { it.isNotBlank() && it != "." && it != ".." }
        return if (parts.size > 1) parts.dropLast(1).joinToString("/") else ""
    }

    private fun resolveMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext.isBlank()) return "application/octet-stream"
        val mapped = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        if (!mapped.isNullOrBlank()) return mapped
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "heic", "heif" -> "image/heic"
            "bmp" -> "image/bmp"
            "mp4" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "mov" -> "video/quicktime"
            "webm" -> "video/webm"
            "pdf" -> "application/pdf"
            "zip" -> "application/zip"
            "apk" -> "application/vnd.android.package-archive"
            "txt" -> "text/plain"
            "mp3" -> "audio/mpeg"
            else -> "application/octet-stream"
        }
    }
}
