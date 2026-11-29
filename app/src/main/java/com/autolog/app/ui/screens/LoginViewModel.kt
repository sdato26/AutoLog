package com.autolog.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// Состояния экрана входа: пустая форма, идёт запрос, успех или ошибка.
sealed interface LoginUiState {
    data object Idle : LoginUiState
    data object Loading : LoginUiState
    data object Success : LoginUiState
    data class Error(val message: String) : LoginUiState
}

class LoginViewModel : ViewModel() {

    private val _uiState = MutableStateFlow<LoginUiState>(LoginUiState.Idle)
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    fun signIn(email: String, password: String) {
        if (_uiState.value == LoginUiState.Loading) return

        val trimmedEmail = email.trim()
        if (trimmedEmail.isEmpty() || password.isEmpty()) {
            _uiState.value = LoginUiState.Error("Заполните email и пароль")
            return
        }

        _uiState.value = LoginUiState.Loading
        viewModelScope.launch {
            // Здесь позже будет вызов Supabase Auth SDK.
            // Пока имитируем запрос, чтобы проверить экран и состояния.
            kotlinx.coroutines.delay(1000)
            _uiState.value = LoginUiState.Success
        }
    }
}
