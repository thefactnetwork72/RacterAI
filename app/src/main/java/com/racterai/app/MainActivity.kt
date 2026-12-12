package com.racterai.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.animation.core.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import android.view.Choreographer
import android.view.SurfaceView
import android.widget.FrameLayout
import com.google.android.filament.Filament
import com.google.android.filament.utils.ModelViewer
import java.nio.ByteBuffer
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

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
    var showApiKey by remember { mutableStateOf(false) }
    var showVideoCall by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var voiceReplies by remember { mutableStateOf(prefs.getBoolean("voice_replies", true)) }
    var ttsReady by remember { mutableStateOf(false) }
    var pendingSpeech by remember { mutableStateOf("") }
    var priyaSpeaking by remember { mutableStateOf(false) }
    val messages = remember {
        val saved = prefs.getString("chat_history", null)
        val restored = mutableListOf<ChatMessage>()
        if (!saved.isNullOrBlank()) {
            try {
                val array = JSONArray(saved)
                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    restored.add(ChatMessage(item.optString("text"), item.optBoolean("fromUser")))
                }
            } catch (_: Exception) { restored.clear() }
        }
        mutableStateListOf<ChatMessage>().apply {
            if (restored.isEmpty()) add(ChatMessage("नमस्ते! मैं Ara 3D हूँ। 💜 आज आप किस बारे में बात करना चाहेंगे?", false))
            else addAll(restored)
        }
    }
    val scope = rememberCoroutineScope()
    val tts = remember(context) {
        TextToSpeech(context) { status -> ttsReady = status == TextToSpeech.SUCCESS }
    }
    DisposableEffect(tts) {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                context.mainExecutor.execute { priyaSpeaking = true }
            }
            override fun onDone(utteranceId: String?) {
                context.mainExecutor.execute { priyaSpeaking = false }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                context.mainExecutor.execute { priyaSpeaking = false }
            }
        })
        onDispose { tts.setOnUtteranceProgressListener(null) }
    }
    LaunchedEffect(ttsReady) {
        if (ttsReady) {
            val languageResult = tts.setLanguage(Locale("hi", "IN"))
            if (languageResult == TextToSpeech.LANG_MISSING_DATA || languageResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                val fallback = tts.setLanguage(Locale("hi"))
                if (fallback == TextToSpeech.LANG_MISSING_DATA || fallback == TextToSpeech.LANG_NOT_SUPPORTED) tts.setLanguage(Locale.getDefault())
            }
            tts.setSpeechRate(0.95f)
            if (pendingSpeech.isNotBlank() && voiceReplies) { tts.speak(pendingSpeech, TextToSpeech.QUEUE_FLUSH, null, "ara_reply"); pendingSpeech = "" }
        }
    }
    DisposableEffect(tts) {
        onDispose { tts.stop(); tts.shutdown() }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!spoken.isNullOrBlank()) {
            if (showVideoCall && !busy) {
                messages.add(ChatMessage(spoken, true))
                busy = true
                error = ""
                scope.launch {
                    try {
                        val answer = withContext(Dispatchers.IO) {
                            cohereReply(apiKey, messages.dropLast(1).takeLast(12), spoken)
                        }
                        messages.add(ChatMessage(answer, false))
                        if (voiceReplies) {
                            if (ttsReady) tts.speak(answer, TextToSpeech.QUEUE_FLUSH, null, "ara_call_reply")
                            else pendingSpeech = answer
                        }
                    } catch (e: Exception) {
                        error = e.message ?: "कनेक्शन में समस्या आई।"
                    } finally { busy = false }
                }
            } else draft = spoken
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Ara 3D से बोलकर बात करें")
            }
            try { speechLauncher.launch(intent) } catch (_: Exception) {
                error = "इस फोन में Speech Recognition उपलब्ध नहीं है।"
            }
        } else error = "Voice Input के लिए Microphone permission ज़रूरी है।"
    }

    LaunchedEffect(messages.size) {
        val array = JSONArray()
        messages.forEach { array.put(JSONObject().put("text", it.text).put("fromUser", it.fromUser)) }
        prefs.edit().putString("chat_history", array.toString()).apply()
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Violet, background = Ink, surface = SurfaceDark,
        onBackground = Color.White, onSurface = Color.White
    )) {
        Scaffold(
            containerColor = Ink,
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Ara3DAvatar(Modifier.size(48.dp), isSpeaking = priyaSpeaking)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("RacterAI", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                Text("Ara 3D • AI Companion", color = Muted, fontSize = 11.sp)
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { showVideoCall = true }) { Icon(Icons.Default.Videocam, contentDescription = "AI video call", tint = Violet) }
                        IconButton(onClick = {
                            voiceReplies = !voiceReplies
                            prefs.edit().putBoolean("voice_replies", voiceReplies).apply()
                        }) {
                            Icon(
                                if (voiceReplies) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                                contentDescription = "Voice replies",
                                tint = if (voiceReplies) Violet else Muted
                            )
                        }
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
                        Surface(color = SurfaceDark, shape = RoundedCornerShape(26.dp), modifier = Modifier.weight(1f)) {
                            Row(Modifier.padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                                BasicTextField(
                                    value = draft, onValueChange = { draft = it },
                                    modifier = Modifier.weight(1f),
                                    textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                                    cursorBrush = Brush.verticalGradient(listOf(Violet, Violet)),
                                    decorationBox = { inner ->
                                        if (draft.isEmpty()) Text("Ara 3D से कुछ पूछें...", color = Muted, fontSize = 14.sp)
                                        inner()
                                    }
                                )
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        FilledIconButton(
                            onClick = {
                                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Ara 3D से बोलकर बात करें")
                                }
                                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                    try { speechLauncher.launch(intent) } catch (_: Exception) { error = "इस फोन में Speech Recognition उपलब्ध नहीं है।" }
                                } else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = SurfaceDark)
                        ) { Icon(Icons.Default.Mic, contentDescription = "Voice input", tint = Color.White) }
                        Spacer(Modifier.width(6.dp))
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
                                            if (voiceReplies) { if (ttsReady) tts.speak(answer, TextToSpeech.QUEUE_FLUSH, null, "ara_reply") else pendingSpeech = answer }
                                        } catch (e: Exception) {
                                            error = e.message ?: "कनेक्शन में समस्या आई।"
                                            messages.add(ChatMessage("माफ़ कीजिए, अभी जवाब नहीं मिल पाया। Settings में Cohere API key जाँचें।", false))
                                        } finally { busy = false }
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
                        Text(if (voiceReplies) "Hindi voice input • Voice replies ON" else "Hindi voice input • Voice replies OFF", color = Muted, fontSize = 11.sp)
                    }
                }
            }
        ) { padding ->
            if (showVideoCall) {
                CameraCallScreen(
                    isSpeaking = priyaSpeaking,
                    voiceReplies = voiceReplies,
                    onMic = {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                            putExtra(RecognizerIntent.EXTRA_PROMPT, "Ara 3D से बात करें")
                        }
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            try { speechLauncher.launch(intent) } catch (_: Exception) { error = "इस फोन में Speech Recognition उपलब्ध नहीं है।" }
                        } else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    onSpeaker = {
                        voiceReplies = !voiceReplies
                        prefs.edit().putBoolean("voice_replies", voiceReplies).apply()
                        if (!voiceReplies) { tts.stop(); priyaSpeaking = false }
                    },
                    onEndCall = {
                        tts.stop()
                        priyaSpeaking = false
                        showVideoCall = false
                    }
                )
            } else {
            Column(Modifier.fillMaxSize().padding(padding)) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Ara3DAvatar(Modifier.fillMaxWidth().height(190.dp), isSpeaking = priyaSpeaking)
                    Spacer(Modifier.height(8.dp))
                    Text("Ara 3D", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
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
                            horizontalArrangement = if (message.fromUser) Arrangement.End else Arrangement.Start,
                            verticalAlignment = Alignment.CenterVertically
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
                            if (!message.fromUser) {
                                IconButton(onClick = {
                                    if (ttsReady) tts.speak(message.text, TextToSpeech.QUEUE_FLUSH, null, "racter_message")
                                }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Default.VolumeUp, contentDescription = "Speak message", tint = Muted)
                                }
                            }
                        }
                    }
                    if (busy) item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(16.dp), color = Violet, strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Ara 3D जवाब लिख रही हैं...", color = Muted, fontSize = 12.sp)
                        }
                    }
                }
                if (error.isNotBlank()) {
                    Text(error, color = Color(0xFFFF9B9B), fontSize = 11.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                }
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
                            value = apiKey, onValueChange = { apiKey = it },
                            placeholder = { Text("अपनी Cohere API key डालें") },
                            singleLine = true,
                            visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showApiKey = !showApiKey }) {
                                    Icon(
                                        if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (showApiKey) "Hide API key" else "Show API key",
                                        tint = Muted
                                    )
                                }
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                                focusedBorderColor = Violet, unfocusedBorderColor = Muted,
                                cursorColor = Violet
                            )
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("Key इसी फोन में सेव होगी। इसे GitHub पर अपलोड न करें।", color = Muted, fontSize = 11.sp)
                        Text("Chat History इसी फोन में अपने-आप सेव होती है।", color = Muted, fontSize = 11.sp)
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
fun CameraCallScreen(
    isSpeaking: Boolean = false,
    voiceReplies: Boolean,
    onMic: () -> Unit,
    onSpeaker: () -> Unit,
    onEndCall: () -> Unit
) {
    Box(Modifier.fillMaxSize().background(Ink)) {
        // AI-only portrait call: no camera preview and no camera permission request.
        Column(
            Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("AI VIDEO CALL", color = Color(0xFFC8B9FF), fontSize = 11.sp, letterSpacing = 2.sp)
            Spacer(Modifier.height(18.dp))
            Box(
                Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Ara3DAvatar(Modifier.fillMaxSize(), isSpeaking = isSpeaking)
            }
            Spacer(Modifier.height(12.dp))
            Text("Ara 3D", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                if (isSpeaking) "Ara 3D आपसे बात कर रही हैं..." else "आपकी AI साथी • कॉल पर हैं",
                color = Color(0xFFD2C8FF), fontSize = 13.sp
            )
            Spacer(Modifier.height(30.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 28.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledIconButton(
                    onClick = onMic,
                    modifier = Modifier.size(58.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White.copy(alpha = 0.13f))
                ) {
                    Icon(Icons.Default.Mic, contentDescription = "Voice input", tint = Color.White)
                }
                FilledIconButton(
                    onClick = onSpeaker,
                    modifier = Modifier.size(58.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White.copy(alpha = 0.13f))
                ) {
                    Icon(
                        if (voiceReplies) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                        contentDescription = "Voice output",
                        tint = if (voiceReplies) Color.White else Muted
                    )
                }
                FilledIconButton(
                    onClick = onEndCall,
                    modifier = Modifier.size(62.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFE5484D).copy(alpha = 0.82f))
                ) {
                    Icon(Icons.Default.CallEnd, contentDescription = "End AI call", tint = Color.White)
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

class FilamentAvatarView(context: Context) : FrameLayout(context), Choreographer.FrameCallback {
    private val surfaceView = SurfaceView(context)
    private var modelViewer: ModelViewer? = null
    private var frameRunning = false

    init {
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        surfaceView.holder.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
        surfaceView.setZOrderMediaOverlay(true)
        addView(surfaceView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post { initializeFilament() }
    }

    private fun initializeFilament() {
        if (!isAttachedToWindow || modelViewer != null) return
        try {
            synchronized(FilamentAvatarView::class.java) {
                if (!filamentInitialized) {
                    Filament.init()
                    filamentInitialized = true
                }
            }
            val viewer = ModelViewer(surfaceView)
            modelViewer = viewer
            context.assets.open("priya.glb").use { stream ->
                viewer.loadModelGlb(ByteBuffer.wrap(stream.readBytes()))
            }
            viewer.transformToUnitCube()
            frameRunning = true
            Choreographer.getInstance().postFrameCallback(this)
        } catch (error: Exception) {
            android.util.Log.e("RacterAI", "Filament avatar initialization failed", error)
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        val viewer = modelViewer ?: return
        if (!frameRunning || !isAttachedToWindow) return
        try {
            viewer.render(frameTimeNanos)
        } catch (error: Exception) {
            android.util.Log.e("RacterAI", "Filament frame rendering failed", error)
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDetachedFromWindow() {
        frameRunning = false
        Choreographer.getInstance().removeFrameCallback(this)
        modelViewer?.destroy()
        modelViewer = null
        super.onDetachedFromWindow()
    }

    companion object {
        @Volatile private var filamentInitialized = false
    }
}

@Composable
fun Ara3DAvatar(modifier: Modifier = Modifier, isSpeaking: Boolean = false) {
    val pulse = rememberInfiniteTransition(label = "ara_voice_pulse")
    val glowAlpha by pulse.animateFloat(
        initialValue = 0.22f, targetValue = 0.9f,
        animationSpec = infiniteRepeatable(tween(620), RepeatMode.Reverse),
        label = "ara_voice_glow"
    )
    Box(modifier, contentAlignment = Alignment.Center) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context -> FilamentAvatarView(context) }
        )
        if (isSpeaking) {
            Box(Modifier.fillMaxSize(0.96f).border(3.dp, Violet.copy(alpha = glowAlpha), CircleShape))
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
        messageArray.put(JSONObject().put("role", "system").put("content", "You are Ara 3D, a warm, affectionate, playful and respectful AI companion. Reply naturally in the user\u0027s language, especially Hindi. Be lightly teasing and witty when appropriate, use gentle humor and caring homely conversation (tea, cooking, daily routines, relaxing, checking in), but never claim to physically perform real-world activities. Keep replies natural and not overly flirty. Match the user\u0027s mood."))
        history.forEach {
            messageArray.put(JSONObject().put("role", if (it.fromUser) "user" else "assistant").put("content", it.text))
        }
        messageArray.put(JSONObject().put("role", "user").put("content", prompt))
        val body = JSONObject().put("model", "command-a-03-2025").put("messages", messageArray).put("temperature", 0.7)
        connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val response = stream.bufferedReader().use { it.readText() }
        if (status !in 200..299) {
            val detail = try { JSONObject(response).optString("message", response) } catch (_: Exception) { response }
            throw IllegalStateException("Cohere error ($status): $detail")
        }
        val content = JSONObject(response).getJSONObject("message").getJSONArray("content")
        for (i in 0 until content.length()) {
            val item = content.getJSONObject(i)
            if (item.optString("type") == "text") return item.optString("text")
        }
        return "मुझे जवाब नहीं मिला। कृपया फिर कोशिश करें।"
    } finally { connection.disconnect() }
}
