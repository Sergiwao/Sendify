package com.sendify.network

import com.sendify.model.ActivePortalTransfer
import com.sendify.model.DeviceInfoResponse
import com.sendify.model.DevicePlatform
import com.sendify.model.OutgoingPayload
import com.sendify.model.PeerDevice
import com.sendify.model.PortalDirection
import com.sendify.model.PortalPhase
import com.sendify.model.PrepareRequest
import com.sendify.model.PrepareResponse
import com.sendify.model.TransferKind
import com.sendify.platform.PlatformBridge
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.content.OutgoingContent
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.UUID

sealed class SendOutcome {
    data object Success : SendOutcome()
    data class PinRequired(val reason: String?) : SendOutcome()
    data class Failed(val reason: String?) : SendOutcome()
}

class TransferClient(private val platformBridge: PlatformBridge) {
    private val jsonFormat = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val client = HttpClient(CIO) {
        install(ContentNegotiation) {
            json(jsonFormat)
        }
        install(HttpTimeout) {
            connectTimeoutMillis = 6_000
            requestTimeoutMillis = Long.MAX_VALUE
            socketTimeoutMillis = 60_000
        }
    }

    suspend fun probePeer(ip: String, port: Int = 53318): PeerDevice? = withContext(Dispatchers.IO) {
        try {
            val response = client.get("http://$ip:$port/api/v1/info")
            if (!response.status.isSuccess()) return@withContext null
            val info = response.body<DeviceInfoResponse>()
            PeerDevice(
                id = info.id,
                alias = info.alias,
                platform = info.platform,
                ip = ip,
                port = info.port,
                lastSeenMs = System.currentTimeMillis()
            )
        } catch (_: Exception) {
            null
        }
    }

    suspend fun sendPayloads(
        peer: PeerDevice,
        localId: String,
        localAlias: String,
        localPlatform: DevicePlatform,
        payloads: List<OutgoingPayload>,
        pin: String? = null,
        onPortalUpdate: (ActivePortalTransfer) -> Unit
    ): SendOutcome = withContext(Dispatchers.IO) {
        val sessionId = UUID.randomUUID().toString()
        val manifest = payloads.map { it.toManifestItem() }
        val totalBytes = payloads.sumOf { it.sizeBytes.coerceAtLeast(0L) }.coerceAtLeast(1L)
        val textPreview = payloads.firstOrNull { it.kind == TransferKind.TEXT }?.textContent?.take(160)
        val baseUrl = "http://${peer.ip}:${peer.port}"

        onPortalUpdate(
            ActivePortalTransfer(
                sessionId = sessionId,
                direction = PortalDirection.SENDING,
                peerAlias = peer.alias,
                peerPlatform = peer.platform,
                items = manifest,
                currentItemIndex = 0,
                currentItemName = manifest.firstOrNull()?.name ?: "Transfert",
                currentItemKind = manifest.firstOrNull()?.kind ?: TransferKind.FILE,
                previewText = textPreview,
                bytesTransferred = 0L,
                totalBytes = totalBytes,
                speedBytesPerSec = 0L,
                phase = PortalPhase.OPENING
            )
        )

        try {
            val prepResponse = client.post("$baseUrl/api/v1/prepare") {
                contentType(ContentType.Application.Json)
                setBody(
                    PrepareRequest(
                        sessionId = sessionId,
                        senderId = localId,
                        senderAlias = localAlias,
                        senderPlatform = localPlatform,
                        files = manifest,
                        textPreview = textPreview,
                        pin = pin
                    )
                )
            }.body<PrepareResponse>()

            if (prepResponse.pinRequired) {
                return@withContext SendOutcome.PinRequired(prepResponse.reason)
            }

            if (!prepResponse.accepted) {
                onPortalUpdate(
                    ActivePortalTransfer(
                        sessionId = sessionId,
                        direction = PortalDirection.SENDING,
                        peerAlias = peer.alias,
                        peerPlatform = peer.platform,
                        items = manifest,
                        totalBytes = totalBytes,
                        phase = PortalPhase.CANCELLED,
                        errorMessage = prepResponse.reason ?: "Transfert refusé"
                    )
                )
                return@withContext SendOutcome.Failed(prepResponse.reason ?: "Transfert refusé")
            }

            var totalSent = 0L
            var lastUiUpdate = System.currentTimeMillis()
            var bytesInWindow = 0L
            var currentSpeed = 0L

            payloads.forEachIndexed { idx, payload ->
                onPortalUpdate(
                    ActivePortalTransfer(
                        sessionId = sessionId,
                        direction = PortalDirection.SENDING,
                        peerAlias = peer.alias,
                        peerPlatform = peer.platform,
                        items = manifest,
                        currentItemIndex = idx,
                        currentItemName = payload.name,
                        currentItemKind = payload.kind,
                        previewText = textPreview,
                        bytesTransferred = totalSent,
                        totalBytes = totalBytes,
                        speedBytesPerSec = currentSpeed,
                        phase = PortalPhase.TRANSFERRING
                    )
                )

                val uploadResp = client.post("$baseUrl/api/v1/upload/$sessionId/${payload.id}") {
                    setBody(object : OutgoingContent.WriteChannelContent() {
                        override val contentType: ContentType = ContentType.Application.OctetStream
                        override val contentLength: Long = payload.sizeBytes

                        override suspend fun writeTo(channel: ByteWriteChannel) {
                            if (payload.kind == TransferKind.TEXT) {
                                val bytes = (payload.textContent ?: "").toByteArray(Charsets.UTF_8)
                                channel.writeFully(bytes, 0, bytes.size)
                                totalSent += bytes.size
                                onPortalUpdate(
                                    ActivePortalTransfer(
                                        sessionId = sessionId,
                                        direction = PortalDirection.SENDING,
                                        peerAlias = peer.alias,
                                        peerPlatform = peer.platform,
                                        items = manifest,
                                        currentItemIndex = idx,
                                        currentItemName = payload.name,
                                        currentItemKind = TransferKind.TEXT,
                                        previewText = textPreview,
                                        bytesTransferred = totalSent,
                                        totalBytes = totalBytes,
                                        speedBytesPerSec = bytes.size.toLong().coerceAtLeast(1024L * 512L),
                                        phase = PortalPhase.TRANSFERRING
                                    )
                                )
                            } else {
                                val stream = openPayloadStream(payload)
                                    ?: throw IllegalStateException("Impossible d'ouvrir ${payload.name}")
                                stream.use { input ->
                                    val buffer = ByteArray(64 * 1024)
                                    while (true) {
                                        val read = input.read(buffer)
                                        if (read == -1) break
                                        channel.writeFully(buffer, 0, read)
                                        totalSent += read
                                        bytesInWindow += read
                                        val now = System.currentTimeMillis()
                                        if (now - lastUiUpdate >= 60) {
                                            val dt = (now - lastUiUpdate).coerceAtLeast(1L)
                                            currentSpeed = (bytesInWindow * 1000L) / dt
                                            bytesInWindow = 0L
                                            lastUiUpdate = now
                                            onPortalUpdate(
                                                ActivePortalTransfer(
                                                    sessionId = sessionId,
                                                    direction = PortalDirection.SENDING,
                                                    peerAlias = peer.alias,
                                                    peerPlatform = peer.platform,
                                                    items = manifest,
                                                    currentItemIndex = idx,
                                                    currentItemName = payload.name,
                                                    currentItemKind = TransferKind.FILE,
                                                    previewText = null,
                                                    bytesTransferred = totalSent,
                                                    totalBytes = totalBytes,
                                                    speedBytesPerSec = currentSpeed,
                                                    phase = PortalPhase.TRANSFERRING
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    })
                }

                if (!uploadResp.status.isSuccess()) {
                    throw IllegalStateException("Erreur HTTP ${uploadResp.status.value} pendant l'envoi")
                }
            }

            client.post("$baseUrl/api/v1/complete/$sessionId")

            onPortalUpdate(
                ActivePortalTransfer(
                    sessionId = sessionId,
                    direction = PortalDirection.SENDING,
                    peerAlias = peer.alias,
                    peerPlatform = peer.platform,
                    items = manifest,
                    currentItemIndex = (manifest.size - 1).coerceAtLeast(0),
                    currentItemName = manifest.lastOrNull()?.name ?: "Terminé",
                    currentItemKind = manifest.lastOrNull()?.kind ?: TransferKind.FILE,
                    previewText = textPreview,
                    bytesTransferred = totalBytes,
                    totalBytes = totalBytes,
                    speedBytesPerSec = currentSpeed,
                    phase = PortalPhase.COMPLETED
                )
            )
            SendOutcome.Success
        } catch (ce: CancellationException) {
            try {
                client.post("$baseUrl/api/v1/cancel/$sessionId")
            } catch (_: Exception) {
            }
            onPortalUpdate(
                ActivePortalTransfer(
                    sessionId = sessionId,
                    direction = PortalDirection.SENDING,
                    peerAlias = peer.alias,
                    peerPlatform = peer.platform,
                    items = manifest,
                    totalBytes = totalBytes,
                    phase = PortalPhase.CANCELLED,
                    errorMessage = "Annulé"
                )
            )
            SendOutcome.Failed("Annulé")
        } catch (e: Exception) {
            onPortalUpdate(
                ActivePortalTransfer(
                    sessionId = sessionId,
                    direction = PortalDirection.SENDING,
                    peerAlias = peer.alias,
                    peerPlatform = peer.platform,
                    items = manifest,
                    totalBytes = totalBytes,
                    phase = PortalPhase.FAILED,
                    errorMessage = e.message ?: "Connexion perdue"
                )
            )
            SendOutcome.Failed(e.message ?: "Connexion perdue")
        }
    }

    private fun openPayloadStream(payload: OutgoingPayload): InputStream? {
        val ref = payload.sourceRef ?: return null
        val bridged = platformBridge.openInputStream(ref)
        if (bridged is InputStream) return bridged
        val file = File(ref)
        return if (file.exists() && file.isFile) FileInputStream(file) else null
    }

    fun close() {
        client.close()
    }
}
