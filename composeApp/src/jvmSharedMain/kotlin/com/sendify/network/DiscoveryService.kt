package com.sendify.network

import com.sendify.model.DevicePlatform
import com.sendify.model.DiscoveryPacket
import com.sendify.model.PeerDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap

class DiscoveryService(
    private val scope: CoroutineScope,
    private val localDeviceIdProvider: () -> String,
    private val localAliasProvider: () -> String,
    private val localPlatform: DevicePlatform,
    private val serverPortProvider: () -> Int,
    private val trustedIdsProvider: () -> Set<String>
) {
    companion object {
        const val MULTICAST_GROUP = "224.0.0.167"
        const val DISCOVERY_PORT = 53318
        private const val PEER_TTL_MS = 14_000L
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val peersMap = ConcurrentHashMap<String, PeerDevice>()
    private val _peers = MutableStateFlow<List<PeerDevice>>(emptyList())
    val peers: StateFlow<List<PeerDevice>> = _peers.asStateFlow()

    private var listenerJob: Job? = null
    private var heartbeatJob: Job? = null
    private var multicastSocket: MulticastSocket? = null

    fun start() {
        stop()
        listenerJob = scope.launch(Dispatchers.IO) {
            runListenerLoop()
        }
        heartbeatJob = scope.launch(Dispatchers.IO) {
            delay(250)
            broadcastAnnouncement(announce = true)
            while (isActive) {
                delay(3_000)
                broadcastAnnouncement(announce = true)
                pruneStalePeers()
            }
        }
    }

    fun stop() {
        listenerJob?.cancel()
        heartbeatJob?.cancel()
        try {
            multicastSocket?.close()
        } catch (_: Exception) {
        }
        multicastSocket = null
    }

    fun triggerScan() {
        scope.launch(Dispatchers.IO) {
            broadcastAnnouncement(announce = true)
        }
    }

    fun addOrUpdateManualPeer(peer: PeerDevice) {
        val trusted = trustedIdsProvider().contains(peer.id)
        peersMap[peer.id] = peer.copy(lastSeenMs = System.currentTimeMillis(), isTrusted = trusted)
        emitPeers()
    }

    fun refreshTrustFlags() {
        val trusted = trustedIdsProvider()
        peersMap.keys.forEach { id ->
            peersMap[id]?.let { existing ->
                peersMap[id] = existing.copy(isTrusted = trusted.contains(id))
            }
        }
        emitPeers()
    }

    fun getLocalIpAddresses(): List<String> {
        val ips = mutableListOf<String>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        addr.hostAddress?.let { ips.add(it) }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return ips.distinct()
    }

    private fun runListenerLoop() {
        try {
            val socket = MulticastSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(DISCOVERY_PORT))
                soTimeout = 2_000
            }
            multicastSocket = socket

            val group = InetAddress.getByName(MULTICAST_GROUP)
            try {
                val interfaces = NetworkInterface.getNetworkInterfaces()
                while (interfaces.hasMoreElements()) {
                    val iface = interfaces.nextElement()
                    if (iface.isUp && !iface.isLoopback && iface.supportsMulticast()) {
                        try {
                            socket.joinGroup(InetSocketAddress(group, DISCOVERY_PORT), iface)
                        } catch (_: Exception) {
                        }
                    }
                }
            } catch (_: Exception) {
                try {
                    @Suppress("DEPRECATION")
                    socket.joinGroup(group)
                } catch (_: Exception) {
                }
            }

            val buffer = ByteArray(4096)
            while (scope.isActive && !socket.isClosed) {
                try {
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket.receive(packet)
                    val payload = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    val senderIp = packet.address.hostAddress ?: continue
                    handlePacket(payload, senderIp)
                } catch (_: java.net.SocketTimeoutException) {
                    // Normal timeout to check cancellation
                } catch (_: Exception) {
                    if (socket.isClosed) break
                }
            }
        } catch (_: Exception) {
            // Fallback: socket could not bind (e.g., another instance on same machine)
        }
    }

    private fun handlePacket(payload: String, senderIp: String) {
        val msg = try {
            json.decodeFromString<DiscoveryPacket>(payload)
        } catch (_: Exception) {
            return
        }
        if (msg.app != "Sendify") return
        if (msg.id == localDeviceIdProvider()) return

        val trusted = trustedIdsProvider().contains(msg.id)
        peersMap[msg.id] = PeerDevice(
            id = msg.id,
            alias = msg.alias,
            platform = msg.platform,
            ip = senderIp,
            port = msg.port,
            lastSeenMs = System.currentTimeMillis(),
            isTrusted = trusted
        )
        emitPeers()

        if (msg.announce) {
            scope.launch(Dispatchers.IO) {
                sendDirectResponse(senderIp)
            }
        }
    }

    private fun broadcastAnnouncement(announce: Boolean) {
        val packetObj = DiscoveryPacket(
            id = localDeviceIdProvider(),
            alias = localAliasProvider(),
            platform = localPlatform,
            port = serverPortProvider(),
            announce = announce
        )
        val data = json.encodeToString(packetObj).toByteArray(Charsets.UTF_8)

        try {
            DatagramSocket().use { socket ->
                socket.broadcast = true

                // 1. Multicast group
                try {
                    val group = InetAddress.getByName(MULTICAST_GROUP)
                    socket.send(DatagramPacket(data, data.size, group, DISCOVERY_PORT))
                } catch (_: Exception) {
                }

                // 2. Global broadcast
                try {
                    val bcast = InetAddress.getByName("255.255.255.255")
                    socket.send(DatagramPacket(data, data.size, bcast, DISCOVERY_PORT))
                } catch (_: Exception) {
                }

                // 3. Per-interface subnet broadcasts
                try {
                    val interfaces = NetworkInterface.getNetworkInterfaces()
                    while (interfaces.hasMoreElements()) {
                        val iface = interfaces.nextElement()
                        if (!iface.isUp || iface.isLoopback) continue
                        for (ifaceAddr in iface.interfaceAddresses) {
                            val broadcast = ifaceAddr.broadcast ?: continue
                            try {
                                socket.send(DatagramPacket(data, data.size, broadcast, DISCOVERY_PORT))
                            } catch (_: Exception) {
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun sendDirectResponse(targetIp: String) {
        val packetObj = DiscoveryPacket(
            id = localDeviceIdProvider(),
            alias = localAliasProvider(),
            platform = localPlatform,
            port = serverPortProvider(),
            announce = false
        )
        val data = json.encodeToString(packetObj).toByteArray(Charsets.UTF_8)
        try {
            DatagramSocket().use { socket ->
                val addr = InetAddress.getByName(targetIp)
                socket.send(DatagramPacket(data, data.size, addr, DISCOVERY_PORT))
            }
        } catch (_: Exception) {
        }
    }

    private fun pruneStalePeers() {
        val now = System.currentTimeMillis()
        var changed = false
        val iterator = peersMap.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (now - entry.value.lastSeenMs > PEER_TTL_MS) {
                iterator.remove()
                changed = true
            }
        }
        if (changed) emitPeers()
    }

    private fun emitPeers() {
        _peers.value = peersMap.values.sortedWith(
            compareByDescending<PeerDevice> { it.isTrusted }.thenBy { it.alias.lowercase() }
        )
    }
}
