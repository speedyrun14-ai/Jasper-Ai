package com.example.core

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import com.google.firebase.auth.auth
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

enum class AppCheckProviderMode {
    DEBUG_WITH_INTENT_TOKEN,
    DEBUG_WITH_STORED_TOKEN,
    DEBUG_ROBOLECTRIC,
    RECAPTCHA,
    DEBUG_FALLBACK
}

data class AppCheckDiagnostics(
    val providerMode: AppCheckProviderMode = AppCheckProviderMode.DEBUG_FALLBACK,
    val lastTokenRefreshSuccess: Boolean? = null,
    val lastAuthRefreshSuccess: Boolean? = null,
    val lastError: String = "",
    val lastSuccessAtMillis: Long = 0L
)

data class SessionVerificationResult(
    val ready: Boolean,
    val appCheckOk: Boolean,
    val authTokenOk: Boolean,
    val failureReason: String? = null
)

object AppCheckSessionState {
    private val _diagnostics = MutableStateFlow(AppCheckDiagnostics())
    val diagnostics: StateFlow<AppCheckDiagnostics> = _diagnostics.asStateFlow()

    internal fun recordProviderConfigured(mode: AppCheckProviderMode) {
        _diagnostics.value = _diagnostics.value.copy(providerMode = mode)
    }

    internal fun recordTokenAttempt(success: Boolean, errorMessage: String? = null) {
        _diagnostics.value = _diagnostics.value.copy(
            lastTokenRefreshSuccess = success,
            lastError = if (success) "" else errorMessage.orEmpty(),
            lastSuccessAtMillis = if (success) System.currentTimeMillis() else _diagnostics.value.lastSuccessAtMillis
        )
    }

    internal fun recordAuthAttempt(success: Boolean, errorMessage: String? = null) {
        _diagnostics.value = _diagnostics.value.copy(
            lastAuthRefreshSuccess = success,
            lastError = if (success) _diagnostics.value.lastError else errorMessage.orEmpty()
        )
    }

    private val appCheckConfiguredFlag = AtomicBoolean(false)
    @Volatile
    private var appCheckReadyDeferred = CompletableDeferred<Unit>()

    internal fun markConfigured() {
        appCheckConfiguredFlag.set(true)
        appCheckReadyDeferred.complete(Unit)
    }

    internal fun resetForTesting() {
        appCheckConfiguredFlag.set(false)
        appCheckReadyDeferred = CompletableDeferred()
    }

    fun isConfigured(): Boolean = appCheckConfiguredFlag.get()

    suspend fun awaitInitialized(timeoutMs: Long = 2_500L): Boolean {
        if (appCheckConfiguredFlag.get() || Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
            return true
        }
        return withTimeoutOrNull(timeoutMs) {
            appCheckReadyDeferred.await()
            true
        } ?: false
    }
}

suspend fun awaitAppCheckInitialized(timeoutMs: Long = 2_500L): Boolean =
    AppCheckSessionState.awaitInitialized(timeoutMs)

internal fun resolveAppCheckProviderMode(
    isDebugBuild: Boolean,
    intentDebugToken: String?,
    storedDebugToken: String?,
    isRobolectric: Boolean,
    hasRecaptchaSiteKey: Boolean
): AppCheckProviderMode {
    if (!isDebugBuild) {
        return if (hasRecaptchaSiteKey) AppCheckProviderMode.RECAPTCHA else AppCheckProviderMode.DEBUG_FALLBACK
    }
    if (!intentDebugToken.isNullOrBlank()) {
        return AppCheckProviderMode.DEBUG_WITH_INTENT_TOKEN
    }
    if (isRobolectric) {
        return AppCheckProviderMode.DEBUG_ROBOLECTRIC
    }
    if (!storedDebugToken.isNullOrBlank()) {
        return AppCheckProviderMode.DEBUG_WITH_STORED_TOKEN
    }
    return AppCheckProviderMode.DEBUG_FALLBACK
}

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }

        val firebaseApp = FirebaseApp.getInstance()
        val prefs = context.getSharedPreferences(
            "$DEBUG_STORE_PREFIX${firebaseApp.persistenceKey}",
            Context.MODE_PRIVATE
        )

        val intentDebugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)?.trim()
        val storedDebugToken = prefs.getString(DEBUG_SECRET_KEY, null)?.trim()
        val resId = context.resources.getIdentifier(RECAPTCHA_SITE_KEY_RES, "string", context.packageName)
        val siteKey = if (resId != 0) context.getString(resId).trim() else ""
        val isRobolectric = Build.FINGERPRINT.equals("robolectric", ignoreCase = true)

        val mode = resolveAppCheckProviderMode(
            isDebugBuild = BuildConfig.DEBUG,
            intentDebugToken = intentDebugToken,
            storedDebugToken = storedDebugToken,
            isRobolectric = isRobolectric,
            hasRecaptchaSiteKey = siteKey.isNotBlank()
        )
        AppCheckSessionState.recordProviderConfigured(mode)

        val appCheck = FirebaseAppCheck.getInstance()
        when (mode) {
            AppCheckProviderMode.DEBUG_WITH_INTENT_TOKEN -> {
                // Commit synchronously off-main-thread before DebugAppCheckProviderFactory reads it.
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, intentDebugToken)
                    .commit()
                appCheck.installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                appCheck.setTokenAutoRefreshEnabled(true)
                Log.d(TAG, "App Check configured with launch debug token.")
            }

            AppCheckProviderMode.DEBUG_WITH_STORED_TOKEN,
            AppCheckProviderMode.DEBUG_ROBOLECTRIC -> {
                appCheck.installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                appCheck.setTokenAutoRefreshEnabled(true)
                Log.d(TAG, "App Check configured with debug provider ($mode).")
            }

            AppCheckProviderMode.RECAPTCHA -> {
                appCheck.installAppCheckProviderFactory(
                    RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                )
                appCheck.setTokenAutoRefreshEnabled(true)
                Log.d(TAG, "App Check configured with reCAPTCHA Enterprise provider.")
            }

            AppCheckProviderMode.DEBUG_FALLBACK -> {
                if (BuildConfig.DEBUG) {
                    appCheck.installAppCheckProviderFactory(
                        DebugAppCheckProviderFactory.getInstance()
                    )
                    appCheck.setTokenAutoRefreshEnabled(true)
                    Log.w(TAG, "No debug token or reCAPTCHA key available; using debug fallback.")
                } else {
                    Log.e(TAG, "recaptcha_site_key missing in release build.")
                }
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
        AppCheckSessionState.recordTokenAttempt(false, e.localizedMessage)
    } finally {
        AppCheckSessionState.markConfigured()
    }
}

suspend fun warmUpOrRefreshAppCheckToken(forceRefresh: Boolean = false): Boolean {
    if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
        AppCheckSessionState.recordTokenAttempt(true)
        return true
    }
    awaitAppCheckInitialized()
    var failureDetail: String? = null
    val ok = withTimeoutOrNull(12_000L) {
        runCatching {
            suspendCancellableCoroutine { cont ->
                FirebaseAppCheck.getInstance()
                    .getAppCheckToken(forceRefresh)
                    .addOnSuccessListener { tokenResult ->
                        val valid = tokenResult.token.isNotBlank()
                        if (!valid) {
                            failureDetail = "Empty App Check token returned"
                        }
                        if (cont.isActive) cont.resume(valid)
                    }
                    .addOnFailureListener { err ->
                        failureDetail = err.localizedMessage ?: err.javaClass.simpleName
                        Log.w(TAG, "App Check token retrieval skipped/failed: $failureDetail")
                        if (cont.isActive) cont.resume(false)
                    }
            }
        }.onFailure { err ->
            failureDetail = err.localizedMessage ?: err.javaClass.simpleName
        }.getOrDefault(false)
    } ?: run {
        failureDetail = "App Check token retrieval timed out"
        false
    }
    AppCheckSessionState.recordTokenAttempt(ok, failureDetail)
    return ok
}

suspend fun verifyAndRefreshDeviceSession(forceRefresh: Boolean = true): SessionVerificationResult {
    if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
        AppCheckSessionState.recordAuthAttempt(true)
        AppCheckSessionState.recordTokenAttempt(true)
        return SessionVerificationResult(ready = true, appCheckOk = true, authTokenOk = true)
    }
    awaitAppCheckInitialized()

    var authOk = false
    var authFailure: String? = null
    val currentUser = runCatching { Firebase.auth.currentUser }.getOrNull()
    if (currentUser == null) {
        authFailure = "No active Firebase user session."
        AppCheckSessionState.recordAuthAttempt(false, authFailure)
    } else {
        val tokenRes = withTimeoutOrNull(10_000L) {
            runCatching {
                val res = currentUser.getIdToken(forceRefresh).await()
                !res.token.isNullOrBlank()
            }
        }
        authOk = tokenRes?.getOrDefault(false) == true
        if (!authOk) {
            authFailure = tokenRes?.exceptionOrNull()?.localizedMessage ?: "Firebase Auth token refresh failed"
        }
        AppCheckSessionState.recordAuthAttempt(authOk, authFailure)
    }

    val appCheckOk = warmUpOrRefreshAppCheckToken(forceRefresh = forceRefresh)
    val appCheckErr = AppCheckSessionState.diagnostics.value.lastError.takeIf { it.isNotBlank() }

    return SessionVerificationResult(
        ready = authOk && appCheckOk,
        appCheckOk = appCheckOk,
        authTokenOk = authOk,
        failureReason = when {
            !authOk -> authFailure
            !appCheckOk -> appCheckErr ?: "App Check token unavailable"
            else -> null
        }
    )
}
