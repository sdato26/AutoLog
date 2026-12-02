package com.autolog.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.autolog.app.data.SupabaseProvider
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface LoginUiState {
    data object Idle : LoginUiState
    data object Loading : LoginUiState
    data object Success : LoginUiState
    data object NeedEmailConfirmation : LoginUiState
    data class Error(val message: String) : LoginUiState
}

class LoginViewModel : ViewModel() {

    private val client = SupabaseProvider.client

    private val _uiState = MutableStateFlow<LoginUiState>(LoginUiState.Idle)
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            client.auth.sessionStatus.collect { status ->
                if (status is SessionStatus.Authenticated) {
                    _uiState.value = LoginUiState.Success
                }
            }
        }
    }

    fun signIn(email: String, password: String) {
        if (_uiState.value == LoginUiState.Loading) return
        val trimmedEmail = email.trim()
        if (trimmedEmail.isEmpty() || password.isEmpty()) {
            _uiState.value = LoginUiState.Error("Заполните email и пароль")
            return
        }
        _uiState.value = LoginUiState.Loading
        viewModelScope.launch {
            try {
                client.auth.signInWith(Email) {
                    this.email = trimmedEmail
                    this.password = password
                }
                if (client.auth.currentSessionOrNull() == null) {
                    _uiState.value = LoginUiState.Error("Не удалось войти. Проверьте данные.")
                }
            } catch (e: Exception) {
                _uiState.value = LoginUiState.Error("Ошибка входа: проверьте email и пароль")
            }
        }
    }

    fun signUp(email: String, password: String) {
        if (_uiState.value == LoginUiState.Loading) return
        val trimmedEmail = email.trim()
        if (trimmedEmail.isEmpty() || password.isEmpty()) {
            _uiState.value = LoginUiState.Error("Заполните email и пароль")
            return
        }
        _uiState.value = LoginUiState.Loading
        viewModelScope.launch {
            try {
                client.auth.signUpWith(Email) {
                    this.email = trimmedEmail
                    this.password = password
                }
                if (client.auth.currentSessionOrNull() == null) {
                    _uiState.value = LoginUiState.NeedEmailConfirmation
                }
            } catch (e: Exception) {
                _uiState.value = LoginUiState.Error("Ошибка регистрации: попробуйте другой email")
            }
        }
    }
}
