package com.sendify.network

import com.sendify.model.ActivePortalTransfer
import com.sendify.model.DeviceInfoResponse
import com.sendify.model.DevicePlatform
import com.sendify.model.FileManifestItem
import com.sendify.model.IncomingTransferRequest
import com.sendify.model.PortalDirection
import com.sendify.model.PortalPhase
import com.sendify.model.PrepareRequest
import com.sendify.model.PrepareResponse
import com.sendify.model.ReceivedHistoryItem
import com.sendify.model.TransferKind
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.origin
import io.ktor.server.request.receive
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class TransferServer(
    private val localDeviceIdProvider: () -> String,
    private val localAliasProvider: () -> String,
    private val localPlatform: DevicePlatform,
    private val downloadDirProvider: () -> String,
    private val requirePinProvider: () -> Boolean,
    private val pinCodeProvider: () -> String,
    private val isTrustedDevice: (String) -> Boolean,
    private val onIncomingApprovalNeeded: (IncomingTransferRequest, CompletableDeferred<Boolean>) -> Unit,
    private val onPortalUpdate: (ActivePortalTransfer) -> Unit,
    private val onItemReceived: (ReceivedHistoryItem) -> Unit,
    private val onTextReceivedForClipboard: (String) -> Unit,
    private val onFinalizeFile: (savedPath: String, relativePath: String, fileName: String, mimeType: String) -> String = { p, _, _, _ -> p }
) {
    private data class ActiveSession(
        val sessionId: String,
        val senderAlias: String,
        val senderPlatform: DevicePlatform,
        val files: List<FileManifestItem>,
        val totalBytes: Long,
        val previewText: String?,
        var bytesTransferred: Long = 0L,
        var completedFiles: Int = 0,
        var lastReceivedText: String? = null,
        val savedPaths: MutableList<String> = mutableListOf(),
        var cancelled: Boolean = false
    )

    private var server: EmbeddedServer<*, *>? = null
    private val sessions = ConcurrentHashMap<String, ActiveSession>()

    var boundPort: Int = 53318
        private set

    fun start(preferredPort: Int = 53318): Int {
        stop()
        val jsonFormat = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        for (candidate in preferredPort..(preferredPort + 10)) {
            try {
                val engine = embeddedServer(CIO, port = candidate, host = "0.0.0.0") {
                    install(ContentNegotiation) {
                        json(jsonFormat)
                    }
                    routing {
                        get("/api/v1/info") {
                            call.respond(
                                DeviceInfoResponse(
                                    id = localDeviceIdProvider(),
                                    alias = localAliasProvider(),
                                    platform = localPlatform,
                                    port = boundPort
                                )
                            )
                        }

                        post("/api/v1/prepare") {
                            val req = call.receive<PrepareRequest>()
                            val senderIp = call.request.origin.remoteAddress
                            val totalBytes = req.files.sumOf { it.sizeBytes.coerceAtLeast(0L) }
                            val trusted = isTrustedDevice(req.senderId)

                            if (requirePinProvider()) {
                                val expected = pinCodeProvider().trim()
                                if (expected.isNotEmpty() && req.pin?.trim() != expected) {
                                    call.respond(
                                        HttpStatusCode.OK,
                                        PrepareResponse(
                                            accepted = false,
                                            pinRequired = true,
                                            reason = if (req.pin.isNullOrBlank()) "Code PIN requis" else "Code PIN incorrect"
                                        )
                                    )
                                    return@post
                                }
                            }

                            val accepted = if (trusted) {
                                true
                            } else {
                                val decision = CompletableDeferred<Boolean>()
                                onIncomingApprovalNeeded(
                                    IncomingTransferRequest(
                                        sessionId = req.sessionId,
                                        senderId = req.senderId,
                                        senderAlias = req.senderAlias,
                                        senderPlatform = req.senderPlatform,
                                        senderIp = senderIp,
                                        files = req.files,
                                        totalBytes = totalBytes,
                                        textPreview = req.textPreview
                                    ),
                                    decision
                                )
                                withTimeoutOrNull(45_000L) { decision.await() } ?: false
                            }

                            if (!accepted) {
                                call.respond(
                                    HttpStatusCode.OK,
                                    PrepareResponse(accepted = false, reason = "Refusé par le destinataire")
                                )
                                return@post
                            }

                            val session = ActiveSession(
                                sessionId = req.sessionId,
                                senderAlias = req.senderAlias,
                                senderPlatform = req.senderPlatform,
                                files = req.files,
                                totalBytes = totalBytes.coerceAtLeast(1L),
                                previewText = req.textPreview
                            )
                            sessions[req.sessionId] = session

                            onPortalUpdate(
                                ActivePortalTransfer(
                                    sessionId = req.sessionId,
                                    direction = PortalDirection.RECEIVING,
                                    peerAlias = req.senderAlias,
                                    peerPlatform = req.senderPlatform,
                                    items = req.files,
                                    currentItemIndex = 0,
                                    currentItemName = req.files.firstOrNull()?.name ?: "Transfert",
                                    currentItemKind = req.files.firstOrNull()?.kind ?: TransferKind.FILE,
                                    previewText = req.textPreview,
                                    bytesTransferred = 0L,
                                    totalBytes = totalBytes.coerceAtLeast(1L),
                                    speedBytesPerSec = 0L,
                                    phase = PortalPhase.OPENING
                                )
                            )

                            call.respond(
                                HttpStatusCode.OK,
                                PrepareResponse(accepted = true, autoAccepted = trusted)
                            )
                        }

                        post("/api/v1/upload/{sessionId}/{fileId}") {
                            val sessionId = call.parameters["sessionId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
                            val fileId = call.parameters["fileId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
                            val session = sessions[sessionId] ?: return@post call.respond(HttpStatusCode.NotFound)

                            if (session.cancelled) {
                                return@post call.respond(HttpStatusCode.Gone, "Cancelled")
                            }

                            val itemIndex = session.files.indexOfFirst { it.id == fileId }
                            val manifest = session.files.getOrNull(itemIndex)
                                ?: return@post call.respond(HttpStatusCode.NotFound)

                            val channel = call.receiveChannel()
                            val buffer = ByteArray(64 * 1024)
                            var lastUiUpdate = System.currentTimeMillis()
                            var bytesInWindow = 0L
                            var currentSpeed = 0L

                            if (manifest.kind == TransferKind.TEXT) {
                                val baos = ByteArrayOutputStream()
                                while (!session.cancelled) {
                                    val read = channel.readAvailable(buffer, 0, buffer.size)
                                    if (read == -1) break
                                    if (read > 0) {
                                        baos.write(buffer, 0, read)
                                        session.bytesTransferred += read
                                        bytesInWindow += read
                                        val now = System.currentTimeMillis()
                                        if (now - lastUiUpdate >= 60) {
                                            val dt = (now - lastUiUpdate).coerceAtLeast(1L)
                                            currentSpeed = (bytesInWindow * 1000L) / dt
                                            bytesInWindow = 0L
                                            lastUiUpdate = now
                                            onPortalUpdate(
                                                ActivePortalTransfer(
                                                    sessionId = session.sessionId,
                                                    direction = PortalDirection.RECEIVING,
                                                    peerAlias = session.senderAlias,
                                                    peerPlatform = session.senderPlatform,
                                                    items = session.files,
                                                    currentItemIndex = itemIndex,
                                                    currentItemName = manifest.name,
                                                    currentItemKind = TransferKind.TEXT,
                                                    previewText = session.previewText,
                                                    bytesTransferred = session.bytesTransferred,
                                                    totalBytes = session.totalBytes,
                                                    speedBytesPerSec = currentSpeed,
                                                    phase = PortalPhase.TRANSFERRING
                                                )
                                            )
                                        }
                                    }
                                }
                                val receivedText = baos.toString(Charsets.UTF_8.name())
                                session.lastReceivedText = receivedText
                                onItemReceived(
                                    ReceivedHistoryItem(
                                        id = UUID.randomUUID().toString(),
                                        title = manifest.name,
                                        savedPath = null,
                                        sizeBytes = receivedText.toByteArray(Charsets.UTF_8).size.toLong(),
                                        kind = TransferKind.TEXT,
                                        textContent = receivedText,
                                        peerAlias = session.senderAlias,
                                        direction = "RECEIVED",
                                        timestampMs = System.currentTimeMillis()
                                    )
                                )
                            } else {
                                val targetFile = resolveUniqueTargetFile(downloadDirProvider(), manifest.relativePath, manifest.name)
                                withContext(Dispatchers.IO) {
                                    targetFile.parentFile?.mkdirs()
                                    FileOutputStream(targetFile).use { fos ->
                                        while (!session.cancelled) {
                                            val read = channel.readAvailable(buffer, 0, buffer.size)
                                            if (read == -1) break
                                            if (read > 0) {
                                                fos.write(buffer, 0, read)
                                                session.bytesTransferred += read
                                                bytesInWindow += read
                                                val now = System.currentTimeMillis()
                                                if (now - lastUiUpdate >= 60) {
                                                    val dt = (now - lastUiUpdate).coerceAtLeast(1L)
                                                    currentSpeed = (bytesInWindow * 1000L) / dt
                                                    bytesInWindow = 0L
                                                    lastUiUpdate = now
                                                    onPortalUpdate(
                                                        ActivePortalTransfer(
                                                            sessionId = session.sessionId,
                                                            direction = PortalDirection.RECEIVING,
                                                            peerAlias = session.senderAlias,
                                                            peerPlatform = session.senderPlatform,
                                                            items = session.files,
                                                            currentItemIndex = itemIndex,
                                                            currentItemName = manifest.name,
                                                            currentItemKind = TransferKind.FILE,
                                                            previewText = null,
                                                            bytesTransferred = session.bytesTransferred,
                                                            totalBytes = session.totalBytes,
                                                            speedBytesPerSec = currentSpeed,
                                                            phase = PortalPhase.TRANSFERRING
                                                        )
                                                    )
                                                }
                                            }
                                        }
                                        fos.flush()
                                    }
                                }

                                if (!session.cancelled) {
                                    val finalSize = targetFile.length()
                                    val finalLocation = onFinalizeFile(
                                        targetFile.absolutePath,
                                        manifest.relativePath,
                                        manifest.name,
                                        manifest.mimeType
                                    )
                                    session.savedPaths.add(finalLocation)
                                    onItemReceived(
                                        ReceivedHistoryItem(
                                            id = UUID.randomUUID().toString(),
                                            title = manifest.name,
                                            savedPath = finalLocation,
                                            sizeBytes = finalSize,
                                            kind = TransferKind.FILE,
                                            textContent = null,
                                            peerAlias = session.senderAlias,
                                            direction = "RECEIVED",
                                            timestampMs = System.currentTimeMillis()
                                        )
                                    )
                                }
                            }

                            session.completedFiles++
                            onPortalUpdate(
                                ActivePortalTransfer(
                                    sessionId = session.sessionId,
                                    direction = PortalDirection.RECEIVING,
                                    peerAlias = session.senderAlias,
                                    peerPlatform = session.senderPlatform,
                                    items = session.files,
                                    currentItemIndex = itemIndex,
                                    currentItemName = manifest.name,
                                    currentItemKind = manifest.kind,
                                    previewText = session.previewText,
                                    bytesTransferred = session.bytesTransferred,
                                    totalBytes = session.totalBytes,
                                    speedBytesPerSec = currentSpeed,
                                    phase = PortalPhase.TRANSFERRING
                                )
                            )
                            call.respond(HttpStatusCode.OK, "OK")
                        }

                        post("/api/v1/complete/{sessionId}") {
                            val sessionId = call.parameters["sessionId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
                            val session = sessions.remove(sessionId)
                            if (session != null) {
                                val openTarget = when {
                                    session.savedPaths.size == 1 -> session.savedPaths.first()
                                    session.savedPaths.size > 1 -> {
                                        val first = session.savedPaths.first()
                                        if (first.startsWith("content://")) {
                                            first
                                        } else {
                                            File(first).parentFile?.absolutePath ?: downloadDirProvider()
                                        }
                                    }
                                    else -> null
                                }
                                onPortalUpdate(
                                    ActivePortalTransfer(
                                        sessionId = session.sessionId,
                                        direction = PortalDirection.RECEIVING,
                                        peerAlias = session.senderAlias,
                                        peerPlatform = session.senderPlatform,
                                        items = session.files,
                                        currentItemIndex = (session.files.size - 1).coerceAtLeast(0),
                                        currentItemName = session.files.lastOrNull()?.name ?: "Terminé",
                                        currentItemKind = session.files.lastOrNull()?.kind ?: TransferKind.FILE,
                                        previewText = session.previewText,
                                        receivedText = session.lastReceivedText,
                                        receivedPath = openTarget,
                                        bytesTransferred = session.totalBytes,
                                        totalBytes = session.totalBytes,
                                        speedBytesPerSec = 0L,
                                        phase = PortalPhase.COMPLETED
                                    )
                                )
                            }
                            call.respond(HttpStatusCode.OK, "DONE")
                        }

                        post("/api/v1/cancel/{sessionId}") {
                            val sessionId = call.parameters["sessionId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
                            val session = sessions.remove(sessionId)
                            if (session != null) {
                                session.cancelled = true
                                onPortalUpdate(
                                    ActivePortalTransfer(
                                        sessionId = session.sessionId,
                                        direction = PortalDirection.RECEIVING,
                                        peerAlias = session.senderAlias,
                                        peerPlatform = session.senderPlatform,
                                        items = session.files,
                                        bytesTransferred = session.bytesTransferred,
                                        totalBytes = session.totalBytes,
                                        phase = PortalPhase.CANCELLED
                                    )
                                )
                            }
                            call.respond(HttpStatusCode.OK, "CANCELLED")
                        }
                    }
                }
                engine.start(wait = false)
                server = engine
                boundPort = candidate
                return candidate
            } catch (_: Exception) {
                // Try next port
            }
        }
        return preferredPort
    }

    fun cancelSession(sessionId: String) {
        sessions[sessionId]?.cancelled = true
    }

    fun stop() {
        try {
            server?.stop(200, 500)
        } catch (_: Exception) {
        }
        server = null
    }

    private fun resolveUniqueTargetFile(baseDirPath: String, relativePath: String, fallbackName: String): File {
        val baseDir = File(baseDirPath).apply { mkdirs() }
        val sanitizedParts = relativePath
            .replace('\\', '/')
            .split('/')
            .filter { it.isNotBlank() && it != "." && it != ".." }
            .map { it.replace(Regex("[<>:\"|?*]"), "_") }

        val cleanRel = if (sanitizedParts.isEmpty()) fallbackName else sanitizedParts.joinToString(File.separator)
        var candidate = File(baseDir, cleanRel)
        if (!candidate.exists()) return candidate

        val parent = candidate.parentFile ?: baseDir
        val dotIdx = candidate.name.lastIndexOf('.')
        val stem = if (dotIdx > 0) candidate.name.substring(0, dotIdx) else candidate.name
        val ext = if (dotIdx > 0) candidate.name.substring(dotIdx) else ""
        var counter = 1
        while (candidate.exists()) {
            candidate = File(parent, "${stem}_($counter)$ext")
            counter++
        }
        return candidate
    }
}
