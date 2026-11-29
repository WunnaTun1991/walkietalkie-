package com.example.ui.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.MutableContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.security.MessageDigest

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun getAppSigningSha1(context: Context): String {
    return try {
        val pm = context.packageManager
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val pkgInfo = pm.getPackageInfo(
                context.packageName,
                PackageManager.GET_SIGNING_CERTIFICATES
            )
            pkgInfo.signingInfo?.let { info ->
                if (info.hasMultipleSigners()) info.apkContentsSigners else info.signingCertificateHistory
            }
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures
        }
        val certBytes = signatures?.firstOrNull()?.toByteArray() ?: return ""
        val digest = MessageDigest.getInstance("SHA-1").digest(certBytes)
        digest.joinToString(":") { "%02X".format(it) }
    } catch (_: Exception) {
        ""
    }
}

private fun isHardPlayServicesFailure(status: Int): Boolean {
    return status == ConnectionResult.SERVICE_MISSING ||
        status == ConnectionResult.SERVICE_DISABLED ||
        status == ConnectionResult.SERVICE_INVALID
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
        return
    }
    val gmsStatus = try {
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)
    } catch (_: Exception) {
        ConnectionResult.SERVICE_MISSING
    }
    if (isHardPlayServicesFailure(gmsStatus)) {
        onUnauthenticated()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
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
            val activityContext: Context = context.findActivity()?.let { MutableContextWrapper(it) } ?: context
            val cred = credentialManager.getCredential(activityContext, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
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
    onAuthCancelled: (sha1Fingerprint: String) -> Unit = {}
) {
    val activity = context.findActivity()
    if (activity == null) {
        onAuthError("Activity context unavailable for Google Sign-In")
        return
    }

    val gms = GoogleApiAvailability.getInstance()
    val gmsStatus = try {
        gms.isGooglePlayServicesAvailable(activity)
    } catch (_: Exception) {
        ConnectionResult.SERVICE_MISSING
    }
    if (isHardPlayServicesFailure(gmsStatus)) {
        onAuthError("Google Play Services မရှိသေးပါ သို့မဟုတ် Update လုပ်ရန်လိုအပ်ပါသည်။ (Code: $gmsStatus)")
        return
    }

    val clientId = try {
        activity.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onAuthError("Google Sign-In configuration missing: default_web_client_id not found")
        return
    }

    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val primaryRequest = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    scope.launch {
        val uiContext = MutableContextWrapper(activity)
        try {
            val cred = credentialManager.getCredential(uiContext, primaryRequest).credential
            completeFirebaseSignIn(cred, onAuthSuccess, onAuthError)
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            onAuthCancelled(getAppSigningSha1(activity))
        } catch (e: NoCredentialException) {
            Log.w("Auth", "NoCredential on SIWG, trying GetGoogleIdOption fallback: ${e.message}")
            tryGoogleIdBottomSheetFallback(uiContext, activity, credentialManager, clientId, onAuthSuccess, onAuthError, onAuthCancelled)
        } catch (e: GetCredentialUnsupportedException) {
            Log.w("Auth", "SIWG unsupported, trying GetGoogleIdOption fallback: ${e.message}")
            tryGoogleIdBottomSheetFallback(uiContext, activity, credentialManager, clientId, onAuthSuccess, onAuthError, onAuthCancelled)
        } catch (e: GetCredentialProviderConfigurationException) {
            Log.e("Auth", "Credential provider configuration error", e)
            onAuthError("ဤဖုန်းတွင် Google Play Services Credential Provider မရှိပါ သို့မဟုတ် Update လုပ်ရန်လိုအပ်ပါသည်။")
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            onAuthError(e.localizedMessage ?: "Google Sign-In failed")
        }
    }
}

private suspend fun tryGoogleIdBottomSheetFallback(
    uiContext: Context,
    activity: Activity,
    credentialManager: CredentialManager,
    clientId: String,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    onAuthCancelled: (sha1Fingerprint: String) -> Unit
) {
    val fallbackOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(false)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(false)
        .build()
    val fallbackRequest = GetCredentialRequest.Builder()
        .addCredentialOption(fallbackOption)
        .build()
    try {
        val cred = credentialManager.getCredential(uiContext, fallbackRequest).credential
        completeFirebaseSignIn(cred, onAuthSuccess, onAuthError)
    } catch (e: GetCredentialCancellationException) {
        Log.w("Auth", "Fallback Google Sign-In cancelled or dismissed: ${e.message}", e)
        onAuthCancelled(getAppSigningSha1(activity))
    } catch (e: NoCredentialException) {
        Log.w("Auth", "No Google account available on device: ${e.message}")
        onAuthError("ဖုန်း Setting > Google Account ထဲတွင် Google Account တစ်ခု အရင်ဝင်ထားပြီးမှ ထပ်စမ်းကြည့်ပါ။")
    } catch (e: Exception) {
        Log.e("Auth", "Fallback Google Sign-In failed", e)
        onAuthError(e.localizedMessage ?: "Google Sign-In failed")
    }
}

private suspend fun completeFirebaseSignIn(
    cred: androidx.credentials.Credential,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit
) {
    if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
        Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
        onAuthSuccess()
    } else {
        onAuthError("Unexpected credential type")
    }
}

fun signOutUser(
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
