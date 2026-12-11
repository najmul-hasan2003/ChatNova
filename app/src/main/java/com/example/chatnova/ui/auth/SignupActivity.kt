package com.example.chatnova.ui.auth



import android.content.Intent
import android.os.Bundle
import android.util.Patterns
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.ViewModelProvider
import com.example.chatnova.databinding.ActivitySignupBinding
import com.example.chatnova.ui.home.HomeActivity
import com.example.chatnova.viewmodel.AuthUiState
import com.example.chatnova.viewmodel.AuthViewModel

class SignupActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySignupBinding
    private lateinit var viewModel: AuthViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivitySignupBinding.inflate(layoutInflater)
        setContentView(binding.root)

        viewModel = ViewModelProvider(this)[AuthViewModel::class.java]

        binding.btnSignup.setOnClickListener {
            performSignup()
        }

        binding.tvGoLogin.setOnClickListener {
            finish()
        }

        observeAuthState()
    }

    private fun performSignup() {

        val name = binding.etName.text.toString().trim()
        val email = binding.etEmail.text.toString().trim()
        val password = binding.etPassword.text.toString()
        val confirmPassword =
            binding.etConfirmPassword.text.toString()

        binding.etName.error = null
        binding.etEmail.error = null
        binding.etPassword.error = null
        binding.etConfirmPassword.error = null

        if (name.isEmpty()) {
            binding.etName.error = "Name is required"
            binding.etName.requestFocus()
            return
        }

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

        if (password.length < 6) {
            binding.etPassword.error =
                "Password must be at least 6 characters"
            binding.etPassword.requestFocus()
            return
        }

        if (confirmPassword.isEmpty()) {
            binding.etConfirmPassword.error =
                "Confirm your password"
            binding.etConfirmPassword.requestFocus()
            return
        }

        if (password != confirmPassword) {
            binding.etConfirmPassword.error =
                "Passwords do not match"
            binding.etConfirmPassword.requestFocus()
            return
        }

        viewModel.signup(name, email, password)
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

        binding.progressSignup.visibility =
            if (isLoading) View.VISIBLE else View.GONE

        binding.btnSignup.isEnabled = !isLoading
        binding.tvGoLogin.isEnabled = !isLoading
    }

    private fun openHome() {

        val intent = Intent(this, HomeActivity::class.java)

        intent.flags =
            Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK

        startActivity(intent)
        finish()
    }
}
