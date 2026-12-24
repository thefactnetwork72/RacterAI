package com.racterai.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.util.Log
import android.content.pm.PackageManager
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.Locale

private val Night = Color(0xFF10131B)
private val Panel = Color(0xFF1B2230)
private val Accent = Color(0xFFB8A2FF)

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
 private var tts: TextToSpeech? = null
 private var recognizer: SpeechRecognizer? = null
 @Volatile private var recognizerActive = false
 @Volatile private var bargeInTriggered = false
 @Volatile private var recognizerGeneration = 0
 @Volatile private var ttsSpeaking = false
 private var speechReady = false
 private var queuedSpeech: String? = null
 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  // Keep Android status/notification and navigation bars visible. Let the UI resize
  // for keyboards and adapt naturally to portrait, landscape, and different screens.
  window.decorView.systemUiVisibility = 0
  window.statusBarColor = android.graphics.Color.rgb(16, 19, 27)
  window.navigationBarColor = android.graphics.Color.rgb(16, 19, 27)
  window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
  tts = TextToSpeech(this, this)
  setContent { AraHome({ speak(it) }, { startListening() }, { stopVoice() }, { stopSpeechOutput() }) }
 }
 override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
  super.onRequestPermissionsResult(requestCode, permissions, grantResults)
  if (requestCode == 701) {
   if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
    pendingVoiceError = null
    startListening()
   } else {
    recognizerActive = false
    pendingVoiceError = "Microphone permission is required to use voice mode."
    audioState = "error"
   }
  }
 }
 override fun onInit(status: Int) {
  speechReady = status == TextToSpeech.SUCCESS
  if (!speechReady) {
   runOnUiThread { Toast.makeText(this, "Text-to-speech engine initialize nahi hua. Phone Settings mein Speech output check karein.", Toast.LENGTH_LONG).show() }
   return
  }
  tts?.setAudioAttributes(AudioAttributes.Builder()
   .setUsage(AudioAttributes.USAGE_MEDIA)
   .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
   .build())
  tts?.setSpeechRate(1.0f)
  tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
   override fun onStart(utteranceId: String?) {
    ttsSpeaking = true
    MainActivity.audioState = if (recognizerActive) "duplex" else "output"
   }
   override fun onDone(utteranceId: String?) {
    ttsSpeaking = false
    MainActivity.audioState = if (recognizerActive) "input" else "idle"
    MainActivity.currentViseme = -1
    MainActivity.currentExpression = "neutral"
   }
   @Deprecated("Deprecated in Java")
   override fun onError(utteranceId: String?) {
    ttsSpeaking = false
    MainActivity.audioState = if (recognizerActive) "input" else "error"
    MainActivity.currentViseme = -1
    MainActivity.currentExpression = "neutral"
   }
   override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
    val text = MainActivity.currentSpeechText
    val ch = text.getOrNull(start)?.lowercaseChar()
    val next = text.getOrNull(start + 1)?.lowercaseChar()
    MainActivity.currentViseme = when {
     ch == null -> -1
     ch in listOf('p','b','m','प','ब','म') -> 20
     ch in listOf('f','v','फ','व') -> 21
     ch in listOf('t','d','ट','त','ड','द') -> 23
     ch in listOf('k','g','q','क','ख','ग','घ') -> 24
     ch in listOf('c','j','x','च','छ','ज','झ','श') -> 25
     ch in listOf('s','z','स','ज') -> 26
     ch in listOf('n','न') -> 27
     ch in listOf('r','र') -> 28
     ch in listOf('a','अ','आ') -> 29
     ch in listOf('e','ए','ऐ') -> 30
     ch in listOf('i','y','इ','ई') -> 31
     ch in listOf('o','ओ','औ') -> 32
     ch in listOf('u','w','उ','ऊ') -> 33
     ch in listOf('h','थ','ध') -> 22
     else -> 11
    }
   }
  })
  val hindiResult = tts?.setLanguage(Locale("hi", "IN"))
  if (hindiResult == TextToSpeech.LANG_MISSING_DATA || hindiResult == TextToSpeech.LANG_NOT_SUPPORTED) {
   tts?.setLanguage(Locale.getDefault())
  }
  queuedSpeech?.let { queued ->
   queuedSpeech = null
   speak(queued)
  }
 }
 private fun speak(text: String) {
  MainActivity.currentSpeechText = text
  val lowerReply = text.lowercase(Locale.ROOT)
  MainActivity.currentExpression = when {
   listOf("haha","lol","great","wonderful","happy","love","awesome","khushi","maza","खुश","हँस","मुस्कुरा").any { lowerReply.contains(it) } -> "happy"
   listOf("sorry","sad","dukh","udaas","miss you","दुख","उदास","अफसोस","माफ").any { lowerReply.contains(it) } -> "sad"
   listOf("wow","surprised","really","अरे","वाह","सच में","हैरान").any { lowerReply.contains(it) } -> "surprised"
   listOf("angry","upset","naraz","गुस्सा","नाराज़").any { lowerReply.contains(it) } -> "angry"
   else -> "neutral"
  }
  MainActivity.currentViseme = 29
  val selectedLanguage = getSharedPreferences("ara_settings", 0).getString("language", "Hinglish") ?: "Hinglish"
  val locale = if (selectedLanguage == "English") Locale("en", "IN") else Locale("hi", "IN")
  val languageResult = tts?.setLanguage(locale)
  if (languageResult == TextToSpeech.LANG_MISSING_DATA || languageResult == TextToSpeech.LANG_NOT_SUPPORTED) tts?.setLanguage(Locale.getDefault())
  // Keep recognition active during TTS. Partial results may interrupt speech
  // when they contain words that are not simply an echo of the current reply.
  bargeInTriggered = false
  ttsSpeaking = true
  audioState = if (recognizerActive) "duplex" else "output"
  if (!speechReady) { queuedSpeech = text; return }
  val result = tts?.speak(text, TextToSpeech.QUEUE_FLUSH,
   Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f) }, "ara_reply")
  if (result == TextToSpeech.ERROR) {
   ttsSpeaking = false
   audioState = "error"
   currentViseme = -1
   Toast.makeText(this, "Voice output failed. Phone ka Text-to-speech engine check karein.", Toast.LENGTH_LONG).show()
  }
 }
 private fun stopSpeechOutput() { tts?.stop(); ttsSpeaking = false; currentSpeechText = ""; currentViseme = -1; currentExpression = "neutral"; audioState = if (recognizerActive) "input" else "idle" }
 private fun stopVoice() { ++recognizerGeneration; recognizer?.cancel(); recognizerActive = false; ttsSpeaking = false; bargeInTriggered = false; tts?.stop(); currentSpeechText = ""; currentViseme = -1; currentExpression = "neutral"; pendingVoiceText = null; pendingVoiceError = null; audioState = "idle" }
 private fun normalizedVoiceWords(value: String): Set<String> = value.lowercase(Locale.ROOT)
  .replace(Regex("[^\\p{L}\\p{N} ]"), " ").split(Regex("\\s+")).filter { it.length >= 2 }.toSet()
 private fun isLikelyUserInterruption(transcript: String): Boolean {
  val heard = normalizedVoiceWords(transcript)
  if (heard.isEmpty()) return false
  val spoken = normalizedVoiceWords(MainActivity.currentSpeechText)
  if (spoken.isEmpty()) return true
  val overlap = heard.count { it in spoken }.toFloat() / heard.size.toFloat()
  return (heard.size >= 2 && overlap < 0.35f) || (heard.size == 1 && overlap == 0f && transcript.trim().length >= 3)
 }
 private fun startListening() {
  // Keep the platform recognizer running during TTS to allow barge-in.
  if (recognizerActive) return
  if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
   requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 701); return
  }
  if (!SpeechRecognizer.isRecognitionAvailable(this)) {
   pendingVoiceError = "Speech recognition is not available on this device."
   audioState = "error"
   return
  }
  if (recognizer == null) recognizer = SpeechRecognizer.createSpeechRecognizer(this)
  pendingVoiceError = null
  val sessionId = ++recognizerGeneration
  recognizer = recognizer?.also { sr ->
   recognizerActive = true
   bargeInTriggered = false
   sr.setRecognitionListener(object : RecognitionListener {
    override fun onReadyForSpeech(params: Bundle?) {
     if (sessionId != recognizerGeneration) return
     MainActivity.audioState = if (ttsSpeaking) "duplex" else "input"
    }
    override fun onBeginningOfSpeech() {
     if (sessionId != recognizerGeneration) return
     MainActivity.audioState = if (ttsSpeaking) "duplex" else "input"
    }
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onError(error: Int) {
     if (sessionId != recognizerGeneration) return
     recognizerActive = false
     if (ttsSpeaking) { MainActivity.audioState = "output"; return }
     MainActivity.audioState = "error"
     // No toast/beep: recoverable recognizer timeouts are retried silently by the live-session loop.
     pendingVoiceError = if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) "Microphone permission is required." else null
    }
    override fun onResults(results: Bundle?) {
     if (sessionId != recognizerGeneration) return
     recognizerActive = false
     val transcript = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
     if (ttsSpeaking) {
      if (!transcript.isNullOrBlank() && isLikelyUserInterruption(transcript)) {
       bargeInTriggered = true
       tts?.stop()
       ttsSpeaking = false
       currentSpeechText = ""
       currentViseme = -1
       audioState = "input"
       pendingVoiceText = transcript
      } else audioState = "output"
     } else {
      pendingVoiceText = transcript
      if (pendingVoiceText.isNullOrBlank()) {
       audioState = "error"
       pendingVoiceError = null
      } else audioState = "idle"
     }
    }
    override fun onPartialResults(partialResults: Bundle?) {
     if (sessionId != recognizerGeneration) return
     val transcript = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
     if (ttsSpeaking && !bargeInTriggered && !transcript.isNullOrBlank() && isLikelyUserInterruption(transcript)) {
      bargeInTriggered = true
      tts?.stop()
      ttsSpeaking = false
      currentSpeechText = ""
      currentViseme = -1
      MainActivity.audioState = "input"
      MainActivity.pendingVoiceText = transcript
      ++recognizerGeneration
      recognizerActive = false
      recognizer?.cancel()
     } else if (ttsSpeaking) MainActivity.audioState = "duplex"
    }
    override fun onEvent(eventType: Int, params: Bundle?) {}
   })
   val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 650L)
   }
   try { sr.startListening(intent) } catch (_: Exception) {
    if (sessionId == recognizerGeneration) {
     recognizerActive = false
     MainActivity.audioState = "error"
    }
   }
  }
 }
 override fun onDestroy() { stopVoice(); recognizer?.destroy(); tts?.shutdown(); super.onDestroy() }
 companion object {
  @Volatile var pendingVoiceText: String? = null
  @Volatile var pendingVoiceError: String? = null
  @Volatile var audioState: String = "idle"
  @Volatile var currentSpeechText: String = ""
  @Volatile var currentViseme: Int = -1
  @Volatile var currentExpression: String = "neutral"
 }
}

@Composable
private fun AraHome(onSpeak: (String) -> Unit, onListen: () -> Unit, onStop: () -> Unit, onMuteOutput: () -> Unit) {
 val context = androidx.compose.ui.platform.LocalContext.current
 val prefs = remember { context.getSharedPreferences("ara_settings", 0) }
 var name by remember { mutableStateOf(prefs.getString("display_name", "You") ?: "You") }
 var photoUri by remember { mutableStateOf(prefs.getString("photo_uri", null)) }
 var apiKey by remember { mutableStateOf(prefs.getString("cohere_key", "") ?: "") }
 var personality by remember { mutableStateOf(prefs.getString("personality", "Warm, playful, caring and natural.") ?: "") }
 var language by remember { mutableStateOf(prefs.getString("language", "Hinglish") ?: "Hinglish") }
 var darkTheme by remember { mutableStateOf(prefs.getBoolean("dark_theme", true)) }
 LaunchedEffect(Unit) { prefs.edit().remove("accent_color").apply() }
 var imageGenerationEnabled by remember { mutableStateOf(prefs.getBoolean("image_generation", false)) }
 var imageInstruction by remember { mutableStateOf(prefs.getString("image_instruction", "Create vivid, cinematic, realistic images. Keep the subject consistent with the conversation.") ?: "") }
 val pageBg = if (darkTheme) Night else Color(0xFFF5F5F7)
 val panelBg = if (darkTheme) Panel else Color(0xFFFFFFFF)
 val primaryText = if (darkTheme) Color.White else Color(0xFF202124)
 val secondaryText = if (darkTheme) Color.LightGray else Color(0xFF62666D)
 var showSettings by remember { mutableStateOf(false) }
 var showProfile by remember { mutableStateOf(false) }
 var videoMode by remember { mutableStateOf(false) }
 var voiceMode by remember { mutableStateOf(false) }
 var micOn by remember { mutableStateOf(false) }
 var micAudioState by remember { mutableStateOf("idle") }
 var speakerOn by remember { mutableStateOf(true) }
 var input by remember { mutableStateOf("") }
 var busy by remember { mutableStateOf(false) }
 var imageGenerationCount by remember { mutableStateOf(0) }
 val imageGenerating = imageGenerationCount > 0
 var avatarActivity by remember { mutableStateOf("idle") }
 var conversationActivity by remember { mutableStateOf("idle") }
 var conversationPosture by remember { mutableStateOf("standing") }
 var lastSpontaneousActivity by remember { mutableStateOf("teasing") }
 var chat by remember {
  mutableStateOf(runCatching {
   val saved = JSONArray(prefs.getString("chat_history", "[]") ?: "[]")
   (0 until saved.length()).mapNotNull { index ->
    val item = saved.optJSONObject(index) ?: return@mapNotNull null
    val speaker = item.optString("speaker")
    val message = item.optString("message")
    if (speaker.isBlank() || message.isBlank()) null else speaker to message
   }.takeLast(300).ifEmpty { listOf("Ara" to "Hi! Main Ara hoon. Aaj tumhara din kaisa raha?") }
  }.getOrElse { listOf("Ara" to "Hi! Main Ara hoon. Aaj tumhara din kaisa raha?") })
 }
 val scope = rememberCoroutineScope()
 val listState = rememberLazyListState()
 val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
  uri?.let {
   try { context.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
   photoUri = it.toString(); prefs.edit().putString("photo_uri", photoUri).apply()
  }
 }
 val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
  if (granted) onListen() else {
   micOn = false; voiceMode = false; avatarActivity = "idle"
   micAudioState = "error"
   MainActivity.audioState = "error"
   Toast.makeText(context, "Microphone permission is required", Toast.LENGTH_SHORT).show()
  }
 }
 LaunchedEffect(chat) {
  val saved = JSONArray()
  chat.takeLast(300).forEach { (speaker, message) ->
   saved.put(JSONObject().put("speaker", speaker).put("message", message))
  }
  prefs.edit().putString("chat_history", saved.toString()).apply()
 }
 LaunchedEffect(chat.size) {
  if (chat.isNotEmpty()) listState.animateScrollToItem(chat.lastIndex)
 }
 fun sendMessage(raw: String) {
  val message = raw.trim()
  if (message.isEmpty() || busy) return
  input = ""
  chat = chat + (name to message)
  busy = true
  avatarActivity = "thinking"
  scope.launch {
   val history = chat.takeLast(12)
   val answer = askCohere(apiKey, personality, language, history, videoMode || voiceMode)
   chat = chat + ("Ara" to answer)
   if ((videoMode || voiceMode) && speakerOn) onSpeak(answer)

   busy = false
   // Run image rendering independently; it must not lock the chat or live microphone loop.
   val wantsImage = imageGenerationEnabled || Regex("(generate|create|draw|make|banao|बनाओ|बना दो|तस्वीर|चित्र)\\s*(an?\\s+)?(image|picture|photo|illustration|tasveer|chitra|तस्वीर|चित्र)?|(?:image|picture|photo|tasveer|तस्वीर|चित्र)\\s*(banao|बनाओ|बना दो)", RegexOption.IGNORE_CASE).containsMatchIn(message)
   if (wantsImage) {
    val transcript = (history + ("Ara" to answer)).takeLast(10).joinToString("\\n") { it.first + ": " + it.second }
    imageGenerationCount++
    scope.launch {
     try {
      val hiddenPrompt = createImagePrompt(apiKey, imageInstruction, transcript)
      val imagePath = hiddenPrompt?.let { generatePollinationsImage(it, context.cacheDir) }
      if (imagePath != null) {
       chat = chat + ("Ara" to "IMAGE_FILE:" + imagePath)
      } else {
       val error = if (apiKey.isBlank()) "Image ke liye Settings mein Cohere API key add karo." else "Image generate nahi ho payi. Internet check karke dobara try karo."
       chat = chat + ("Ara" to error)
      }
     } finally {
      imageGenerationCount = (imageGenerationCount - 1).coerceAtLeast(0)
     }
    }
   }
   // Do not estimate speech duration here. TTS onDone returns audioState
   // to idle; the live-session loop then resumes listening automatically.
  }
 }

 LaunchedEffect(Unit) {
  while (true) {
   micAudioState = MainActivity.audioState
   val voiceError = MainActivity.pendingVoiceError
   if (!voiceError.isNullOrBlank()) {
    MainActivity.pendingVoiceError = null
    micOn = false
    voiceMode = false; videoMode = false
    avatarActivity = "idle"
    micAudioState = "error"
    Toast.makeText(context, voiceError, Toast.LENGTH_LONG).show()
   } else if (MainActivity.audioState == "error" && micOn && (videoMode || voiceMode)) {
    // Brief visual error pulse, then silently resume listening.
    delay(700)
    if (MainActivity.audioState == "error") MainActivity.audioState = "idle"
   }
   val words = MainActivity.pendingVoiceText
   if (!words.isNullOrBlank()) {
    MainActivity.pendingVoiceText = null
    // Keep the live microphone session enabled. Listening resumes after Ara finishes speaking.
    sendMessage(words)
   }
   // ChatGPT-style turn-taking: listen continuously, pause during thinking/TTS, then listen again.
   // Keep the live-call switch enabled for the whole conversation. Android's
   // SpeechRecognizer is turn-based, so reopen it after each completed turn;
   // this is automatic and never asks the user to tap the mic again.
   if ((videoMode || voiceMode) && micOn && !busy &&
       (MainActivity.audioState == "idle" || MainActivity.audioState == "output" || MainActivity.audioState == "duplex") &&
       MainActivity.pendingVoiceText.isNullOrBlank() && MainActivity.pendingVoiceError.isNullOrBlank()) {
    avatarActivity = if (conversationActivity != "idle") conversationActivity else if (conversationPosture == "sitting") "sitting" else if (conversationPosture == "lying") "lying_down" else "listening"
    onListen()
   }
   delay(250)
  }
 }
 val appColorScheme = if (darkTheme) {
  darkColorScheme(
   primary = Color(0xFFD0BCFF), onPrimary = Color(0xFF381E72),
   background = pageBg, onBackground = primaryText,
   surface = panelBg, onSurface = primaryText,
   surfaceVariant = Color(0xFF283142), onSurfaceVariant = secondaryText,
   secondary = Color(0xFFB9C7E8), onSecondary = Color(0xFF202A40),
   tertiary = Color(0xFF8CC9D8), onTertiary = Color(0xFF10232A),
   error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
   outline = Color(0xFF596273), outlineVariant = Color(0xFF394354),
   inverseSurface = Color(0xFFE2E2EA), inverseOnSurface = Color(0xFF292A32), inversePrimary = Color(0xFF6750A4)
  )
 } else {
  lightColorScheme(
   primary = Color(0xFF6750A4), onPrimary = Color.White,
   background = pageBg, onBackground = primaryText,
   surface = panelBg, onSurface = primaryText,
   surfaceVariant = Color(0xFFECE8F4), onSurfaceVariant = secondaryText,
   secondary = Color(0xFF625B71), onSecondary = Color.White,
   tertiary = Color(0xFF356875), onTertiary = Color.White,
   error = Color(0xFFBA1A1A), onError = Color.White,
   outline = Color(0xFF77717F), outlineVariant = Color(0xFFD0C9D8),
   inverseSurface = Color(0xFF303036), inverseOnSurface = Color(0xFFF2F0F7), inversePrimary = Color(0xFFD0BCFF)
  )
 }
 MaterialTheme(colorScheme = appColorScheme) {
  val hostActivity = context as? Activity
  SideEffect {
   hostActivity?.window?.statusBarColor = if (darkTheme) android.graphics.Color.rgb(16, 19, 27) else android.graphics.Color.rgb(245, 245, 247)
   hostActivity?.window?.navigationBarColor = if (darkTheme) android.graphics.Color.rgb(16, 19, 27) else android.graphics.Color.rgb(245, 245, 247)
   @Suppress("DEPRECATION")
   hostActivity?.window?.decorView?.systemUiVisibility = if (darkTheme) 0 else android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
  }
  Box(Modifier.fillMaxSize().background(pageBg).imePadding()) {
   if (videoMode) {
    VideoAvatarScene(Modifier.fillMaxSize(), speaking = micAudioState == "output" || micAudioState == "duplex")
    Column(Modifier.fillMaxSize().padding(vertical = 12.dp)) {
     Row(Modifier.fillMaxWidth().background(panelBg.copy(alpha = .94f)).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
      IconButton(onClick = { onStop(); MainActivity.pendingVoiceText = null; MainActivity.pendingVoiceError = null; MainActivity.audioState = "idle"; micAudioState = "idle"; videoMode = false; voiceMode = false; micOn = false; avatarActivity = "idle" }) {
       Icon(Icons.Default.ArrowBack, "Back to chat", tint = MaterialTheme.colorScheme.onSurface)
      }
      Row(
       Modifier.weight(1f).pointerInput(Unit) { detectTapGestures(onTap = { showProfile = true }) },
       verticalAlignment = Alignment.CenterVertically
      ) {
       Box(Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        if (photoUri != null) {
         AndroidView(factory = { ctx -> android.widget.ImageView(ctx).apply {
          scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
          setImageURI(Uri.parse(photoUri))
         } }, update = { it.setImageURI(Uri.parse(photoUri)) }, modifier = Modifier.fillMaxSize())
        } else {
         Icon(Icons.Default.Person, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(25.dp))
        }
       }
       Spacer(Modifier.width(10.dp))
       Column {
        Text(name.ifBlank { "You" }, color = primaryText, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Text(if (busy) "Thinking…" else if (imageGenerating) "Generating image…" else if (micAudioState == "duplex") "Listening & speaking…" else if (micAudioState == "output") "Speaking…" else if (micOn) "Listening…" else "Video mode", color = secondaryText, fontSize = 11.sp)
       }
      }
      IconButton(onClick = { showSettings = true }) { Icon(Icons.Default.Settings, "Configuration", tint = primaryText) }
     }
     Spacer(Modifier.weight(1f))
     Spacer(Modifier.height(10.dp))
     Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
      ControlButton(if (micOn) Icons.Default.MicOff else Icons.Default.Mic, "Mic", micOn, audioState = micAudioState) {
       micOn = !micOn
       if (micOn) { avatarActivity = if (conversationActivity != "idle") conversationActivity else "listening"; permission.launch(Manifest.permission.RECORD_AUDIO) }
       else { avatarActivity = "idle"; onStop() }
      }
      ControlButton(if (speakerOn) Icons.Default.VolumeUp else Icons.Default.VolumeOff, "Speaker", speakerOn) {
       speakerOn = !speakerOn
       if (!speakerOn) { onMuteOutput(); avatarActivity = if (micOn) "listening" else "idle" }
      }
      ControlButton(Icons.Default.CallEnd, "End call", false, true) {
       onStop(); MainActivity.pendingVoiceText = null; MainActivity.pendingVoiceError = null; MainActivity.audioState = "idle"; micAudioState = "idle"; micOn = false; voiceMode = false; avatarActivity = "idle"; conversationActivity = "idle"; videoMode = false
      }
     }
    }
   } else {
    Column(Modifier.fillMaxSize().padding(vertical = 12.dp)) {
     Row(Modifier.fillMaxWidth().background(panelBg).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
      Row(Modifier.weight(1f).pointerInput(Unit) { detectTapGestures(onTap = { showProfile = true }) }, verticalAlignment = Alignment.CenterVertically) {
       Box(Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        if (photoUri != null) {
         AndroidView(factory = { ctx -> android.widget.ImageView(ctx).apply {
          scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
          setImageURI(Uri.parse(photoUri))
         } }, update = { it.setImageURI(Uri.parse(photoUri)) }, modifier = Modifier.fillMaxSize())
        } else {
         Icon(Icons.Default.Person, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(25.dp))
        }
       }
       Spacer(Modifier.width(10.dp))
       Column {
        Text(name.ifBlank { "You" }, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text(if (voiceMode) { if (busy) "Voice mode • Thinking…" else if (imageGenerating) "Voice mode • Generating image…" else if (micAudioState == "duplex") "Voice mode • Listening & speaking…" else if (micAudioState == "output") "Voice mode • Speaking…" else "Voice mode • Listening…" } else if (imageGenerating) "Chat mode • Generating image…" else "Chat mode", color = secondaryText, fontSize = 11.sp)
       }
      }
      IconButton(onClick = {
       // Enter Video Mode as a live call: enable the mic and request/start listening immediately.
       MainActivity.pendingVoiceText = null
       MainActivity.pendingVoiceError = null
       MainActivity.audioState = "idle"
       videoMode = true
       micOn = true
       avatarActivity = "listening"
       permission.launch(Manifest.permission.RECORD_AUDIO)
      }) {
       Icon(Icons.Default.Videocam, "Video mode", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
      }
      IconButton(onClick = { showSettings = true }) {
       Icon(Icons.Default.Settings, "Configuration", tint = primaryText)
      }
     }
     Spacer(Modifier.height(12.dp))
     LazyColumn(
      modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
      state = listState,
      verticalArrangement = Arrangement.spacedBy(10.dp),
      contentPadding = PaddingValues(vertical = 8.dp)
     ) {
      items(chat) { message ->
       val fromAra = message.first == "Ara"
       Row(Modifier.fillMaxWidth(), horizontalArrangement = if (fromAra) Arrangement.Start else Arrangement.End) {
        Column(Modifier.widthIn(max = 300.dp).clip(
         RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = if (fromAra) 5.dp else 18.dp, bottomEnd = if (fromAra) 18.dp else 5.dp)
        ).background(if (fromAra) panelBg else if (darkTheme) Color(0xFF6750A4).copy(alpha = .30f) else Color(0xFF6750A4).copy(alpha = .16f)).padding(horizontal = 14.dp, vertical = 11.dp)) {
         Text(if (fromAra) "ARA" else name.uppercase(), color = if (fromAra) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, fontSize = 10.sp, fontWeight = FontWeight.Bold)
         Spacer(Modifier.height(4.dp))
         if (fromAra && message.second.startsWith("IMAGE_FILE:")) {
          GeneratedImage(message.second.removePrefix("IMAGE_FILE:"))
         } else {
          Text(message.second, color = primaryText, fontSize = 15.sp)
         }
        }
       }
      }
      if (busy) item {
       Text("Ara is typing…", color = secondaryText, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
      }
     }
     Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(20.dp)).background(panelBg).padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
      AudioMicButton(micAudioState, voiceMode) {
        if (voiceMode && micOn) {
         voiceMode = false; micOn = false; onStop(); avatarActivity = "idle"
        } else {
         MainActivity.pendingVoiceText = null
         MainActivity.pendingVoiceError = null
         MainActivity.audioState = "idle"
         voiceMode = true; micOn = true; avatarActivity = "listening"
         permission.launch(Manifest.permission.RECORD_AUDIO)
        }
       }
      BasicTextField(
       value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f).padding(vertical = 12.dp),
       textStyle = TextStyle(color = primaryText, fontSize = 15.sp),
       cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
       decorationBox = { inner -> Box { if (input.isEmpty()) Text("Message Ara…", color = secondaryText); inner() } }
      )
      IconButton(enabled = !busy, onClick = { sendMessage(input) }) {
       Icon(Icons.Default.Send, "Send", tint = MaterialTheme.colorScheme.primary)
      }
     }
     Spacer(Modifier.height(4.dp))
    }
   }
   if (showSettings) SettingsDialog(apiKey, { apiKey = it; prefs.edit().putString("cohere_key", it).apply() },
    personality, { personality = it; prefs.edit().putString("personality", it).apply() },
    language, { language = it; prefs.edit().putString("language", it).apply() },
    darkTheme, { darkTheme = it; prefs.edit().putBoolean("dark_theme", it).apply() },
    imageGenerationEnabled, { imageGenerationEnabled = it; prefs.edit().putBoolean("image_generation", it).apply() },
    imageInstruction, { imageInstruction = it; prefs.edit().putString("image_instruction", it).apply() },
    { chat = listOf("Ara" to "New chat started. Batao, kya baat karein?"); onStop(); avatarActivity = "idle" },
    { showSettings = false })
   if (showProfile) AlertDialog(onDismissRequest = { showProfile = false }, containerColor = panelBg, titleContentColor = primaryText, textContentColor = primaryText, title = { Text("Edit profile", color = primaryText) },
    text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
     OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Your name") })
     TextButton(onClick = { imagePicker.launch(arrayOf("image/*")) }) { Text(if (photoUri == null) "Choose profile photo" else "Change profile photo") }
    } },
    confirmButton = { TextButton(onClick = { prefs.edit().putString("display_name", name).apply(); showProfile = false }) { Text("Save") } },
    dismissButton = { TextButton(onClick = { showProfile = false }) { Text("Cancel") } })
  }
 }
}

@Composable
private fun GeneratedImage(path: String) {
 AndroidView(
  modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 420.dp).clip(RoundedCornerShape(14.dp)),
  factory = { ctx ->
   android.widget.ImageView(ctx).apply {
    scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
    setImageBitmap(android.graphics.BitmapFactory.decodeFile(path))
   }
  },
  update = { view ->
   if (view.tag != path) {
    view.tag = path
    view.setImageBitmap(android.graphics.BitmapFactory.decodeFile(path))
   }
  }
 )
}

private suspend fun createImagePrompt(apiKey: String, customInstruction: String, conversation: String): String? = withContext(Dispatchers.IO) {
 if (apiKey.isBlank()) return@withContext null
 try {
  val connection = URL("https://api.cohere.com/v2/chat").openConnection() as HttpURLConnection
  connection.requestMethod = "POST"
  connection.connectTimeout = 20000
  connection.readTimeout = 30000
  connection.doOutput = true
  connection.setRequestProperty("Authorization", "Bearer " + apiKey)
  connection.setRequestProperty("Content-Type", "application/json")
  val custom = customInstruction.ifBlank { "Follow the image request and conversation naturally; choose a fitting high-quality visual style." }
  val system = "You are an expert visual prompt writer. Use the custom image instructions and recent conversation to infer exactly what image is wanted. Return ONE concise, vivid, visually rich image-generation prompt of about 35-65 words. Describe the main subject, action, setting, composition, lighting, mood, color palette and visual style where relevant. Preserve important details from the conversation and resolve ambiguity sensibly. Do not mention chat, instructions, prompts or AI. No explanations, headings, quotes, or text in the image unless explicitly requested. Custom image instructions: " + custom
  val messages = JSONArray()
   .put(JSONObject().put("role", "system").put("content", system))
   .put(JSONObject().put("role", "user").put("content", conversation.takeLast(6000)))
  val body = JSONObject().put("model", "command-a-03-2025").put("messages", messages)
  connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
  val responseCode = connection.responseCode
  val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
  val json = JSONObject(stream.bufferedReader().use { it.readText() })
  connection.disconnect()
  if (responseCode !in 200..299) return@withContext null
  json.optJSONObject("message")?.optJSONArray("content")?.optJSONObject(0)?.optString("text")
   ?.trim()?.trim('"', '\'', '“', '”')?.takeIf { it.isNotBlank() }?.take(1200)
 } catch (_: Exception) { null }
}

private suspend fun generatePollinationsImage(prompt: String, cacheDir: java.io.File): String? = withContext(Dispatchers.IO) {
 try {
  // Pollinations Classic free route: no API key or account required (rate-limited).
  val url = URL("https://image.pollinations.ai/prompt/" + Uri.encode(prompt) + "?width=1024&height=1024&nologo=true")
  val connection = url.openConnection() as HttpURLConnection
  connection.connectTimeout = 30000
  connection.readTimeout = 120000
  connection.setRequestProperty("Accept", "image/*")
  connection.setRequestProperty("User-Agent", "RacterAI/1.0")
  val responseCode = connection.responseCode
  if (responseCode !in 200..299 || !connection.contentType.orEmpty().startsWith("image/")) {
   connection.disconnect()
   return@withContext null
  }
  val bytes = connection.inputStream.use { it.readBytes() }
  connection.disconnect()
  if (bytes.isEmpty()) return@withContext null
  val file = java.io.File(cacheDir, "ara_image_" + System.currentTimeMillis() + ".jpg")
  file.writeBytes(bytes)
  file.absolutePath
 } catch (_: Exception) { null }
}

@Composable
private fun AudioMicButton(audioState: String, voiceMode: Boolean, onClick: () -> Unit) {
 val transition = rememberInfiniteTransition(label = "micInputPulse")
 val pulse by transition.animateFloat(0.35f, 1f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "micInputAlpha")
 val active = voiceMode || audioState != "idle"
 val outline = when (audioState) {
  "input", "duplex" -> Color(0xFF22C55E)
  "output" -> Color(0xFF3B82F6)
  "error" -> Color(0xFFEF4444)
  else -> if (voiceMode) Color(0xFF22C55E) else Color.Transparent
 }
 IconButton(onClick = onClick, modifier = Modifier.size(42.dp).clip(CircleShape)
  .background(MaterialTheme.colorScheme.surface.copy(alpha = .90f))
  .border(if (active) 2.5.dp else 0.dp, outline.copy(alpha = if (active) pulse else 0f), CircleShape)) {
  Icon(Icons.Default.Mic, "Voice input", tint = if (active) outline else MaterialTheme.colorScheme.primary)
 }
}

@Composable
private fun ControlButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean, danger: Boolean = false, audioState: String = "idle", onClick: () -> Unit) {
 val transition = rememberInfiniteTransition(label = "audioStatePulse")
 val pulse by transition.animateFloat(0.35f, 1f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "audioOutlineAlpha")
 val audioActive = label == "Mic" && audioState != "idle"
 val audioOutline = when (audioState) {
  "input", "duplex" -> Color(0xFF22C55E)
  "output" -> Color(0xFF3B82F6)
  "error" -> Color(0xFFEF4444)
  else -> Color.Transparent
 }
 Column(horizontalAlignment = Alignment.CenterHorizontally) {
  IconButton(onClick = onClick, modifier = Modifier.size(58.dp).clip(CircleShape)
   .background(if (danger) MaterialTheme.colorScheme.errorContainer.copy(alpha = .92f) else MaterialTheme.colorScheme.surface.copy(alpha = .90f))
   .border(if (audioActive) 2.5.dp else 0.dp, audioOutline.copy(alpha = if (audioActive) pulse else 0f), CircleShape)) {
   Icon(icon, label, tint = if (danger) MaterialTheme.colorScheme.onErrorContainer else if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(25.dp))
  }
  Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
 }
}

@Composable
private fun SettingsDialog(apiKey: String, onKey: (String) -> Unit, personality: String, onPersonality: (String) -> Unit,
 language: String, onLanguage: (String) -> Unit, darkTheme: Boolean, onTheme: (Boolean) -> Unit,
 imageEnabled: Boolean, onImageEnabled: (Boolean) -> Unit, imageInstruction: String, onImageInstruction: (String) -> Unit,
 onNewChat: () -> Unit, onDismiss: () -> Unit) {
 var key by remember(apiKey) { mutableStateOf(apiKey) }
 var persona by remember(personality) { mutableStateOf(personality) }
 var imagePromptInstruction by remember(imageInstruction) { mutableStateOf(imageInstruction) }
 AlertDialog(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface, titleContentColor = MaterialTheme.colorScheme.onSurface, textContentColor = MaterialTheme.colorScheme.onSurface, title = { Text("Ara configuration", color = MaterialTheme.colorScheme.onSurface) },
  text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
   OutlinedTextField(value = key, onValueChange = { key = it }, label = { Text("Cohere API key") }, singleLine = true)
   OutlinedTextField(value = persona, onValueChange = { persona = it }, label = { Text("Custom AI personality") }, minLines = 3)
   Text("Theme", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
   Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    FilterChip(selected = darkTheme, onClick = { onTheme(true) }, label = { Text("Dark") })
    FilterChip(selected = !darkTheme, onClick = { onTheme(false) }, label = { Text("Light") })
   }
   Divider()
   Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
    Column(Modifier.weight(1f)) {
     Text("Image generation", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
     Text("Generate images from chat context", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Switch(checked = imageEnabled, onCheckedChange = onImageEnabled)
   }
   OutlinedTextField(value = imagePromptInstruction, onValueChange = { imagePromptInstruction = it }, label = { Text("Custom image instruction") }, minLines = 2)
   Divider()
   Text("AI language", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
   Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    listOf("Hindi", "Hinglish", "English").forEach { choice -> FilterChip(selected = language == choice, onClick = { onLanguage(choice) }, label = { Text(choice) }) }
   }
   TextButton(onClick = onNewChat) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("New chat") }
  } },
  confirmButton = { TextButton(onClick = { onKey(key); onPersonality(persona); onImageInstruction(imagePromptInstruction); onDismiss() }) { Text("Save") } },
  dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } })
}

private suspend fun askCohere(apiKey: String, personality: String, language: String, history: List<Pair<String, String>>, videoMode: Boolean): String = withContext(Dispatchers.IO) {
 if (apiKey.isBlank()) return@withContext "Settings mein Cohere API key add karo, phir live chat shuru karenge."
 try {
  val connection = URL("https://api.cohere.com/v2/chat").openConnection() as HttpURLConnection
  connection.requestMethod = "POST"; connection.connectTimeout = 20000; connection.readTimeout = 30000; connection.doOutput = true
  connection.setRequestProperty("Authorization", "Bearer " + apiKey)
  connection.setRequestProperty("Content-Type", "application/json")
  val messages = JSONArray()
   .put(JSONObject().put("role", "system").put("content", personality + " Respond in " + language + "." + if (videoMode) " In live voice or video conversation, answer only the user’s latest message. Give only the actual response; do not add unnecessary greetings, filler, meta commentary, stage directions, action descriptions, speaker labels, sound effects, scripted dialogue, or extra closing lines. Do not invent any dialogue beyond the answer. Keep it natural and concise." else ""))
  history.filterNot { it.second.startsWith("IMAGE_FILE:") }.forEach { (speaker, text) ->
   messages.put(JSONObject().put("role", if (speaker == "Ara") "assistant" else "user").put("content", text))
  }
  val body = JSONObject().put("model", "command-a-03-2025").put("messages", messages)
  connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
  val statusCode = connection.responseCode
  val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
  val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
  connection.disconnect()
  val json = runCatching { JSONObject(response) }.getOrNull()
  if (statusCode !in 200..299) {
   val errorValue = json?.opt("message")
   val detail = when (errorValue) {
    is String -> errorValue
    is JSONObject -> errorValue.optString("message", errorValue.toString())
    else -> json?.optString("error", "").orEmpty().ifBlank { response.ifBlank { "Request failed" } }
   }
   "Cohere error (HTTP $statusCode): $detail"
  } else {
   val message = json?.optJSONObject("message")
   val content = message?.optJSONArray("content")
   val answer = content?.optJSONObject(0)?.optString("text").orEmpty()
   answer.ifBlank { "Cohere response format unexpected. Please try again." }
  }
 } catch (e: Exception) { "Connection error: " + (e.localizedMessage ?: "Please try again.") }
}