package com.racterai.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.webkit.WebView
import android.webkit.WebViewClient
import android.content.pm.PackageManager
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
import androidx.lifecycle.LifecycleOwner
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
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
            if (restored.isEmpty()) add(ChatMessage("नमस्ते! मैं प्रिया हूँ। 💜 आज आप किस बारे में बात करना चाहेंगे?", false))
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
                tts.setLanguage(Locale.getDefault())
            }
        }
    }
    DisposableEffect(tts) {
        onDispose { tts.stop(); tts.shutdown() }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!spoken.isNullOrBlank()) draft = spoken
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) showVideoCall = true
        else error = "Video Call के लिए Camera permission ज़रूरी है।"
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "प्रिया से बोलकर बात करें")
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
                            Priya3DAvatar(Modifier.size(48.dp), isSpeaking = priyaSpeaking)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("RacterAI", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                Text("Priya • AI Companion", color = Muted, fontSize = 11.sp)
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) showVideoCall = true
                            else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }) { Icon(Icons.Default.Videocam, contentDescription = "Video call", tint = Violet) }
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
                                        if (draft.isEmpty()) Text("प्रिया से कुछ पूछें...", color = Muted, fontSize = 14.sp)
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
                                    putExtra(RecognizerIntent.EXTRA_PROMPT, "प्रिया से बोलकर बात करें")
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
                                            if (voiceReplies && ttsReady) tts.speak(answer, TextToSpeech.QUEUE_FLUSH, null, "racter_reply")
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
                CameraCallScreen(isSpeaking = priyaSpeaking, onEndCall = { showVideoCall = false })
            } else {
            Column(Modifier.fillMaxSize().padding(padding)) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Priya3DAvatar(Modifier.fillMaxWidth().height(190.dp), isSpeaking = priyaSpeaking)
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
                            Text("प्रिया जवाब लिख रही हैं...", color = Muted, fontSize = 12.sp)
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
fun CameraCallScreen(isSpeaking: Boolean = false, onEndCall: () -> Unit) {
    val context = LocalContext.current
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    var cameraError by remember { mutableStateOf("") }
    LaunchedEffect(previewView) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                provider.unbindAll()
                provider.bindToLifecycle(context as LifecycleOwner, CameraSelector.DEFAULT_FRONT_CAMERA, preview)
            } catch (e: Exception) { cameraError = "Camera शुरू नहीं हो पाया" }
        }, ContextCompat.getMainExecutor(context))
    }
    Box(Modifier.fillMaxSize().background(Ink)) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        Column(Modifier.align(Alignment.TopCenter).padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Priya3DAvatar(Modifier.size(190.dp), isSpeaking = isSpeaking)
            Spacer(Modifier.height(8.dp))
            Text("Priya", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(if (isSpeaking) "प्रिया बोल रही हैं..." else "AI Video Call", color = if (isSpeaking) Color(0xFFD2C8FF) else Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
        }
        if (cameraError.isNotBlank()) Text(cameraError, color = Color.White, modifier = Modifier.align(Alignment.Center))
        FilledIconButton(onClick = onEndCall, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp).size(68.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFE5484D))) {
            Icon(Icons.Default.CallEnd, contentDescription = "End call", tint = Color.White)
        }
    }
}

@Composable
fun Priya3DAvatar(modifier: Modifier = Modifier, isSpeaking: Boolean = false) {
    val pulse = rememberInfiniteTransition(label = "priya_voice_pulse")
    val glowAlpha by pulse.animateFloat(
        initialValue = 0.22f, targetValue = 0.9f,
        animationSpec = infiniteRepeatable(tween(620), RepeatMode.Reverse),
        label = "priya_voice_glow"
    )
    var modelLoaded by remember { mutableStateOf(false) }
    var modelFailed by remember { mutableStateOf(false) }
    var facialSupport by remember { mutableStateOf(false) }
    val html = remember {
        """
        <!doctype html>
        <html><head>
          <meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1">
          <style>
            html,body { margin:0;width:100%;height:100%;overflow:hidden;background:transparent; }
            canvas { width:100%;height:100%;display:block;outline:none; }
          </style>
          <script type="importmap">
          {"imports":{
            "three":"https://cdn.jsdelivr.net/npm/three@0.180.0/build/three.module.js",
            "three/addons/":"https://cdn.jsdelivr.net/npm/three@0.180.0/examples/jsm/",
            "@pixiv/three-vrm":"https://cdn.jsdelivr.net/npm/@pixiv/three-vrm@3/lib/three-vrm.module.min.js"
          }}
          </script>
        </head><body>
          <canvas id="avatar"></canvas>
          <script type="module">
            import * as THREE from 'three';
            import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js';
            import { VRMLoaderPlugin, VRMUtils } from '@pixiv/three-vrm';

            const canvas = document.getElementById('avatar');
            const renderer = new THREE.WebGLRenderer({canvas, alpha:true, antialias:true});
            renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.7));
            renderer.setSize(window.innerWidth, window.innerHeight, false);
            renderer.outputColorSpace = THREE.SRGBColorSpace;
            renderer.setClearColor(0x000000, 0);
            const scene = new THREE.Scene();
            const camera = new THREE.PerspectiveCamera(27, window.innerWidth/window.innerHeight, 0.1, 100);
            camera.position.set(0, 1.35, 3.15);
            camera.lookAt(0, 1.15, 0);
            scene.add(new THREE.HemisphereLight(0xffffff, 0x777799, 2.0));
            const key = new THREE.DirectionalLight(0xffffff, 2.3);
            key.position.set(1, 2, 3); scene.add(key);
            const fill = new THREE.DirectionalLight(0xb9aaff, 1.0);
            fill.position.set(-2, 1, -1); scene.add(fill);

            let vrm = null;
            let speaking = false;
            let elapsed = 0;
            let blinkAt = 2.5 + Math.random() * 2;
            let blink = 0;
            let gestureUntil = 0;
            let gestureType = 'idle';
            let baseHead = null, leftArm = null, rightArm = null;
            const loader = new GLTFLoader();
            loader.register(parser => new VRMLoaderPlugin(parser));
            loader.load(
              'https://raw.githubusercontent.com/madjin/vrm-samples/master/vroid/stable/AvatarSample_A.vrm',
              gltf => {
                vrm = gltf.userData.vrm;
                VRMUtils.removeUnnecessaryVertices(gltf.scene);
                VRMUtils.combineSkeletons(gltf.scene);
                scene.add(vrm.scene);

                // Give Priya a consistent black hairstyle by darkening VRM hair materials.
                vrm.scene.traverse(object => {
                  if (!object.isMesh || !object.material) return;
                  const materials = Array.isArray(object.material) ? object.material : [object.material];
                  materials.forEach(material => {
                    const label = ((material.name || '') + ' ' + (object.name || '')).toLowerCase();
                    if (/hair|kami|髪/.test(label) && material.color) {
                      material.color.set('#100d16');
                      material.needsUpdate = true;
                    }
                  });
                });

                // Add a modest, floor-length violet gown silhouette over the sample outfit.
                // It is a lightweight visual overlay; the original VRM remains the rigged avatar.
                const gownMaterial = new THREE.MeshStandardMaterial({
                  color: 0x39245f, roughness: 0.72, metalness: 0.04,
                  side: THREE.DoubleSide
                });
                const gownProfile = [
                  new THREE.Vector2(0.19, 0.02),
                  new THREE.Vector2(0.20, 0.18),
                  new THREE.Vector2(0.22, 0.42),
                  new THREE.Vector2(0.30, 0.68),
                  new THREE.Vector2(0.43, 0.92),
                  new THREE.Vector2(0.52, 1.08)
                ];
                const gown = new THREE.Mesh(new THREE.LatheGeometry(gownProfile, 48), gownMaterial);
                gown.position.set(0, 0.02, -0.015);
                gown.scale.set(1, 1, 0.72);
                gown.name = 'PriyaFloorLengthGown';
                vrm.scene.add(gown);

                vrm.scene.rotation.y = Math.PI;
                vrm.scene.position.y = -0.02;
                baseHead = vrm.humanoid.getNormalizedBoneNode('head');
                leftArm = vrm.humanoid.getNormalizedBoneNode('leftUpperArm');
                rightArm = vrm.humanoid.getNormalizedBoneNode('rightUpperArm');
                const manager = vrm.expressionManager;
                if (manager) {
                  manager.setValue('happy', 0.12);
                  window.PriyaBridge?.onFacialSupport(true);
                } else {
                  window.PriyaBridge?.onFacialSupport(false);
                }
                window.PriyaBridge?.onModelLoaded();
              },
              undefined,
              error => { console.error(error); window.PriyaBridge?.onModelError(); }
            );

            window.setPriyaSpeaking = value => { speaking = !!value; };
            function resize() {
              const w = window.innerWidth, h = window.innerHeight;
              renderer.setSize(w, h, false);
              camera.aspect = w/h; camera.updateProjectionMatrix();
            }
            window.addEventListener('resize', resize);

            const clock = new THREE.Clock();
            function animate() {
              requestAnimationFrame(animate);
              const dt = Math.min(clock.getDelta(), 0.05);
              elapsed += dt;
              if (vrm) {
                const manager = vrm.expressionManager;
                if (manager) {
                  const mouth = speaking ? (0.22 + Math.abs(Math.sin(elapsed * 10.5)) * 0.58) : 0;
                  manager.setValue('aa', mouth);
                  manager.setValue('ih', speaking ? Math.abs(Math.sin(elapsed * 7.3)) * 0.18 : 0);
                  manager.setValue('happy', speaking ? 0.28 : 0.12);
                  if (elapsed > blinkAt) {
                    blink = 1;
                    blinkAt = elapsed + 2.8 + Math.random() * 3.5;
                  }
                  if (blink > 0) {
                    manager.setValue('blink', blink);
                    blink = Math.max(0, blink - dt * 7);
                  } else manager.setValue('blink', 0);
                }
                if (baseHead) {
                  baseHead.rotation.z = Math.sin(elapsed * 0.75) * 0.025;
                  baseHead.rotation.y = Math.sin(elapsed * 0.42) * 0.045;
                  baseHead.rotation.x = speaking ? Math.sin(elapsed * 2.1) * 0.025 : 0;
                }
                // Gentle idle movement; occasional friendly wave while speaking.
                if (leftArm && rightArm) {
                  const wave = speaking ? Math.max(0, Math.sin(elapsed * 1.25)) * 0.12 : 0;
                  leftArm.rotation.z = 0.08 + wave;
                  rightArm.rotation.z = -0.08 - wave * 0.35;
                }
                vrm.update(dt);
              }
              renderer.render(scene, camera);
            }
            animate();
          </script>
        </body></html>
        """.trimIndent()
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    addJavascriptInterface(object {
                        @android.webkit.JavascriptInterface
                        fun onModelLoaded() { post { modelLoaded = true; modelFailed = false } }
                        @android.webkit.JavascriptInterface
                        fun onFacialSupport(supported: Boolean) { post { facialSupport = supported } }
                        @android.webkit.JavascriptInterface
                        fun onModelError() { post { modelFailed = true; modelLoaded = false } }
                    }, "PriyaBridge")
                    webViewClient = object : WebViewClient() {
                        override fun onReceivedError(
                            view: WebView?, request: android.webkit.WebResourceRequest?,
                            error: android.webkit.WebResourceError?
                        ) {
                            if (request?.isForMainFrame == true) modelFailed = true
                        }
                    }
                    loadDataWithBaseURL("https://racterai.app/", html, "text/html", "UTF-8", null)
                }
            },
            update = { view ->
                view.evaluateJavascript("if (window.setPriyaSpeaking) window.setPriyaSpeaking($isSpeaking);", null)
            }
        )
        if (!modelLoaded && !modelFailed) {
            CircularProgressIndicator(Modifier.size(24.dp), color = Violet, strokeWidth = 2.dp)
        }
        if (modelFailed) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.CloudOff, contentDescription = null, tint = Muted)
                Spacer(Modifier.height(5.dp))
                Text("3D मॉडल लोड नहीं हुआ", color = Muted, fontSize = 11.sp)
            }
        } else if (modelLoaded && !facialSupport) {
            Text("इस मॉडल के facial expressions उपलब्ध नहीं हैं", color = Muted, fontSize = 9.sp)
        }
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
        messageArray.put(JSONObject().put("role", "system").put("content", "You are Priya, a warm, affectionate, playful and respectful AI companion. Reply naturally in the user\u0027s language, especially Hindi. Be lightly teasing and witty when appropriate, use gentle humor and caring homely conversation (tea, cooking, daily routines, relaxing, checking in), but never claim to physically perform real-world activities. Keep replies natural and not overly flirty. Match the user\u0027s mood."))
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
