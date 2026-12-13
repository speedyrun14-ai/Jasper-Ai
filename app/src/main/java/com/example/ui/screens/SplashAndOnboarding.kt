package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.JasperApplication
import com.example.R
import com.example.core.DeviceCapabilityChecker
import com.example.core.DeviceCapabilityReport
import com.example.core.warmUpOrRefreshAppCheckToken
import com.example.data.local.DeviceQwenDownloadPrefs
import com.example.intelligence.CatalogModelSpec
import com.example.intelligence.LocalModelManager
import com.example.intelligence.ModelDownloadProgress
import com.example.intelligence.ModelDownloadState
import com.example.notifications.JasperNotificationHelper
import com.example.ui.components.JasperOrbAvatar
import com.example.ui.components.LiquidGlassBrandPill
import com.example.ui.components.LiquidGlassSurface
import com.example.ui.components.ObsidianTexturedBackground
import com.example.ui.screens.settings.LiquidGlassToggleSwitch
import com.example.ui.theme.JasperAccent
import com.example.ui.theme.JasperError
import com.example.ui.theme.JasperErrorContainer
import com.example.ui.theme.JasperOnCrimson
import com.example.ui.theme.JasperOnPrimary
import com.example.ui.theme.JasperOutline
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperSplashBackground
import com.example.ui.theme.JasperSuccess
import com.example.ui.theme.JasperSuccessContainer
import com.example.ui.theme.JasperSurfaceContainerHigh
import com.example.ui.theme.JasperSurfaceContainerHighest
import com.example.ui.theme.JasperSurfaceContainerLow
import com.example.ui.theme.JasperTextPrimary
import com.example.ui.theme.JasperTextSecondary
import com.example.ui.theme.JasperWarning
import com.example.ui.theme.JasperWarningContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

// Unified Pure White #FFFFFF across themes.xml launch window, Compose backdrop, and MP4 background
private val SplashBackdropColor = JasperSplashBackground

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun JasperSplashScreen(onFinished: () -> Unit) {
    val context = LocalContext.current
    val latestOnFinished by rememberUpdatedState(onFinished)

    var initError by remember { mutableStateOf<String?>(null) }
    var retryNonce by remember { mutableIntStateOf(0) }
    var videoCompleted by remember(retryNonce) { mutableStateOf(false) }

    LaunchedEffect(retryNonce) {
        initError = null
        videoCompleted = false

        // Safety watchdog ensures splash never stalls if a headless/low-end decoder omits completion callbacks
        val watchdog = launch {
            delay(3800L)
            videoCompleted = true
        }

        val firebaseReady = withContext(Dispatchers.IO) {
            runCatching {
                if (com.google.firebase.FirebaseApp.getApps(context).isEmpty()) {
                    com.google.firebase.FirebaseApp.initializeApp(context)
                }
                com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
            }
        }
        if (firebaseReady.isFailure) {
            watchdog.cancel()
            initError = "Jasper couldn't finish starting up. Please try again."
            return@LaunchedEffect
        }

        val app = context.applicationContext as? JasperApplication
        launch(Dispatchers.IO) {
            val isOnline = runCatching { app?.networkMonitor?.checkCurrentlyOnline() ?: true }.getOrDefault(true)
            if (isOnline) {
                runCatching { warmUpOrRefreshAppCheckToken(forceRefresh = false) }
            }
        }

        snapshotFlow { videoCompleted }.first { it }
        watchdog.cancel()
        latestOnFinished()
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(SplashBackdropColor)
            .testTag("jasper_loading_screen"),
        contentAlignment = Alignment.Center
    ) {
        if (initError != null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .safeDrawingPadding()
                    .widthIn(max = 320.dp)
                    .padding(horizontal = 32.dp)
            ) {
                Text(
                    text = initError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = JasperError,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = { retryNonce++ },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF131315),
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("splash_retry_button")
                ) {
                    Text("Retry")
                }
            }
        } else {
            val videoAspect = 16f / 9f
            val horizontalCapped = minOf(maxWidth, 720.dp)
            val widthFromHeight = maxHeight * videoAspect
            val videoWidth = minOf(horizontalCapped, widthFromHeight)
            val videoHeight = videoWidth / videoAspect

            SplashVideoSurface(
                replayKey = retryNonce,
                onPlaybackFinished = { videoCompleted = true },
                modifier = Modifier
                    .size(width = videoWidth, height = videoHeight)
                    .testTag("splash_video_surface")
            )
        }
    }
}

@Composable
private fun SplashVideoSurface(
    replayKey: Int,
    onPlaybackFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnPlaybackFinished by rememberUpdatedState(onPlaybackFinished)

    var firstFrameRendered by remember(replayKey) { mutableStateOf(false) }

    val controller = remember(replayKey) {
        SplashVideoController(
            context = context.applicationContext,
            onFirstFrame = { firstFrameRendered = true },
            onCompletedOrFailed = { latestOnPlaybackFinished() }
        )
    }

    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> controller.onHostResumed()
                Lifecycle.Event.ON_PAUSE -> controller.onHostPaused()
                Lifecycle.Event.ON_DESTROY -> controller.release()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller.release()
        }
    }

    Box(
        modifier = modifier
            .background(SplashBackdropColor)
            .drawWithContent {
                drawContent()
                val edgeX = size.width * 0.06f
                val edgeY = size.height * 0.06f
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(SplashBackdropColor, Color.Transparent),
                        startX = 0f,
                        endX = edgeX
                    ),
                    size = Size(edgeX, size.height)
                )
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, SplashBackdropColor),
                        startX = size.width - edgeX,
                        endX = size.width
                    ),
                    topLeft = Offset(size.width - edgeX, 0f),
                    size = Size(edgeX, size.height)
                )
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(SplashBackdropColor, Color.Transparent),
                        startY = 0f,
                        endY = edgeY
                    ),
                    size = Size(size.width, edgeY)
                )
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Transparent, SplashBackdropColor),
                        startY = size.height - edgeY,
                        endY = size.height
                    ),
                    topLeft = Offset(0f, size.height - edgeY),
                    size = Size(size.width, edgeY)
                )
            }
    ) {
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    isOpaque = true
                    surfaceTextureListener = controller.surfaceListener
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        AnimatedVisibility(
            visible = !firstFrameRendered,
            exit = fadeOut(animationSpec = tween(durationMillis = 80))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(SplashBackdropColor)
            )
        }
    }
}

private class SplashVideoController(
    private val context: Context,
    private val onFirstFrame: () -> Unit,
    private val onCompletedOrFailed: () -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val mediaExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "JasperSplashVideo").apply { isDaemon = true }
    }
    private val surfaceAttached = AtomicBoolean(false)

    // Mutated strictly on mediaExecutor
    private var mediaPlayer: MediaPlayer? = null
    private var surface: Surface? = null

    @Volatile private var isPrepared = false
    @Volatile private var isResumed = true
    @Volatile private var isCompleted = false
    @Volatile private var isReleased = false
    @Volatile private var firstFrameNotified = false

    val surfaceListener = object : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
            surfaceAttached.set(true)
            runCatching {
                mediaExecutor.execute {
                    attachSurfaceAndPrepareOnExecutor(surfaceTexture)
                }
            }.onFailure {
                notifyDone()
            }
        }

        override fun onSurfaceTextureSizeChanged(surfaceTexture: SurfaceTexture, width: Int, height: Int) = Unit

        override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
            isReleased = true
            isPrepared = false
            val scheduled = runCatching {
                mediaExecutor.execute {
                    releaseMediaOnExecutor()
                    runCatching { surfaceTexture.release() }
                    mediaExecutor.shutdown()
                }
            }.isSuccess
            if (!scheduled) {
                runCatching { surfaceTexture.release() }
            }
            return false
        }

        override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) {
            if (!firstFrameNotified && isPrepared) {
                notifyFirstFrame()
            }
        }
    }

    private fun notifyFirstFrame() {
        if (!firstFrameNotified) {
            firstFrameNotified = true
            if (Looper.myLooper() == Looper.getMainLooper()) {
                onFirstFrame()
            } else {
                mainHandler.post { onFirstFrame() }
            }
        }
    }

    private fun attachSurfaceAndPrepareOnExecutor(surfaceTexture: SurfaceTexture) {
        if (isReleased || mediaPlayer != null) return

        val player = MediaPlayer()
        val videoSurface = Surface(surfaceTexture)
        mediaPlayer = player
        surface = videoSurface

        try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .build()
            )
            player.setSurface(videoSurface)
            player.isLooping = false
            player.setVolume(0f, 0f)

            val afd = context.resources.openRawResourceFd(R.raw.jasper_splash_animation)
            afd.use { descriptor ->
                player.setDataSource(descriptor.fileDescriptor, descriptor.startOffset, descriptor.length)
            }

            player.setOnPreparedListener { mp ->
                if (isReleased) return@setOnPreparedListener
                isPrepared = true
                if (isResumed && !isCompleted) {
                    runCatching {
                        mediaExecutor.execute {
                            if (!isReleased && isPrepared && isResumed && !isCompleted) {
                                runCatching { mp.start() }.onFailure { notifyDone() }
                            }
                        }
                    }.onFailure { notifyDone() }
                }
            }
            player.setOnInfoListener { _, what, _ ->
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    notifyFirstFrame()
                    true
                } else {
                    false
                }
            }
            player.setOnCompletionListener {
                notifyFirstFrame()
                notifyDone()
            }
            player.setOnErrorListener { _, _, _ ->
                notifyDone()
                true
            }
            player.prepareAsync()
        } catch (_: Throwable) {
            releaseMediaOnExecutor()
            notifyDone()
        }
    }

    fun onHostResumed() {
        isResumed = true
        if (isReleased || mediaExecutor.isShutdown) return
        runCatching {
            mediaExecutor.execute {
                val mp = mediaPlayer ?: return@execute
                if (!isReleased && isPrepared && !isCompleted && !mp.isPlaying) {
                    runCatching { mp.start() }.onFailure { notifyDone() }
                }
            }
        }
    }

    fun onHostPaused() {
        isResumed = false
        if (isReleased || mediaExecutor.isShutdown) return
        runCatching {
            mediaExecutor.execute {
                val mp = mediaPlayer ?: return@execute
                if (!isReleased && isPrepared && mp.isPlaying) {
                    runCatching { mp.pause() }
                }
            }
        }
    }

    private fun notifyDone() {
        if (!isCompleted) {
            isCompleted = true
            if (Looper.myLooper() == Looper.getMainLooper()) {
                onCompletedOrFailed()
            } else {
                mainHandler.post { onCompletedOrFailed() }
            }
        }
    }

    fun release() {
        if (isReleased) return
        isReleased = true
        isPrepared = false
        runCatching {
            mediaExecutor.execute {
                releaseMediaOnExecutor()
                if (!surfaceAttached.get()) {
                    mediaExecutor.shutdown()
                }
            }
        }
    }

    private fun releaseMediaOnExecutor() {
        val mp = mediaPlayer
        mediaPlayer = null
        if (mp != null) {
            runCatching {
                if (mp.isPlaying) mp.stop()
            }
            runCatching { mp.setSurface(null) }
            runCatching { mp.reset() }
            runCatching { mp.release() }
        }
        val surf = surface
        surface = null
        runCatching { surf?.release() }
    }
}

private enum class SetupStep {
    OFFLINE_AI,
    NOTIFICATIONS
}

@Composable
fun PostAuthSetupScreen(
    deviceQwenPrefs: DeviceQwenDownloadPrefs,
    downloadProgress: ModelDownloadProgress?,
    sharedModelReady: Boolean,
    permissionAskedOnce: Boolean = false,
    deviceCapabilities: DeviceCapabilityReport? = null,
    onStartAutoSetup: () -> Unit,
    onConfirmDownload: () -> Unit = {},
    onSkipDownload: () -> Unit = {},
    onToggleWifiOnly: (Boolean) -> Unit = {},
    onUseMobileData: () -> Unit,
    onPauseDownload: () -> Unit,
    onResumeOrRetryDownload: () -> Unit,
    onMarkNotificationPermissionAsked: () -> Unit = {},
    onRefreshNotificationSchedule: () -> Unit = {},
    onComplete: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var currentStep by rememberSaveable { mutableStateOf(SetupStep.OFFLINE_AI) }

    var systemNotificationsGranted by remember {
        mutableStateOf(JasperNotificationHelper.hasNotificationPermission(context))
    }
    var permanentlyDenied by remember { mutableStateOf(false) }

    val needsNotificationStep = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !systemNotificationsGranted

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onMarkNotificationPermissionAsked()
        val hasPermission = JasperNotificationHelper.hasNotificationPermission(context) || granted
        systemNotificationsGranted = hasPermission
        if (hasPermission) {
            permanentlyDenied = false
            onRefreshNotificationSchedule()
            onComplete()
        } else {
            val host = context.findActivity()
            val shouldShow = host?.shouldShowRequestPermissionRationale(
                Manifest.permission.POST_NOTIFICATIONS
            ) == true
            permanentlyDenied = !shouldShow
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nowGranted = JasperNotificationHelper.hasNotificationPermission(context)
                systemNotificationsGranted = nowGranted
                if (nowGranted) {
                    permanentlyDenied = false
                    onRefreshNotificationSchedule()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        onStartAutoSetup()
    }

    BackHandler(enabled = currentStep == SetupStep.NOTIFICATIONS) {
        currentStep = SetupStep.OFFLINE_AI
    }

    val effectiveState = when {
        sharedModelReady -> ModelDownloadState.READY
        downloadProgress != null -> downloadProgress.state
        else -> ModelDownloadState.fromWire(deviceQwenPrefs.status)
    }
    val catalog = LocalModelManager.defaultCuratedCatalog()
    val recommendedSpec = deviceCapabilities?.let { caps ->
        DeviceCapabilityChecker.selectBestCompatibleSpec(
            report = caps,
            specs = catalog,
            sizeMbOf = { it.sizeMb },
            minRamMbOf = { it.minRamMb },
            tierOrderOf = { it.tier.ordinal },
            displayNameOf = { it.displayName }
        )
    }
    val activeModelId = downloadProgress?.modelId?.ifBlank { deviceQwenPrefs.selectedModelId }
        ?: deviceQwenPrefs.selectedModelId
    val selectedSpec = catalog.firstOrNull { it.modelId == activeModelId }
        ?: recommendedSpec
        ?: catalog.firstOrNull()
    val specTotal = selectedSpec?.expectedSizeBytes ?: LocalModelManager.QWEN3_SIZE_BYTES
    val totalBytes = (downloadProgress?.totalBytes ?: deviceQwenPrefs.totalBytes)
        .takeIf { it > 0L } ?: specTotal
    val downloadedBytes = when (effectiveState) {
        ModelDownloadState.READY -> totalBytes
        else -> maxOf(downloadProgress?.bytesDownloaded ?: 0L, deviceQwenPrefs.downloadedBytes)
    }
    val fraction = (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    val percent = (fraction * 100f).toInt().coerceIn(0, 100)
    val downloadedMb = downloadedBytes / (1024L * 1024L)
    val totalMb = totalBytes / (1024L * 1024L)
    val speedMbPerSec = downloadProgress?.speedMbPerSec ?: 0f

    ObsidianTexturedBackground(
        ambientCenterYRatio = 0.20f,
        ambientPeakAlpha = 0.11f
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .testTag("post_auth_setup_screen")
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 540.dp)
                    .fillMaxSize()
                    .align(Alignment.Center)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        JasperOrbAvatar(size = 32.dp)
                        Spacer(Modifier.width(10.dp))
                        LiquidGlassBrandPill(text = "Jasper Setup")
                    }
                    if (needsNotificationStep) {
                        LiquidGlassSurface(
                            shape = CircleShape,
                            isPill = true
                        ) {
                            Text(
                                text = if (currentStep == SetupStep.OFFLINE_AI) "1 / 2" else "2 / 2",
                                style = MaterialTheme.typography.labelSmall,
                                color = JasperTextSecondary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(4.dp)
                            .background(JasperPrimary, RoundedCornerShape(4.dp))
                    )
                    if (needsNotificationStep) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(4.dp)
                                .background(
                                    if (currentStep == SetupStep.NOTIFICATIONS) JasperPrimary else JasperSurfaceContainerHigh,
                                    RoundedCornerShape(4.dp)
                                )
                        )
                    }
                }

                Spacer(Modifier.height(28.dp))

                AnimatedContent(
                    targetState = currentStep,
                    transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
                    label = "post_auth_setup_step"
                ) { step ->
                    when (step) {
                        SetupStep.OFFLINE_AI -> {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                LiquidGlassSurface(
                                    shape = CircleShape,
                                    isPill = true,
                                    modifier = Modifier
                                        .size(64.dp)
                                        .align(Alignment.CenterHorizontally)
                                ) {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Devices,
                                            contentDescription = null,
                                            tint = JasperPrimary,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                }

                                Text(
                                    text = if (effectiveState == ModelDownloadState.IDLE) "Optional Offline AI" else "Offline AI Setup",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = JasperTextPrimary,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    text = if (effectiveState == ModelDownloadState.IDLE) {
                                        "Download a local assistant for offline replies whenever you want, or start chatting online right away."
                                    } else {
                                        "Jasper matches your device and prepares offline answers so you can keep chatting even without internet."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = JasperTextSecondary,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                LiquidGlassSurface(
                                    shape = RoundedCornerShape(24.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(18.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        when (effectiveState) {
                                            ModelDownloadState.READY -> {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.CheckCircle,
                                                        contentDescription = null,
                                                        tint = JasperSuccess,
                                                        modifier = Modifier.size(22.dp)
                                                    )
                                                    Spacer(Modifier.width(10.dp))
                                                    Column {
                                                        Text(
                                                            text = "Offline AI is ready",
                                                            style = MaterialTheme.typography.titleSmall,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = JasperTextPrimary
                                                        )
                                                        Text(
                                                            text = "You can now ask questions anytime, online or offline.",
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = JasperTextSecondary
                                                        )
                                                    }
                                                }
                                            }

                                            ModelDownloadState.WAITING_FOR_WIFI -> {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Wifi,
                                                        contentDescription = null,
                                                        tint = JasperWarning,
                                                        modifier = Modifier.size(22.dp)
                                                    )
                                                    Spacer(Modifier.width(10.dp))
                                                    Column {
                                                        Text(
                                                            text = "Waiting for Wi-Fi connection",
                                                            style = MaterialTheme.typography.titleSmall,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = JasperTextPrimary
                                                        )
                                                        Text(
                                                            text = "Download (~$totalMb MB) will start automatically on Wi-Fi, or you can use mobile data now.",
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = JasperTextSecondary
                                                        )
                                                    }
                                                }
                                                if (downloadedBytes > 0L) {
                                                    LinearProgressIndicator(
                                                        progress = { fraction },
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .height(6.dp)
                                                            .testTag("setup_download_progress"),
                                                        color = JasperWarning,
                                                        trackColor = JasperSurfaceContainerHighest
                                                    )
                                                    Text(
                                                        text = "$percent% • $downloadedMb / $totalMb MB",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = JasperTextSecondary
                                                    )
                                                }
                                                Button(
                                                    onClick = onUseMobileData,
                                                    shape = CircleShape,
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = JasperPrimary,
                                                        contentColor = JasperOnPrimary
                                                    ),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .defaultMinSize(minHeight = 48.dp)
                                                        .testTag("setup_use_mobile_data_button")
                                                ) {
                                                    Icon(Icons.Outlined.CloudDownload, null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(8.dp))
                                                    Text("Download on Mobile Data")
                                                }
                                            }

                                            ModelDownloadState.DOWNLOADING,
                                            ModelDownloadState.VERIFYING,
                                            ModelDownloadState.VALIDATING -> {
                                                val statusHeadline = when (effectiveState) {
                                                    ModelDownloadState.VERIFYING -> "Verifying files..."
                                                    ModelDownloadState.VALIDATING -> "Preparing assistant..."
                                                    else -> "Downloading offline assistant ($percent%)"
                                                }
                                                Text(
                                                    text = statusHeadline,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = JasperTextPrimary
                                                )
                                                LinearProgressIndicator(
                                                    progress = { fraction },
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(6.dp)
                                                        .testTag("setup_download_progress"),
                                                    color = JasperPrimary,
                                                    trackColor = JasperSurfaceContainerHighest
                                                )
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Text(
                                                        text = "$downloadedMb / $totalMb MB",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = JasperTextSecondary
                                                    )
                                                    if (speedMbPerSec >= 0.05f && effectiveState == ModelDownloadState.DOWNLOADING) {
                                                        Text(
                                                            text = String.format(Locale.US, "%.1f MB/s", speedMbPerSec),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = JasperAccent
                                                        )
                                                    }
                                                }
                                                if (effectiveState == ModelDownloadState.DOWNLOADING) {
                                                    OutlinedButton(
                                                        onClick = onPauseDownload,
                                                        border = BorderStroke(1.dp, JasperOutline),
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .defaultMinSize(minHeight = 48.dp)
                                                            .testTag("setup_pause_download_button")
                                                    ) {
                                                        Icon(Icons.Outlined.Pause, null, modifier = Modifier.size(18.dp))
                                                        Spacer(Modifier.width(6.dp))
                                                        Text("Pause")
                                                    }
                                                }
                                            }

                                            ModelDownloadState.PAUSED,
                                            ModelDownloadState.ERROR -> {
                                                val isErr = effectiveState == ModelDownloadState.ERROR
                                                Text(
                                                    text = if (isErr) "Download paused with an error" else "Download paused ($percent%)",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (isErr) JasperError else JasperWarning
                                                )
                                                if (deviceQwenPrefs.lastError.isNotBlank()) {
                                                    Text(
                                                        text = deviceQwenPrefs.lastError,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = JasperTextSecondary
                                                    )
                                                } else {
                                                    Text(
                                                        text = "$downloadedMb / $totalMb MB downloaded so far.",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = JasperTextSecondary
                                                    )
                                                }
                                                LinearProgressIndicator(
                                                    progress = { fraction },
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(6.dp)
                                                        .testTag("setup_download_progress"),
                                                    color = if (isErr) JasperError else JasperWarning,
                                                    trackColor = JasperSurfaceContainerHighest
                                                )
                                                OutlinedButton(
                                                    onClick = onResumeOrRetryDownload,
                                                    border = BorderStroke(1.dp, JasperOutline),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .defaultMinSize(minHeight = 48.dp)
                                                        .testTag("setup_resume_download_button")
                                                ) {
                                                    Icon(
                                                        imageVector = if (isErr) Icons.Outlined.Refresh else Icons.Outlined.PlayArrow,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(if (isErr) "Retry Download" else "Resume Download")
                                                }
                                            }

                                            ModelDownloadState.INCOMPATIBLE -> {
                                                Surface(
                                                    shape = RoundedCornerShape(14.dp),
                                                    color = JasperSurfaceContainerLow,
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Column(
                                                        modifier = Modifier.padding(14.dp),
                                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        Text(
                                                            text = "Online Assistant Ready",
                                                            style = MaterialTheme.typography.titleSmall,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = JasperTextPrimary
                                                        )
                                                        Text(
                                                            text = "Offline replies aren't supported on this device's hardware, so Jasper will run smoothly whenever you're online.",
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = JasperTextSecondary
                                                        )
                                                    }
                                                }
                                            }

                                            ModelDownloadState.IDLE -> {
                                                val recName = selectedSpec?.displayName ?: "Offline Assistant"
                                                Text(
                                                    text = "Recommended: $recName",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = JasperTextPrimary
                                                )
                                                Text(
                                                    text = "Download size: ~$totalMb MB • Recommended for your device",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = JasperTextSecondary
                                                )
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = "Download on Wi-Fi only",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = JasperTextPrimary
                                                    )
                                                    LiquidGlassToggleSwitch(
                                                        checked = deviceQwenPrefs.wifiOnlyDownload,
                                                        onCheckedChange = onToggleWifiOnly,
                                                        testTag = "setup_wifi_only_switch"
                                                    )
                                                }
                                                Button(
                                                    onClick = onConfirmDownload,
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = JasperPrimary,
                                                        contentColor = JasperOnPrimary
                                                    ),
                                                    shape = CircleShape,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .defaultMinSize(minHeight = 48.dp)
                                                        .testTag("setup_confirm_download_button")
                                                ) {
                                                    Icon(Icons.Outlined.CloudDownload, null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(8.dp))
                                                    Text("Download Offline Model")
                                                }
                                            }
                                        }
                                    }
                                }

                                Spacer(Modifier.height(8.dp))

                                val step1CtaLabel = when (effectiveState) {
                                    ModelDownloadState.READY, ModelDownloadState.INCOMPATIBLE ->
                                        if (needsNotificationStep) "Continue" else "Get Started"
                                    ModelDownloadState.DOWNLOADING,
                                    ModelDownloadState.VERIFYING,
                                    ModelDownloadState.VALIDATING,
                                    ModelDownloadState.WAITING_FOR_WIFI -> "Continue in Background"
                                    ModelDownloadState.IDLE -> "Skip for Now"
                                    else -> if (needsNotificationStep) "Continue" else "Get Started"
                                }

                                val advanceOrComplete: () -> Unit = {
                                    if (effectiveState == ModelDownloadState.IDLE) {
                                        onSkipDownload()
                                    }
                                    if (needsNotificationStep) {
                                        currentStep = SetupStep.NOTIFICATIONS
                                    } else {
                                        onComplete()
                                    }
                                }

                                if (effectiveState == ModelDownloadState.IDLE) {
                                    OutlinedButton(
                                        onClick = advanceOrComplete,
                                        border = BorderStroke(1.dp, JasperOutline),
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(52.dp)
                                            .testTag("setup_step1_continue_button")
                                    ) {
                                        Text(step1CtaLabel, color = JasperTextPrimary)
                                        Spacer(Modifier.width(8.dp))
                                        Icon(
                                            Icons.AutoMirrored.Outlined.ArrowForward,
                                            contentDescription = null,
                                            tint = JasperTextPrimary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                } else {
                                    Button(
                                        onClick = advanceOrComplete,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = JasperPrimary,
                                            contentColor = JasperOnPrimary
                                        ),
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(52.dp)
                                            .testTag("setup_step1_continue_button")
                                    ) {
                                        Text(step1CtaLabel)
                                        Spacer(Modifier.width(8.dp))
                                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }

                        SetupStep.NOTIFICATIONS -> {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                LiquidGlassSurface(
                                    shape = CircleShape,
                                    isPill = true,
                                    modifier = Modifier
                                        .size(64.dp)
                                        .align(Alignment.CenterHorizontally)
                                ) {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.NotificationsActive,
                                            contentDescription = null,
                                            tint = if (systemNotificationsGranted) JasperSuccess else JasperPrimary,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                }

                                Text(
                                    text = "Stay Updated on Replies",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = JasperTextPrimary,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    text = "Turn on notifications so Jasper can alert you when longer answers or offline setup finish while you're in another app.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = JasperTextSecondary,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                if (systemNotificationsGranted || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = JasperSuccessContainer,
                                        border = BorderStroke(1.dp, JasperOutline),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(16.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Outlined.CheckCircle, null, tint = JasperSuccess)
                                            Spacer(Modifier.width(10.dp))
                                            Text(
                                                text = "Notifications are enabled for Jasper.",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = JasperTextPrimary
                                            )
                                        }
                                    }

                                    Spacer(Modifier.height(8.dp))

                                    Button(
                                        onClick = onComplete,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = JasperPrimary,
                                            contentColor = JasperOnPrimary
                                        ),
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(52.dp)
                                            .testTag("setup_finish_button")
                                    ) {
                                        Text("Get Started")
                                    }
                                } else {
                                    if (permanentlyDenied || permissionAskedOnce) {
                                        Surface(
                                            shape = RoundedCornerShape(16.dp),
                                            color = JasperWarningContainer,
                                            border = BorderStroke(1.dp, JasperOutline),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = if (permanentlyDenied) {
                                                    "Notifications were turned off in Android settings. You can enable them anytime from system settings."
                                                } else {
                                                    "Tap Allow Notifications below to grant permission when prompted by Android."
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = JasperWarning,
                                                modifier = Modifier.padding(14.dp)
                                            )
                                        }
                                    }

                                    Spacer(Modifier.height(8.dp))

                                    Button(
                                        onClick = {
                                            if (permanentlyDenied) {
                                                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                runCatching { context.startActivity(intent) }
                                            } else {
                                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = JasperPrimary,
                                            contentColor = JasperOnPrimary
                                        ),
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(52.dp)
                                            .testTag("setup_allow_notifications_button")
                                    ) {
                                        Text(if (permanentlyDenied) "Open Notification Settings" else "Allow Notifications")
                                    }

                                    TextButton(
                                        onClick = {
                                            onMarkNotificationPermissionAsked()
                                            onComplete()
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("setup_skip_notifications_button")
                                    ) {
                                        Text("Skip for Now", color = JasperTextSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
