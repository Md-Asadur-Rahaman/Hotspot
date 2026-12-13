package com.example.hotspot

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Build
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import androidx.room.Room
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.hotspot.data.HotspotDatabase
import com.example.hotspot.data.HotspotDatabaseMigrations
import com.example.hotspot.data.HotspotSettings
import com.example.hotspot.data.HotspotSettingsStore
import com.example.hotspot.data.MessageEntity
import com.example.hotspot.data.OutboxEntity
import com.example.hotspot.data.MessageExpiryWorker
import com.example.hotspot.data.PeerEntity
import com.example.hotspot.media.HotspotCameraPanel
import com.example.hotspot.media.HotspotQrScanner
import com.example.hotspot.media.IncomingFileReceiver
import com.example.hotspot.media.QrPairing
import com.example.hotspot.media.VoiceNoteRecorder
import com.example.hotspot.networking.ChatEvent
import com.example.hotspot.networking.ChatProtocolCodec
import com.example.hotspot.networking.ConnectionAlerts
import com.example.hotspot.networking.DiscoveryService
import com.example.hotspot.networking.LocalTcpTransport
import com.example.hotspot.networking.NsdDiscovery
import com.example.hotspot.security.BiometricLock
import com.example.hotspot.security.PinVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private data class NearbyHotspotDevice(
    val serviceName: String,
    val username: String,
    val host: String,
    val port: Int
) {
    val stableKey: String get() = "$host:$port"
}

/** Local interface IPv4 address displayed on the Connect screen. */
private data class DeviceIpv4Address(
    val address: String,
    val interfaceName: String,
    val priority: Int
)

/**
 * Enumerates active, usable private IPv4 addresses without depending on QR helper
 * implementation details. Runs from Dispatchers.IO at call sites.
 */
private fun localIpv4Addresses(): List<DeviceIpv4Address> = runCatching {
    val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
    interfaces.asSequence()
        .filter { networkInterface ->
            runCatching {
                networkInterface.isUp &&
                    !networkInterface.isLoopback &&
                    !networkInterface.isVirtual
            }.getOrDefault(false) &&
                !networkInterface.name.lowercase().let { name ->
                    name.startsWith("rmnet") || name.startsWith("ccmni") ||
                        name.startsWith("pdp") || name.startsWith("wwan") ||
                        name.startsWith("tun") || name.startsWith("tap") ||
                        name == "lo"
                }
        }
        .flatMap { networkInterface ->
            val name = networkInterface.name
            val priority = when {
                name.startsWith("wlan", ignoreCase = true) ||
                    name.startsWith("wifi", ignoreCase = true) -> 0
                name.startsWith("ap", ignoreCase = true) ||
                    name.startsWith("softap", ignoreCase = true) ||
                    name.startsWith("swlan", ignoreCase = true) -> 1
                name.startsWith("p2p", ignoreCase = true) -> 2
                name.startsWith("br", ignoreCase = true) ||
                    name.startsWith("eth", ignoreCase = true) -> 3
                else -> 5
            }
            networkInterface.inetAddresses.toList().asSequence()
                .filterIsInstance<Inet4Address>()
                .filter { address ->
                    !address.isAnyLocalAddress &&
                        !address.isLoopbackAddress &&
                        !address.isLinkLocalAddress &&
                        address.isSiteLocalAddress
                }
                .map { address ->
                    DeviceIpv4Address(
                        address = address.hostAddress.orEmpty(),
                        interfaceName = name,
                        priority = priority
                    )
                }
        }
        .filter { it.address.isNotBlank() }
        .distinctBy { it.address }
        .sortedWith(
            compareBy<DeviceIpv4Address> { it.priority }
                .thenBy { it.interfaceName }
                .thenBy { it.address }
        )
        .toList()
}.getOrDefault(emptyList())

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appContext = applicationContext
        val settingsStore = HotspotSettingsStore(appContext)
        val database = Room.databaseBuilder(appContext, HotspotDatabase::class.java, "hotspot.db")
            .addMigrations(
                HotspotDatabaseMigrations.MIGRATION_2_3,
                HotspotDatabaseMigrations.MIGRATION_3_4,
                HotspotDatabaseMigrations.MIGRATION_4_5,
                HotspotDatabaseMigrations.MIGRATION_5_6
            )
            .build()
        val discovery = NsdDiscovery(appContext, Executors.newSingleThreadExecutor())
        val fileReceiver = IncomingFileReceiver(appContext)
        val voiceRecorder = VoiceNoteRecorder(appContext)
        val pinVault = PinVault(appContext)
        val deviceId = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
            ?: UUID.randomUUID().toString()
        val expiryWork = PeriodicWorkRequestBuilder<MessageExpiryWorker>(15, TimeUnit.MINUTES).build()
        // WorkManager initialization and scheduling are intentionally kept off the UI thread.
        lifecycleScope.launch(Dispatchers.IO) {
            WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
                "hotspot-message-expiry", ExistingPeriodicWorkPolicy.KEEP, expiryWork
            )
        }

        setContent {
            val scope = rememberCoroutineScope()
            val settings by settingsStore.settings.collectAsStateWithLifecycle(initialValue = HotspotSettings())
            val savedPeers by database.dao().peers().collectAsStateWithLifecycle(initialValue = emptyList())
            var tab by remember { mutableStateOf(0) }
            // Only observe the messages table while the Chat tab is open.
            // This keeps cold-start work low on devices with long chat histories.
            val messages by produceState<List<MessageEntity>>(initialValue = emptyList(), key1 = tab) {
                if (tab == 1) {
                    database.dao().messages("local-peer").collect { value = it }
                } else {
                    value = emptyList()
                }
            }
            var username by remember(settings.username) { mutableStateOf(settings.username) }
            var hostAddress by remember { mutableStateOf("") }
            var hostPort by remember { mutableStateOf(8988) }
            var status by remember { mutableStateOf("অফলাইন") }
            var draft by remember(settings.chatDraft) { mutableStateOf(settings.chatDraft) }
            var peerName by remember { mutableStateOf("Peer") }
            var server by remember { mutableStateOf<LocalTcpTransport.Server?>(null) }
            var hostStarting by remember { mutableStateOf(false) }
            var client by remember { mutableStateOf<LocalTcpTransport.Client?>(null) }
            var discovered by remember { mutableStateOf(emptyList<NearbyHotspotDevice>()) }
            var discoveredPeer by remember { mutableStateOf<Pair<String, Int>?>(null) }
            var localAddresses by remember { mutableStateOf(emptyList<DeviceIpv4Address>()) }
            var qrHostAddress by remember { mutableStateOf("") }
            var qrError by remember { mutableStateOf("") }
            var unlocked by remember { mutableStateOf(!settings.lockEnabled) }
            var qr by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
            var selectedIds by remember { mutableStateOf(setOf<String>()) }
            var replyTo by remember { mutableStateOf<String?>(null) }
            var peerTyping by remember { mutableStateOf(false) }
            var scannerOpen by remember { mutableStateOf(false) }
            var cameraOpen by remember { mutableStateOf(false) }
            var recording by remember { mutableStateOf(false) }
            var pinDialog by remember { mutableStateOf(false) }
            var pinInput by remember { mutableStateOf("") }
            var pinSetup by remember { mutableStateOf(false) }
            var pinError by remember { mutableStateOf("") }

            val audioPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                if (granted) runCatching { voiceRecorder.start(); recording = true }
                    .onFailure { status = "Recording error: ${it.message}" }
            }
            val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> scannerOpen = granted }
            val cameraPagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> cameraOpen = granted }
            val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                scope.launch { settingsStore.update { it.copy(notifications = granted) } }
            }
            val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                if (uri != null) scope.launch {
                    runCatching {
                        val targetPath = withContext(Dispatchers.IO) {
                            val mime = contentResolver.getType(uri).orEmpty()
                            require(mime.startsWith("image/")) { "Choose an image file" }
                            val target = File(filesDir, "profile-avatar-${deviceId.take(12)}.img")
                            val temporary = File(filesDir, "profile-avatar-${deviceId.take(12)}.tmp")
                            contentResolver.openInputStream(uri)?.use { input -> temporary.outputStream().use { output ->
                                val buffer = ByteArray(16 * 1024)
                                var total = 0L
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    total += count
                                    require(total <= 5L * 1024 * 1024) { "Avatar image must be 5 MB or smaller" }
                                    output.write(buffer, 0, count)
                                }
                            } } ?: error("Cannot read selected image")
                            val validatedAvatar = decodeAvatarBitmap(temporary.absolutePath)
                                ?: error("Invalid image file")
                            validatedAvatar.recycle()
                            target.delete()
                            check(temporary.renameTo(target)) { "Cannot save profile image" }
                            target.absolutePath
                        }
                        settingsStore.update { it.copy(avatarImagePath = targetPath) }
                        runCatching { sendEvent(createProfileEvent(deviceId, username, settings.avatar, targetPath), client, server, database) }
                    }.onFailure {
                        withContext(Dispatchers.IO) {
                            File(filesDir, "profile-avatar-${deviceId.take(12)}.tmp").delete()
                        }
                        status = "Avatar error: ${it.message}"
                    }
                }
            }
            val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) scope.launch {
                    runCatching {
                        val saved = withContext(Dispatchers.IO) {
                            val originalName = queryDisplayName(uri) ?: "attachment.bin"
                            val mime = contentResolver.getType(uri) ?: "application/octet-stream"
                            val folder = File(filesDir, "attachments").apply { mkdirs() }
                            val safeExtension = originalName.substringAfterLast('.', "bin")
                                .replace(Regex("[^A-Za-z0-9]"), "").take(10).ifBlank { "bin" }
                            val target = File(folder, "file-${UUID.randomUUID()}.$safeExtension")
                            var total = 0L
                            contentResolver.openInputStream(uri)?.use { input ->
                                target.outputStream().use { output ->
                                    val buffer = ByteArray(32 * 1024)
                                    while (true) {
                                        val count = input.read(buffer)
                                        if (count < 0) break
                                        total += count
                                        require(total <= 200L * 1024 * 1024) { "Attachment exceeds 200 MB" }
                                        output.write(buffer, 0, count)
                                    }
                                }
                            } ?: error("Cannot open selected file")
                            Triple(target, originalName, mime)
                        }
                        sendPreparedFile(saved.first, saved.second, saved.third, client, server)
                        database.dao().saveMessage(
                            MessageEntity(
                                UUID.randomUUID().toString(), "local-peer", "me",
                                "Sent file: ${saved.second}", kind = "file",
                                attachmentPath = saved.first.absolutePath
                            )
                        )
                    }.onFailure { status = "File send error: ${it.message}" }
                }
            }

            suspend fun startHostNow() {
                require(client == null) { "This phone is already connected as Client. Disconnect before starting Host." }
                if (server != null || hostStarting) return
                hostStarting = true
                try {
                    val newServer = LocalTcpTransport.startServer(
                        8988,
                        onMessage = { raw ->
                            scope.launch {
                                runCatching {
                                    handleIncoming(raw, database, fileReceiver, client, server) { peerTyping = it }
                                }.onFailure { status = "Receive error: ${it.message}" }
                            }
                        },
                        onConnection = { connected ->
                            status = if (connected) "Host connected to Client" else "Host waiting for Client"
                            if (settings.notifications) ConnectionAlerts.play(this@MainActivity)
                            if (connected) scope.launch {
                                runCatching {
                                    sendEvent(
                                        createProfileEvent(deviceId, username, settings.avatar, settings.avatarImagePath),
                                        client, server, database
                                    )
                                }
                                runCatching { flushOutbox(database, client, server) }
                            }
                        }
                    )
                    server = newServer
                    localAddresses = withContext(Dispatchers.IO) { localIpv4Addresses() }
                    if (qrHostAddress !in localAddresses.map { it.address }) {
                        qrHostAddress = localAddresses.firstOrNull()?.address.orEmpty()
                    }
                    settingsStore.update { it.copy(preferredRole = "host") }
                    ContextCompat.startForegroundService(
                        this@MainActivity,
                        Intent(this@MainActivity, DiscoveryService::class.java)
                    )
                    discovery.publish(username, 8988, deviceId.take(12)) { code ->
                        status = "Host active · discovery warning ($code); share your IP manually."
                    }
                    status = "Host active · port 8988"
                } finally {
                    hostStarting = false
                }
            }

            suspend fun connectToHostIp(ip: String, port: Int = 8988, displayName: String = "Host") {
                require(server == null) { "This device is the Host. The other phone should connect to this device." }
                require(isValidIpv4Address(ip)) { "Enter a valid Host IPv4 address." }
                hostAddress = ip
                hostPort = port
                connectToPeer(
                    ip, port, displayName, deviceId, username, settings.avatar,
                    settings.avatarImagePath, database, fileReceiver,
                    { client }, { client = it }, { client = null },
                    { status = it }, settings.notifications, scope
                )
                settingsStore.update { it.copy(preferredRole = "client") }
            }

            suspend fun refreshLocalAddresses() {
                localAddresses = withContext(Dispatchers.IO) { localIpv4Addresses() }
                if (qrHostAddress !in localAddresses.map { it.address }) {
                    qrHostAddress = localAddresses.firstOrNull()?.address.orEmpty()
                }
            }

            LaunchedEffect(Unit) {
                refreshLocalAddresses()
            }
            LaunchedEffect(tab) {
                if (tab == 0 || tab == 2) refreshLocalAddresses()
            }

            LaunchedEffect(settings.preferredRole) {
                if (settings.preferredRole == "host" && server == null) {
                    runCatching { startHostNow() }
                        .onFailure { status = "Could not restore Host: ${it.message}. Turn on this phone's hotspot and retry." }
                }
            }
            LaunchedEffect(settings.lockEnabled) {
                if (settings.lockEnabled) {
                    unlocked = false
                    BiometricLock.prompt(this@MainActivity) { unlocked = it }
                } else unlocked = true
            }
            DisposableEffect(Unit) {
                val addressObserver = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        scope.launch { refreshLocalAddresses() }
                    }
                }
                lifecycle.addObserver(addressObserver)
                onDispose { lifecycle.removeObserver(addressObserver) }
            }
            DisposableEffect(settings.lockEnabled) {
                val observer = LifecycleEventObserver { _, event ->
                    if (settings.lockEnabled && event == Lifecycle.Event.ON_STOP) {
                        unlocked = false
                    } else if (settings.lockEnabled && event == Lifecycle.Event.ON_START) {
                        BiometricLock.prompt(this@MainActivity) { unlocked = it }
                    }
                }
                lifecycle.addObserver(observer)
                onDispose { lifecycle.removeObserver(observer) }
            }
            LaunchedEffect(tab, messages) {
                if (tab == 1) messages.filter { it.senderId == "peer" && it.status == "received" }.forEach { message ->
                    database.dao().updateStatus(message.id, "seen")
                    runCatching { sendEvent(ChatEvent.Receipt(message.id, ChatEvent.Receipt.State.SEEN), client, server, database) }
                    if (message.deleteAfterRead) {
                        database.dao().deleteForMe(listOf(message.id))
                        runCatching { sendEvent(ChatEvent.Delete(listOf(message.id), true), client, server, database) }
                    }
                }
            }
            LaunchedEffect(draft) {
                delay(450)
                if (draft != settings.chatDraft) {
                    settingsStore.update { it.copy(chatDraft = draft) }
                }
            }
            LaunchedEffect(draft, client, server) {
                delay(350)
                if (client != null || server != null) runCatching { sendEvent(ChatEvent.Typing(draft.isNotBlank()), client, server, database) }
            }
            val latestDiscoveredPeer by rememberUpdatedState(discoveredPeer)
            LaunchedEffect(settings.autoReconnect, savedPeers, client, server) {
                if (!settings.autoReconnect || settings.preferredRole != "client" || client != null || server != null) return@LaunchedEffect
                val candidates = savedPeers.filter { it.host.isNotBlank() && it.host != "0.0.0.0" }
                if (candidates.isEmpty()) return@LaunchedEffect

                try {
                    // Keep one discovery session alive. A newly discovered endpoint must not
                    // restart this effect and repeatedly tear down/recreate NSD discovery.
                    discovery.discover({ serviceName, host, port ->
                        val match = candidates.firstOrNull { peer ->
                            serviceName.contains(peer.deviceId.take(12), ignoreCase = true) ||
                                serviceName.contains(peer.username.replace(Regex("[^A-Za-z0-9_-]"), "_"), ignoreCase = true)
                        }
                        if (match != null) discoveredPeer = host to port
                    })

                    var backoffMs = 2_000L
                    while (client == null && server == null) {
                        val peer = candidates.first()
                        val endpoint = latestDiscoveredPeer ?: (peer.host to peer.portOrDefault())
                        hostAddress = endpoint.first
                        hostPort = endpoint.second
                        val connected = runCatching {
                            connectToPeer(
                                endpoint.first, endpoint.second, peer.username, deviceId,
                                username, settings.avatar, settings.avatarImagePath,
                                database, fileReceiver, { client }, { client = it }, { client = null },
                                { status = it }, settings.notifications, scope
                            )
                        }.isSuccess
                        if (connected) break
                        delay(backoffMs)
                        backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
                    }
                } finally {
                    discovery.stopDiscovery()
                }
            }
            DisposableEffect(Unit) {
                onDispose {
                    discovery.close(); server?.close(); client?.close(); fileReceiver.close(); voiceRecorder.cancel(); database.close()
                    stopService(Intent(this@MainActivity, DiscoveryService::class.java))
                }
            }

            MaterialTheme(
                colorScheme = if (settings.darkTheme) {
                    darkColorScheme(
                        primary = Color(0xFF8BB9FF),
                        secondary = Color(0xFF9ADBCB),
                        surface = Color(0xFF101923),
                        background = Color(0xFF0B1118)
                    )
                } else {
                    lightColorScheme(
                        primary = Color(0xFF155EEF),
                        secondary = Color(0xFF087E70),
                        surface = Color(0xFFFFFFFF),
                        background = Color(0xFFF4F7FB)
                    )
                }
            ) {
                if (!unlocked) {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Default.Lock, null, modifier = Modifier.size(48.dp))
                        Text("Hotspot locked", style = MaterialTheme.typography.titleLarge)
                        if (BiometricLock.canAuthenticate(this@MainActivity)) {
                            Button(onClick = { BiometricLock.prompt(this@MainActivity) { unlocked = it } }) {
                                Text("Use fingerprint / device lock")
                            }
                        }
                        OutlinedTextField(
                            pinInput,
                            { pinInput = it.filter(Char::isDigit).take(12) },
                            label = { Text("PIN") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                        )
                        Button(onClick = {
                            val enteredPin = pinInput
                            pinInput = ""
                            scope.launch {
                                val valid = withContext(Dispatchers.Default) {
                                    pinVault.verify(enteredPin.toCharArray())
                                }
                                unlocked = valid
                                if (!valid) pinError = "ভুল PIN"
                            }
                        }) { Text("Unlock with PIN") }
                        if (pinError.isNotBlank()) Text(pinError, color = MaterialTheme.colorScheme.error)
                    }
                } else Scaffold(
                    topBar = {
                        TopAppBar(
                            title = {
                                Column {
                                    Text("Hotspot", fontWeight = FontWeight.Bold)
                                    Text(
                                        when (tab) {
                                            0 -> "Local connection"
                                            1 -> "Private chat"
                                            else -> "Profile & preferences"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            actions = {
                                IconButton(onClick = {
                                    scope.launch { settingsStore.update { it.copy(darkTheme = !it.darkTheme) } }
                                }) {
                                    Icon(
                                        if (settings.darkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                                        "Toggle theme"
                                    )
                                }
                            }
                        )
                    },
                    bottomBar = {
                        NavigationBar {
                            NavigationBarItem(
                                selected = tab == 0,
                                onClick = { tab = 0 },
                                icon = { Icon(Icons.Default.Wifi, null) },
                                label = { Text("Connect") }
                            )
                            NavigationBarItem(
                                selected = tab == 1,
                                onClick = { tab = 1 },
                                icon = { Icon(Icons.Default.Chat, null) },
                                label = { Text("Chat") }
                            )
                            NavigationBarItem(
                                selected = tab == 2,
                                onClick = { tab = 2 },
                                icon = { Icon(Icons.Default.Settings, null) },
                                label = { Text("Settings") }
                            )
                        }
                    }
                ) { padding ->
                    Column(
                        Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp, vertical = 12.dp).then(
                            if (tab == 1) Modifier else Modifier.verticalScroll(rememberScrollState())
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = when {
                                server != null -> Color(0xFF0B7954).copy(alpha = if (settings.darkTheme) 0.30f else 0.10f)
                                client != null -> MaterialTheme.colorScheme.primaryContainer
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Wifi, null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.size(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        when {
                                            server != null -> "HOST · waiting for / connected to Client"
                                            client != null -> "CLIENT · connected to Host"
                                            else -> "Not connected"
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(status, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }

                        when (tab) {
                            // CONNECT HOME: show this phone's IP, Host control and IP-only client connection.
                            0 -> {
                                Card(shape = RoundedCornerShape(24.dp)) {
                                    Column(
                                        Modifier.fillMaxWidth().padding(18.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Text("এই ডিভাইসের IP Address", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                        Text(
                                            "Hotspot চালু করা ফোনে Start Host চাপুন। অন্য ফোনটি সেই Wi-Fi-তে যুক্ত হয়ে নিচের Host IP দিয়ে Connect করবে।",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (localAddresses.isEmpty()) {
                                            Text(
                                                "Wi-Fi / Hotspot চালু করে IP Refresh করুন।",
                                                color = MaterialTheme.colorScheme.error,
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                        } else {
                                            localAddresses.forEach { address ->
                                                Surface(
                                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                                    shape = RoundedCornerShape(14.dp),
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Row(
                                                        Modifier.fillMaxWidth().padding(12.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Column(Modifier.weight(1f)) {
                                                            Text(address.address, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                                            Text("${address.interfaceName} · IPv4", style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                        }
                                                        TextButton(onClick = { qrHostAddress = address.address }) {
                                                            Text(if (qrHostAddress == address.address) "Selected" else "Select")
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        OutlinedButton(
                                            onClick = { scope.launch { refreshLocalAddresses(); status = "IP address list refreshed" } },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Icon(Icons.Default.Wifi, null)
                                            Spacer(Modifier.size(8.dp))
                                            Text("Refresh IP addresses")
                                        }
                                        if (server == null) {
                                            Button(
                                                onClick = {
                                                    scope.launch {
                                                        runCatching { startHostNow() }
                                                            .onFailure { status = "Host error: ${it.message}" }
                                                    }
                                                },
                                                enabled = !hostStarting,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Icon(Icons.Default.Wifi, null)
                                                Spacer(Modifier.size(8.dp))
                                                Text(if (hostStarting) "Starting Host…" else "Start Host on this phone")
                                            }
                                        } else {
                                            OutlinedButton(
                                                onClick = {
                                                    server?.close()
                                                    server = null
                                                    discovery.stopPublishing()
                                                    stopService(Intent(this@MainActivity, DiscoveryService::class.java))
                                                    scope.launch { settingsStore.update { it.copy(preferredRole = "manual") } }
                                                    status = "Host stopped"
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            ) { Text("Stop Host") }
                                        }
                                    }
                                }

                                Card(shape = RoundedCornerShape(24.dp)) {
                                    Column(
                                        Modifier.fillMaxWidth().padding(18.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text("Connect to Host", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                        Text(
                                            "শুধু Host ফোনের IPv4 address লিখুন। Username ও Port দেওয়ার প্রয়োজন নেই; Port 8988 স্বয়ংক্রিয়ভাবে ব্যবহার হবে।",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        OutlinedTextField(
                                            value = hostAddress,
                                            onValueChange = { hostAddress = it.filter { ch -> ch.isDigit() || ch == '.' }.take(15) },
                                            label = { Text("Host IP address") },
                                            placeholder = { Text("যেমন: 192.168.43.1") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Button(
                                            onClick = {
                                                scope.launch {
                                                    runCatching {
                                                        connectToHostIp(hostAddress.trim(), 8988, "Host at ${hostAddress.trim()}")
                                                    }.onFailure { status = "Connect error: ${it.message}" }
                                                }
                                            },
                                            enabled = client == null && server == null && hostAddress.isNotBlank(),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Icon(Icons.Default.Wifi, null)
                                            Spacer(Modifier.size(8.dp))
                                            Text("Connect using IP")
                                        }
                                        if (client != null) {
                                            OutlinedButton(
                                                onClick = {
                                                    client?.close()
                                                    client = null
                                                    scope.launch { settingsStore.update { it.copy(preferredRole = "manual") } }
                                                    status = "Client disconnected"
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            ) { Text("Disconnect") }
                                        }
                                    }
                                }
                            }

                            // CHAT: camera is available beside the composer, not as a separate tab.
                            1 -> {
                                Text("Messages", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                if (client == null && server == null) {
                                    Text(
                                        "প্রথমে Connect পেজ থেকে Host চালু করুন অথবা Host-এর IP দিয়ে যুক্ত হন।",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (peerTyping) Text("Peer is typing…", color = MaterialTheme.colorScheme.primary)
                                replyTo?.let {
                                    Text("Replying to: ${it.take(48)}")
                                    TextButton(onClick = { replyTo = null }) { Text("Cancel reply") }
                                }
                                LazyColumn(
                                    Modifier.weight(1f).fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(messages, key = { it.id }) { message ->
                                        Surface(
                                            color = if (message.senderId == "me") MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.secondaryContainer,
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier.fillMaxWidth().pointerInput(message.id) {
                                                var dragTotal = 0f
                                                detectHorizontalDragGestures(
                                                    onHorizontalDrag = { change, amount -> dragTotal += amount; change.consume() },
                                                    onDragEnd = { if (kotlin.math.abs(dragTotal) > 60f) replyTo = message.id; dragTotal = 0f },
                                                    onDragCancel = { dragTotal = 0f }
                                                )
                                            }
                                        ) {
                                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(
                                                        message.body,
                                                        Modifier.combinedClickable(
                                                            onClick = { replyTo = message.id },
                                                            onLongClick = { selectedIds = selectedIds + message.id }
                                                        )
                                                    )
                                                    message.replyTo?.let { Text("↳ Reply to ${it.take(12)}", style = MaterialTheme.typography.labelSmall) }
                                                    message.reaction?.let { Text(it) }
                                                    message.attachmentPath?.let { path ->
                                                        TextButton(onClick = { openAttachment(File(path)) }) { Text("Open attachment") }
                                                    }
                                                }
                                                TextButton(onClick = {
                                                    scope.launch {
                                                        val emoji = if (message.reaction == "❤️") "😂" else "❤️"
                                                        database.dao().setReaction(message.id, emoji)
                                                        runCatching { sendEvent(ChatEvent.Reaction(message.id, emoji), client, server, database) }
                                                    }
                                                }) { Text("☺") }
                                                Checkbox(
                                                    selectedIds.contains(message.id),
                                                    { checked -> selectedIds = if (checked) selectedIds + message.id else selectedIds - message.id }
                                                )
                                                Text(message.status, style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                                if (selectedIds.isNotEmpty()) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = {
                                            scope.launch { database.dao().deleteForMe(selectedIds.toList()); selectedIds = emptySet() }
                                        }) { Text("Delete for me") }
                                        OutlinedButton(onClick = {
                                            scope.launch {
                                                val ids = selectedIds.toList()
                                                database.dao().markDeletedForEveryone(ids)
                                                runCatching { sendEvent(ChatEvent.Delete(ids, true), client, server, database) }
                                                selectedIds = emptySet()
                                            }
                                        }) { Text("Delete for everyone") }
                                    }
                                }
                                if (cameraOpen) {
                                    Card(shape = RoundedCornerShape(18.dp)) {
                                        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text("Camera", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                            HotspotCameraPanel(
                                                Modifier.fillMaxWidth().height(260.dp),
                                                onPhotoSaved = { photo ->
                                                    cameraOpen = false
                                                    scope.launch {
                                                        runCatching {
                                                            val savedPhoto = withContext(Dispatchers.IO) {
                                                                val folder = File(filesDir, "attachments").apply { mkdirs() }
                                                                val target = File(folder, "photo-${System.currentTimeMillis()}.jpg")
                                                                photo.inputStream().use { input -> target.outputStream().use { output -> input.copyTo(output) } }
                                                                target
                                                            }
                                                            val id = UUID.randomUUID().toString()
                                                            sendPreparedFile(savedPhoto, savedPhoto.name, "image/jpeg", client, server)
                                                            database.dao().saveMessage(
                                                                MessageEntity(
                                                                    id, "local-peer", "me", "Photo: ${savedPhoto.name}",
                                                                    kind = "image", attachmentPath = savedPhoto.absolutePath
                                                                )
                                                            )
                                                        }.onFailure { status = "Photo send error: ${it.message}" }
                                                        withContext(Dispatchers.IO) { photo.delete() }
                                                    }
                                                },
                                                onError = { status = it }
                                            )
                                            TextButton(onClick = { cameraOpen = false }) { Text("Close camera") }
                                        }
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    IconButton(onClick = { filePicker.launch(arrayOf("*/*")) }) {
                                        Icon(Icons.Default.AttachFile, "Attach file")
                                    }
                                    IconButton(onClick = {
                                        if (cameraOpen) {
                                            cameraOpen = false
                                        } else if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                            cameraOpen = true
                                        } else {
                                            cameraPagePermission.launch(Manifest.permission.CAMERA)
                                        }
                                    }) { Icon(Icons.Default.CameraAlt, "Camera") }
                                    IconButton(onClick = {
                                        if (recording) {
                                            val voice = voiceRecorder.stop()
                                            recording = false
                                            if (voice != null) scope.launch {
                                                runCatching {
                                                    val savedVoice = withContext(Dispatchers.IO) {
                                                        val folder = File(filesDir, "attachments").apply { mkdirs() }
                                                        val target = File(folder, "voice-${UUID.randomUUID()}.m4a")
                                                        voice.inputStream().use { input -> target.outputStream().use { output -> input.copyTo(output) } }
                                                        target
                                                    }
                                                    sendPreparedFile(savedVoice, savedVoice.name, "audio/mp4", client, server)
                                                    database.dao().saveMessage(
                                                        MessageEntity(
                                                            UUID.randomUUID().toString(), "local-peer", "me", "Voice note",
                                                            kind = "voice", attachmentPath = savedVoice.absolutePath
                                                        )
                                                    )
                                                }.onFailure { status = "Voice send error: ${it.message}" }
                                                withContext(Dispatchers.IO) { voice.delete() }
                                            }
                                        } else if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                            runCatching { voiceRecorder.start(); recording = true }
                                                .onFailure { status = "Recording error: ${it.message}" }
                                        } else {
                                            audioPermission.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    }) { Icon(if (recording) Icons.Default.Stop else Icons.Default.Mic, "Voice note") }
                                    OutlinedTextField(
                                        draft,
                                        { draft = it.take(20_000) },
                                        Modifier.weight(1f),
                                        placeholder = { Text("Write a message") },
                                        maxLines = 3
                                    )
                                    FilledIconButton(onClick = {
                                        val value = draft.trim()
                                        if (value.isNotEmpty()) scope.launch {
                                            runCatching {
                                                val ttl = settings.autoDeleteSeconds
                                                val deleteAfterRead = ttl == -1
                                                val expiresAt = if (ttl > 0) System.currentTimeMillis() + ttl * 1000L else null
                                                val id = UUID.randomUUID().toString()
                                                sendEvent(ChatEvent.Text(id, value, replyTo, expiresAt, deleteAfterRead), client, server, database)
                                                val item = MessageEntity(
                                                    id, "local-peer", "me", value,
                                                    expiresAt = expiresAt, replyTo = replyTo,
                                                    deleteAfterRead = deleteAfterRead
                                                )
                                                database.dao().saveMessage(item)
                                                scheduleExpiry(id, expiresAt)
                                                draft = ""
                                                replyTo = null
                                            }.onFailure { status = "Send error: ${it.message}" }
                                        }
                                    }) { Icon(Icons.Default.Send, "Send") }
                                }
                            }

                            // SETTINGS: profile, discovery, QR pairing, preferences and privacy live here.
                            2 -> {
                                Card(shape = RoundedCornerShape(24.dp)) {
                                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text("Profile", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                        OutlinedTextField(
                                            username,
                                            { username = it.take(32) },
                                            label = { Text("Your display name") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        val avatarBitmap = rememberAvatarBitmap(settings.avatarImagePath)
                                        if (avatarBitmap != null) {
                                            Image(
                                                avatarBitmap.asImageBitmap(), "Profile avatar",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.size(72.dp).clip(CircleShape)
                                            )
                                        } else {
                                            Text(settings.avatar, style = MaterialTheme.typography.headlineLarge)
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            listOf("🙂", "😎", "🦊", "🐼", "🚀", "🌻").forEach { emoji ->
                                                FilterChip(
                                                    selected = settings.avatar == emoji,
                                                    onClick = {
                                                        scope.launch {
                                                            settingsStore.update { it.copy(avatar = emoji) }
                                                            runCatching {
                                                                sendEvent(
                                                                    createProfileEvent(deviceId, username, emoji, settings.avatarImagePath),
                                                                    client, server, database
                                                                )
                                                            }
                                                        }
                                                    },
                                                    label = { Text(emoji) }
                                                )
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(onClick = { avatarPicker.launch("image/*") }) { Text("Choose photo") }
                                            Button(onClick = {
                                                scope.launch {
                                                    val clean = username.trim().ifBlank { "Guest" }
                                                    settingsStore.update { it.copy(username = clean) }
                                                    runCatching {
                                                        sendEvent(
                                                            createProfileEvent(deviceId, clean, settings.avatar, settings.avatarImagePath),
                                                            client, server, database
                                                        )
                                                    }
                                                    status = "Profile saved"
                                                }
                                            }) { Text("Save profile") }
                                        }
                                        Text("Device ID: ${deviceId.take(12)}", style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }

                                Card(shape = RoundedCornerShape(24.dp)) {
                                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text("Nearby devices", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                        Text("একই Wi-Fi / Hotspot-এ থাকা Hotspot অ্যাপ ডিভাইস খুঁজুন। Manual connection-এর জন্য Connect পেজে শুধু IP লাগে।",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(onClick = {
                                                scope.launch {
                                                    runCatching {
                                                        refreshLocalAddresses()
                                                        discovery.discover({ name, host, port ->
                                                            val friendlyName = name.removePrefix("Hotspot-").substringBeforeLast("-").ifBlank { name }
                                                            val item = NearbyHotspotDevice(name, friendlyName, host, port)
                                                            discovered = (discovered.filterNot { it.stableKey == item.stableKey } + item)
                                                                .sortedBy { it.host }
                                                        }, { code -> status = "Discovery error ($code)" })
                                                        status = "Searching nearby devices…"
                                                    }.onFailure { status = "Discovery error: ${it.message}" }
                                                }
                                            }, modifier = Modifier.weight(1f)) { Text("Find devices") }
                                            OutlinedButton(onClick = {
                                                discovery.stopDiscovery()
                                                discovered = emptyList()
                                                status = "Device search stopped"
                                            }, modifier = Modifier.weight(1f)) { Text("Stop search") }
                                        }
                                        if (discovered.isEmpty()) {
                                            Text("কোনো Hotspot app device পাওয়া যায়নি। দুই ফোন একই Wi-Fi-তে রাখুন এবং Host চালু রাখুন।",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        } else {
                                            discovered.forEach { peer ->
                                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                                    Column(Modifier.weight(1f)) {
                                                        Text(peer.username, fontWeight = FontWeight.SemiBold)
                                                        Text("${peer.host}:${peer.port}", style = MaterialTheme.typography.bodySmall)
                                                    }
                                                    TextButton(onClick = {
                                                        hostAddress = peer.host
                                                        tab = 0
                                                        scope.launch {
                                                            runCatching { connectToHostIp(peer.host, peer.port, peer.username) }
                                                                .onFailure { status = "Connect error: ${it.message}" }
                                                        }
                                                    }) { Text("Connect") }
                                                }
                                            }
                                        }
                                        if (savedPeers.isNotEmpty()) {
                                            Text("Saved devices", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                            savedPeers.forEach { peer ->
                                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                                    Column(Modifier.weight(1f)) {
                                                        Text(peer.username, fontWeight = FontWeight.Medium)
                                                        Text(peer.host.ifBlank { "IP not saved" }, style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    }
                                                    if (peer.host.isNotBlank()) TextButton(onClick = {
                                                        hostAddress = peer.host
                                                        tab = 0
                                                    }) { Text("Use IP") }
                                                }
                                            }
                                        }
                                    }
                                }

                                Card(shape = RoundedCornerShape(24.dp)) {
                                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text("QR pairing", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                        Text("Host ফোনে QR তৈরি করুন। Client ফোনে স্ক্যান করে একই IP ও Port দিয়ে যুক্ত করুন।",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        localAddresses.forEach { address ->
                                            TextButton(onClick = { qrHostAddress = address.address }) {
                                                Text("${if (qrHostAddress == address.address) "✓ " else ""}${address.address} (${address.interfaceName})")
                                            }
                                        }
                                        OutlinedButton(
                                            enabled = server != null,
                                            onClick = {
                                                scope.launch {
                                                    runCatching {
                                                        qrError = ""
                                                        refreshLocalAddresses()
                                                        val chosen = qrHostAddress.takeIf { selected -> localAddresses.any { it.address == selected } }
                                                            ?: localAddresses.firstOrNull()?.address
                                                            ?: error("No usable local IPv4 address. Turn on Wi-Fi hotspot first.")
                                                        val generated = withContext(Dispatchers.Default) {
                                                            QrPairing.createPairingQr(chosen, 8988, deviceId.take(12), username)
                                                        }
                                                        qr?.recycle()
                                                        qr = generated
                                                        qrHostAddress = chosen
                                                        status = "Host QR ready · $chosen:8988"
                                                    }.onFailure { qrError = it.message ?: "Could not create QR" }
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Icon(Icons.Default.QrCode, null)
                                            Spacer(Modifier.size(8.dp))
                                            Text("Generate Host QR")
                                        }
                                        if (qrError.isNotBlank()) Text(qrError, color = MaterialTheme.colorScheme.error)
                                        qr?.let { bitmap ->
                                            Image(
                                                bitmap.asImageBitmap(), "Hotspot pairing QR",
                                                Modifier.align(Alignment.CenterHorizontally).size(220.dp)
                                            )
                                            Text("$qrHostAddress:8988", modifier = Modifier.align(Alignment.CenterHorizontally))
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                                    scannerOpen = true
                                                } else {
                                                    cameraPermission.launch(Manifest.permission.CAMERA)
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Icon(Icons.Default.QrCodeScanner, null)
                                            Spacer(Modifier.size(8.dp))
                                            Text("Scan pairing QR")
                                        }
                                        if (scannerOpen) {
                                            HotspotQrScanner(
                                                Modifier.fillMaxWidth().height(220.dp),
                                                onCode = { raw ->
                                                    val pairing = QrPairing.parsePairingQr(raw)
                                                    if (pairing == null) {
                                                        status = "Invalid Hotspot QR. Scan a QR created by this app."
                                                    } else {
                                                        scannerOpen = false
                                                        scope.launch {
                                                            runCatching {
                                                                connectToHostIp(pairing.host, pairing.port, pairing.username)
                                                            }.onFailure { status = "QR connection failed: ${it.message}" }
                                                        }
                                                    }
                                                },
                                                onError = { status = "QR scanner error: $it" }
                                            )
                                            TextButton(onClick = { scannerOpen = false }) { Text("Close scanner") }
                                        }
                                    }
                                }

                                Card(shape = RoundedCornerShape(24.dp)) {
                                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text("Appearance & behavior", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                        SettingSwitch("Dark theme", settings.darkTheme) { value ->
                                            scope.launch { settingsStore.update { it.copy(darkTheme = value) } }
                                        }
                                        SettingSwitch("Auto reconnect to saved Host", settings.autoReconnect) { value ->
                                            scope.launch { settingsStore.update { it.copy(autoReconnect = value) } }
                                        }
                                        SettingSwitch("Notifications / connection alerts", settings.notifications) { value ->
                                            if (value && Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            } else {
                                                scope.launch { settingsStore.update { it.copy(notifications = value) } }
                                            }
                                        }
                                    }
                                }

                                Card(shape = RoundedCornerShape(24.dp)) {
                                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text("Privacy & message settings", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                        SettingSwitch("Biometric / PIN app lock", settings.lockEnabled) { value ->
                                            if (value && !BiometricLock.canAuthenticate(this@MainActivity) && !pinVault.hasPin()) {
                                                pinDialog = true
                                                pinSetup = true
                                                pinError = "Set a PIN before enabling app lock"
                                            } else {
                                                scope.launch {
                                                    settingsStore.update { it.copy(lockEnabled = value) }
                                                    unlocked = !value
                                                }
                                            }
                                        }
                                        Button(onClick = {
                                            pinDialog = true
                                            pinSetup = true
                                            pinInput = ""
                                            pinError = ""
                                        }) { Text(if (pinVault.hasPin()) "Change PIN" else "Set PIN") }
                                        Text("Auto-delete messages", style = MaterialTheme.typography.titleSmall)
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            listOf(0, -1, 10, 60, 3600).forEach { seconds ->
                                                FilterChip(
                                                    selected = settings.autoDeleteSeconds == seconds,
                                                    onClick = { scope.launch { settingsStore.update { it.copy(autoDeleteSeconds = seconds) } } },
                                                    label = { Text(when (seconds) {
                                                        0 -> "Off"
                                                        -1 -> "After read"
                                                        10 -> "10 sec"
                                                        60 -> "1 min"
                                                        else -> "1 hour"
                                                    }) }
                                                )
                                            }
                                        }
                                        Text(
                                            "Profile, preferences, saved devices, messages and pending messages are stored locally. A live socket is reconnected when the app opens again; the phone's hotspot must remain enabled for Host mode.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            "Security note: messages use AES-256-GCM with RSA-OAEP session key wrapping. Peer public-key identity confirmation is not implemented yet.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (pinDialog) AlertDialog(
                    onDismissRequest = { pinDialog = false },
                    title = { Text(if (pinSetup) "Set a PIN" else "Enter PIN") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(pinInput, { pinInput = it.filter(Char::isDigit).take(12) }, label = { Text("4–12 digit PIN") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                            if (pinError.isNotBlank()) Text(pinError, color = MaterialTheme.colorScheme.error)
                        }
                    },
                    confirmButton = { TextButton(onClick = {
                        val enteredPin = pinInput
                        pinInput = ""
                        scope.launch {
                            if (pinSetup) {
                                val result = withContext(Dispatchers.Default) {
                                    runCatching { pinVault.setPin(enteredPin.toCharArray()) }
                                }
                                result.onSuccess {
                                    pinDialog = false
                                    pinError = ""
                                }.onFailure {
                                    pinError = it.message ?: "Invalid PIN"
                                }
                            } else {
                                val valid = withContext(Dispatchers.Default) {
                                    pinVault.verify(enteredPin.toCharArray())
                                }
                                pinDialog = false
                                unlocked = valid
                                if (!valid) pinError = "Incorrect PIN"
                            }
                        }
                    }) { Text(if (pinSetup) "Save" else "Unlock") } },
                    dismissButton = { TextButton(onClick = { pinDialog = false }) { Text("Cancel") } }
                )
            }
        }
    }

    private fun scheduleExpiry(id: String, expiresAt: Long?) {
        if (expiresAt == null) return
        val delayMs = (expiresAt - System.currentTimeMillis()).coerceAtLeast(0)
        val request = OneTimeWorkRequestBuilder<MessageExpiryWorker>().setInitialDelay(delayMs, TimeUnit.MILLISECONDS).build()
        WorkManager.getInstance(applicationContext).enqueueUniqueWork("expire-$id", ExistingWorkPolicy.REPLACE, request)
    }

    private suspend fun sendEvent(
        event: ChatEvent,
        client: LocalTcpTransport.Client?,
        server: LocalTcpTransport.Server?,
        db: HotspotDatabase
    ) {
        val frames = if (event is ChatEvent.Delete && event.messageIds.size > 100) {
            event.messageIds.distinct().chunked(100).map { ids -> ChatProtocolCodec.encode(ChatEvent.Delete(ids, event.everyone)) }
        } else listOf(ChatProtocolCodec.encode(event))
        // Typing is ephemeral; durable events are kept locally until a peer reconnects.
        if (event is ChatEvent.Typing) {
            val frame = frames.single()
            client?.send(frame) ?: server?.send(frame)
            return
        }
        frames.forEach { frame ->
            val textId = (event as? ChatEvent.Text)?.id
            val queueId = textId ?: UUID.randomUUID().toString()
            val awaitsReceipt = textId != null
            if (awaitsReceipt) {
                // Persist before writing to the socket. The peer's DELIVERED receipt removes it.
                db.dao().pruneOutbox(System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000)
                if (db.dao().pendingOutboxCount() >= 500 && db.dao().pendingOutbox().none { it.eventId == queueId }) {
                    error("Offline delivery queue is full; reconnect before sending more messages")
                }
                db.dao().enqueue(OutboxEntity(queueId, frame, awaitReceipt = true))
            }
            try {
                client?.send(frame) ?: server?.send(frame) ?: error("Peer is offline")
                if (!awaitsReceipt) db.dao().removeOutbox(queueId)
            } catch (_: Exception) {
                if (!awaitsReceipt) {
                    db.dao().pruneOutbox(System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000)
                    check(db.dao().pendingOutboxCount() < 500) { "Offline delivery queue is full; reconnect before sending more messages" }
                    db.dao().enqueue(OutboxEntity(queueId, frame))
                }
            }
        }
    }

    private suspend fun flushOutbox(db: HotspotDatabase, client: LocalTcpTransport.Client?, server: LocalTcpTransport.Server?) {
        val send: suspend (String) -> Unit = { frame -> client?.send(frame) ?: server?.send(frame) ?: error("Peer is offline") }
        db.dao().pendingOutbox().forEach { item ->
            try {
                send(item.frame)
                if (!item.awaitReceipt) db.dao().removeOutbox(item.eventId)
            } catch (_: Exception) {
                return
            }
        }
        db.dao().pruneOutbox(System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000)
    }

    private suspend fun connectToPeer(
        host: String, port: Int, peerName: String, deviceId: String, localUsername: String, avatar: String, avatarImagePath: String?, db: HotspotDatabase,
        receiver: IncomingFileReceiver, current: () -> LocalTcpTransport.Client?, setClient: (LocalTcpTransport.Client) -> Unit,
        clearClient: () -> Unit, setStatus: (String) -> Unit, notifications: Boolean, scope: kotlinx.coroutines.CoroutineScope
    ) {
        val connected = LocalTcpTransport.connect(host, port,
            onMessage = { raw -> scope.launch { runCatching { handleIncoming(raw, db, receiver, current(), null, {}) }.onFailure { setStatus("Receive error: ${it.message}") } } },
            onConnection = { online -> if (online) setStatus("Connected · $peerName") else { clearClient(); setStatus("Disconnected") }; if (notifications) ConnectionAlerts.play(this@MainActivity) })
        current()?.close(); setClient(connected)
        db.dao().savePeer(PeerEntity("pending-$host:$port", peerName, host, "", System.currentTimeMillis(), port))
        runCatching { sendEvent(createProfileEvent(deviceId, localUsername, avatar, avatarImagePath), connected, null, db) }
        runCatching { flushOutbox(db, connected, null) }
        setStatus("Connected · $peerName")
    }

    private suspend fun handleIncoming(
        raw: String, db: HotspotDatabase, receiver: IncomingFileReceiver,
        client: LocalTcpTransport.Client?, server: LocalTcpTransport.Server?, typing: (Boolean) -> Unit
    ) {
        val event = ChatProtocolCodec.decode(raw) ?: return
        when (event) {
            is ChatEvent.Text -> {
                val previous = db.dao().findMessage(event.id)
                // Replayed outbox frames are idempotent: do not resurrect tombstones or regress SEEN.
                if (previous?.deletedForEveryone != true) {
                    db.dao().saveMessage(MessageEntity(event.id, "local-peer", "peer", event.text,
                        expiresAt = event.expiresAt, replyTo = event.replyTo,
                        status = previous?.status?.takeIf { it == "seen" } ?: "received", deleteAfterRead = event.deleteAfterRead))
                    scheduleExpiry(event.id, event.expiresAt)
                }
                sendEvent(ChatEvent.Receipt(event.id, ChatEvent.Receipt.State.DELIVERED), client, server, db)
            }
            is ChatEvent.Typing -> typing(event.active)
            is ChatEvent.Receipt -> {
                db.dao().updateStatus(event.messageId, event.state.name.lowercase())
                db.dao().removeOutbox(event.messageId)
            }
            is ChatEvent.Reaction -> db.dao().setReaction(event.messageId, event.emoji)
            is ChatEvent.Delete -> { if (event.everyone) db.dao().markDeletedForEveryone(event.messageIds) }
            is ChatEvent.Profile -> {
                // Preserve the saved endpoint when a profile update arrives; never replace a
                // working peer address with blank values. On a client, the connected host
                // endpoint is known from the TCP socket.
                val previous = db.dao().findPeer(event.deviceId)
                val endpointHost = previous?.host?.takeIf { it.isNotBlank() }
                    ?: client?.remoteHost?.takeIf { it.isNotBlank() }
                    ?: server?.remoteHost?.takeIf { it.isNotBlank() }.orEmpty()
                val endpointPort = previous?.port?.takeIf { it in 1..65535 }
                    ?: client?.remotePort?.takeIf { it in 1..65535 }
                    ?: 8988
                if (endpointHost.isNotBlank()) db.dao().removeDuplicateEndpoint(endpointHost, event.deviceId)
                val remoteAvatarPath = event.avatarImageBase64?.let { encoded ->
                    withContext(Dispatchers.IO) {
                        runCatching {
                            require(encoded.length <= 80_000) { "Profile image is too large" }
                            val bytes = android.util.Base64.decode(encoded, android.util.Base64.NO_WRAP)
                            require(bytes.size <= 60 * 1024) { "Profile image is too large" }
                            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                            require(bounds.outWidth in 1..8192 && bounds.outHeight in 1..8192) { "Invalid profile image dimensions" }
                            val sample = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / 512)
                            val bitmap = BitmapFactory.decodeByteArray(
                                bytes, 0, bytes.size,
                                BitmapFactory.Options().apply { inSampleSize = sample }
                            ) ?: error("Invalid profile image")
                            try {
                                val safeId = event.deviceId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(48)
                                val target = File(filesDir, "peer-avatar-$safeId.jpg")
                                target.outputStream().use { out ->
                                    val scaled = android.graphics.Bitmap.createScaledBitmap(bitmap, 256, 256, true)
                                    try {
                                        scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 78, out)
                                    } finally {
                                        if (scaled !== bitmap) scaled.recycle()
                                    }
                                }
                                target.absolutePath
                            } finally {
                                bitmap.recycle()
                            }
                        }.getOrNull() ?: previous?.avatarImagePath
                    }
                }
                db.dao().savePeer(PeerEntity(event.deviceId, event.username, endpointHost,
                    previous?.publicKey.orEmpty(), System.currentTimeMillis(), endpointPort, remoteAvatarPath))
            }
            is ChatEvent.FileStart, is ChatEvent.FileChunk -> withContext(Dispatchers.IO) { receiver.accept(event) }
            is ChatEvent.FileEnd -> {
                val file = withContext(Dispatchers.IO) { receiver.accept(event) }
                if (file != null) db.dao().saveMessage(MessageEntity(event.id, "local-peer", "peer", "Received file: ${file.name}", kind = "file", status = "received", attachmentPath = file.absolutePath))
            }
            is ChatEvent.Attachment -> Unit
        }
    }

    private fun queryDisplayName(uri: Uri): String? = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }

    private suspend fun sendFile(uri: Uri, name: String, mime: String, client: LocalTcpTransport.Client?, server: LocalTcpTransport.Server?) {
        withContext(Dispatchers.IO) {
            val temp = File(cacheDir, "outgoing-${UUID.randomUUID()}.bin")
            try {
                contentResolver.openInputStream(uri)?.use { input -> temp.outputStream().use { output -> input.copyTo(output) } }
                    ?: error("Cannot open selected file")
                sendPreparedFile(temp, name, mime, client, server)
            } finally { temp.delete() }
        }
    }

    private suspend fun sendPreparedFile(source: File, name: String, mime: String, client: LocalTcpTransport.Client?, server: LocalTcpTransport.Server?) {
        withContext(Dispatchers.IO) {
            val send: suspend (String) -> Unit = { frame -> client?.send(frame) ?: server?.send(frame) ?: error("Connect first") }
            val temp = File(cacheDir, "outgoing-${UUID.randomUUID()}.bin")
            try {
                source.inputStream().use { input -> temp.outputStream().use { output -> input.copyTo(output) } }
                require(temp.length() in 1..(200L * 1024 * 1024)) { "File must be between 1 byte and 200 MB" }
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                temp.inputStream().use { input -> val buffer = ByteArray(64 * 1024); while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) } }
                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                val id = UUID.randomUUID().toString()
                send(ChatProtocolCodec.encode(ChatEvent.FileStart(id, name.take(180), mime.take(120), temp.length(), hash)))
                temp.inputStream().use { input ->
                    val buffer = ByteArray(300 * 1024); var sequence = 0
                    while (true) {
                        val count = input.read(buffer); if (count < 0) break
                        val chunk = android.util.Base64.encodeToString(buffer.copyOf(count), android.util.Base64.NO_WRAP)
                        send(ChatProtocolCodec.encode(ChatEvent.FileChunk(id, sequence++, chunk)))
                    }
                }
                send(ChatProtocolCodec.encode(ChatEvent.FileEnd(id)))
            } finally { temp.delete() }
        }
    }

    private fun decodeAvatarBitmap(path: String): android.graphics.Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth !in 1..8192 || bounds.outHeight !in 1..8192) return null
        val sample = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / 512)
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private suspend fun createProfileEvent(
        deviceId: String,
        username: String,
        avatar: String,
        imagePath: String?
    ): ChatEvent.Profile = withContext(Dispatchers.IO) {
        val encoded = imagePath?.let { path ->
            runCatching {
                val source = decodeAvatarBitmap(path) ?: return@runCatching null
                try {
                    val scaled = android.graphics.Bitmap.createScaledBitmap(source, 256, 256, true)
                    val bytes = try {
                        java.io.ByteArrayOutputStream().use { output ->
                            scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 72, output)
                            output.toByteArray()
                        }
                    } finally {
                        if (scaled !== source) scaled.recycle()
                    }
                    if (bytes.size > 60 * 1024) null
                    else android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                } finally {
                    source.recycle()
                }
            }.getOrNull()
        }
        ChatEvent.Profile(deviceId, username, avatar, encoded)
    }

    @Composable
    private fun rememberAvatarBitmap(path: String?): android.graphics.Bitmap? {
        val bitmap by produceState<android.graphics.Bitmap?>(initialValue = null, key1 = path) {
            value = if (path.isNullOrBlank()) null else {
                withContext(Dispatchers.IO) { decodeAvatarBitmap(path) }
            }
        }
        DisposableEffect(bitmap) {
            onDispose { bitmap?.recycle() }
        }
        return bitmap
    }

    private fun openAttachment(file: File) {
        if (!file.exists()) return
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, contentResolver.getType(uri) ?: "*/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { startActivity(intent) }
    }
}

private fun isValidIpv4Address(value: String): Boolean {
    val parts = value.trim().split('.')
    if (parts.size != 4) return false
    return parts.all { part ->
        part.isNotEmpty() && part.all(Char::isDigit) &&
            part.toIntOrNull()?.let { it in 0..255 } == true
    } && value.trim() != "0.0.0.0" && value.trim() != "127.0.0.1"
}

private fun PeerEntity.portOrDefault(): Int = port.takeIf { it in 1..65535 } ?: 8988

@Composable
private fun SettingSwitch(title: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f)); Switch(checked = checked, onCheckedChange = onChecked)
    }
}
