package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import com.example.R
import com.example.auth.attemptAutoSignIn
import com.example.auth.cancelAutoSignIn
import com.example.auth.consumePendingOAuthSignIn
import com.example.auth.onAppleSignInClicked
import com.example.auth.onGoogleSignInClicked
import com.example.ui.components.ErrorRetryBanner
import com.example.ui.components.JasperOrbAvatar
import com.example.ui.components.LiquidGlassSurface
import com.example.ui.components.ObsidianTexturedBackground
import com.example.ui.theme.InstrumentSansFontFamily
import com.example.ui.theme.JasperOutline
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperSurfaceContainerHigh
import com.example.ui.theme.JasperTextPrimary
import com.example.ui.theme.JasperTextSecondary
import com.example.ui.theme.PlayfairDisplayFontFamily
import com.example.ui.theme.RedHatMonoFontFamily
import kotlinx.coroutines.launch

@Composable
fun AuthScreen(
    onAuthSuccess: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var isLoading by remember { mutableStateOf(false) }
    var activeSignInProvider by remember { mutableStateOf<String?>(null) }
    var isAutoChecking by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val contentAlpha = remember { Animatable(0f) }
    val contentOffsetY = remember { Animatable(12f) }

    LaunchedEffect(Unit) {
        launch { contentAlpha.animateTo(1f, tween(360, easing = FastOutSlowInEasing)) }
        launch { contentOffsetY.animateTo(0f, tween(360, easing = FastOutSlowInEasing)) }
        val handledPending = consumePendingOAuthSignIn(
            onAuthSuccess = {
                isAutoChecking = false
                onAuthSuccess()
            },
            onAuthError = { msg ->
                isAutoChecking = false
                errorMessage = msg
            }
        )
        if (!handledPending) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = {
                    isAutoChecking = false
                    onAuthSuccess()
                },
                onUnauthenticated = {
                    isAutoChecking = false
                },
                scope = scope
            )
        }
    }

    val welcomeHeading = remember {
        buildAnnotatedString {
            withStyle(
                SpanStyle(
                    fontFamily = InstrumentSansFontFamily,
                    fontWeight = FontWeight.Medium,
                    color = JasperTextPrimary
                )
            ) {
                append("Welcome to ")
            }
            withStyle(
                SpanStyle(
                    fontFamily = PlayfairDisplayFontFamily,
                    fontStyle = FontStyle.Italic,
                    fontWeight = FontWeight.Medium,
                    color = JasperTextPrimary
                )
            ) {
                append("Jasper")
            }
        }
    }

    ObsidianTexturedBackground(
        ambientCenterYRatio = 0.24f,
        ambientPeakAlpha = 0.10f
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxSize()
                .align(Alignment.Center)
                .safeDrawingPadding()
        ) {
            val viewportMinHeight = maxHeight
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = viewportMinHeight)
                        .padding(horizontal = 16.dp, vertical = 16.dp)
                        .offset(y = contentOffsetY.value.dp)
                        .alpha(contentAlpha.value),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Spacer(modifier = Modifier.height(1.dp))

                    // Centerpiece Mascot + Heading + Liquid Glass Sign-In Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    JasperOrbAvatar(
                        size = 80.dp,
                        animationsEnabled = true
                    )

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = welcomeHeading,
                            style = MaterialTheme.typography.displaySmall,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("auth_welcome_heading")
                        )
                        Text(
                            text = "Sign in to continue your creative workspace.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = JasperTextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                // Liquid Glass Sign-In Card (RoundedCornerShape 24.dp)
                LiquidGlassSurface(
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // Monochrome Workspace Assurance Rows (no dead-end inputs or links)
                        Column(modifier = Modifier.fillMaxWidth()) {
                            AuthAssuranceRow(
                                icon = Icons.Outlined.AutoAwesome,
                                title = "Personal AI Assistant",
                                subtitle = "Writing, analysis, files, and fast answers"
                            )
                            HorizontalDivider(color = JasperOutline)
                            AuthAssuranceRow(
                                icon = Icons.Outlined.Sync,
                                title = "Synced Workspace",
                                subtitle = "Access saved chats and memory anytime"
                            )
                            HorizontalDivider(color = JasperOutline)
                            AuthAssuranceRow(
                                icon = Icons.Outlined.Lock,
                                title = "Protected by Google & Apple Sign-In",
                                subtitle = "Encrypted session with private storage"
                            )
                        }

                        if (!errorMessage.isNullOrBlank()) {
                            ErrorRetryBanner(
                                message = errorMessage,
                                onDismiss = { errorMessage = null }
                            )
                        }

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ProviderSignInLiquidGlassButton(
                                label = stringResource(R.string.action_sign_in_google),
                                iconRes = R.drawable.ic_google_g,
                                isBusy = (isLoading && activeSignInProvider == "google") || isAutoChecking,
                                isEnabled = !isLoading,
                                isAutoChecking = isAutoChecking,
                                testTagName = "google_sign_in_button",
                                onClick = {
                                    if (isLoading) return@ProviderSignInLiquidGlassButton
                                    cancelAutoSignIn()
                                    isAutoChecking = false
                                    errorMessage = null
                                    activeSignInProvider = "google"
                                    isLoading = true
                                    onGoogleSignInClicked(
                                        context = context,
                                        credentialManager = credentialManager,
                                        onAuthSuccess = {
                                            isLoading = false
                                            activeSignInProvider = null
                                            onAuthSuccess()
                                        },
                                        onAuthError = { msg ->
                                            isLoading = false
                                            activeSignInProvider = null
                                            errorMessage = msg
                                        },
                                        scope = scope,
                                        onAuthCancelled = {
                                            isLoading = false
                                            activeSignInProvider = null
                                        }
                                    )
                                }
                            )

                            ProviderSignInLiquidGlassButton(
                                label = stringResource(R.string.action_sign_in_apple),
                                iconRes = R.drawable.ic_apple_logo,
                                isBusy = isLoading && activeSignInProvider == "apple",
                                isEnabled = !isLoading,
                                isAutoChecking = false,
                                testTagName = "apple_sign_in_button",
                                onClick = {
                                    if (isLoading) return@ProviderSignInLiquidGlassButton
                                    cancelAutoSignIn()
                                    isAutoChecking = false
                                    errorMessage = null
                                    activeSignInProvider = "apple"
                                    isLoading = true
                                    onAppleSignInClicked(
                                        context = context,
                                        onAuthSuccess = {
                                            isLoading = false
                                            activeSignInProvider = null
                                            onAuthSuccess()
                                        },
                                        onAuthError = { msg ->
                                            isLoading = false
                                            activeSignInProvider = null
                                            errorMessage = msg
                                        },
                                        scope = scope,
                                        onAuthCancelled = {
                                            isLoading = false
                                            activeSignInProvider = null
                                        }
                                    )
                                }
                            )
                        }
                    }
                }
            }

                    // Minimal footer matching Jasper Obsidian design language
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Jasper AI · Google & Apple Sign-In",
                            fontFamily = RedHatMonoFontFamily,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = JasperTextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthAssuranceRow(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(JasperSurfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = JasperTextPrimary,
                modifier = Modifier.size(17.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = JasperTextPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = JasperTextSecondary
            )
        }
    }
}

@Composable
private fun ProviderSignInLiquidGlassButton(
    label: String,
    iconRes: Int,
    isBusy: Boolean,
    isEnabled: Boolean,
    isAutoChecking: Boolean,
    testTagName: String,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (isPressed && isEnabled) 0.985f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "${testTagName}_scale"
    )

    LiquidGlassSurface(
        shape = CircleShape,
        isPill = true,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .scale(scale)
            .clip(CircleShape)
            .clickable(
                enabled = isEnabled,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .testTag(testTagName)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(
                targetState = isBusy,
                transitionSpec = {
                    fadeIn(animationSpec = tween(180)) togetherWith fadeOut(animationSpec = tween(150))
                },
                label = "${testTagName}_content"
            ) { busy ->
                if (busy) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = JasperPrimary,
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = if (isAutoChecking) "Checking session..." else "Signing in...",
                            style = MaterialTheme.typography.labelLarge,
                            color = JasperTextSecondary
                        )
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Image(
                            painter = painterResource(id = iconRes),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = JasperTextPrimary
                        )
                    }
                }
            }
        }
    }
}
