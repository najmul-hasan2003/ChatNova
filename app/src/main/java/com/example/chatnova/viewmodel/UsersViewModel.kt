package com.example.chatnova.viewmodel

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.example.chatnova.data.model.ChatUser
import com.example.chatnova.data.repository.UserRepository

sealed class UsersUiState {
    object Loading : UsersUiState()

    data class Success(
        val users: List<ChatUser>
    ) : UsersUiState()

    object Empty : UsersUiState()

    data class Error(
        val message: String
    ) : UsersUiState()
}

class UsersViewModel : ViewModel() {

    private val repository = UserRepository()

    private val _usersState =
        MutableLiveData<UsersUiState>()

    val usersState: LiveData<UsersUiState> =
        _usersState

    fun loadUsers(currentUid: String) {

        _usersState.value = UsersUiState.Loading

        repository.getUsers(
            currentUid = currentUid,
            onSuccess = { users ->

                if (users.isEmpty()) {
                    _usersState.postValue(UsersUiState.Empty)
                } else {
                    _usersState.postValue(
                        UsersUiState.Success(users)
                    )
                }
            },
            onError = { error ->
                _usersState.postValue(
                    UsersUiState.Error(error)
                )
            }
        )
    }
}
