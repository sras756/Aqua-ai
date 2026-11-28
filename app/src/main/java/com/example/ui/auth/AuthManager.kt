package com.example.ui.auth

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.security.GoogleSignatureVerifier
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private const val TAG = "AquaAuth"

data class AquaAuthReadiness(
    val firebaseInitialized: Boolean,
    val webClientConfigured: Boolean,
    val playServicesAvailable: Boolean,
    val signatureVerified: Boolean,
    val statusSummary: String
)

fun inspectAuthReadiness(context: Context): AquaAuthReadiness {
    val appCtx = context.applicationContext ?: context
    val firebaseOk = FirebaseApp.getApps(appCtx).isNotEmpty()
    val sigReport = runCatching { GoogleSignatureVerifier.verifyAppSignature(appCtx) }.getOrNull()
    val clientConfigured = sigReport?.webClientIdConfigured ?: (defaultWebClientId(appCtx) != null)
    val playServicesOk = sigReport?.playServicesAvailable ?: false
    val sigOk = sigReport?.sha1MatchesRegisteredOAuth ?: false

    val summary = when {
        firebaseOk && clientConfigured && playServicesOk -> "Firebase Auth & Google Credential Manager Ready"
        firebaseOk && clientConfigured -> "Firebase Configured • Play Services Required"
        else -> "Firebase Auth Configuration Incomplete"
    }
    return AquaAuthReadiness(
        firebaseInitialized = firebaseOk,
        webClientConfigured = clientConfigured,
        playServicesAvailable = playServicesOk,
        signatureVerified = sigOk,
        statusSummary = summary
    )
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    val ownActive = runCatching { AquaOwnAuthManager(context).syncFromSavedState() }.getOrNull()
    if (ownActive != null) {
        AquaAccountLockManager(context).syncSessionOnLaunch(ownActive.uid)
        onAuthSuccess()
        return
    }
    if (FirebaseApp.getApps(context.applicationContext ?: context).isEmpty()) {
        onUnauthenticated()
        return
    }
    val existing = runCatching { Firebase.auth.currentUser }.getOrNull()
    if (existing != null) {
        AquaAccountLockManager(context).syncSessionOnLaunch(existing.uid)
        onAuthSuccess()
        return
    }
    val clientId = defaultWebClientId(context)
    if (clientId == null) {
        onUnauthenticated()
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

    scope.launch {
        try {
            val result = credentialManager.getCredential(context, request)
            val credential = result.credential
            if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
                val authCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
                val authResult = Firebase.auth.signInWithCredential(authCredential).await()
                authResult.user?.uid?.let { uid ->
                    AquaAccountLockManager(context).markFreshSignInUnlocked(uid, "Google Auto Sign-In")
                }
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (_: Exception) {
            onUnauthenticated()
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
    val clientId = defaultWebClientId(context)
    if (clientId == null) {
        onAuthError("Google Sign-In configuration missing: default_web_client_id not found")
        return
    }

    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    scope.launch {
        try {
            val activityContext = context as? Activity ?: context
            val result = credentialManager.getCredential(activityContext, request)
            val credential = result.credential
            if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
                val authCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
                val authResult = Firebase.auth.signInWithCredential(authCredential).await()
                authResult.user?.uid?.let { uid ->
                    AquaAccountLockManager(context).markFreshSignInUnlocked(uid, "Google Credential Manager")
                }
                onAuthSuccess()
            } else {
                onAuthError("Unexpected credential type returned.")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Google Sign-In cancelled or dismissed: ${e.message}", e)
            onAuthCancelled()
        } catch (e: Exception) {
            Log.e(TAG, "Google Sign-In failed", e)
            onAuthError(e.localizedMessage ?: "Google Sign-In failed.")
        }
    }
}

private fun defaultWebClientId(context: Context): String? {
    val resourceId = context.resources.getIdentifier(
        "default_web_client_id",
        "string",
        context.packageName
    )
    return if (resourceId == 0) null else context.getString(resourceId).takeIf(String::isNotBlank)
}

fun signOutUser(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    context: Context? = null,
    onSignOutComplete: () -> Unit = {}
) {
    val activeUid = runCatching { Firebase.auth.currentUser?.uid }.getOrNull()
        ?: AquaOwnAuthManager.activeAccountFlow.value?.uid
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                if (context != null) {
                    AquaOwnAuthManager(context).signOut()
                    AquaAccountLockManager(context).clearRuntimeSession(activeUid)
                }
                runCatching { Firebase.auth.signOut() }
                onSignOutComplete()
            }
        }
    }
}
