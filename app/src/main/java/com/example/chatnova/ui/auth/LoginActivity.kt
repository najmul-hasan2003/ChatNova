package com.example.chatnova.ui.auth


import android.content.Intent
import android.os.Bundle
import android.util.Patterns
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.ViewModelProvider
import com.example.chatnova.databinding.ActivityLoginBinding
import com.example.chatnova.ui.home.HomeActivity
import com.example.chatnova.viewmodel.AuthUiState
import com.example.chatnova.viewmodel.AuthViewModel
import com.example.chatnova.data.repository.AuthRepository

class LoginActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLoginBinding
    private lateinit var viewModel: AuthViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)

        viewModel = ViewModelProvider(this)[AuthViewModel::class.java]

        binding.btnLogin.setOnClickListener {
            performLogin()
        }

        binding.tvGoSignup.setOnClickListener {
            startActivity(
                Intent(this, SignupActivity::class.java)
            )
        }

        binding.tvForgotPassword.setOnClickListener {
            performPasswordReset()
        }

        observeAuthState()
    }

    override fun onStart() {
        super.onStart()

        val currentUser = AuthRepository().getCurrentUser()

        if (currentUser != null) {
            openHome()
        }
    }

    private fun performLogin() {

        val email = binding.etEmail.text.toString().trim()
        val password = binding.etPassword.text.toString()

        binding.etEmail.error = null
        binding.etPassword.error = null

        if (email.isEmpty()) {
            binding.etEmail.error = "Email is required"
            binding.etEmail.requestFocus()
            return
        }

        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            binding.etEmail.error = "Enter a valid email"
            binding.etEmail.requestFocus()
            return
        }

        if (password.isEmpty()) {
            binding.etPassword.error = "Password is required"
            binding.etPassword.requestFocus()
            return
        }

        viewModel.login(email, password)
    }

    private fun performPasswordReset() {

        val email = binding.etEmail.text.toString().trim()

        if (email.isEmpty()) {
            binding.etEmail.error =
                "Enter your email first"
            binding.etEmail.requestFocus()
            return
        }

        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            binding.etEmail.error = "Enter a valid email"
            return
        }

        viewModel.resetPassword(email)
    }

    private fun observeAuthState() {

        viewModel.authState.observe(this) { state ->

            when (state) {

                is AuthUiState.Idle -> {
                    setLoading(false)
                }

                is AuthUiState.Loading -> {
                    setLoading(true)
                }

                is AuthUiState.Success -> {

                    setLoading(false)

                    Toast.makeText(
                        this,
                        state.message,
                        Toast.LENGTH_LONG
                    ).show()

                    if (state.navigateToHome) {
                        openHome()
                    } else {
                        viewModel.resetState()
                    }
                }

                is AuthUiState.Error -> {

                    setLoading(false)

                    Toast.makeText(
                        this,
                        state.message,
                        Toast.LENGTH_LONG
                    ).show()

                    viewModel.resetState()
                }
            }
        }
    }

    private fun setLoading(isLoading: Boolean) {

        binding.progressLogin.visibility =
            if (isLoading) View.VISIBLE else View.GONE

        binding.btnLogin.isEnabled = !isLoading
        binding.tvGoSignup.isEnabled = !isLoading
        binding.tvForgotPassword.isEnabled = !isLoading
    }

    private fun openHome() {

        val homeIntent = Intent(this, HomeActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TASK

            // Firebase's system-rendered background notification opens the
            // launcher and forwards its data payload in the launch intent.
            // Preserve it so HomeActivity can route the call to CallActivity.
            intent.extras?.let { launchExtras ->
                putExtras(launchExtras)
            }
        }

        startActivity(homeIntent)
        finish()
    }
}
