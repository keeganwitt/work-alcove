package com.github.keeganwitt.workalcove.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.github.keeganwitt.workalcove.R
import com.github.keeganwitt.workalcove.util.LocalStorageManager
import com.github.keeganwitt.workalcove.util.Utility
import com.google.android.material.button.MaterialButton

class WelcomeModeActivity : AppCompatActivity() {
    private val setUpProfile =
        registerForActivityResult(SetupWizardActivity.SetupWizardContract()) { completed ->
            if (completed) openManager()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Utility.isProfileOwner(this)) {
            Utility.hideMainActivityInManagedProfile(this)
            finish()
            return
        }

        val storage = LocalStorageManager.instance
        if (storage.getBoolean(LocalStorageManager.PREF_HAS_SETUP) ||
            storage.getBoolean(LocalStorageManager.PREF_IS_SETTING_UP) ||
            Utility.isWorkProfileAvailable(this)
        ) {
            openManager()
            return
        }

        setContentView(R.layout.activity_welcome_mode)
        findViewById<View>(R.id.welcome_content_root).apply {
            val (left, top, right, bottom) = listOf(paddingLeft, paddingTop, paddingRight, paddingBottom)
            ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                view.setPadding(left + bars.left, top + bars.top, right + bars.right, bottom + bars.bottom)
                insets
            }
        }
        findViewById<MaterialButton>(R.id.welcome_continue_button).setOnClickListener {
            setUpProfile.launch(null)
        }
        findViewById<MaterialButton>(R.id.welcome_migrate_button).setOnClickListener {
            startActivity(Intent(this, MigrationActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        if (!isFinishing && Utility.isWorkProfileAvailable(this)) {
            openManager()
        }
    }

    private fun openManager() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
