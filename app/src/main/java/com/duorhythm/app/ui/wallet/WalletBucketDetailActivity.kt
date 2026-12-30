package com.duorhythm.app.ui.wallet

import android.app.AlertDialog
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import android.content.res.ColorStateList
import android.graphics.Color
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.duorhythm.app.R
import com.duorhythm.app.data.model.CurrencyRate
import com.duorhythm.app.data.local.db.DatabaseHelper
import com.duorhythm.app.data.local.pref.AppSettings
import com.duorhythm.app.data.model.TransactionItem
import com.duorhythm.app.data.model.WalletBucketItem
import com.duorhythm.app.databinding.ActivityWalletBucketDetailBinding
import com.duorhythm.app.databinding.DialogAddTransactionBinding
import com.duorhythm.app.databinding.DialogTransactionSummaryBinding
import com.duorhythm.app.ui.common.AppIconRegistry
import com.duorhythm.app.ui.common.ColorPickerHelper
import com.duorhythm.app.util.AnimationUtils
import com.duorhythm.app.util.CurrencyUtils
import com.github.mikephil.charting.data.BarData
import com.github.mikephil.charting.data.BarDataSet
import com.github.mikephil.charting.data.BarEntry
import com.github.mikephil.charting.data.PieData
import com.github.mikephil.charting.data.PieDataSet
import com.github.mikephil.charting.data.PieEntry
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import android.widget.ImageView
import android.widget.TextView

val ActivityWalletBucketDetailBinding.btnBucketBack: ImageView get() = btnBackBucketDetail
val ActivityWalletBucketDetailBinding.tvBucketDetailTitle: TextView get() = tvBucketTitleHeader
val ActivityWalletBucketDetailBinding.tvBucketTotalBalance: TextView get() = tvBucketBalanceAmount
val ActivityWalletBucketDetailBinding.tvEmptyBucketTransactions: com.duorhythm.app.ui.custom.DuoEmptyStateView get() = tvEmptyBucketHistory

class WalletBucketDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_BUCKET_ID = "extra_bucket_id"
    }

    private lateinit var binding: ActivityWalletBucketDetailBinding
    private lateinit var dbHelper: DatabaseHelper
    private lateinit var transactionsAdapter: TransactionsAdapter

    private var bucketId: Long = 0
    private var currentBucket: WalletBucketItem? = null
    private var currentFilter = "ALL"
    private var currentCategoryFilter: String? = null
    private var allBucketTransactionsCache: List<TransactionItem> = emptyList()
    private var cachedRunningBalances: Map<Long, Double> = emptyMap()
    private var currentCurrency = "USD"
    private var currentRate = 1.0
    private var currentSymbol = "$"

    private enum class MiniChartMode { PIE, BAR }
    private var miniChartMode = MiniChartMode.PIE

    private val miniChartColors = listOf(
        Color.parseColor("#10B981"),
        Color.parseColor("#38BDF8"),
        Color.parseColor("#F43F5E"),
        Color.parseColor("#8B5CF6"),
        Color.parseColor("#F59E0B"),
        Color.parseColor("#06B6D4"),
        Color.parseColor("#EC4899"),
        Color.parseColor("#6366F1")
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.duorhythm.app.data.local.pref.ThemeManager.applySystemBarAppearance(this, transparentBars = false)
        binding = ActivityWalletBucketDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        dbHelper = DatabaseHelper.getInstance(this)
        bucketId = intent.getLongExtra(EXTRA_BUCKET_ID, 0L)

        setupCurrency()
        setupRecyclerView()
        setupMiniCharts()
        setupListeners()
        loadBucketData()
        setupSpeedDial()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                merge(
                    dbHelper.walletUpdateFlow,
                    dbHelper.transactionUpdateFlow
                ).collect {
                    loadBucketData()
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.speedDialBucketDetail.isExpanded) {
                    binding.speedDialBucketDetail.collapse()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        // Phase 2: Scroll-Driven Collapsing Large Title
        try {
            val root = window.decorView as? android.view.ViewGroup
            fun findNestedScroll(vg: android.view.ViewGroup?): androidx.core.widget.NestedScrollView? {
                if (vg == null) return null
                for (i in 0 until vg.childCount) {
                    val c = vg.getChildAt(i)
                    if (c is androidx.core.widget.NestedScrollView) return c
                    if (c is android.view.ViewGroup) findNestedScroll(c)?.let { return it }
                }
                return null
            }
            val nsv = findNestedScroll(root)
            val heroTitle = binding.tvBucketBalanceAmount
            val thresholdPx = 68f * resources.displayMetrics.density
            nsv?.setOnScrollChangeListener(
                androidx.core.widget.NestedScrollView.OnScrollChangeListener { _, _, scrollY, _, _ ->
                    val progress = (scrollY / thresholdPx).coerceIn(0f, 1f)
                    val scale = 1f - (0.28f * progress)
                    heroTitle.pivotX = 0f
                    heroTitle.pivotY = heroTitle.height / 2f
                    heroTitle.scaleX = scale
                    heroTitle.scaleY = scale
                    heroTitle.alpha = (1f - (progress * 0.85f)).coerceIn(0.15f, 1f)
                    if (progress > 0.55f) {
                        binding.tvBucketTitleHeader.text = "${currentBucket?.name ?: "Account"} • ${binding.tvBucketBalanceAmount.text}"
                    } else {
                        binding.tvBucketTitleHeader.text = currentBucket?.name ?: "Account Details"
                    }
                }
            )
        } catch (_: Exception) {}
    }

    override fun onResume() {
        super.onResume()
        setupCurrency()
        loadBucketData()
    }

    private fun setupCurrency() {
        val prefs = getSharedPreferences("duorhythm_prefs", MODE_PRIVATE)
        val defaultCurrency = if (isBangladeshLocale()) "BDT" else "USD"
        currentCurrency = prefs.getString("selected_currency", defaultCurrency) ?: defaultCurrency
        val rates = dbHelper.getAllCurrencyRates()
        val rateObj = rates.find { it.code == currentCurrency }
        if (rateObj != null) {
            currentRate = 1.0
            currentSymbol = rateObj.symbol
        }
    }

    private fun isBangladeshLocale(): Boolean {
        val loc = Locale.getDefault()
        val tz = java.util.TimeZone.getDefault().id
        return loc.country.equals("BD", ignoreCase = true) ||
                loc.language.equals("bn", ignoreCase = true) ||
                tz.contains("Dhaka", ignoreCase = true) ||
                tz.contains("Bangladesh", ignoreCase = true)
    }

    private fun setupRecyclerView() {
        transactionsAdapter = TransactionsAdapter(
            emptyList(),
            emptyMap(),
            currentSymbol,
            1.0,
            onTxClick = { tx ->
                showTransactionSummaryDialog(tx)
            },
            onDeleteClick = { tx ->
                AlertDialog.Builder(this)
                    .setTitle("Delete Record")
                    .setMessage("Remove '${tx.title}' (${currentSymbol}${String.format(Locale.US, "%.2f", tx.amount)})?")
                    .setPositiveButton("Delete") { _, _ ->
                        dbHelper.deleteTransaction(tx.id)
                        com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                            this,
                            com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_REMOVED,
                            "🗑️"
                        )
                        val idx = allBucketTransactionsCache.indexOfFirst { it.id == tx.id }
                        if (idx != -1) {
                            allBucketTransactionsCache = allBucketTransactionsCache.filterNot { it.id == tx.id }
                            transactionsAdapter.removeItemAnimated(tx.id)
                        }
                        binding.rvBucketTransactions.postDelayed({
                            loadBucketData()
                            WalletDataSyncManager.notifyChanged()
                        }, 260L)
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            },
            onEditClick = { tx ->
                showEditTransactionDialog(tx)
            }
        )
        transactionsAdapter.currentAccountBalance = currentBucket?.balance ?: 0.0
        binding.rvBucketTransactions.layoutManager = LinearLayoutManager(this)
        binding.rvBucketTransactions.adapter = transactionsAdapter
        binding.rvBucketTransactions.itemAnimator = com.duorhythm.app.util.SmoothGapCollapseAnimator()
        AnimationUtils.applySlideUpLayoutAnimation(binding.rvBucketTransactions)
    }

    private fun setupListeners() {
        binding.btnBackBucketDetail.setOnClickListener {
            if (binding.speedDialBucketDetail.isExpanded) {
                binding.speedDialBucketDetail.collapse()
            } else {
                finish()
            }
        }
        binding.btnBucketBack.setOnClickListener {
            if (binding.speedDialBucketDetail.isExpanded) {
                binding.speedDialBucketDetail.collapse()
            } else {
                finish()
            }
        }

        binding.btnAddTransaction.setOnClickListener {
            showAddTransactionDialog()
        }

        binding.btnTransferFunds.setOnClickListener {
            showAddTransactionDialog()
        }

        binding.tvClearOrFilterHistory.setOnClickListener {
            showCategoryFilterMenu()
        }

        binding.btnBucketMenuOptions.setOnClickListener { view ->
            val popup = androidx.appcompat.widget.PopupMenu(this, view)
            popup.menu.add(0, 1, 0, "Edit Account")
            popup.menu.add(0, 2, 1, "Adjust Balance")
            popup.menu.add(0, 3, 2, "Delete Account")
            popup.setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> { showEditBucketDialog(); true }
                    2 -> { showAdjustOrResetBalanceDialog(); true }
                    3 -> { showDeleteBucketDialog(); true }
                    else -> false
                }
            }
            popup.show()
        }

        binding.btnAdjustBalanceHero.setOnClickListener {
            showAdjustOrResetBalanceDialog()
        }
        binding.btnAdjustBalanceHero.setOnLongClickListener {
            showEditBucketDialog()
            true
        }

        binding.btnDeleteBucket.setOnClickListener {
            showDeleteBucketDialog()
        }

        binding.chipGroupBucketTxFilter.setOnCheckedChangeListener { _, checkedId ->
            currentFilter = when (checkedId) {
                R.id.chipBucketIncome -> "INCOME"
                R.id.chipBucketExpense -> "EXPENSE"
                else -> "ALL"
            }
            applyLedgerFilter()
        }

        binding.chipBucketCategory.setOnClickListener {
            if (currentCategoryFilter != null) {
                currentCategoryFilter = null
                binding.chipBucketCategory.text = "Category ▾"
                binding.chipBucketCategory.isChecked = false
                binding.chipGroupCategoryFilter.clearCheck()
                applyLedgerFilter()
            } else {
                showCategoryFilterMenu()
            }
        }
        binding.chipBucketCategory.setOnLongClickListener {
            showCategoryFilterMenu()
            true
        }

        binding.btnToggleMiniChartMode.setOnClickListener {
            miniChartMode = if (miniChartMode == MiniChartMode.PIE) MiniChartMode.BAR else MiniChartMode.PIE
            binding.tvMiniChartToggleIcon.text = if (miniChartMode == MiniChartMode.PIE) "📊 / 🥧" else "🥧 / 📊"
            renderMiniChart()
        }

        binding.containerBucketMiniChart.setOnClickListener {
            val bucket = currentBucket ?: return@setOnClickListener
            BucketAnalyticsBottomSheet.newInstance(bucket.id, bucket.name, currentSymbol)
                .show(supportFragmentManager, "BucketAnalyticsBottomSheet")
        }

        binding.fabAddBucketRecord.setOnClickListener {
            showAddTransactionDialog()
        }

        AnimationUtils.attachTactileFeedback(
            binding.btnBackBucketDetail,
            binding.btnAddTransaction,
            binding.btnTransferFunds,
            binding.btnBucketMenuOptions,
            binding.tvClearOrFilterHistory,
            binding.btnBucketBack,
            binding.btnAdjustBalanceHero,
            binding.btnDeleteBucket,
            binding.chipBucketCategory,
            binding.btnToggleMiniChartMode,
            binding.containerBucketMiniChart,
            binding.fabAddBucketRecord
        )
    }

    private fun showAdjustOrResetBalanceDialog() {
        val bucket = currentBucket ?: return
        val context = this
        val convertedBalance = bucket.balance

        val dialogBinding = com.duorhythm.app.databinding.DialogEditBalanceBinding.inflate(layoutInflater)
        dialogBinding.tvEditBalanceSubtitle.text = "Directly adjust the balance of '${bucket.name}', or reset to ${currentSymbol}0 instantly."
        dialogBinding.tvBalanceLabel.text = "Enter New Balance ($currentSymbol - $currentCurrency)"

        val textStr = if (convertedBalance % 1.0 == 0.0) convertedBalance.toLong().toString()
        else String.format(Locale.US, "%.2f", convertedBalance)
        dialogBinding.etBalance.setText(textStr)
        dialogBinding.etBalance.setSelection(dialogBinding.etBalance.text?.length ?: 0)

        val dialog = AlertDialog.Builder(context)
            .setTitle("Edit / Reset Balance")
            .setView(dialogBinding.root)
            .setPositiveButton("Save Balance") { _, _ ->
                val entered = dialogBinding.etBalance.text?.toString()?.trim()?.toDoubleOrNull() ?: convertedBalance
                val baseBalance = entered
                dbHelper.updateBucketBalance(bucket.id, baseBalance)
                loadBucketData()
                WalletDataSyncManager.notifyChanged()
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(context, "${bucket.name} balance set to $currentSymbol${String.format(Locale.US, "%.2f", entered)}")
            }
            .setNeutralButton("RESET TO ৳0") { _, _ ->
                AlertDialog.Builder(context)
                    .setTitle("Reset Balance to ৳0")
                    .setMessage("Are you sure you want to reset '${bucket.name}' balance to ${currentSymbol}0.00? Ledger transactions will be retained.")
                    .setPositiveButton("Reset to ৳0") { _, _ ->
                        dbHelper.updateBucketBalance(bucket.id, 0.0)
                        loadBucketData()
                        WalletDataSyncManager.notifyChanged()
                        com.duorhythm.app.ui.custom.DuoAlertBanner.show(context, "${bucket.name} balance reset to ${currentSymbol}0.00")
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            .setNegativeButton("Cancel", null)
            .create()

        dialog.show()
        com.duorhythm.app.util.ViewAnimationExtensions.attachToDialog(dialog)
        dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL)?.setTextColor(android.graphics.Color.parseColor("#EF4444"))
        dialogBinding.etBalance.requestFocus()
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }

    private fun showEditBucketDialog() {
        val bucket = currentBucket ?: return
        val dialogBinding = com.duorhythm.app.databinding.DialogAddBucketBinding.inflate(layoutInflater)
        dialogBinding.tvBucketDialogTitle.text = "Edit Account"
        dialogBinding.tvBucketDialogSubtitle.text = "Update account name, icon, or accent color."
        dialogBinding.btnSaveBucket.text = "Save Changes"

        dialogBinding.etBucketName.setText(bucket.name)
        val convertedBalance = bucket.balance
        dialogBinding.etBucketBalance.setText(
            if (convertedBalance % 1.0 == 0.0) convertedBalance.toLong().toString()
            else String.format(Locale.US, "%.2f", convertedBalance)
        )
        dialogBinding.tvBucketBalanceLabel.text = "Current Balance ($currentSymbol - $currentCurrency)"

        var selectedIcon = bucket.icon
        var selectedColor = bucket.colorHex

        var updateIconsRow: ((String, String) -> Unit)? = null
        var updateColorsRow: ((String) -> Unit)? = null

        fun updateUiColors() {
            val parsedColor = try { Color.parseColor(selectedColor) } catch (_: Exception) { Color.parseColor("#06B6D4") }
            dialogBinding.btnSaveBucket.backgroundTintList = ColorStateList.valueOf(parsedColor)
            updateIconsRow?.invoke(selectedIcon, selectedColor)
        }

        updateIconsRow = AppIconRegistry.setupQuickPickIconsRow(
            context = this,
            container = dialogBinding.layoutBucketIcons,
            initialIcon = selectedIcon,
            fragmentManager = supportFragmentManager,
            initialAccentColor = selectedColor
        ) { newIcon ->
            selectedIcon = newIcon
            updateIconsRow?.invoke(selectedIcon, selectedColor)
        }

        updateColorsRow = ColorPickerHelper.setupPaletteRow(
            context = this,
            container = dialogBinding.layoutBucketColors,
            initialColor = selectedColor
        ) { newColor ->
            selectedColor = newColor
            updateUiColors()
        }

        updateUiColors()

        val dialog = AlertDialog.Builder(this)
            .setView(dialogBinding.root)
            .create()

        dialogBinding.btnCancelBucket.setOnClickListener {
            dialog.dismiss()
        }

        dialogBinding.btnSaveBucket.setOnClickListener {
            val name = dialogBinding.etBucketName.text?.toString()?.trim().orEmpty()
            val balanceStr = dialogBinding.etBucketBalance.text?.toString()?.trim().orEmpty()

            if (name.isEmpty()) {
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Account name is required")
                return@setOnClickListener
            }

            val enteredBalance = balanceStr.toDoubleOrNull() ?: convertedBalance
            val baseBalance = enteredBalance

            val updated = bucket.copy(
                name = name,
                icon = selectedIcon,
                colorHex = selectedColor,
                connectedAccounts = name,
                balance = baseBalance
            )
            dbHelper.updateWalletBucket(updated)
            dialog.dismiss()
            loadBucketData()
            WalletDataSyncManager.notifyChanged()
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Account updated")
        }

        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        dialog.show()
        com.duorhythm.app.util.ViewAnimationExtensions.attachToDialog(dialog)
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }

    private fun showDeleteBucketDialog() {
        val bucket = currentBucket ?: return
        AlertDialog.Builder(this)
            .setTitle("Delete Category")
            .setMessage("Delete this category? Any linked transactions will also be cleared.")
            .setPositiveButton("Delete") { _, _ ->
                dbHelper.deleteWalletBucket(bucket.id)
                WalletDataSyncManager.notifyChanged()
                com.duorhythm.app.ui.views.ConfettiOverlayView.schedulePending(
                    this,
                    com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.ITEM_REMOVED,
                    "🗑️"
                )
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Category deleted")
                finish()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun loadBucketData() {
        currentBucket = dbHelper.getWalletBucketById(bucketId)
        val bucket = currentBucket
        if (bucket == null) {
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Bucket not found")
            finish()
            return
        }
        if (::transactionsAdapter.isInitialized) {
            transactionsAdapter.currentAccountBalance = bucket.balance
        }

        val parsedColor = try {
            Color.parseColor(bucket.colorHex)
        } catch (_: Exception) {
            Color.parseColor("#06B6D4")
        }

        // Apply accent color to header trim and edit balance button
        binding.viewBucketAccentTrim.backgroundTintList = ColorStateList.valueOf(parsedColor)
        binding.btnAdjustBalanceHero.strokeColor = ColorStateList.valueOf(parsedColor)
        binding.btnAdjustBalanceHero.setTextColor(parsedColor)
        binding.btnAdjustBalanceHero.iconTint = ColorStateList.valueOf(parsedColor)
        val btnGlow = ColorUtils.setAlphaComponent(parsedColor, (255 * 0.12).toInt())
        binding.btnAdjustBalanceHero.backgroundTintList = ColorStateList.valueOf(btnGlow)

        binding.tvBucketDetailTitle.text = bucket.name

        val convertedBalance = bucket.balance
        com.duorhythm.app.util.ViewAnimationExtensions.animateCurrencyRoll(
            binding.tvBucketTotalBalance,
            convertedBalance,
            currentSymbol
        )

        // Populate Linked Payment Methods Chips with accent tint
        binding.chipGroupLinkedMethods.removeAllViews()
        val accounts = bucket.connectedAccounts.split("•", ",").map { it.trim() }.filter { it.isNotEmpty() }
        val chipGlow = ColorUtils.setAlphaComponent(parsedColor, (255 * 0.15).toInt())
        if (accounts.isNotEmpty()) {
            for (acc in accounts) {
                val chip = Chip(this).apply {
                    text = acc
                    setChipBackgroundColor(ColorStateList.valueOf(chipGlow))
                    setTextColor(parsedColor)
                    textSize = 11f
                    isClickable = false
                    isCheckable = false
                }
                binding.chipGroupLinkedMethods.addView(chip)
            }
        } else {
            val chip = Chip(this).apply {
                text = "Direct Funds"
                setChipBackgroundColor(ColorStateList.valueOf(chipGlow))
                setTextColor(parsedColor)
                textSize = 11f
                isClickable = false
                isCheckable = false
            }
            binding.chipGroupLinkedMethods.addView(chip)
        }

        // Calculate Inflow & Outflow for this bucket (100% Pure Raw Values)
        val income = dbHelper.getBucketIncome(bucket.id)
        val expense = dbHelper.getBucketExpenses(bucket.id)
        binding.tvBucketInflow.text = String.format(Locale.US, "+%s%,.2f", currentSymbol, income)
        binding.tvBucketOutflow.text = String.format(Locale.US, "-%s%,.2f", currentSymbol, expense)

        // Calculate chronological running balances for each transaction (Previous Balance before transaction)
        val allBucketTransactions = dbHelper.getTransactionsByBucket(bucket.id, null)
        allBucketTransactionsCache = allBucketTransactions
        val runningBalances = mutableMapOf<Long, Double>()
        var runningBal = bucket.balance
        for (tx in allBucketTransactions) {
            val prevBal = if (tx.type == "INCOME") {
                runningBal - tx.amount
            } else {
                runningBal + tx.amount
            }
            runningBalances[tx.id] = prevBal
            runningBal = prevBal
        }
        cachedRunningBalances = runningBalances

        // Populate dynamic category chips for distinct categories in this bucket
        val distinctCats = allBucketTransactions.map { it.category.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
        populateDynamicCategoryChips(distinctCats)

        applyLedgerFilter()
        renderMiniChart()
    }

    private fun populateDynamicCategoryChips(categories: List<String>) {
        binding.chipGroupCategoryFilter.removeAllViews()
        for (cat in categories) {
            val chip = Chip(this).apply {
                text = cat
                isCheckable = true
                isClickable = true
                setChipBackgroundColorResource(R.color.chip_choice_background)
                setChipStrokeColorResource(R.color.chip_choice_stroke)
                chipStrokeWidth = 1f
                setTextColor(ContextCompat.getColorStateList(this@WalletBucketDetailActivity, R.color.chip_choice_text))
                isChecked = currentCategoryFilter.equals(cat, ignoreCase = true)
                setOnCheckedChangeListener { _, isChecked ->
                    if (isChecked) {
                        currentCategoryFilter = cat
                        binding.chipBucketCategory.text = "Category: $cat ✕"
                        binding.chipBucketCategory.isChecked = true
                    } else {
                        if (currentCategoryFilter.equals(cat, ignoreCase = true)) {
                            currentCategoryFilter = null
                            binding.chipBucketCategory.text = "Category ▾"
                            binding.chipBucketCategory.isChecked = false
                        }
                    }
                    applyLedgerFilter()
                }
            }
            binding.chipGroupCategoryFilter.addView(chip)
        }
    }

    private fun showCategoryFilterMenu() {
        val popup = androidx.appcompat.widget.PopupMenu(this, binding.chipBucketCategory)
        popup.menu.add(0, 0, 0, "All Categories")
        val categories = allBucketTransactionsCache.map { it.category.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
        categories.forEachIndexed { index, cat ->
            popup.menu.add(0, index + 1, index + 1, cat)
        }
        popup.setOnMenuItemClickListener { item ->
            if (item.itemId == 0) {
                currentCategoryFilter = null
                binding.chipBucketCategory.text = "Category ▾"
                binding.chipBucketCategory.isChecked = false
                binding.chipGroupCategoryFilter.clearCheck()
            } else {
                val selectedCat = categories[item.itemId - 1]
                currentCategoryFilter = selectedCat
                binding.chipBucketCategory.text = "Category: $selectedCat ✕"
                binding.chipBucketCategory.isChecked = true
                for (i in 0 until binding.chipGroupCategoryFilter.childCount) {
                    val chip = binding.chipGroupCategoryFilter.getChildAt(i) as? Chip
                    if (chip?.text?.toString().equals(selectedCat, ignoreCase = true)) {
                        chip?.isChecked = true
                        break
                    }
                }
            }
            applyLedgerFilter()
            true
        }
        popup.show()
    }

    private fun applyLedgerFilter() {
        val allTransactions = allBucketTransactionsCache

        var filtered = when (currentFilter) {
            "INCOME" -> allTransactions.filter { it.type.equals("INCOME", ignoreCase = true) }
            "EXPENSE" -> allTransactions.filter { it.type.equals("EXPENSE", ignoreCase = true) }
            else -> allTransactions
        }

        val catFilter = currentCategoryFilter
        if (!catFilter.isNullOrBlank() && !catFilter.equals("ALL", ignoreCase = true)) {
            filtered = filtered.filter { it.category.equals(catFilter, ignoreCase = true) }
        }

        val liveBalance = currentBucket?.balance ?: 0.0
        transactionsAdapter.currentAccountBalance = liveBalance
        transactionsAdapter.updateData(
            newTransactions = filtered,
            newCards = emptyMap(),
            newSymbol = currentSymbol,
            newRate = 1.0,
            newRunningBalances = cachedRunningBalances,
            newShowRunningBalance = AppSettings.isShowRunningBalanceEnabled(this),
            newCurrencyCode = currentCurrency,
            newCurrentAccountBalance = liveBalance
        )

        if (filtered.isEmpty()) {
            binding.rvBucketTransactions.visibility = View.GONE
            binding.tvEmptyBucketTransactions.visibility = View.VISIBLE
            binding.tvEmptyBucketTransactions.setState(
                iconRes = R.drawable.ic_wallet,
                title = if (allTransactions.isEmpty()) {
                    com.duorhythm.app.util.MicroCopyPool.get(this, com.duorhythm.app.util.MicroCopyPool.Slot.EMPTY_TXNS_TITLE)
                } else {
                    "No matching transactions"
                },
                subtitle = if (allTransactions.isEmpty()) {
                    com.duorhythm.app.util.MicroCopyPool.get(this, com.duorhythm.app.util.MicroCopyPool.Slot.EMPTY_TXNS_SUBTITLE)
                } else {
                    "No transactions matched the active filter criteria."
                },
                actionText = "+ Add Record"
            ) {
                showAddTransactionDialog()
            }
            binding.tvEmptyBucketTransactions.setAccentColor(android.graphics.Color.parseColor("#38BDF8"))
        } else {
            binding.rvBucketTransactions.visibility = View.VISIBLE
            binding.tvEmptyBucketTransactions.visibility = View.GONE
        }
    }

    private fun showTransactionSummaryDialog(tx: TransactionItem) {
        val bucket = currentBucket ?: return
        val dialogBinding = DialogTransactionSummaryBinding.inflate(layoutInflater)
        val prefix = when {
            currentCurrency.isNotBlank() -> "$currentCurrency "
            currentSymbol.isNotBlank() -> if (currentSymbol.endsWith(" ")) currentSymbol else "$currentSymbol "
            else -> ""
        }

        val isIncome = tx.type.equals("INCOME", ignoreCase = true)
        val amountColor = ContextCompat.getColor(this, if (isIncome) R.color.income_green else R.color.expense_red)
        val sign = if (isIncome) "+" else "-"
        dialogBinding.tvSummaryAmount.text = String.format(Locale.US, "%s%s%,.2f", sign, prefix, tx.amount)
        dialogBinding.tvSummaryAmount.setTextColor(amountColor)

        dialogBinding.tvSummaryType.text = if (isIncome) "INCOME" else "EXPENSE"
        dialogBinding.tvSummaryType.setTextColor(amountColor)
        dialogBinding.ivSummaryBadge.setColorFilter(amountColor)

        val iconRes = when (tx.category.lowercase(Locale.US)) {
            "salary" -> R.drawable.ic_wallet
            "education" -> R.drawable.ic_school
            "subscription", "subscriptions" -> R.drawable.ic_subscription
            "bank", "transfer" -> R.drawable.ic_bank
            "bills" -> R.drawable.ic_article
            "work orders", "work" -> R.drawable.ic_portal
            "calendar", "schedule" -> R.drawable.ic_calendar
            else -> R.drawable.ic_credit_card
        }
        dialogBinding.ivSummaryBadge.setImageResource(iconRes)

        dialogBinding.tvSummaryTitle.text = tx.title.ifBlank { tx.category }
        dialogBinding.tvSummaryCategory.text = tx.category
        dialogBinding.tvSummaryDate.text = tx.date
        dialogBinding.tvSummaryAccount.text = bucket.name

        val prevBal = cachedRunningBalances[tx.id] ?: if (tx.balanceAfter != 0.0) {
            if (isIncome) tx.balanceAfter - tx.amount else tx.balanceAfter + tx.amount
        } else 0.0
        val endingBal = if (tx.balanceAfter != 0.0) {
            tx.balanceAfter
        } else {
            if (isIncome) prevBal + tx.amount else prevBal - tx.amount
        }
        dialogBinding.tvSummaryPrevBalance.text = String.format(Locale.US, "%s%,.2f", prefix, prevBal)
        dialogBinding.tvSummaryEndingBalance.text = String.format(Locale.US, "%s%,.2f", prefix, endingBal)

        if (tx.notes.isBlank()) {
            dialogBinding.tvSummaryNotes.text = "(No notes provided)"
            dialogBinding.tvSummaryNotes.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        } else {
            dialogBinding.tvSummaryNotes.text = tx.notes
            dialogBinding.tvSummaryNotes.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
        }

        val dialog = AlertDialog.Builder(this)
            .setView(dialogBinding.root)
            .create()

        dialogBinding.btnSummaryCloseIcon.setOnClickListener { dialog.dismiss() }
        dialogBinding.btnSummaryClose.setOnClickListener { dialog.dismiss() }
        dialogBinding.btnEditTransaction.setOnClickListener {
            dialog.dismiss()
            showEditTransactionModal(tx)
        }

        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        dialog.show()
        com.duorhythm.app.util.ViewAnimationExtensions.attachToDialog(dialog)
    }

    private fun setupMiniCharts() {
        binding.bucketMiniPieChart.apply {
            setBackgroundColor(Color.TRANSPARENT)
            description.isEnabled = false
            legend.isEnabled = false
            setDrawEntryLabels(false)
            isDrawHoleEnabled = true
            setHoleColor(Color.TRANSPARENT)
            holeRadius = 65f
            transparentCircleRadius = 0f
            setDrawCenterText(true)
            setCenterTextColor(androidx.core.content.ContextCompat.getColor(this@WalletBucketDetailActivity, R.color.text_primary))
            setCenterTextSize(10f)
            setCenterTextTypeface(android.graphics.Typeface.DEFAULT_BOLD)
            setTouchEnabled(false)
        }

        binding.bucketMiniBarChart.apply {
            setBackgroundColor(Color.TRANSPARENT)
            description.isEnabled = false
            legend.isEnabled = false
            xAxis.isEnabled = false
            axisLeft.apply {
                isEnabled = false
                axisMinimum = 0f
            }
            axisRight.isEnabled = false
            setDrawGridBackground(false)
            setDrawBorders(false)
            setTouchEnabled(false)
            setDrawBarShadow(false)
            setDrawValueAboveBar(false)
            setPinchZoom(false)
            setScaleEnabled(false)
        }
    }

    private fun renderMiniChart() {
        val bucket = currentBucket ?: return
        val allTransactions = dbHelper.getTransactionsByBucket(bucket.id, "ALL")

        if (allTransactions.isEmpty()) {
            if (miniChartMode == MiniChartMode.PIE) {
                binding.layoutMiniChartEmpty.visibility = View.GONE
                binding.bucketMiniPieChart.visibility = View.VISIBLE
                binding.bucketMiniBarChart.visibility = View.GONE
                renderMiniPieChart(emptyList())
            } else {
                binding.layoutMiniChartEmpty.visibility = View.VISIBLE
                binding.bucketMiniPieChart.visibility = View.GONE
                binding.bucketMiniBarChart.visibility = View.GONE
            }
            return
        }

        binding.layoutMiniChartEmpty.visibility = View.GONE

        if (miniChartMode == MiniChartMode.PIE) {
            binding.bucketMiniPieChart.visibility = View.VISIBLE
            binding.bucketMiniBarChart.visibility = View.GONE
            renderMiniPieChart(allTransactions)
        } else {
            binding.bucketMiniPieChart.visibility = View.GONE
            binding.bucketMiniBarChart.visibility = View.VISIBLE
            renderMiniBarChart(allTransactions)
        }
    }

    private fun renderMiniPieChart(transactions: List<TransactionItem>) {
        if (transactions.isEmpty()) {
            val emptyEntries = arrayListOf(PieEntry(1f, ""))
            val emptyDataSet = PieDataSet(emptyEntries, "").apply {
                colors = listOf(androidx.core.content.ContextCompat.getColor(this@WalletBucketDetailActivity, R.color.border_glass_stroke))
                sliceSpace = 0f
                setDrawValues(false)
            }
            binding.bucketMiniPieChart.apply {
                setHoleColor(Color.TRANSPARENT)
                centerText = "No Records"
                setCenterTextColor(androidx.core.content.ContextCompat.getColor(this@WalletBucketDetailActivity, R.color.text_secondary_slate))
                setCenterTextSize(10f)
                setCenterTextTypeface(android.graphics.Typeface.DEFAULT_BOLD)
                data = PieData(emptyDataSet)
                invalidate()
            }
            return
        }

        val expenses = transactions.filter { it.type.equals("EXPENSE", ignoreCase = true) }
        val incomes = transactions.filter { it.type.equals("INCOME", ignoreCase = true) }

        val totalIncome = incomes.sumOf { it.amount }
        val totalExpense = expenses.sumOf { it.amount }
        val totalVolume = totalIncome + totalExpense

        if (totalVolume <= 0.0) {
            val emptyEntries = arrayListOf(PieEntry(1f, ""))
            val emptyDataSet = PieDataSet(emptyEntries, "").apply {
                colors = listOf(androidx.core.content.ContextCompat.getColor(this@WalletBucketDetailActivity, R.color.border_glass_stroke))
                sliceSpace = 0f
                setDrawValues(false)
            }
            binding.bucketMiniPieChart.apply {
                setHoleColor(Color.TRANSPARENT)
                centerText = "No Records"
                setCenterTextColor(androidx.core.content.ContextCompat.getColor(this@WalletBucketDetailActivity, R.color.text_secondary_slate))
                setCenterTextSize(10f)
                setCenterTextTypeface(android.graphics.Typeface.DEFAULT_BOLD)
                data = PieData(emptyDataSet)
                invalidate()
            }
            return
        }

        val defaultCategoryColors = mapOf(
            "salary" to "#10B981",        // Emerald
            "income" to "#10B981",        // Emerald
            "deposit" to "#10B981",       // Emerald
            "parent's gift" to "#10B981", // Emerald
            "parents gift" to "#10B981",
            "gift" to "#34D399",          // Light emerald/mint
            "freelance" to "#06B6D4",     // Teal
            "business" to "#3B82F6",      // Blue
            "investment" to "#8B5CF6",    // Violet
            "allowance" to "#10B981",     // Emerald
            "food" to "#F59E0B",          // Amber
            "dining" to "#F59E0B",
            "groceries" to "#F97316",     // Orange (distinct from income emerald)
            "gadget" to "#8B5CF6",        // Violet
            "gadgets" to "#8B5CF6",       // Violet
            "electronics" to "#8B5CF6",
            "tech" to "#06B6D4",          // Teal
            "shopping" to "#EC4899",      // Pink
            "entertainment" to "#A855F7", // Purple
            "bills" to "#38BDF8",         // Sky
            "utilities" to "#0284C7",
            "transport" to "#06B6D4",     // Teal
            "travel" to "#38BDF8",
            "health" to "#EF4444",        // Red/Rose
            "medical" to "#EF4444",
            "education" to "#6366F1",     // Indigo
            "study" to "#6366F1",
            "tuition" to "#6366F1",
            "subscription" to "#A855F7",
            "other" to "#64748B"
        )

        val expenseFallbackPalette = listOf(
            "#F43F5E", // Rose
            "#F59E0B", // Amber
            "#8B5CF6", // Violet
            "#06B6D4", // Teal
            "#38BDF8", // Sky
            "#EC4899", // Pink
            "#F97316", // Orange
            "#6366F1"  // Indigo
        )

        val incomePalette = listOf(
            "#10B981", // Emerald Green
            "#059669", // Dark Emerald
            "#34D399", // Mint / Light Emerald
            "#14B8A6", // Teal-Green
            "#6EE7B7"  // Light Green
        )

        val entries = ArrayList<PieEntry>()
        val colors = ArrayList<Int>()

        // 1. If income exists, group and add Income slices (in Emerald Green)
        if (incomes.isNotEmpty()) {
            val incomeCatMap = mutableMapOf<String, Double>()
            for (tx in incomes) {
                val cat = if (tx.category.isNotBlank()) tx.category.trim() else "Income"
                incomeCatMap[cat] = (incomeCatMap[cat] ?: 0.0) + tx.amount
            }
            var incIdx = 0
            val sortedIncome = incomeCatMap.entries.sortedByDescending { it.value }
            for (entry in sortedIncome) {
                val label = if (expenses.isNotEmpty() && !entry.key.startsWith("Income", ignoreCase = true)) {
                    "Income: ${entry.key}"
                } else {
                    entry.key
                }
                entries.add(PieEntry(entry.value.toFloat(), label))
                val colorHex = incomePalette[incIdx % incomePalette.size]
                colors.add(Color.parseColor(colorHex))
                incIdx++
            }
        }

        // 2. If expenses exist, group and add Expense slices (in Category Colors / Rose)
        if (expenses.isNotEmpty()) {
            val expenseCatMap = mutableMapOf<String, Double>()
            for (tx in expenses) {
                val cat = if (tx.category.isNotBlank()) tx.category.trim() else "Expense"
                expenseCatMap[cat] = (expenseCatMap[cat] ?: 0.0) + tx.amount
            }
            var expIdx = 0
            val sortedExpense = expenseCatMap.entries.sortedByDescending { it.value }
            for (entry in sortedExpense) {
                val catKey = entry.key.lowercase(Locale.US).trim()
                val customCat = dbHelper.getTransactionCategoryByName(entry.key)
                val colorHex = when {
                    customCat != null && customCat.colorHex.isNotBlank() && customCat.colorHex != "#0284C7" -> customCat.colorHex
                    defaultCategoryColors.containsKey(catKey) -> defaultCategoryColors[catKey]!!
                    customCat != null && customCat.colorHex.isNotBlank() -> customCat.colorHex
                    else -> expenseFallbackPalette[expIdx % expenseFallbackPalette.size]
                }
                val parsedColor = try {
                    Color.parseColor(colorHex)
                } catch (_: Exception) {
                    Color.parseColor(expenseFallbackPalette[expIdx % expenseFallbackPalette.size])
                }
                entries.add(PieEntry(entry.value.toFloat(), entry.key))
                colors.add(parsedColor)
                expIdx++
            }
        }

        val dataSet = PieDataSet(entries, "").apply {
            this.colors = colors
            sliceSpace = 2f
            setDrawValues(false)
        }

        // Center Hole Net Summary calculation
        val net = totalIncome - totalExpense
        val formattedCenter: String
        val centerTextColor: Int

        if (incomes.isNotEmpty() && expenses.isNotEmpty()) {
            // Dual-segment Cashflow Donut: display Net Cashflow
            if (net >= 0) {
                formattedCenter = if (net % 1.0 == 0.0) {
                    String.format(Locale.US, "+%s%,d", currentSymbol, net.toLong())
                } else {
                    String.format(Locale.US, "+%s%,.0f", currentSymbol, net)
                }
                centerTextColor = Color.parseColor("#10B981") // Emerald Green
            } else {
                val absNet = Math.abs(net)
                formattedCenter = if (absNet % 1.0 == 0.0) {
                    String.format(Locale.US, "-%s%,d", currentSymbol, absNet.toLong())
                } else {
                    String.format(Locale.US, "-%s%,.0f", currentSymbol, absNet)
                }
                centerTextColor = Color.parseColor("#F43F5E") // Rose
            }
        } else if (incomes.isNotEmpty()) {
            formattedCenter = if (totalIncome % 1.0 == 0.0) {
                String.format(Locale.US, "+%s%,d", currentSymbol, totalIncome.toLong())
            } else {
                String.format(Locale.US, "+%s%,.0f", currentSymbol, totalIncome)
            }
            centerTextColor = Color.parseColor("#10B981")
        } else {
            formattedCenter = if (totalExpense % 1.0 == 0.0) {
                String.format(Locale.US, "-%s%,d", currentSymbol, totalExpense.toLong())
            } else {
                String.format(Locale.US, "-%s%,.0f", currentSymbol, totalExpense)
            }
            centerTextColor = Color.parseColor("#F43F5E")
        }

        binding.bucketMiniPieChart.apply {
            setHoleColor(Color.TRANSPARENT)
            centerText = formattedCenter
            setCenterTextColor(centerTextColor)
            setCenterTextSize(10f)
            setCenterTextTypeface(android.graphics.Typeface.DEFAULT_BOLD)
            data = PieData(dataSet)
            invalidate()
        }
    }

    private fun renderMiniBarChart(transactions: List<TransactionItem>) {
        val expenses = transactions.filter { it.type.equals("EXPENSE", ignoreCase = true) }
        val incomes = transactions.filter { it.type.equals("INCOME", ignoreCase = true) }

        val totalIncome = incomes.sumOf { it.amount }.toFloat()
        val totalExpense = expenses.sumOf { it.amount }.toFloat()

        val entries = arrayListOf(
            BarEntry(0f, totalIncome),
            BarEntry(1f, totalExpense)
        )

        val barDataSet = BarDataSet(entries, "Dual Comparison").apply {
            colors = listOf(
                Color.parseColor("#10B981"), // Emerald Green for Income
                Color.parseColor("#EF4444")  // Rose Red for Expense
            )
            setDrawValues(false)
        }

        val barData = BarData(barDataSet).apply {
            barWidth = 0.35f
        }

        binding.bucketMiniBarChart.apply {
            description.isEnabled = false
            legend.isEnabled = false
            xAxis.apply {
                isEnabled = false
                axisMinimum = -0.5f
                axisMaximum = 1.5f
            }
            axisLeft.apply {
                isEnabled = false
                axisMinimum = 0f
            }
            axisRight.isEnabled = false
            setDrawGridBackground(false)
            setDrawBorders(false)
            setTouchEnabled(false)
            setDrawBarShadow(false)
            setDrawValueAboveBar(false)
            setPinchZoom(false)
            setScaleEnabled(false)
            data = barData
            invalidate()
        }
    }

    private fun applyToggleStyles(binding: DialogAddTransactionBinding, mode: String) {
        val unselectedStroke = androidx.core.content.ContextCompat.getColor(this, R.color.card_stroke)
        val unselectedText = androidx.core.content.ContextCompat.getColor(this, R.color.text_secondary)
        val isNight = com.duorhythm.app.data.local.pref.ThemeManager.isNightActive(this)

        val incomeBg = if (mode == "INCOME") {
            androidx.core.content.ContextCompat.getColor(this, R.color.chip_tint_work_bg)
        } else Color.TRANSPARENT
        val incomeText = if (mode == "INCOME") {
            androidx.core.content.ContextCompat.getColor(this, R.color.accent_emerald_work)
        } else unselectedText
        val incomeStroke = if (mode == "INCOME") {
            androidx.core.content.ContextCompat.getColor(this, R.color.chip_tint_work_stroke)
        } else unselectedStroke
        binding.btnTypeIncome.setBackgroundColor(incomeBg)
        binding.btnTypeIncome.setTextColor(incomeText)
        binding.btnTypeIncome.strokeColor = android.content.res.ColorStateList.valueOf(incomeStroke)

        val expenseBg = if (mode == "EXPENSE") {
            androidx.core.content.ContextCompat.getColor(this, R.color.chip_tint_rose_bg)
        } else Color.TRANSPARENT
        val expenseText = if (mode == "EXPENSE") {
            androidx.core.content.ContextCompat.getColor(this, R.color.accent_rose_danger)
        } else unselectedText
        val expenseStroke = if (mode == "EXPENSE") {
            androidx.core.content.ContextCompat.getColor(this, R.color.chip_tint_rose_stroke)
        } else unselectedStroke
        binding.btnTypeExpense.setBackgroundColor(expenseBg)
        binding.btnTypeExpense.setTextColor(expenseText)
        binding.btnTypeExpense.strokeColor = android.content.res.ColorStateList.valueOf(expenseStroke)

        val transferBg = if (mode == "TRANSFER") {
            androidx.core.content.ContextCompat.getColor(this, R.color.chip_tint_student_bg)
        } else Color.TRANSPARENT
        val transferText = if (mode == "TRANSFER") {
            androidx.core.content.ContextCompat.getColor(this, R.color.accent_cyan_primary)
        } else unselectedText
        val transferStroke = if (mode == "TRANSFER") {
            androidx.core.content.ContextCompat.getColor(this, R.color.chip_tint_student_stroke)
        } else unselectedStroke
        binding.btnTypeTransfer.setBackgroundColor(transferBg)
        binding.btnTypeTransfer.setTextColor(transferText)
        binding.btnTypeTransfer.strokeColor = android.content.res.ColorStateList.valueOf(transferStroke)
    }

    private fun showAddTransactionDialog(initialMode: String = "INCOME") {
        val bucket = currentBucket ?: return
        val allBuckets = dbHelper.getAllWalletBuckets()
        val dialogBinding = DialogAddTransactionBinding.inflate(layoutInflater)
        dialogBinding.tilTxAmount.hint = "Amount ($currentSymbol - $currentCurrency)"
        com.duorhythm.app.util.AnimationUtils.setupMoreOptionsAccordion(
            toggleRow = dialogBinding.btnToggleTxMoreOptions,
            chevronView = dialogBinding.ivTxMoreOptionsChevron,
            contentContainer = dialogBinding.layoutTxMoreOptions,
            transitionRoot = dialogBinding.root as? android.view.ViewGroup,
            initiallyExpanded = false
        )

        var txType = initialMode
        val initBtnId = when (initialMode) {
            "EXPENSE" -> R.id.btnTypeExpense
            "TRANSFER" -> R.id.btnTypeTransfer
            else -> R.id.btnTypeIncome
        }
        dialogBinding.toggleTxType.check(initBtnId)
        applyToggleStyles(dialogBinding, initialMode)

        val categoryHelper = TransactionCategoryHelper(
            context = this,
            dbHelper = dbHelper,
            actvCategory = dialogBinding.actvTxCategory,
            currentTxType = txType,
            chipCreateCategory = dialogBinding.chipCreateCategory
        )

        // Pre-select current bucket
        dialogBinding.tilTxCard.visibility = View.GONE
        dialogBinding.tilTxToAccount.visibility = View.GONE
        dialogBinding.spTxCard.visibility = View.GONE

        val bucketNames = allBuckets.map { it.name }
        val bucketAdapter = ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, bucketNames)
        dialogBinding.actvTxCard.setAdapter(bucketAdapter)
        dialogBinding.actvTxCard.setText(bucket.name, false)

        fun updateToAccountDropdown() {
            val selectedFromName = dialogBinding.actvTxCard.text?.toString()?.trim().orEmpty()
            val destBuckets = allBuckets.filterNot { it.name.equals(selectedFromName, ignoreCase = true) }
            val destNames = destBuckets.map { it.name }
            val toAdapter = ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, destNames)
            dialogBinding.actvTxToAccount.setAdapter(toAdapter)
            if (destNames.isNotEmpty()) {
                dialogBinding.actvTxToAccount.setText(destNames.first(), false)
            } else {
                dialogBinding.actvTxToAccount.setText("", false)
            }
        }

        dialogBinding.actvTxToAccount.setOnClickListener { dialogBinding.actvTxToAccount.showDropDown() }
        dialogBinding.actvTxCard.setOnClickListener { dialogBinding.actvTxCard.showDropDown() }
        dialogBinding.actvTxCard.setOnItemClickListener { _, _, _, _ -> updateToAccountDropdown() }

        dialogBinding.toggleTxType.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) {
                when (checkedId) {
                    R.id.btnTypeTransfer -> {
                        txType = "TRANSFER"
                        dialogBinding.tilTxCard.visibility = View.VISIBLE
                        dialogBinding.tilTxCard.hint = "From Account"
                        dialogBinding.tilTxToAccount.visibility = View.VISIBLE
                        dialogBinding.tilTxToAccount.hint = "To Account"
                        dialogBinding.tilTxCategory.visibility = View.GONE
                        dialogBinding.chipCreateCategory.visibility = View.GONE
                        dialogBinding.btnSaveTx.text = "Execute Transfer"
                        updateToAccountDropdown()
                    }
                    R.id.btnTypeExpense -> {
                        txType = "EXPENSE"
                        dialogBinding.tilTxCard.visibility = View.GONE
                        dialogBinding.tilTxToAccount.visibility = View.GONE
                        dialogBinding.tilTxCategory.visibility = View.VISIBLE
                        dialogBinding.btnSaveTx.text = "Save Record"
                        categoryHelper.setTxType("EXPENSE")
                    }
                    else -> {
                        txType = "INCOME"
                        dialogBinding.tilTxCard.visibility = View.GONE
                        dialogBinding.tilTxToAccount.visibility = View.GONE
                        dialogBinding.tilTxCategory.visibility = View.VISIBLE
                        dialogBinding.btnSaveTx.text = "Save Record"
                        categoryHelper.setTxType("INCOME")
                    }
                }
                applyToggleStyles(dialogBinding, txType)
            }
        }

        // BIND SMART SUGGESTIONS FOR FREQUENT TITLES
        val activeProfileId = currentBucket?.profileId ?: com.duorhythm.app.data.local.pref.ProfileManager.getActiveProfileId(this)
        val recentTitles = dbHelper.getDistinctTransactionTitles(activeProfileId)
        if (recentTitles.isNotEmpty()) {
            val titleAdapter = ArrayAdapter(
                this,
                android.R.layout.simple_dropdown_item_1line,
                recentTitles
            )
            dialogBinding.etTxTitle.setAdapter(titleAdapter)
            dialogBinding.etTxTitle.threshold = 1
            dialogBinding.etTxTitle.setDropDownBackgroundDrawable(
                android.graphics.drawable.ColorDrawable(androidx.core.content.ContextCompat.getColor(this, R.color.surface_card_slate))
            )

            dialogBinding.etTxTitle.setOnClickListener {
                if (dialogBinding.etTxTitle.text.isNullOrEmpty()) {
                    dialogBinding.etTxTitle.showDropDown()
                }
            }
            dialogBinding.etTxTitle.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus && dialogBinding.etTxTitle.text.isNullOrEmpty()) {
                    dialogBinding.etTxTitle.showDropDown()
                }
            }
        }

        val dialog = AlertDialog.Builder(this)
            .setView(dialogBinding.root)
            .create()

        dialogBinding.btnSaveTx.setOnClickListener {
            val amountStr = dialogBinding.etTxAmount.text?.toString()?.trim().orEmpty()
            if (amountStr.isEmpty()) {
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Amount is required")
                return@setOnClickListener
            }

            val enteredAmount = amountStr.toDoubleOrNull() ?: 0.0
            if (enteredAmount <= 0.0) {
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Please enter a valid amount greater than 0")
                return@setOnClickListener
            }

            val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            val notes = dialogBinding.etTxNotes.text?.toString()?.trim().orEmpty()
            val customTitle = dialogBinding.etTxTitle.text?.toString()?.trim().orEmpty()

            if (txType == "TRANSFER") {
                if (allBuckets.size < 2) {
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Transfer requires at least 2 accounts")
                    return@setOnClickListener
                }
                val fromName = dialogBinding.actvTxCard.text?.toString()?.trim().orEmpty()
                val toName = dialogBinding.actvTxToAccount.text?.toString()?.trim().orEmpty()

                val fromBucket = allBuckets.firstOrNull { it.name.equals(fromName, ignoreCase = true) } ?: bucket
                val toBucket = allBuckets.firstOrNull { it.name.equals(toName, ignoreCase = true) }

                if (toBucket == null || fromBucket.id == toBucket.id) {
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Please select different source and destination accounts")
                    return@setOnClickListener
                }

                val success = dbHelper.executeTransfer(
                    fromBucketId = fromBucket.id,
                    toBucketId = toBucket.id,
                    amount = enteredAmount,
                    date = today,
                    currency = currentCurrency,
                    note = notes,
                    title = customTitle
                )

                if (success) {
                    dialog.dismiss()
                    loadBucketData()
                    WalletDataSyncManager.notifyChanged()
                    com.duorhythm.app.ui.views.ConfettiOverlayView.emit(
                        this,
                        com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.TRANSFER
                    )
                    val formatted = CurrencyUtils.formatRawCurrency(enteredAmount, currentSymbol)
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Transferred $formatted from ${fromBucket.name} to ${toBucket.name}")
                } else {
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Failed to execute transfer")
                }
            } else {
                val category = categoryHelper.getSelectedCategoryAndEnsurePersisted()
                if (category.isBlank()) {
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Please select or create a category")
                    dialogBinding.actvTxCategory.requestFocus()
                    return@setOnClickListener
                }
                val finalTitle = if (customTitle.isNotBlank()) customTitle else category

                val tx = TransactionItem(
                    title = finalTitle,
                    amount = enteredAmount,
                    type = txType,
                    category = category,
                    date = today,
                    cardId = 0L,
                    currency = currentCurrency,
                    notes = notes,
                    bucketId = bucket.id
                )
                dbHelper.insertTransaction(tx)
                dialog.dismiss()
                loadBucketData()
                WalletDataSyncManager.notifyChanged()
                val effectType = if (txType.equals("INCOME", ignoreCase = true)) {
                    com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.MONEY_IN
                } else {
                    com.duorhythm.app.ui.views.ConfettiOverlayView.EffectType.MONEY_OUT
                }
                com.duorhythm.app.ui.views.ConfettiOverlayView.emit(this, effectType)
                val copySlot = if (txType.equals("INCOME", ignoreCase = true)) {
                    com.duorhythm.app.util.MicroCopyPool.Slot.INCOME_SAVED
                } else {
                    com.duorhythm.app.util.MicroCopyPool.Slot.EXPENSE_SAVED
                }
                com.duorhythm.app.ui.custom.DuoAlertBanner.success(
                    this,
                    com.duorhythm.app.util.MicroCopyPool.get(this, copySlot)
                )
            }
        }

        dialogBinding.etTxAmount.requestFocus()
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        dialog.show()
        com.duorhythm.app.util.ViewAnimationExtensions.attachToDialog(dialog)
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }

    private fun showEditTransactionDialog(tx: TransactionItem) {
        val bucket = currentBucket ?: return
        val dialogBinding = DialogAddTransactionBinding.inflate(layoutInflater)
        dialogBinding.tilTxAmount.hint = "Amount ($currentSymbol - $currentCurrency)"

        val whiteColor = androidx.core.content.ContextCompat.getColor(this, R.color.text_primary_white)
        val hintColor = androidx.core.content.ContextCompat.getColor(this, R.color.text_secondary_slate)
        dialogBinding.etTxTitle.setTextColor(whiteColor)
        dialogBinding.etTxTitle.setHintTextColor(hintColor)
        dialogBinding.etTxAmount.setTextColor(whiteColor)
        dialogBinding.etTxAmount.setHintTextColor(hintColor)
        dialogBinding.etTxNotes.setTextColor(whiteColor)
        dialogBinding.etTxNotes.setHintTextColor(hintColor)
        dialogBinding.actvTxCategory.setTextColor(whiteColor)
        dialogBinding.actvTxCategory.setHintTextColor(hintColor)

        var txType = tx.type
        val isIncome = (txType == "INCOME")
        dialogBinding.toggleTxType.check(if (isIncome) R.id.btnTypeIncome else R.id.btnTypeExpense)
        applyToggleStyles(dialogBinding, if (isIncome) "INCOME" else "EXPENSE")

        val categoryHelper = TransactionCategoryHelper(
            context = this,
            dbHelper = dbHelper,
            actvCategory = dialogBinding.actvTxCategory,
            currentTxType = txType,
            chipCreateCategory = dialogBinding.chipCreateCategory
        )

        dialogBinding.tilTxCard.visibility = View.GONE
        dialogBinding.spTxCard.visibility = View.GONE

        // Pre-fill existing transaction data (Pure 100% Raw Values)
        val convertedAmount = tx.amount
        dialogBinding.etTxAmount.setText(
            if (convertedAmount % 1.0 == 0.0) String.format(Locale.US, "%.0f", convertedAmount)
            else String.format(Locale.US, "%.2f", convertedAmount)
        )
        dialogBinding.actvTxCategory.setText(tx.category, false)
        dialogBinding.etTxTitle.setText(tx.title)
        dialogBinding.etTxNotes.setText(tx.notes)
        com.duorhythm.app.util.AnimationUtils.setupMoreOptionsAccordion(
            toggleRow = dialogBinding.btnToggleTxMoreOptions,
            chevronView = dialogBinding.ivTxMoreOptionsChevron,
            contentContainer = dialogBinding.layoutTxMoreOptions,
            transitionRoot = dialogBinding.root as? android.view.ViewGroup,
            initiallyExpanded = tx.title.isNotBlank() || tx.notes.isNotBlank()
        )

        dialogBinding.toggleTxType.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) {
                val activeIncome = (checkedId == R.id.btnTypeIncome)
                txType = if (activeIncome) "INCOME" else "EXPENSE"
                applyToggleStyles(dialogBinding, txType)
                categoryHelper.setTxType(txType)
            }
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Edit Record")
            .setView(dialogBinding.root)
            .create()

        dialogBinding.btnSaveTx.text = "Save Changes"
        dialogBinding.btnSaveTx.setOnClickListener {
            val title = dialogBinding.etTxTitle.text?.toString()?.trim().orEmpty()
            val amountStr = dialogBinding.etTxAmount.text?.toString()?.trim().orEmpty()
            val notes = dialogBinding.etTxNotes.text?.toString()?.trim().orEmpty()

            if (amountStr.isEmpty()) {
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Amount is required")
                return@setOnClickListener
            }

            val enteredAmount = amountStr.toDoubleOrNull() ?: 0.0
            val baseAmount = enteredAmount
            val category = categoryHelper.getSelectedCategoryAndEnsurePersisted()
            if (category.isBlank()) {
                com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Please select or create a category")
                dialogBinding.actvTxCategory.requestFocus()
                return@setOnClickListener
            }
            val finalTitle = if (title.isNotBlank()) title else category

            val updatedTx = tx.copy(
                title = finalTitle,
                amount = baseAmount,
                type = txType,
                category = category,
                notes = notes,
                bucketId = bucket.id
            )
            dbHelper.updateTransaction(updatedTx)
            dialog.dismiss()
            loadBucketData()
            WalletDataSyncManager.notifyChanged()
            com.duorhythm.app.ui.custom.DuoAlertBanner.show(this, "Record updated")
        }

        dialogBinding.etTxAmount.requestFocus()
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        dialog.show()
        com.duorhythm.app.util.ViewAnimationExtensions.attachToDialog(dialog)
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }

    fun loadAccountData() {
        loadBucketData()
    }

    // BALANCE-SAFE TRANSACTION EDITOR: Reverses old ledger impact, applies edited values, and syncs account balance
    private fun showEditTransactionModal(tx: com.duorhythm.app.data.model.TransactionItem) {
        val ctx = this
        val d = resources.displayMetrics.density
        val surfaceSlate = androidx.core.content.ContextCompat.getColor(ctx, R.color.surface_card_slate)
        val surfaceElevated = androidx.core.content.ContextCompat.getColor(ctx, R.color.surface_card_elevated)
        val primaryText = androidx.core.content.ContextCompat.getColor(ctx, R.color.text_primary_white)
        val secondaryText = androidx.core.content.ContextCompat.getColor(ctx, R.color.text_secondary_slate)
        val root = android.widget.LinearLayout(ctx).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding((20f * d).toInt(), (16f * d).toInt(), (20f * d).toInt(), (12f * d).toInt())
            setBackgroundColor(surfaceSlate)
        }

        val header = android.widget.TextView(ctx).apply {
            text = "Edit Transaction Record"
            textSize = 18f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(primaryText)
        }
        root.addView(header)

        // Type Toggle (INCOME / EXPENSE)
        var selectedType = if (tx.type.equals("INCOME", ignoreCase = true)) "INCOME" else "EXPENSE"
        val toggleRow = android.widget.LinearLayout(ctx).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            setPadding(0, (8f * d).toInt(), 0, (6f * d).toInt())
        }
        val btnInc = com.google.android.material.button.MaterialButton(ctx).apply {
            text = "▲ INCOME"
            layoutParams = android.widget.LinearLayout.LayoutParams(0, (44f * d).toInt(), 1f).apply { marginEnd = (6f * d).toInt() }
        }
        val btnExp = com.google.android.material.button.MaterialButton(ctx).apply {
            text = "▼ EXPENSE"
            layoutParams = android.widget.LinearLayout.LayoutParams(0, (44f * d).toInt(), 1f).apply { marginStart = (6f * d).toInt() }
        }
        fun refreshTypeButtons() {
            if (selectedType == "INCOME") {
                btnInc.setBackgroundColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.accent_emerald_work))
                btnInc.setTextColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.on_primary))
                btnExp.setBackgroundColor(surfaceElevated)
                btnExp.setTextColor(secondaryText)
            } else {
                btnExp.setBackgroundColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.accent_rose_danger))
                btnExp.setTextColor(Color.WHITE) // theme-ignore: white label on solid rose danger button
                btnInc.setBackgroundColor(surfaceElevated)
                btnInc.setTextColor(secondaryText)
            }
        }
        refreshTypeButtons()
        btnInc.setOnClickListener { selectedType = "INCOME"; refreshTypeButtons() }
        btnExp.setOnClickListener { selectedType = "EXPENSE"; refreshTypeButtons() }
        toggleRow.addView(btnInc)
        toggleRow.addView(btnExp)
        root.addView(toggleRow)

        fun createStyledInput(hintText: String, initialValue: String, inputTypeFlag: Int): android.widget.EditText {
            return android.widget.EditText(ctx).apply {
                hint = hintText
                setText(initialValue)
                inputType = inputTypeFlag
                setTextColor(primaryText)
                setHintTextColor(secondaryText)
                setBackgroundResource(android.R.drawable.edit_text)
                backgroundTintList = android.content.res.ColorStateList.valueOf(surfaceElevated)
                setPadding((14f * d).toInt(), (12f * d).toInt(), (14f * d).toInt(), (12f * d).toInt())
                layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (6f * d).toInt() }
            }
        }

        val etAmount = createStyledInput("Amount ($currentCurrency)", String.format(java.util.Locale.US, "%.2f", tx.amount), android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val etTitle = createStyledInput("Title / Name", tx.title, android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        val etCategory = createStyledInput("Category", tx.category, android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        val etNotes = createStyledInput("Notes (Optional)", tx.notes ?: "", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)

        root.addView(etAmount)
        root.addView(etTitle)
        root.addView(etCategory)
        root.addView(etNotes)

        val dialog = androidx.appcompat.app.AlertDialog.Builder(ctx)
            .setView(root)
            .setPositiveButton("SAVE CHANGES", null)
            .setNegativeButton("CANCEL", null)
            .create()

        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
            root.setBackgroundColor(surfaceSlate)
            val saveBtn = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
            saveBtn.setTextColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.accent_cyan_primary))
            saveBtn.setOnClickListener {
                val newAmount = etAmount.text.toString().trim().toDoubleOrNull()
                if (newAmount == null || newAmount <= 0.0) {
                    com.duorhythm.app.util.ViewAnimationExtensions.shakeError(etAmount)
                    etAmount.error = "Enter valid amount"
                    return@setOnClickListener
                }
                val newTitle = etTitle.text.toString().trim().ifEmpty { etCategory.text.toString().trim().ifEmpty { tx.title } }
                val newCat = etCategory.text.toString().trim().ifEmpty { tx.category }
                val newNotes = etNotes.text.toString().trim()

                try {
                    val dbHelper = com.duorhythm.app.data.local.db.DatabaseHelper.getInstance(ctx)
                    val wdb = dbHelper.writableDatabase
                    wdb.beginTransaction()
                    try {
                        // 1. Reverse old transaction's balance effect
                        val oldDelta = if (tx.type.equals("INCOME", ignoreCase = true)) -tx.amount else tx.amount
                        // 2. Apply new transaction's balance effect
                        val newDelta = if (selectedType == "INCOME") newAmount else -newAmount
                        val netAdjustment = oldDelta + newDelta

                        wdb.execSQL(
                            "UPDATE transactions SET type = ?, amount = ?, title = ?, category = ?, notes = ? WHERE id = ?",
                            arrayOf(selectedType, newAmount, newTitle, newCat, newNotes, tx.id)
                        )
                        val targetId = if (tx.bucketId > 0) tx.bucketId else tx.cardId
                        if (targetId > 0) {
                            try {
                                wdb.execSQL(
                                    "UPDATE wallet_buckets SET balance = balance + ? WHERE id = ?",
                                    arrayOf(netAdjustment, targetId)
                                )
                            } catch (_: Exception) {}
                            try {
                                wdb.execSQL(
                                    "UPDATE accounts SET balance = balance + ? WHERE id = ?",
                                    arrayOf(netAdjustment, targetId)
                                )
                            } catch (_: Exception) {}
                        }
                        wdb.setTransactionSuccessful()
                    } finally {
                        wdb.endTransaction()
                    }
                    loadAccountData()
                    com.duorhythm.app.ui.wallet.WalletDataSyncManager.notifyChanged()
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(ctx, "Transaction updated & balance synced")
                    dialog.dismiss()
                } catch (e: Exception) {
                    com.duorhythm.app.ui.custom.DuoAlertBanner.show(ctx, "Update failed: ${e.message}")
                }
            }
        }
        dialog.show()
        com.duorhythm.app.util.ViewAnimationExtensions.attachToDialog(dialog)
    }

    private fun setupSpeedDial() {
        try {
            (binding.btnAddTransaction.parent as? View)?.visibility = View.GONE
            binding.speedDialBucketDetail.setBottomOffsetDp(24f)
            binding.speedDialBucketDetail.setItems(listOf(
                com.duorhythm.app.ui.views.SpeedDialFabView.SpeedDialItem("Add Income", com.duorhythm.app.R.drawable.ic_wallet, "#10B981") {
                    showAddTransactionDialog("INCOME")
                },
                com.duorhythm.app.ui.views.SpeedDialFabView.SpeedDialItem("Add Expense", com.duorhythm.app.R.drawable.ic_wallet, "#F43F5E") {
                    showAddTransactionDialog("EXPENSE")
                },
                com.duorhythm.app.ui.views.SpeedDialFabView.SpeedDialItem("Transfer", com.duorhythm.app.R.drawable.ic_sync, "#38BDF8") {
                    showAddTransactionDialog("TRANSFER")
                }
            ))
        } catch (_: Exception) {}
    }
}

typealias BucketLedgerActivity = WalletBucketDetailActivity

