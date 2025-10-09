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
import com.wireguard.android.backend.Backend
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel as WgTunnel
import com.wireguard.config.Config
import com.wireguard.crypto.KeyPair
import java.io.ByteArrayInputStream
import java.net.InetAddress
import com.wireguard.config.Interface
import com.example.yankdvpn.networking.GvisorNetworkForwarder
import com.celzero.firestack.intra.Bridge
import com.celzero.firestack.intra.DefaultDNS
import com.celzero.firestack.intra.Intra
import com.celzero.firestack.intra.Tunnel
import com.celzero.firestack.settings.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import com.example.yankdvpn.MainActivity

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
        const val EXTRA_CLIENT_PUBLIC_KEY = "CLIENT_PUBLIC_KEY"
        
        const val NOTIFICATION_ID = 2001
        private const val CHANNEL_ID = "VPN_SERVER_CHANNEL"
        private const val TAG = "VpnServerService"
        
        // Server configuration
        private const val SERVER_NETWORK = "10.0.0.0/24"
        private const val SERVER_IP = "10.0.0.1"
        private const val WIREGUARD_PORT = 51820
        private const val MTU = 1420L

        // WireGuard-Go specific
        private var myKeyPair: KeyPair? = null
    }

    // Service state
    private var tunInterface: ParcelFileDescriptor? = null
    private var tunnel: Tunnel? = null // Firestack tunnel
    private var wgTunnel: WgTunnel? = null // WireGuard-Go tunnel
    private var wgBackend: Backend? = null // WireGuard-Go backend
    private var bridge: FirestackServerBridge? = null
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    
    // Server state
    private var isServerMode = false
    private var isExitNodeMode = false
    private var connectedClients = 0
    private var bytesForwarded = 0L
    private var clientPublicKey: String = ""

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        Log.i(TAG, "VPN Server Service created")

        // Initialize WireGuard-Go backend
        wgBackend = GoBackend(this)
        // Generate a key pair for the server if not already generated
        if (myKeyPair == null) {
            myKeyPair = KeyPair()
            Log.i(TAG, "Generated new WireGuard server key pair.")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_SERVER -> {
                startForeground(NOTIFICATION_ID, createNotification("VPN Server Active"))
                startVpnServer()
            }
            ACTION_START_EXIT_NODE -> {
                startForeground(NOTIFICATION_ID, createNotification("Exit Node Active"))
                clientPublicKey = intent.getStringExtra(EXTRA_CLIENT_PUBLIC_KEY) ?: ""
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
                /*
                tunInterface?.let { tun ->
                    gvisorForwarder = GvisorNetworkForwarder(this@VpnServerService, true)
                    gvisorForwarder?.startNetworkForwarding(tun) { bytes: Long, packets: Long, connections: Int ->
                        Log.v(TAG, "gVisor stats: $bytes bytes, $packets packets, $connections connections")
                    }
                }
                */
                Log.i(TAG, "VPN server started successfully on $SERVER_IP")
                
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start VPN server: ${e.message}", e)
                stopServer()
            }
        }
    }

    /**
     * Start exit node functionality using WireGuard-Go
     */
    private fun startExitNode() {
        scope.launch {
            try {
                Log.i(TAG, "Starting exit node with WireGuard-Go integration")
                isServerMode = false
                isExitNodeMode = true

                // Ensure a key pair exists
                val serverKeyPair = myKeyPair ?: run {
                    Log.e(TAG, "WireGuard server key pair not generated.")
                    stopServer()
                    return@launch
                }

                // Create WireGuard configuration for the exit node
                val wgConfig = generateWireGuardExitNodeConfig(serverKeyPair.privateKey.toBase64(), clientPublicKey)
                val parsedConfig = Config.parse(ByteArrayInputStream(wgConfig.toByteArray()))

                // Create a WireGuard-Go tunnel instance
                wgTunnel = object : WgTunnel {
                    override fun getName() = "DecentralizedVPN-ExitNode"
                    override fun onStateChange(newState: WgTunnel.State) {
                        Log.i(TAG, "WireGuard-Go Exit Node State: $newState")
                        if (newState == WgTunnel.State.UP) {
                            // Once WireGuard tunnel is up, establish the VpnService TUN interface
                            // and start gVisor network forwarder
                            scope.launch {
                                setupVpnServiceTunAndGvisor(parsedConfig)
                            }
                        }
                    }
                }

                // Set the WireGuard-Go tunnel state to UP
                wgBackend?.setState(wgTunnel, WgTunnel.State.UP, parsedConfig)

                Log.i(TAG, "WireGuard-Go exit node started successfully")

            } catch (e: Exception) {
                Log.e(TAG, "Failed to start WireGuard-Go exit node: ${e.message}", e)
                stopServer()
            }
        }
    }

    /**
     * Generates a WireGuard configuration string for the exit node.
     */
    private fun generateWireGuardExitNodeConfig(privateKey: String, clientPublicKey: String): String {
        return """
            [Interface]
            PrivateKey = $privateKey
            Address = 10.8.0.1/24, fd86:ea04:1111::1/64
            ListenPort = $WIREGUARD_PORT
            MTU = $MTU
            DNS = 8.8.8.8, 1.1.1.1

            [Peer]
            PublicKey = $clientPublicKey
            AllowedIPs = 10.8.0.2/32, fd86:ea04:1111::2/128
            PersistentKeepalive = 25
        """.trimIndent()
    }

    /**
     * Sets up the VpnService TUN interface and starts the gVisor network forwarder.
     */
    private fun setupVpnServiceTunAndGvisor(config: Config) {
        try {
            val builder = Builder()
            builder.setSession("DecentralizedVPN-ExitNode")
                .addAddress("10.8.0.1", 24)
                .addRoute("10.8.0.0", 24) // Route client traffic
                .addRoute("0.0.0.0", 0)    // Route all traffic
                .setMtu(MTU.toInt())
                .setBlocking(false)

            // Add DNS servers from WireGuard config
            /*
            val dnsServers = config.`interface`.dns
            if (dnsServers.isNotEmpty()) {
                builder.addDnsServer(dnsServers[0].hostAddress)
            }
            */

            tunInterface = builder.establish()
            val fd = getTunFd() ?: run {
                Log.e(TAG, "Failed to get TUN file descriptor.")
                stopServer()
                return
            }

                        // Start gVisor forwarder for exit node traffic
                        /*
                        gvisorForwarder = GvisorNetworkForwarder(this@VpnServerService, true)
                        gvisorForwarder?.startNetworkForwarding(tunInterface!!) { bytes: Long, packets: Long, connections: Int ->
                            Log.v(TAG, "Exit node gVisor stats: $bytes bytes, $packets packets, $connections connections")
                            // Update notification with gVisor stats
                            updateNotification("Exit Node: ${formatBytes(bytes)} forwarded, $connections active")
                        }
                        */            Log.i(TAG, "VpnService TUN and gVisor started for WireGuard-Go exit node.")

        } catch (e: Exception) {
            Log.e(TAG, "Failed to setup VpnService TUN or gVisor: ${e.message}", e)
            stopServer()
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
                /*
                gvisorForwarder?.stopNetworkForwarding()
                gvisorForwarder?.cleanup()
                gvisorForwarder = null
                */
                
                // Disconnect Firestack tunnel or WireGuard-Go tunnel
                if (isExitNodeMode) {
                    wgBackend?.setState(wgTunnel, WgTunnel.State.DOWN, null)
                    wgTunnel = null
                } else {
                    tunnel?.disconnect()
                    tunnel = null
                }
                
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
     * Get server statistics
     */
    fun getServerStats(): ServerStats {
        return ServerStats(
            isActive = (tunnel != null || wgTunnel != null),
            isServerMode = isServerMode,
            isExitNodeMode = isExitNodeMode,
            connectedClients = connectedClients,
            bytesForwarded = bytesForwarded,
            gvisorStats = null // gvisorForwarder?.getStats()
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