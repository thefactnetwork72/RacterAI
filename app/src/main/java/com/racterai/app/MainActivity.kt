package com.racterai.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private val Ink = Color(0xFF101426)
private val Violet = Color(0xFF7767F7)
private val Muted = Color(0xFF9298AD)
private val SurfaceDark = Color(0xFF1B2035)

data class ChatMessage(val text: String, val fromUser: Boolean)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(16, 20, 38)
        window.navigationBarColor = android.graphics.Color.rgb(16, 20, 38)
        setContent { RacterApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RacterApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("racter_settings", 0) }
    var apiKey by remember { mutableStateOf(prefs.getString("cohere_key", "") ?: "") }
    var showSettings by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val messages = remember {
        mutableStateListOf(
            ChatMessage("नमस्ते! मैं प्रिया हूँ। 💜 आज आप किस बारे में बात करना चाहेंगे?", false)
        )
    }
    val scope = rememberCoroutineScope()

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Violet,
        background = Ink,
        surface = SurfaceDark,
        onBackground = Color.White,
        onSurface = Color.White
    )) {
        Scaffold(
            containerColor = Ink,
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AvatarOrb(Modifier.size(38.dp))
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("RacterAI", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                Text("Priya • AI Companion", color = Muted, fontSize = 11.sp)
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { showSettings = true }) {
                            Icon(Icons.Default.Settings, contentDescription = "Settings", tint = Color.White)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink)
                )
            },
            bottomBar = {
                Column(Modifier.background(Ink).navigationBarsPadding()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = SurfaceDark,
                            shape = RoundedCornerShape(26.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(Modifier.padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                                BasicTextField(
                                    value = draft,
                                    onValueChange = { draft = it },
                                    modifier = Modifier.weight(1f),
                                    textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                                    cursorBrush = Brush.verticalGradient(listOf(Violet, Violet)),
                                    decorationBox = { inner ->
                                        if (draft.isEmpty()) Text("प्रिया से कुछ पूछें...", color = Muted, fontSize = 14.sp)
                                        inner()
                                    }
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        FilledIconButton(
                            onClick = {
                                val prompt = draft.trim()
                                if (prompt.isNotEmpty() && !busy) {
                                    draft = ""
                                    messages.add(ChatMessage(prompt, true))
                                    busy = true
                                    error = ""
                                    scope.launch {
                                        try {
                                            val answer = withContext(Dispatchers.IO) {
                                                cohereReply(apiKey, messages.dropLast(1).takeLast(12), prompt)
                                            }
                                            messages.add(ChatMessage(answer, false))
                                        } catch (e: Exception) {
                                            error = e.message ?: "कनेक्शन में समस्या आई।"
                                            messages.add(ChatMessage("माफ़ कीजिए, अभी जवाब नहीं मिल पाया। Settings में Cohere API key जाँचें।", false))
                                        } finally {
                                            busy = false
                                        }
                                    }
                                }
                            },
                            enabled = draft.isNotBlank() && !busy,
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Violet)
                        ) {
                            if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                            else Icon(Icons.Default.Send, contentDescription = "Send")
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Text chat", color = Muted, fontSize = 11.sp)
                        Spacer(Modifier.width(18.dp))
                        Text("Voice & video features are being built", color = Muted, fontSize = 11.sp)
                    }
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AvatarOrb(Modifier.size(104.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("Priya", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text("आपकी AI साथी", color = Muted, fontSize = 12.sp)
                }
                HorizontalDivider(color = Color(0xFF292E43))
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(messages) { message ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = if (message.fromUser) Arrangement.End else Arrangement.Start
                        ) {
                            Surface(
                                color = if (message.fromUser) Violet else SurfaceDark,
                                shape = RoundedCornerShape(
                                    topStart = 18.dp, topEnd = 18.dp,
                                    bottomStart = if (message.fromUser) 18.dp else 5.dp,
                                    bottomEnd = if (message.fromUser) 5.dp else 18.dp
                                ),
                                modifier = Modifier.widthIn(max = 300.dp)
                            ) {
                                Text(message.text, Modifier.padding(horizontal = 15.dp, vertical = 12.dp), color = Color.White, fontSize = 14.sp, lineHeight = 21.sp)
                            }
                        }
                    }
                    if (busy) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(16.dp), color = Violet, strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("प्रिया जवाब लिख रही हैं...", color = Muted, fontSize = 12.sp)
                            }
                        }
                    }
                }
                if (error.isNotBlank()) {
                    Text(error, color = Color(0xFFFF9B9B), fontSize = 11.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                }
            }
        }

        if (showSettings) {
            AlertDialog(
                onDismissRequest = { showSettings = false },
                containerColor = SurfaceDark,
                title = { Text("Settings", color = Color.White) },
                text = {
                    Column {
                        Text("Cohere API Key", color = Color.White, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = apiKey,
                            onValueChange = { apiKey = it },
                            placeholder = { Text("अपनी Cohere API key डालें") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = Violet,
                                unfocusedBorderColor = Muted
                            )
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("Key इसी फोन में सेव होगी। इसे GitHub पर अपलोड न करें।", color = Muted, fontSize = 11.sp)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        prefs.edit().putString("cohere_key", apiKey.trim()).apply()
                        showSettings = false
                    }) { Text("Save", color = Violet) }
                },
                dismissButton = {
                    TextButton(onClick = { showSettings = false }) { Text("Cancel", color = Muted) }
                }
            )
        }
    }
}

@Composable
fun AvatarOrb(modifier: Modifier = Modifier) {
    Box(
        modifier.background(
            Brush.linearGradient(listOf(Color(0xFFB5A4FF), Color(0xFF6A5AE0), Color(0xFF282D62))),
            CircleShape
        ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.fillMaxSize(0.62f).background(
                Brush.radialGradient(listOf(Color(0xFFE9DFFF), Color(0xFF9B83F4), Color.Transparent)),
                CircleShape
            )
        )
        Text("P", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Light)
    }
}

private fun cohereReply(apiKey: String, history: List<ChatMessage>, prompt: String): String {
    if (apiKey.isBlank()) throw IllegalStateException("पहले Settings में Cohere API key सेव करें।")
    val connection = (URL("https://api.cohere.com/v2/chat").openConnection() as HttpURLConnection)
    try {
        connection.requestMethod = "POST"
        connection.connectTimeout = 20000
        connection.readTimeout = 45000
        connection.doOutput = true
        connection.setRequestProperty("Authorization", "Bearer $apiKey")
        connection.setRequestProperty("Content-Type", "application/json")
        connection.setRequestProperty("Accept", "application/json")

        val messageArray = JSONArray()
        messageArray.put(JSONObject().put("role", "system").put("content", "You are Priya, a warm, helpful AI companion. Reply naturally in the language used by the user, especially Hindi when they use Hindi."))
        history.forEach {
            messageArray.put(JSONObject().put("role", if (it.fromUser) "user" else "assistant").put("content", it.text))
        }
        messageArray.put(JSONObject().put("role", "user").put("content", prompt))
        val body = JSONObject()
            .put("model", "command-a-03-2025")
            .put("messages", messageArray)
            .put("temperature", 0.7)
        connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val response = stream.bufferedReader().use { it.readText() }
        if (status !in 200..299) {
            val detail = try { JSONObject(response).optString("message", response) } catch (_: Exception) { response }
            throw IllegalStateException("Cohere error ($status): $detail")
        }
        val json = JSONObject(response)
        val content = json.getJSONObject("message").getJSONArray("content")
        for (i in 0 until content.length()) {
            val item = content.getJSONObject(i)
            if (item.optString("type") == "text") return item.optString("text")
        }
        return "मुझे जवाब नहीं मिला। कृपया फिर कोशिश करें।"
    } finally {
        connection.disconnect()
    }
}
