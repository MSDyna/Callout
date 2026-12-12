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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.work.*
import com.quietsignal.callout.notifications.CalloutNotificationScheduler
import com.quietsignal.callout.notifications.CalloutNotificationWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        setContent {
            MaterialTheme {
                CalloutApp(
                    prefs = prefs,
                    onMemberReady = {
                        CalloutNotificationScheduler.schedule(this)
                        if (Build.VERSION.SDK_INT >= 33) {
                            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 300)
                        }
                    }
                )
            }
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
                OutlinedTextField(missionType, { missionType = it }, label = { Text("Mission type") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(address, { address = it }, label = { Text("Meeting address") }, modifier = Modifier.fillMaxWidth())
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
                            inviteCode = ""
                            onMemberReady()
                            message = "Registration complete. This device is now linked to your account."
                        }
                    }, enabled = !busy && inviteCode.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Register device") }
                } else {
                    Text("Signed in as $memberName")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { refreshMember() }, enabled = !busy) { Text("Refresh callouts") }
                        OutlinedButton(onClick = {
                            prefs.edit().remove("member_id").remove("member_name").remove("device_token").apply()
                            context.getSharedPreferences("callout_notification_state", android.content.Context.MODE_PRIVATE).edit()
                                .remove("member_id").remove("device_token").apply()
                            memberId = ""; memberName = ""; deviceToken = ""; memberCallouts = emptyList()
                            mode = "Member"
                            message = "This device has been signed out."
                        }) { Text("Sign out") }
                    }
                    memberCallouts.forEach { c ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(c.optString("missionType"), style = MaterialTheme.typography.titleLarge)
                                Text(c.optString("address"))
                                Text("Your response: " + c.optString("response", "Pending"))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("Acknowledged", "En Route", "On Scene").forEach { status ->
                                        Button(onClick = {
                                            runTask {
                                                withContext(Dispatchers.IO) {
                                                    api.get("respond", mapOf("memberId" to memberId, "deviceToken" to deviceToken,
                                                        "calloutId" to c.optString("calloutId"), "status" to status))
                                                }
                                                refreshMember()
                                            }
                                        }, enabled = !busy) { Text(status, maxLines = 1) }
                                    }
                                }
                            }
                        }
                    }
                    if (memberCallouts.isEmpty()) Text("No active callouts. Pull Refresh callouts to check.")
                }
            }
            Spacer(Modifier.height(24.dp))
            Text("Callout uses periodic background checks. Notifications may be delayed by Android battery and network controls.", style = MaterialTheme.typography.bodySmall)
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
