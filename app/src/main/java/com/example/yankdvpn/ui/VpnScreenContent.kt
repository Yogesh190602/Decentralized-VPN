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
                text = "WireGuard-Go Mobile VPN",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )

            // Mode Selection
            if (viewModel.selectedMode.isEmpty()) {
                ModeSelectionCard { mode ->
                    viewModel.selectedMode = mode
                    viewModel.generateKeysForMode(mode)
                    viewModel.showSetup = true
                    status = "${mode.capitalize()} Mode - Configure"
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
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Choose VPN Mode:", fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Spacer(modifier = Modifier.height(16.dp))

            // Exit Node Mode
            Button(
                onClick = { onModeSelected("exit") },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("🌐 EXIT NODE MODE", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Client Mode
            Button(
                onClick = { onModeSelected("client") },
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("📱 CLIENT MODE", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Server Mode (Firestack-based)
            Button(
                onClick = { onModeSelected("server") },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("🔧 VPN SERVER MODE", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Exit Node Server Mode with NAT Traversal
            Button(
                onClick = { onModeSelected("exitserver") },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("🚀 EXIT NODE + NAT TRAVERSAL", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "Server modes use Firestack for advanced networking",
                fontSize = 12.sp,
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
                "${viewModel.selectedMode.capitalize()} Mode Setup",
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
                "exit" -> ExitNodeSetup(viewModel)
                "client" -> ClientSetup(viewModel)
                "server" -> ServerSetup(viewModel)
                "exitserver" -> ExitServerSetup(viewModel)
            }
        }
    }
}

@Composable
fun ExitNodeSetup(viewModel: VpnViewModel) {
    Text("Exit Node Configuration:", fontSize = 14.sp, fontWeight = FontWeight.Medium)
    Spacer(modifier = Modifier.height(8.dp))

    // Show IPv4 address
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Your IPv4 Address (Share This):", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(viewModel.publicIPv4, fontSize = 11.sp)
                }
                TextButton(onClick = { viewModel.copyToClipboard(viewModel.publicIPv4, "Your IPv4 Address") }) {
                    Text("Copy")
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(12.dp))

    // Show IPv6 address
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Your Local IPv4 Address (for LAN):", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(viewModel.localIPv4, fontSize = 11.sp)
                }
                TextButton(onClick = { viewModel.copyToClipboard(viewModel.localIPv4, "Your Local IPv4 Address") }) {
                    Text("Copy")
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(12.dp))

    // Show IPv6 address
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Your IPv6 Address (Share This):", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(viewModel.publicIPv6, fontSize = 11.sp)
                }
                TextButton(onClick = { viewModel.copyToClipboard(viewModel.publicIPv6, "Your IPv6 Address") }) {
                    Text("Copy")
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(12.dp))

    // Client Public Key Input
    OutlinedTextField(
        value = viewModel.peerPublicKey,
        onValueChange = { viewModel.peerPublicKey = it },
        label = { Text("Client's Public Key") },
        placeholder = { Text("Paste client's public key here") },
        modifier = Modifier.fillMaxWidth()
    )

    Spacer(modifier = Modifier.height(8.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        TextButton(
            onClick = {
                viewModel.pasteFromClipboard { text ->
                    viewModel.peerPublicKey = text
                    viewModel.showToast("Client public key pasted")
                }
            }
        ) {
            Text("Paste Key")
        }
        TextButton(onClick = { viewModel.peerPublicKey = "" }) {
            Text("Clear")
        }
    }

    Spacer(modifier = Modifier.height(16.dp))

    // Start Exit Node Button with NAT Traversal
    Button(
        onClick = { viewModel.startExitNode() },
        enabled = viewModel.peerPublicKey.isNotEmpty() && viewModel.isValidWireGuardKey(viewModel.peerPublicKey),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
        modifier = Modifier.fillMaxWidth().height(48.dp)
    ) {
        Text("🌐 START EXIT NODE + NAT", fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }

    if (viewModel.peerPublicKey.isEmpty()) {
        Text(
            "⚠️ Need client's public key to start",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 8.dp)
        )
    } else if (!viewModel.isValidWireGuardKey(viewModel.peerPublicKey)) {
        Text(
            "⚠️ Invalid WireGuard key format",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 8.dp)
        )
    }
}

@Composable
fun ClientSetup(viewModel: VpnViewModel) {
    Text("Client Configuration:", fontSize = 14.sp, fontWeight = FontWeight.Medium)
    Spacer(modifier = Modifier.height(8.dp))

    // Exit Node Public Key Input
    OutlinedTextField(
        value = viewModel.peerPublicKey,
        onValueChange = { viewModel.peerPublicKey = it },
        label = { Text("Exit Node's Public Key") },
        placeholder = { Text("Paste exit node's public key here") },
        modifier = Modifier.fillMaxWidth()
    )

    Spacer(modifier = Modifier.height(8.dp))

    // Exit Node IPv6 Input
    OutlinedTextField(
        value = viewModel.peerIPv6Address,
        onValueChange = { viewModel.peerIPv6Address = it },
        label = { Text("Exit Node's IPv6 Address (Optional)") },
        placeholder = { Text("Paste exit node's IPv6 here") },
        modifier = Modifier.fillMaxWidth()
    )

    Spacer(modifier = Modifier.height(8.dp))

    // Exit Node IPv4 Input
    OutlinedTextField(
        value = viewModel.peerIPv4Address,
        onValueChange = { viewModel.peerIPv4Address = it },
        label = { Text("Exit Node's IPv4 Address (Optional)") },
        placeholder = { Text("Paste exit node's IPv4 here") },
        modifier = Modifier.fillMaxWidth()
    )

    Spacer(modifier = Modifier.height(8.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        TextButton(
            onClick = {
                viewModel.pasteFromClipboard { text ->
                    if (text.contains(":")) {
                        viewModel.peerIPv6Address = text
                        viewModel.showToast("IPv6 pasted")
                    } else if (text.contains(".")) {
                        viewModel.peerIPv4Address = text
                        viewModel.showToast("IPv4 pasted")
                    } else if (viewModel.isValidWireGuardKey(text)) {
                        viewModel.peerPublicKey = text
                        viewModel.showToast("Public key pasted")
                    }
                }
            }
        ) {
            Text("Paste")
        }
        TextButton(
            onClick = {
                viewModel.peerPublicKey = ""
                viewModel.peerIPv4Address = ""
                viewModel.peerIPv6Address = ""
            }
        ) {
            Text("Clear All")
        }
    }

    Spacer(modifier = Modifier.height(16.dp))

    // Connect Button
    Button(
        onClick = { viewModel.connectToExitNode() },
        enabled = viewModel.peerPublicKey.isNotEmpty() && (viewModel.peerIPv4Address.isNotEmpty() || viewModel.peerIPv6Address.isNotEmpty()) &&
                viewModel.isValidWireGuardKey(viewModel.peerPublicKey) && (viewModel.peerIPv4Address.isEmpty() || viewModel.isValidIPv4(viewModel.peerIPv4Address)) && (viewModel.peerIPv6Address.isEmpty() || viewModel.isValidIPv6(viewModel.peerIPv6Address)),
        modifier = Modifier.fillMaxWidth().height(48.dp)
    ) {
        Text("📱 CONNECT TO EXIT NODE", fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }

    if (viewModel.peerPublicKey.isEmpty() || (viewModel.peerIPv4Address.isEmpty() && viewModel.peerIPv6Address.isEmpty())) {
        Text(
            "⚠️ Need exit node's public key and an IP address (IPv4 or IPv6)",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 8.dp)
        )
    } else if (!viewModel.isValidWireGuardKey(viewModel.peerPublicKey)) {
        Text(
            "⚠️ Invalid WireGuard key format",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 8.dp)
        )
    } else if (viewModel.peerIPv4Address.isNotEmpty() && !viewModel.isValidIPv4(viewModel.peerIPv4Address)) {
        Text(
            "⚠️ Invalid IPv4 address format",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 8.dp)
        )
    } else if (viewModel.peerIPv6Address.isNotEmpty() && !viewModel.isValidIPv6(viewModel.peerIPv6Address)) {
        Text(
            "⚠️ Invalid IPv6 address format",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 8.dp)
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
                            viewModel.selectedMode == "exit" || viewModel.selectedMode == "exitserver" -> 
                                "✅ Exit Node + NAT Traversal + gVisor Active!"
                            viewModel.netstackActive -> 
                                "✅ WireGuard-Go + gVisor Netstack - Advanced Traffic Forwarding!"
                            else -> 
                                "✅ WireGuard-Go tunnel connected across networks!"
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

                    if (viewModel.selectedMode == "exit") {
                        Text("Exit Node Status:", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text("Connected Clients: ${viewModel.connectedClients}", fontSize = 12.sp)
                        Text("Last Handshake: ${viewModel.lastHandshakeTime}", fontSize = 12.sp)
                        
                        if (viewModel.netstackActive) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("gVisor Netstack:", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.secondary)
                            Text("Data Forwarded: ${viewModel.formatBytes(viewModel.netstackBytesForwarded)}", fontSize = 11.sp)
                            Text("Packets: ${viewModel.netstackPacketsProcessed} | Connections: ${viewModel.netstackActiveConnections}", fontSize = 11.sp)
                            
                            if (viewModel.natTraversalActive) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text("NAT Traversal:", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.tertiary)
                                Text("Type: ${viewModel.natType} | External: ${viewModel.externalIP}:${viewModel.externalPort}", fontSize = 11.sp)
                            }
                        }
                    } else if (viewModel.selectedMode == "server" || viewModel.selectedMode == "exitserver") {
                        // Server mode status
                        Text("${if (viewModel.selectedMode == "server") "VPN Server" else "Exit Node Server"} Status:", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        viewModel.serverStats?.let { stats ->
                            Text("Connected Clients: ${stats.connectedClients}", fontSize = 12.sp)
                            Text("Data Forwarded: ${viewModel.formatBytes(stats.bytesForwarded)}", fontSize = 12.sp)
                            
                            stats.gvisorStats?.let { gvisor ->
                                Spacer(modifier = Modifier.height(8.dp))
                                Text("Firestack + gVisor:", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.tertiary)
                                Text("Advanced Networking: ${viewModel.formatBytes(gvisor.bytesForwarded)}", fontSize = 11.sp)
                                Text("Packets: ${gvisor.packetsProcessed} | Connections: ${gvisor.activeConnections}", fontSize = 11.sp)
                            }
                        } ?: run {
                            Text("Server Active: ${if (viewModel.serverActive) "✅" else "❌"}", fontSize = 12.sp)
                            Text("Mode: ${ServerIntegration.getServerModeDisplayName(viewModel.serverMode)}", fontSize = 12.sp)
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
    Text("VPN Server Configuration:", fontSize = 14.sp, fontWeight = FontWeight.Medium)
    Text("Using Firestack for advanced server functionality", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(modifier = Modifier.height(8.dp))

    // Server configuration info
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text("Server Settings:", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text("• Network: 10.0.0.0/24", fontSize = 11.sp)
            Text("• Server IP: 10.0.0.1", fontSize = 11.sp)
            Text("• DNS: 8.8.8.8, 1.1.1.1", fontSize = 11.sp)
            Text("• Features: Traffic forwarding, Client management", fontSize = 11.sp)
        }
    }

    Spacer(modifier = Modifier.height(16.dp))

    // Start VPN Server Button
    Button(
        onClick = { viewModel.startVpnServer() },
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
        modifier = Modifier.fillMaxWidth().height(48.dp)
    ) {
        Text("🔧 START VPN SERVER", fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }

    Spacer(modifier = Modifier.height(8.dp))
    Text(
        "Starts a Firestack-based VPN server with advanced networking capabilities",
        fontSize = 11.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
fun ExitServerSetup(viewModel: VpnViewModel) {
    Text("Exit Node Server Configuration:", fontSize = 14.sp, fontWeight = FontWeight.Medium)
    Text("Using Firestack for high-performance exit node", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(modifier = Modifier.height(8.dp))

    // Exit server configuration info
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text("Exit Server + NAT Settings:", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text("• Network: 10.8.0.0/24", fontSize = 11.sp)
            Text("• Server IP: 10.8.0.1", fontSize = 11.sp)
            Text("• WireGuard Port: 51820", fontSize = 11.sp)
            Text("• NAT: STUN/UPnP/Hole punching", fontSize = 11.sp)
            Text("• tun2socks: gVisor netstack", fontSize = 11.sp)
        }
    }

    Spacer(modifier = Modifier.height(16.dp))

    // Start Exit Node Server Button
    Button(
        onClick = { viewModel.startExitNodeServer() },
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        modifier = Modifier.fillMaxWidth().height(48.dp)
    ) {
        Text("🚀 START EXIT NODE SERVER", fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }

    Spacer(modifier = Modifier.height(8.dp))
    Text(
        "Starts a Firestack-based exit node with NAT traversal and tun2socks integration",
        fontSize = 11.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}