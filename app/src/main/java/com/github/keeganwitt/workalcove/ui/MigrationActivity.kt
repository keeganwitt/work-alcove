package com.github.keeganwitt.workalcove.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.UserManager
import android.provider.Settings
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.github.keeganwitt.workalcove.R
import com.github.keeganwitt.workalcove.core.MigrationFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MigrationActivity : AppCompatActivity() {
    private lateinit var model: MigrationViewModel

    private val selectFiles =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files ->
            if (files.isNotEmpty()) model.backUp(files)
        }

    private val selectDestination =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder ->
            if (folder != null) model.restore(folder)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val userManager = getSystemService(UserManager::class.java)
        val personalStorage =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                !userManager.isManagedProfile
            } else {
                userManager.isSystemUser
            }
        if (!personalStorage) {
            Toast.makeText(this, R.string.migration_use_personal, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        setContentView(R.layout.activity_migration)
        val root = findViewById<View>(R.id.migration_root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val padding = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            view.setPadding(padding.left, padding.top, padding.right, padding.bottom)
            insets
        }

        model = ViewModelProvider(this)[MigrationViewModel::class.java]
        val preferences = getSharedPreferences("migration", MODE_PRIVATE)
        findViewById<TextInputEditText>(R.id.migration_checklist).apply {
            setText(preferences.getString("checklist", ""))
            doAfterTextChanged { text ->
                preferences.edit { putString("checklist", text.toString()) }
            }
        }

        val backup = findViewById<MaterialButton>(R.id.migration_backup)
        val restore = findViewById<MaterialButton>(R.id.migration_restore)
        val settings = findViewById<MaterialButton>(R.id.migration_settings)
        val status = findViewById<TextView>(R.id.migration_status)
        backup.setOnClickListener { selectFiles.launch(arrayOf("*/*")) }
        restore.setOnClickListener { selectDestination.launch(null) }
        settings.setOnClickListener { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        findViewById<MaterialButton>(R.id.migration_done).setOnClickListener { finish() }

        model.state.observe(this) { state ->
            backup.isEnabled = !state.busy
            restore.isEnabled = !state.busy && state.backups.isNotEmpty()
            settings.isEnabled = !state.busy
            status.text =
                buildList {
                    if (state.busy) add(getString(R.string.migration_copying))
                    val result = state.result
                    if (result != null) {
                        add(getString(R.string.migration_verified, result.verified))
                        if (result.failed.isNotEmpty()) {
                            add(getString(R.string.migration_failed, result.failed.joinToString(", ")))
                        }
                    }
                    add(
                        if (state.backups.isEmpty()) {
                            getString(R.string.migration_no_files)
                        } else {
                            getString(R.string.migration_saved_files, state.backups.joinToString("\n"))
                        },
                    )
                }.joinToString("\n\n")
        }
    }
}

internal class MigrationViewModel(
    application: Application,
) : AndroidViewModel(application) {
    private val files = MigrationFiles(application)
    val state = MutableLiveData(State(backups = files.backups()))

    fun backUp(uris: List<Uri>) = transfer { files.backUp(uris) }

    fun restore(folder: Uri) = transfer { files.restore(folder) }

    private fun transfer(action: () -> MigrationFiles.Result) {
        if (state.value?.busy == true) return
        state.value = State(backups = files.backups(), busy = true)
        viewModelScope.launch {
            state.value =
                withContext(Dispatchers.IO) {
                    val result = action()
                    State(backups = files.backups(), result = result)
                }
        }
    }

    data class State(
        val backups: List<String>,
        val busy: Boolean = false,
        val result: MigrationFiles.Result? = null,
    )
}
