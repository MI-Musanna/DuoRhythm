package com.duorhythm.app.ui.onboarding

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.duorhythm.app.BuildConfig
import com.duorhythm.app.MainActivity
import com.duorhythm.app.R
import com.duorhythm.app.automation.SmartAutomationManager
import com.duorhythm.app.data.local.db.DatabaseHelper
import com.duorhythm.app.data.local.pref.ProfileManager
import com.duorhythm.app.data.local.pref.UserProfileManager
import com.duorhythm.app.data.repository.DataBackupHelper
import com.duorhythm.app.databinding.ActivityOnboardingBinding
import com.duorhythm.app.ui.common.PermissionRationaleDialogs
import com.duorhythm.app.ui.custom.DuoAlertBanner
import com.duorhythm.app.util.AnimationUtils
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

class OnboardingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOnboardingBinding
    private lateinit var pagerAdapter: OnboardingPagerAdapter

    private var selectedAvatarUriString: String? = null
    private var selectedWorkMode: Boolean = false
    private var selectedCurrency: String = defaultCurrencyForLocale()

    private var draftName: String = ""
    private var draftEmail: String = ""
    private var draftPassword: String = ""
    private var draftInstitution: String = ""
    private var draftDepartment: String = ""
    private var draftSemester: String = ""

    private var permissionsPageView: View? = null
    private var profilePageView: View? = null
    private var launchPageView: View? = null

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshPermissionStates()
        }

    private val storagePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshPermissionStates()
        }

    private val restoreBackupLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            uri?.let { handleRestoreBackup(it) }
        }

    private val pickAvatarLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            uri?.let {
                val savedPath = UserProfileManager.saveAvatarFromUri(this, it)
                selectedAvatarUriString = savedPath ?: it.toString()
                renderAvatarPreview(it)
            }
        }

    private val pageChangeCallback = object : ViewPager2.OnPageChangeCallback() {
        override fun onPageSelected(position: Int) {
            hideSoftKeyboard()
            updateChromeForPage(position)
            if (position == PAGE_PERMISSIONS) {
                refreshPermissionStates()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.let { restoreDraftState(it) }
        configureEdgeToEdgeWindow()

        binding = ActivityOnboardingBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarAndImeInsets()

        setupViewPager()
        setupHeaderAndDockControls()
        setupBackNavigation()
        updateChromeForPage(binding.viewPagerOnboarding.currentItem)
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStates()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_AVATAR_URI, selectedAvatarUriString)
        outState.putBoolean(STATE_WORK_MODE, selectedWorkMode)
        outState.putString(STATE_CURRENCY, selectedCurrency)
        outState.putString(STATE_NAME, draftName)
        outState.putString(STATE_EMAIL, draftEmail)
        outState.putString(STATE_INSTITUTION, draftInstitution)
        outState.putString(STATE_DEPARTMENT, draftDepartment)
        outState.putString(STATE_SEMESTER, draftSemester)
    }

    override fun onDestroy() {
        binding.viewPagerOnboarding.unregisterOnPageChangeCallback(pageChangeCallback)
        permissionsPageView = null
        profilePageView = null
        launchPageView = null
        super.onDestroy()
    }

    private fun restoreDraftState(state: Bundle) {
        selectedAvatarUriString = state.getString(STATE_AVATAR_URI)
        selectedWorkMode = state.getBoolean(STATE_WORK_MODE, false)
        selectedCurrency = state.getString(STATE_CURRENCY, defaultCurrencyForLocale())
        draftName = state.getString(STATE_NAME, "")
        draftEmail = state.getString(STATE_EMAIL, "")
        draftInstitution = state.getString(STATE_INSTITUTION, "")
        draftDepartment = state.getString(STATE_DEPARTMENT, "")
        draftSemester = state.getString(STATE_SEMESTER, "")
    }

    private fun configureEdgeToEdgeWindow() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
    }

    private fun hideSoftKeyboard() {
        val focused = currentFocus
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        if (focused != null) {
            imm?.hideSoftInputFromWindow(focused.windowToken, 0)
            focused.clearFocus()
        } else {
            imm?.hideSoftInputFromWindow(window.decorView.windowToken, 0)
        }
        WindowInsetsControllerCompat(window, window.decorView).hide(WindowInsetsCompat.Type.ime())
    }

    private fun applySystemBarAndImeInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.onboardingContainer) { view, windowInsets ->
            val sysBars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            val cutout = windowInsets.getInsets(WindowInsetsCompat.Type.displayCutout())
            val ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime())
            val insetLeft = maxOf(sysBars.left, cutout.left)
            val insetTop = maxOf(sysBars.top, cutout.top)
            val insetRight = maxOf(sysBars.right, cutout.right)
            val insetBottom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                maxOf(sysBars.bottom, ime.bottom)
            } else {
                sysBars.bottom
            }
            view.setPadding(insetLeft, insetTop, insetRight, insetBottom)
            ViewCompat.onApplyWindowInsets(view, windowInsets)
        }
        binding.dockOnboarding.setPadding(
            binding.dockOnboarding.paddingLeft,
            binding.dockOnboarding.paddingTop,
            binding.dockOnboarding.paddingRight,
            (16f * resources.displayMetrics.density).toInt()
        )
    }

    private fun setupViewPager() {
        pagerAdapter = OnboardingPagerAdapter()
        binding.viewPagerOnboarding.adapter = pagerAdapter
        binding.viewPagerOnboarding.offscreenPageLimit = PAGE_COUNT - 1
        binding.viewPagerOnboarding.registerOnPageChangeCallback(pageChangeCallback)
    }

    private fun setupHeaderAndDockControls() {
        AnimationUtils.attachTactileFeedback(
            binding.btnOnboardingSkip,
            binding.btnOnboardingBack,
            binding.btnOnboardingNext
        )

        binding.btnOnboardingSkip.setOnClickListener {
            hideSoftKeyboard()
            if (isProfileDraftValid(showFeedback = false)) {
                completeOnboardingAndLaunch()
            } else {
                binding.viewPagerOnboarding.setCurrentItem(PAGE_PROFILE, true)
            }
        }

        binding.btnOnboardingBack.setOnClickListener {
            hideSoftKeyboard()
            val current = binding.viewPagerOnboarding.currentItem
            if (current > 0) {
                binding.viewPagerOnboarding.setCurrentItem(current - 1, true)
            }
        }

        binding.btnOnboardingNext.setOnClickListener {
            hideSoftKeyboard()
            val current = binding.viewPagerOnboarding.currentItem
            when {
                current == PAGE_PROFILE -> {
                    if (isProfileDraftValid(showFeedback = true)) {
                        binding.viewPagerOnboarding.setCurrentItem(PAGE_LAUNCH, true)
                    }
                }
                current == PAGE_LAUNCH -> {
                    if (isProfileDraftValid(showFeedback = true)) {
                        completeOnboardingAndLaunch()
                    } else {
                        binding.viewPagerOnboarding.setCurrentItem(PAGE_PROFILE, true)
                    }
                }
                current < PAGE_COUNT - 1 -> {
                    binding.viewPagerOnboarding.setCurrentItem(current + 1, true)
                }
            }
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val current = binding.viewPagerOnboarding.currentItem
                if (current > 0) {
                    binding.viewPagerOnboarding.setCurrentItem(current - 1, true)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun currentAccentColor(): Int {
        val colorRes = if (selectedWorkMode) {
            R.color.accent_emerald_work
        } else {
            R.color.accent_cyan_primary
        }
        return ContextCompat.getColor(this, colorRes)
    }

    private fun updateChromeForPage(position: Int) {
        val safePos = position.coerceIn(0, PAGE_COUNT - 1)
        val accentColor = currentAccentColor()
        val inactiveColor = ContextCompat.getColor(this, R.color.card_stroke)
        val density = resources.displayMetrics.density

        binding.tvOnboardingStep.text = "${safePos + 1} / $PAGE_COUNT"
        binding.btnOnboardingBack.visibility = if (safePos == 0) View.GONE else View.VISIBLE
        binding.btnOnboardingNext.text = when (safePos) {
            0 -> "Get Started"
            PAGE_LAUNCH -> "Launch DuoRhythm"
            else -> "Next"
        }
        binding.btnOnboardingNext.backgroundTintList = ColorStateList.valueOf(accentColor)

        val dots = listOf(binding.dot1, binding.dot2, binding.dot3, binding.dot4, binding.dot5)
        dots.forEachIndexed { index, dot ->
            val isActive = index == safePos
            val targetWidth = if (isActive) (24f * density).toInt() else (6f * density).toInt()
            val lp = dot.layoutParams
            if (lp != null && lp.width != targetWidth) {
                lp.width = targetWidth
                dot.layoutParams = lp
            }
            dot.backgroundTintList = ColorStateList.valueOf(if (isActive) accentColor else inactiveColor)
        }
    }

    private fun bindPermissionsPage(root: View) {
        permissionsPageView = root
        val btnNotifications = root.findViewById<MaterialButton>(R.id.btnGrantNotifications)
        val btnExactAlarm = root.findViewById<MaterialButton>(R.id.btnGrantExactAlarm)
        val btnDnd = root.findViewById<MaterialButton>(R.id.btnGrantDnd)
        val btnStorage = root.findViewById<MaterialButton>(R.id.btnGrantStorage)

        AnimationUtils.attachTactileFeedback(btnNotifications, btnExactAlarm, btnDnd, btnStorage)

        btnNotifications.setOnClickListener {
            if (isNotificationPermissionGranted()) {
                refreshPermissionStates()
                return@setOnClickListener
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                PermissionRationaleDialogs.showNotificationRationale(this) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }

        btnExactAlarm.setOnClickListener {
            if (isExactAlarmPermissionGranted()) {
                refreshPermissionStates()
                return@setOnClickListener
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    val intent = Intent(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                } catch (_: Exception) {
                    openSystemSettingsFallback()
                }
            }
        }

        btnDnd.setOnClickListener {
            if (isDndPermissionGranted()) {
                refreshPermissionStates()
                return@setOnClickListener
            }
            PermissionRationaleDialogs.showDndRationale(this)
        }

        btnStorage.setOnClickListener {
            if (isStoragePermissionGranted()) {
                refreshPermissionStates()
                return@setOnClickListener
            }
            storagePermissionLauncher.launch(storagePermissionName())
        }

        refreshPermissionStates()
    }

    private fun refreshPermissionStates() {
        val root = permissionsPageView ?: return
        val accentColor = currentAccentColor()

        applyPermissionRowState(
            checkView = root.findViewById(R.id.ivCheckNotification),
            button = root.findViewById(R.id.btnGrantNotifications),
            granted = isNotificationPermissionGranted(),
            allowLabel = "Allow Notifications",
            accentColor = accentColor
        )
        applyPermissionRowState(
            checkView = root.findViewById(R.id.ivCheckExactAlarm),
            button = root.findViewById(R.id.btnGrantExactAlarm),
            granted = isExactAlarmPermissionGranted(),
            allowLabel = "Allow Exact Alarms",
            accentColor = accentColor
        )
        applyPermissionRowState(
            checkView = root.findViewById(R.id.ivCheckDnd),
            button = root.findViewById(R.id.btnGrantDnd),
            granted = isDndPermissionGranted(),
            allowLabel = "Allow DND Access",
            accentColor = accentColor
        )
        applyPermissionRowState(
            checkView = root.findViewById(R.id.ivCheckStorage),
            button = root.findViewById(R.id.btnGrantStorage),
            granted = isStoragePermissionGranted(),
            allowLabel = "Allow Media Access",
            accentColor = accentColor
        )
    }

    private fun applyPermissionRowState(
        checkView: ImageView?,
        button: MaterialButton?,
        granted: Boolean,
        allowLabel: String,
        accentColor: Int
    ) {
        if (checkView == null || button == null) return
        if (granted) {
            checkView.visibility = View.VISIBLE
            button.text = "Granted"
            button.isEnabled = false
            button.alpha = 0.85f
            val greenColor = ContextCompat.getColor(this, R.color.neon_green)
            val surfaceColor = ContextCompat.getColor(this, R.color.surface_card)
            button.backgroundTintList = ColorStateList.valueOf(surfaceColor)
            button.strokeColor = ColorStateList.valueOf(greenColor)
            button.strokeWidth = (1f * resources.displayMetrics.density).toInt().coerceAtLeast(1)
            button.setTextColor(greenColor)
        } else {
            checkView.visibility = View.GONE
            button.text = allowLabel
            button.isEnabled = true
            button.alpha = 1.0f
            button.backgroundTintList = ColorStateList.valueOf(accentColor)
            button.strokeWidth = 0
            button.setTextColor(Color.parseColor("#0A0B0E"))
        }
    }

    private fun isNotificationPermissionGranted(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
    }

    private fun isExactAlarmPermissionGranted(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        return alarmManager?.canScheduleExactAlarms() == true
    }

    private fun isDndPermissionGranted(): Boolean {
        return SmartAutomationManager.isNotificationPolicyAccessGranted(this)
    }

    private fun storagePermissionName(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    private fun isStoragePermissionGranted(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            storagePermissionName()
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun bindProfilePage(root: View) {
        profilePageView = root

        val containerAvatar = root.findViewById<View>(R.id.containerOnboardingAvatar)
        val btnModeStudent = root.findViewById<MaterialButton>(R.id.btnModeStudent)
        val btnModeWork = root.findViewById<MaterialButton>(R.id.btnModeWork)
        val btnCurrencyBdt = root.findViewById<MaterialButton>(R.id.btnCurrencyBdt)
        val btnCurrencyUsd = root.findViewById<MaterialButton>(R.id.btnCurrencyUsd)
        val btnCurrencyEur = root.findViewById<MaterialButton>(R.id.btnCurrencyEur)
        val etName = root.findViewById<TextInputEditText>(R.id.etOnboardingName)
        val etEmail = root.findViewById<TextInputEditText>(R.id.etOnboardingEmail)
        val etPassword = root.findViewById<TextInputEditText>(R.id.etOnboardingPassword)
        val etInstitution = root.findViewById<TextInputEditText>(R.id.etOnboardingInstitution)
        val etDepartment = root.findViewById<TextInputEditText>(R.id.etOnboardingDepartment)
        val etSemester = root.findViewById<TextInputEditText>(R.id.etOnboardingSemester)
        val btnRestore = root.findViewById<MaterialButton>(R.id.btnRestoreFromBackupPage)

        AnimationUtils.attachTactileFeedback(
            btnModeStudent,
            btnModeWork,
            btnCurrencyBdt,
            btnCurrencyUsd,
            btnCurrencyEur,
            btnRestore
        )

        // Restore in-memory draft values (always empty initially — no demo defaults)
        if (etName.text?.toString() != draftName) etName.setText(draftName)
        if (etEmail.text?.toString() != draftEmail) etEmail.setText(draftEmail)
        if (etPassword.text?.toString() != draftPassword) etPassword.setText(draftPassword)
        if (etInstitution.text?.toString() != draftInstitution) etInstitution.setText(draftInstitution)
        if (etDepartment.text?.toString() != draftDepartment) etDepartment.setText(draftDepartment)
        if (etSemester.text?.toString() != draftSemester) etSemester.setText(draftSemester)

        etName.doAfterTextChanged {
            draftName = it?.toString().orEmpty()
            etName.error = null
        }
        etEmail.doAfterTextChanged { draftEmail = it?.toString().orEmpty() }
        etPassword.doAfterTextChanged {
            draftPassword = it?.toString().orEmpty()
            etPassword.error = null
        }
        etInstitution.doAfterTextChanged { draftInstitution = it?.toString().orEmpty() }
        etDepartment.doAfterTextChanged { draftDepartment = it?.toString().orEmpty() }
        etSemester.doAfterTextChanged { draftSemester = it?.toString().orEmpty() }

        containerAvatar.setOnClickListener { pickAvatarLauncher.launch("image/*") }
        root.findViewById<ImageView>(R.id.ivOnboardingAvatar).setOnClickListener {
            pickAvatarLauncher.launch("image/*")
        }
        if (!selectedAvatarUriString.isNullOrBlank()) {
            renderAvatarPreview(null)
        }

        btnModeStudent.setOnClickListener {
            if (selectedWorkMode) {
                selectedWorkMode = false
                styleModeButtons(root)
                styleCurrencyButtons(root)
                refreshPermissionStates()
                updateChromeForPage(binding.viewPagerOnboarding.currentItem)
            }
        }
        btnModeWork.setOnClickListener {
            if (!selectedWorkMode) {
                selectedWorkMode = true
                styleModeButtons(root)
                styleCurrencyButtons(root)
                refreshPermissionStates()
                updateChromeForPage(binding.viewPagerOnboarding.currentItem)
            }
        }

        btnCurrencyBdt.setOnClickListener {
            selectedCurrency = "BDT"
            styleCurrencyButtons(root)
        }
        btnCurrencyUsd.setOnClickListener {
            selectedCurrency = "USD"
            styleCurrencyButtons(root)
        }
        btnCurrencyEur.setOnClickListener {
            selectedCurrency = "EUR"
            styleCurrencyButtons(root)
        }

        btnRestore.setOnClickListener { restoreBackupLauncher.launch("*/*") }

        styleModeButtons(root)
        styleCurrencyButtons(root)
    }

    private fun styleModeButtons(root: View) {
        val btnStudent = root.findViewById<MaterialButton>(R.id.btnModeStudent) ?: return
        val btnWork = root.findViewById<MaterialButton>(R.id.btnModeWork) ?: return
        val cyan = ContextCompat.getColor(this, R.color.accent_cyan_primary)
        val emerald = ContextCompat.getColor(this, R.color.accent_emerald_work)
        val surface = ContextCompat.getColor(this, R.color.surface_card)
        val stroke = ContextCompat.getColor(this, R.color.card_stroke)
        val secondary = ContextCompat.getColor(this, R.color.text_secondary)
        val darkText = Color.parseColor("#0A0B0E")

        if (!selectedWorkMode) {
            btnStudent.backgroundTintList = ColorStateList.valueOf(cyan)
            btnStudent.strokeColor = ColorStateList.valueOf(cyan)
            btnStudent.setTextColor(darkText)

            btnWork.backgroundTintList = ColorStateList.valueOf(surface)
            btnWork.strokeColor = ColorStateList.valueOf(stroke)
            btnWork.setTextColor(secondary)
        } else {
            btnWork.backgroundTintList = ColorStateList.valueOf(emerald)
            btnWork.strokeColor = ColorStateList.valueOf(emerald)
            btnWork.setTextColor(darkText)

            btnStudent.backgroundTintList = ColorStateList.valueOf(surface)
            btnStudent.strokeColor = ColorStateList.valueOf(stroke)
            btnStudent.setTextColor(secondary)
        }
    }

    private fun styleCurrencyButtons(root: View) {
        val buttons = mapOf(
            "BDT" to root.findViewById<MaterialButton>(R.id.btnCurrencyBdt),
            "USD" to root.findViewById<MaterialButton>(R.id.btnCurrencyUsd),
            "EUR" to root.findViewById<MaterialButton>(R.id.btnCurrencyEur)
        )
        val accent = currentAccentColor()
        val surface = ContextCompat.getColor(this, R.color.surface_card)
        val stroke = ContextCompat.getColor(this, R.color.card_stroke)
        val secondary = ContextCompat.getColor(this, R.color.text_secondary)
        val darkText = Color.parseColor("#0A0B0E")

        buttons.forEach { (code, button) ->
            if (button == null) return@forEach
            val isSelected = selectedCurrency == code
            button.backgroundTintList = ColorStateList.valueOf(if (isSelected) accent else surface)
            button.strokeColor = ColorStateList.valueOf(if (isSelected) accent else stroke)
            button.setTextColor(if (isSelected) darkText else secondary)
        }
    }

    private fun renderAvatarPreview(fallbackUri: Uri?) {
        val ivAvatar = profilePageView?.findViewById<ImageView>(R.id.ivOnboardingAvatar) ?: return
        try {
            val bitmap = UserProfileManager.loadCircularAvatarBitmap(this, 128)
            if (bitmap != null) {
                ivAvatar.imageTintList = null
                ivAvatar.setImageBitmap(bitmap)
            } else if (fallbackUri != null) {
                ivAvatar.imageTintList = null
                ivAvatar.setImageURI(fallbackUri)
            }
        } catch (_: Exception) {
            if (fallbackUri != null) {
                ivAvatar.imageTintList = null
                ivAvatar.setImageURI(fallbackUri)
            }
        }
    }

    private fun bindLaunchPage(root: View) {
        launchPageView = root
        val btnGitHubStar = root.findViewById<MaterialButton>(R.id.btnGitHubStar)
        val btnContact = root.findViewById<MaterialButton>(R.id.btnContact)
        val btnReportBug = root.findViewById<MaterialButton>(R.id.btnReportBug)

        AnimationUtils.attachTactileFeedback(btnGitHubStar, btnContact, btnReportBug)

        btnGitHubStar.setOnClickListener { openExternalUrl(GITHUB_REPO_URL) }
        btnContact.setOnClickListener { openExternalUrl(CONTACT_URL) }
        btnReportBug.setOnClickListener {
            val bugUrl = buildBugReportUrl(
                versionName = BuildConfig.VERSION_NAME,
                sdkInt = Build.VERSION.SDK_INT,
                model = Build.MODEL
            )
            openExternalUrl(bugUrl)
        }
    }

    private fun openExternalUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            DuoAlertBanner.error(this, "Could not open link on this device.")
        }
    }

    private fun openSystemSettingsFallback() {
        try {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        } catch (_: Exception) {
            DuoAlertBanner.error(this, "Could not open system settings.")
        }
    }

    private fun isProfileDraftValid(showFeedback: Boolean): Boolean {
        val name = draftName.trim()
        val password = draftPassword.trim()

        if (name.length < 2) {
            if (showFeedback) {
                profilePageView?.findViewById<TextInputEditText>(R.id.etOnboardingName)?.error =
                    "Enter at least 2 characters"
                DuoAlertBanner.error(this, "Please enter your name (at least 2 characters).")
            }
            return false
        }

        if (password.isNotEmpty() && password.length < 4) {
            if (showFeedback) {
                profilePageView?.findViewById<TextInputEditText>(R.id.etOnboardingPassword)?.error =
                    "Use at least 4 characters or leave blank"
                DuoAlertBanner.error(this, "Password must be at least 4 characters (or leave blank).")
            }
            return false
        }

        return true
    }

    private fun completeOnboardingAndLaunch() {
        val name = draftName.trim()
        val password = draftPassword.trim()
        val avatarPath = selectedAvatarUriString ?: ""

        ProfileManager.createInitialProfile(
            context = this,
            name = name,
            password = password,
            avatarUri = avatarPath,
            email = draftEmail.trim(),
            institution = draftInstitution.trim(),
            department = draftDepartment.trim(),
            semester = draftSemester.trim()
        )

        getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE).edit()
            .putBoolean("is_work_mode", selectedWorkMode)
            .putString("selected_currency", selectedCurrency)
            .putBoolean("pref_onboarding_completed", true)
            .apply()

        getSharedPreferences("app_prefs", Context.MODE_PRIVATE).edit()
            .putBoolean("is_work_mode", selectedWorkMode)
            .apply()

        getSharedPreferences("${packageName}_preferences", Context.MODE_PRIVATE).edit()
            .putBoolean("pref_onboarding_completed", true)
            .apply()

        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        startActivity(intent)
        finish()
    }

    private fun handleRestoreBackup(uri: Uri) {
        try {
            val content = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            if (!content.isNullOrBlank()) {
                val db = DatabaseHelper.getInstance(this)
                val success = db.importFullDatabaseFromJson(content)
                if (success) {
                    try {
                        val root = JSONObject(content)
                        DataBackupHelper.restoreProfileAvatarsFromJson(this, root)
                        DataBackupHelper.restoreAttachmentsFromJson(this, root)
                        DataBackupHelper.restoreUiPreferencesFromJson(this, root)
                    } catch (_: Exception) {}

                    ProfileManager.setOnboardingCompleted(this, true)
                    getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE).edit()
                        .putBoolean("pref_onboarding_completed", true)
                        .apply()
                    getSharedPreferences("${packageName}_preferences", Context.MODE_PRIVATE).edit()
                        .putBoolean("pref_onboarding_completed", true)
                        .apply()

                    DuoAlertBanner.success(this, "Backup restored successfully!")
                    val intent = Intent(this, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                    }
                    startActivity(intent)
                    finish()
                    return
                }
            }
            DuoAlertBanner.error(this, "Failed to restore backup file.")
        } catch (e: Exception) {
            DuoAlertBanner.error(this, "Error reading backup: ${e.message}")
        }
    }

    private inner class OnboardingPagerAdapter : RecyclerView.Adapter<OnboardingPagerAdapter.PageViewHolder>() {

        private val pageLayouts = intArrayOf(
            R.layout.item_onboarding_welcome,
            R.layout.item_onboarding_features,
            R.layout.item_onboarding_permissions,
            R.layout.item_onboarding_profile,
            R.layout.item_onboarding_launch
        )

        override fun getItemCount(): Int = pageLayouts.size

        override fun getItemViewType(position: Int): Int = position

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(pageLayouts[viewType], parent, false)
            view.layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            return PageViewHolder(view)
        }

        override fun onBindViewHolder(holder: PageViewHolder, position: Int) {
            when (position) {
                PAGE_PERMISSIONS -> bindPermissionsPage(holder.itemView)
                PAGE_PROFILE -> bindProfilePage(holder.itemView)
                PAGE_LAUNCH -> bindLaunchPage(holder.itemView)
            }
        }

        override fun onViewRecycled(holder: PageViewHolder) {
            super.onViewRecycled(holder)
            when (holder.itemView) {
                permissionsPageView -> permissionsPageView = null
                profilePageView -> profilePageView = null
                launchPageView -> launchPageView = null
            }
        }

        inner class PageViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView)
    }

    companion object {
        private const val PAGE_COUNT = 5
        private const val PAGE_PERMISSIONS = 2
        private const val PAGE_PROFILE = 3
        private const val PAGE_LAUNCH = 4

        private const val STATE_AVATAR_URI = "state_avatar_uri"
        private const val STATE_WORK_MODE = "state_work_mode"
        private const val STATE_CURRENCY = "state_currency"
        private const val STATE_NAME = "state_name"
        private const val STATE_EMAIL = "state_email"
        private const val STATE_INSTITUTION = "state_institution"
        private const val STATE_DEPARTMENT = "state_department"
        private const val STATE_SEMESTER = "state_semester"

        private const val GITHUB_REPO_URL = "https://github.com/MI-Musanna/DuoRhythm"
        private const val CONTACT_URL = "https://taplink.cc/mi2007"
        private const val ISSUES_NEW_URL = "https://github.com/MI-Musanna/DuoRhythm/issues/new"

        private fun defaultCurrencyForLocale(): String {
            return if (Locale.getDefault().country.equals("BD", ignoreCase = true)) "BDT" else "USD"
        }

        fun buildBugReportUrl(versionName: String, sdkInt: Int, model: String): String {
            val title = "[Bug] DuoRhythm v$versionName"
            val body = buildString {
                appendLine("**App Version:** $versionName")
                appendLine("**Android API:** $sdkInt")
                appendLine("**Device Model:** $model")
                appendLine()
                appendLine("**Steps to Reproduce:**")
                appendLine("1. ")
                appendLine()
                appendLine("**Expected Behavior:**")
                appendLine()
                appendLine("**Actual Behavior:**")
            }
            val encodedTitle = URLEncoder.encode(title, "UTF-8")
            val encodedBody = URLEncoder.encode(body, "UTF-8")
            return "$ISSUES_NEW_URL?title=$encodedTitle&body=$encodedBody"
        }
    }
}
