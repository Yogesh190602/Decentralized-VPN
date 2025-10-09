package com.example.yankdvpn.server

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.lifecycle.lifecycleScope
import com.example.yankdvpn.MainActivity
import com.example.yankdvpn.networking.NetworkStats
import kotlinx.coroutines.*

/**
 * Server Manager for coordinating VPN server and exit node functionality
 * This integrates the server implementation from the Android VPN app with the Decentralized VPN
 */
class VpnServerManager(
    private val context: Context,
    private val onServerStatsUpdate: (ServerStats) -> Unit = { }
) {
    
    companion object {
        private const val TAG = "VpnServerManager"
        private const val STATS_POLLING_INTERVAL = 3000L // 3 seconds
    }
    
    private var isServerRunning = false
    private var isExitNodeRunning = false
    private var serverMode = ServerMode.NONE
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var statsPollingJob: Job? = null
    
    enum class ServerMode {
        NONE,
        VPN_SERVER,
        EXIT_NODE
    }
    
    /**
     * Start VPN server mode
     */
    fun startVpnServer(): Boolean {
        return try {
            Log.i(TAG, "Starting VPN server mode")
            
            if (isServerRunning || isExitNodeRunning) {
                Log.w(TAG, "Server already running, stopping first")
                stopServer()
            }
            
            val intent = Intent(context, VpnServerService::class.java).apply {
                action = VpnServerService.ACTION_START_SERVER
            }
            
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            
            isServerRunning = true
            serverMode = ServerMode.VPN_SERVER
            startStatsPolling()
            
            Log.i(TAG, "VPN server started successfully")
            true
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start VPN server: ${e.message}", e)
            false
        }
    }
    
    /**
     * Start exit node mode
     */
    fun startExitNode(clientPublicKey: String): Boolean {
        return try {
            Log.i(TAG, "Starting exit node mode")
            
            if (isServerRunning || isExitNodeRunning) {
                Log.w(TAG, "Server already running, stopping first")
                stopServer()
            }
            
            val intent = Intent(context, VpnServerService::class.java).apply {
                action = VpnServerService.ACTION_START_EXIT_NODE
                putExtra(VpnServerService.EXTRA_CLIENT_PUBLIC_KEY, clientPublicKey)
            }
            
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            
            isExitNodeRunning = true
            serverMode = ServerMode.EXIT_NODE
            startStatsPolling()
            
            Log.i(TAG, "Exit node started successfully")
            true
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start exit node: ${e.message}", e)
            false
        }
    }
    
    /**
     * Stop server
     */
    fun stopServer(): Boolean {
        return try {
            Log.i(TAG, "Stopping server")
            
            stopStatsPolling()
            
            val intent = Intent(context, VpnServerService::class.java).apply {
                action = if (isServerRunning) {
                    VpnServerService.ACTION_STOP_SERVER
                } else {
                    VpnServerService.ACTION_STOP_EXIT_NODE
                }
            }
            
            context.startService(intent)
            
            // Reset state
            isServerRunning = false
            isExitNodeRunning = false
            serverMode = ServerMode.NONE
            
            Log.i(TAG, "Server stopped successfully")
            true
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to stop server: ${e.message}", e)
            false
        }
    }
    
    /**
     * Get current server status
     */
    fun getServerStatus(): ServerStatus {
        return ServerStatus(
            isActive = isServerRunning || isExitNodeRunning,
            mode = serverMode,
            isVpnServer = isServerRunning,
            isExitNode = isExitNodeRunning
        )
    }
    
    /**
     * Check if server is running
     */
    fun isServerActive(): Boolean {
        return isServerRunning || isExitNodeRunning
    }
    
    /**
     * Get server mode description
     */
    fun getServerModeDescription(): String {
        return when (serverMode) {
            ServerMode.VPN_SERVER -> "VPN Server Active"
            ServerMode.EXIT_NODE -> "Exit Node Active"
            ServerMode.NONE -> "Server Inactive"
        }
    }
    
    /**
     * Start polling server statistics
     */
    private fun startStatsPolling() {
        stopStatsPolling() // Stop any existing polling
        
        statsPollingJob = scope.launch {
            while (isActive && (isServerRunning || isExitNodeRunning)) {
                try {
                    // Poll server statistics (this would typically communicate with the service)
                    val stats = getCurrentServerStats()
                    withContext(Dispatchers.Main) {
                        onServerStatsUpdate(stats)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Error polling server stats: ${e.message}")
                }
                
                delay(STATS_POLLING_INTERVAL)
            }
        }
    }
    
    /**
     * Stop polling server statistics
     */
    private fun stopStatsPolling() {
        statsPollingJob?.cancel()
        statsPollingJob = null
    }
    
    /**
     * Get current server statistics
     * In a real implementation, this would communicate with the service
     */
    private fun getCurrentServerStats(): ServerStats {
        // Mock stats for now - in real implementation, this would query the service
        return ServerStats(
            isActive = isServerRunning || isExitNodeRunning,
            isServerMode = isServerRunning,
            isExitNodeMode = isExitNodeRunning,
            connectedClients = if (isServerRunning || isExitNodeRunning) 1 else 0,
            bytesForwarded = if (isServerRunning || isExitNodeRunning) 1024 * 1024 else 0L, // 1MB mock
            gvisorStats = if (isServerRunning || isExitNodeRunning) {
                NetworkStats(
                    bytesForwarded = 512 * 1024, // 512KB mock
                    packetsProcessed = 1000,
                    activeConnections = 5,
                    isActive = true
                )
            } else null
        )
    }
    
    /**
     * Cleanup resources
     */
    fun cleanup() {
        Log.i(TAG, "Cleaning up server manager")
        stopStatsPolling()
        if (isServerRunning || isExitNodeRunning) {
            stopServer()
        }
        scope.cancel()
    }
}

/**
 * Server status data class
 */
data class ServerStatus(
    val isActive: Boolean,
    val mode: VpnServerManager.ServerMode,
    val isVpnServer: Boolean,
    val isExitNode: Boolean
)

/**
 * Extension functions for integration with MainActivity
 */
object ServerIntegration {
    
    /**
     * Create server manager for MainActivity
     */
    fun createServerManager(
        context: Context,
        onStatsUpdate: (ServerStats) -> Unit
    ): VpnServerManager {
        return VpnServerManager(context, onStatsUpdate)
    }
    
    /**
     * Format server statistics for display
     */
    fun formatServerStats(stats: ServerStats): String {
        return buildString {
            if (stats.isActive) {
                append("🔧 Server Mode: ${if (stats.isServerMode) "VPN Server" else "Exit Node"}\n")
                append("👥 Connected Clients: ${stats.connectedClients}\n")
                append("📊 Data Forwarded: ${formatBytes(stats.bytesForwarded)}\n")
                
                stats.gvisorStats?.let { gvisor ->
                    append("\n🚀 gVisor Netstack:\n")
                    append("   Packets: ${gvisor.packetsProcessed}\n")
                    append("   Connections: ${gvisor.activeConnections}\n")
                    append("   Data: ${formatBytes(gvisor.bytesForwarded)}")
                }
            } else {
                append("⚪ Server Inactive")
            }
        }
    }
    
    /**
     * Get server mode display name
     */
    fun getServerModeDisplayName(mode: VpnServerManager.ServerMode): String {
        return when (mode) {
            VpnServerManager.ServerMode.VPN_SERVER -> "VPN Server"
            VpnServerManager.ServerMode.EXIT_NODE -> "Exit Node"
            VpnServerManager.ServerMode.NONE -> "None"
        }
    }
    
    /**
     * Check if server functionality is available
     */
    fun isServerFunctionalityAvailable(context: Context): Boolean {
        return try {
            // Check if Firestack dependencies are available
            Class.forName("com.celzero.firestack.intra.Intra")
            true
        } catch (e: ClassNotFoundException) {
            Log.w("ServerIntegration", "Firestack not available: ${e.message}")
            false
        }
    }
    
    private fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> "${bytes / 1024} KB"
            bytes < 1024 * 1024 * 1024 -> "${bytes / (1024 * 1024)} MB"
            else -> "${bytes / (1024 * 1024 * 1024)} GB"
        }
    }
}