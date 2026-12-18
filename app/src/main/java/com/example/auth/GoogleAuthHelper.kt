package com.example.auth

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.Credential
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.OAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@SuppressLint("DiscouragedApi")
private fun resolveDefaultWebClientId(context: Context): String? {
    val resId = context.resources.getIdentifier(
        "default_web_client_id",
        "string",
        context.packageName
    )
    if (resId == 0) return null
    return runCatching { context.getString(resId) }
        .getOrNull()
        ?.takeIf { it.isNotBlank() }
}

private suspend fun signInFirebaseWithCredential(cred: Credential): Boolean {
    if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
        Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
        return Firebase.auth.currentUser != null
    }
    return false
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    if (FirebaseApp.getApps(context).isEmpty()) {
        onUnauthenticated()
        return
    }
    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
        return
    }
    val activity = context.findActivity() ?: run {
        onUnauthenticated()
        return
    }

    val launchScope = (activity as? LifecycleOwner)?.lifecycleScope ?: scope
    launchScope.launch {
        try {
            val pending = Firebase.auth.pendingAuthResult?.await()
            if (pending?.user != null || Firebase.auth.currentUser != null) {
                withContext(Dispatchers.Main) { onAuthSuccess() }
                return@launch
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Auth", "Pending auth check failed: ${e.message}")
        }

        val clientId = resolveDefaultWebClientId(context) ?: run {
            withContext(Dispatchers.Main) { onUnauthenticated() }
            return@launch
        }
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (signInFirebaseWithCredential(cred)) {
                withContext(Dispatchers.Main) { onAuthSuccess() }
            } else {
                withContext(Dispatchers.Main) { onUnauthenticated() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            withContext(Dispatchers.Main) { onUnauthenticated() }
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
    if (FirebaseApp.getApps(context).isEmpty()) {
        onAuthError("Firebase is not initialized in this build.")
        return
    }
    val activity = context.findActivity() ?: run {
        onAuthError("Unable to launch Google Sign-In without an Activity context")
        return
    }
    val clientId = resolveDefaultWebClientId(context) ?: run {
        onAuthError("Google Sign-In configuration missing: google-services.json / default_web_client_id not found")
        return
    }

    val launchScope = (activity as? LifecycleOwner)?.lifecycleScope ?: scope
    launchScope.launch {
        try {
            val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
            val primaryRequest = GetCredentialRequest.Builder()
                .addCredentialOption(signInOption)
                .build()

            val cred = try {
                credentialManager.getCredential(activity, primaryRequest).credential
            } catch (primaryErr: GetCredentialException) {
                Log.w("Auth", "Primary CredentialManager failed (${primaryErr::class.java.simpleName}), trying GetGoogleIdOption", primaryErr)
                if (primaryErr is GetCredentialCancellationException) {
                    // Play Services often emits GetCredentialCancellationException on ColorOS/MIUI or SHA-1 mismatch;
                    // fall back straight to Firebase Web OAuth instead of bouncing back to login.
                    launchBrowserOAuthSignIn(activity, onAuthSuccess, onAuthError, onAuthCancelled)
                    return@launch
                }
                val fallbackOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(clientId)
                    .setAutoSelectEnabled(false)
                    .build()
                val fallbackRequest = GetCredentialRequest.Builder()
                    .addCredentialOption(fallbackOption)
                    .build()
                credentialManager.getCredential(activity, fallbackRequest).credential
            }

            if (signInFirebaseWithCredential(cred)) {
                withContext(Dispatchers.Main) { onAuthSuccess() }
            } else {
                launchBrowserOAuthSignIn(activity, onAuthSuccess, onAuthError, onAuthCancelled)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialException) {
            Log.w("Auth", "CredentialManager failed (${e::class.java.simpleName}), falling back to browser OAuth", e)
            launchBrowserOAuthSignIn(activity, onAuthSuccess, onAuthError, onAuthCancelled)
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            withContext(Dispatchers.Main) {
                onAuthError(e.localizedMessage ?: "Sign in failed")
            }
        }
    }
}

fun signInWithGoogleBrowserFallback(
    context: Context,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
    val activity = context.findActivity() ?: run {
        onAuthError("Unable to launch Browser Google Sign-In without an Activity context")
        return
    }
    val launchScope = (activity as? LifecycleOwner)?.lifecycleScope ?: scope
    launchScope.launch {
        launchBrowserOAuthSignIn(activity, onAuthSuccess, onAuthError, onAuthCancelled)
    }
}

private suspend fun launchBrowserOAuthSignIn(
    activity: Activity,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    onAuthCancelled: () -> Unit = {}
) {
    try {
        val pending = Firebase.auth.pendingAuthResult?.await()
        if (pending?.user != null || Firebase.auth.currentUser != null) {
            withContext(Dispatchers.Main) { onAuthSuccess() }
            return
        }
        val provider = OAuthProvider.newBuilder("google.com").build()
        val result = Firebase.auth.startActivityForSignInWithProvider(activity, provider).await()
        if (result.user != null || Firebase.auth.currentUser != null) {
            withContext(Dispatchers.Main) { onAuthSuccess() }
        } else {
            withContext(Dispatchers.Main) {
                onAuthError("Google Sign-In did not return a user session.")
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val msg = e.localizedMessage ?: "Browser Google Sign-In failed"
        if (msg.contains("cancel", ignoreCase = true)) {
            Log.w("Auth", "Browser Google Sign-In cancelled: $msg")
            withContext(Dispatchers.Main) { onAuthCancelled() }
        } else {
            Log.e("Auth", "Browser Google Sign-In failed", e)
            withContext(Dispatchers.Main) { onAuthError(msg) }
        }
    }
}

fun signOut(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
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
