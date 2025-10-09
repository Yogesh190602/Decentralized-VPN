package com.example.yankdvpn.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.yankdvpn.server.ServerIntegration
import com.example.yankdvpn.server.VpnServerManager
import com.example.yankdvpn.VpnViewModel

@Composable
fun VpnScreenContent(viewModel: VpnViewModel) {
    var status by remember { mutableStateOf("Select Mode") }

    LaunchedEffect(Unit) {
        // Get IPv6 on launch
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {

            // Title
            Text(
                text = "Decentralized VPN",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "tun2socks + WireGuard-Go + gVisor",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Mode Selection
            if (viewModel.selectedMode.isEmpty()) {
                ModeSelectionCard { mode ->
                    viewModel.selectedMode = mode
                    viewModel.generateKeysForMode(mode)
                    viewModel.showSetup = true
                    status = "${mode.replaceFirstChar { it.uppercase() }} Mode - Configure"
                }
            } else if (viewModel.showSetup) {
                // Mode Setup Card
                ModeSetupCard(viewModel)
            } else {
                // Status Card
                StatusCard(viewModel, status)
            }

            // Reset button if mode selected
            if (viewModel.selectedMode.isNotEmpty() && !viewModel.isConnected) {
                OutlinedButton(
                    onClick = {
                        viewModel.selectedMode = ""
                        viewModel.showSetup = false
                        viewModel.myKeyPair = null
                        viewModel.myPrivateKey = ""
                        viewModel.myPublicKey = ""
                        viewModel.peerPublicKey = ""
                        viewModel.peerIPv4Address = ""
                        viewModel.peerIPv6Address = ""
                        status = "Select Mode"
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Reset Mode Selection")
                }
            }

            // Stop button if connected
            if (viewModel.isConnected) {
                Button(
                    onClick = {
                        viewModel.stopVPN()
                        status = "Select Mode"
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth().height(56.dp)
                ) {
                    Text("STOP VPN", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun ModeSelectionCard(onModeSelected: (String) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(24.dp)) {
            Text(
                "Decentralized VPN with tun2socks", 
                fontSize = 18.sp, 
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            Text(
                "Powered by WireGuard-Go + gVisor Netstack + NAT Traversal",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 24.dp)
            )

            // Server Mode - Comprehensive server functionality
            Button(
                onClick = { onModeSelected("server") },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth().height(64.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("🚀 SERVER MODE", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("tun2socks + Exit Node + NAT Traversal", fontSize = 11.sp)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Client Mode - Connect to any server
            Button(
                onClick = { onModeSelected("client") },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                modifier = Modifier.fillMaxWidth().height(64.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("📱 CLIENT MODE", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("Connect to VPN servers with enhanced routing", fontSize = 11.sp)
                }
            }
            
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                "✨ Features: WireGuard tunneling, gVisor packet processing, NAT traversal, traffic optimization with tun2socks.aar",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun ModeSetupCard(viewModel: VpnViewModel) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                "${viewModel.selectedMode.replaceFirstChar { it.uppercase() }} Mode Setup",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = if (viewModel.selectedMode == "exit") MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Show My Keys
            Text("Your WireGuard-Go Keys:", fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(modifier = Modifier.height(8.dp))

            // My Public Key (to share)
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("My Public Key (Share This):", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Text(viewModel.myPublicKey, fontSize = 10.sp)
                        }
                        TextButton(onClick = { viewModel.copyToClipboard(viewModel.myPublicKey, "Your Public Key") }) {
                            Text("Copy")
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            when (viewModel.selectedMode) {
                "client" -> ClientSetup(viewModel)
                "server" -> ServerSetup(viewModel)
            }
        }
    }
}


@Composable
fun ClientSetup(viewModel: VpnViewModel) {
    Text("Client Mode Configuration:", fontSize = 16.sp, fontWeight = FontWeight.Bold)
    Text("Connect to any VPN server with enhanced routing", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(modifier = Modifier.height(12.dp))

    // Client info
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Client Features:", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text("⚡ gVisor Netstack (tun2socks.aar)", fontSize = 12.sp)
            Text("🔄 NAT Traversal Support", fontSize = 12.sp)
            Text("🛡️ Traffic Optimization", fontSize = 12.sp)
            Text("📡 WireGuard-Go Protocol", fontSize = 12.sp)
            
            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(8.dp))
            
            Text("Your Public Key (share with server):", fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(viewModel.myPublicKey.take(32) + "...", fontSize = 10.sp)
            TextButton(
                onClick = { viewModel.copyToClipboard(viewModel.myPublicKey, "Your Public Key") },
                modifier = Modifier.padding(top = 4.dp)
            ) {
                Text("Copy Public Key")
            }
        }
    }

    Spacer(modifier = Modifier.height(16.dp))

    // Server connection details
    Text("Server Connection Details:", fontSize = 14.sp, fontWeight = FontWeight.Medium)
    Spacer(modifier = Modifier.height(8.dp))

    // Server Public Key Input
    OutlinedTextField(
        value = viewModel.peerPublicKey,
        onValueChange = { viewModel.peerPublicKey = it },
        label = { Text("Server Public Key *") },
        placeholder = { Text("Paste server's public key here") },
        modifier = Modifier.fillMaxWidth(),
        isError = viewModel.peerPublicKey.isNotEmpty() && !viewModel.isValidWireGuardKey(viewModel.peerPublicKey)
    )

    Spacer(modifier = Modifier.height(8.dp))

    // Server IP Address (prefer IPv4 for simplicity)
    OutlinedTextField(
        value = viewModel.peerIPv4Address,
        onValueChange = { viewModel.peerIPv4Address = it },
        label = { Text("Server IP Address *") },
        placeholder = { Text("e.g., 192.168.1.100 or public IP") },
        modifier = Modifier.fillMaxWidth(),
        isError = viewModel.peerIPv4Address.isNotEmpty() && !viewModel.isValidIPv4(viewModel.peerIPv4Address)
    )

    Spacer(modifier = Modifier.height(8.dp))

    // Optional IPv6 for advanced users
    OutlinedTextField(
        value = viewModel.peerIPv6Address,
        onValueChange = { viewModel.peerIPv6Address = it },
        label = { Text("Server IPv6 Address (Optional)") },
        placeholder = { Text("Leave empty if using IPv4") },
        modifier = Modifier.fillMaxWidth(),
        isError = viewModel.peerIPv6Address.isNotEmpty() && !viewModel.isValidIPv6(viewModel.peerIPv6Address)
    )

    Spacer(modifier = Modifier.height(12.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        TextButton(
            onClick = {
                viewModel.pasteFromClipboard { text ->
                    when {
                        text.contains(":") && text.count { it == ':' } >= 2 -> {
                            viewModel.peerIPv6Address = text
                            viewModel.showToast("IPv6 address pasted")
                        }
                        text.contains(".") && text.split(".").size == 4 -> {
                            viewModel.peerIPv4Address = text
                            viewModel.showToast("IPv4 address pasted")
                        }
                        viewModel.isValidWireGuardKey(text) -> {
                            viewModel.peerPublicKey = text
                            viewModel.showToast("Public key pasted")
                        }
                        else -> {
                            viewModel.showToast("Invalid format - paste public key or IP address")
                        }
                    }
                }
            }
        ) {
            Text("📋 Smart Paste")
        }
        TextButton(
            onClick = {
                viewModel.peerPublicKey = ""
                viewModel.peerIPv4Address = ""
                viewModel.peerIPv6Address = ""
                viewModel.showToast("Fields cleared")
            }
        ) {
            Text("🗑️ Clear All")
        }
    }

    Spacer(modifier = Modifier.height(16.dp))

    // Connect Button
    val canConnect = viewModel.peerPublicKey.isNotEmpty() && 
                    viewModel.isValidWireGuardKey(viewModel.peerPublicKey) && 
                    ((viewModel.peerIPv4Address.isNotEmpty() && viewModel.isValidIPv4(viewModel.peerIPv4Address)) ||
                     (viewModel.peerIPv6Address.isNotEmpty() && viewModel.isValidIPv6(viewModel.peerIPv6Address)))

    Button(
        onClick = { viewModel.connectToExitNode() },
        enabled = canConnect,
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
        modifier = Modifier.fillMaxWidth().height(56.dp)
    ) {
        Text("📱 CONNECT TO SERVER", fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }

    Spacer(modifier = Modifier.height(8.dp))
    
    if (!canConnect) {
        val errorMessage = when {
            viewModel.peerPublicKey.isEmpty() -> "⚠️ Server public key required"
            !viewModel.isValidWireGuardKey(viewModel.peerPublicKey) -> "⚠️ Invalid public key format"
            viewModel.peerIPv4Address.isEmpty() && viewModel.peerIPv6Address.isEmpty() -> "⚠️ Server IP address required"
            viewModel.peerIPv4Address.isNotEmpty() && !viewModel.isValidIPv4(viewModel.peerIPv4Address) -> "⚠️ Invalid IPv4 address"
            viewModel.peerIPv6Address.isNotEmpty() && !viewModel.isValidIPv6(viewModel.peerIPv6Address) -> "⚠️ Invalid IPv6 address"
            else -> "⚠️ Please check your inputs"
        }
        Text(
            errorMessage,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 4.dp)
        )
    } else {
        Text(
            "Ready to connect with gVisor netstack and NAT traversal",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun StatusCard(viewModel: VpnViewModel, status: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (viewModel.handshakeSuccess) MaterialTheme.colorScheme.primaryContainer
            else if (viewModel.isConnected) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = status,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )

            if (viewModel.isConnected) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (viewModel.handshakeSuccess) {
                        when {
                            viewModel.selectedMode == "server" -> 
                                "✅ Server Mode Active: Exit Node + NAT + tun2socks!"
                            viewModel.netstackActive -> 
                                "✅ Client Connected: WireGuard + gVisor Netstack!"
                            else -> 
                                "✅ VPN tunnel connected!"
                        }
                    } else "⚠️ Tunnel UP but handshake failed - checking connectivity...",
                    fontSize = 12.sp,
                    color = if (viewModel.handshakeSuccess) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error
                )

                if (viewModel.handshakeSuccess) {
                    Spacer(modifier = Modifier.height(8.dp))
                    HorizontalDivider()
                    Spacer(modifier = Modifier.height(8.dp))

                    if (viewModel.selectedMode == "server") {
                        Text("Server Status:", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text("Connected Clients: ${viewModel.connectedClients}", fontSize = 12.sp)
                        Text("Last Handshake: ${viewModel.lastHandshakeTime}", fontSize = 12.sp)
                        
                        if (viewModel.netstackActive) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("tun2socks + gVisor:", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
                            Text("Data Forwarded: ${viewModel.formatBytes(viewModel.netstackBytesForwarded)}", fontSize = 11.sp)
                            Text("Packets: ${viewModel.netstackPacketsProcessed} | Connections: ${viewModel.netstackActiveConnections}", fontSize = 11.sp)
                            
                            if (viewModel.natTraversalActive) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text("NAT Traversal:", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.tertiary)
                                Text("Type: ${viewModel.natType} | External: ${viewModel.externalIP}:${viewModel.externalPort}", fontSize = 11.sp)
                            }
                        }
                        
                        // Server stats
                        viewModel.serverStats?.let { stats ->
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Server Performance:", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.secondary)
                            Text("Total Clients: ${stats.connectedClients}", fontSize = 11.sp)
                            Text("Server Data: ${viewModel.formatBytes(stats.bytesForwarded)}", fontSize = 11.sp)
                        }
                    } else {
                        Text("Client Status:", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text("Connected to: ${if (viewModel.peerIPv6Address.isNotEmpty()) viewModel.peerIPv6Address else viewModel.peerIPv4Address}", fontSize = 12.sp)
                        Text("Last Handshake: ${viewModel.lastHandshakeTime}", fontSize = 12.sp)
                        
                        if (viewModel.netstackActive) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("gVisor Netstack:", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.secondary)
                            Text("Data Routed: ${viewModel.formatBytes(viewModel.netstackBytesForwarded)}", fontSize = 11.sp)
                            Text("Packets: ${viewModel.netstackPacketsProcessed} | Connections: ${viewModel.netstackActiveConnections}", fontSize = 11.sp)
                            
                            if (viewModel.natTraversalActive) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text("NAT Traversal:", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.tertiary)
                                Text("Connected via: ${viewModel.natType}", fontSize = 11.sp)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        TextButton(onClick = { viewModel.testConnectivity() }) {
                            Text("Test Internet")
                        }
                        TextButton(onClick = { viewModel.forceHandshakeTest() }) {
                            Text("Test Handshake")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ServerSetup(viewModel: VpnViewModel) {
    Text("Server Mode Configuration:", fontSize = 16.sp, fontWeight = FontWeight.Bold)
    Text("Complete VPN server with exit node, NAT traversal, and tun2socks", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(modifier = Modifier.height(12.dp))

    // Server configuration info
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Server Capabilities:", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text("🌐 Exit Node Server", fontSize = 12.sp)
            Text("🔄 NAT Traversal (STUN/UPnP)", fontSize = 12.sp)
            Text("⚡ gVisor Netstack (tun2socks.aar)", fontSize = 12.sp)
            Text("🛡️ Traffic Forwarding & Optimization", fontSize = 12.sp)
            Text("📡 WireGuard-Go Protocol", fontSize = 12.sp)
            
            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(8.dp))
            
            Text("Network Settings:", fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text("• VPN Network: 10.8.0.0/24", fontSize = 11.sp)
            Text("• Server IP: 10.8.0.1", fontSize = 11.sp)
            Text("• WireGuard Port: 51820", fontSize = 11.sp)
            Text("• DNS: 8.8.8.8, 1.1.1.1", fontSize = 11.sp)
        }
    }

    Spacer(modifier = Modifier.height(16.dp))

    // Server addresses to share
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text("Share with clients:", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Public Key:", fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    Text(viewModel.myPublicKey.take(32) + "...", fontSize = 10.sp)
                }
                TextButton(onClick = { viewModel.copyToClipboard(viewModel.myPublicKey, "Server Public Key") }) {
                    Text("Copy")
                }
            }
            
            Spacer(modifier = Modifier.height(8.dp))
            
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("IPv4 Address:", fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    Text(viewModel.publicIPv4, fontSize = 10.sp)
                }
                TextButton(onClick = { viewModel.copyToClipboard(viewModel.publicIPv4, "Server IPv4") }) {
                    Text("Copy")
                }
            }
            
            if (viewModel.publicIPv6 != "IPv6 not available" && viewModel.publicIPv6 != "IPv6 detection failed") {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("IPv6 Address:", fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        Text(viewModel.publicIPv6.take(32) + "...", fontSize = 10.sp)
                    }
                    TextButton(onClick = { viewModel.copyToClipboard(viewModel.publicIPv6, "Server IPv6") }) {
                        Text("Copy")
                    }
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(16.dp))

    // Start Server Button
    Button(
        onClick = { viewModel.startComprehensiveServer() },
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
        modifier = Modifier.fillMaxWidth().height(56.dp)
    ) {
        Text("🚀 START SERVER MODE", fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }

    Spacer(modifier = Modifier.height(8.dp))
    Text(
        "Starts comprehensive VPN server with exit node, NAT traversal, and tun2socks integration",
        fontSize = 11.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

