package com.github.keeganwitt.workalcove.ui

import android.app.admin.DevicePolicyManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultCallback
import androidx.activity.result.contract.ActivityResultContract
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.OnApplyWindowInsetsListener
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import com.github.keeganwitt.workalcove.receivers.WorkAlcoveDeviceAdminReceiver
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.github.keeganwitt.workalcove.R
import com.github.keeganwitt.workalcove.util.AuthenticationUtility
import com.github.keeganwitt.workalcove.util.LocalStorageManager
import com.github.keeganwitt.workalcove.util.Utility

class SetupWizardActivity : AppCompatActivity() {
    private var mPolicyManager: DevicePolicyManager? = null
    private var mStorage: LocalStorageManager? = null

    private val mProvisionProfile = registerForActivityResult(ProfileProvisionContract(), ::setupProfileCb)

    override fun onCreate(savedInstanceState: Bundle?) {
        this.enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // The user could click on the "finish provisioning" notification while having removed
        // this activity from the recents stack, in which case the notification will start a new
        // instance of activity
        if (ACTION_PROFILE_PROVISIONED == getIntent().getAction() &&
            Utility.isWorkProfileAvailable(
                this,
            )
        ) {
            // ...in which case we should finish immediately and return to the active UI
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }

        setContentView(R.layout.activity_setup_wizard)
        mPolicyManager = getSystemService<DevicePolicyManager?>(DevicePolicyManager::class.java)
        mStorage = LocalStorageManager.instance
        if (savedInstanceState != null) return
        // Don't use switchToFragment for the first time
        // because we don't want animation for the first fragment
        // (it would have nothing to animate upon, resulting in a black background)
        val initialFragment: Fragment =
            when {
                ACTION_RESUME_SETUP == intent.action -> ActionRequiredFragment()
                Utility.hasOtherWorkProfile(this) -> ExistingProfileFragment()
                else -> ReadyFragment()
            }
        getSupportFragmentManager()
            .beginTransaction()
            .replace(R.id.setup_wizard_container, initialFragment)
            .commit()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // DummyActivity will start this activity with an empty intent
        // once the provision is finalized
        if (ACTION_PROFILE_PROVISIONED == intent.getAction() && Utility.isWorkProfileAvailable(this)) {
            finishWithResult(
                true,
            )
        }
    }

    private fun <T : BaseWizardFragment?> switchToFragment(
        fragment: T?,
        reverseAnimation: Boolean,
    ) {
        getSupportFragmentManager()
            .beginTransaction()
            .setCustomAnimations(
                if (reverseAnimation) R.anim.slide_in_from_left else R.anim.slide_in_from_right,
                if (reverseAnimation) R.anim.slide_out_to_right else R.anim.slide_out_to_left,
            ).replace(R.id.setup_wizard_container, fragment!!)
            .commit()
    }

    private fun finishWithResult(succeeded: Boolean) {
        setResult(if (succeeded) RESULT_OK else RESULT_CANCELED)
        finish()
    }

    private val provisioningDiagnostics: String
        get() {
            val report = StringBuilder()
            val packageManager = getPackageManager()
            report
                .append("Work Alcove provisioning diagnostics\n")
                .append("Device: ")
                .append(Build.MANUFACTURER)
                .append(' ')
                .append(Build.MODEL)
                .append(" ( ")
                .append(Build.DEVICE)
                .append(" )\n")
                .append("Android: ")
                .append(Build.VERSION.RELEASE)
                .append(" / API ")
                .append(Build.VERSION.SDK_INT)
                .append("\n")
                .append("Build: ")
                .append(Build.DISPLAY)
                .append("\n")
                .append("Managed users feature: ")
                .append(packageManager.hasSystemFeature(PackageManager.FEATURE_MANAGED_USERS))
                .append("\n")
                .append("Managed-profile provisioning allowed: ")
                .append(mPolicyManager!!.isProvisioningAllowed(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE))
                .append("\n")

            val provisioningHandler =
                packageManager.resolveActivity(
                    Intent(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE),
                    PackageManager.MATCH_DEFAULT_ONLY,
                )
            report.append("Provisioning handler: ")
            if (provisioningHandler == null || provisioningHandler.activityInfo == null) {
                report.append("not found\n")
            } else {
                report
                    .append(provisioningHandler.activityInfo.packageName)
                    .append('/')
                    .append(provisioningHandler.activityInfo.name)
                    .append('\n')
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val roleHolder =
                    mPolicyManager!!.getDevicePolicyManagementRoleHolderPackage()
                report
                    .append("Device policy role holder: ")
                    .append(if (roleHolder == null) "not configured" else roleHolder)
                    .append(
                        if (roleHolder != null &&
                            isPackageInstalled(roleHolder)
                        ) {
                            " (installed)"
                        } else if (roleHolder == null) {
                            ""
                        } else {
                            " (not installed)"
                        },
                    ).append('\n')
            }

            val partnerProvider =
                packageManager.resolveContentProvider(
                    "com.google.android.setupwizard.partner",
                    0,
                )
            report
                .append("Google SetupWizard partner provider: ")
                .append(if (partnerProvider == null) "not present" else partnerProvider.packageName)
                .append(" (ROM dependent)\n")
            return report.toString()
        }

    @Suppress("deprecation")
    private fun isPackageInstalled(packageName: String): Boolean {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                getPackageManager().getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0),
                )
            } else {
                getPackageManager().getPackageInfo(packageName, 0)
            }
            return true
        } catch (e: PackageManager.NameNotFoundException) {
            return false
        }
    }

    private fun setupProfile() {
        if (Utility.hasOtherWorkProfile(this)) {
            switchToFragment(ExistingProfileFragment(), false)
            return
        }
        if (!mPolicyManager!!.isProvisioningAllowed(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE)) {
            switchToFragment<FailedFragment?>(FailedFragment(), false)
            return
        }

        // The user may have aborted provisioning before without clearing data
        // This can cause issues if the authentication utility thinks we
        // could do authentication due to the presence of keys
        AuthenticationUtility.reset()

        try {
            mProvisionProfile.launch(null)
        } catch (e: ActivityNotFoundException) {
            // How could this fail???
            switchToFragment<FailedFragment?>(FailedFragment(), false)
        }
    }

    private fun setupProfileCb(result: Boolean) {
        if (result) {
            if (Utility.isWorkProfileAvailable(this)) {
                // On Oreo and later versions, since we make use of the activity intent
                // ACTION_PROVISIONING_SUCCESSFUL, the provisioning UI will not finish
                // until that activity returns. In this case, there is really no need for us
                // to do anything else here (and this callback may not even be called because
                // the activity will likely be already finished by this point).
                // There is no need for more action
                finishWithResult(true)
                return
            }

            // Provisioning finished, but we still need to tell the user
            // to click on the notification to bring up Work Alcove inside the
            // profile. Otherwise, the setup will not be complete
            mStorage!!.setBoolean(LocalStorageManager.PREF_IS_SETTING_UP, true)
            switchToFragment<ActionRequiredFragment?>(ActionRequiredFragment(), false)
        } else {
            switchToFragment<FailedFragment?>(FailedFragment(), false)
        }
    }

    class SetupWizardContract : ActivityResultContract<Void?, Boolean>() {
        override fun createIntent(
            context: Context,
            input: Void?,
        ): Intent = Intent(context, SetupWizardActivity::class.java)

        override fun parseResult(
            resultCode: Int,
            intent: Intent?,
        ): Boolean = resultCode == RESULT_OK
    }

    class ResumeSetupContract : ActivityResultContract<Void?, Boolean>() {
        override fun createIntent(
            context: Context,
            input: Void?,
        ): Intent {
            val intent = Intent(context, SetupWizardActivity::class.java)
            intent.setAction(ACTION_RESUME_SETUP)
            return intent
        }

        override fun parseResult(
            resultCode: Int,
            intent: Intent?,
        ): Boolean = resultCode == RESULT_OK
    }

    private class ProfileProvisionContract : ActivityResultContract<Void?, Boolean>() {
        override fun createIntent(
            context: Context,
            input: Void?,
        ): Intent {
            val admin =
                ComponentName(context.getApplicationContext(), WorkAlcoveDeviceAdminReceiver::class.java)
            val intent = Intent(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE)
            intent.putExtra(DevicePolicyManager.EXTRA_PROVISIONING_SKIP_ENCRYPTION, true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.putExtra(DevicePolicyManager.EXTRA_PROVISIONING_ALLOW_OFFLINE, true)
            }
            intent.putExtra(
                DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME,
                admin,
            )
            return intent
        }

        override fun parseResult(
            resultCode: Int,
            intent: Intent?,
        ): Boolean = resultCode == RESULT_OK
    }

    // ==== SetupWizard steps ====
    abstract class BaseWizardFragment : Fragment() {
        protected var mActivity: SetupWizardActivity? = null
        protected var mWizardRoot: View? = null
        protected var mTitle: TextView? = null
        protected var mBackButton: MaterialButton? = null
        protected var mNextButton: MaterialButton? = null
        protected var mProgress: LinearProgressIndicator? = null

        protected abstract val layoutResource: Int
        protected abstract val titleRes: Int

        open fun onNavigateBack() {
            // For sub-classes to implement
        }

        open fun onNavigateNext() {
            // For sub-classes to implement
        }

        override fun onAttach(context: Context) {
            super.onAttach(context)
            mActivity = context as SetupWizardActivity
        }

        override fun onDetach() {
            super.onDetach()
            mActivity = null
        }

        override fun onCreateView(
            inflater: LayoutInflater,
            container: ViewGroup?,
            savedInstanceState: Bundle?,
        ): View? {
            val view = inflater.inflate(this.layoutResource, container, false)
            return view
        }

        override fun onViewCreated(
            view: View,
            savedInstanceState: Bundle?,
        ) {
            super.onViewCreated(view, savedInstanceState)
            mWizardRoot = view.findViewById<View?>(R.id.wizard_root)
            mTitle = view.findViewById<TextView?>(R.id.setup_wizard_title)
            mBackButton = view.findViewById<MaterialButton?>(R.id.setup_wizard_back)
            mNextButton = view.findViewById<MaterialButton?>(R.id.setup_wizard_next)
            mProgress = view.findViewById<LinearProgressIndicator?>(R.id.setup_wizard_progress)

            mTitle!!.setText(this.titleRes)
            mBackButton!!.setText(R.string.setup_wizard_back)
            mNextButton!!.setText(R.string.setup_wizard_next)
            mBackButton!!.setOnClickListener(View.OnClickListener { v: View? -> onNavigateBack() })
            mNextButton!!.setOnClickListener(View.OnClickListener { v: View? -> onNavigateNext() })
            setProgressVisible(false)

            val initialPaddingLeft = mWizardRoot!!.getPaddingLeft()
            val initialPaddingTop = mWizardRoot!!.getPaddingTop()
            val initialPaddingRight = mWizardRoot!!.getPaddingRight()
            val initialPaddingBottom = mWizardRoot!!.getPaddingBottom()
            ViewCompat.setOnApplyWindowInsetsListener(
                mWizardRoot!!,
                OnApplyWindowInsetsListener { v: View?, windowInsets: WindowInsetsCompat? ->
                    val insets = windowInsets!!.getInsets(WindowInsetsCompat.Type.systemBars())
                    v!!.setPadding(
                        initialPaddingLeft,
                        initialPaddingTop + insets.top,
                        initialPaddingRight,
                        initialPaddingBottom + insets.bottom,
                    )
                    WindowInsetsCompat.CONSUMED
                },
            )
        }

        protected fun setProgressVisible(visible: Boolean) {
            mProgress!!.setVisibility(if (visible) View.VISIBLE else View.GONE)
        }

        protected fun setNavigationVisible(
            backVisible: Boolean,
            nextVisible: Boolean,
        ) {
            mBackButton!!.setVisibility(if (backVisible) View.VISIBLE else View.GONE)
            mNextButton!!.setVisibility(if (nextVisible) View.VISIBLE else View.GONE)
        }

        protected fun openMigration() {
            startActivity(Intent(requireContext(), MigrationActivity::class.java))
            // SetupWizardActivity is singleTask; leaving it underneath MigrationActivity
            // would clear MigrationActivity when setup is launched from Step 3.
            mActivity?.finishWithResult(false)
        }

        protected fun showMigration(view: View) {
            val migration = view.findViewById<MaterialButton>(R.id.setup_wizard_migration)
            migration.setVisibility(View.VISIBLE)
            migration.setOnClickListener { openMigration() }
        }
    }

    abstract class TextWizardFragment : BaseWizardFragment() {
        protected abstract val textRes: Int

        override fun onViewCreated(
            view: View,
            savedInstanceState: Bundle?,
        ) {
            super.onViewCreated(view, savedInstanceState)
            val tv = view.findViewById<TextView>(R.id.setup_wizard_generic_text)
            tv.setText(this.textRes)
        }
    }

    class ExistingProfileFragment : TextWizardFragment() {
        override val layoutResource: Int
            get() = R.layout.fragment_setup_wizard_generic_text

        override val titleRes: Int
            get() = R.string.setup_wizard_existing_profile

        override val textRes: Int
            get() = R.string.setup_wizard_existing_profile_text

        override fun onViewCreated(
            view: View,
            savedInstanceState: Bundle?,
        ) {
            super.onViewCreated(view, savedInstanceState)
            view.findViewById<MaterialButton>(R.id.setup_wizard_migration).apply {
                visibility = View.VISIBLE
                setText(R.string.setup_wizard_open_settings)
                setOnClickListener {
                    Utility.openWorkProfileSettings(requireContext())
                }
            }
            mNextButton!!.setText(R.string.migration_title)
        }

        override fun onResume() {
            super.onResume()
            val ctx = requireContext()
            when {
                Utility.isWorkProfileAvailable(ctx) -> mActivity?.finishWithResult(true)
                !Utility.hasOtherWorkProfile(ctx) -> mActivity?.switchToFragment(ReadyFragment(), false)
            }
        }

        override fun onNavigateBack() {
            mActivity?.finishWithResult(false)
        }

        override fun onNavigateNext() {
            openMigration()
        }
    }

    class ReadyFragment : TextWizardFragment() {
        override val layoutResource: Int
            get() = R.layout.fragment_setup_wizard_generic_text

        override val titleRes: Int
            get() = R.string.setup_wizard_ready

        override val textRes: Int
            get() = R.string.setup_wizard_ready_text

        override fun onViewCreated(
            view: View,
            savedInstanceState: Bundle?,
        ) {
            super.onViewCreated(view, savedInstanceState)
            view.findViewById<MaterialButton>(R.id.setup_wizard_help).apply {
                visibility = View.VISIBLE
                setOnClickListener {
                    HelpDialog.forSetup().showNow(parentFragmentManager, HelpDialog.TAG)
                }
            }
        }

        override fun onNavigateBack() {
            mActivity?.finishWithResult(false)
        }

        override fun onNavigateNext() {
            super.onNavigateNext()
            mActivity!!.switchToFragment<PleaseWaitFragment?>(PleaseWaitFragment(), false)
            mActivity!!.setupProfile()
        }
    }

    class PleaseWaitFragment : TextWizardFragment() {
        override val layoutResource: Int
            get() = R.layout.fragment_setup_wizard_generic_text

        override val titleRes: Int
            get() = R.string.setup_wizard_please_wait

        override val textRes: Int
            get() = R.string.setup_wizard_please_wait_text

        override fun onAttach(context: Context) {
            super.onAttach(context)
        }

        override fun onViewCreated(
            view: View,
            savedInstanceState: Bundle?,
        ) {
            super.onViewCreated(view, savedInstanceState)
            setProgressVisible(true)
            setNavigationVisible(false, false)
        }
    }

    class ActionRequiredFragment : TextWizardFragment() {
        override val layoutResource: Int
            get() = R.layout.fragment_setup_wizard_generic_text

        override val titleRes: Int
            get() = R.string.setup_wizard_action_required

        override val textRes: Int
            get() = R.string.setup_wizard_action_required_text

        override fun onViewCreated(
            view: View,
            savedInstanceState: Bundle?,
        ) {
            super.onViewCreated(view, savedInstanceState)
            setProgressVisible(true)
            setNavigationVisible(false, false)
        }
    }

    class FailedFragment : TextWizardFragment() {
        override val layoutResource: Int
            get() = R.layout.fragment_setup_wizard_generic_text

        override val titleRes: Int
            get() = R.string.setup_wizard_failed

        override val textRes: Int
            get() = R.string.setup_wizard_failed_text

        override fun onNavigateNext() {
            super.onNavigateNext()
            mActivity!!.finishWithResult(false)
        }

        override fun onViewCreated(
            view: View,
            savedInstanceState: Bundle?,
        ) {
            super.onViewCreated(view, savedInstanceState)
            setNavigationVisible(false, true)
            showMigration(view)
            mNextButton!!.setText(android.R.string.ok)
            val copyDiagnostics =
                view.findViewById<MaterialButton>(R.id.setup_wizard_copy_diagnostics)
            copyDiagnostics.setVisibility(View.VISIBLE)
            copyDiagnostics.setOnClickListener(
                View.OnClickListener { ignored: View? ->
                    val clipboard =
                        requireContext().getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(
                        ClipData.newPlainText(
                            "Work Alcove provisioning diagnostics",
                            mActivity!!.provisioningDiagnostics,
                        ),
                    )
                    Toast
                        .makeText(
                            requireContext(),
                            R.string.setup_diagnostics_copied,
                            Toast.LENGTH_SHORT,
                        ).show()
                },
            )
        }
    }

    companion object {
        // RESUME_SETUP should be used when MainActivity detects the provisioning has been
        // finished by the system, but Work Alcove inside the profile has never been brought up
        // due to the user having not clicked on the notification yet (on Android 7 or lower).
        // TODO: When we remove support for Android 7, get rid of all of these nonsense :)
        const val ACTION_RESUME_SETUP: String = "com.github.keeganwitt.workalcove.RESUME_SETUP"
        const val ACTION_PROFILE_PROVISIONED: String = "com.github.keeganwitt.workalcove.PROFILE_PROVISIONED"
    }
}
