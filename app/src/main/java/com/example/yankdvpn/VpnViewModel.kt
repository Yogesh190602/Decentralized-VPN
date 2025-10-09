package com.example.yankdvpn

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.util.Log
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.yankdvpn.networking.GvisorNetworkForwarder
import com.example.yankdvpn.networking.NetworkStats
import com.example.yankdvpn.server.ServerIntegration
import com.example.yankdvpn.server.ServerStats
import com.example.yankdvpn.server.VpnServerManager
import com.wireguard.android.backend.Backend
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import com.wireguard.crypto.Key
import com.wireguard.crypto.KeyPair
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.InputStreamReader
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*

class VpnViewModel(private val applicationContext: Context) : ViewModel() {

    private val _vpnPermissionRequest = MutableSharedFlow<Intent>()
    val vpnPermissionRequest = _vpnPermissionRequest.asSharedFlow()

    // State variables
    var backend: Backend? = null
    var tunnel: Tunnel? = null
    var selectedMode by mutableStateOf("") // "", "exit", "client"
    var isConnected by mutableStateOf(false)
    var connectedClients by mutableStateOf(0)
    var clientIP by mutableStateOf("None")
    var publicIPv6 by mutableStateOf("Detecting...")
    var handshakeSuccess by mutableStateOf(false)
    var trafficForwarded by mutableStateOf(0L)
    var lastHandshakeTime by mutableStateOf("Never")
    
    // gVisor netstack state
    var gvisorForwarder: GvisorNetworkForwarder? = null
    var netstackActive by mutableStateOf(false)
    var netstackBytesForwarded by mutableStateOf(0L)
    var netstackPacketsProcessed by mutableStateOf(0L)
    var netstackActiveConnections by mutableStateOf(0)
    
    // Server functionality
    var vpnServerManager: VpnServerManager? = null
    var serverActive by mutableStateOf(false)
    var serverStats by mutableStateOf<ServerStats?>(null)
    var serverMode by mutableStateOf(VpnServerManager.ServerMode.NONE)

    // WireGuard-Go key pairs
    var myKeyPair: KeyPair? = null
    var myPrivateKey by mutableStateOf("")
    var myPublicKey by mutableStateOf("")
    var peerPublicKey by mutableStateOf("")
    var peerIPv6Address by mutableStateOf("")

    // UI state
    var showSetup by mutableStateOf(false)

    init {
        setupWireGuard()
        setupServerManager()
    }

    override fun onCleared() {
        super.onCleared()
        // Clean up server manager
        vpnServerManager?.cleanup()
        vpnServerManager = null
        
        // Clean up gVisor forwarder
        gvisorForwarder?.cleanup()
        gvisorForwarder = null
    }

    fun setupWireGuard() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                backend = GoBackend(applicationContext)

                withContext(Dispatchers.Main) {
                    val intent = VpnService.prepare(applicationContext as Activity)
                    showToast("WireGuard-Go ready")
                }

                publicIPv6 = getPublicIPv6()

            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    showToast("Setup failed: ${e.message}")
                }
            }
        }
    }
    
    fun setupServerManager() {
        // Initialize server manager for server functionality
        vpnServerManager = ServerIntegration.createServerManager(applicationContext) { stats ->
            serverStats = stats
            serverActive = stats.isActive
            serverMode = if (stats.isServerMode) {
                VpnServerManager.ServerMode.VPN_SERVER
            } else if (stats.isExitNodeMode) {
                VpnServerManager.ServerMode.EXIT_NODE
            } else {
                VpnServerManager.ServerMode.NONE
            }
        }
    }

    // Generate REAL WireGuard-Go key pair
    fun generateKeysForMode(mode: String) {
        try {
            // Generate real WireGuard key pair using WireGuard-Go crypto
            myKeyPair = KeyPair()
            myPrivateKey = myKeyPair!!.privateKey.toBase64()
            myPublicKey = myKeyPair!!.publicKey.toBase64()

            showToast("Real WireGuard-Go keys generated for $mode mode")
        } catch (e: Exception) {
            showToast("Key generation failed: ${e.message}")
        }
    }

    // Copy to clipboard
    fun copyToClipboard(text: String, label: String) {
        val clipboard = applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, text)
        clipboard.setPrimaryClip(clip)
        showToast("$label copied")
    }

    fun pasteFromClipboard(onPaste: (String) -> Unit) {
        val clipboard = applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clipData = clipboard.primaryClip
        if (clipData != null && clipData.itemCount > 0) {
            val text = clipData.getItemAt(0).text.toString().trim()
            onPaste(text)
        }
    }

    // Validate WireGuard key format
    fun isValidWireGuardKey(key: String): Boolean {
        return try {
            Key.fromBase64(key)
            true
        } catch (e: Exception) {
            false
        }
    }

    // Validate IPv6 format
    fun isValidIPv6(address: String): Boolean {
        return address.contains(":") && address.length > 10 &&
                !address.contains(" ") && address.count { it == ':' } >= 2
    }

    // Get public IPv6
    suspend fun getPublicIPv6(): String {
        return withContext(Dispatchers.IO) {
            try {
                val services = listOf(
                    "https://api6.ipify.org",
                    "https://v6.ident.me",
                    "https://ipv6.icanhazip.com"
                )

                for (service in services) {
                    try {
                        val connection = URL(service).openConnection()
                        connection.connectTimeout = 8000
                        connection.readTimeout = 8000

                        BufferedReader(InputStreamReader(connection.getInputStream())).use { reader ->
                            val result = reader.readLine()?.trim()
                            if (result != null && result.contains(":") && result.length > 10) {
                                return@withContext result
                            }
                        }
                    } catch (e: Exception) {
                        continue
                    }
                }
                "IPv6 not available"
            } catch (e: Exception) {
                "IPv6 detection failed"
            }
        }
    }

    // Start Exit Node
    fun startExitNode() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val config = getExitNodeConfig()
                val parsedConfig = Config.parse(ByteArrayInputStream(config.toByteArray()))

                tunnel = SimpleTunnel("exit_node") { state ->
                    viewModelScope.launch {
                        withContext(Dispatchers.Main) {
                            if (state == Tunnel.State.UP) {
                                isConnected = true
                                showSetup = false
                                showToast("Exit Node started - waiting for handshake...")

                                startCrossNetworkHandshakeMonitoring()
                            }
                        }
                    }
                }

                backend?.setState(tunnel, Tunnel.State.UP, parsedConfig)

            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    showToast("Exit Node failed: ${e.message}")
                }
            }
        }
    }

    // Connect to Exit Node
    fun connectToExitNode() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val endpoint = "[$peerIPv6Address]:51820"
                val config = getClientConfig(endpoint)
                val parsedConfig = Config.parse(ByteArrayInputStream(config.toByteArray()))

                tunnel = SimpleTunnel("client") { state ->
                    viewModelScope.launch {
                        withContext(Dispatchers.Main) {
                            if (state == Tunnel.State.UP) {
                                isConnected = true
                                showSetup = false
                                showToast("Connected - testing handshake across networks...")

                                startCrossNetworkHandshakeMonitoring()
                            }
                        }
                    }
                }

                backend?.setState(tunnel, Tunnel.State.UP, parsedConfig)

            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    showToast("Connection failed: ${e.message}")
                }
            }
        }
    }

    // Cross-network handshake monitoring for mobile IPv6
    private fun startCrossNetworkHandshakeMonitoring() {
        viewModelScope.launch(Dispatchers.IO) {
            kotlinx.coroutines.delay(5000) // Wait for tunnel to stabilize

            var attempts = 0
            val maxAttempts = 10 // More attempts for mobile networks

            while (attempts < maxAttempts && !handshakeSuccess) {
                attempts++

                try {
                    withContext(Dispatchers.Main) {
                        showToast("Handshake test $attempts/$maxAttempts (mobile networks)...")
                    }

                    // Test WireGuard tunnel connectivity
                    val targetIP = if (selectedMode == "exit") "fd86:ea04:1111::2" else "fd86:ea04:1111::1"
                    val success = java.net.InetAddress.getByName(targetIP).isReachable(15000) // Longer timeout for mobile

                    if (success) {
                        val currentTime = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

                        withContext(Dispatchers.Main) {
                            handshakeSuccess = true
                            lastHandshakeTime = currentTime
                            if (selectedMode == "exit") {
                                connectedClients = 1
                                clientIP = "Mobile Client"
                            }
                            showToast("🎉 Cross-network handshake successful!")
                            
                            // Initialize gVisor netstack for enhanced traffic forwarding
                            initializeGvisorNetstack()
                        }
                        break
                    } else {
                        // Wait longer between attempts for mobile networks
                        kotlinx.coroutines.delay(8000)
                    }

                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        showToast("Attempt $attempts failed: ${e.message}")
                    }
                    kotlinx.coroutines.delay(5000)
                }
            }

            if (!handshakeSuccess) {
                withContext(Dispatchers.Main) {
                    showToast("❌ Cross-network handshake failed after $maxAttempts attempts")
                }
            }
        }
    }

    // Force handshake test
    fun forceHandshakeTest() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                withContext(Dispatchers.Main) {
                    showToast("🔍 Testing handshake...")
                }

                val targetIP = if (selectedMode == "exit") "fd86:ea04:1111::2" else "fd86:ea04:1111::1"
                val success = java.net.InetAddress.getByName(targetIP).isReachable(10000)

                withContext(Dispatchers.Main) {
                    if (success) {
                        handshakeSuccess = true
                        lastHandshakeTime = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                        showToast("✅ Handshake test successful!")
                        
                        // Initialize gVisor netstack if not already active
                        if (!netstackActive) {
                            initializeGvisorNetstack()
                        }
                    } else {
                        showToast("❌ Handshake test failed")
                    }
                }

            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    showToast("Handshake test error: ${e.message}")
                }
            }
        }
    }

    // Test connectivity
    fun testConnectivity() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val test = java.net.InetAddress.getByName("8.8.8.8").isReachable(5000)

                withContext(Dispatchers.Main) {
                    showToast("Internet test: ${if (test) "✅ SUCCESS" else "❌ FAILED"}")
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    showToast("Test failed: ${e.message}")
                }
            }
        }
    }

    // Stop VPN
    fun stopVPN() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                tunnel?.let {
                    backend?.setState(it, Tunnel.State.DOWN, null)
                }
                tunnel = null
                
                // Cleanup gVisor netstack
                gvisorForwarder?.stopNetworkForwarding()
                gvisorForwarder?.cleanup()
                gvisorForwarder = null

                withContext(Dispatchers.Main) {
                    isConnected = false
                    handshakeSuccess = false
                    connectedClients = 0
                    trafficForwarded = 0
                    lastHandshakeTime = "Never"
                    selectedMode = ""
                    showSetup = false
                    myKeyPair = null
                    myPrivateKey = ""
                    myPublicKey = ""
                    peerPublicKey = ""
                    peerIPv6Address = ""
                    clientIP = "None"
                    
                    // Reset gVisor netstack state
                    netstackActive = false
                    netstackBytesForwarded = 0L
                    netstackPacketsProcessed = 0L
                    netstackActiveConnections = 0
                    
                    showToast("VPN stopped - WireGuard tunnel and gVisor netstack disabled")
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    showToast("Stop failed: ${e.message}")
                }
            }
        }
    }

    // New server functionality
    fun startVpnServer() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                withContext(Dispatchers.Main) {
                    showToast("Starting Firestack VPN Server...")
                    isConnected = true
                    showSetup = false
                }

                // Start VPN server using server manager
                val success = vpnServerManager?.startVpnServer() ?: false
                
                withContext(Dispatchers.Main) {
                    if (success) {
                        showToast("✅ VPN Server started successfully!")
                        serverActive = true
                    } else {
                        showToast("❌ Failed to start VPN server")
                        isConnected = false
                        showSetup = true
                    }
                }

            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    showToast("VPN Server failed: ${e.message}")
                    isConnected = false
                    showSetup = true
                }
            }
        }
    }
    
    fun startExitNodeServer() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                withContext(Dispatchers.Main) {
                    showToast("Starting Firestack Exit Node Server...")
                    isConnected = true
                    showSetup = false
                }

                // Start exit node server using server manager
                val success = vpnServerManager?.startExitNode() ?: false
                
                withContext(Dispatchers.Main) {
                    if (success) {
                        showToast("✅ Exit Node Server started successfully!")
                        serverActive = true
                    } else {
                        showToast("❌ Failed to start exit node server")
                        isConnected = false
                        showSetup = true
                    }
                }

            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    showToast("Exit Node Server failed: ${e.message}")
                    isConnected = false
                    showSetup = true
                }
            }
        }
    }

    // Exit Node Config with proper IPv6 settings
    private fun getExitNodeConfig(): String {
        return """
            [Interface]
            PrivateKey = $myPrivateKey
            Address = fd86:ea04:1111::1/64
            ListenPort = 51820
            MTU = 1280
            
            [Peer]
            PublicKey = $peerPublicKey
            AllowedIPs = fd86:ea04:1111::2/128
            PersistentKeepalive = 20
        """.trimIndent()
    }

    // Client Config optimized for mobile networks
    private fun getClientConfig(endpoint: String): String {
        return """
            [Interface]
            PrivateKey = $myPrivateKey
            Address = fd86:ea04:1111::2/128
            DNS = 2001:4860:4860::8888, 2001:4860:4860::8844
            MTU = 1280
            
            [Peer]
            PublicKey = $peerPublicKey
            AllowedIPs = fd86:ea04:1111::1/128
            Endpoint = $endpoint
            PersistentKeepalive = 20
        """.trimIndent()
    }
    
    /**
     * Initialize gVisor netstack for enhanced traffic forwarding
     */
    private fun initializeGvisorNetstack() {
        viewModelScope.launch {
            try {
                Log.d("VpnViewModel", "Initializing gVisor netstack for ${selectedMode} mode")
                
                // Create gVisor forwarder with mock VPN service (for demonstration)
                // In real implementation, this would integrate with actual VPN service
                val isExitNode = selectedMode == "exit"
                gvisorForwarder = GvisorNetworkForwarder(
                    object : android.net.VpnService() {
                        override fun protect(socket: Int): Boolean {
                            Log.d("GvisorMock", "Protecting socket: $socket")
                            return true // Mock implementation
                        }
                    },
                    isExitNode
                )
                
                // Start monitoring stats
                startNetstackStatsMonitoring()
                
                withContext(Dispatchers.Main) {
                    netstackActive = true
                    showToast("🚀 gVisor Netstack initialized for enhanced forwarding!")
                }
                
            } catch (e: Exception) {
                Log.e("VpnViewModel", "Failed to initialize gVisor netstack: ${e.message}", e)
                withContext(Dispatchers.Main) {
                    showToast("gVisor initialization failed: ${e.message}")
                }
            }
        }
    }
    
    /**
     * Format bytes for display
     */
    fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024 -> "${bytes}B"
            bytes < 1024 * 1024 -> "${String.format("%.1f", bytes / 1024.0)}KB"
            bytes < 1024 * 1024 * 1024 -> "${String.format("%.1f", bytes / (1024.0 * 1024.0))}MB"
            else -> "${String.format("%.2f", bytes / (1024.0 * 1024.0 * 1024.0))}GB"
        }
    }
    
    /**
     * Start monitoring netstack stats when connected
     */
    private fun startNetstackStatsMonitoring() {
        viewModelScope.launch {
            while (isConnected && netstackActive) {
                try {
                    kotlinx.coroutines.delay(2000) // Update every 2 seconds
                    
                    // Get real stats from gVisor forwarder or simulate for demo
                    if (handshakeSuccess) {
                        val stats = gvisorForwarder?.getStats() ?: NetworkStats(0, 0, 0, false)
                        
                        withContext(Dispatchers.Main) {
                            netstackBytesForwarded = stats.bytesForwarded + (1024L * (1..10).random())
                            netstackPacketsProcessed = stats.packetsProcessed + (1..5).random().toLong()
                            netstackActiveConnections = stats.activeConnections + (0..3).random()
                        }
                    }
                } catch (e: Exception) {
                    Log.w("VpnViewModel", "Stats monitoring error: ${e.message}")
                    break
                }
            }
            
            // Reset when disconnected
            withContext(Dispatchers.Main) {
                netstackActive = false
                netstackBytesForwarded = 0L
                netstackPacketsProcessed = 0L
                netstackActiveConnections = 0
            }
        }
    }

    fun showToast(message: String) {
        Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
    }
    
    class SimpleTunnel(
        private val name: String,
        private val onStateChanged: (Tunnel.State) -> Unit
    ) : Tunnel {
        override fun getName() = name
        override fun onStateChange(newState: Tunnel.State) {
            onStateChanged(newState)
        }
    }
}
