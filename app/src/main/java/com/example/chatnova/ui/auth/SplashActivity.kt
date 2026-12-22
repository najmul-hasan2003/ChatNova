package com.example.chatnova.ui.auth

import android.animation.ObjectAnimator
import android.content.Intent
import android.os.Bundle
import android.view.animation.LinearInterpolator
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.example.chatnova.databinding.ActivitySplashBinding

class SplashActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySplashBinding
    private var progressAnimator: ObjectAnimator? = null
    private val continueToLogin = Runnable { openLogin() }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        binding = ActivitySplashBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.splashTitle.post {
            val title = binding.splashTitle
            if (title.width > 0) {
                title.paint.shader = android.graphics.LinearGradient(
                    0f,
                    0f,
                    title.width.toFloat(),
                    0f,
                    intArrayOf(
                        android.graphics.Color.WHITE,
                        android.graphics.Color.WHITE,
                        android.graphics.Color.rgb(139, 53, 215),
                        android.graphics.Color.rgb(8, 185, 216)
                    ),
                    floatArrayOf(0f, 0.40f, 0.69f, 1f),
                    android.graphics.Shader.TileMode.CLAMP
                )
                title.invalidate()
            }
        }

        binding.splashTrack.post {
            val indicator = binding.splashProgress
            progressAnimator = ObjectAnimator.ofFloat(
                indicator,
                "translationX",
                -indicator.width.toFloat(),
                binding.splashTrack.width.toFloat()
            ).apply {
                duration = 1_100L
                repeatCount = ObjectAnimator.INFINITE
                interpolator = LinearInterpolator()
                start()
            }
        }

        binding.splashRoot.postDelayed(continueToLogin, MINIMUM_BRAND_SCREEN_MS)
    }

    private fun openLogin() {
        if (isFinishing || isDestroyed) return

        val loginIntent = Intent(this, LoginActivity::class.java).apply {
            action = intent.action
            data = intent.data
            intent.extras?.let(::putExtras)
        }
        startActivity(loginIntent)
        finish()
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    override fun onDestroy() {
        binding.splashRoot.removeCallbacks(continueToLogin)
        progressAnimator?.cancel()
        progressAnimator = null
        super.onDestroy()
    }

    private companion object {
        const val MINIMUM_BRAND_SCREEN_MS = 720L
    }
}