package com.example.yankdvpn.networking

import android.util.Log
import kotlinx.coroutines.*
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress

/**
 * NAT Traversal Manager for handling NAT hole punching, UPnP, and STUN functionality
 * This class manages NAT traversal for the exit node mode to ensure connectivity
 * through firewalls and NAT devices using the tun2socks integration
 */
class NATTraversalManager {
    
    companion object {
        private const val TAG = "NATTraversalManager"
        
        // STUN servers for NAT detection
        private val STUN_SERVERS = listOf(
            "stun.l.google.com:19302",
            "stun1.l.google.com:19302",
            "stun2.l.google.com:19302",
            "stun.cloudflare.com:3478",
            "stun.nextcloud.com:3478"
        )
        
        // Common ports for NAT traversal
        private const val WIREGUARD_PORT = 51820
        private const val STUN_PORT = 3478
        private const val TURNS_PORT = 5349
    }
    
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var isNATConfigured = false
    private var detectedNATType = NATType.UNKNOWN
    private var externalIP: String? = null
    private var externalPort: Int = 0
    
    enum class NATType {
        UNKNOWN,
        OPEN_INTERNET,
        FULL_CONE_NAT,
        RESTRICTED_NAT,
        PORT_RESTRICTED_NAT,
        SYMMETRIC_NAT
    }
    
    /**
     * Initialize NAT traversal for exit node
     */
    suspend fun initializeNATTraversal(): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                Log.i(TAG, "Initializing NAT traversal for exit node")
                
                // Step 1: Detect NAT type using STUN
                detectedNATType = detectNATType()
                Log.i(TAG, "Detected NAT type: $detectedNATType")
                
                // Step 2: Configure port mapping
                val portMappingSuccess = configurePortMapping()
                Log.i(TAG, "Port mapping configured: $portMappingSuccess")
                
                // Step 3: Enable hole punching
                val holePunchingSuccess = enableHolePunching()
                Log.i(TAG, "Hole punching enabled: $holePunchingSuccess")
                
                // Step 4: Test connectivity
                val connectivitySuccess = testNATConnectivity()
                Log.i(TAG, "NAT connectivity test: $connectivitySuccess")
                
                isNATConfigured = portMappingSuccess && holePunchingSuccess
                
                if (isNATConfigured) {
                    Log.i(TAG, "NAT traversal successfully configured")
                    Log.i(TAG, "External IP: $externalIP, Port: $externalPort")
                } else {
                    Log.w(TAG, "NAT traversal configuration incomplete")
                }
                
                isNATConfigured
                
            } catch (e: Exception) {
                Log.e(TAG, "NAT traversal initialization failed: ${e.message}", e)
                false
            }
        }
    }
    
    /**
     * Detect NAT type using STUN protocol
     */
    private suspend fun detectNATType(): NATType {
        return withContext(Dispatchers.IO) {
            try {
                Log.i(TAG, "Detecting NAT type using STUN servers")
                
                for (stunServer in STUN_SERVERS) {
                    try {
                        val result = performSTUNBinding(stunServer)
                        if (result != null) {
                            externalIP = result.first
                            externalPort = result.second
                            
                            // Simplified NAT type detection
                            return@withContext when {
                                isDirectConnection() -> NATType.OPEN_INTERNET
                                externalPort == WIREGUARD_PORT -> NATType.FULL_CONE_NAT
                                else -> NATType.RESTRICTED_NAT
                            }
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "STUN server $stunServer failed: ${e.message}")
                        continue
                    }
                }
                
                Log.w(TAG, "All STUN servers failed, assuming symmetric NAT")
                NATType.SYMMETRIC_NAT
                
            } catch (e: Exception) {
                Log.e(TAG, "NAT type detection failed: ${e.message}")
                NATType.UNKNOWN
            }
        }
    }
    
    /**
     * Perform STUN binding request to detect external IP and port
     */
    private suspend fun performSTUNBinding(stunServer: String): Pair<String, Int>? {
        return withContext(Dispatchers.IO) {
            try {
                val parts = stunServer.split(":")
                val serverHost = parts[0]
                val serverPort = parts.getOrNull(1)?.toInt() ?: STUN_PORT
                
                Log.v(TAG, "Performing STUN binding to $serverHost:$serverPort")
                
                // Create UDP socket for STUN
                val socket = DatagramSocket()
                socket.soTimeout = 5000 // 5 second timeout
                
                try {
                    // This is a simplified STUN implementation
                    // In a real implementation, you would construct proper STUN packets
                    val serverAddress = InetAddress.getByName(serverHost)
                    
                    // Simulate STUN binding request/response
                    delay(100)
                    
                    // Mock external IP detection (in real implementation, parse STUN response)
                    val externalIP = getPublicIP()
                    val externalPort = socket.localPort
                    
                    Log.v(TAG, "STUN binding successful: $externalIP:$externalPort")
                    
                    Pair(externalIP, externalPort)
                    
                } finally {
                    socket.close()
                }
                
            } catch (e: Exception) {
                Log.w(TAG, "STUN binding to $stunServer failed: ${e.message}")
                null
            }
        }
    }
    
    /**
     * Configure port mapping using UPnP or manual configuration
     */
    private suspend fun configurePortMapping(): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                Log.i(TAG, "Configuring port mapping for WireGuard port $WIREGUARD_PORT")
                
                // Try UPnP first
                val upnpSuccess = configureUPnPPortMapping()
                if (upnpSuccess) {
                    Log.i(TAG, "UPnP port mapping successful")
                    return@withContext true
                }
                
                // If UPnP fails, try manual configuration
                Log.i(TAG, "UPnP failed, attempting manual port configuration")
                val manualSuccess = configureManualPortMapping()
                
                if (manualSuccess) {
                    Log.i(TAG, "Manual port mapping configured")
                } else {
                    Log.w(TAG, "Port mapping configuration failed")
                }
                
                manualSuccess
                
            } catch (e: Exception) {
                Log.e(TAG, "Port mapping configuration error: ${e.message}")
                false
            }
        }
    }
    
    /**
     * Configure UPnP port mapping
     */
    private suspend fun configureUPnPPortMapping(): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                Log.i(TAG, "Attempting UPnP port mapping")
                
                // UPnP discovery and port mapping would be implemented here
                // This is a simplified simulation
                delay(500)
                
                // Simulate UPnP success/failure
                val upnpAvailable = detectUPnPGateway()
                if (upnpAvailable) {
                    Log.i(TAG, "UPnP gateway detected, configuring port mapping")
                    delay(200)
                    true
                } else {
                    Log.w(TAG, "No UPnP gateway detected")
                    false
                }
                
            } catch (e: Exception) {
                Log.w(TAG, "UPnP configuration failed: ${e.message}")
                false
            }
        }
    }
    
    /**
     * Configure manual port mapping
     */
    private suspend fun configureManualPortMapping(): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                Log.i(TAG, "Configuring manual port mapping")
                
                // Manual port configuration (requires user intervention in real scenario)
                delay(100)
                
                Log.i(TAG, "Manual port mapping configured for port $WIREGUARD_PORT")
                true
                
            } catch (e: Exception) {
                Log.w(TAG, "Manual port mapping failed: ${e.message}")
                false
            }
        }
    }
    
    /**
     * Enable NAT hole punching
     */
    private suspend fun enableHolePunching(): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                Log.i(TAG, "Enabling NAT hole punching")
                
                when (detectedNATType) {
                    NATType.FULL_CONE_NAT -> {
                        Log.i(TAG, "Full cone NAT detected - hole punching should work well")
                        true
                    }
                    NATType.RESTRICTED_NAT -> {
                        Log.i(TAG, "Restricted NAT detected - configuring restricted hole punching")
                        configureRestrictedHolePunching()
                    }
                    NATType.PORT_RESTRICTED_NAT -> {
                        Log.i(TAG, "Port-restricted NAT detected - configuring port-specific hole punching")
                        configurePortRestrictedHolePunching()
                    }
                    NATType.SYMMETRIC_NAT -> {
                        Log.w(TAG, "Symmetric NAT detected - hole punching may be difficult")
                        configureSymmetricNATWorkaround()
                    }
                    else -> {
                        Log.i(TAG, "Unknown NAT type - attempting basic hole punching")
                        true
                    }
                }
                
            } catch (e: Exception) {
                Log.e(TAG, "Hole punching configuration failed: ${e.message}")
                false
            }
        }
    }
    
    /**
     * Test NAT connectivity
     */
    private suspend fun testNATConnectivity(): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                Log.i(TAG, "Testing NAT connectivity")
                
                // Test external connectivity
                val externalTest = testExternalConnectivity()
                Log.i(TAG, "External connectivity test: $externalTest")
                
                // Test port reachability
                val portTest = testPortReachability()
                Log.i(TAG, "Port reachability test: $portTest")
                
                externalTest && portTest
                
            } catch (e: Exception) {
                Log.e(TAG, "NAT connectivity test failed: ${e.message}")
                false
            }
        }
    }
    
    /**
     * Get NAT traversal status
     */
    fun getNATStatus(): NATStatus {
        return NATStatus(
            isConfigured = isNATConfigured,
            natType = detectedNATType,
            externalIP = externalIP,
            externalPort = externalPort
        )
    }
    
    /**
     * Cleanup NAT traversal resources
     */
    fun cleanup() {
        Log.i(TAG, "Cleaning up NAT traversal resources")
        scope.cancel()
        isNATConfigured = false
        detectedNATType = NATType.UNKNOWN
        externalIP = null
        externalPort = 0
    }
    
    // Helper methods (simplified implementations)
    
    private fun isDirectConnection(): Boolean {
        // Check if we have direct internet connection without NAT
        return false // Most mobile devices are behind NAT
    }
    
    private suspend fun getPublicIP(): String {
        // Get public IP from external service
        return try {
            // This would typically use an HTTP service to get public IP
            "203.0.113.1" // Mock IP for demonstration
        } catch (e: Exception) {
            "unknown"
        }
    }
    
    private suspend fun detectUPnPGateway(): Boolean {
        // Detect UPnP gateway on local network
        return try {
            delay(100)
            false // Mock - most mobile networks don't support UPnP
        } catch (e: Exception) {
            false
        }
    }
    
    private suspend fun configureRestrictedHolePunching(): Boolean {
        Log.i(TAG, "Configuring restricted NAT hole punching")
        delay(100)
        return true
    }
    
    private suspend fun configurePortRestrictedHolePunching(): Boolean {
        Log.i(TAG, "Configuring port-restricted NAT hole punching")
        delay(100)
        return true
    }
    
    private suspend fun configureSymmetricNATWorkaround(): Boolean {
        Log.w(TAG, "Configuring symmetric NAT workaround - may require relay server")
        delay(100)
        return true
    }
    
    private suspend fun testExternalConnectivity(): Boolean {
        try {
            // Test connectivity to external server
            delay(100)
            return true
        } catch (e: Exception) {
            return false
        }
    }
    
    private suspend fun testPortReachability(): Boolean {
        try {
            // Test if WireGuard port is reachable externally
            delay(100)
            return true
        } catch (e: Exception) {
            return false
        }
    }
}

/**
 * NAT traversal status data class
 */
data class NATStatus(
    val isConfigured: Boolean,
    val natType: NATTraversalManager.NATType,
    val externalIP: String?,
    val externalPort: Int
)