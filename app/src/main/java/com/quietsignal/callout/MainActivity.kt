package com.quietsignal.callout

import android.Manifest
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.work.*
import com.quietsignal.callout.notifications.CalloutNotificationScheduler
import com.quietsignal.callout.notifications.CalloutNotificationWorker
import com.quietsignal.callout.notifications.CalloutFirebaseMessagingService
import com.quietsignal.callout.notifications.CalloutNotifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFD8A84E),
                    onPrimary = Color(0xFF17130B),
                    primaryContainer = Color(0xFF302819),
                    onPrimaryContainer = Color(0xFFF2D99E),
                    secondary = Color(0xFF69A9E8),
                    onSecondary = Color(0xFF071522),
                    tertiary = Color(0xFF39B982),
                    background = Color(0xFF0B1117),
                    onBackground = Color(0xFFEDF3F7),
                    surface = Color(0xFF14202B),
                    onSurface = Color(0xFFEDF3F7),
                    surfaceVariant = Color(0xFF1C2A37),
                    onSurfaceVariant = Color(0xFF9AABB8),
                    outline = Color(0xFF2B3B48),
                    error = Color(0xFFE08B8B)
                ),
                shapes = Shapes(
                    extraSmall = RoundedCornerShape(6.dp),
                    small = RoundedCornerShape(10.dp),
                    medium = RoundedCornerShape(14.dp),
                    large = RoundedCornerShape(16.dp),
                    extraLarge = RoundedCornerShape(20.dp)
                )
            ) {
                CalloutApp(
                    prefs = prefs,
                    onMemberReady = {
                        CalloutNotificationScheduler.schedule(this)
                        CalloutNotifier.createChannel(this)
                        CalloutFirebaseMessagingService.refreshToken(this)
                        if (Build.VERSION.SDK_INT >= 33) {
                            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 300)
                        }
                    }
                )
            }
        }
        if (prefs.getString("member_id", "").orEmpty().isNotBlank()) {
            CalloutFirebaseMessagingService.refreshToken(this)
            CalloutNotifier.createChannel(this)
            CalloutNotificationScheduler.schedule(this)
        }
    }

    companion object { const val PREFS = "callout_user_state" }
}

@Composable
private fun CalloutApp(prefs: android.content.SharedPreferences, onMemberReady: () -> Unit) {
    var mode by remember { mutableStateOf("Member") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var adminKey by remember { mutableStateOf("") }
    var memberName by remember { mutableStateOf(prefs.getString("member_name", "") ?: "") }
    var memberId by remember { mutableStateOf(prefs.getString("member_id", "") ?: "") }
    var deviceToken by remember { mutableStateOf(prefs.getString("device_token", "") ?: "") }
    var inviteCode by remember { mutableStateOf("") }
    var missionType by remember { mutableStateOf("") }
    var missionMenuExpanded by remember { mutableStateOf(false) }
    var addressSuggestions by remember { mutableStateOf(listOf<String>()) }
    var memberAvailable by remember { mutableStateOf(true) }
    var fcmRegistered by remember { mutableStateOf(prefs.getBoolean("fcm_token_registered", false)) }
    var backendHealth by remember { mutableStateOf("Not checked") }
    var address by remember { mutableStateOf("") }
    var newMemberName by remember { mutableStateOf("") }
    var adminMembers by remember { mutableStateOf(listOf<JSONObject>()) }
    var adminCallouts by remember { mutableStateOf(listOf<JSONObject>()) }
    var adminResponses by remember { mutableStateOf(listOf<JSONObject>()) }
    var issuedInvite by remember { mutableStateOf("") }
    var memberCallouts by remember { mutableStateOf(listOf<JSONObject>()) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = remember { CalloutApi() }

    LaunchedEffect(memberId) {
        if (memberId.isNotBlank()) {
            fcmRegistered = context.getSharedPreferences("callout_notification_state", Context.MODE_PRIVATE)
                .getBoolean("fcm_token_registered", false)
        }
    }

    fun runTask(block: suspend () -> Unit) {
        scope.launch {
            busy = true
            message = ""
            try { block() } catch (e: Exception) { message = e.message ?: "Something went wrong" }
            finally { busy = false }
        }
    }

    fun refreshAdmin() = runTask {
        val data = withContext(Dispatchers.IO) { api.get("adminList", mapOf("adminKey" to adminKey)) }
        adminMembers = data.optJSONArray("members").asObjects()
        adminCallouts = data.optJSONArray("callouts").asObjects()
        adminResponses = data.optJSONArray("responses").asObjects()
    }

    fun refreshMember() = runTask {
        val data = withContext(Dispatchers.IO) {
            api.get("poll", mapOf("memberId" to memberId, "deviceToken" to deviceToken))
        }
        memberCallouts = data.optJSONArray("callouts").asObjects()
        memberAvailable = data.optBoolean("available", true)
    }

    LaunchedEffect(mode, adminKey, memberId) {
        if (mode == "Admin" && memberId.isBlank() && adminKey.isNotBlank()) {
            while (true) {
                try {
                    val d = withContext(Dispatchers.IO) { api.get("adminList", mapOf("adminKey" to adminKey)) }
                    adminMembers = d.optJSONArray("members").asObjects()
                    adminCallouts = d.optJSONArray("callouts").asObjects()
                    adminResponses = d.optJSONArray("responses").asObjects()
                } catch (_: Exception) { }
                delay(5_000)
            }
        }
    }
    LaunchedEffect(mode, memberId, deviceToken) {
        if (mode == "Member" && memberId.isNotBlank() && deviceToken.isNotBlank()) {
            while (true) {
                try {
                    val d = withContext(Dispatchers.IO) { api.get("poll", mapOf("memberId" to memberId, "deviceToken" to deviceToken)) }
                    memberCallouts = d.optJSONArray("callouts").asObjects()
                    memberAvailable = d.optBoolean("available", true)
                } catch (_: Exception) { }
                delay(5_000)
            }
        }
    }
    LaunchedEffect(address) {
        val query = address.trim()
        if (query.length < 4) addressSuggestions = emptyList()
        else {
            delay(500)
            if (address.trim() == query) {
                addressSuggestions = withContext(Dispatchers.IO) {
                    try {
                        val url = URL("https://photon.komoot.io/api/?q=" + URLEncoder.encode(query, "UTF-8") + "&limit=5&lang=en")
                        val conn = url.openConnection() as HttpURLConnection
                        conn.connectTimeout = 8000
                        conn.readTimeout = 8000
                        try {
                            val features = JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).optJSONArray("features")
                            (0 until (features?.length() ?: 0)).mapNotNull { i ->
                                val p = features?.optJSONObject(i)?.optJSONObject("properties") ?: return@mapNotNull null
                                val street = p.optString("street").ifBlank { p.optString("name") }
                                val number = p.optString("housenumber")
                                listOf(listOf(number, street).filter { it.isNotBlank() }.joinToString(" "),
                                    p.optString("city").ifBlank { p.optString("town").ifBlank { p.optString("village") } },
                                    p.optString("state"), p.optString("postcode"), p.optString("country"))
                                    .filter { it.isNotBlank() }.distinct().joinToString(", ").takeIf { it.isNotBlank() }
                            }.distinct()
                        } finally { conn.disconnect() }
                    } catch (_: Exception) { emptyList() }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBarCompat(
                title = "CALLOUT",
                subtitle = "Team response system"
            )
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(18.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // A registered member session is locked to the member portal.
            // Administrator access is only offered before a member account is linked
            // and every administrator operation is still validated by the backend key.
            if (memberId.isBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = mode == "Member", onClick = { mode = "Member" }, label = { Text("Member") })
                    FilterChip(selected = mode == "Admin", onClick = { mode = "Admin" }, label = { Text("Administrator") })
                }
            } else {
                mode = "Member"
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error)
            if (mode == "Admin" && memberId.isBlank()) {
                Text("ADMINISTRATOR", style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(adminKey, { adminKey = it }, label = { Text("Administrator key") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Button(onClick = { refreshAdmin() }, enabled = !busy && adminKey.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Load team dashboard") }

                HorizontalDivider()
                Text("Create member", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(newMemberName, { newMemberName = it }, label = { Text("Member name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Button(onClick = {
                    runTask {
                        val d = withContext(Dispatchers.IO) { api.get("adminCreateMember", mapOf("adminKey" to adminKey, "name" to newMemberName.trim())) }
                        issuedInvite = d.optString("inviteCode")
                        newMemberName = ""
                        val updated = withContext(Dispatchers.IO) { api.get("adminList", mapOf("adminKey" to adminKey)) }
                        adminMembers = updated.optJSONArray("members").asObjects()
                    }
                }, enabled = !busy && adminKey.isNotBlank() && newMemberName.isNotBlank()) { Text("Create invitation") }
                if (issuedInvite.isNotBlank()) {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text("One-time invitation code", style = MaterialTheme.typography.labelLarge)
                            Text(issuedInvite, style = MaterialTheme.typography.headlineMedium)
                            Text("Give this code directly to the intended member. It can only be claimed once.")
                        }
                    }
                }

                HorizontalDivider()
                Text("Create callout", style = MaterialTheme.typography.titleMedium)
                Box(Modifier.fillMaxWidth()) {
                    OutlinedTextField(value = missionType, onValueChange = {}, readOnly = true,
                        label = { Text("Mission type") }, placeholder = { Text("Select mission type") },
                        modifier = Modifier.fillMaxWidth().clickable { missionMenuExpanded = true })
                    DropdownMenu(expanded = missionMenuExpanded, onDismissRequest = { missionMenuExpanded = false }) {
                        listOf("Warrant Service", "Barricaded Person", "Hostage Situation", "Active Shooter").forEach { option ->
                            DropdownMenuItem(text = { Text(option) }, onClick = { missionType = option; missionMenuExpanded = false })
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(address, { address = it }, label = { Text("Meeting address") },
                        placeholder = { Text("Start typing an address") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    addressSuggestions.forEach { suggestion ->
                        Surface(Modifier.fillMaxWidth().clickable { address = suggestion; addressSuggestions = emptyList() },
                            color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
                            Text(suggestion, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Text("Choose a suggestion or enter the address manually. Address search by OpenStreetMap contributors.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Button(onClick = {
                    runTask {
                        withContext(Dispatchers.IO) {
                            api.get("adminCreateCallout", mapOf("adminKey" to adminKey, "missionType" to missionType.trim(), "address" to address.trim()))
                        }
                        missionType = ""; address = ""
                        val d = withContext(Dispatchers.IO) { api.get("adminList", mapOf("adminKey" to adminKey)) }
                        adminCallouts = d.optJSONArray("callouts").asObjects()
                        adminMembers = d.optJSONArray("members").asObjects()
                        adminResponses = d.optJSONArray("responses").asObjects()
                        message = "Callout created."
                    }
                }, enabled = !busy && adminKey.isNotBlank() && missionType.isNotBlank() && address.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Send callout") }

                HorizontalDivider()
                Text("Team roster", style = MaterialTheme.typography.titleMedium)
                adminMembers.forEach { m ->
                    val id = m.optString("memberId")
                    val available = m.optBoolean("available")
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(m.optString("name"), style = MaterialTheme.typography.titleMedium)
                            Text(if (m.optBoolean("registered")) "Registered" else "Invitation not claimed")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(if (available) "Available" else "Unavailable", modifier = Modifier.weight(1f))
                                TextButton(onClick = {
                                    runTask {
                                        withContext(Dispatchers.IO) {
                                            api.get("adminSetAvailability", mapOf("adminKey" to adminKey, "memberId" to id, "available" to (!available).toString()))
                                        }
                                        val d = withContext(Dispatchers.IO) { api.get("adminList", mapOf("adminKey" to adminKey)) }
                                        adminMembers = d.optJSONArray("members").asObjects()
                                    }
                                }) { Text(if (available) "Mark unavailable" else "Mark available") }
                            }
                        }
                    }
                }

                HorizontalDivider()
                Text("Active and recent callouts", style = MaterialTheme.typography.titleMedium)
                adminCallouts.asReversed().forEach { c ->
                    val id = c.optString("calloutId")
                    val active = c.optString("status") == "active"
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(c.optString("missionType"), style = MaterialTheme.typography.titleMedium)
                            Text(c.optString("address"))
                            Text("Status: " + c.optString("status"))
                            adminResponses.filter { it.optString("calloutId") == id }.forEach { r ->
                                val person = adminMembers.find { it.optString("memberId") == r.optString("memberId") }?.optString("name") ?: "Member"
                                Text("$person — ${r.optString("status")}")
                            }
                            if (active) TextButton(onClick = {
                                runTask {
                                    withContext(Dispatchers.IO) { api.get("adminCloseCallout", mapOf("adminKey" to adminKey, "calloutId" to id)) }
                                    val d = withContext(Dispatchers.IO) { api.get("adminList", mapOf("adminKey" to adminKey)) }
                                    adminCallouts = d.optJSONArray("callouts").asObjects()
                                }
                            }) { Text("Close callout") }
                        }
                    }
                }
            } else {
                Text("MEMBER", style = MaterialTheme.typography.titleLarge)
                if (memberId.isBlank()) {
                    Text("Register with the one-time invitation provided by your administrator.")
                    OutlinedTextField(memberName, { memberName = it }, label = { Text("Your name (for this device)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(inviteCode, { inviteCode = it }, label = { Text("Invitation code") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Button(onClick = {
                        runTask {
                            val token = UUID.randomUUID().toString() + UUID.randomUUID().toString()
                            val d = withContext(Dispatchers.IO) {
                                api.get("claimInvite", mapOf("inviteCode" to inviteCode.trim(), "deviceToken" to token))
                            }
                            memberId = d.optString("memberId")
                            memberName = d.optString("name")
                            deviceToken = token
                            prefs.edit().putString("member_id", memberId).putString("member_name", memberName)
                                .putString("device_token", deviceToken).putString("callout_api_url", BackendConfig.API_BASE_URL).apply()
                            context.getSharedPreferences("callout_notification_state", Context.MODE_PRIVATE).edit()
                                .putString("member_id", memberId).putString("device_token", deviceToken)
                                .putString("callout_api_url", BackendConfig.API_BASE_URL).apply()
                            CalloutFirebaseMessagingService.refreshToken(context)
                            inviteCode = ""
                            onMemberReady()
                            message = "Registration complete. This device is now linked to your account."
                        }
                    }, enabled = !busy && inviteCode.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Register device") }
                } else {
                    Text("Signed in as $memberName")
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Connection diagnostics", style = MaterialTheme.typography.titleMedium)
                            Text("Backend: $backendHealth")
                            Text("Push token: ${if (fcmRegistered || context.getSharedPreferences("callout_notification_state", Context.MODE_PRIVATE).getBoolean("fcm_token_registered", false)) "Registered" else "Not registered"}")
                            Text("Notifications allowed: ${androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()}")
                            Text("Foreground sync: every 5 seconds while this screen is open")
                            Text("Background fallback: Android may run checks less frequently")
                            TextButton(onClick = {
                                runTask {
                                    val d = withContext(Dispatchers.IO) { api.get("health") }
                                    backendHealth = "Connected (${d.optString("serverTime")})"
                                    CalloutFirebaseMessagingService.refreshToken(context)
                                    fcmRegistered = context.getSharedPreferences("callout_notification_state", Context.MODE_PRIVATE).getBoolean("fcm_token_registered", false)
                                }
                            }, enabled = !busy) { Text("Run connection check") }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(if (memberAvailable) "Available for callouts" else "Unavailable for callouts",
                                style = MaterialTheme.typography.titleMedium)
                            Text("Unavailable members are excluded from new callouts.", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = memberAvailable, onCheckedChange = { next ->
                            runTask {
                                withContext(Dispatchers.IO) {
                                    api.get("memberSetAvailability", mapOf("memberId" to memberId,
                                        "deviceToken" to deviceToken, "available" to next.toString()))
                                }
                                memberAvailable = next
                                if (!next) memberCallouts = emptyList()
                            }
                        }, enabled = !busy)
                    }
                    Button(onClick = { refreshMember() }, enabled = !busy) { Text("Refresh callouts") }
                    memberCallouts.forEach { c ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(c.optString("missionType"), style = MaterialTheme.typography.titleLarge)
                                Text(c.optString("address"))
                                Text("Your response: " + c.optString("response", "Pending"))
                                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("Acknowledged", "En Route", "On Scene").forEach { status ->
                                        Button(onClick = {
                                            runTask {
                                                val result = withContext(Dispatchers.IO) {
                                                    api.get("respond", mapOf("memberId" to memberId, "deviceToken" to deviceToken,
                                                        "calloutId" to c.optString("calloutId"), "status" to status))
                                                }
                                                val refreshed = withContext(Dispatchers.IO) {
                                                    api.get("poll", mapOf("memberId" to memberId, "deviceToken" to deviceToken))
                                                }
                                                memberCallouts = refreshed.optJSONArray("callouts").asObjects()
                                                message = "Response recorded: " + result.optString("status", status)
                                            }
                                        }, enabled = !busy && c.optString("response", "Pending") != "On Scene",
                                            modifier = Modifier.fillMaxWidth()) { Text(status) }
                                    }
                                }
                            }
                        }
                    }
                    if (memberCallouts.isEmpty()) Text("No active callouts. Pull Refresh callouts to check.")
                }
            }
            Spacer(Modifier.height(24.dp))
            Text("Callout uses periodic background checks. Background notification checks are less frequent because Android limits background work.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun TopAppBarCompat(title: String, subtitle: String) {
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun JSONArray?.asObjects(): List<JSONObject> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { optJSONObject(it) }
}
