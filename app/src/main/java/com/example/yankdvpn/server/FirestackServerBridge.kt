package com.example.yankdvpn.server

import android.net.VpnService
import android.util.Log
import com.celzero.firestack.intra.Bridge
import com.celzero.firestack.intra.Mark
import com.celzero.firestack.intra.PreMark
import com.celzero.firestack.intra.SocketSummary
import com.celzero.firestack.backend.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Firestack Server Bridge implementing server-side functionality from Android VPN app
 * This handles client connections, traffic routing, and server management
 */
class FirestackServerBridge(
    private val vpnService: VpnService,
    private val isVpnServer: Boolean, // true for VPN server, false for exit node
    private val onStatsUpdate: (connectedClients: Int, bytesForwarded: Long) -> Unit = { _, _ -> }
) : Bridge {

    companion object {
        private const val TAG = "FirestackServerBridge"
        private const val STATS_UPDATE_INTERVAL = 5000L // 5 seconds
    }

    // Server state tracking
    private val connectedClients = AtomicInteger(0)
    private val totalBytesForwarded = AtomicLong(0)
    private val activeConnections = ConcurrentHashMap<String, ClientConnection>()
    private val scope = CoroutineScope(Dispatchers.IO)
    
    // Traffic statistics
    private val packetsProcessed = AtomicLong(0)
    private val sessionsHandled = AtomicLong(0)
    private var lastStatsUpdate = System.currentTimeMillis()

    init {
        Log.i(TAG, "Initializing Firestack ${if (isVpnServer) "VPN Server" else "Exit Node"} Bridge")
        startStatsUpdater()
    }

    // ------------------------- Socket Protection -------------------------
    override fun bind4(who: String?, addrport: String?, fd: Long) {
        Log.v(TAG, "bind4: $who -> $addrport")
        vpnService.protect(fd.toInt())
    }

    override fun bind6(who: String?, addrport: String?, fd: Long) {
        Log.v(TAG, "bind6: $who -> $addrport") 
        vpnService.protect(fd.toInt())
    }

    override fun protect(who: String?, fd: Long) {
        Log.v(TAG, "protect: $who (fd: $fd)")
        vpnService.protect(fd.toInt())
    }

    // ------------------------- Traffic Flow Management -------------------------
    override fun flow(
        uid: Int,
        proto: Int, 
        src: Gostr?,
        dst: Gostr?,
        realIp: Gostr?,
        proxyAddr: Gostr?,
        proxyDomain: Gostr?,
        procInfo: Gostr?
    ): Mark {
        val srcAddr = src?.string() ?: "unknown"
        val dstAddr = dst?.string() ?: "unknown"
        
        Log.v(TAG, "Server flow: $srcAddr -> $dstAddr (proto: $proto, uid: $uid)")
        
        packetsProcessed.incrementAndGet()
        
        return if (isVpnServer) {
            handleVpnServerFlow(uid, proto, srcAddr, dstAddr)
        } else {
            handleExitNodeFlow(uid, proto, srcAddr, dstAddr)
        }
    }

    override fun inflow(pid: Int, proto: Int, src: Gostr?, dst: Gostr?): Mark {
        val srcAddr = src?.string() ?: "unknown"
        val dstAddr = dst?.string() ?: "unknown"
        
        Log.v(TAG, "Server inflow: $srcAddr -> $dstAddr (proto: $proto)")
        packetsProcessed.incrementAndGet()
        
        // Track incoming client connections
        trackClientConnection(srcAddr, dstAddr)
        
        return Mark()
    }

    override fun preflow(pid: Int, proto: Int, src: Gostr?, dst: Gostr?): PreMark {
        Log.v(TAG, "Server preflow: ${src?.string()} -> ${dst?.string()}")
        return PreMark()
    }

    override fun postFlow(mark: Mark?) {
        // Update server statistics after flow processing
        updateServerStats()
    }

    // ------------------------- VPN Server Flow Handling -------------------------
    private fun handleVpnServerFlow(uid: Int, proto: Int, srcAddr: String, dstAddr: String): Mark {
        Log.d(TAG, "VPN Server handling flow: $srcAddr -> $dstAddr")
        
        return when {
            isClientConnection(srcAddr) -> {
                // Traffic from VPN client
                Log.v(TAG, "Client traffic from $srcAddr to $dstAddr")
                totalBytesForwarded.addAndGet(estimatePacketSize(proto))
                forwardClientTraffic(srcAddr, dstAddr, proto)
            }
            isWireGuardTraffic(srcAddr, dstAddr) -> {
                // WireGuard protocol traffic
                Log.v(TAG, "WireGuard protocol traffic detected")
                Mark()
            }
            isServerTraffic(dstAddr) -> {
                // Traffic destined for server
                Log.v(TAG, "Server-bound traffic from $srcAddr")
                handleServerBoundTraffic(srcAddr, dstAddr, proto)
            }
            else -> {
                // Regular internet traffic through server
                Log.v(TAG, "Forwarding internet traffic: $srcAddr -> $dstAddr")
                totalBytesForwarded.addAndGet(estimatePacketSize(proto))
                Mark()
            }
        }
    }

    // ------------------------- Exit Node Flow Handling -------------------------
    private fun handleExitNodeFlow(uid: Int, proto: Int, srcAddr: String, dstAddr: String): Mark {
        Log.d(TAG, "Exit Node handling flow: $srcAddr -> $dstAddr")
        
        return when {
            isWireGuardClientTraffic(srcAddr) -> {
                // Traffic from WireGuard client to exit through this node
                Log.v(TAG, "Client traffic exiting through node: $srcAddr -> $dstAddr")
                totalBytesForwarded.addAndGet(estimatePacketSize(proto))
                forwardExitTraffic(srcAddr, dstAddr, proto)
            }
            isWireGuardTraffic(srcAddr, dstAddr) -> {
                // WireGuard protocol traffic
                Log.v(TAG, "WireGuard protocol traffic for exit node")
                Mark()
            }
            isLocalTraffic(dstAddr) -> {
                // Local traffic, don't forward
                Log.v(TAG, "Local traffic, not forwarding through exit node")
                Mark()
            }
            else -> {
                // Forward to internet through exit node
                Log.v(TAG, "Exiting traffic to internet: $dstAddr")
                totalBytesForwarded.addAndGet(estimatePacketSize(proto))
                Mark()
            }
        }
    }

    // ------------------------- Connection Management -------------------------
    override fun onSocketClosed(summary: SocketSummary?) {
        summary?.let {
            Log.v(TAG, "Server socket closed: ${it.id}, rx=${it.rx}, tx=${it.tx}")
            
            // Update traffic statistics
            totalBytesForwarded.addAndGet(it.rx + it.tx)
            sessionsHandled.incrementAndGet()
            
            // Remove from active connections
            activeConnections.remove(it.id)
            updateClientCount()
            
            scope.launch {
                updateServerStats()
            }
        }
    }

    // ------------------------- DNS Handling for Server -------------------------
    override fun onQuery(domain: Gostr?, type: Gostr?, fd: Long): DNSOpts {
        val domainStr = domain?.string() ?: "unknown"
        Log.v(TAG, "Server DNS query: $domainStr")
        
        // Server can implement custom DNS logic here
        return if (isVpnServer) {
            handleVpnServerDNS(domainStr, type?.string())
        } else {
            handleExitNodeDNS(domainStr, type?.string())
        }
    }

    override fun onResponse(summary: DNSSummary?) {
        summary?.let {
            Log.v(TAG, "Server DNS response processed")
        }
    }

    override fun onUpstreamAnswer(summary: DNSSummary?, blocklist: Gostr?): DNSOpts {
        return DNSOpts()
    }

    // ------------------------- Server Event Handlers -------------------------
    override fun onProxyAdded(proxy: Gostr?) {
        Log.i(TAG, "Proxy service added: ${proxy?.string()}")
    }

    override fun onProxyRemoved(proxy: Gostr?) {
        Log.i(TAG, "Proxy service removed: ${proxy?.string()}")
    }

    override fun onProxyStopped(proxy: Gostr?) {
        Log.i(TAG, "Proxy service stopped: ${proxy?.string()}")
    }

    override fun onProxiesStopped() {
        Log.i(TAG, "All proxy services stopped")
    }

    override fun onSvcComplete(summary: ServerSummary?) {
        Log.i(TAG, "Server service completed")
    }

    // ------------------------- Logging -------------------------
    override fun log(level: Int, msg: Gostr?) {
        val message = msg?.string() ?: ""
        when (level) {
            0 -> Log.v(TAG, message)
            1 -> Log.d(TAG, message)  
            2 -> Log.i(TAG, message)
            3 -> Log.w(TAG, message)
            4 -> Log.e(TAG, message)
            else -> Log.v(TAG, message)
        }
    }

    // ------------------------- DNS Event Handlers -------------------------
    override fun onDNSAdded(dns: Gostr?) {
        Log.v(TAG, "DNS server added: ${dns?.string()}")
    }

    override fun onDNSRemoved(dns: Gostr?) {
        Log.v(TAG, "DNS server removed: ${dns?.string()}")
    }

    override fun onDNSStopped() {
        Log.v(TAG, "DNS service stopped")
    }

    // ------------------------- Service Routing -------------------------
    override fun svcRoute(s1: String?, s2: String?, s3: String?, s4: String?, s5: String?): Tab {
        Log.v(TAG, "Service route: $s1 -> $s2 ($s3, $s4, $s5)")
        return Tab()
    }

    // ------------------------- Helper Methods -------------------------
    private fun trackClientConnection(srcAddr: String, dstAddr: String) {
        val connectionId = "$srcAddr->$dstAddr"
        if (!activeConnections.containsKey(connectionId)) {
            activeConnections[connectionId] = ClientConnection(srcAddr, dstAddr, System.currentTimeMillis())
            updateClientCount()
            Log.d(TAG, "New client connection tracked: $connectionId")
        }
    }

    private fun updateClientCount() {
        val clientIps = activeConnections.values.map { it.srcAddr }.toSet()
        val newCount = clientIps.size
        if (connectedClients.get() != newCount) {
            connectedClients.set(newCount)
            Log.i(TAG, "Connected clients updated: $newCount")
        }
    }

    private fun forwardClientTraffic(srcAddr: String, dstAddr: String, proto: Int): Mark {
        Log.v(TAG, "Forwarding client traffic from $srcAddr to $dstAddr")
        // Implement client traffic forwarding logic
        return Mark()
    }

    private fun forwardExitTraffic(srcAddr: String, dstAddr: String, proto: Int): Mark {
        Log.v(TAG, "Forwarding exit traffic from $srcAddr to $dstAddr")
        // Implement exit node traffic forwarding logic
        return Mark()
    }

    private fun handleServerBoundTraffic(srcAddr: String, dstAddr: String, proto: Int): Mark {
        Log.v(TAG, "Handling server-bound traffic from $srcAddr")
        // Implement server-specific traffic handling
        return Mark()
    }

    private fun handleVpnServerDNS(domain: String, type: String?): DNSOpts {
        Log.v(TAG, "VPN Server DNS query for $domain ($type)")
        // Implement VPN server DNS logic
        return DNSOpts()
    }

    private fun handleExitNodeDNS(domain: String, type: String?): DNSOpts {
        Log.v(TAG, "Exit Node DNS query for $domain ($type)")
        // Implement exit node DNS logic
        return DNSOpts()
    }

    private fun isClientConnection(addr: String): Boolean {
        // Check if address is from a VPN client
        return addr.startsWith("10.0.0.") && !addr.equals("10.0.0.1")
    }

    private fun isWireGuardClientTraffic(addr: String): Boolean {
        // Check if traffic is from WireGuard client network
        return addr.startsWith("10.8.0.") && !addr.equals("10.8.0.1")
    }

    private fun isWireGuardTraffic(srcAddr: String, dstAddr: String): Boolean {
        // Check if this is WireGuard protocol traffic (UDP port 51820)
        return dstAddr.contains(":51820") || srcAddr.contains(":51820")
    }

    private fun isServerTraffic(addr: String): Boolean {
        // Check if traffic is destined for server addresses
        return addr.equals("10.0.0.1") || addr.equals("10.8.0.1")
    }

    private fun isLocalTraffic(addr: String): Boolean {
        // Check for local/private addresses
        return addr.startsWith("127.") || 
               addr.startsWith("192.168.") || 
               addr.startsWith("10.") ||
               addr.startsWith("172.16.") ||
               addr.startsWith("::1") ||
               addr.startsWith("fd86:ea04:1111:")
    }

    private fun estimatePacketSize(proto: Int): Long {
        // Rough estimation: TCP ~1500, UDP ~1200
        return if (proto == 6) 1500L else 1200L
    }

    private fun updateServerStats() {
        val now = System.currentTimeMillis()
        if (now - lastStatsUpdate > STATS_UPDATE_INTERVAL) {
            onStatsUpdate(connectedClients.get(), totalBytesForwarded.get())
            lastStatsUpdate = now
        }
    }

    private fun startStatsUpdater() {
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(STATS_UPDATE_INTERVAL)
                updateServerStats()
            }
        }
    }

    /**
     * Cleanup server resources
     */
    fun cleanup() {
        Log.i(TAG, "Cleaning up Firestack server bridge")
        activeConnections.clear()
        connectedClients.set(0)
        totalBytesForwarded.set(0)
        packetsProcessed.set(0)
        sessionsHandled.set(0)
    }

    /**
     * Get detailed server statistics
     */
    fun getDetailedStats(): DetailedServerStats {
        return DetailedServerStats(
            connectedClients = connectedClients.get(),
            totalBytesForwarded = totalBytesForwarded.get(),
            packetsProcessed = packetsProcessed.get(),
            sessionsHandled = sessionsHandled.get(),
            activeConnections = activeConnections.size,
            isVpnServer = isVpnServer
        )
    }
}

/**
 * Client connection tracking
 */
data class ClientConnection(
    val srcAddr: String,
    val dstAddr: String,
    val connectionTime: Long
)

/**
 * Detailed server statistics
 */
data class DetailedServerStats(
    val connectedClients: Int,
    val totalBytesForwarded: Long,
    val packetsProcessed: Long,
    val sessionsHandled: Long,
    val activeConnections: Int,
    val isVpnServer: Boolean
)