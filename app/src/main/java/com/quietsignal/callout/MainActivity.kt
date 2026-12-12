package com.quietsignal.callout

import android.Manifest
import android.content.Context
import android.content.Intent
import android.location.Geocoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import android.media.RingtoneManager
import android.content.pm.PackageManager
import android.app.NotificationManager
import android.provider.Settings
import android.provider.MediaStore
import android.content.ContentValues
import android.os.Environment
import android.app.AlarmManager
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.Alignment
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import java.util.Locale
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registerCalloutNotificationSound()
        CalloutNotifier.createWarnoChannel(this)
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        setContent {
            var showBrandSplash by remember { mutableStateOf(true) }
            LaunchedEffect(Unit) {
                delay(2_000)
                showBrandSplash = false
            }
            if (showBrandSplash) {
                MaterialTheme(
                    colorScheme = darkColorScheme(
                        background = Color(0xFF0B1117),
                        onBackground = Color(0xFFEDF3F7),
                        surface = Color(0xFF14202B),
                        onSurface = Color(0xFFEDF3F7)
                    )
                ) {
                    BrandSplashScreen()
                }
            } else {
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
                        CalloutNotifier.createWarnoChannel(this)
                        CalloutFirebaseMessagingService.refreshToken(this)
                    }
                )
                }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CalloutApp(prefs: android.content.SharedPreferences, onMemberReady: () -> Unit) {
    var screen by remember { mutableStateOf(if (prefs.getString("member_id", "").orEmpty().isNotBlank() && prefs.getBoolean("setup_complete", false)) "Member" else "Setup") }
    var memberRole by remember { mutableStateOf(prefs.getString("member_role", "member") ?: "member") }
    var commandMembers by remember { mutableStateOf(listOf<JSONObject>()) }
    var commandCallouts by remember { mutableStateOf(listOf<JSONObject>()) }
    var commandResponses by remember { mutableStateOf(listOf<JSONObject>()) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var memberName by remember { mutableStateOf(prefs.getString("member_name", "") ?: "") }
    var memberId by remember { mutableStateOf(prefs.getString("member_id", "") ?: "") }
    var deviceToken by remember { mutableStateOf(prefs.getString("device_token", "") ?: "") }
    var accessNumber by remember { mutableStateOf("") }
    var memberAvailable by remember { mutableStateOf(true) }
    var fcmRegistered by remember { mutableStateOf(prefs.getBoolean("fcm_token_registered", false)) }
    var backendHealth by remember { mutableStateOf("Not checked") }
    var memberCallouts by remember { mutableStateOf(listOf<JSONObject>()) }
    var teamAvailability by remember { mutableStateOf(listOf<JSONObject>()) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showMapAppPicker by remember { mutableStateOf(false) }
    var selectedMapPackage by remember { mutableStateOf(prefs.getString("navigation_package", "") ?: "") }
    var alertToneLabel by remember { mutableStateOf(if ((context.getSharedPreferences("callout_notification_state", Context.MODE_PRIVATE).getString("alert_tone_uri", "") ?: "").isBlank()) "Default notification tone" else "Custom alert tone selected") }
    var warnoToneLabel by remember { mutableStateOf(if ((context.getSharedPreferences("callout_notification_state", Context.MODE_PRIVATE).getString("warno_tone_uri", "") ?: "").isBlank()) "Default alarm sound" else "Custom reminder sound selected") }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    val ringtonePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val selectedUri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            scope.launch {
                val savedUri = if (selectedUri == null) null else withContext(Dispatchers.IO) {
                    importCalloutAlertSound(context, selectedUri)
                }
                if (selectedUri != null && savedUri == null) {
                    alertToneLabel = "Could not import selected sound"
                } else {
                    context.getSharedPreferences("callout_notification_state", Context.MODE_PRIVATE).edit()
                        .putString("alert_tone_uri", savedUri?.toString().orEmpty()).apply()
                    alertToneLabel = if (savedUri == null) "Default notification tone" else "Sound imported — choose it in Android settings"
                    CalloutNotifier.createChannel(context)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        openNotificationChannelSettings(context, CalloutNotifier.channelId(context))
                    }
                }
            }
        }
    }
    val warnoRingtonePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            context.getSharedPreferences("callout_notification_state", Context.MODE_PRIVATE).edit()
                .putString("warno_tone_uri", uri?.toString().orEmpty()).apply()
            warnoToneLabel = if (uri == null) "Default alarm sound" else "Sound imported — choose it in Android settings"
            CalloutNotifier.createWarnoChannel(context)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                openNotificationChannelSettings(context, CalloutNotifier.warnoChannelId(context))
            }
        }
    }
    val mapApps = remember {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=meeting"))
        context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.activityInfo.packageName to it.loadLabel(context.packageManager).toString() }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase(Locale.getDefault()) }
    }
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

    fun refreshMember() = runTask {
        val data = withContext(Dispatchers.IO) {
            api.get("poll", mapOf("memberId" to memberId, "deviceToken" to deviceToken))
        }
        memberCallouts = data.optJSONArray("callouts").asObjects()
        memberAvailable = data.optBoolean("available", true)
    }

    LaunchedEffect(memberRole, memberId, deviceToken) {
        if (memberRole == "leader" && memberId.isNotBlank() && deviceToken.isNotBlank()) {
            while (true) {
                try {
                    val d = withContext(Dispatchers.IO) { api.get("commandList", mapOf("memberId" to memberId, "deviceToken" to deviceToken)) }
                    commandMembers = d.optJSONArray("members").asObjects()
                    commandCallouts = d.optJSONArray("callouts").asObjects()
                    commandResponses = d.optJSONArray("responses").asObjects()
                } catch (_: Exception) { }
                delay(5_000)
            }
        }
    }
    LaunchedEffect(screen, memberId, deviceToken) {
        if (screen == "Member" && memberId.isNotBlank() && deviceToken.isNotBlank()) {
            while (true) {
                try {
                    val d = withContext(Dispatchers.IO) { api.get("poll", mapOf("memberId" to memberId, "deviceToken" to deviceToken)) }
                    memberCallouts = d.optJSONArray("callouts").asObjects()
                    memberAvailable = d.optBoolean("available", true)
                    val status = withContext(Dispatchers.IO) { api.get("memberStatusList", mapOf("memberId" to memberId, "deviceToken" to deviceToken)) }
                    teamAvailability = status.optJSONArray("members").asObjects()
                    backendHealth = "Connected"
                } catch (_: Exception) { backendHealth = "Connection issue" }
                delay(5_000)
            }
        }
    }
    if (showMapAppPicker) {
        AlertDialog(
            onDismissRequest = { showMapAppPicker = false },
            title = { Text("Preferred navigation app") },
            text = { Column { mapApps.forEach { (pkg, label) ->
                Row(Modifier.fillMaxWidth().clickable { selectedMapPackage = pkg; prefs.edit().putString("navigation_package", pkg).apply(); showMapAppPicker = false }.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RadioButton(selected = selectedMapPackage == pkg, onClick = { selectedMapPackage = pkg; prefs.edit().putString("navigation_package", pkg).apply(); showMapAppPicker = false })
                    Text(label)
                }
            } } },
            confirmButton = { TextButton(onClick = { selectedMapPackage = ""; prefs.edit().remove("navigation_package").apply(); showMapAppPicker = false }) { Text("Ask every time") } }
        )
    }
    Scaffold(
        topBar = {
            TopAppBarCompat(
                title = "CALLOUT",
                subtitle = "Team response system",
                onSettings = { if (memberId.isNotBlank()) screen = "Setup" }
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
        Column(
            Modifier.fillMaxSize().padding(18.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error)
            if (memberId.isBlank()) {
                Text("MEMBER SIGN IN", style = MaterialTheme.typography.titleLarge)
                Text("Use the same officer name and 8-digit access number on every device.")
                OutlinedTextField(memberName, { memberName = it }, label = { Text("Officer name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(accessNumber, { accessNumber = it.filter(Char::isDigit).take(8) }, label = { Text("8-digit access number") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Button(onClick = {
                    runTask {
                        val token = UUID.randomUUID().toString() + UUID.randomUUID().toString()
                        val d = withContext(Dispatchers.IO) { api.get("memberSignIn", mapOf("name" to memberName.trim(), "accessNumber" to accessNumber, "deviceToken" to token)) }
                        memberId = d.optString("memberId"); memberName = d.optString("name"); memberRole = d.optString("role", "member"); deviceToken = token
                        memberAvailable = d.optBoolean("available", true)
                        prefs.edit().putString("member_id", memberId).putString("member_name", memberName).putString("member_role", memberRole).putString("device_token", deviceToken).putString("callout_api_url", BackendConfig.API_BASE_URL).apply()
                        context.getSharedPreferences("callout_notification_state", Context.MODE_PRIVATE).edit().putString("member_id", memberId).putString("device_token", deviceToken).putString("callout_api_url", BackendConfig.API_BASE_URL).apply()
                        CalloutFirebaseMessagingService.refreshToken(context); accessNumber = ""; onMemberReady()
                        message = if (memberRole == "leader") "Signed in. Team Leader access enabled." else "Signed in successfully."
                    }
                }, enabled = !busy && memberName.isNotBlank() && accessNumber.length == 8, modifier = Modifier.fillMaxWidth()) { Text("Sign in") }
            } else if (screen == "Setup") {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val notificationsAllowed = Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                val locationAllowed = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED || context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                val dndAllowed = Build.VERSION.SDK_INT < 23 || nm.isNotificationPolicyAccessGranted
                val cameraAllowed = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                Text("SETTINGS", style = MaterialTheme.typography.titleLarge)
                Text(memberName, style = MaterialTheme.typography.bodyMedium)
                HorizontalDivider()
                Text("NOTIFICATIONS", style = MaterialTheme.typography.titleMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Notifications"); Text(if (notificationsAllowed) "ON" else "OFF") }
                Button(onClick = { if (Build.VERSION.SDK_INT >= 33) permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS)) else context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }, modifier = Modifier.fillMaxWidth()) { Text("Notification permission") }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Do Not Disturb access"); Text(if (dndAllowed) "ON" else "OFF") }
                Button(onClick = { if (Build.VERSION.SDK_INT >= 23) context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }, modifier = Modifier.fillMaxWidth()) { Text("Critical alert access") }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Camera flash"); Text(if (cameraAllowed) "ON" else "OFF") }
                Button(onClick = { permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA)) }, modifier = Modifier.fillMaxWidth()) { Text("Camera permission") }
                HorizontalDivider()
                Text("MAPS", style = MaterialTheme.typography.titleMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Location"); Text(if (locationAllowed) "ON" else "OFF") }
                Button(onClick = { permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }, modifier = Modifier.fillMaxWidth()) { Text("Location permission") }
                OutlinedButton(onClick = { showMapAppPicker = true }, modifier = Modifier.fillMaxWidth()) { Text("Navigation app · " + (mapApps.firstOrNull { it.first == selectedMapPackage }?.second ?: "Ask every time")) }
                OutlinedButton(onClick = {
                    val pick = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                        putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                        putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Choose Callout alert tone")
                        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                        putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, context.getSharedPreferences("callout_notification_state", Context.MODE_PRIVATE).getString("alert_tone_uri", null)?.let { Uri.parse(it) })
                    }
                    ringtonePicker.launch(pick)
                }, modifier = Modifier.fillMaxWidth()) { Text("Alert tone · " + alertToneLabel) }
                OutlinedButton(onClick = {
                    val pick = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                        putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                        putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Choose WARNO reminder sound")
                        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                        putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, context.getSharedPreferences("callout_notification_state", Context.MODE_PRIVATE).getString("warno_tone_uri", null)?.let { Uri.parse(it) })
                    }
                    warnoRingtonePicker.launch(pick)
                }, modifier = Modifier.fillMaxWidth()) { Text("WARNO reminder sound · " + warnoToneLabel) }
                Button(onClick = { prefs.edit().putBoolean("setup_complete", true).apply(); screen = "Member"; CalloutNotifier.createChannel(context) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Continue") }
            } else {
                if (memberRole == "leader") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = screen == "Member", onClick = { screen = "Member" }, label = { Text("Callout") })
                        FilterChip(selected = screen == "Command", onClick = { screen = "Command" }, label = { Text("Command") })
                    }
                }
                if (screen == "Command" && memberRole == "leader") {
                    Text("COMMAND", style = MaterialTheme.typography.titleLarge)
                    Text("Team Leader · " + memberName, style = MaterialTheme.typography.bodySmall)
                    var mission by remember { mutableStateOf("") }
                    var meeting by remember { mutableStateOf("") }
                    var notes by remember { mutableStateOf("") }
                    var addressSuggestions by remember { mutableStateOf(listOf<String>()) }
                    var menu by remember { mutableStateOf(false) }
                    LaunchedEffect(meeting) {
                        val query = meeting.trim()
                        if (query.length < 3) {
                            addressSuggestions = emptyList()
                        } else {
                            delay(250)
                            addressSuggestions = withContext(Dispatchers.IO) {
                                try {
                                    if (!Geocoder.isPresent()) emptyList()
                                    else Geocoder(context, Locale.getDefault())
                                        .getFromLocationName(query, 3)
                                        ?.mapNotNull { it.getAddressLine(0) }
                                        ?.distinct()
                                        ?: emptyList()
                                } catch (_: Exception) { emptyList() }
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) { Text(if (mission.isBlank()) "Select mission type" else mission) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            listOf("Warrant Service", "Barricaded Person", "Hostage Situation", "Active Shooter", "WARNO").forEach { item ->
                                DropdownMenuItem(text = { Text(item) }, onClick = { mission = item; menu = false })
                            }
                        }
                    }
                    OutlinedTextField(
                        value = meeting,
                        onValueChange = { meeting = it },
                        label = { Text("Meeting address") },
                        placeholder = { Text("Start typing an address") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    if (addressSuggestions.isNotEmpty()) {
                        Card(Modifier.fillMaxWidth()) {
                            Column {
                                addressSuggestions.forEach { suggestion ->
                                    DropdownMenuItem(
                                        text = { Text(suggestion) },
                                        onClick = { meeting = suggestion; addressSuggestions = emptyList() }
                                    )
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Notes (optional)") },
                        placeholder = { Text("Additional callout details") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 4
                    )
                    Button(onClick = {
                        runTask {
                            withContext(Dispatchers.IO) { api.get("commandCreateCallout", mapOf("memberId" to memberId, "deviceToken" to deviceToken, "missionType" to mission, "address" to meeting.trim(), "notes" to notes.trim())) }
                            mission = ""; meeting = ""; notes = ""
                            val d = withContext(Dispatchers.IO) { api.get("commandList", mapOf("memberId" to memberId, "deviceToken" to deviceToken)) }
                            commandMembers = d.optJSONArray("members").asObjects(); commandCallouts = d.optJSONArray("callouts").asObjects(); commandResponses = d.optJSONArray("responses").asObjects()
                            message = "Callout sent."
                        }
                    }, enabled = !busy && mission.isNotBlank() && meeting.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Send callout") }
                    HorizontalDivider()
                    Text("Team response status", style = MaterialTheme.typography.titleMedium)
                    val activeCommandCallouts = commandCallouts.filter { it.optString("status") == "active" }
                    activeCommandCallouts.asReversed().forEach { call ->
                        val id = call.optString("calloutId")
                        val eligible = try { JSONArray(call.optString("eligibleMemberIds", "[]")).let { a -> (0 until a.length()).map { a.optString(it) } } } catch (_: Exception) { emptyList<String>() }
                        val responses = commandResponses.filter { it.optString("calloutId") == id }
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(call.optString("missionType"), style = MaterialTheme.typography.titleMedium)
                                if (call.optString("referenceNumber").isNotBlank()) Text("Reference: " + call.optString("referenceNumber"), style = MaterialTheme.typography.bodySmall)
                                Text(call.optString("address"))
                                if (call.optString("notes").isNotBlank()) Text("Notes: " + call.optString("notes"))
                                Text("Status: " + call.optString("status"))
                                commandMembers.filter { eligible.contains(it.optString("memberId")) }.forEach { person ->
                                    val response = responses.lastOrNull { it.optString("memberId") == person.optString("memberId") }
                                    Text(person.optString("name") + " — " + (response?.optString("status") ?: "No Response") + (response?.optString("updatedAt")?.let { " · " + formatLocalTimestamp(it) } ?: ""))
                                }
                                if (call.optString("status") == "active") TextButton(onClick = {
                                    runTask {
                                        withContext(Dispatchers.IO) { api.get("commandCloseCallout", mapOf("memberId" to memberId, "deviceToken" to deviceToken, "calloutId" to id)) }
                                        val d = withContext(Dispatchers.IO) { api.get("commandList", mapOf("memberId" to memberId, "deviceToken" to deviceToken)) }
                                        commandMembers = d.optJSONArray("members").asObjects(); commandCallouts = d.optJSONArray("callouts").asObjects(); commandResponses = d.optJSONArray("responses").asObjects()
                                    }
                                }) { Text("Close callout") }
                            }
                        }
                    }
                    if (activeCommandCallouts.isEmpty()) Text("No active callouts.")
                } else {
                    Text("TEAM MEMBER", style = MaterialTheme.typography.titleLarge)
                    Text(memberName, style = MaterialTheme.typography.bodySmall)
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("TEAM STATUS", style = MaterialTheme.typography.titleSmall)
                        val activeMemberCallout = memberCallouts.firstOrNull()
                        if (activeMemberCallout != null) {
                            val responseStatus = activeMemberCallout.optString("response").ifBlank { "Pending" }
                            Text(responseStatus, style = MaterialTheme.typography.titleMedium,
                                color = when (responseStatus) {
                                    "On Scene" -> MaterialTheme.colorScheme.tertiary
                                    "En Route", "Acknowledged" -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurface
                                })
                            Text("Current response to active callout", style = MaterialTheme.typography.bodySmall)
                        } else {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(if (memberAvailable) "Available" else "Unavailable", style = MaterialTheme.typography.titleMedium)
                                Switch(checked = memberAvailable, onCheckedChange = { next ->
                                    runTask {
                                        withContext(Dispatchers.IO) { api.get("memberSetAvailability", mapOf("memberId" to memberId, "deviceToken" to deviceToken, "available" to next.toString())) }
                                        memberAvailable = next
                                    }
                                }, enabled = !busy)
                            }
                            Text("Unavailable members are excluded from new callouts.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Button(onClick = { refreshMember() }, enabled = !busy) { Text("Refresh callouts") }
                    memberCallouts.forEach { call ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(call.optString("missionType"), style = MaterialTheme.typography.titleLarge)
                                if (call.optString("referenceNumber").isNotBlank()) Text("Reference: " + call.optString("referenceNumber"), style = MaterialTheme.typography.bodySmall)
                                Text(call.optString("address"))
                                if (call.optString("notes").isNotBlank()) Text("Notes: " + call.optString("notes"))
                                Text("Your response: " + call.optString("response", "Pending"))
                                if (call.optString("missionType").equals("WARNO", ignoreCase = true) &&
                                    call.optString("response", "Pending").equals("Acknowledged", ignoreCase = true)) {
                                    val reminderPrefs = context.getSharedPreferences("callout_warno_reminders", Context.MODE_PRIVATE)
                                    val reminderKey = "scheduled_${call.optString("calloutId")}"
                                    var scheduledAt by remember(call.optString("calloutId")) {
                                        mutableStateOf(reminderPrefs.getLong(reminderKey, 0L))
                                    }
                                    var showScheduleDialog by remember(call.optString("calloutId")) { mutableStateOf(false) }
                                    var showDatePicker by remember(call.optString("calloutId")) { mutableStateOf(false) }
                                    var scheduleError by remember(call.optString("calloutId")) { mutableStateOf("") }
                                    var selectedDate by remember(call.optString("calloutId")) {
                                        mutableStateOf(java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) })
                                    }
                                    var hourText by remember(call.optString("calloutId")) { mutableStateOf("09") }
                                    var minuteText by remember(call.optString("calloutId")) { mutableStateOf("00") }
                                    var amPm by remember(call.optString("calloutId")) { mutableStateOf("AM") }
                                    Text("Schedule Reminder", style = MaterialTheme.typography.titleMedium)
                                    if (scheduledAt > System.currentTimeMillis()) {
                                        val scheduledLabel = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(scheduledAt))
                                        Text("Reminder set for $scheduledLabel", style = MaterialTheme.typography.bodyMedium)
                                        OutlinedButton(onClick = {
                                            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                                            val alarmIntent = Intent(context, com.quietsignal.callout.notifications.CalloutWarnoAlarmReceiver::class.java)
                                            val pendingIntent = android.app.PendingIntent.getBroadcast(
                                                context, 8124, alarmIntent,
                                                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                                            )
                                            alarmManager.cancel(pendingIntent)
                                            pendingIntent.cancel()
                                            reminderPrefs.edit().remove(reminderKey).apply()
                                            scheduledAt = 0L
                                            message = "WARNO reminder canceled."
                                        }, modifier = Modifier.fillMaxWidth()) { Text("Cancel Reminder") }
                                    } else {
                                        Button(onClick = { showScheduleDialog = true }, modifier = Modifier.fillMaxWidth()) { Text("Set Reminder") }
                                    }
                                    if (showScheduleDialog) {
                                        AlertDialog(
                                            onDismissRequest = { showScheduleDialog = false },
                                            title = { Text("Schedule Reminder") },
                                            text = {
                                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                                    if (scheduleError.isNotBlank()) Text(scheduleError, color = MaterialTheme.colorScheme.error)
                                                    OutlinedButton(onClick = { showDatePicker = true }, modifier = Modifier.fillMaxWidth()) {
                                                        Text(java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(selectedDate.time))
                                                    }
                                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                        OutlinedTextField(
                                                            value = hourText,
                                                            onValueChange = { hourText = it.filter(Char::isDigit).take(2) },
                                                            label = { Text("HH") },
                                                            singleLine = true,
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                        Text(":")
                                                        OutlinedTextField(
                                                            value = minuteText,
                                                            onValueChange = { minuteText = it.filter(Char::isDigit).take(2) },
                                                            label = { Text("MM") },
                                                            singleLine = true,
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                        Column {
                                                            TextButton(onClick = { amPm = if (amPm == "AM") "PM" else "AM" }) { Text(amPm) }
                                                        }
                                                    }
                                                }
                                            },
                                            confirmButton = {
                                                TextButton(onClick = {
                                                    val h = hourText.toIntOrNull()
                                                    val m = minuteText.toIntOrNull()
                                                    if (h == null || h !in 1..12 || m == null || m !in 0..59) {
                                                        scheduleError = "Enter a valid time."
                                                    } else {
                                                        val hour24 = (h % 12) + if (amPm == "PM") 12 else 0
                                                        val scheduled = (selectedDate.clone() as java.util.Calendar).apply {
                                                            set(java.util.Calendar.HOUR_OF_DAY, hour24)
                                                            set(java.util.Calendar.MINUTE, m)
                                                            set(java.util.Calendar.SECOND, 0)
                                                            set(java.util.Calendar.MILLISECOND, 0)
                                                        }
                                                        if (scheduled.timeInMillis <= System.currentTimeMillis()) {
                                                            scheduleError = "Choose a future date and time."
                                                        } else {
                                                            try {
                                                                val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                                                                val alarmIntent = Intent(context, com.quietsignal.callout.notifications.CalloutWarnoAlarmReceiver::class.java)
                                                                val pendingIntent = android.app.PendingIntent.getBroadcast(
                                                                    context, 8124, alarmIntent,
                                                                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                                                                )
                                                                val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
                                                                if (exactAllowed) alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, scheduled.timeInMillis, pendingIntent)
                                                                else alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, scheduled.timeInMillis, pendingIntent)
                                                                scheduledAt = scheduled.timeInMillis
                                                                reminderPrefs.edit().putLong(reminderKey, scheduledAt).apply()
                                                                message = "WARNO reminder scheduled for " + java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(scheduled.time) + "."
                                                                scheduleError = ""
                                                                showScheduleDialog = false
                                                            } catch (e: Exception) {
                                                                scheduleError = "Could not schedule the reminder: " + (e.message ?: "unknown error")
                                                            }
                                                        }
                                                    }
                                                }) { Text("Schedule") }
                                            },
                                            dismissButton = { TextButton(onClick = { showScheduleDialog = false }) { Text("Cancel") } }
                                        )
                                    }
                                    if (showDatePicker) {
                                        val selectedLocalDate = java.time.LocalDate.of(selectedDate.get(java.util.Calendar.YEAR), selectedDate.get(java.util.Calendar.MONTH) + 1, selectedDate.get(java.util.Calendar.DAY_OF_MONTH))
                                        val dateState = rememberDatePickerState(initialSelectedDateMillis = selectedLocalDate.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli())
                                        DatePickerDialog(
                                            onDismissRequest = { showDatePicker = false },
                                            confirmButton = {
                                                TextButton(onClick = {
                                                    dateState.selectedDateMillis?.let { millis ->
                                                        val pickedDate = java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneOffset.UTC).toLocalDate()
                                                        selectedDate = java.util.Calendar.getInstance().apply {
                                                            set(java.util.Calendar.YEAR, pickedDate.year)
                                                            set(java.util.Calendar.MONTH, pickedDate.monthValue - 1)
                                                            set(java.util.Calendar.DAY_OF_MONTH, pickedDate.dayOfMonth)
                                                            set(java.util.Calendar.HOUR_OF_DAY, 0)
                                                            set(java.util.Calendar.MINUTE, 0)
                                                            set(java.util.Calendar.SECOND, 0)
                                                            set(java.util.Calendar.MILLISECOND, 0)
                                                        }
                                                        scheduleError = ""
                                                    }
                                                    showDatePicker = false
                                                }) { Text("OK") }
                                            },
                                            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("Cancel") } }
                                        ) { DatePicker(state = dateState) }
                                    }
                                }
                                    listOf("Acknowledged", "En Route", "On Scene").forEach { status ->
                                    Button(onClick = {
                                        runTask {
                                            val destination = call.optString("address").trim()
                                            val result = withContext(Dispatchers.IO) { api.get("respond", mapOf("memberId" to memberId, "deviceToken" to deviceToken, "calloutId" to call.optString("calloutId"), "status" to status)) }
                                            val refreshed = withContext(Dispatchers.IO) { api.get("poll", mapOf("memberId" to memberId, "deviceToken" to deviceToken)) }
                                            memberCallouts = refreshed.optJSONArray("callouts").asObjects()
                                            CalloutNotifier.cancelCallout(context, call.optString("calloutId"))
                                            message = "Response recorded: " + result.optString("status", status)
                                            if (status == "Acknowledged" && call.optString("missionType").equals("WARNO", ignoreCase = true)) {
                                                message = "WARNO acknowledged. Set a reminder from the callout when you are ready."
                                            }
                                            if (status == "En Route" && destination.isNotBlank()) {
                                                withContext(Dispatchers.Main) { openNavigation(context, destination, selectedMapPackage) }
                                            }
                                        }
                                    }, enabled = !busy && call.optString("response", "Pending") != "On Scene", modifier = Modifier.fillMaxWidth()) { Text(status) }
                                }
                            }
                        }
                    }
                    if (memberCallouts.isEmpty()) Text("No active callouts.")
                    HorizontalDivider()
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    val notifOk = Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                    val dndOk = Build.VERSION.SDK_INT < 23 || nm.isNotificationPolicyAccessGranted
                    val channelOk = Build.VERSION.SDK_INT < 26 || nm.getNotificationChannel(CalloutNotifier.channelId(context))?.importance != NotificationManager.IMPORTANCE_NONE
                    val pushOk = context.getSharedPreferences("callout_notification_state", Context.MODE_PRIVATE).getBoolean("fcm_token_registered", false)
                    val systemReady = backendHealth == "Connected" && notifOk && channelOk && pushOk
                    Text("SYSTEM STATUS", style = MaterialTheme.typography.titleSmall)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(shape = RoundedCornerShape(50), color = if (systemReady) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error, modifier = Modifier.size(9.dp)) {}
                        Text(if (systemReady) "System operational" else "Attention required", style = MaterialTheme.typography.bodyMedium)
                    }
                    Text("TEAM AVAILABILITY", style = MaterialTheme.typography.titleSmall)
                    teamAvailability.forEach { person ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(person.optString("name"))
                            Text(if (person.optBoolean("available", false)) "Available" else "Unavailable", color = if (person.optBoolean("available", false)) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            Spacer(Modifier.height(64.dp))
        }
        Image(
            painter = painterResource(id = R.drawable.msd_logo),
            contentDescription = "MSD logo",
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp)
                .width(82.dp)
                .height(34.dp)
        )
    }
    }
}

@Composable
private fun BrandSplashScreen() {
    Box(
        Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            drawRect(
                brush = androidx.compose.ui.graphics.Brush.linearGradient(
                    colors = listOf(Color(0xFF090D11), Color(0xFF15191D), Color(0xFF080B0E)),
                    start = androidx.compose.ui.geometry.Offset.Zero,
                    end = androidx.compose.ui.geometry.Offset(size.width, size.height)
                )
            )
            val texture = java.util.Random(19)
            repeat(900) {
                val x = texture.nextFloat() * size.width
                val y = texture.nextFloat() * size.height
                val radius = 0.35f + texture.nextFloat() * 0.8f
                drawCircle(
                    color = Color.White.copy(alpha = 0.018f),
                    radius = radius,
                    center = androidx.compose.ui.geometry.Offset(x, y)
                )
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.msd_logo),
                contentDescription = "MSD logo",
                modifier = Modifier.fillMaxWidth(0.76f).height(122.dp)
            )
        }
    }
}

@Composable
private fun TopAppBarCompat(title: String, subtitle: String, onSettings: () -> Unit) {
    Surface(tonalElevation = 3.dp, color = Color(0xFF14202B)) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_callout_foreground),
                contentDescription = "Callout icon",
                modifier = Modifier.size(42.dp).clip(RoundedCornerShape(11.dp))
            )
            Column(
                Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = Color(0xFFEDF3F7))
            }
            TextButton(onClick = onSettings, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(42.dp)) { Text("⚙", style = MaterialTheme.typography.headlineSmall, color = Color(0xFFD8A84E)) }
        }
    }
}

private fun openNavigation(context: Context, address: String, preferredPackage: String = "") {
    val navigationIntent = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${Uri.encode(address)}"))
    val mapIntent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(address)}"))
    try {
        if (preferredPackage.isNotBlank()) {
            val preferredUri = if (preferredPackage.contains("google", ignoreCase = true)) "google.navigation:q=${Uri.encode(address)}" else "geo:0,0?q=${Uri.encode(address)}"
            val preferred = Intent(Intent.ACTION_VIEW, Uri.parse(preferredUri)).setPackage(preferredPackage)
            if (preferred.resolveActivity(context.packageManager) != null) {
                context.startActivity(preferred)
                return
            }
        }
        if (navigationIntent.resolveActivity(context.packageManager) != null) {
            context.startActivity(navigationIntent)
        } else {
            context.startActivity(Intent.createChooser(mapIntent, "Open meeting location"))
        }
    } catch (_: Exception) {
        try { context.startActivity(Intent.createChooser(mapIntent, "Open meeting location")) } catch (_: Exception) { }
    }
}


private fun openNotificationChannelSettings(context: Context, channelId: String) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try { context.startActivity(intent) } catch (e: Exception) {
        android.util.Log.w("Callout", "Unable to open notification channel settings", e)
    }
}

/**
 * Copies the user-selected notification sound into MediaStore so Android's
 * notification service can still read it after the picker grant expires.
 */
private fun importCalloutAlertSound(context: Context, sourceUri: Uri): Uri? {
    val resolver = context.contentResolver
    val mimeType = resolver.getType(sourceUri)?.takeIf { it.startsWith("audio/") } ?: "audio/mpeg"
    val extension = when (mimeType.lowercase(Locale.ROOT)) {
        "audio/ogg", "audio/opus" -> "ogg"
        "audio/wav", "audio/x-wav" -> "wav"
        "audio/mp4", "audio/m4a", "audio/x-m4a" -> "m4a"
        "audio/aac" -> "aac"
        else -> "mp3"
    }
    val displayName = "Callout_Selected_Alert.$extension"
    val relativePath = Environment.DIRECTORY_NOTIFICATIONS + "/Callout"
    val existing = resolver.query(
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
        arrayOf(MediaStore.Audio.Media._ID),
        "${MediaStore.Audio.Media.DISPLAY_NAME}=? AND ${MediaStore.Audio.Media.RELATIVE_PATH}=?",
        arrayOf(displayName, "$relativePath/"),
        null
    )
    existing?.use { cursor ->
        val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
        while (cursor.moveToNext()) {
            resolver.delete(
                Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cursor.getLong(idColumn).toString()),
                null,
                null
            )
        }
    }
    val values = ContentValues().apply {
        put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
        put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
        put(MediaStore.Audio.Media.RELATIVE_PATH, "$relativePath/")
        put(MediaStore.Audio.Media.IS_NOTIFICATION, 1)
        put(MediaStore.Audio.Media.IS_RINGTONE, 0)
        put(MediaStore.Audio.Media.IS_ALARM, 0)
        put(MediaStore.Audio.Media.IS_MUSIC, 0)
    }
    val destination = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: return null
    return try {
        val input = resolver.openInputStream(sourceUri) ?: throw IllegalStateException("Cannot read selected sound")
        input.use { source ->
            val output = resolver.openOutputStream(destination) ?: throw IllegalStateException("Cannot save selected sound")
            output.use { target -> source.copyTo(target) }
        }
        destination
    } catch (error: Exception) {
        resolver.delete(destination, null, null)
        android.util.Log.e("Callout", "Unable to import selected alert sound", error)
        null
    }
}

private fun formatLocalTimestamp(value: String): String {
    return try {
        DateTimeFormatter.ofPattern("MMM d, yyyy h:mm:ss a", Locale.getDefault())
            .withZone(ZoneId.systemDefault()).format(Instant.parse(value))
    } catch (_: Exception) { value }
}

private fun JSONArray?.asObjects(): List<JSONObject> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { optJSONObject(it) }
}

// Team Status UI update: show response state while a callout is active.
// WARNO alarm is offered as an explicit member action.

// Build revision: optional WARNO alarm launcher action.


/**
 * Publishes the bundled alert into Android's shared notification-sound library
 * so it appears in the system sound picker (Android 10+ scoped-storage API).
 */
private fun MainActivity.registerCalloutNotificationSound() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return

    val resolver = contentResolver
    val displayName = "Police Search Warrant.mp3"
    val relativePath = Environment.DIRECTORY_NOTIFICATIONS + "/Callout"

    val existing = resolver.query(
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
        arrayOf(MediaStore.Audio.Media._ID),
        "${MediaStore.Audio.Media.DISPLAY_NAME}=? AND ${MediaStore.Audio.Media.RELATIVE_PATH}=?",
        arrayOf(displayName, "$relativePath/"),
        null
    )
    val alreadyInstalled = existing?.use { it.moveToFirst() } == true
    if (alreadyInstalled) return

    val values = ContentValues().apply {
        put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
        put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg")
        put(MediaStore.Audio.Media.RELATIVE_PATH, "$relativePath/")
        put(MediaStore.Audio.Media.IS_NOTIFICATION, 1)
        put(MediaStore.Audio.Media.IS_RINGTONE, 0)
        put(MediaStore.Audio.Media.IS_ALARM, 0)
        put(MediaStore.Audio.Media.IS_MUSIC, 0)
    }

    val soundUri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: return
    try {
        resources.openRawResource(R.raw.police_search_warrant).use { input ->
            resolver.openOutputStream(soundUri)?.use { output -> input.copyTo(output) }
                ?: throw IllegalStateException("Unable to write notification sound")
        }
    } catch (e: Exception) {
        resolver.delete(soundUri, null, null)
        android.util.Log.e("Callout", "Unable to register notification sound", e)
    }
}
