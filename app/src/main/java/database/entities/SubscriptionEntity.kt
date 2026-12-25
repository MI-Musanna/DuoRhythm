package database.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Ignore
import androidx.room.PrimaryKey

@Entity(tableName = "subscriptions")
data class SubscriptionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "profile_id", defaultValue = "1") val profileId: Long = 1L,
    @ColumnInfo(name = "name") val name: String = "",
    @ColumnInfo(name = "amount") val amount: Double = 0.0,
    @ColumnInfo(name = "isRange", defaultValue = "0") val isRange: Boolean = false, // false = Fixed Day, true = Date Window Range
    @ColumnInfo(name = "startDay", defaultValue = "1") val startDay: Int = 1,        // e.g. 1st
    @ColumnInfo(name = "endDay", defaultValue = "8") val endDay: Int = 8,          // e.g. 8th
    @ColumnInfo(name = "dueDay", defaultValue = "5") val dueDay: Int = 5,          // used if isRange == false
    @ColumnInfo(name = "linkedAccountId") val linkedAccountId: Long? = null, // NULL = "None / External (Father / Third-Party - No Wallet Deduction)"
    @ColumnInfo(name = "lastPaidMonthYear") val lastPaidMonthYear: String? = null, // e.g. "2026-10"
    @ColumnInfo(name = "last_paid_tx_id") val lastPaidTransactionId: Long? = null
) {
    val title: String get() = name

    @Ignore
    var accountName: String = ""

    val isExternal: Boolean
        get() = linkedAccountId == null || linkedAccountId <= 0L ||
                accountName.contains("External", ignoreCase = true) ||
                accountName.contains("None", ignoreCase = true)

    val accountId: Long?
        get() = linkedAccountId

    val paymentSource: String
        get() = if (isExternal) "External / None" else accountName.ifBlank { "Linked Account" }

    fun isPaidForMonth(monthYear: String): Boolean = lastPaidMonthYear == monthYear
}
