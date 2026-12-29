package it.percorsisolari.cioli1917.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun LoginScreen(viewModel: LoginViewModel, expired: Boolean) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var useToken by rememberSaveable { mutableStateOf(false) }
    var email by rememberSaveable { mutableStateOf("") }
    // Secrets stay out of saved instance state.
    var password by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)
        ) {
            Text("Cioli Solar", style = MaterialTheme.typography.headlineLarge)
            Text("Accedi per vedere produzione e incentivi.", style = MaterialTheme.typography.bodyLarge)
            if (expired) Text("Sessione scaduta. Accedi di nuovo.", color = MaterialTheme.colorScheme.error)
            TabRow(selectedTabIndex = if (useToken) 1 else 0) {
                Tab(!useToken, onClick = { useToken = false }, text = { Text("Email") })
                Tab(useToken, onClick = { useToken = true }, text = { Text("Token API") })
            }
            if (useToken) {
                SecretField(token, "Token API", "token") { token = it }
            } else {
                OutlinedTextField(
                    email,
                    onValueChange = { email = it },
                    label = { Text("Email") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth().testTag("email")
                )
                SecretField(password, "Password", "password") { password = it }
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(
                onClick = { if (useToken) viewModel.loginWithToken(token) else viewModel.login(email, password) },
                enabled = !state.busy && if (useToken) token.isNotBlank() else email.isNotBlank() && password.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().testTag("login")
            ) { Text(if (state.busy) "Accesso in corso" else "Accedi") }
        }
    }
}

@Composable
private fun SecretField(value: String, label: String, tag: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth().testTag(tag)
    )
}
