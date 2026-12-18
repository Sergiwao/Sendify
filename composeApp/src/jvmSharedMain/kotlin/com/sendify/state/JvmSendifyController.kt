package com.sendify.state

import com.sendify.model.AccentTheme
import com.sendify.model.ActivePortalTransfer
import com.sendify.model.AppSettings
import com.sendify.model.DevicePlatform
import com.sendify.model.FileManifestItem
import com.sendify.model.FunNicknames
import com.sendify.model.IncomingTransferRequest
import com.sendify.model.OutgoingPayload
import com.sendify.model.PeerDevice
import com.sendify.model.PendingPinChallenge
import com.sendify.model.PortalDirection
import com.sendify.model.PortalPhase
import com.sendify.model.ReceivedHistoryItem
import com.sendify.model.RecentReceivedNotice
import com.sendify.model.TransferKind
import com.sendify.network.DiscoveryService
import com.sendify.network.SendOutcome
import com.sendify.network.TransferClient
import com.sendify.network.TransferServer
import com.sendify.platform.PlatformBridge
import com.sendify.storage.SettingsStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.sin

class JvmSendifyController(
    private val platformBridge: PlatformBridge
) : SendifyController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val settingsStore = SettingsStore(platformBridge)
    private val transferClient = TransferClient(platformBridge)

    private val _settings = MutableStateFlow(settingsStore.loadSettings())
    override val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _localIps = MutableStateFlow<List<String>>(emptyList())
    override val localIps: StateFlow<List<String>> = _localIps.asStateFlow()

    private val _serverPort = MutableStateFlow(_settings.value.port)
    override val serverPort: StateFlow<Int> = _serverPort.asStateFlow()

    private val _stagedPayloads = MutableStateFlow<List<OutgoingPayload>>(emptyList())
    override val stagedPayloads: StateFlow<List<OutgoingPayload>> = _stagedPayloads.asStateFlow()

    private val _activePortal = MutableStateFlow<ActivePortalTransfer?>(null)
    override val activePortal: StateFlow<ActivePortalTransfer?> = _activePortal.asStateFlow()

    private val _pendingIncoming = MutableStateFlow<IncomingTransferRequest?>(null)
    override val pendingIncoming: StateFlow<IncomingTransferRequest?> = _pendingIncoming.asStateFlow()

    private val _pendingPinChallenge = MutableStateFlow<PendingPinChallenge?>(null)
    override val pendingPinChallenge: StateFlow<PendingPinChallenge?> = _pendingPinChallenge.asStateFlow()

    private val _history = MutableStateFlow(settingsStore.loadHistory())
    override val history: StateFlow<List<ReceivedHistoryItem>> = _history.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    override val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _recentReceived = MutableStateFlow<RecentReceivedNotice?>(null)
    override val recentReceived: StateFlow<RecentReceivedNotice?> = _recentReceived.asStateFlow()

    private val _isDraggingFiles = MutableStateFlow(false)
    override val isDraggingFiles: StateFlow<Boolean> = _isDraggingFiles.asStateFlow()

    private var pendingDecision: CompletableDeferred<Boolean>? = null
    private var activeSendJob: Job? = null
    private var demoJob: Job? = null
    private var recentNoticeJob: Job? = null

    private val transferServer = TransferServer(
        localDeviceIdProvider = { _settings.value.deviceId },
        localAliasProvider = { _settings.value.deviceAlias },
        localPlatform = platformBridge.platform,
        downloadDirProvider = { _settings.value.downloadDir },
        requirePinProvider = { _settings.value.requirePin },
        pinCodeProvider = { _settings.value.pinCode },
        isTrustedDevice = { senderId -> _settings.value.trustedDeviceIds.contains(senderId) },
        onIncomingApprovalNeeded = { req, decision ->
            pendingDecision?.complete(false)
            pendingDecision = decision
            _pendingIncoming.value = req
            platformBridge.triggerHaptic(strong = true)
        },
        onPortalUpdate = { portal ->
            _activePortal.value = portal
            if (portal.phase == PortalPhase.COMPLETED) {
                platformBridge.triggerHaptic(strong = true)
                if (portal.direction == PortalDirection.RECEIVING) {
                    val noticeTitle = if (portal.items.size > 1) {
                        "${portal.items.size} éléments reçus"
                    } else {
                        portal.currentItemName
                    }
                    showRecentReceivedNotice(
                        RecentReceivedNotice(
                            id = UUID.randomUUID().toString(),
                            title = noticeTitle,
                            kind = portal.currentItemKind,
                            savedPath = portal.receivedPath,
                            textContent = portal.receivedText
                        )
                    )
                }
            }
        },
        onItemReceived = { historyItem ->
            appendHistory(historyItem)
        },
        onTextReceivedForClipboard = { text ->
            platformBridge.writeClipboardText(text)
            showBanner("Texte reçu et copié dans le presse-papiers")
        },
        onFinalizeFile = { savedPath, relativePath, fileName, mimeType ->
            platformBridge.finalizeReceivedFile(savedPath, relativePath, fileName, mimeType)
        }
    )

    private val discoveryService = DiscoveryService(
        scope = scope,
        localDeviceIdProvider = { _settings.value.deviceId },
        localAliasProvider = { _settings.value.deviceAlias },
        localPlatform = platformBridge.platform,
        serverPortProvider = { _serverPort.value },
        trustedIdsProvider = { _settings.value.trustedDeviceIds }
    )

    override val peers: StateFlow<List<PeerDevice>> = discoveryService.peers

    override fun start() {
        scope.launch(Dispatchers.IO) {
            val port = transferServer.start(_settings.value.port)
            _serverPort.value = port
            _localIps.value = discoveryService.getLocalIpAddresses()
            discoveryService.start()
        }
    }

    override fun stop() {
        activeSendJob?.cancel()
        demoJob?.cancel()
        discoveryService.stop()
        transferServer.stop()
        transferClient.close()
    }

    override fun refreshDiscovery() {
        scope.launch(Dispatchers.IO) {
            _localIps.value = discoveryService.getLocalIpAddresses()
            discoveryService.triggerScan()
        }
        showBanner("Scan du réseau local lancé...")
    }

    override fun setDraggingFiles(dragging: Boolean) {
        _isDraggingFiles.value = dragging
    }

    override fun pickFiles() {
        scope.launch {
            val picked = platformBridge.pickFiles()
            if (picked.isNotEmpty()) {
                _stagedPayloads.value = _stagedPayloads.value + picked
                platformBridge.triggerHaptic(strong = false)
            }
        }
    }

    override fun pickFolder() {
        scope.launch {
            val picked = platformBridge.pickFolder()
            if (picked.isNotEmpty()) {
                _stagedPayloads.value = _stagedPayloads.value + picked
                platformBridge.triggerHaptic(strong = false)
                showBanner("${picked.size} fichier(s) du dossier ajoutés")
            }
        }
    }

    override fun pickDownloadDirectory() {
        scope.launch {
            val chosen = platformBridge.pickDownloadDirectory()
            if (!chosen.isNullOrBlank()) {
                val updated = _settings.value.copy(downloadDir = chosen)
                _settings.value = updated
                settingsStore.saveSettings(updated)
                showBanner("Dossier de réception mis à jour")
            }
        }
    }

    override fun stageExternalPayloads(payloads: List<OutgoingPayload>) {
        if (payloads.isEmpty()) return
        _stagedPayloads.value = _stagedPayloads.value + payloads
        platformBridge.triggerHaptic(strong = false)
        showBanner("${payloads.size} élément(s) prêts à traverser le portail")
    }

    override fun stageText(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val bytes = trimmed.toByteArray(Charsets.UTF_8)
        val payload = OutgoingPayload(
            id = UUID.randomUUID().toString(),
            name = if (trimmed.length > 32) "${trimmed.take(32)}..." else trimmed,
            relativePath = "texte.txt",
            sizeBytes = bytes.size.toLong().coerceAtLeast(1L),
            kind = TransferKind.TEXT,
            mimeType = "text/plain",
            textContent = trimmed
        )
        _stagedPayloads.value = _stagedPayloads.value + payload
        platformBridge.triggerHaptic(strong = false)
    }

    override fun stageClipboard() {
        val text = platformBridge.readClipboardText()
        if (text.isNullOrBlank()) {
            showBanner("Le presse-papiers ne contient aucun texte")
            return
        }
        stageText(text)
        showBanner("Presse-papiers ajouté à la file d'envoi")
    }

    override fun removeStagedPayload(id: String) {
        _stagedPayloads.value = _stagedPayloads.value.filterNot { it.id == id }
    }

    override fun clearStagedPayloads() {
        _stagedPayloads.value = emptyList()
    }

    override fun sendStagedToPeer(peer: PeerDevice) {
        val payloads = _stagedPayloads.value
        if (payloads.isEmpty()) {
            showBanner("Ajoute d'abord un fichier, un dossier ou du texte")
            return
        }
        launchSend(peer, payloads, clearStagedOnSuccess = true)
    }

    override fun sendClipboardToPeer(peer: PeerDevice) {
        val text = platformBridge.readClipboardText()
        if (text.isNullOrBlank()) {
            showBanner("Presse-papiers vide")
            return
        }
        val bytes = text.toByteArray(Charsets.UTF_8)
        val payload = OutgoingPayload(
            id = UUID.randomUUID().toString(),
            name = if (text.length > 36) "${text.take(36)}..." else text,
            relativePath = "clipboard.txt",
            sizeBytes = bytes.size.toLong().coerceAtLeast(1L),
            kind = TransferKind.TEXT,
            mimeType = "text/plain",
            textContent = text
        )
        launchSend(peer, listOf(payload), clearStagedOnSuccess = false)
    }

    override fun submitPin(pin: String) {
        val challenge = _pendingPinChallenge.value ?: return
        _pendingPinChallenge.value = null
        launchSend(challenge.peer, challenge.payloads, challenge.clearStagedOnSuccess, pin = pin)
    }

    override fun dismissPinChallenge() {
        _pendingPinChallenge.value = null
    }

    private fun launchSend(
        peer: PeerDevice,
        payloads: List<OutgoingPayload>,
        clearStagedOnSuccess: Boolean,
        pin: String? = null
    ) {
        activeSendJob?.cancel()
        demoJob?.cancel()
        platformBridge.triggerHaptic(strong = true)
        activeSendJob = scope.launch {
            val outcome = transferClient.sendPayloads(
                peer = peer,
                localId = _settings.value.deviceId,
                localAlias = _settings.value.deviceAlias,
                localPlatform = platformBridge.platform,
                payloads = payloads,
                pin = pin,
                onPortalUpdate = { portal ->
                    _activePortal.value = portal
                }
            )
            when (outcome) {
                is SendOutcome.Success -> {
                    platformBridge.triggerHaptic(strong = true)
                    payloads.forEach { p ->
                        appendHistory(
                            ReceivedHistoryItem(
                                id = UUID.randomUUID().toString(),
                                title = p.name,
                                savedPath = p.sourceRef,
                                sizeBytes = p.sizeBytes,
                                kind = p.kind,
                                textContent = p.textContent,
                                peerAlias = peer.alias,
                                direction = "SENT",
                                timestampMs = System.currentTimeMillis()
                            )
                        )
                    }
                    if (clearStagedOnSuccess) {
                        _stagedPayloads.value = emptyList()
                    }
                }
                is SendOutcome.PinRequired -> {
                    _activePortal.value = null
                    _pendingPinChallenge.value = PendingPinChallenge(
                        peer = peer,
                        payloads = payloads,
                        clearStagedOnSuccess = clearStagedOnSuccess,
                        errorMessage = if (pin != null) outcome.reason else null
                    )
                }
                is SendOutcome.Failed -> Unit
            }
        }
    }

    override fun respondToIncoming(accept: Boolean, trustSender: Boolean) {
        val req = _pendingIncoming.value
        if (req != null && accept && trustSender) {
            setDeviceTrusted(req.senderId, true)
        }
        pendingDecision?.complete(accept)
        pendingDecision = null
        _pendingIncoming.value = null
    }

    override fun cancelActiveTransfer() {
        val current = _activePortal.value ?: return
        if (current.isDemo) {
            demoJob?.cancel()
            _activePortal.value = null
            return
        }
        if (current.direction == PortalDirection.SENDING) {
            activeSendJob?.cancel()
        } else {
            transferServer.cancelSession(current.sessionId)
        }
        _activePortal.value = null
    }

    override fun dismissPortal() {
        demoJob?.cancel()
        _activePortal.value = null
    }

    override fun toggleTrustDevice(peerId: String) {
        val currentlyTrusted = _settings.value.trustedDeviceIds.contains(peerId)
        setDeviceTrusted(peerId, !currentlyTrusted)
    }

    private fun setDeviceTrusted(peerId: String, trusted: Boolean) {
        val updatedSet = if (trusted) {
            _settings.value.trustedDeviceIds + peerId
        } else {
            _settings.value.trustedDeviceIds - peerId
        }
        val updated = _settings.value.copy(trustedDeviceIds = updatedSet)
        _settings.value = updated
        settingsStore.saveSettings(updated)
        discoveryService.refreshTrustFlags()
        showBanner(if (trusted) "Appareil ajouté aux appareils de confiance (Auto-accept)" else "Appareil retiré des appareils de confiance")
    }

    override fun addManualPeer(ip: String, port: Int) {
        val cleanIp = ip.trim()
        if (cleanIp.isEmpty()) return
        scope.launch {
            val found = transferClient.probePeer(cleanIp, port)
            if (found != null) {
                discoveryService.addOrUpdateManualPeer(found)
                showBanner("Connecté à ${found.alias} ($cleanIp)")
            } else {
                showBanner("Aucun appareil Sendify trouvé sur $cleanIp:$port")
            }
        }
    }

    override fun updateAlias(alias: String) {
        val clean = alias.trim()
        if (clean.isEmpty()) return
        val updated = _settings.value.copy(deviceAlias = clean)
        _settings.value = updated
        settingsStore.saveSettings(updated)
        discoveryService.triggerScan()
        showBanner("Pseudo mis à jour : $clean")
    }

    override fun randomizeAlias() {
        val funName = FunNicknames.random(excluding = _settings.value.deviceAlias)
        updateAlias(funName)
    }

    override fun toggleDarkTheme() {
        val updated = _settings.value.copy(darkTheme = !_settings.value.darkTheme)
        _settings.value = updated
        settingsStore.saveSettings(updated)
    }

    override fun setAccentTheme(theme: AccentTheme) {
        val updated = _settings.value.copy(accentTheme = theme)
        _settings.value = updated
        settingsStore.saveSettings(updated)
    }

    override fun setRequirePin(enabled: Boolean) {
        val updated = _settings.value.copy(requirePin = enabled)
        _settings.value = updated
        settingsStore.saveSettings(updated)
        showBanner(if (enabled) "Code PIN activé (${updated.pinCode})" else "Code PIN désactivé")
    }

    override fun updatePinCode(pin: String) {
        val clean = pin.filter { it.isDigit() }.take(8)
        if (clean.length < 4) {
            showBanner("Le code PIN doit contenir au moins 4 chiffres")
            return
        }
        val updated = _settings.value.copy(pinCode = clean)
        _settings.value = updated
        settingsStore.saveSettings(updated)
        showBanner("Code PIN enregistré")
    }

    override fun openHistoryItem(item: ReceivedHistoryItem) {
        val path = item.savedPath
        if (!path.isNullOrBlank()) {
            platformBridge.openFileOrFolder(path)
        } else if (!item.textContent.isNullOrBlank()) {
            platformBridge.writeClipboardText(item.textContent)
            showBanner("Texte copié dans le presse-papiers")
        }
    }

    override fun openPath(path: String) {
        platformBridge.openFileOrFolder(path)
    }

    override fun openUrl(url: String) {
        platformBridge.openUrl(url)
    }

    override fun copyText(text: String) {
        platformBridge.writeClipboardText(text)
        showBanner("Texte copié dans le presse-papiers")
    }

    override fun dismissRecentReceived() {
        recentNoticeJob?.cancel()
        _recentReceived.value = null
    }

    override fun clearHistory() {
        _history.value = emptyList()
        settingsStore.saveHistory(emptyList())
    }

    override fun clearStatusBanner() {
        _statusBanner.value = null
    }

    override fun runPortalDemo(direction: PortalDirection) {
        demoJob?.cancel()
        platformBridge.triggerHaptic(strong = true)
        demoJob = scope.launch {
            val demoItems = listOf(
                FileManifestItem(
                    id = "demo-1",
                    name = "Vacances_4K.mp4",
                    relativePath = "Vacances_4K.mp4",
                    sizeBytes = 148L * 1024L * 1024L,
                    kind = TransferKind.FILE
                ),
                FileManifestItem(
                    id = "demo-2",
                    name = "Projet_Sendify.zip",
                    relativePath = "Projet_Sendify.zip",
                    sizeBytes = 64L * 1024L * 1024L,
                    kind = TransferKind.FILE
                )
            )
            val total = demoItems.sumOf { it.sizeBytes }
            val peerName = if (direction == PortalDirection.SENDING) "Galaxy S24 (Démo)" else "PC Bureau (Démo)"
            val peerPlatform = if (direction == PortalDirection.SENDING) DevicePlatform.ANDROID else DevicePlatform.WINDOWS

            _activePortal.value = ActivePortalTransfer(
                sessionId = "demo",
                direction = direction,
                peerAlias = peerName,
                peerPlatform = peerPlatform,
                items = demoItems,
                currentItemIndex = 0,
                currentItemName = demoItems[0].name,
                currentItemKind = TransferKind.FILE,
                bytesTransferred = 0L,
                totalBytes = total,
                speedBytesPerSec = 0L,
                phase = PortalPhase.OPENING,
                isDemo = true
            )
            delay(850)

            var transferred = 0L
            val steps = 85
            for (step in 1..steps) {
                delay(55)
                val wave = 0.65 + 0.35 * sin(step * 0.25)
                val speed = (48_000_000L * wave).toLong()
                transferred = (total * step) / steps
                val idx = if (transferred < demoItems[0].sizeBytes) 0 else 1
                _activePortal.value = ActivePortalTransfer(
                    sessionId = "demo",
                    direction = direction,
                    peerAlias = peerName,
                    peerPlatform = peerPlatform,
                    items = demoItems,
                    currentItemIndex = idx,
                    currentItemName = demoItems[idx].name,
                    currentItemKind = TransferKind.FILE,
                    bytesTransferred = transferred,
                    totalBytes = total,
                    speedBytesPerSec = speed,
                    phase = PortalPhase.TRANSFERRING,
                    isDemo = true
                )
            }

            _activePortal.value = ActivePortalTransfer(
                sessionId = "demo",
                direction = direction,
                peerAlias = peerName,
                peerPlatform = peerPlatform,
                items = demoItems,
                currentItemIndex = 1,
                currentItemName = demoItems[1].name,
                currentItemKind = TransferKind.FILE,
                bytesTransferred = total,
                totalBytes = total,
                speedBytesPerSec = 0L,
                phase = PortalPhase.COMPLETED,
                isDemo = true
            )
            platformBridge.triggerHaptic(strong = true)
        }
    }

    private fun appendHistory(item: ReceivedHistoryItem) {
        val updated = listOf(item) + _history.value
        _history.value = updated.take(100)
        settingsStore.saveHistory(_history.value)
    }

    private fun showRecentReceivedNotice(notice: RecentReceivedNotice) {
        recentNoticeJob?.cancel()
        _recentReceived.value = notice
        recentNoticeJob = scope.launch {
            delay(5_500)
            if (_recentReceived.value?.id == notice.id) {
                _recentReceived.value = null
            }
        }
    }

    private fun showBanner(msg: String) {
        _statusBanner.value = msg
        scope.launch {
            delay(3_200)
            if (_statusBanner.value == msg) {
                _statusBanner.value = null
            }
        }
    }
}
