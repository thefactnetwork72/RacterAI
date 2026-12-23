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
import androidx.compose.ui.graphics.asComposePath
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
import com.google.android.filament.Camera
import com.google.android.filament.Filament
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import com.google.android.filament.View
import com.google.android.filament.utils.ModelViewer
import com.google.android.filament.utils.Utils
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
  init {
   // Filament and its utility materials must be initialized before ModelViewer creates an Engine.
   Filament.init()
   Utils.init()
  }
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
   micOn = false; voiceMode = false; videoMode = false; avatarActivity = "idle"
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
   val behavior = deriveConversationBehavior(message, answer)
   // The user's actual request is the source of truth for physical actions.
   // Do not trigger an unrelated animation just because Ara mentions an activity
   // while explaining something in her generated reply.
   val homeActivities = listOf("cooking", "making_tea", "serving", "washing_dishes", "cleaning", "laundry", "gardening", "reading", "relaxing", "setting_table")
   when (behavior.activity) {
    "sitting", "relaxing", "reading" -> conversationPosture = "sitting"
    "getting_up", "standing" -> conversationPosture = "standing"
    "lying_down", "sleeping" -> conversationPosture = "lying"
   }
   // Only user/chatbot-context actions; no unrelated random activity.
   val spontaneousActivity: String? = null
   val selectedActivity = when {
    behavior.activity in homeActivities -> behavior.activity
    behavior.activity in setOf("sitting", "getting_up", "lying_down", "sleeping", "reading", "relaxing") -> behavior.activity
    behavior.activity == "idle" && spontaneousActivity != null -> spontaneousActivity
    else -> behavior.activity.takeIf { it != "idle" } ?: when (conversationPosture) { "sitting" -> "sitting"; "lying" -> "lying_down"; else -> "idle" }
   }
   if (selectedActivity in homeActivities) lastSpontaneousActivity = selectedActivity
   // Keep every selected action (including playful/teasing gestures) alive after TTS.
   // Previously only homeActivities and a small posture set survived; all other
   // actions were silently converted to idle as soon as speech ended.
   conversationActivity = if (selectedActivity != "idle") selectedActivity else when (conversationPosture) {
    "sitting" -> "sitting"
    "lying" -> "lying_down"
    else -> "idle"
   }
   val activeActivity = selectedActivity
   if ((videoMode || voiceMode) && speakerOn) {
    avatarActivity = "speaking_" + activeActivity
    onSpeak(answer)
    // Keep the conversational expression selected from both sides of the exchange.
    MainActivity.currentExpression = behavior.expression
   } else {
    avatarActivity = "idle"
    MainActivity.currentExpression = behavior.expression
   }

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
  // Run spontaneous actions during listening and AI speech. Previously the
  // output state reset the timer every frame, leaving Ara standing while talking.
  var nextSpontaneousAtNanos = System.nanoTime() + 1_500_000_000L
  var spontaneousUntilNanos = 0L
  // During microphone input, keep Ara lively with only the requested
  // listening-time trio. Never interrupt TTS output or a user-requested action.
  val liveActivities = listOf("teasing", "playful", "winking")
  while (true) {
   val nowNanos = System.nanoTime()
   val liveCallActive = (videoMode || voiceMode) && micOn && !busy
   val isActuallyListening = MainActivity.audioState == "input" || MainActivity.audioState == "idle"
   val neutralConversationState = conversationActivity in setOf("idle", "speaking", "listening")
   if (liveCallActive && isActuallyListening &&
       (neutralConversationState || spontaneousUntilNanos != 0L)) {
    if (spontaneousUntilNanos == 0L && nowNanos >= nextSpontaneousAtNanos) {
     val nextAction = liveActivities.filter { it != lastSpontaneousActivity }.randomOrNull() ?: "teasing"
     conversationActivity = nextAction
     avatarActivity = nextAction
     lastSpontaneousActivity = nextAction
     spontaneousUntilNanos = nowNanos + (5L + kotlin.random.Random.nextLong(0L, 3L)) * 1_000_000_000L
    } else if (spontaneousUntilNanos != 0L && nowNanos >= spontaneousUntilNanos) {
     conversationActivity = when (conversationPosture) {
      "sitting" -> "sitting"
      "lying" -> "lying_down"
      else -> "idle"
     }
     avatarActivity = when (conversationPosture) {
      "sitting" -> "sitting"
      "lying" -> "lying_down"
      else -> "listening"
     }
     spontaneousUntilNanos = 0L
     nextSpontaneousAtNanos = nowNanos + (2L + kotlin.random.Random.nextLong(0L, 3L)) * 1_000_000_000L
    }
   } else if (!liveCallActive || !isActuallyListening) {
    // Pause spontaneous body actions during thinking and AI speech.
    if (spontaneousUntilNanos != 0L) {
     spontaneousUntilNanos = 0L
     conversationActivity = "idle"
     avatarActivity = if (liveCallActive) "speaking" else "idle"
    }
    nextSpontaneousAtNanos = nowNanos + 1_500_000_000L
   }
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
    FilamentAvatar(Modifier.fillMaxSize(), avatarActivity)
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

private data class FilamentRenderHandle(
 val viewer: ModelViewer,
 val frameCallback: android.view.Choreographer.FrameCallback
)

private data class HomeAvatarMotion(val rootInstance: Int, val baseTransform: FloatArray)

private data class HomePropMotion(val name: String, val entity: Int, val baseParent: Int, val baseTransform: FloatArray, val activity: String, var attached: Boolean = false)

private fun readAssetDirect(context: Context, assetName: String): ByteBuffer {
 context.assets.open(assetName).use { input ->
  val expectedBytes = input.available()
  require(expectedBytes >= 12) { "Asset is missing or too small: $assetName" }
  val buffer = ByteBuffer.allocateDirect(expectedBytes)
  val chunk = ByteArray(1024 * 1024)
  while (true) {
   val count = input.read(chunk)
   if (count < 0) break
   if (count == 0) continue
   require(buffer.remaining() >= count) { "Asset size changed while reading: $assetName" }
   buffer.put(chunk, 0, count)
  }
  buffer.flip()
  require(buffer.remaining() == expectedBytes) { "Asset is incomplete: $assetName" }
  return buffer
 }
}

private fun homeActivityOffset(activity: String): FloatArray {
 // Offsets are relative to Ara's original spawn point at the apartment's centre.
 // The apartment is a 12.32 m × 12.13 m walkable layout; keep paths inside its bounds.
 return when (activity.lowercase(Locale.ROOT).substringAfter("speaking_", activity.lowercase(Locale.ROOT))) {
  "cooking" -> floatArrayOf(-1.55f, 0f, -1.25f)
  "making_tea" -> floatArrayOf(-1.35f, 0f, -1.05f)
  "washing_dishes" -> floatArrayOf(-1.8f, 0f, -0.55f)
  "serving" -> floatArrayOf(0.85f, 0f, -1.15f)
  "setting_table" -> floatArrayOf(0.75f, 0f, -1.0f)
  "cleaning" -> floatArrayOf(1.25f, 0f, 0.45f)
  "laundry" -> floatArrayOf(-1.15f, 0f, 1.05f)
  "gardening" -> floatArrayOf(-3.0f, 0f, 0.15f)
  "reading" -> floatArrayOf(1.55f, 0f, 0.75f)
  "relaxing" -> floatArrayOf(1.7f, 0f, 0.05f)
  else -> floatArrayOf(0f, 0f, 0f)
 }
}

private fun isHomeActivity(activity: String): Boolean =
 activity.lowercase(Locale.ROOT).substringAfter("speaking_", activity.lowercase(Locale.ROOT)) in setOf(
  "cooking", "making_tea", "serving", "washing_dishes", "cleaning",
  "laundry", "gardening", "reading", "relaxing", "setting_table",
  "teasing", "playful", "winking", "hair_flip", "dancing", "posing"
 )

private data class FacialMorphHandle(
 val instance: Int,
 val weights: FloatArray,
 val smoothedWeights: FloatArray = FloatArray(weights.size),
 var lastFrameNanos: Long = 0L
)

private data class ConversationBehavior(val activity: String, val expression: String)

/**
 * Lightweight offline behavior selection from the user's message and Ara's reply.
 * The animation player still verifies that the GLB actually contains a matching clip.
 */
private fun deriveConversationBehavior(userMessage: String, reply: String): ConversationBehavior {
 val user = userMessage.lowercase(Locale.ROOT)
 val answer = reply.lowercase(Locale.ROOT)
 // Physical actions must be explicitly requested by the user. Scanning the
 // generated reply caused false positives (e.g. an explanation mentioning walking).
 val combined = user
 val sadUser = listOf("sad", "upset", "lonely", "depressed", "dukhi", "udaas", "pareshan", "दुखी", "उदास", "अकेला", "परेशान", "रो रहा", "रो रही").any { user.contains(it) }
 val laughing = listOf("haha", "hahaha", "lol", "😂", "🤣", "joke", "funny", "हँसी", "मजाक", "मज़ाक", "हंस").any { combined.contains(it) }
 val greeting = listOf("hello", "hi ", "hey", "good morning", "good evening", "namaste", "नमस्ते", "सुप्रभात", "कैसी हो", "कैसे हो").any { user.contains(it) }
 val farewell = listOf("goodbye", "bye", "see you", "take care", "शुभ रात्रि", "अलविदा", "फिर मिलेंगे").any { user.contains(it) }
 val gratitude = listOf("thank", "thanks", "धन्यवाद", "शुक्रिया", "आभारी").any { user.contains(it) }
 val celebration = listOf("congrat", "well done", "you did it", "शाबाश", "बधाई", "मुबारक", "🎉", "जीत गया", "सफल").any { combined.contains(it) }
 val surprise = listOf("wow", "really?", "seriously", "unbelievable", "अरे वाह", "सच में", "हैरान", "चौंक").any { combined.contains(it) }
 val explanation = listOf("because", "here is how", "here's how", "step 1", "first,", "iska matlab", "इसका मतलब", "क्योंकि", "ऐसे करें", "for example", "उदाहरण").any { answer.contains(it) }
 val apology = listOf("sorry", "apolog", "my mistake", "माफ़", "माफी", "अफसोस", "दुख").any { answer.contains(it) }
 // First inspect Ara's generated reply. This makes the character act on what
 // the AI is actually saying, even when the user's wording is not an activity command.
 val answerActivity = when {
  listOf("cooking", "cook", "prepare food", "making food", "chopping", "stirring", "खाना बना", "खाना पका", "सब्जी काट", "रसोई").any { combined.contains(it) } -> "cooking"
  listOf("making tea", "make tea", "brewing tea", "pouring tea", "coffee", "chai", "चाय बना", "चाय डाल", "कॉफी").any { combined.contains(it) } -> "making_tea"
  listOf("serving food", "serve the food", "bringing the food", "serving dinner", "परोस", "खाना लगा").any { combined.contains(it) } -> "serving"
  listOf("washing dishes", "doing the dishes", "washing the dishes", "scrubbing dishes", "बर्तन धो", "बर्तन मांज").any { combined.contains(it) } -> "washing_dishes"
  listOf("cleaning the room", "cleaning the house", "sweeping", "mopping", "wiping the", "सफाई कर", "झाड़ू", "पोछा").any { combined.contains(it) } -> "cleaning"
  listOf("doing laundry", "washing clothes", "folding clothes", "hanging clothes", "कपड़े धो", "कपड़े तह", "कपड़े सुख").any { combined.contains(it) } -> "laundry"
  listOf("watering plants", "taking care of plants", "gardening", "planting flowers", "पौधों में पानी", "बागवानी", "पौधे सींच").any { combined.contains(it) } -> "gardening"
  listOf("reading a book", "reading my book", "let me read", "किताब पढ़", "पढ़ने बैठ").any { combined.contains(it) } -> "reading"
  listOf("setting the table", "laying the table", "arranging the table", "टेबल लगा", "टेबल सजा").any { combined.contains(it) } -> "setting_table"
  listOf("relaxing on the sofa", "sitting on the sofa", "taking a rest", "आराम कर", "सोफे पर बैठ").any { combined.contains(it) } -> "relaxing"
  listOf("teasing you", "just teasing", "playful tease", "cheeky", "mischievous", "छेड़ रही", "छेड़ रहा", "छेड़छाड़", "शरारत कर").any { combined.contains(it) } -> "teasing"
  listOf("being playful", "playful mood", "let's play", "lets play", "playing around", "having fun", "मस्ती कर", "मस्ती करने", "शरारती").any { combined.contains(it) } -> "playful"
  listOf("winking", "wink at you", "आंख मार", "आँख मार").any { combined.contains(it) } -> "winking"
  listOf("flipping my hair", "hair flip", "बाल झटक", "बालों को झटक").any { combined.contains(it) } -> "hair_flip"
  listOf("dancing", "dance with", "नाच रही", "नाच रहा", "डांस").any { combined.contains(it) } -> "dancing"
  listOf("posing", "strike a pose", "pose for", "पोज़").any { combined.contains(it) } -> "posing"
  listOf("getting up", "standing up", "rise from", "उठ रही", "उठना", "खड़ी हो").any { combined.contains(it) } -> "getting_up"
  listOf("sitting down", "sit down", "taking a seat", "बैठ रही", "बैठना").any { combined.contains(it) } -> "sitting"
  listOf("lying down", "lie down", "lying on", "लेट रही", "लेटना").any { combined.contains(it) } -> "lying_down"
  listOf("crying", "tears", "sobbing", "रो रही", "रोना", "आंसू").any { combined.contains(it) } -> "crying"
  listOf("laughing", "giggle", "chuckling", "हंस रही", "हँस रही", "हंसना").any { combined.contains(it) } -> "laughing"
  listOf("sleeping", "fall asleep", "taking a nap", "सो रही", "सोना", "नींद").any { combined.contains(it) } -> "sleeping"
  listOf("yawning", "जम्हाई").any { combined.contains(it) } -> "yawning"
  listOf("stretching", "morning stretch", "अंगड़ाई").any { combined.contains(it) } -> "stretching"
  listOf("clapping", "applauding", "तालियां", "ताली").any { combined.contains(it) } -> "clapping"
  listOf("cheering", "hooray").any { combined.contains(it) } -> "cheering"
  listOf("shrugging", "कंधे उचक").any { combined.contains(it) } -> "shrugging"
  listOf("kneeling", "घुटनों पर").any { combined.contains(it) } -> "kneeling"
  listOf("running", "jogging", "दौड़").any { combined.contains(it) } -> "running"
  listOf("jumping", "hop", "कूद").any { combined.contains(it) } -> "jumping"
  listOf("phone call", "calling you", "talking on the phone", "फोन पर बात").any { combined.contains(it) } -> "phone_call"
  listOf("texting", "sending a message", "typing on my phone", "मैसेज टाइप").any { combined.contains(it) } -> "texting"
  listOf("taking a picture", "taking a photo", "photographing", "फोटो खींच").any { combined.contains(it) } -> "taking_picture"
  listOf("sweeping", "sweep the floor", "झाड़ू लगा").any { combined.contains(it) } -> "sweeping"
  listOf("looking around", "look around", "चारों ओर देख").any { combined.contains(it) } -> "looking_around"
  listOf("leaning on the wall", "lean against the wall", "दीवार से टिक").any { combined.contains(it) } -> "leaning_wall"
  listOf("bowing", "take a bow", "झुककर अभिवादन").any { combined.contains(it) } -> "bowing"
  listOf("thumbs up", "अंगूठा दिखा").any { combined.contains(it) } -> "thumbs_up"
  listOf("pointing", "point at", "इशारा कर").any { combined.contains(it) } -> "pointing"
  listOf("crouching", "crouch down", "झुककर बैठ").any { combined.contains(it) } -> "crouching"
  listOf("swimming", "swim forward", "तैर").any { combined.contains(it) } -> "swimming"
  listOf("push-ups", "push ups", "पुशअप").any { combined.contains(it) } -> "pushups"
  listOf("doing squats", "squat exercise", "स्क्वाट").any { combined.contains(it) } -> "squatting"
  listOf("climbing a ladder", "climb the ladder", "सीढ़ी चढ़").any { combined.contains(it) } -> "climbing"
  listOf("falling down", "fall to the ground", "गिर").any { combined.contains(it) } -> "falling"
  else -> null
 }
 // Explicit domestic requests remain the next priority when Ara's reply has no action cue.
 val homelyActivity = when {
  listOf("stop that activity", "stop doing that", "stop cooking", "stop cleaning", "stop it", "come back", "bas karo", "ruk jao", "रुक जाओ", "बस करो", "अभी बंद करो", "काम बंद करो").any { user.contains(it) } -> "idle"
  answerActivity != null -> answerActivity
  listOf("tease me", "tease me a little", "playfully tease", "be cheeky", "be mischievous", "flirt with me", "make me blush", "wink at me", "chhedo", "chhed chhad", "shararat karo", "thoda tang karo", "nakhre dikhao", "मुझे छेड़ो", "थोड़ा छेड़ो", "शरारत करो", "मस्ती करो", "आंख मारो", "आँख मारो", "नखरे दिखाओ").any { user.contains(it) } -> "teasing"
  listOf("be playful", "act playful", "let's play", "lets play", "play around", "dance for me", "dance with me", "pose for me", "मस्ती करो", "खेलो मेरे साथ", "नाचो", "डांस करो", "पोज़ दो").any { user.contains(it) } -> "playful"
  listOf("cooking", "cook ", "cook for", "let's cook", "lets cook", "make dinner", "make breakfast", "make lunch", "help me cook", "prepare food", "making food", "khana banana", "khana banao", "khana bana do", "खाना बनाना", "खाना बना", "खाना पकाओ", "रसोई", "सब्जी काट").any { user.contains(it) } -> "cooking"
  listOf("make tea", "make me tea", "make us tea", "prepare tea", "making tea", "tea please", "chai banana", "chai banao", "chai bana do", "tea banana", "coffee banana", "coffee banao", "चाय बनाना", "चाय बना", "चाय बना दो", "चाय पिला", "कॉफी बनाना", "कॉफी बना दो").any { user.contains(it) } -> "making_tea"
  listOf("serve food", "serving food", "serve dinner", "serve breakfast", "bring the food", "bring dinner", "food serve", "khana paroso", "khana laga do", "khana le aao", "खाना परोस", "खाना परोसना", "खाना लगा दो", "खाना ले आओ").any { user.contains(it) } -> "serving"
  listOf("washing dishes", "wash dishes", "do the dishes", "doing dishes", "clean the dishes", "bartan dhona", "bartan dho", "बर्तन धो", "बर्तन साफ", "बर्तन मांज").any { user.contains(it) } -> "washing_dishes"
  listOf("cleaning", "clean the room", "clean the house", "tidy up", "sweeping", "mopping", "sweep the floor", "jhaadu", "jhaadu lagao", "pocha", "pocha lagao", "सफाई", "साफ सफाई", "झाड़ू", "पोछा", "कमरा साफ", "घर साफ").any { user.contains(it) } -> "cleaning"
  listOf("laundry", "wash clothes", "washing clothes", "fold clothes", "fold the clothes", "hang clothes", "kapde dhona", "kapde dho", "kapde tah", "कपड़े धो", "कपड़े तह", "कपड़े सुख", "कपड़े समेट").any { user.contains(it) } -> "laundry"
  listOf("watering plants", "water the plants", "water plants", "gardening", "plant care", "take care of plants", "paudhe", "paudhon ko pani", "पौधों में पानी", "पौधों को पानी", "बागवानी", "पौधे सींच", "पौधों की देखभाल").any { user.contains(it) } -> "gardening"
  listOf("reading a book", "read a book", "read something", "pick up a book", "let's read", "lets read", "padh rahi", "kitab padho", "किताब पढ़", "कुछ पढ़ो", "पढ़ने बैठ").any { user.contains(it) } -> "reading"
  listOf("relaxing", "sit with me", "come sit", "sit on the sofa", "sitting on sofa", "resting at home", "take a rest", "आराम कर", "आराम करो", "सोफे पर बैठ", "मेरे पास बैठ").any { user.contains(it) } -> "relaxing"
  listOf("setting the table", "set the table", "lay the table", "prepare the dining table", "table set karo", "टेबल सजाना", "टेबल लगा", "डाइनिंग टेबल").any { user.contains(it) } -> "setting_table"
  listOf("get up", "stand up", "uth jao", "khadi ho jao", "उठो", "खड़ी हो जाओ", "खड़े हो जाओ").any { user.contains(it) } -> "getting_up"
  listOf("sit down", "take a seat", "baith jao", "बैठो", "बैठ जाओ", "कुर्सी पर बैठ").any { user.contains(it) } -> "sitting"
  listOf("lie down", "lay down", "go to bed", "let jao", "लेट जाओ", "लेटो", "बिस्तर पर लेटो").any { user.contains(it) } -> "lying_down"
  listOf("cry", "start crying", "sob", "rona", "ro do", "रोओ", "रोना", "आंसू बहाओ").any { user.contains(it) } -> "crying"
  listOf("laugh", "laugh out loud", "giggle", "hanso", "हंसो", "हँसो", "जोर से हंस").any { user.contains(it) } -> "laughing"
  listOf("sleep", "go to sleep", "take a nap", "so jao", "सो जाओ", "सोना").any { user.contains(it) } -> "sleeping"
  listOf("yawn", "jamhaai", "जम्हाई लो").any { user.contains(it) } -> "yawning"
  listOf("stretch", "do a stretch", "angdai", "अंगड़ाई लो").any { user.contains(it) } -> "stretching"
  listOf("clap", "clap your hands", "taali bajao", "ताली बजाओ", "तालियां बजाओ").any { user.contains(it) } -> "clapping"
  listOf("cheer", "cheer me", "खुशी मनाओ").any { user.contains(it) } -> "cheering"
  listOf("shrug", "shrug your shoulders", "कंधे उचकाओ").any { user.contains(it) } -> "shrugging"
  listOf("kneel", "kneel down", "घुटनों पर बैठो").any { user.contains(it) } -> "kneeling"
  listOf("run", "run around", "दौड़ो", "भागो").any { user.contains(it) } -> "running"
  listOf("jump", "jump up", "कूदो").any { user.contains(it) } -> "jumping"
  listOf("make a phone call", "phone call", "फोन करो").any { user.contains(it) } -> "phone_call"
  listOf("send a text", "start texting", "मैसेज टाइप करो").any { user.contains(it) } -> "texting"
  listOf("take a photo", "take a picture", "फोटो खींचो").any { user.contains(it) } -> "taking_picture"
  listOf("sweep the floor", "झाड़ू लगाओ").any { user.contains(it) } -> "sweeping"
  listOf("look around", "चारों ओर देखो").any { user.contains(it) } -> "looking_around"
  listOf("lean on the wall", "दीवार से टिक जाओ").any { user.contains(it) } -> "leaning_wall"
  listOf("take a bow", "झुककर सलाम करो").any { user.contains(it) } -> "bowing"
  listOf("show thumbs up", "अंगूठा दिखाओ").any { user.contains(it) } -> "thumbs_up"
  listOf("point at me", "इशारा करो").any { user.contains(it) } -> "pointing"
  listOf("crouch down", "नीचे झुको").any { user.contains(it) } -> "crouching"
  listOf("go swimming", "तैरो").any { user.contains(it) } -> "swimming"
  listOf("push ups", "pushups", "पुशअप करो").any { user.contains(it) } -> "pushups"
  listOf("do squats", "स्क्वाट करो").any { user.contains(it) } -> "squatting"
  listOf("climb a ladder", "सीढ़ी चढ़ो").any { user.contains(it) } -> "climbing"
  listOf("fall down", "नीचे गिरो").any { user.contains(it) } -> "falling"
  else -> null
 }
 return when {
  homelyActivity != null -> ConversationBehavior(homelyActivity, when (homelyActivity) { "crying" -> "sad"; "sitting", "lying_down", "sleeping", "reading", "relaxing", "getting_up" -> "neutral"; "laughing", "clapping", "cheering", "dancing", "jumping" -> "happy"; else -> "happy" })
  sadUser -> ConversationBehavior("comforting", "sad")
  laughing -> ConversationBehavior("laughing", "happy")
  celebration -> ConversationBehavior("celebrating", "happy")
  greeting -> ConversationBehavior("greeting", "happy")
  farewell -> ConversationBehavior("farewell", "happy")
  gratitude -> ConversationBehavior("appreciating", "happy")
  surprise -> ConversationBehavior("reacting", "surprised")
  explanation -> ConversationBehavior("explaining", "neutral")
  apology -> ConversationBehavior("comforting", "sad")
  listOf("happy", "glad", "wonderful", "awesome", "खुश", "बहुत अच्छा", "शानदार", "बढ़िया").any { answer.contains(it) } -> ConversationBehavior("speaking", "happy")
  else -> ConversationBehavior("speaking", "neutral")
 }
}

private fun applyFacialMorphs(
 engine: com.google.android.filament.Engine,
 handles: List<FacialMorphHandle>,
 activity: String,
 frameTimeNanos: Long
) {
 if (handles.isEmpty()) return
 val renderables = engine.renderableManager
 val speaking = activity.startsWith("speaking", ignoreCase = true)
 val timeMs = frameTimeNanos / 1_000_000L
 val normalizedActivity = activity.lowercase(Locale.ROOT)
 val activityKey = normalizedActivity.substringAfter("speaking_", normalizedActivity)
 val expression = when (activityKey) {
  "listening" -> "listening"
  "thinking" -> "thinking"
  else -> MainActivity.currentExpression
 }
 for (handle in handles) {
  val w = handle.weights
  w.fill(0f)
  when (expression) {
   "happy" -> { w[12] = 0.72f; w[4] = 0.18f; w[5] = 0.18f; w[8] = 0.12f }
   "playful", "teasing" -> { w[12] = 0.86f; w[4] = 0.24f; w[5] = 0.24f; w[8] = 0.18f; w[6] = 0.08f }
   "sad" -> { w[13] = 0.62f; w[8] = 0.48f; w[6] = 0.12f; w[7] = 0.12f }
   "surprised" -> { w[2] = 0.68f; w[3] = 0.68f; w[8] = 0.72f; w[11] = 0.22f }
   "angry" -> { w[6] = 0.55f; w[7] = 0.55f; w[15] = 0.30f }
   "listening" -> { w[12] = 0.22f; w[4] = 0.08f; w[5] = 0.08f }
   "thinking" -> { w[6] = 0.12f; w[7] = 0.12f; w[12] = 0.08f }
   else -> { w[12] = 0.10f }
  }
  // Irregular, short blinks avoid the visibly mechanical fixed-interval loop.
  val blinkSecond = timeMs / 1000L
  val blinkWithinSecond = timeMs % 1000L
  val blinkSeed = (blinkSecond * 1103515245L + 12345L) and 0x7fffffffL
  val blink = if (blinkSeed % 5L == 0L && blinkWithinSecond < 150L) {
   val phase = blinkWithinSecond / 150f
   if (phase < 0.45f) phase / 0.45f else (1f - phase) / 0.55f
  } else 0f
  w[0] = blink.coerceIn(0f, 1f)
  w[1] = blink.coerceIn(0f, 1f)
  // A brief one-eye wink gives teasing/playful replies a distinct expression.
  if (expression == "playful" || expression == "teasing" ||
      activityKey in setOf("teasing", "playful", "winking")) {
   val winkPhase = (timeMs % 3200L).toFloat() / 3200f
   if (winkPhase < 0.055f) w[0] = 0.92f
  }
  if (speaking) {
   val supplied = MainActivity.currentViseme
   val fallback = intArrayOf(29, 30, 31, 32, 33, 20, 21, 23, 27, 28)
   val viseme = if (supplied in 20..33) supplied else fallback[((timeMs / 115L) % fallback.size).toInt()]
   w[viseme] = if (viseme in 29..33) 0.82f else 0.62f
   w[11] = if (viseme == 29 || viseme == 32) 0.48f else 0.22f
  }
  // Ease expressions and mouth shapes rather than snapping morph weights.
  // Blinks and speech visemes remain responsive; emotion changes are softer.
  val deltaSeconds = if (handle.lastFrameNanos > 0L) {
   ((frameTimeNanos - handle.lastFrameNanos) / 1_000_000_000.0).toFloat().coerceIn(0.001f, 0.1f)
  } else 1f / 60f
  for (index in w.indices) {
   val timeConstant = if (index in 0..1 || (speaking && index in 20..33)) 0.045f else 0.18f
   val blend = 1f - kotlin.math.exp(-deltaSeconds / timeConstant)
   handle.smoothedWeights[index] += (w[index] - handle.smoothedWeights[index]) * blend
  }
  handle.lastFrameNanos = frameTimeNanos
  renderables.setMorphWeights(handle.instance, handle.smoothedWeights, 0)
 }
}

@Composable
private fun HomelyLobbyBackdrop() {
 Canvas(Modifier.fillMaxSize()) {
  val w = size.width
  val h = size.height
  drawRect(
   brush = Brush.verticalGradient(
    colors = listOf(Color(0xFFF5E9D8), Color(0xFFE8D5BE), Color(0xFFB98D6C)),
    startY = 0f,
    endY = h
   )
  )
  // Warm timber floor and skirting.
  drawRect(Color(0xFF8B6048), Offset(0f, h * 0.73f), Size(w, h * 0.27f))
  drawRect(Color(0xFFD4B08D), Offset(0f, h * 0.715f), Size(w, h * 0.018f))
  for (i in 0..5) {
   val y = h * (0.78f + i * 0.045f)
   drawLine(Color(0x33804F36), Offset(0f, y), Offset(w, y), strokeWidth = 2f)
  }
  // Window, curtains and soft daylight on the left wall.
  drawRoundRect(Color(0xFF8B6652), Offset(w * 0.055f, h * 0.12f), Size(w * 0.29f, h * 0.31f), CornerRadius(18f, 18f))
  drawRoundRect(Color(0xFFD8E8E5), Offset(w * 0.072f, h * 0.137f), Size(w * 0.256f, h * 0.276f), CornerRadius(10f, 10f))
  drawLine(Color(0xFF9FB8B2), Offset(w * 0.20f, h * 0.14f), Offset(w * 0.20f, h * 0.41f), 5f)
  drawLine(Color(0xFF9FB8B2), Offset(w * 0.08f, h * 0.275f), Offset(w * 0.32f, h * 0.275f), 5f)
  drawRoundRect(Color(0xFFE9C9A8), Offset(w * 0.045f, h * 0.105f), Size(w * 0.035f, h * 0.34f), CornerRadius(12f, 12f))
  drawRoundRect(Color(0xFFE9C9A8), Offset(w * 0.32f, h * 0.105f), Size(w * 0.035f, h * 0.34f), CornerRadius(12f, 12f))
  // Wall art and a compact floating shelf on the right.
  drawRoundRect(Color(0xFF8A624B), Offset(w * 0.69f, h * 0.16f), Size(w * 0.19f, h * 0.17f), CornerRadius(8f, 8f))
  drawRoundRect(Color(0xFFEAD7BD), Offset(w * 0.704f, h * 0.175f), Size(w * 0.162f, h * 0.14f), CornerRadius(4f, 4f))
  drawCircle(Color(0xFF78917A), 22f, Offset(w * 0.77f, h * 0.245f))
  drawRect(Color(0xFF9B7457), Offset(w * 0.68f, h * 0.365f), Size(w * 0.23f, h * 0.018f))
  // Cozy sofa behind the avatar.
  drawRoundRect(Color(0xFF8B6F62), Offset(w * 0.16f, h * 0.565f), Size(w * 0.68f, h * 0.235f), CornerRadius(34f, 34f))
  drawRoundRect(Color(0xFFB98F79), Offset(w * 0.19f, h * 0.535f), Size(w * 0.62f, h * 0.19f), CornerRadius(28f, 28f))
  drawRoundRect(Color(0xFFD8B49A), Offset(w * 0.225f, h * 0.565f), Size(w * 0.22f, h * 0.14f), CornerRadius(18f, 18f))
  drawRoundRect(Color(0xFFD8B49A), Offset(w * 0.555f, h * 0.565f), Size(w * 0.22f, h * 0.14f), CornerRadius(18f, 18f))
  // Round rug and coffee table.
  drawOval(Color(0xFFBFA58A), Offset(w * 0.12f, h * 0.76f), Size(w * 0.76f, h * 0.19f))
  drawRoundRect(Color(0xFF81583F), Offset(w * 0.32f, h * 0.78f), Size(w * 0.36f, h * 0.065f), CornerRadius(18f, 18f))
  drawRoundRect(Color(0xFFB98A62), Offset(w * 0.34f, h * 0.765f), Size(w * 0.32f, h * 0.045f), CornerRadius(16f, 16f))
  // Tall indoor plant at the right edge.
  drawRoundRect(Color(0xFF9A7254), Offset(w * 0.88f, h * 0.62f), Size(w * 0.085f, h * 0.13f), CornerRadius(10f, 10f))
  drawLine(Color(0xFF52765A), Offset(w * 0.92f, h * 0.63f), Offset(w * 0.91f, h * 0.43f), 7f)
  drawLine(Color(0xFF52765A), Offset(w * 0.91f, h * 0.54f), Offset(w * 0.87f, h * 0.47f), 6f)
  drawLine(Color(0xFF52765A), Offset(w * 0.91f, h * 0.51f), Offset(w * 0.96f, h * 0.44f), 6f)
  drawCircle(Color(0xFF66876A), 18f, Offset(w * 0.87f, h * 0.47f))
  drawCircle(Color(0xFF789A76), 17f, Offset(w * 0.96f, h * 0.44f))
  drawCircle(Color(0xFF5E8064), 16f, Offset(w * 0.91f, h * 0.42f))
 }
}


@Composable
private fun LightweightAraAvatar() {
 Canvas(Modifier.fillMaxSize()) {
  val w = size.width
  val h = size.height
  val cx = w * 0.50f
  val headY = h * 0.355f
  val headR = w * 0.075f
  val gownTop = h * 0.425f
  val floorY = h * 0.755f

  // Soft shadow grounds the character in the room.
  drawOval(Color(0x553C2924), Offset(cx - w * 0.14f, floorY - h * 0.012f), Size(w * 0.28f, h * 0.025f))

  // Long solid-red gown, shaped as a simple low-poly silhouette.
  val gown = android.graphics.Path().apply {
   moveTo(cx - w * 0.055f, gownTop)
   lineTo(cx + w * 0.055f, gownTop)
   lineTo(cx + w * 0.095f, h * 0.57f)
   lineTo(cx + w * 0.145f, floorY)
   lineTo(cx - w * 0.145f, floorY)
   lineTo(cx - w * 0.095f, h * 0.57f)
   close()
  }
  drawPath(gown.asComposePath(), Color(0xFFB9474D))
  drawPath(gown.asComposePath(), Color(0xFF7F2935), style = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.004f))
  drawRoundRect(Color(0xFFD46A68), Offset(cx - w * 0.055f, gownTop + h * 0.015f), Size(w * 0.11f, h * 0.12f), CornerRadius(w * 0.025f, w * 0.025f))

  // Arms and hands.
  drawLine(Color(0xFFB97861), Offset(cx - w * 0.06f, gownTop + h * 0.025f), Offset(cx - w * 0.12f, h * 0.565f), strokeWidth = w * 0.027f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
  drawLine(Color(0xFFB97861), Offset(cx + w * 0.06f, gownTop + h * 0.025f), Offset(cx + w * 0.12f, h * 0.565f), strokeWidth = w * 0.027f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
  drawCircle(Color(0xFFC98B72), w * 0.014f, Offset(cx - w * 0.12f, h * 0.565f))
  drawCircle(Color(0xFFC98B72), w * 0.014f, Offset(cx + w * 0.12f, h * 0.565f))

  // Neck and face.
  drawRoundRect(Color(0xFFC98B72), Offset(cx - w * 0.022f, headY + headR * 0.70f), Size(w * 0.044f, h * 0.055f), CornerRadius(w * 0.012f, w * 0.012f))
  drawOval(Color(0xFFC98B72), Offset(cx - headR * 0.82f, headY - headR), Size(headR * 1.64f, headR * 2.05f))

  // Long dark hair and braided bun silhouette.
  drawOval(Color(0xFF17151A), Offset(cx - headR * 1.02f, headY - headR * 1.16f), Size(headR * 2.04f, headR * 2.42f))
  drawOval(Color(0xFFC98B72), Offset(cx - headR * 0.72f, headY - headR * 0.80f), Size(headR * 1.44f, headR * 1.66f))
  drawOval(Color(0xFF17151A), Offset(cx - headR * 0.78f, headY - headR * 1.02f), Size(headR * 1.56f, headR * 0.70f))
  drawCircle(Color(0xFF17151A), headR * 0.34f, Offset(cx + headR * 0.70f, headY - headR * 0.82f))
  drawLine(Color(0xFF17151A), Offset(cx - headR * 0.78f, headY - headR * 0.25f), Offset(cx - headR * 0.88f, headY + headR * 1.55f), strokeWidth = headR * 0.30f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
  drawLine(Color(0xFF17151A), Offset(cx + headR * 0.78f, headY - headR * 0.25f), Offset(cx + headR * 0.88f, headY + headR * 1.55f), strokeWidth = headR * 0.30f, cap = androidx.compose.ui.graphics.StrokeCap.Round)

  // Face details.
  drawCircle(Color(0xFF30201D), headR * 0.075f, Offset(cx - headR * 0.30f, headY + headR * 0.02f))
  drawCircle(Color(0xFF30201D), headR * 0.075f, Offset(cx + headR * 0.30f, headY + headR * 0.02f))
  drawLine(Color(0xFF8D5148), Offset(cx - headR * 0.13f, headY + headR * 0.55f), Offset(cx + headR * 0.13f, headY + headR * 0.55f), strokeWidth = headR * 0.045f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
 }
}

@Composable
private fun FilamentAvatar(modifier: Modifier = Modifier, activity: String = "idle") {
 var modelLoaded by remember { mutableStateOf(false) }
 var modelError by remember { mutableStateOf<String?>(null) }
 val currentActivity by rememberUpdatedState(activity)

 Box(modifier.fillMaxSize()) {
  HomelyLobbyBackdrop()
  // Always-visible lightweight offline avatar behind the transparent Filament surface.
  // This keeps the video-call screen populated even if a device cannot render the GLB.
  LightweightAraAvatar()
  AndroidView<android.view.SurfaceView>(
   modifier = Modifier.fillMaxSize(),
   factory = { ctx ->
    val surface = android.view.SurfaceView(ctx)
    // Render Filament transparently so the Compose living-room lobby remains visible behind Ara.
    surface.setZOrderOnTop(true)
    surface.holder.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
    surface.setBackgroundColor(android.graphics.Color.TRANSPARENT)
    var createdViewer: ModelViewer? = null
    var homeAvatarMotion: HomeAvatarMotion? = null
    surface.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
     override fun onViewAttachedToWindow(view: android.view.View) {}
     override fun onViewDetachedFromWindow(view: android.view.View) {
     }
    })
    try {
     val viewer = ModelViewer(
      surface,
      uiHelper = com.google.android.filament.android.UiHelper(
       com.google.android.filament.android.UiHelper.ContextErrorPolicy.DONT_CHECK
      ).apply { isOpaque = false }
     )
     createdViewer = viewer
     viewer.view.blendMode = View.BlendMode.TRANSLUCENT
     viewer.renderer.clearOptions = viewer.renderer.clearOptions.apply {
      clear = true
      clearColor = floatArrayOf(0f, 0f, 0f, 0f)
     }
     viewer.scene.skybox = null

     // Keep Filament's default lighting and rendering values. The skybox stays
     // disabled so the Compose homely-lobby background remains visible behind
     // the transparent SurfaceView. Do not add custom IBL, light intensity,
     // light color, or exposure overrides here.
     // Keep Filament's calibrated default exposure (f/16, 1/125s, ISO 100).
     // Save the exact initial ModelViewer framing so all non-speaking activities
     // return to the same wide shot the app already used.
     // Ara uses a 1.0f uniform scale after unit-cube normalization.
     // Camera framing, ground alignment and world travel use the same scale.
     // ModelViewer.transformToUnitCube() supplies the model scale; keep the
     // asset at its normalized size and fit the lens to the lobby floor line.
     val avatarWorldScale = 1.0f
     val camera = viewer.camera
     val wideEye = camera.getPosition(null).map { it.toDouble() }.toDoubleArray()
     val wideForward = camera.getForwardVector(null).map { it.toDouble() }.toDoubleArray()
     // Keep the lens level with Ara's eyes instead of inheriting ModelViewer's
     // default downward-looking angle. All presets share this horizontal view axis.
     val horizontalForwardLength = kotlin.math.sqrt(
      wideForward[0] * wideForward[0] + wideForward[2] * wideForward[2]
     ).coerceAtLeast(0.0001)
     wideForward[0] /= horizontalForwardLength
     wideForward[1] = 0.0
     wideForward[2] /= horizontalForwardLength
     val cameraUp = doubleArrayOf(0.0, 1.0, 0.0)
     val wideCenter = doubleArrayOf(
      wideEye[0] + wideForward[0],
      wideEye[1] + wideForward[1],
      wideEye[2] + wideForward[2]
     )
     // These targets are recalibrated after transformToUnitCube() normalizes Ara.
     val closeCenter = doubleArrayOf(0.0, 0.55 * avatarWorldScale, 0.0)
     var closeDistance = 1.55 * avatarWorldScale
     val closeEye = doubleArrayOf(
      closeCenter[0] - wideForward[0] * closeDistance,
      closeCenter[1] - wideForward[1] * closeDistance,
      closeCenter[2] - wideForward[2] * closeDistance
     )
     // Periodically move into a true video-call portrait while she is speaking.
     val callCloseCenter = doubleArrayOf(0.0, 0.55 * avatarWorldScale, 0.0)
     var callCloseDistance = 1.25 * avatarWorldScale
     val callCloseEye = doubleArrayOf(
      callCloseCenter[0] - wideForward[0] * callCloseDistance,
      callCloseCenter[1] - wideForward[1] * callCloseDistance,
      callCloseCenter[2] - wideForward[2] * callCloseDistance
     )
     var speechStartNanos = 0L
     var wasSpeaking = false
     var cameraTransitionStartNanos = 0L
     var cameraTransitionActive = false
     var lastCameraClose = false
     var lastCameraCallClose = false
     var cameraFromEye = wideEye.copyOf()
     var cameraFromCenter = wideCenter.copyOf()
     var cameraToEye = wideEye.copyOf()
     var cameraToCenter = wideCenter.copyOf()
     // Character-follow camera: keep the lens aimed at Ara's normalized root anchor.
     // The lobby remains around her while camera framing stays close and steady.
     var cameraFollowX = 0f
     var cameraFollowY = 0f
     var cameraFollowZ = 0f
     var cameraFollowLastNanos = 0L
     var animationEpochNanos = 0L
     var lastActivity = currentActivity
     var lastAppliedAnimation = -1
     var animationClipStartSeconds = 0f
     var previousAnimation = -1
     var previousAnimationStartSeconds = 0f
     var crossFadeStartSeconds = 0f
     var renderFailureLogged = false
     var lastHomeDestination = "idle"
     var homeMotionFrom = floatArrayOf(0f, 0f, 0f)
     var homeMotionTo = floatArrayOf(0f, 0f, 0f)
     var homeMotionCurrent = floatArrayOf(0f, 0f, 0f)
     var homeMotionStartNanos = 0L
     var homeMotionActive = false
     val homePropMotions = mutableListOf<HomePropMotion>()
     var rightHandEntity = 0
     var leftHandEntity = 0
     var headEntity = 0
     val eyeJointEntities = mutableListOf<Int>()
     val facialMorphHandles = mutableListOf<FacialMorphHandle>()
     val choreographer = android.view.Choreographer.getInstance()
     var wideDistance = 2.05 * avatarWorldScale
     val widePitchRadians = Math.toRadians(5.0)
     val portraitPitchRadians = Math.toRadians(-4.0)
     var lastCameraWidth = 0
     var lastCameraHeight = 0
     fun updateAutomaticCameraFraming() {
      val width = surface.width.coerceAtLeast(1)
      val height = surface.height.coerceAtLeast(1)
      if (width == lastCameraWidth && height == lastCameraHeight) return
      lastCameraWidth = width
      lastCameraHeight = height
      val aspect = width.toDouble() / height.toDouble()
      val fovDegrees = 35.0
      camera.setProjection(fovDegrees, aspect, 0.05, 100.0, Camera.Fov.VERTICAL)
      val halfFovTangent = kotlin.math.tan(Math.toRadians(fovDegrees / 2.0))
      // transformToUnitCube() normalizes the avatar so its tallest dimension is
      // approximately 2 world units. Fit the complete body with a 12% safety
      // margin, and reserve a little extra horizontal room on narrow phones.
      val normalizedHalfHeight = 1.0
      val normalizedHalfWidth = 0.42
      val verticalFit = (normalizedHalfHeight * 1.12) / halfFovTangent
      val horizontalFit = (normalizedHalfWidth * 1.12 / aspect) / halfFovTangent
      wideDistance = maxOf(verticalFit, horizontalFit, 3.45) * avatarWorldScale
      // Portrait targets are placed near head/shoulder level, not at the feet.
      closeDistance = maxOf(1.55, wideDistance * 0.43) * avatarWorldScale
      callCloseDistance = maxOf(1.25, wideDistance * 0.35) * avatarWorldScale
      Log.i("RacterAI", "Lobby avatar fit: aspect=$aspect wideDistance=$wideDistance floorAnchor=0.73")
      for (axis in 0..2) {
       wideEye[axis] = wideCenter[axis] - wideForward[axis] * wideDistance
       closeEye[axis] = closeCenter[axis] - wideForward[axis] * closeDistance
       callCloseEye[axis] = callCloseCenter[axis] - wideForward[axis] * callCloseDistance
      }
      wideEye[1] = wideCenter[1] + wideDistance * kotlin.math.tan(widePitchRadians)
      closeEye[1] = closeCenter[1] + closeDistance * kotlin.math.tan(portraitPitchRadians)
      callCloseEye[1] = callCloseCenter[1] + callCloseDistance * kotlin.math.tan(portraitPitchRadians)
      Log.i("RacterAI", "Automatic camera framing " + width + "x" + height + " wide=" + wideDistance)
     }

     try {
      val modelBuffer = readAssetDirect(ctx, "character.glb")
       val modelByteCount = modelBuffer.remaining()
       viewer.loadModelGlb(modelBuffer)
       val loadedAsset = requireNotNull(viewer.asset) { "Filament could not parse character.glb" }
       // Inspect the actual GLB rig before applying procedural eye/head motion.
       // Node names vary by export, so never guess joint names or rotate arbitrary nodes.
       val rigNodeNames = loadedAsset.entities.asSequence().mapNotNull { entity ->
        loadedAsset.getName(entity)?.takeIf { nodeName ->
         nodeName.contains("head", ignoreCase = true) ||
          nodeName.contains("neck", ignoreCase = true) ||
          nodeName.contains("eye", ignoreCase = true) ||
          nodeName.contains("jaw", ignoreCase = true) ||
          nodeName.contains("look", ignoreCase = true)
        }
       }.distinct().toList()
       Log.i("RacterAI", "Ara gaze rig nodes: " + if (rigNodeNames.isEmpty()) "NONE FOUND" else rigNodeNames.joinToString(" | "))
       val rigInstance = loadedAsset.instance
       // Only animate eye joints that are genuinely part of the GLB skin.
       // This avoids rotating similarly named mesh nodes or unrelated objects.
       eyeJointEntities.clear()
       for (skinIndex in 0 until rigInstance.skinCount) {
        rigInstance.getJointsAt(skinIndex).forEach { jointEntity ->
         val jointName = loadedAsset.getName(jointEntity)?.lowercase(Locale.ROOT).orEmpty()
         // Exporters use different eye-bone conventions: LeftEye, eye.L,
         // Eye_Left, L_Eye, etc. Normalize punctuation before matching.
         val normalizedJointName = jointName.filter { it.isLetterOrDigit() }
         val isLeftEye = normalizedJointName.contains("lefteye") ||
          normalizedJointName.contains("eyeleft") || normalizedJointName.contains("eyel")
         val isRightEye = normalizedJointName.contains("righteye") ||
          normalizedJointName.contains("eyeright") || normalizedJointName.contains("eyer")
         if (normalizedJointName.contains("eye") && (isLeftEye || isRightEye)) {
          if (!eyeJointEntities.contains(jointEntity)) eyeJointEntities.add(jointEntity)
         }
        }
       }
       val skinJointNames = (0 until rigInstance.skinCount).flatMap { skinIndex ->
        rigInstance.getJointsAt(skinIndex).asSequence().mapNotNull { jointEntity ->
         loadedAsset.getName(jointEntity)?.let { "skin[$skinIndex]:$it" }
        }.toList()
       }.distinct()
       Log.i("RacterAI", "Ara skin joints: " + if (skinJointNames.isEmpty()) "NONE FOUND" else skinJointNames.joinToString(" | "))
       Log.i("RacterAI", "Ara skin count: ${rigInstance.skinCount}")
       val renderableManager = viewer.engine.renderableManager
       loadedAsset.renderableEntities.forEach { entity ->
        val instance = renderableManager.getInstance(entity)
        val targetCount = renderableManager.getMorphTargetCount(instance)
        if (instance != 0 && targetCount >= 34) {
         facialMorphHandles.add(FacialMorphHandle(instance, FloatArray(targetCount)))
        }
        if (instance != 0 && targetCount > 0) {
         val morphNames = loadedAsset.getMorphTargetNames(entity)
         Log.i("RacterAI", "Ara morph targets [${loadedAsset.getName(entity) ?: entity}]: " + morphNames.joinToString(" | "))
        }
       }
       Log.i("RacterAI", "Facial blend shapes ready on ${facialMorphHandles.size} renderable(s)")
       val loadedAnimator = viewer.animator
       if (loadedAnimator != null) {
        val clipNames = (0 until loadedAnimator.animationCount).mapNotNull { loadedAnimator.getAnimationName(it) }
        Log.i("RacterAI", "Ara animation clips: " + clipNames.joinToString(" | "))
       }
       viewer.transformToUnitCube()
        val validatedRenderableCount = loadedAsset.entities.count { entity ->
         viewer.engine.renderableManager.getInstance(entity) != 0
        }
        require(validatedRenderableCount > 0) { "character.glb loaded but contains no renderable meshes" }
        Log.i("RacterAI", "Validated character renderables: " + validatedRenderableCount)
       // Calibrate all camera presets only AFTER the avatar has been normalized.
       // The normalized avatar is about two units tall; its feet should land
       // close to the lobby floor line (73% down the screen), with headroom above.
       // Both wide and close shots use a level camera at Ara's eye height.
       // At this height, the wide lens distance frames half-legs through head,
       // while the closer distance crops naturally to shoulders and face.
       wideCenter[0] = 0.0
       wideCenter[1] = -0.48 * avatarWorldScale
       wideCenter[2] = 0.0
       var wideDistance = 2.05 * avatarWorldScale
       for (axis in 0..2) wideEye[axis] = wideCenter[axis] - wideForward[axis] * wideDistance
       // Conversation close-up: keep the lens at eye level, showing shoulders and face.
       closeCenter[0] = 0.0
       closeCenter[1] = 0.55 * avatarWorldScale
       closeCenter[2] = 0.0
       for (axis in 0..2) closeEye[axis] = closeCenter[axis] - wideForward[axis] * closeDistance
       // Extra-close: video-call portrait, with face and shoulder line visible.
       callCloseCenter[0] = 0.0
       callCloseCenter[1] = 0.55 * avatarWorldScale
       callCloseCenter[2] = 0.0
       for (axis in 0..2) callCloseEye[axis] = callCloseCenter[axis] - wideForward[axis] * callCloseDistance
       // Portrait views retain a gentle near-level angle for face framing.
       wideEye[1] = wideCenter[1] + wideDistance * kotlin.math.tan(widePitchRadians)
       closeEye[1] = closeCenter[1] + closeDistance * kotlin.math.tan(portraitPitchRadians)
       callCloseEye[1] = callCloseCenter[1] + callCloseDistance * kotlin.math.tan(portraitPitchRadians)
       // Keep the normalized root transform so conversation-driven room movement
       // can move Ara through the furnished apartment without replacing her model.
       val avatarRootInstance = viewer.engine.transformManager.getInstance(loadedAsset.root)
       val avatarBaseTransform = viewer.engine.transformManager.getTransform(avatarRootInstance, FloatArray(16))
       // Apply the configured 1.0f uniform scale to the normalized avatar.
       // Scale the root basis only; keep its translation intact for ground alignment.
       for (index in intArrayOf(0, 1, 2, 4, 5, 6, 8, 9, 10)) {
        avatarBaseTransform[index] *= avatarWorldScale
       }
       // Preserve the translation produced by transformToUnitCube().
       // Do not apply the old extra -0.70 Y offset: it pushed the avatar
       // below the calibrated camera framing.
       viewer.engine.transformManager.setTransform(avatarRootInstance, avatarBaseTransform)
       homeAvatarMotion = HomeAvatarMotion(avatarRootInstance, avatarBaseTransform)

       val avatarNames = loadedAsset.entities.map { entity ->
        entity to loadedAsset.getName(entity).lowercase(Locale.ROOT)
       }
       rightHandEntity = avatarNames.firstOrNull { (_, node) ->
        node.contains("righthand") || node.contains("right_hand") || node.contains("hand_r")
       }?.first ?: 0
       leftHandEntity = avatarNames.firstOrNull { (_, node) ->
        node.contains("lefthand") || node.contains("left_hand") || node.contains("hand_l")
       }?.first ?: 0
       Log.i("RacterAI", "Hand grip bones discovered: " + (rightHandEntity != 0) + "/" + (leftHandEntity != 0))
       headEntity = avatarNames.firstOrNull { (_, node) ->
        node == "head" || node.endsWith("_head") || node == "head_joint" || node == "neck"
       }?.first ?: 0
       val headNodes = avatarNames.filter { (_, node) ->
        node == "head" || node.contains("head_") || node.endsWith("_head") || node.contains("neck")
       }.map { (_, node) -> node }.distinct()
       val eyeNodes = avatarNames.filter { (_, node) ->
        node.contains("eye") || node.contains("eyeball")
       }.map { (_, node) -> node }.distinct()
       Log.i("RacterAI", "Head/neck nodes discovered: " + headNodes.joinToString(","))
       Log.i("RacterAI", "Eye nodes discovered: " + eyeNodes.joinToString(","))
       modelLoaded = true
       modelError = null
       Log.i("RacterAI", "Ara female preset GLB loaded: ${modelByteCount} bytes")
     } catch (error: Throwable) {
      modelLoaded = false
      modelError = error.message ?: error.javaClass.simpleName
      Log.e("RacterAI", "Ara model load failed", error)
     }

     val frame = object : android.view.Choreographer.FrameCallback {
      override fun doFrame(frameTimeNanos: Long) {
       if (!surface.isAttachedToWindow) return
       try {
        updateAutomaticCameraFraming()
        val activityKey = currentActivity.lowercase(Locale.ROOT)
        val actionKey = activityKey.substringAfter("speaking_", activityKey)
        val destinationKey = if (isHomeActivity(actionKey)) actionKey else "idle"
        if (destinationKey != lastHomeDestination) {
         lastHomeDestination = destinationKey
         homeMotionFrom = homeMotionCurrent.copyOf()
         homeMotionTo = homeActivityOffset(destinationKey)
         homeMotionStartNanos = frameTimeNanos
         homeMotionActive = true
        }
        val motionDeltaX = homeMotionTo[0] - homeMotionFrom[0]
        val motionDeltaY = homeMotionTo[1] - homeMotionFrom[1]
        val motionDeltaZ = homeMotionTo[2] - homeMotionFrom[2]
        val motionDistance = kotlin.math.sqrt(
         motionDeltaX * motionDeltaX + motionDeltaY * motionDeltaY + motionDeltaZ * motionDeltaZ
        )
        if (homeMotionActive) {
         // Keep a steady walking pace for longer activity changes.
         val segmentSeconds = (motionDistance / 1.35f).coerceIn(1.8f, 7.5f).toDouble()
         val travel = ((frameTimeNanos - homeMotionStartNanos) / (segmentSeconds * 1_000_000_000.0)).toFloat().coerceIn(0f, 1f)
         val easedTravel = travel * travel * (3f - 2f * travel)
         homeMotionCurrent = FloatArray(3) { axis ->
          homeMotionFrom[axis] + (homeMotionTo[axis] - homeMotionFrom[axis]) * easedTravel
         }
         val motion = homeAvatarMotion
         if (motion != null) {
          val movedTransform = motion.baseTransform.copyOf()
          movedTransform[12] += homeMotionCurrent[0]
          movedTransform[13] += homeMotionCurrent[1]
          movedTransform[14] += homeMotionCurrent[2]
          viewer.engine.transformManager.setTransform(motion.rootInstance, movedTransform)
         }
         if (travel >= 1f) homeMotionActive = false
        }
        val isWalkingToActivity = homeMotionActive && motionDistance > 0.08f

         val propTransformManager = viewer.engine.transformManager
         homePropMotions.forEach { prop ->
          val shouldHold = destinationKey == prop.activity && !isWalkingToActivity
          if (shouldHold != prop.attached) {
           val handEntity = if (prop.activity in setOf("making_tea", "serving", "cooking", "setting_table", "reading", "gardening")) rightHandEntity else leftHandEntity
           if (handEntity != 0) {
            val propInstance = propTransformManager.getInstance(prop.entity)
            val parentEntity = if (shouldHold) handEntity else prop.baseParent
            val parentInstance = if (parentEntity != 0) propTransformManager.getInstance(parentEntity) else 0
            propTransformManager.setParent(propInstance, parentInstance)
            val local = if (shouldHold) floatArrayOf(
             1f,0f,0f,0f, 0f,1f,0f,0f, 0f,0f,1f,0f, 0f,0f,0.08f,1f
            ) else prop.baseTransform.copyOf()
            propTransformManager.setTransform(propTransformManager.getInstance(prop.entity), local)
            prop.attached = shouldHold
            Log.i("RacterAI", if (shouldHold) "Prop attached to hand: " + prop.name else "Prop released: " + prop.name)
           }
          }
         }
val animator = viewer.animator
        if (animator != null && animator.animationCount > 0) {
         val keywords = if (isWalkingToActivity) listOf("walk", "walking", "locomotion", "move") else when (actionKey) {
           "greeting" -> listOf("wave", "hello", "greet", "greeting", "welcome", "talk", "speak")
           "farewell" -> listOf("wave", "bye", "farewell", "goodbye", "talk", "speak")
           "appreciating" -> listOf("thank", "appreciat", "nod", "smile", "happy", "talk", "speak")
           "laughing" -> listOf("laugh", "giggle", "chuckle", "happy", "smile")
           "comforting" -> listOf("comfort", "reassure", "sympathy", "listen", "nod", "talk", "speak")
           "celebrating" -> listOf("celebrat", "cheer", "dance", "happy", "wave", "clap")
           "explaining" -> listOf("explain", "gesture", "point", "present", "talk", "speak")
           "reacting" -> listOf("surpris", "react", "astonish", "talk", "speak")
           "speaking" -> listOf("talk", "speak", "conversation")
           "cooking" -> listOf("cook", "cooking", "kitchen", "prepare", "stir", "chop")
           "making_tea" -> listOf("tea", "coffee", "pour", "kettle", "cup", "serve")
           "serving" -> listOf("serve", "serving", "tray", "food", "plate", "carry")
           "washing_dishes" -> listOf("dish", "wash", "washing", "scrub", "clean")
           "cleaning" -> listOf("clean", "sweep", "mop", "dust", "broom")
           "laundry" -> listOf("laundry", "wash", "fold", "clothes", "hang")
           "gardening" -> listOf("garden", "water", "plant", "flower", "pot")
           "reading" -> listOf("read", "reading", "book", "sit")
           "relaxing" -> listOf("relax", "rest", "sit", "sofa", "idle")
           "teasing" -> listOf("teas", "wink", "smirk", "cheeky", "flirt", "finger", "playful", "gesture")
           "playful" -> listOf("play", "skip", "bounce", "dance", "twirl", "happy", "giggle", "laugh", "gesture")
           "winking" -> listOf("wink", "blink", "smirk", "playful", "teas")
           "hair_flip" -> listOf("hair", "flip", "turn", "pose", "playful")
           "dancing" -> listOf("dance", "danc", "groove", "twirl", "celebrat", "happy")
           "posing" -> listOf("pose", "model", "fashion", "turn", "stand", "idle")
           "setting_table" -> listOf("table", "plate", "dining", "arrange", "set")
           "getting_up" -> listOf("stand up", "get up", "rise", "standing", "stand", "idle")
           "sitting" -> listOf("sitting", "sit", "seated", "chair", "sofa", "rest")
           "lying_down" -> listOf("lying", "lie", "sleep", "rest", "relax")
           "crying" -> listOf("cry", "sob", "weep", "sad", "wipe tears", "comfort")
           "sleeping" -> listOf("sleep", "lying", "rest", "nap", "idle")
           "yawning" -> listOf("yawn", "stretch", "sleep", "idle")
           "stretching" -> listOf("stretch", "morning", "yawn", "warm up")
           "clapping" -> listOf("clap", "applause", "cheer", "celebrate")
           "cheering" -> listOf("cheer", "celebrate", "clap", "happy", "dance")
           "shrugging" -> listOf("shrug", "gesture", "confused", "what")
           "kneeling" -> listOf("kneel", "kneeling", "down", "sit")
           "running" -> listOf("run", "running", "jog", "locomotion", "walk", "move")
           "jumping" -> listOf("jump", "hop", "leap", "dance", "cheer")
           "phone_call" -> listOf("phone call", "call", "talk on phone")
           "texting" -> listOf("text", "typing", "phone")
           "taking_picture" -> listOf("take picture", "camera", "photograph")
           "sweeping" -> listOf("sweep", "broom")
           "looking_around" -> listOf("look around", "looking", "search")
           "leaning_wall" -> listOf("lean on wall", "lean", "wall")
           "bowing" -> listOf("bow", "bowing")
           "thumbs_up" -> listOf("thumbs up", "thumb")
           "pointing" -> listOf("point", "pointing", "gesture")
           "crouching" -> listOf("crouch", "crouching")
           "swimming" -> listOf("swim", "tread water", "breaststroke", "backstroke")
           "pushups" -> listOf("push up", "pushup", "push-ups")
           "squatting" -> listOf("squat", "squatting")
           "climbing" -> listOf("climb ladder", "climbing", "climb")
           "falling" -> listOf("fall", "knockdown", "hit reaction")
           "listening" -> listOf("listen", "attentive", "nod", "idle", "stand", "rest")
           "thinking" -> listOf("think", "ponder", "consider", "idle", "stand", "rest")
           else -> listOf("idle", "stand", "rest")
          }
          if (lastActivity != currentActivity || animationEpochNanos == 0L) {
           lastActivity = currentActivity
           animationEpochNanos = frameTimeNanos
          }
          val activityElapsed = ((frameTimeNanos - animationEpochNanos) / 1_000_000_000f).coerceAtLeast(0f)
          // When the character GLB includes separate reach/use/place clips, play
          // them as a small task sequence. Missing clips gracefully fall back to
          // the best available activity animation instead of breaking playback.
          val taskPhaseKeywords = when (actionKey) {
           "cooking" -> listOf(
            listOf("reach", "grab", "pick", "take"),
            listOf("stir", "chop", "mix", "cook", "prepare"),
            listOf("serve", "place", "put", "finish")
           )
           "making_tea" -> listOf(
            listOf("reach", "grab", "pick", "kettle"),
            listOf("pour", "brew", "tea", "coffee", "stir"),
            listOf("serve", "cup", "place", "put")
           )
           "serving", "setting_table" -> listOf(
            listOf("reach", "pick", "grab", "take"),
            listOf("carry", "walk", "hold", "bring"),
            listOf("place", "put", "serve", "arrange")
           )
           "washing_dishes", "cleaning" -> listOf(
            listOf("reach", "grab", "pick"),
            listOf("wash", "scrub", "wipe", "sweep", "mop", "clean"),
            listOf("rinse", "dry", "put", "place", "finish")
           )
           "laundry" -> listOf(
            listOf("reach", "pick", "grab", "take"),
            listOf("fold", "wash", "hang", "carry"),
            listOf("place", "put", "finish")
           )
           "gardening" -> listOf(
            listOf("reach", "pick", "grab"),
            listOf("water", "plant", "garden", "pour"),
            listOf("place", "put", "finish")
           )
           // Cycle through actual Ara GLB clips so playful actions feel conversational,
           // rather than replaying one gesture for the entire activity.
           "teasing" -> listOf(
            listOf("gestic_talk_cool", "gestic_talk_relaxed_01"),
            listOf("gestic_laugh_low", "gestic_laugh_loud"),
            listOf("wave_02"),
            listOf("gestic_thoughtful_01"),
            listOf("gestic_shrug_01"),
            listOf("gestic_presentation_left_01")
           )
           "playful" -> listOf(
            listOf("dancing_silly", "dancing_affective"),
            listOf("gestic_laugh_loud", "gestic_laugh_low"),
            listOf("cheer_01"),
            listOf("wave_02"),
            listOf("claphands_01"),
            listOf("gestic_talk_excited_01")
           )
           "winking" -> listOf(
            listOf("idle_look_around"),
            listOf("talk"),
            listOf("wave")
           )
           "hair_flip" -> listOf(
            listOf("idle_look_around"),
            listOf("idle_breathe"),
            listOf("talk")
           )
           "dancing" -> listOf(
            listOf("stroll"),
            listOf("wave"),
            listOf("talk")
           )
           "teasing" -> listOf(
            listOf("talk"),
            listOf("wave"),
            listOf("phone_talk"),
            listOf("idle_look_around")
           )
           "playful" -> listOf(
            listOf("wave"),
            listOf("stroll"),
            listOf("talk"),
            listOf("idle_look_around")
           )
           else -> emptyList()
          }
          // Preserve seated/lying poses during speech and listening instead of overriding them with standing gestures.
          val postureLocked = actionKey in setOf("sitting", "relaxing", "reading", "lying_down", "sleeping")
          val postureKeywords = when (actionKey) {
           "sitting", "relaxing", "reading" -> listOf("sitting", "sit", "seated", "sofa", "chair", "rest", "relax")
           "lying_down", "sleeping" -> listOf("lying", "lie", "sleep", "rest", "nap")
           else -> emptyList()
          }
          val phase = if (taskPhaseKeywords.isNotEmpty()) {
           (activityElapsed / 2.8f).toInt() % taskPhaseKeywords.size
          } else 0
          fun findClip(terms: List<String>): Int = (0 until animator.animationCount).firstOrNull { index ->
           val name = animator.getAnimationName(index)?.lowercase(Locale.ROOT).orEmpty()
           terms.any { name.contains(it) }
          } ?: -1
          fun findNeutralIdleClip(): Int {
           val idleTerms = listOf("idle", "stand", "rest", "neutral", "breath")
           // Never use a gesture/talking clip as the idle fallback: many avatar
           // packs name these clips "idle" even though one arm stays raised.
           val unwanted = listOf(
            "wave", "gesture", "talk", "speak", "raise", "hand", "point",
            "greet", "phone", "arm", "salute", "welcome", "present", "explain",
            "cheer", "clap", "dance", "reach", "hold"
           )
           return (0 until animator.animationCount).firstOrNull { index ->
            val name = animator.getAnimationName(index)?.lowercase(Locale.ROOT).orEmpty()
            idleTerms.any { name.contains(it) } && unwanted.none { name.contains(it) }
           } ?: -1
          }
          fun findTalkingGestureClip(): Int {
           // Rotate through authored Rocketbox conversational styles instead of repeating one gesture.
           val preferred = listOf(
            "gestic_talk_neutral_02", "gestic_talk_relaxed_01", "gestic_talk_excited_01",
            "gestic_presentation_left_01", "gestic_presentation_right_01",
            "gestic_talk_neutral_01", "talk", "phone_talk", "wave",
            "talk with gestures", "talking with gestures", "conversation", "explaining", "explain"
           )
           val matches = preferred.mapNotNull { term ->
            (0 until animator.animationCount).firstOrNull { index ->
             animator.getAnimationName(index)?.lowercase(Locale.ROOT)?.contains(term) == true
            }
           }.distinct()
           return if (matches.isEmpty()) -1 else matches[(activityElapsed / 3.8f).toInt() % matches.size]
          }
          fun findConversationListeningClip(fallback: Int): Int {
           val variants = listOf(
            "gestic_listen_neutral_02", "gestic_listen_accept_01",
            "gestic_listen_deny_01", "gestic_listen_excited_01",
            "gestic_listen_nervous_01", "gestic_listen_sad_01",
            "listen", "idle_look_around", "idle_breathe"
           ).mapNotNull { term ->
            (0 until animator.animationCount).firstOrNull { index ->
             animator.getAnimationName(index)?.lowercase(Locale.ROOT)?.contains(term) == true
            }
           }.distinct()
           return if (variants.isEmpty()) fallback else variants[(activityElapsed / 4.4f).toInt() % variants.size]
          }
          fun findIdleVariation(fallback: Int): Int {
           val variants = listOf(
            "idle_neutral_02", "idle_neutral_03", "idle_neutral_04",
            "idle_breathe_02", "idle_breathe_03", "idle_look_around_02",
            "idle_look_around_03", "idle_waiting_01", "idle_nervous_01",
            "idle_stretch_arms_01", "idle_touch_hair_01", "idle_scratch_head_01",
            "idle_roll_head_01"
           ).mapNotNull { term ->
            (0 until animator.animationCount).firstOrNull { index ->
             animator.getAnimationName(index)?.lowercase(Locale.ROOT)?.contains(term) == true
            }
           }.distinct()
           return if (variants.isEmpty()) fallback else variants[(activityElapsed / 5.6f).toInt() % variants.size]
          }
          var selectedAnimation = -1
          if (!isWalkingToActivity && postureLocked) selectedAnimation = findClip(postureKeywords)
          if (selectedAnimation < 0 && !isWalkingToActivity && taskPhaseKeywords.isNotEmpty()) selectedAnimation = findClip(taskPhaseKeywords[phase])
          if (selectedAnimation < 0 && !postureLocked) selectedAnimation = findClip(keywords)
          val neutralIdle = findNeutralIdleClip()
          if (lastActivity != currentActivity) {
           val neutralName = if (neutralIdle >= 0) animator.getAnimationName(neutralIdle) else "none"
           Log.i("RacterAI", "Activity changed to $currentActivity; neutral animation=$neutralName")
          }
          val isSpeakingAction = actionKey == "speaking" || (MainActivity.audioState == "output" || MainActivity.audioState == "duplex")
          if (actionKey in setOf("listening", "thinking", "idle")) {
           // Always actively apply the filtered neutral clip on entry. Leaving
           // selectedAnimation=-1 preserves the previous gesture's last bone pose,
           // which can leave both hands raised throughout the listening screen.
           selectedAnimation = when (actionKey) {
            "listening" -> findConversationListeningClip(neutralIdle)
            "thinking" -> findClip(listOf("gestic_thoughtful_01", "idle_nervous_01", "idle_look_around_02")).takeIf { it >= 0 } ?: neutralIdle
            else -> findIdleVariation(neutralIdle)
           }
          } else if (actionKey == "speaking" || (isSpeakingAction && !postureLocked && !isWalkingToActivity)) {
           // Add a brief authored conversational gesture during actual TTS output,
           // including when Ara is simultaneously doing a requested activity.
           // Keep walking and seated/lying actions intact; listening never enters here.
           val talkGesture = if (isSpeakingAction) findTalkingGestureClip() else -1
           val gestureWindow = activityElapsed % 5.2f
           selectedAnimation = if (talkGesture >= 0 && gestureWindow in 3.65f..4.55f) talkGesture else {
            if (actionKey == "speaking") neutralIdle else selectedAnimation
           }
          }
          // Never fall back to animation zero: it may be a permanent raised-hand pose.
          if (selectedAnimation < 0) selectedAnimation = neutralIdle
          if (selectedAnimation >= 0) {
           val duration = animator.getAnimationDuration(selectedAnimation).coerceAtLeast(0.05f)
           val isHeldPosture = actionKey in setOf("sitting", "relaxing", "reading", "lying_down", "sleeping")
           // Start each newly selected authored clip at its first frame rather
           // than entering it midway through the global activity clock.
           if (selectedAnimation != lastAppliedAnimation) {
            if (lastAppliedAnimation >= 0) {
             previousAnimation = lastAppliedAnimation
             previousAnimationStartSeconds = (activityElapsed - animationClipStartSeconds).coerceAtLeast(0f)
             crossFadeStartSeconds = activityElapsed
            } else {
             previousAnimation = -1
            }
            lastAppliedAnimation = selectedAnimation
            animationClipStartSeconds = activityElapsed
            Log.d("RacterAI", "Animation clip started: " + animator.getAnimationName(selectedAnimation))
           }
           val clipElapsed = (activityElapsed - animationClipStartSeconds).coerceAtLeast(0f)
           // Held postures settle into their final pose; cyclic actions loop
           // from the start of this specific clip.
           val elapsed = if (isHeldPosture) {
            clipElapsed.coerceAtMost((duration - 0.03f).coerceAtLeast(0f))
           } else {
            clipElapsed % duration
           }
           animator.applyAnimation(selectedAnimation, elapsed)
           // Blend the previous pose into the new clip with eased timing.
           if (previousAnimation >= 0) {
            val fadeElapsed = (activityElapsed - crossFadeStartSeconds).coerceAtLeast(0f)
            val fadeProgress = (fadeElapsed / 0.42f).coerceIn(0f, 1f)
            val easedFade = fadeProgress * fadeProgress * (3f - 2f * fadeProgress)
            val previousDuration = animator.getAnimationDuration(previousAnimation).coerceAtLeast(0.05f)
            val previousTime = (previousAnimationStartSeconds + fadeElapsed).coerceAtMost((previousDuration - 0.01f).coerceAtLeast(0f))
            animator.applyCrossFade(previousAnimation, previousTime, easedFade)
            if (fadeProgress >= 1f) previousAnimation = -1
           }
          }
          // Tiny breathing-like motion while standing and engaged. It is
          // disabled during walking and held postures to protect alignment.
          val motion = homeAvatarMotion
          if (motion != null && !isWalkingToActivity && !postureLocked &&
              actionKey in setOf("idle", "listening", "thinking", "speaking", "teasing", "playful")) {
           val breath = kotlin.math.sin(activityElapsed * (2.0 * Math.PI * 0.24)).toFloat() * 0.0018f +
            kotlin.math.sin(activityElapsed * (2.0 * Math.PI * 0.48)).toFloat() * 0.00035f
           val breathingTransform = motion.baseTransform.copyOf()
           breathingTransform[13] += breath
           viewer.engine.transformManager.setTransform(motion.rootInstance, breathingTransform)
          }
          // Subtle procedural head attention layered over the authored body clip.
          // Apply to the discovered head/neck joint only; never rotate the avatar root.
          // The pose is recalculated from the animator's current joint transform each frame,
          // preventing cumulative rotation drift.
          if (headEntity != 0 && !isWalkingToActivity &&
              actionKey in setOf("idle", "listening", "thinking", "speaking", "teasing", "playful", "winking")) {
           val headManager = viewer.engine.transformManager
           val headInstance = headManager.getInstance(headEntity)
           if (headInstance != 0) {
            val headTransform = headManager.getTransform(headInstance, FloatArray(16))
            val attentionTime = activityElapsed.toDouble()
            val listening = actionKey == "listening"
            val thinking = actionKey == "thinking"
            val speaking = actionKey == "speaking" || isSpeakingAction
            val yaw = (kotlin.math.sin(attentionTime * 0.73) * 0.035 +
             kotlin.math.sin(attentionTime * 0.29 + 1.4) * 0.018 +
             if (thinking) 0.055 else 0.0).toFloat()
            val pitch = (kotlin.math.sin(attentionTime * 0.51 + 0.8) * 0.018 +
             if (listening) -0.035 else if (speaking) 0.012 else 0.0).toFloat()
            val cy = kotlin.math.cos(yaw); val sy = kotlin.math.sin(yaw)
            val cx = kotlin.math.cos(pitch); val sx = kotlin.math.sin(pitch)
            // R = yaw(Y) * pitch(X), multiplied into the joint's existing basis.
            val r00 = cy; val r01 = sy * sx; val r02 = sy * cx
            val r10 = 0f; val r11 = cx; val r12 = -sx
            val r20 = -sy; val r21 = cy * sx; val r22 = cy * cx
            for (column in 0..2) {
             val offset = column * 4
             val x = headTransform[offset]
             val y = headTransform[offset + 1]
             val z = headTransform[offset + 2]
             headTransform[offset] = r00 * x + r01 * y + r02 * z
             headTransform[offset + 1] = r10 * x + r11 * y + r12 * z
             headTransform[offset + 2] = r20 * x + r21 * y + r22 * z
            }
            headManager.setTransform(headInstance, headTransform)
           }
          }
          // Eye contact: use only named left/right eye skin joints discovered in Ara's GLB.
          // The tiny independent offsets follow the conversation state and never alter the root/camera.
          if (eyeJointEntities.isNotEmpty() && !isWalkingToActivity &&
              actionKey in setOf("idle", "listening", "thinking", "speaking", "teasing", "playful", "winking")) {
           val eyeManager = viewer.engine.transformManager
           val gazeTime = activityElapsed.toDouble()
           // Slow eye-contact drift plus brief, smooth side glances. Keep the
           // angles small enough to stay inside the eye sockets and avoid jitter.
           val gazeX = (kotlin.math.sin(gazeTime * 0.34 + 0.7) * 0.040 +
            kotlin.math.sin(gazeTime * 1.17 + 1.9) * 0.010 +
            if (actionKey == "listening") 0.012 else 0.0).toFloat()
           val gazeY = (kotlin.math.sin(gazeTime * 0.47 + 0.3) * 0.026 +
            if (actionKey == "thinking") 0.012 else 0.0).toFloat()
           val cy = kotlin.math.cos(gazeY); val sy = kotlin.math.sin(gazeY)
           val cx = kotlin.math.cos(gazeX); val sx = kotlin.math.sin(gazeX)
           val r00 = cy; val r01 = sy * sx; val r02 = sy * cx
           val r10 = 0f; val r11 = cx; val r12 = -sx
           val r20 = -sy; val r21 = cy * sx; val r22 = cy * cx
           eyeJointEntities.forEach { eyeEntity ->
            val eyeInstance = eyeManager.getInstance(eyeEntity)
            if (eyeInstance != 0) {
             val eyeTransform = eyeManager.getTransform(eyeInstance, FloatArray(16))
             for (column in 0..2) {
              val offset = column * 4
              val x = eyeTransform[offset]
              val y = eyeTransform[offset + 1]
              val z = eyeTransform[offset + 2]
              eyeTransform[offset] = r00 * x + r01 * y + r02 * z
              eyeTransform[offset + 1] = r10 * x + r11 * y + r12 * z
              eyeTransform[offset + 2] = r20 * x + r21 * y + r22 * z
             }
             eyeManager.setTransform(eyeInstance, eyeTransform)
            }
           }
          }
          animator.updateBoneMatrices()
        }
        // Cinematic third-person follow camera. Keep the established close-up
        // while Ara speaks; during activities use the full-body wide shot and
        // smoothly track her moving root, with a subtle elevated trailing view.
        val isSpeakingNow = currentActivity.startsWith("speaking", ignoreCase = true) ||
         (MainActivity.audioState == "output" || MainActivity.audioState == "duplex")
        if (isSpeakingNow && !wasSpeaking) speechStartNanos = frameTimeNanos
        if (!isSpeakingNow) speechStartNanos = 0L
        wasSpeaking = isSpeakingNow
        // Use identical world-independent camera framing in every 3D environment:
        // face-and-shoulders close-up while speaking, full-body wide view otherwise.
        val wantsCallClose = isSpeakingNow
        val wantsCloseCamera = false
        // Keep the camera target locked to the character anchor every frame.
        // This prevents drift during animation and keeps Ara near the center
        // while the homely lobby remains visible around her.
        cameraFollowLastNanos = frameTimeNanos
        // Character motion is currently anchored at the lobby center; if root
        // motion is introduced later, apply its exact offset to camera and target.
        cameraFollowX = 0f
        cameraFollowY = 0f
        cameraFollowZ = 0f
        if (wantsCloseCamera != lastCameraClose || wantsCallClose != lastCameraCallClose) {
         val currentEye = camera.getPosition(null)
         val currentForward = camera.getForwardVector(null)
         // Remove the current follow offset before starting a new framing transition.
         cameraFromEye = doubleArrayOf(
          currentEye[0].toDouble() - cameraFollowX,
          currentEye[1].toDouble() - cameraFollowY,
          currentEye[2].toDouble() - cameraFollowZ
         )
         cameraFromCenter = doubleArrayOf(
          currentEye[0].toDouble() + currentForward[0].toDouble() - cameraFollowX,
          currentEye[1].toDouble() + currentForward[1].toDouble() - cameraFollowY,
          currentEye[2].toDouble() + currentForward[2].toDouble() - cameraFollowZ
         )
         cameraToEye = when {
          wantsCallClose -> callCloseEye.copyOf()
          wantsCloseCamera -> closeEye.copyOf()
          else -> wideEye.copyOf()
         }
         cameraToCenter = when {
          wantsCallClose -> callCloseCenter.copyOf()
          wantsCloseCamera -> closeCenter.copyOf()
          else -> wideCenter.copyOf()
         }
         cameraTransitionStartNanos = frameTimeNanos
         cameraTransitionActive = true
         lastCameraClose = wantsCloseCamera
         lastCameraCallClose = wantsCallClose
        }
        var frameEye = if (cameraTransitionActive) {
         val linear = ((frameTimeNanos - cameraTransitionStartNanos) / 650_000_000.0).toFloat().coerceIn(0f, 1f)
         val eased = linear * linear * (3f - 2f * linear)
         val eye = DoubleArray(3) { i -> cameraFromEye[i] + (cameraToEye[i] - cameraFromEye[i]) * eased }
         val center = DoubleArray(3) { i -> cameraFromCenter[i] + (cameraToCenter[i] - cameraFromCenter[i]) * eased }
         if (linear >= 1f) cameraTransitionActive = false
         Pair(eye, center)
        } else Pair(
         when {
          lastCameraCallClose -> callCloseEye.copyOf()
          lastCameraClose -> closeEye.copyOf()
          else -> wideEye.copyOf()
         },
         when {
          lastCameraCallClose -> callCloseCenter.copyOf()
          lastCameraClose -> closeCenter.copyOf()
          else -> wideCenter.copyOf()
         }
        )
        val eye = frameEye.first
        val center = frameEye.second
        // Translate both camera and look-at target together so Ara stays framed
        // while walking between rooms; the gentle follow easing avoids jitter.
        eye[0] += cameraFollowX.toDouble()
        eye[1] += cameraFollowY.toDouble()
        eye[2] += cameraFollowZ.toDouble()
        center[0] += cameraFollowX.toDouble()
        center[1] += cameraFollowY.toDouble()
        center[2] += cameraFollowZ.toDouble()
        camera.lookAt(
         eye[0], eye[1], eye[2],
         center[0], center[1], center[2],
         cameraUp[0].toDouble(), cameraUp[1].toDouble(), cameraUp[2].toDouble()
        )
        applyFacialMorphs(viewer.engine, facialMorphHandles, currentActivity, frameTimeNanos)
        viewer.render(frameTimeNanos)
       } catch (renderError: Throwable) {
        if (!renderFailureLogged) {
         renderFailureLogged = true
         Log.e("RacterAI", "Filament render frame failed", renderError)
        }
       }
       if (surface.isAttachedToWindow) choreographer.postFrameCallback(this)
      }
     }

     surface.tag = FilamentRenderHandle(viewer, frame)
     surface.setOnTouchListener(viewer)
     surface.post { if (surface.isAttachedToWindow) choreographer.postFrameCallback(frame) }
    } catch (error: Throwable) {
      // ModelViewer 1.70 disposes native resources when its SurfaceView detaches.
     modelLoaded = false
     modelError = error.message ?: error.javaClass.simpleName
     Log.e("RacterAI", "Filament renderer initialization failed", error)
    }
    surface
   },
   onRelease = { releasedView: android.view.SurfaceView ->
    val handle = releasedView.tag as? FilamentRenderHandle
    if (handle != null) {
     android.view.Choreographer.getInstance().removeFrameCallback(handle.frameCallback)
    }
    releasedView.tag = null
   }
  )

  if (!modelLoaded) Column(
   Modifier.align(Alignment.Center).padding(24.dp),
   horizontalAlignment = Alignment.CenterHorizontally
  ) {
   Box(Modifier.size(150.dp).clip(CircleShape).background(Color(0xFF293447)), contentAlignment = Alignment.Center) {
    Icon(Icons.Default.Face3, null, tint = Accent, modifier = Modifier.size(92.dp))
   }
   Spacer(Modifier.height(18.dp))
   Text(if (modelError == null) "Ara 3D model loading…" else "Ara 3D load failed", color = Color.White, fontWeight = FontWeight.SemiBold)
   Text(modelError ?: "Please wait while Filament loads the character.", color = Color.LightGray, fontSize = 11.sp)
  }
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