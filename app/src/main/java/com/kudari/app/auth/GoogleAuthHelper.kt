package com.kudari.app.auth

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.kudari.app.data.DriveBackupClient
import com.kudari.app.data.GoogleAccountStore
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Google sign-in for Kudari is a single Google Identity Services authorization request for the
 * Google Drive scope. The consent screen doubles as the account picker, and the Drive "about"
 * endpoint tells us who signed in. No Firebase, no google-services.json, no web client ID.
 *
 * Returns a function that starts the flow.
 */
@Composable
fun rememberGoogleSignIn(
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    onAuthCancelled: () -> Unit = {}
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val onOk by rememberUpdatedState(onAuthSuccess)
    val onErr by rememberUpdatedState(onAuthError)
    val onCancel by rememberUpdatedState(onAuthCancelled)

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        if (activityResult.resultCode != Activity.RESULT_OK) {
            // Google returns RESULT_CANCELED both when the user backs out and when the
            // OAuth setup rejects the app, so look for an error status before going quiet.
            val failure = runCatching {
                Identity.getAuthorizationClient(context)
                    .getAuthorizationResultFromIntent(activityResult.data)
            }.exceptionOrNull()
            Log.w("Auth", "Drive consent ended with result ${activityResult.resultCode}", failure)
            val status = (failure as? ApiException)?.statusCode
            if (status == null || status == CommonStatusCodes.CANCELED) {
                if (activityResult.data == null) {
                    onCancel()
                } else {
                    onErr(
                        "Google sign-in didn't finish. If you didn't cancel it, check that this " +
                            "Google account is a test user for Kudari."
                    )
                }
            } else {
                onErr(friendlyAuthError(failure as Exception))
            }
            return@rememberLauncherForActivityResult
        }
        try {
            val result = Identity.getAuthorizationClient(context)
                .getAuthorizationResultFromIntent(activityResult.data)
            val token = result.accessToken
            if (token == null) {
                onErr("Google did not grant Drive access.")
            } else {
                completeSignIn(context, scope, token, onOk, onErr)
            }
        } catch (e: Exception) {
            Log.e("Auth", "Drive authorization result failed", e)
            onErr(e.localizedMessage ?: "Sign in failed. Please try again.")
        }
    }

    return {
        scope.launch {
            try {
                val result = Identity.getAuthorizationClient(context)
                    .authorize(DriveBackupClient.authorizationRequest())
                    .await()
                val pending = result.pendingIntent
                if (result.hasResolution() && pending != null) {
                    consentLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                } else {
                    val token = result.accessToken
                    if (token == null) onErr("Google did not grant Drive access.")
                    else completeSignIn(context, scope, token, onOk, onErr)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("Auth", "Google sign-in failed", e)
                onErr(friendlyAuthError(e))
            }
        }
    }
}

private fun completeSignIn(
    context: Context,
    scope: CoroutineScope,
    accessToken: String,
    onSuccess: () -> Unit,
    onError: (String) -> Unit
) {
    scope.launch {
        try {
            val account = DriveBackupClient(context).fetchAccount(accessToken)
            GoogleAccountStore.save(context, account)
            onSuccess()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("Auth", "Could not read Google account", e)
            onError(friendlyAuthError(e))
        }
    }
}

private fun friendlyAuthError(e: Exception): String {
    val msg = e.localizedMessage.orEmpty()
    val status = (e as? ApiException)?.statusCode
    return when {
        status == CommonStatusCodes.DEVELOPER_ERROR ->
            "Google rejected this app's sign-in setup (code 10). Check the Android OAuth client's " +
                "package name and SHA-1 in Google Cloud Console."
        status == CommonStatusCodes.NETWORK_ERROR -> "No connection to Google. Check your internet and try again."
        status != null && status != CommonStatusCodes.CANCELED ->
            "Google sign-in failed (code $status): ${CommonStatusCodes.getStatusCodeString(status)}"
        msg.contains("10:") || msg.contains("DEVELOPER_ERROR", ignoreCase = true) ->
            "Google sign-in isn't set up for this build yet (OAuth client / SHA-1 mismatch)."
        msg.contains("Drive API has not been used", ignoreCase = true) ||
            msg.contains("disabled", ignoreCase = true) ->
            "The Google Drive API is not enabled for this app's Google Cloud project."
        msg.isNotBlank() -> msg
        else -> "Sign in failed. Please try again."
    }
}

/** Forgets the signed-in Google account on this device. Local drives are kept. */
fun signOutUser(
    context: Context,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        GoogleAccountStore.clear(context)
        onSignOutComplete()
    }
}
