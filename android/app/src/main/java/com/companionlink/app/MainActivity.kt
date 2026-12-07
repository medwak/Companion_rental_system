package com.companionlink.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

sealed interface Screen {
    data object Login : Screen
    data object Register : Screen
    data object Browse : Screen
    data class Detail(val id: Long) : Screen
    data object Bookings : Screen
    data object Profile : Screen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize()) { App() } } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App() {
    var screen by remember { mutableStateOf<Screen>(Screen.Browse) }
    var user by remember { mutableStateOf(Session.user) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("CompanionLink", fontWeight = FontWeight.Bold) },
                actions = {
                    if (user == null) {
                        TextButton({ screen = Screen.Login }) { Text("Log in") }
                    } else {
                        TextButton({ screen = Screen.Bookings }) { Text("Bookings") }
                        if (user?.role == "companion") TextButton({ screen = Screen.Profile }) { Text("Profile") }
                        TextButton({ Session.token = null; Session.user = null; user = null; screen = Screen.Browse }) { Text("Log out") }
                    }
                }
            )
        },
        bottomBar = {
            if (screen != Screen.Browse && screen !is Screen.Login && screen !is Screen.Register)
                TextButton({ screen = Screen.Browse }, Modifier.padding(8.dp)) { Text("← Back to browse") }
        }
    ) { pad ->
        Box(Modifier.padding(pad).padding(16.dp)) {
            when (val s = screen) {
                Screen.Login -> AuthScreen(false, { screen = Screen.Register }) { u -> user = u; screen = if (u.role == "companion") Screen.Profile else Screen.Browse }
                Screen.Register -> AuthScreen(true, { screen = Screen.Login }) { u -> user = u; screen = if (u.role == "companion") Screen.Profile else Screen.Browse }
                Screen.Browse -> BrowseScreen { screen = Screen.Detail(it) }
                is Screen.Detail -> DetailScreen(s.id, user, onNeedLogin = { screen = Screen.Login }) { screen = Screen.Bookings }
                Screen.Bookings -> BookingsScreen(user)
                Screen.Profile -> ProfileScreen(user)
            }
        }
    }
}

@Composable
fun Stars(rating: Double) {
    Row {
        for (i in 1..5) Icon(
            if (i <= Math.round(rating)) Icons.Filled.Star else Icons.Filled.StarBorder,
            contentDescription = null, modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
fun AuthScreen(register: Boolean, onSwitch: () -> Unit, onDone: (User) -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var companion by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (register) "Create account" else "Log in", style = MaterialTheme.typography.headlineSmall)
        if (register) OutlinedTextField(name, { name = it }, label = { Text("Full name") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(email, { email = it }, label = { Text("Email") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(pass, { pass = it }, label = { Text("Password (8+ chars)") },
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        if (register) Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(companion, { companion = it }); Text("I want to offer companionship")
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(enabled = !busy, onClick = {
            busy = true; error = null
            scope.launch {
                try {
                    val r = if (register) Net.api.register(RegisterBody(name, email, pass, if (companion) "companion" else "client"))
                            else Net.api.login(LoginBody(email, pass))
                    Session.token = r.token; Session.user = r.user
                    onDone(r.user)
                } catch (e: Exception) { error = e.friendly() }
                busy = false
            }
        }) { Text(if (register) "Sign up" else "Log in") }
        TextButton(onSwitch) { Text(if (register) "Have an account? Log in" else "New here? Sign up") }
    }
}

@Composable
fun BrowseScreen(onOpen: (Long) -> Unit) {
    val scope = rememberCoroutineScope()
    var city by remember { mutableStateOf("") }
    var list by remember { mutableStateOf<List<Companion>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }

    fun load() = scope.launch {
        loading = true; error = null
        try { list = Net.api.companions(city = city.ifBlank { null }).companions } catch (e: Exception) { error = e.friendly() }
        loading = false
    }
    LaunchedEffect(Unit) { load() }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(city, { city = it }, label = { Text("City") }, singleLine = true, modifier = Modifier.weight(1f))
            Button({ load() }) { Text("Search") }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (loading) CircularProgressIndicator()
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list, key = { it.id }) { c ->
                Card(Modifier.fillMaxWidth(), onClick = { onOpen(c.id) }) {
                    Column(Modifier.padding(14.dp)) {
                        Text(c.name + if (c.is_verified) "  ✔ verified" else "", fontWeight = FontWeight.Bold)
                        Text("${c.city} · ${c.currency} ${c.hourly_rate.toInt()}/hr", style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Stars(c.avg_rating); Spacer(Modifier.width(6.dp))
                            Text("%.1f (%d)".format(c.avg_rating, c.review_count), style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.height(4.dp)); Text(c.headline)
                    }
                }
            }
        }
    }
}

private fun toIso(local: String): String? = try {
    val p = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).parse(local) ?: return null
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(p)
} catch (_: Exception) { null }

@Composable
fun DetailScreen(id: Long, user: User?, onNeedLogin: () -> Unit, onBooked: () -> Unit) {
    val scope = rememberCoroutineScope()
    var detail by remember { mutableStateOf<CompanionDetail?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var start by remember { mutableStateOf("") }
    var hours by remember { mutableStateOf("2") }
    var activity by remember { mutableStateOf("") }
    var place by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    LaunchedEffect(id) { try { detail = Net.api.companion(id) } catch (e: Exception) { error = e.friendly() } }

    val d = detail
    if (d == null) { if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error) else CircularProgressIndicator(); return }
    val c = d.companion
    val total = (hours.toDoubleOrNull() ?: 0.0) * c.hourly_rate

    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(c.name + if (c.is_verified) "  ✔ ID verified" else "", style = MaterialTheme.typography.headlineSmall)
        Row(verticalAlignment = Alignment.CenterVertically) { Stars(c.avg_rating); Text("  %.1f (%d reviews)".format(c.avg_rating, c.review_count)) }
        Text("${c.city} · ${c.currency} ${c.hourly_rate.toInt()}/hr")
        Text(c.bio)
        if (c.activities.isNotEmpty()) Text("Activities: " + c.activities.joinToString(", "), style = MaterialTheme.typography.bodySmall)

        HorizontalDivider()
        Text("Request a booking", style = MaterialTheme.typography.titleMedium)
        if (user?.role != "client") {
            if (user == null) Button(onNeedLogin) { Text("Log in to book") } else Text("Only client accounts can book.")
        } else {
            OutlinedTextField(start, { start = it }, label = { Text("Start (yyyy-MM-dd HH:mm)") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(hours, { hours = it }, label = { Text("Hours (1–12)") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(activity, { activity = it }, label = { Text("Activity") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(place, { place = it }, label = { Text("Meeting place (public)") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(notes, { notes = it }, label = { Text("Notes (optional)") }, modifier = Modifier.fillMaxWidth())
            Text("Total: ${c.currency} ${total.toInt()}", fontWeight = FontWeight.Bold)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button({
                val iso = toIso(start)
                if (iso == null) { error = "Enter start as yyyy-MM-dd HH:mm"; return@Button }
                scope.launch {
                    try {
                        Net.api.book(BookingBody(c.id, iso, hours.toDoubleOrNull() ?: 0.0, activity, place, notes.ifBlank { null }))
                        onBooked()
                    } catch (e: Exception) { error = e.friendly() }
                }
            }) { Text("Send request") }
        }

        HorizontalDivider()
        Text("Reviews", style = MaterialTheme.typography.titleMedium)
        if (d.reviews.isEmpty()) Text("No reviews yet.")
        d.reviews.forEach { r ->
            Column(Modifier.padding(vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Stars(r.rating.toDouble()); Text("  " + r.client_name.substringBefore(' ')) }
                r.comment?.let { Text(it) }
            }
        }
    }
}

@Composable
fun BookingsScreen(user: User?) {
    if (user == null) { Text("Please log in to see your bookings."); return }
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<Booking>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var rating by remember { mutableStateOf<Booking?>(null) }
    val isCompanion = user.role == "companion"

    fun load() = scope.launch {
        try { list = Net.api.bookings().bookings; error = null } catch (e: Exception) { error = e.friendly() }
    }
    fun act(id: Long, action: String) = scope.launch {
        try { Net.api.act(id, action); load() } catch (e: Exception) { error = e.friendly() }
    }
    LaunchedEffect(Unit) { load() }

    Column {
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (list.isEmpty() && error == null) Text("No bookings yet.")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list, key = { it.id }) { b ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(b.status.uppercase(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        Text("${b.activity} with ${b.other_name}", fontWeight = FontWeight.Bold)
                        Text("${b.start_time.take(16)} · ${b.duration_hours}h · ${b.meeting_place}", style = MaterialTheme.typography.bodySmall)
                        Text("Total ${b.total_amount}")
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (isCompanion && b.status == "pending") {
                                Button({ act(b.id, "accept") }) { Text("Accept") }
                                OutlinedButton({ act(b.id, "decline") }) { Text("Decline") }
                            }
                            if (b.status == "pending" || b.status == "accepted") OutlinedButton({ act(b.id, "cancel") }) { Text("Cancel") }
                            if (!isCompanion && b.status == "accepted") OutlinedButton({ act(b.id, "complete") }) { Text("Completed") }
                            if (!isCompanion && b.status == "completed" && !b.reviewed) Button({ rating = b }) { Text("Rate") }
                        }
                    }
                }
            }
        }
    }

    rating?.let { b ->
        var stars by remember { mutableIntStateOf(0) }
        var comment by remember { mutableStateOf("") }
        var rerr by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { rating = null },
            title = { Text("Rate ${b.other_name}") },
            text = {
                Column {
                    Row { for (i in 1..5) IconButton({ stars = i }) { Icon(if (i <= stars) Icons.Filled.Star else Icons.Filled.StarBorder, null) } }
                    OutlinedTextField(comment, { comment = it }, label = { Text("Comment (optional)") })
                    rerr?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton({
                    if (stars == 0) { rerr = "Pick 1–5 stars"; return@TextButton }
                    scope.launch {
                        try { Net.api.review(ReviewBody(b.id, stars, comment.ifBlank { null })); rating = null; load() }
                        catch (e: Exception) { rerr = e.friendly() }
                    }
                }) { Text("Submit") }
            },
            dismissButton = { TextButton({ rating = null }) { Text("Cancel") } }
        )
    }
}

@Composable
fun ProfileScreen(user: User?) {
    if (user == null || user.role != "companion") { Text("Companion accounts only."); return }
    val scope = rememberCoroutineScope()
    var headline by remember { mutableStateOf("") }
    var bio by remember { mutableStateOf("") }
    var city by remember { mutableStateOf("") }
    var rate by remember { mutableStateOf("") }
    var activities by remember { mutableStateOf("") }
    var languages by remember { mutableStateOf("") }
    var available by remember { mutableStateOf(true) }
    var msg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        try {
            val c = Net.api.companion(user.id).companion
            headline = c.headline; bio = c.bio; city = c.city; rate = c.hourly_rate.toInt().toString()
            activities = c.activities.joinToString(", "); languages = c.languages.joinToString(", "); available = c.is_available
        } catch (_: Exception) { /* no profile yet */ }
    }

    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("My companion profile", style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(headline, { headline = it }, label = { Text("Headline") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(bio, { bio = it }, label = { Text("About you") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
        OutlinedTextField(city, { city = it }, label = { Text("City") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(rate, { rate = it }, label = { Text("Rate per hour (KES)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(activities, { activities = it }, label = { Text("Activities (comma separated)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(languages, { languages = it }, label = { Text("Languages (comma separated)") }, modifier = Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically) { Switch(available, { available = it }); Spacer(Modifier.width(8.dp)); Text("Available for bookings") }
        msg?.let { Text(it) }
        Button({
            val split = { s: String -> s.split(",").map { it.trim() }.filter { it.isNotEmpty() } }
            scope.launch {
                msg = try {
                    Net.api.saveProfile(ProfileBody(headline, bio, city, rate.toDoubleOrNull() ?: 0.0, split(activities), split(languages), available))
                    "Profile saved"
                } catch (e: Exception) { e.friendly() }
            }
        }) { Text("Save profile") }
    }
}
