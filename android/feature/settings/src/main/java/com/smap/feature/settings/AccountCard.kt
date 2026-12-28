@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.settings

import android.app.Activity
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.smap.core.designsystem.component.SMapActionRow
import com.smap.core.designsystem.component.SMapButton
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun AccountCard(
    model: SettingsViewModel,
    activity: Activity,
    url: String,
    clientId: String,
    hazeState: HazeState?
) {
    val account by model.session.collectAsState()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val credentials = remember(activity) { CredentialManager.create(activity) }
    SettingsCard(hazeState = hazeState) {
        Text(account?.displayName?.ifBlank { account?.email.orEmpty() } ?: stringResource(R.string.guest))
        AccountAction(signedIn = account != null, enabled = !busy) {
            busy = true
            failed = false
            scope.launch {
                try {
                    if (account == null) {
                        if (clientId.isBlank()) {
                            failed = true
                        } else {
                            val token = googleToken(activity, credentials, clientId)
                            failed = !model.login(url, token)
                        }
                    } else {
                        model.logout()
                        credentials.clearCredentialState(ClearCredentialStateRequest())
                    }
                } catch (_: GetCredentialCancellationException) {
                    failed = false
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed = true
                } finally {
                    busy = false
                }
            }
        }
        if (failed) Text(stringResource(R.string.account_error))
    }
}

@Composable
fun AccountAction(signedIn: Boolean, enabled: Boolean, click: () -> Unit) {
    SMapActionRow {
        SMapButton(
            text = stringResource(if (signedIn) R.string.logout else R.string.login),
            onClick = click,
            enabled = enabled
        )
    }
}

private suspend fun googleToken(activity: Activity, credentials: CredentialManager, clientId: String): String {
    val option = GetSignInWithGoogleOption.Builder(clientId).build()
    val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
    val credential = credentials.getCredential(activity, request).credential
    require(credential is CustomCredential)
    require(credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)
    return GoogleIdTokenCredential.createFrom(credential.data).idToken
}
