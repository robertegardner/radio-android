package io.rg2.radio.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.net.toUri
import io.rg2.radio.RadioApp
import io.rg2.radio.auth.AuthRedirectActivity
import io.rg2.radio.auth.AuthStatus
import io.rg2.radio.auth.Pkce
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AccountRoute(
    modifier: Modifier = Modifier,
    onTextFocusChanged: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val container = (context.applicationContext as RadioApp).container
    val status by container.auth.status.collectAsState()
    val scope = rememberCoroutineScope()

    var radioUrl by rememberSaveable { mutableStateOf(container.settingsStore.baseUrl) }
    var scannerUrl by rememberSaveable { mutableStateOf(container.settingsStore.scannerBaseUrl) }
    var wxUrl by rememberSaveable { mutableStateOf(container.settingsStore.wxBaseUrl) }
    var streamUrl by rememberSaveable { mutableStateOf(container.settingsStore.streamBaseUrl) }
    var savedNote by rememberSaveable { mutableStateOf("") }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("ACCOUNT", style = MaterialTheme.typography.titleLarge)
        Text(
            when (val s = status) {
                AuthStatus.SignedOut -> "Not signed in — works on LAN; sign in to listen away from home."
                AuthStatus.Expired -> "Session expired — sign in again."
                is AuthStatus.SignedIn -> "Signed in as ${s.username} (${if (s.isAdmin) "admin" else "family"})"
            },
        )
        if (status is AuthStatus.SignedIn) {
            OutlinedButton(
                onClick = {
                    scope.launch { withContext(Dispatchers.IO) { container.auth.signOut() } }
                },
                modifier = Modifier.adaptiveInteractive(),
            ) { Text("Sign out", maxLines = 1, softWrap = false) }
        } else {
            Button(
                onClick = { startSignIn(context, container.authConfig) },
                modifier = Modifier.adaptiveInteractive(),
            ) { Text("Sign in", maxLines = 1, softWrap = false) }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Server Endpoints", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = radioUrl,
                    onValueChange = { radioUrl = it },
                    label = { Text("Radio API URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().onFocusChanged { onTextFocusChanged(it.isFocused) },
                )
                OutlinedTextField(
                    value = scannerUrl,
                    onValueChange = { scannerUrl = it },
                    label = { Text("Scanner API URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().onFocusChanged { onTextFocusChanged(it.isFocused) },
                )
                OutlinedTextField(
                    value = wxUrl,
                    onValueChange = { wxUrl = it },
                    label = { Text("Weather API URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().onFocusChanged { onTextFocusChanged(it.isFocused) },
                )
                OutlinedTextField(
                    value = streamUrl,
                    onValueChange = { streamUrl = it },
                    label = { Text("Icecast Stream URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().onFocusChanged { onTextFocusChanged(it.isFocused) },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = {
                            container.settingsStore.updateUrls(radioUrl, scannerUrl, wxUrl, streamUrl)
                            savedNote = "Saved endpoints"
                        },
                        modifier = Modifier.adaptiveInteractive(),
                    ) { Text("Save", maxLines = 1, softWrap = false) }
                    if (savedNote.isNotBlank()) {
                        Text(savedNote, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

private fun startSignIn(context: Context, config: io.rg2.radio.auth.AuthConfig) {
    val verifier = Pkce.newVerifier()
    val state = Pkce.newState()
    context.getSharedPreferences(AuthRedirectActivity.PENDING_PREFS, Context.MODE_PRIVATE).edit {
        putString("pkce_verifier", verifier)
        putString("pkce_state", state)
    }
    context.startActivity(
        Intent(Intent.ACTION_VIEW, Pkce.authorizeUrl(config, Pkce.challenge(verifier), state).toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
