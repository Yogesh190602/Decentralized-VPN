# Decentralized VPN App - Optimized for tun2socks.aar

## Overview
The app has been streamlined to just **two main modes**:

1. **🚀 SERVER MODE** - Complete VPN server with exit node, NAT traversal, and tun2socks
2. **📱 CLIENT MODE** - Connect to VPN servers with enhanced routing

## Key Features

### Architecture
- **WireGuard-Go** for secure tunneling
- **tun2socks.aar** for advanced packet processing via gVisor netstack
- **NAT Traversal** with STUN/UPnP support
- **Cross-platform compatibility** for mobile networks

### Server Mode Capabilities
- **Exit Node Server**: Routes client traffic through the server
- **NAT Traversal**: Automatic hole punching and port forwarding
- **gVisor Netstack**: Enhanced packet processing using tun2socks.aar
- **Traffic Optimization**: Advanced forwarding and connection management
- **Multi-client Support**: Handle multiple simultaneous connections

### Client Mode Features
- **Smart Connection**: Automatic detection of server configuration
- **Enhanced Routing**: gVisor netstack for optimized traffic handling
- **NAT Traversal Support**: Connect through restrictive networks
- **Real-time Stats**: Monitor data usage and connection quality

## Technical Implementation

### Dependencies
```kotlin
// Primary networking stack
implementation(files("libs/tun2socks.aar"))
implementation("com.wireguard.android:tunnel:1.0.20211029")

// NAT traversal and networking
implementation("com.squareup.okhttp3:okhttp:4.12.0")
implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
```

### Key Components
1. **VpnViewModel**: Central state management with coroutines
2. **GvisorNetworkForwarder**: tun2socks integration for packet processing
3. **NATTraversalManager**: Automatic NAT traversal and port mapping
4. **ServerIntegration**: VPN server management and client handling

### Configuration
- **Server Network**: 10.8.0.0/24 with IPv6 support
- **WireGuard Port**: 51820 (auto-discovery for NAT)
- **DNS**: 8.8.8.8, 1.1.1.1 with IPv6 fallback
- **MTU**: 1420 (optimized for mobile networks)

## Usage

### Server Mode Setup
1. Click "🚀 SERVER MODE"
2. Share your public key and IP address with clients
3. Server automatically starts with all features enabled
4. Monitor connected clients and traffic statistics

### Client Mode Setup
1. Click "📱 CLIENT MODE"
2. Paste server's public key and IP address
3. Click "CONNECT TO SERVER"
4. Enjoy enhanced VPN connection with tun2socks acceleration

## Advanced Features

### gVisor Netstack (tun2socks.aar)
- High-performance packet processing
- Advanced traffic shaping and optimization
- Memory-efficient connection handling
- Cross-platform compatibility

### NAT Traversal
- STUN server discovery
- UPnP automatic port forwarding
- Hole punching for peer-to-peer connections
- Fallback mechanisms for restrictive networks

### Real-time Monitoring
- Live traffic statistics
- Connection quality metrics
- NAT traversal status
- Client connection tracking (server mode)

## Security
- **End-to-end encryption** via WireGuard protocol
- **Perfect Forward Secrecy** with ephemeral key exchange
- **Protected sockets** to prevent traffic leaks
- **DNS leak protection** with secure DNS servers

This optimized version focuses on the essential VPN functionality while leveraging tun2socks.aar for enhanced performance and reliability.