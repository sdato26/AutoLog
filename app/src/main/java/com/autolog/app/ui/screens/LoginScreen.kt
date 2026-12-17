package com.autolog.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.autolog.app.ui.components.AppCard
import com.autolog.app.ui.components.BrandLogo
import com.autolog.app.ui.components.BrandPanel
import com.autolog.app.ui.components.ChoiceRow
import com.autolog.app.ui.components.PrimaryButton

@Composable
fun LoginScreen(
    onDemoClick: () -> Unit,
    onLoginSuccess: () -> Unit
) {
    if (com.autolog.app.BuildConfig.SUPABASE_URL.isBlank() || com.autolog.app.BuildConfig.SUPABASE_PUBLISHABLE_KEY.isBlank()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("AutoLog", style = MaterialTheme.typography.headlineMedium)
            Text("Для этой сборки доступен демо-гараж.")
            Button(onClick = onDemoClick) { Text("Посмотреть демо-гараж") }
        }
        return
    }
    val viewModel: LoginViewModel = viewModel()
    val uiState by viewModel.uiState.collectAsState()

    LoginForm(
        uiState = uiState,
        onDemoClick = onDemoClick,
        onSignIn = viewModel::signIn,
        onSignUp = viewModel::signUp
    )

    LaunchedEffect(uiState) {
        if (uiState == LoginUiState.Success) onLoginSuccess()
    }
}

@Composable
private fun LoginForm(
    uiState: LoginUiState,
    onDemoClick: () -> Unit,
    onSignIn: (String, String) -> Unit,
    onSignUp: (String, String) -> Unit
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isRegistration by remember { mutableStateOf(false) }
    var showPassword by remember { mutableStateOf(false) }
    val loading = uiState == LoginUiState.Loading

    Column(
        modifier = Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        BrandPanel(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp))
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                BrandLogo()
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "История обслуживания твоего автомобиля",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    color = Color.White
                )
            }
        }

        AppCard(Modifier.widthIn(max = 500.dp).padding(horizontal = 16.dp, vertical = 24.dp)) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                ChoiceRow(
                    options = listOf("Вход", "Регистрация"),
                    selected = if (isRegistration) 1 else 0
                ) { isRegistration = it == 1 }

                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Электронная почта") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Outlined.Email, contentDescription = null) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Пароль") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                imageVector = if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (showPassword) "Скрыть пароль" else "Показать пароль"
                            )
                        }
                    },
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                )
                when (uiState) {
                    is LoginUiState.Error -> Text(
                        text = uiState.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    is LoginUiState.NeedEmailConfirmation -> Text(
                        text = "Подтвердите почту по ссылке из письма",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    else -> Unit
                }
                PrimaryButton(
                    label = if (isRegistration) "Создать аккаунт" else "Войти",
                    onClick = {
                        if (isRegistration) onSignUp(email, password) else onSignIn(email, password)
                    },
                    loading = loading,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        TextButton(onClick = onDemoClick) {
            Text("Посмотреть демо-гараж")
        }
    }
}
