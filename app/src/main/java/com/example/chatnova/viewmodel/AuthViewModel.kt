package com.example.chatnova.viewmodel


import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.example.chatnova.data.repository.AuthRepository

sealed class AuthUiState {

    object Idle : AuthUiState()

    object Loading : AuthUiState()

    data class Success(
        val message: String,
        val navigateToHome: Boolean
    ) : AuthUiState()

    data class Error(
        val message: String
    ) : AuthUiState()
}

class AuthViewModel : ViewModel() {

    private val repository: AuthRepository by lazy {
        AuthRepository()
    }

    private val _authState =
        MutableLiveData<AuthUiState>(AuthUiState.Idle)

    val authState: LiveData<AuthUiState> = _authState

    fun login(email: String, password: String) {

        _authState.value = AuthUiState.Loading

        repository.login(email, password) { success, error ->

            if (success) {
                _authState.value = AuthUiState.Success(
                    message = "Login successful!",
                    navigateToHome = true
                )
            } else {
                _authState.value = AuthUiState.Error(
                    error ?: "Login failed."
                )
            }
        }
    }

    fun signup(
        name: String,
        email: String,
        password: String
    ) {

        _authState.value = AuthUiState.Loading

        repository.signup(
            name,
            email,
            password
        ) { success, error ->

            if (success) {
                _authState.value = AuthUiState.Success(
                    message = error ?: "Account created successfully!",
                    navigateToHome = true
                )
            } else {
                _authState.value = AuthUiState.Error(
                    error ?: "Signup failed."
                )
            }
        }
    }

    fun resetPassword(email: String) {

        _authState.value = AuthUiState.Loading

        repository.resetPassword(email) { success, error ->

            if (success) {
                _authState.value = AuthUiState.Success(
                    message = "Password reset email sent.",
                    navigateToHome = false
                )
            } else {
                _authState.value = AuthUiState.Error(
                    error ?: "Could not send reset email."
                )
            }
        }
    }

    fun resetState() {
        _authState.value = AuthUiState.Idle
    }
}
