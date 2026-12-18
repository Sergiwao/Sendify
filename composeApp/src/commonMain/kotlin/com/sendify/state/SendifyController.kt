package com.sendify.state

import com.sendify.model.AccentTheme
import com.sendify.model.ActivePortalTransfer
import com.sendify.model.AppSettings
import com.sendify.model.IncomingTransferRequest
import com.sendify.model.OutgoingPayload
import com.sendify.model.PeerDevice
import com.sendify.model.PendingPinChallenge
import com.sendify.model.PortalDirection
import com.sendify.model.ReceivedHistoryItem
import com.sendify.model.RecentReceivedNotice
import kotlinx.coroutines.flow.StateFlow

interface SendifyController {
    val settings: StateFlow<AppSettings>
    val peers: StateFlow<List<PeerDevice>>
    val localIps: StateFlow<List<String>>
    val serverPort: StateFlow<Int>
    val stagedPayloads: StateFlow<List<OutgoingPayload>>
    val activePortal: StateFlow<ActivePortalTransfer?>
    val pendingIncoming: StateFlow<IncomingTransferRequest?>
    val pendingPinChallenge: StateFlow<PendingPinChallenge?>
    val history: StateFlow<List<ReceivedHistoryItem>>
    val statusBanner: StateFlow<String?>
    val recentReceived: StateFlow<RecentReceivedNotice?>
    val isDraggingFiles: StateFlow<Boolean>

    fun start()
    fun stop()
    fun refreshDiscovery()

    fun setDraggingFiles(dragging: Boolean)

    fun pickFiles()
    fun pickFolder()
    fun pickDownloadDirectory()
    fun stageExternalPayloads(payloads: List<OutgoingPayload>)
    fun stageText(text: String)
    fun stageClipboard()
    fun removeStagedPayload(id: String)
    fun clearStagedPayloads()

    fun sendStagedToPeer(peer: PeerDevice)
    fun sendClipboardToPeer(peer: PeerDevice)
    fun submitPin(pin: String)
    fun dismissPinChallenge()

    fun respondToIncoming(accept: Boolean, trustSender: Boolean)
    fun cancelActiveTransfer()
    fun dismissPortal()

    fun toggleTrustDevice(peerId: String)
    fun addManualPeer(ip: String, port: Int = 53318)

    fun updateAlias(alias: String)
    fun randomizeAlias()
    fun toggleDarkTheme()
    fun setAccentTheme(theme: AccentTheme)
    fun setRequirePin(enabled: Boolean)
    fun updatePinCode(pin: String)

    fun openHistoryItem(item: ReceivedHistoryItem)
    fun openPath(path: String)
    fun openUrl(url: String)
    fun copyText(text: String)
    fun dismissRecentReceived()
    fun clearHistory()
    fun clearStatusBanner()

    fun runPortalDemo(direction: PortalDirection)
}
