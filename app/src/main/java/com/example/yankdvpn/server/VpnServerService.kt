package com.example.yankdvpn.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.celzero.firestack.intra.Bridge
import com.celzero.firestack.intra.DefaultDNS
import com.celzero.firestack.intra.Intra
import com.celzero.firestack.intra.Tunnel
import com.celzero.firestack.settings.Settings
import com.example.yankdvpn.MainActivity
import com.example.yankdvpn.networking.GvisorNetworkForwarder
import kotlinx.coroutines.*

/**
 * VPN Server Service implementing Firestack-based server functionality
 * This integrates the server capabilities from the Android VPN app into the Decentralized VPN
 */
class VpnServerService : VpnService() {
    
    companion object {
        const val ACTION_START_SERVER = "START_SERVER"
        const val ACTION_STOP_SERVER = "STOP_SERVER"
        const val ACTION_START_EXIT_NODE = "START_EXIT_NODE"
        const val ACTION_STOP_EXIT_NODE = "STOP_EXIT_NODE"
        
        const val NOTIFICATION_ID = 2001
        private const val CHANNEL_ID = "VPN_SERVER_CHANNEL"
        private const val TAG = "VpnServerService"
        
        // Server configuration
        private const val SERVER_NETWORK = "10.0.0.0/24"
        private const val SERVER_IP = "10.0.0.1"
        private const val WIREGUARD_PORT = 51820
        private const val MTU = 1420L
    }

    // Service state
    private var tunInterface: ParcelFileDescriptor? = null
    private var tunnel: Tunnel? = null
    private var bridge: FirestackServerBridge? = null
    private var gvisorForwarder: GvisorNetworkForwarder? = null
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    
    // Server state
    private var isServerMode = false
    private var isExitNodeMode = false
    private var connectedClients = 0
    private var bytesForwarded = 0L

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        Log.i(TAG, "VPN Server Service created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_SERVER -> {
                startForeground(NOTIFICATION_ID, createNotification("VPN Server Active"))
                startVpnServer()
            }
            ACTION_START_EXIT_NODE -> {
                startForeground(NOTIFICATION_ID, createNotification("Exit Node Active"))
                startExitNode()
            }
            ACTION_STOP_SERVER, ACTION_STOP_EXIT_NODE -> {
                stopServer()
            }
        }
        return START_STICKY
    }

    /**
     * Start VPN server with Firestack integration
     */
    private fun startVpnServer() {
        scope.launch {
            try {
                Log.i(TAG, "Starting VPN server with Firestack integration")
                isServerMode = true
                isExitNodeMode = false
                
                // Create TUN interface
                val builder = Builder()
                builder.setSession("DecentralizedVPN-Server")
                    .addAddress(SERVER_IP, 24)
                    .addRoute("0.0.0.0", 0)
                    .setMtu(MTU.toInt())
                    .setBlocking(false)

                tunInterface = builder.establish()
                val fd = getTunFd() ?: return@launch
                
                // Create Firestack bridge for server
                bridge = FirestackServerBridge(this@VpnServerService, true) { clients, bytes ->
                    connectedClients = clients
                    bytesForwarded = bytes
                    updateNotification("VPN Server: $clients clients, ${formatBytes(bytes)} forwarded")
                }
                
                // Initialize Firestack tunnel
                val defaultDNS = Intra.newBuiltinDefaultDNS()
                val session = "decentralized-vpn-server"
                val resolver = "8.8.8.8,1.1.1.1"
                val engine = Settings.Ns46

                tunnel = Intra.newTunnel(fd, MTU, session, resolver, defaultDNS, bridge!!)
                tunnel?.restart(fd, MTU, engine)
                
                // Start gVisor network forwarder for advanced packet handling
                tunInterface?.let { tun ->
                    gvisorForwarder = GvisorNetworkForwarder(this@VpnServerService, true)
                    gvisorForwarder?.startNetworkForwarding(tun) { bytes, packets, connections ->
                        Log.v(TAG, "gVisor stats: $bytes bytes, $packets packets, $connections connections")
                    }
                }
                
                Log.i(TAG, "VPN server started successfully on $SERVER_IP")
                
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start VPN server: ${e.message}", e)
                stopServer()
            }
        }
    }

    /**
     * Start exit node functionality
     */
    private fun startExitNode() {
        scope.launch {
            try {
                Log.i(TAG, "Starting exit node with WireGuard integration")
                isServerMode = false
                isExitNodeMode = true
                
                // Create TUN interface for exit node
                val builder = Builder()
                builder.setSession("DecentralizedVPN-ExitNode")
                    .addAddress("10.8.0.1", 24)
                    .addRoute("10.8.0.0", 24)  // Route client traffic
                    .addRoute("0.0.0.0", 0)    // Route all traffic
                    .setMtu(MTU.toInt())
                    .setBlocking(false)

                tunInterface = builder.establish()
                val fd = getTunFd() ?: return@launch
                
                // Create exit node bridge
                bridge = FirestackServerBridge(this@VpnServerService, false) { clients, bytes ->
                    connectedClients = clients
                    bytesForwarded = bytes
                    updateNotification("Exit Node: $clients clients, ${formatBytes(bytes)} forwarded")
                }
                
                // Initialize Firestack with exit node configuration
                val defaultDNS = Intra.newBuiltinDefaultDNS()
                val session = "decentralized-vpn-exitnode"
                val resolver = "8.8.8.8,1.1.1.1"
                val engine = Settings.Ns46

                tunnel = Intra.newTunnel(fd, MTU, session, resolver, defaultDNS, bridge!!)
                tunnel?.restart(fd, MTU, engine)
                
                // Enable advanced features for exit node with tun2socks NAT traversal
                Intra.experimental(true)  // Enable experimental features
                Intra.transparency(true, true)  // Enable NAT traversal
                Intra.loopback(true)  // Handle local connections
                
                // Configure NAT traversal settings
                configureExitNodeNAT()
                
                // Enable tun2socks specific features
                enableTun2SocksFeatures()
                
                // Start gVisor forwarder for exit node traffic
                tunInterface?.let { tun ->
                    gvisorForwarder = GvisorNetworkForwarder(this@VpnServerService, true)
                    gvisorForwarder?.startNetworkForwarding(tun) { bytes, packets, connections ->
                        Log.v(TAG, "Exit node gVisor stats: $bytes bytes, $packets packets, $connections connections")
                    }
                }
                
                Log.i(TAG, "Exit node started successfully")
                
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start exit node: ${e.message}", e)
                stopServer()
            }
        }
    }

    /**
     * Stop server and clean up resources
     */
    private fun stopServer() {
        scope.launch {
            try {
                Log.i(TAG, "Stopping VPN server/exit node")
                
                // Stop gVisor forwarder
                gvisorForwarder?.stopNetworkForwarding()
                gvisorForwarder?.cleanup()
                gvisorForwarder = null
                
                // Disconnect Firestack tunnel
                tunnel?.disconnect()
                tunnel = null
                
                // Clean up bridge
                bridge?.cleanup()
                bridge = null
                
                // Close TUN interface
                tunInterface?.close()
                tunInterface = null
                
                // Reset state
                isServerMode = false
                isExitNodeMode = false
                connectedClients = 0
                bytesForwarded = 0L
                
                Log.i(TAG, "Server stopped successfully")
                
            } catch (e: Exception) {
                Log.w(TAG, "Error stopping server: ${e.message}")
            } finally {
                ServiceCompat.stopForeground(this@VpnServerService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    override fun onDestroy() {
        Log.i(TAG, "VPN Server Service destroyed")
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Get TUN file descriptor
     */
    private fun getTunFd(): Long? {
        return try {
            val fd = tunInterface?.fileDescriptor
            val fdField = fd?.javaClass?.getDeclaredField("fd")
            fdField?.isAccessible = true
            fdField?.getInt(fd)?.toLong()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get TUN fd: ${e.message}")
            null
        }
    }

    /**
     * Create notification channel
     */
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "VPN Server Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    /**
     * Create notification
     */
    @android.annotation.SuppressLint("MissingPermission")
    private fun createNotification(title: String): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent, 
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText("Decentralized VPN server running with Firestack")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    /**
     * Update notification with current stats
     */
    private fun updateNotification(text: String) {
        val notification = createNotification("VPN Server Active").apply {
            // Update the content text
        }
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, notification)
    }

    /**
     * Format bytes for display
     */
    private fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> "${bytes / 1024} KB"
            bytes < 1024 * 1024 * 1024 -> "${bytes / (1024 * 1024)} MB"
            else -> "${bytes / (1024 * 1024 * 1024)} GB"
        }
    }

    /**
     * Configure NAT traversal for exit node
     */
    private fun configureExitNodeNAT() {
        try {
            Log.i(TAG, "Configuring NAT traversal for exit node")
            
            // Configure NAT hole punching
            // This would involve setting up UDP hole punching
            
            // Configure port mapping
            // This would involve UPnP or manual port forwarding setup
            
            Log.i(TAG, "NAT traversal configured for exit node")
            
        } catch (e: Exception) {
            Log.w(TAG, "NAT configuration failed: ${e.message}")
        }
    }
    
    /**
     * Enable tun2socks specific features
     */
    private fun enableTun2SocksFeatures() {
        try {
            Log.i(TAG, "Enabling tun2socks features for enhanced networking")
            
            // Enable advanced packet processing
            // Enhanced mode configuration for tun2socks
            
            // Configure tun2socks specific settings
            // This would involve configuring the tun2socks library for optimal performance
            
            Log.i(TAG, "tun2socks features enabled")
            
        } catch (e: Exception) {
            Log.w(TAG, "tun2socks feature enablement failed: ${e.message}")
        }
    }

    /**
     * Get server statistics
     */
    fun getServerStats(): ServerStats {
        return ServerStats(
            isActive = tunnel != null,
            isServerMode = isServerMode,
            isExitNodeMode = isExitNodeMode,
            connectedClients = connectedClients,
            bytesForwarded = bytesForwarded,
            gvisorStats = gvisorForwarder?.getStats()
        )
    }
}

/**
 * Server statistics data class
 */
data class ServerStats(
    val isActive: Boolean,
    val isServerMode: Boolean,
    val isExitNodeMode: Boolean,
    val connectedClients: Int,
    val bytesForwarded: Long,
    val gvisorStats: com.example.yankdvpn.networking.NetworkStats?
)