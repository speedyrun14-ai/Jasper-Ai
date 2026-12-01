package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.JasperAccent
import com.example.ui.theme.JasperBackground
import com.example.ui.theme.JasperOnPrimary
import com.example.ui.theme.JasperOutline
import com.example.ui.theme.JasperOutlineVariant
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperPrimaryContainer
import com.example.ui.theme.JasperSecondary
import com.example.ui.theme.JasperSurface
import com.example.ui.theme.JasperSurfaceVariant
import com.example.ui.theme.JasperTextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val ObsidianCore = Color(0xFF000000)
private val ObsidianEdge = Color(0xFF0E0709)
private val CrimsonBright = Color(0xFFE6192E)
private val CrimsonDeep = Color(0xFF8C0D1B)
private val CrimsonGlow = Color(0xFFFF2E43)

@Composable
fun JasperSplashScreen(onFinished: () -> Unit) {
    val logoScale = remember { Animatable(0.68f) }
    val logoRotation = remember { Animatable(-18f) }
    val logoAlpha = remember { Animatable(0f) }
    val textAlpha = remember { Animatable(0f) }
    val textOffsetY = remember { Animatable(18f) }
    val loadProgress = remember { Animatable(0f) }
    val sheenOffset = remember { Animatable(-0.6f) }

    var statusLabel by remember { mutableStateOf("Initializing core...") }

    val infinite = rememberInfiniteTransition(label = "jasper_splash_ambient")
    val orbitAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "hex_orbit"
    )
    val glowPulse by infinite.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow_pulse"
    )

    LaunchedEffect(Unit) {
        launch { logoAlpha.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) }
        launch {
            logoScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessLow
                )
            )
        }
        launch { logoRotation.animateTo(0f, tween(700, easing = FastOutSlowInEasing)) }
        launch {
            delay(240)
            launch { textAlpha.animateTo(1f, tween(450, easing = FastOutSlowInEasing)) }
            launch { textOffsetY.animateTo(0f, tween(450, easing = FastOutSlowInEasing)) }
        }
        launch {
            delay(480)
            sheenOffset.animateTo(1.6f, tween(850, easing = FastOutSlowInEasing))
        }
        launch {
            loadProgress.animateTo(0.42f, tween(550, easing = FastOutSlowInEasing))
            statusLabel = "Preparing local engine & tools..."
            loadProgress.animateTo(0.78f, tween(600, easing = FastOutSlowInEasing))
            statusLabel = "Syncing secure workspace..."
            loadProgress.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
        }
        delay(1900)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(ObsidianCore, ObsidianEdge, Color(0xFF050507)),
                    radius = 1200f
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .padding(horizontal = 32.dp)
                .testTag("jasper_loading_screen")
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(216.dp)
            ) {
                // Coordinated crimson hexagonal ambient rings + progressive border trace
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val maxRadius = size.minDimension * 0.46f

                    // Crimson ambient halo
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                CrimsonBright.copy(alpha = 0.28f * glowPulse),
                                CrimsonDeep.copy(alpha = 0.12f * glowPulse),
                                Color.Transparent
                            ),
                            center = center,
                            radius = maxRadius * 1.15f
                        ),
                        radius = maxRadius * 1.15f,
                        center = center
                    )

                    // Outer counter-rotating dotted/hairline hexagon
                    val outerHex = buildHexagonPath(center, maxRadius * 0.98f)
                    rotate(degrees = -orbitAngle * 0.35f, pivot = center) {
                        drawPath(
                            path = outerHex,
                            color = CrimsonDeep.copy(alpha = 0.35f),
                            style = Stroke(width = 1.5.dp.toPx(), join = StrokeJoin.Round)
                        )
                    }

                    // Six vertex accent nodes rotating gently in 60-degree symmetry
                    rotate(degrees = orbitAngle * 0.5f, pivot = center) {
                        for (i in 0 until 6) {
                            val angleRad = (i * 60.0 - 30.0) * PI / 180.0
                            val nodePos = Offset(
                                x = center.x + (maxRadius * 0.98f) * cos(angleRad).toFloat(),
                                y = center.y + (maxRadius * 0.98f) * sin(angleRad).toFloat()
                            )
                            drawCircle(
                                color = CrimsonGlow.copy(alpha = 0.65f * glowPulse),
                                radius = 2.6.dp.toPx(),
                                center = nodePos
                            )
                        }
                    }

                    // Inner hexagonal track + animated progress perimeter trace
                    val innerHex = buildHexagonPath(center, maxRadius * 0.82f)
                    drawPath(
                        path = innerHex,
                        color = Color(0xFF281014),
                        style = Stroke(width = 2.5.dp.toPx(), join = StrokeJoin.Round)
                    )

                    val measure = PathMeasure().apply { setPath(innerHex, forceClosed = true) }
                    val progressPath = Path()
                    measure.getSegment(
                        startDistance = 0f,
                        stopDistance = measure.length * loadProgress.value.coerceIn(0.02f, 1f),
                        destination = progressPath,
                        startWithMoveTo = true
                    )
                    drawPath(
                        path = progressPath,
                        brush = Brush.sweepGradient(
                            colors = listOf(CrimsonDeep, CrimsonBright, CrimsonGlow, CrimsonBright),
                            center = center
                        ),
                        style = Stroke(
                            width = 3.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }

                // Centered user emblem with spring entrance + specular diagonal sweep
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(134.dp)
                        .scale(logoScale.value)
                        .rotate(logoRotation.value)
                        .alpha(logoAlpha.value)
                        .clip(CircleShape)
                        .background(ObsidianCore)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_jasper_logo),
                        contentDescription = "Jasper emblem",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    // Specular light sheen sweeping across emblem
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val shift = sheenOffset.value * size.width
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.White.copy(alpha = 0.22f),
                                    Color.Transparent
                                ),
                                start = Offset(shift - size.width * 0.35f, 0f),
                                end = Offset(shift + size.width * 0.35f, size.height)
                            )
                        )
                    }
                }
            }

            Spacer(Modifier.height(24.dp))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .offset(y = textOffsetY.value.dp)
                    .alpha(textAlpha.value)
            ) {
                Text(
                    text = "JASPER",
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 6.sp
                    ),
                    color = Color(0xFFF6F7F8)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "AUTONOMOUS PERSONAL INTELLIGENCE",
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.sp),
                    color = Color(0xFF9EA5AC),
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(26.dp))

                // Sleek loading progress bar
                Box(
                    modifier = Modifier
                        .width(176.dp)
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xFF241316))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(loadProgress.value.coerceIn(0.03f, 1f))
                            .clip(RoundedCornerShape(4.dp))
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(CrimsonDeep, CrimsonBright, CrimsonGlow)
                                )
                            )
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF7D848C),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

private fun buildHexagonPath(center: Offset, radius: Float): Path {
    return Path().apply {
        for (i in 0 until 6) {
            val angleRad = (i * 60.0 - 90.0) * PI / 180.0
            val x = center.x + radius * cos(angleRad).toFloat()
            val y = center.y + radius * sin(angleRad).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
}

private data class OnboardingPageData(
    val title: String,
    val subtitle: String,
    val detail: String,
    val icon: ImageVector
)

@Composable
fun OnboardingScreen(
    onComplete: () -> Unit,
    onOpenModelsAfterOnboarding: () -> Unit
) {
    val pages = remember {
        listOf(
            OnboardingPageData(
                title = "Meet Jasper",
                subtitle = "No Paid AI API Keys Required",
                detail = "Jasper is engineered around an honest hybrid intelligence architecture. It never asks you for Gemini, OpenAI, or Claude API keys—and never pretends a script is a language model.",
                icon = Icons.Outlined.AutoAwesome
            ),
            OnboardingPageData(
                title = "Local Models & Honest Fallback",
                subtitle = "Run Offline or Explore Immediately",
                detail = "You can download optional open-source MediaPipe (.task) models in the Models tab when your device has enough RAM and storage—or explore right away using Jasper's Intelligent Fallback Engine, math/unit tools, and PDF analysis.",
                icon = Icons.Outlined.Memory
            ),
            OnboardingPageData(
                title = "Verified Free Knowledge",
                subtitle = "Wikipedia, Wikidata, MDN & Open-Meteo",
                detail = "When online knowledge is enabled, Jasper queries real public knowledge APIs, ranks results, caches them for offline review, and attaches clickable source links.",
                icon = Icons.Outlined.Public
            ),
            OnboardingPageData(
                title = "Private Synced Memory",
                subtitle = "Account-Isolated & User-Controlled",
                detail = "Your chats, notes, agent runs, and memories are isolated to your Google account in Cloud Firestore and Room. You can inspect, edit, export, or disable Memory at any time.",
                icon = Icons.Outlined.Lock
            )
        )
    }

    val pagerState = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(JasperBackground)
            .safeDrawingPadding()
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 580.dp)
                .fillMaxSize()
                .align(Alignment.Center)
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_jasper_logo),
                        contentDescription = null,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Jasper", style = MaterialTheme.typography.titleLarge)
                }
                TextButton(
                    onClick = onComplete,
                    modifier = Modifier.testTag("onboarding_skip_button")
                ) {
                    Text("Skip")
                }
            }

            Spacer(Modifier.height(12.dp))

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF060609),
                border = BorderStroke(1.dp, JasperOutlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 116.dp, max = 148.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    CrimsonBright.copy(alpha = 0.20f),
                                    CrimsonDeep.copy(alpha = 0.08f),
                                    Color.Transparent
                                ),
                                radius = 520f
                            )
                        )
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = ObsidianCore,
                            border = BorderStroke(1.5.dp, CrimsonBright.copy(alpha = 0.65f)),
                            modifier = Modifier.size(72.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_jasper_logo),
                                contentDescription = "Jasper emblem",
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape),
                                contentScale = ContentScale.Crop
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "OBSIDIAN HYBRID ENGINE",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.6.sp),
                                color = JasperAccent
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Private on-device intelligence, verifiable tools, and open knowledge.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFD9DCE3)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { pageIdx ->
                val page = pages[pageIdx]
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = JasperSurface,
                    border = BorderStroke(1.dp, JasperOutline),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = JasperPrimaryContainer,
                            border = BorderStroke(1.dp, JasperOutlineVariant),
                            modifier = Modifier.size(54.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = page.icon,
                                    contentDescription = null,
                                    tint = JasperAccent,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = page.title,
                            style = MaterialTheme.typography.headlineSmall,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = page.subtitle,
                            style = MaterialTheme.typography.labelLarge,
                            color = JasperSecondary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = page.detail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = JasperTextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // Page dots
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(pages.size) { idx ->
                    val active = pagerState.currentPage == idx
                    Box(
                        modifier = Modifier
                            .height(8.dp)
                            .width(if (active) 24.dp else 8.dp)
                            .background(
                                if (active) JasperPrimary else JasperSurfaceVariant,
                                RoundedCornerShape(4.dp)
                            )
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            val isLast = pagerState.currentPage == pages.lastIndex
            if (isLast) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onComplete,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = JasperPrimary,
                            contentColor = JasperOnPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("onboarding_explore_button")
                    ) {
                        Text("Start Exploring in Fallback Mode")
                    }
                    OutlinedButton(
                        onClick = {
                            onComplete()
                            onOpenModelsAfterOnboarding()
                        },
                        border = BorderStroke(1.dp, JasperOutlineVariant),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = JasperAccent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("onboarding_models_button")
                    ) {
                        Text("Browse Optional Local Models")
                    }
                }
            } else {
                Button(
                    onClick = {
                        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JasperPrimary,
                        contentColor = JasperOnPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("onboarding_next_button")
                ) {
                    Text("Continue")
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
