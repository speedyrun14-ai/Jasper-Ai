package com.example.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.OAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

private val interactiveSignInInFlight = AtomicBoolean(false)
private val autoSignInInFlight = AtomicBoolean(false)
@Volatile
private var activeAutoSignInJob: Job? = null

internal data class AppleAuthFailure(
    val isCancelled: Boolean,
    val message: String = ""
)

fun currentAuthProviderLabel(
    user: FirebaseUser? = runCatching { Firebase.auth.currentUser }.getOrNull()
): String {
    val providerIds = user?.providerData?.map { it.providerId }.orEmpty()
    return when {
        providerIds.any { it == "apple.com" } -> "Apple"
        providerIds.any { it == "google.com" } -> "Google"
        else -> "Jasper"
    }
}

internal fun mapAppleSignInError(error: Throwable): AppleAuthFailure {
    if (error is FirebaseAuthUserCollisionException) {
        return AppleAuthFailure(
            isCancelled = false,
            message = "An account already exists with this email using another sign-in method. Sign in with your original provider."
        )
    }
    if (error is FirebaseNetworkException) {
        return AppleAuthFailure(
            isCancelled = false,
            message = "Network error during Apple Sign-In. Please check your connection and try again."
        )
    }
    if (error is FirebaseAuthException) {
        return when (error.errorCode) {
            "ERROR_WEB_CONTEXT_CANCELED",
            "ERROR_USER_CANCELLED" -> AppleAuthFailure(isCancelled = true)

            "ERROR_OPERATION_NOT_ALLOWED" -> AppleAuthFailure(
                isCancelled = false,
                message = "Apple Sign-In is not enabled in Firebase Authentication yet. Enable the Apple provider in Firebase Console and configure your Apple Services ID."
            )

            "ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL" -> AppleAuthFailure(
                isCancelled = false,
                message = "An account already exists with this email using another sign-in method. Sign in with your original provider."
            )

            "ERROR_INVALID_CREDENTIAL",
            "ERROR_INVALID_CUSTOM_TOKEN",
            "ERROR_MISSING_OR_INVALID_NONCE" -> AppleAuthFailure(
                isCancelled = false,
                message = "Apple Sign-In could not be verified. Check your Apple Services ID and Firebase redirect configuration."
            )

            "ERROR_WEB_CONTEXT_ALREADY_PRESENTED" -> AppleAuthFailure(
                isCancelled = false,
                message = "An Apple Sign-In prompt is already open. Complete or close it before trying again."
            )

            "ERROR_WEB_INTERNAL_ERROR",
            "ERROR_NETWORK_REQUEST_FAILED" -> AppleAuthFailure(
                isCancelled = false,
                message = "Unable to reach Apple Sign-In right now. Please check your internet connection and try again."
            )

            else -> AppleAuthFailure(
                isCancelled = false,
                message = error.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Apple Sign-In failed. Please try again."
            )
        }
    }

    val raw = error.message.orEmpty().lowercase()
    if (raw.contains("canceled") || raw.contains("cancelled")) {
        return AppleAuthFailure(isCancelled = true)
    }
    return AppleAuthFailure(
        isCancelled = false,
        message = error.localizedMessage?.takeIf { it.isNotBlank() }
            ?: "Apple Sign-In failed. Please try again."
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        trySend(firebaseAuth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

/**
 * Recovers any in-flight OAuth (Apple Sign-In) redirect result after Activity recreation or process death.
 * Returns true if a pending result resolved into an authenticated session or explicit error.
 */
suspend fun consumePendingOAuthSignIn(
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit
): Boolean {
    val auth = runCatching { Firebase.auth }.getOrNull() ?: return false
    if (auth.currentUser != null) {
        onAuthSuccess()
        return true
    }
    val pendingTask = runCatching { auth.pendingAuthResult }.getOrNull() ?: return false
    return try {
        val result = pendingTask.await()
        if (result.user != null || auth.currentUser != null) {
            onAuthSuccess()
            true
        } else {
            false
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (e: Exception) {
        val mapped = mapAppleSignInError(e)
        if (!mapped.isCancelled && mapped.message.isNotBlank()) {
            onAuthError(mapped.message)
        }
        !mapped.isCancelled
    }
}

fun cancelAutoSignIn() {
    activeAutoSignInJob?.cancel()
    activeAutoSignInJob = null
    autoSignInInFlight.set(false)
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    if (runCatching { Firebase.auth.currentUser }.getOrNull() != null) {
        onAuthSuccess()
        return
    }
    if (interactiveSignInInFlight.get()) {
        onUnauthenticated()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onUnauthenticated()
        return
    }

    val activityContext = context.findActivity()
    if (activityContext == null) {
        onUnauthenticated()
        return
    }
    if (!autoSignInInFlight.compareAndSet(false, true)) {
        return
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()

    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()

    activeAutoSignInJob = scope.launch {
        try {
            val cred = withTimeoutOrNull(3_500L) {
                credentialManager.getCredential(activityContext, request).credential
            }
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            onUnauthenticated()
        } finally {
            autoSignInInFlight.set(false)
            activeAutoSignInJob = null
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
    cancelAutoSignIn()
    if (!interactiveSignInInFlight.compareAndSet(false, true)) {
        return
    }

    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        interactiveSignInInFlight.set(false)
        onAuthError("Google Sign-In is not configured for this build.")
        return
    }

    val activityContext = context.findActivity()
    if (activityContext == null) {
        interactiveSignInInFlight.set(false)
        onAuthError("Sign-in requires an active screen context.")
        return
    }

    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    scope.launch {
        try {
            val cred = credentialManager.getCredential(activityContext, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onAuthError("Google Sign-In returned an unsupported credential format.")
            }
        } catch (ce: CancellationException) {
            onAuthCancelled()
            throw ce
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            onAuthCancelled()
        } catch (e: NoCredentialException) {
            Log.w("Auth", "No Google account credential available: ${e.message}", e)
            onAuthError("No Google account is available on this device. Please add a Google account in Settings and try again.")
        } catch (e: GetCredentialException) {
            Log.e("Auth", "Credential Manager sign-in error", e)
            onAuthError(e.errorMessage?.toString()?.takeIf { it.isNotBlank() }
                ?: "Unable to sign in with Google right now. Please check your connection and try again.")
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            onAuthError(e.localizedMessage?.takeIf { it.isNotBlank() }
                ?: "Google Sign-In failed. Please try again.")
        } finally {
            interactiveSignInInFlight.set(false)
        }
    }
}

fun onAppleSignInClicked(
    context: Context,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
    cancelAutoSignIn()
    if (!interactiveSignInInFlight.compareAndSet(false, true)) {
        return
    }

    val activityContext = context.findActivity()
    if (activityContext == null) {
        interactiveSignInInFlight.set(false)
        onAuthError("Apple Sign-In requires an active screen context.")
        return
    }

    val providerBuilder = OAuthProvider.newBuilder("apple.com")
        .setScopes(listOf("email", "name"))
        .addCustomParameter("locale", Locale.getDefault().language.ifBlank { "en" })

    scope.launch {
        try {
            val pendingTask = Firebase.auth.pendingAuthResult
            val result = if (pendingTask != null) {
                pendingTask.await()
            } else {
                Firebase.auth
                    .startActivityForSignInWithProvider(activityContext, providerBuilder.build())
                    .await()
            }
            if (result.user != null || Firebase.auth.currentUser != null) {
                onAuthSuccess()
            } else {
                onAuthError("Apple Sign-In did not return an authenticated account.")
            }
        } catch (ce: CancellationException) {
            onAuthCancelled()
            throw ce
        } catch (e: Exception) {
            val mapped = mapAppleSignInError(e)
            if (mapped.isCancelled) {
                Log.w("Auth", "Apple Sign-In flow cancelled by user: ${e.message}")
                onAuthCancelled()
            } else {
                Log.e("Auth", "Apple Sign-In failed", e)
                onAuthError(mapped.message)
            }
        } finally {
            interactiveSignInInFlight.set(false)
        }
    }
}

fun signOut(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onBeforeFirebaseSignOut: suspend () -> Unit = {},
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                onBeforeFirebaseSignOut()
            } catch (e: Exception) {
                Log.w("Auth", "Pre-sign-out cleanup warning: ${e.message}")
            }
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state: ${e.message}")
            } finally {
                Firebase.auth.signOut()
                onSignOutComplete()
            }
        }
    }
}
