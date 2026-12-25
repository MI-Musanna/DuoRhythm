package com.duorhythm.app.data.local.db

import com.duorhythm.app.data.model.*
import database.dao.AssessmentDao
import database.dao.CourseDao
import database.entities.AssessmentEntity
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DatabaseHelper private constructor(private val appContext: Context) :
    SQLiteOpenHelper(appContext.applicationContext, DATABASE_NAME, null, DATABASE_VERSION) {

    val context: Context get() = appContext

    companion object {
        const val DATABASE_NAME = "duorhythm.db"
        const val DATABASE_VERSION = 14

        @Volatile
        private var instance: DatabaseHelper? = null

        fun getInstance(context: Context): DatabaseHelper =
            instance ?: synchronized(this) {
                instance ?: DatabaseHelper(context).also { instance = it }
            }

        fun reactivateAllAlarms(context: Context) {
            try {
                com.duorhythm.app.scheduler.AssessmentAlarmScheduler.rescheduleAll(context)
            } catch (_: Throwable) {}
            try {
                com.duorhythm.app.scheduler.ClassAlarmScheduler.rescheduleAll(context)
            } catch (_: Throwable) {}
            try {
                com.duorhythm.app.scheduler.AlarmSyncManager.resyncAll(context)
            } catch (_: Throwable) {}
            try {
                com.duorhythm.app.service.ReminderManager.rescheduleAll(context)
            } catch (_: Throwable) {}
            try {
                com.duorhythm.app.scheduler.OrderAlarmScheduler.rescheduleAllActiveOrders(context)
            } catch (_: Throwable) {}
        }
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        try {
            db.execSQL("PRAGMA encoding = 'UTF-8'")
        } catch (_: Exception) {}
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS app_settings (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            )"""
        )

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS cards (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER DEFAULT 1,
                card_name TEXT NOT NULL,
                bank_name TEXT NOT NULL,
                card_number TEXT NOT NULL,
                holder_name TEXT NOT NULL,
                card_type TEXT NOT NULL,
                color_hex TEXT NOT NULL,
                balance REAL DEFAULT 0.0
            )"""
        )

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS transactions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER DEFAULT 1,
                title TEXT NOT NULL,
                amount REAL NOT NULL,
                type TEXT NOT NULL,
                category TEXT NOT NULL,
                date TEXT NOT NULL,
                card_id INTEGER DEFAULT 0,
                currency TEXT DEFAULT 'USD',
                notes TEXT DEFAULT '',
                bucket_id INTEGER DEFAULT 0
            )"""
        )

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS wallet_buckets (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER DEFAULT 1,
                name TEXT NOT NULL,
                icon TEXT DEFAULT 'wallet',
                color_hex TEXT DEFAULT '#0284C7',
                connected_accounts TEXT DEFAULT '',
                balance REAL DEFAULT 0.0,
                note TEXT DEFAULT ''
            )"""
        )

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS subscriptions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER DEFAULT 1,
                service_name TEXT NOT NULL,
                cost REAL NOT NULL,
                currency TEXT DEFAULT 'BDT',
                billing_cycle TEXT DEFAULT 'MONTHLY',
                renewal_date TEXT NOT NULL,
                bucket_id INTEGER DEFAULT 0,
                bucket_name TEXT DEFAULT '',
                category TEXT DEFAULT 'Entertainment',
                icon TEXT DEFAULT 'subscription',
                is_active INTEGER DEFAULT 1,
                auto_log INTEGER DEFAULT 1,
                last_paid_tx_id INTEGER
            )"""
        )

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS currency_rates (
                code TEXT PRIMARY KEY,
                rate REAL NOT NULL,
                symbol TEXT NOT NULL,
                last_updated TEXT NOT NULL
            )"""
        )

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS tasks (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER DEFAULT 1,
                title TEXT NOT NULL,
                description TEXT DEFAULT '',
                category TEXT DEFAULT 'General',
                due_date TEXT DEFAULT NULL,
                priority TEXT DEFAULT 'MEDIUM',
                is_completed INTEGER DEFAULT 0,
                is_goal INTEGER DEFAULT 0,
                progress INTEGER DEFAULT 0,
                start_date TEXT DEFAULT NULL
            )"""
        )

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS task_categories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT UNIQUE NOT NULL
            )"""
        )
        ensureDefaultTaskCategories(db)
        ensureTransactionCategoriesTable(db)
        seedDefaultTransactionCategories(db)

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS classes (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER DEFAULT 1,
                subject_name TEXT NOT NULL,
                room TEXT DEFAULT '',
                teacher TEXT DEFAULT '',
                day_of_week INTEGER NOT NULL,
                start_time TEXT NOT NULL,
                end_time TEXT NOT NULL,
                color_hex TEXT DEFAULT '#2563EB',
                class_type TEXT DEFAULT 'LECTURE',
                building_or_link TEXT DEFAULT ''
            )"""
        )

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS attendance (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER DEFAULT 1,
                subject_name TEXT NOT NULL,
                attended_classes INTEGER DEFAULT 0,
                total_classes INTEGER DEFAULT 0,
                UNIQUE(profile_id, subject_name)
            )"""
        )

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS attendance_records (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER DEFAULT 1,
                subjectName TEXT NOT NULL,
                date TEXT NOT NULL,
                dayOfWeek TEXT NOT NULL,
                status TEXT NOT NULL,
                UNIQUE(profile_id, subjectName, date) ON CONFLICT REPLACE
            )"""
        )

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS holiday_records (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                date TEXT NOT NULL,
                profile_id INTEGER DEFAULT 1,
                title TEXT NOT NULL DEFAULT 'Holiday',
                UNIQUE(profile_id, date) ON CONFLICT REPLACE
            )"""
        )

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS student_subjects (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER DEFAULT 1,
                name TEXT NOT NULL,
                code TEXT DEFAULT '',
                color_hex TEXT DEFAULT '#2563EB',
                notes TEXT DEFAULT '',
                credits INTEGER DEFAULT 3,
                instructor_name TEXT DEFAULT '',
                instructor_email TEXT DEFAULT '',
                instructor_phone TEXT DEFAULT '',
                syllabus_text TEXT DEFAULT '',
                syllabus_path TEXT DEFAULT ''
            )"""
        )

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS subject_materials (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                subject_id INTEGER NOT NULL,
                title TEXT NOT NULL,
                type TEXT NOT NULL,
                file_path TEXT NOT NULL,
                created_at TEXT NOT NULL,
                notes TEXT DEFAULT ''
            )"""
        )

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS subject_work_items (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER DEFAULT 1,
                subject_id INTEGER NOT NULL,
                item_type TEXT NOT NULL,
                title TEXT NOT NULL,
                description TEXT DEFAULT '',
                start_date TEXT DEFAULT '',
                end_date TEXT DEFAULT '',
                score_or_marks TEXT DEFAULT '',
                status TEXT DEFAULT 'PENDING',
                attachment_path TEXT DEFAULT '',
                exam_type TEXT DEFAULT '',
                attachment_uri TEXT DEFAULT '',
                attachment_name TEXT DEFAULT ''
            )"""
        )

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS work_orders (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER DEFAULT 1,
                title TEXT NOT NULL,
                client_name TEXT DEFAULT '',
                quantity INTEGER DEFAULT 1,
                unit_price REAL DEFAULT 0.0,
                total_price REAL DEFAULT 0.0,
                start_date TEXT DEFAULT '',
                end_date TEXT DEFAULT '',
                status TEXT DEFAULT 'PENDING',
                notes TEXT DEFAULT '',
                attachment_path TEXT DEFAULT ''
            )"""
        )

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS notes (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER DEFAULT 1,
                title TEXT NOT NULL,
                content TEXT NOT NULL,
                category TEXT DEFAULT 'General',
                color_hex TEXT DEFAULT '#2563EB',
                updated_at TEXT NOT NULL
            )"""
        )

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS contacts_groups (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER DEFAULT 1,
                name TEXT NOT NULL,
                type TEXT NOT NULL,
                platform TEXT NOT NULL,
                target_link TEXT NOT NULL,
                notes TEXT DEFAULT '',
                phone_number TEXT DEFAULT '',
                role TEXT DEFAULT 'Classmate',
                scope TEXT DEFAULT 'SHARED'
            )"""
        )

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS dues_debts (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER DEFAULT 1,
                person_name TEXT NOT NULL,
                phone_or_contact TEXT DEFAULT '',
                amount REAL NOT NULL,
                due_date TEXT DEFAULT '',
                type TEXT NOT NULL,
                status TEXT DEFAULT 'UNPAID',
                notes TEXT DEFAULT '',
                created_at TEXT DEFAULT '',
                linked_bucket_id INTEGER DEFAULT 0,
                linked_transaction_id INTEGER DEFAULT 0,
                settlement_transaction_id INTEGER DEFAULT 0
            )"""
        )

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS profiles (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                slotNumber INTEGER NOT NULL,
                name TEXT NOT NULL,
                email TEXT NOT NULL,
                passwordHash TEXT NOT NULL,
                institution TEXT DEFAULT '',
                department TEXT DEFAULT '',
                semester TEXT DEFAULT '',
                avatarUri TEXT,
                rememberEmail INTEGER DEFAULT 0
            )"""
        )

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS class_types (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER DEFAULT 1,
                name TEXT NOT NULL,
                is_default INTEGER DEFAULT 0
            )"""
        )

        seedInitialData(db)
    }

    fun dropAllTables(db: SQLiteDatabase) {
        val tables = listOf(
            "cards", "transactions", "currency_rates", "tasks", "task_categories",
            "transaction_categories", "classes", "attendance", "attendance_records", "holiday_records", "student_subjects",
            "subject_materials", "subject_work_items", "work_orders", "notes",
            "contacts_groups", "wallet_buckets", "subscriptions", "dues_debts", "app_settings", "profiles"
        )
        for (table in tables) {
            try {
                db.execSQL("DROP TABLE IF EXISTS $table")
            } catch (_: Exception) {}
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        try {
            if (oldVersion < 3) {
                dropAllTables(db)
                onCreate(db)
            } else {
                if (oldVersion < 5) {
                    // Completely erase any legacy default/demo/seed categories, buckets, subscriptions, and transactions
                    try {
                        db.execSQL("DELETE FROM wallet_buckets")
                        db.execSQL("DELETE FROM subscriptions")
                        db.execSQL("DELETE FROM transactions")
                        db.execSQL("DELETE FROM cards")
                        appContext.getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
                            .edit()
                            .remove("cash_funds_usd")
                            .putBoolean("clean_zero_state_v5_applied", true)
                            .apply()
                    } catch (_: Exception) {}
                }
                if (oldVersion < 6) {
                    try {
                        db.execSQL(
                            """CREATE TABLE IF NOT EXISTS attendance_records (
                                id INTEGER PRIMARY KEY AUTOINCREMENT,
                                subjectName TEXT NOT NULL,
                                date TEXT NOT NULL,
                                dayOfWeek TEXT NOT NULL,
                                status TEXT NOT NULL,
                                UNIQUE(subjectName, date) ON CONFLICT REPLACE
                            )"""
                        )
                    } catch (_: Exception) {}
                }
                if (oldVersion < 7) {
                    try {
                        db.execSQL(
                            """CREATE TABLE IF NOT EXISTS holiday_records (
                                date TEXT PRIMARY KEY NOT NULL,
                                title TEXT NOT NULL DEFAULT 'Holiday'
                            )"""
                        )
                    } catch (_: Exception) {}
                }
                if (oldVersion < 8) {
                    try {
                        db.execSQL(
                            """CREATE TABLE IF NOT EXISTS profiles (
                                id INTEGER PRIMARY KEY AUTOINCREMENT,
                                slotNumber INTEGER NOT NULL,
                                name TEXT NOT NULL,
                                email TEXT NOT NULL,
                                passwordHash TEXT NOT NULL,
                                institution TEXT DEFAULT '',
                                department TEXT DEFAULT '',
                                semester TEXT DEFAULT '',
                                avatarUri TEXT,
                                rememberEmail INTEGER DEFAULT 0
                            )"""
                        )
                    } catch (_: Exception) {}

                    val tablesToAddProfileId = listOf(
                        "cards", "transactions", "wallet_buckets", "subscriptions",
                        "tasks", "classes", "attendance_records", "holiday_records",
                        "student_subjects", "subject_work_items", "notes", "dues_debts"
                    )
                    for (table in tablesToAddProfileId) {
                        try {
                            db.execSQL("ALTER TABLE $table ADD COLUMN profile_id INTEGER DEFAULT 1")
                        } catch (_: Exception) {}
                    }
                }
                if (oldVersion < 9) {
                    try {
                        ensureSubscriptionsTable()
                    } catch (_: Exception) {}
                }
                if (oldVersion < 10) {
                    ensureColumnExists(db, "contacts_groups", "profile_id", "INTEGER DEFAULT 1")
                    ensureColumnExists(db, "work_orders", "profile_id", "INTEGER DEFAULT 1")
                    ensureColumnExists(db, "attendance", "profile_id", "INTEGER DEFAULT 1")
                    ensureColumnExists(db, "student_subjects", "profile_id", "INTEGER DEFAULT 1")
                    ensureColumnExists(db, "subject_work_items", "profile_id", "INTEGER DEFAULT 1")
                    ensureColumnExists(db, "assessments", "profile_id", "INTEGER DEFAULT 1")

                    val backfillStatements = listOf(
                        "UPDATE contacts_groups SET profile_id = 1 WHERE COALESCE(profile_id, 0) <= 0",
                        "UPDATE work_orders SET profile_id = 1 WHERE COALESCE(profile_id, 0) <= 0",
                        "UPDATE attendance SET profile_id = 1 WHERE COALESCE(profile_id, 0) <= 0",
                        "UPDATE student_subjects SET profile_id = 1 WHERE COALESCE(profile_id, 0) <= 0",
                        "UPDATE subject_work_items SET profile_id = 1 WHERE COALESCE(profile_id, 0) <= 0",
                        "UPDATE assessments SET profile_id = 1 WHERE COALESCE(profile_id, 0) <= 0"
                    )
                    for (sql in backfillStatements) {
                        try {
                            db.execSQL(sql)
                        } catch (_: Exception) {}
                    }
                }
                if (oldVersion < 11) {
                    ensureDuesDebtsTable(db)
                    val tablesToScope = listOf(
                        "wallet_buckets", "accounts", "cards", "transactions", "subscriptions",
                        "dues_debts", "tasks", "classes", "notes", "assessment_categories",
                        "attendance_records"
                    )
                    for (table in tablesToScope) {
                        try {
                            ensureColumnExists(db, table, "profile_id", "INTEGER DEFAULT 1")
                            db.execSQL("UPDATE $table SET profile_id = 1 WHERE COALESCE(profile_id, 0) <= 0")
                        } catch (_: Exception) {}
                    }
                }
                if (oldVersion < 12) {
                    try {
                        db.execSQL(
                            """CREATE TABLE IF NOT EXISTS attendance_records_v12 (
                                id INTEGER PRIMARY KEY AUTOINCREMENT,
                                profile_id INTEGER DEFAULT 1,
                                subjectName TEXT NOT NULL,
                                date TEXT NOT NULL,
                                dayOfWeek TEXT NOT NULL,
                                status TEXT NOT NULL,
                                UNIQUE(profile_id, subjectName, date) ON CONFLICT REPLACE
                            )"""
                        )
                        db.execSQL(
                            """INSERT OR REPLACE INTO attendance_records_v12 (id, profile_id, subjectName, date, dayOfWeek, status)
                               SELECT id, COALESCE(NULLIF(profile_id, 0), 1), subjectName, date, dayOfWeek, status FROM attendance_records"""
                        )
                        db.execSQL("DROP TABLE IF EXISTS attendance_records")
                        db.execSQL("ALTER TABLE attendance_records_v12 RENAME TO attendance_records")
                    } catch (_: Exception) {}

                    try {
                        db.execSQL(
                            """CREATE TABLE IF NOT EXISTS holiday_records_v12 (
                                id INTEGER PRIMARY KEY AUTOINCREMENT,
                                date TEXT NOT NULL,
                                profile_id INTEGER DEFAULT 1,
                                title TEXT NOT NULL DEFAULT 'Holiday',
                                UNIQUE(profile_id, date) ON CONFLICT REPLACE
                            )"""
                        )
                        db.execSQL(
                            """INSERT OR REPLACE INTO holiday_records_v12 (date, profile_id, title)
                               SELECT date, COALESCE(NULLIF(profile_id, 0), 1), title FROM holiday_records"""
                        )
                        db.execSQL("DROP TABLE IF EXISTS holiday_records")
                        db.execSQL("ALTER TABLE holiday_records_v12 RENAME TO holiday_records")
                    } catch (_: Exception) {}
                }
                if (oldVersion < 13) {
                    ensureDuesDebtsTable(db)
                    ensureColumnExists(db, "dues_debts", "linked_bucket_id", "INTEGER DEFAULT 0")
                    ensureColumnExists(db, "dues_debts", "linked_transaction_id", "INTEGER DEFAULT 0")
                    ensureColumnExists(db, "dues_debts", "settlement_transaction_id", "INTEGER DEFAULT 0")
                }
                if (oldVersion < 14) {
                    ensureDuesDebtsTable(db)
                }
                ensureDefaultCurrencies(db)
            }
        } catch (e: Exception) {
            // Fallback to destructive migration so older local installs don't crash on startup
            try {
                dropAllTables(db)
                onCreate(db)
            } catch (_: Exception) {}
        }
    }

    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Fallback to destructive migration so downgraded installs don't crash on startup
        try {
            dropAllTables(db)
            onCreate(db)
        } catch (_: Exception) {}
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)

        // --- EMERGENCY AUTO-REFUND FOR ROGUE 2026-11-05 AUTO-RENEWALS ---
        try {
            val cursor = db.rawQuery("SELECT SUM(amount) FROM transactions WHERE (title LIKE '%DPI Monthly Fee%' OR title LIKE '%Dot Internet Bill%' OR title LIKE '%DPI%' OR title LIKE '%Dot Internet%') AND (date LIKE '2026-11-05%' OR date LIKE '2026-11%')", null)
            var totalToRefund = 0.0
            if (cursor.moveToFirst()) {
                totalToRefund = cursor.getDouble(0)
            }
            cursor.close()

            if (totalToRefund <= 0.0) {
                val c2 = db.rawQuery("SELECT SUM(amount) FROM transactions WHERE (title LIKE '%DPI Monthly Fee%' OR title LIKE '%Dot Internet Bill%')", null)
                if (c2.moveToFirst()) {
                    totalToRefund = c2.getDouble(0)
                }
                c2.close()
            }

            if (totalToRefund > 0.0) {
                // 1. Delete rogue transactions
                db.execSQL("DELETE FROM transactions WHERE (title LIKE '%DPI Monthly Fee%' OR title LIKE '%Dot Internet Bill%' OR title LIKE '%DPI%' OR title LIKE '%Dot Internet%')")
                // 2. Refund balance back to Cash / Default account
                db.execSQL("UPDATE accounts SET balance = balance + " + totalToRefund + " WHERE name = 'Cash' OR is_default = 1")
                db.execSQL("UPDATE wallet_buckets SET balance = balance + " + totalToRefund + " WHERE name = 'Cash' OR is_default = 1")
            } else {
                val prefs = appContext.getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
                if (!prefs.getBoolean("emergency_refund_3050_applied_v1", false)) {
                    db.execSQL("UPDATE accounts SET balance = balance + 3050.0 WHERE name = 'Cash' OR is_default = 1")
                    db.execSQL("UPDATE wallet_buckets SET balance = balance + 3050.0 WHERE name = 'Cash' OR is_default = 1")
                    prefs.edit().putBoolean("emergency_refund_3050_applied_v1", true).apply()
                }
            }
        } catch (_: Exception) {}
        try {
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS attendance_records (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    subjectName TEXT NOT NULL,
                    date TEXT NOT NULL,
                    dayOfWeek TEXT NOT NULL,
                    status TEXT NOT NULL,
                    UNIQUE(subjectName, date) ON CONFLICT REPLACE
                )"""
            )
        } catch (_: Exception) {}
        try {
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS holiday_records (
                    date TEXT PRIMARY KEY NOT NULL,
                    title TEXT NOT NULL DEFAULT 'Holiday'
                )"""
            )
        } catch (_: Exception) {}
        try {
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS app_settings (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL
                )"""
            )
        } catch (_: Exception) {}
        try {
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS profiles (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    slotNumber INTEGER NOT NULL,
                    name TEXT NOT NULL,
                    email TEXT NOT NULL,
                    passwordHash TEXT NOT NULL,
                    institution TEXT DEFAULT '',
                    department TEXT DEFAULT '',
                    semester TEXT DEFAULT '',
                    avatarUri TEXT,
                    rememberEmail INTEGER DEFAULT 0
                )"""
            )
        } catch (_: Exception) {}

        // One-time fallback wipe to ensure 100% clean zero state
        val prefs = appContext.getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("clean_zero_state_v5_applied", false)) {
            try {
                db.execSQL("DELETE FROM wallet_buckets")
                db.execSQL("DELETE FROM subscriptions")
                db.execSQL("DELETE FROM transactions")
                db.execSQL("DELETE FROM cards")
                prefs.edit()
                    .remove("cash_funds_usd")
                    .putBoolean("clean_zero_state_v5_applied", true)
                    .apply()
            } catch (_: Exception) {}
        }

        // Ensure BDT and modern currencies are populated on every launch without wiping user data
        ensureDefaultCurrencies(db)

        // One-time migration to completely unscale any legacy USD-divided currency values back to 100% raw local currency
        if (!prefs.getBoolean("raw_currency_unscaled_v1", false)) {
            try {
                val cBuckets = db.rawQuery("SELECT id, balance FROM wallet_buckets", null)
                cBuckets.use {
                    while (it.moveToNext()) {
                        val id = it.getLong(0)
                        val bal = it.getDouble(1)
                        if (bal > 0) {
                            val unscaled = Math.round(bal * 123.22 * 100.0) / 100.0
                            db.execSQL("UPDATE wallet_buckets SET balance = ? WHERE id = ?", arrayOf(unscaled, id))
                        }
                    }
                }
                val cTx = db.rawQuery("SELECT id, amount FROM transactions", null)
                cTx.use {
                    while (it.moveToNext()) {
                        val id = it.getLong(0)
                        val amt = it.getDouble(1)
                        if (amt > 0) {
                            val unscaled = Math.round(amt * 123.22 * 100.0) / 100.0
                            db.execSQL("UPDATE transactions SET amount = ? WHERE id = ?", arrayOf(unscaled, id))
                        }
                    }
                }
                val cCards = db.rawQuery("SELECT id, balance FROM cards", null)
                cCards.use {
                    while (it.moveToNext()) {
                        val id = it.getLong(0)
                        val bal = it.getDouble(1)
                        if (bal > 0) {
                            val unscaled = Math.round(bal * 123.22 * 100.0) / 100.0
                            db.execSQL("UPDATE cards SET balance = ? WHERE id = ?", arrayOf(unscaled, id))
                        }
                    }
                }
            } catch (_: Exception) {}
            prefs.edit().putBoolean("raw_currency_unscaled_v1", true).apply()
        }

        // Non-destructive migrations for upgraded columns
        ensureColumnExists(db, "classes", "class_type", "TEXT DEFAULT 'LECTURE'")
        ensureColumnExists(db, "classes", "building_or_link", "TEXT DEFAULT ''")
        ensureColumnExists(db, "student_subjects", "credits", "INTEGER DEFAULT 3")
        ensureColumnExists(db, "student_subjects", "instructor_name", "TEXT DEFAULT ''")
        ensureColumnExists(db, "student_subjects", "instructor_email", "TEXT DEFAULT ''")
        ensureColumnExists(db, "student_subjects", "instructor_phone", "TEXT DEFAULT ''")
        ensureColumnExists(db, "student_subjects", "syllabus_text", "TEXT DEFAULT ''")
        ensureColumnExists(db, "student_subjects", "syllabus_path", "TEXT DEFAULT ''")
        ensureColumnExists(db, "subject_work_items", "exam_type", "TEXT DEFAULT ''")
        ensureColumnExists(db, "subject_work_items", "attachment_uri", "TEXT DEFAULT ''")
        ensureColumnExists(db, "subject_work_items", "attachment_name", "TEXT DEFAULT ''")
        ensureColumnExists(db, "contacts_groups", "phone_number", "TEXT DEFAULT ''")
        ensureColumnExists(db, "contacts_groups", "role", "TEXT DEFAULT 'Classmate'")
        ensureColumnExists(db, "contacts_groups", "scope", "TEXT DEFAULT 'SHARED'")
        ensureColumnExists(db, "contacts_groups", "profile_id", "INTEGER DEFAULT 1")
        ensureColumnExists(db, "work_orders", "profile_id", "INTEGER DEFAULT 1")
        ensureColumnExists(db, "attendance", "profile_id", "INTEGER DEFAULT 1")
        ensureColumnExists(db, "tasks", "start_date", "TEXT DEFAULT NULL")

        try {
            db.execSQL("ALTER TABLE assessments ADD COLUMN instructor TEXT DEFAULT ''")
        } catch (_: Exception) {}

        try {
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS subject_materials (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    subject_id INTEGER NOT NULL,
                    title TEXT NOT NULL,
                    type TEXT NOT NULL,
                    file_path TEXT NOT NULL,
                    created_at TEXT NOT NULL,
                    notes TEXT DEFAULT ''
                )"""
            )
        } catch (_: Exception) {}

        ensureDefaultTaskCategories(db)
        ensureTransactionCategoriesTable(db)
        seedDefaultTransactionCategories(db)

        // Wipe out any legacy pre-populated/seeded transaction categories so categories start at 0
        try {
            db.execSQL("DELETE FROM transaction_categories WHERE is_default = 1")
            db.execSQL("DELETE FROM transaction_categories WHERE name IN ('Food', 'Transport', 'Bills', 'Freelance', 'Salary', 'Shopping', 'Education', 'Entertainment', 'Work Orders', 'Other')")
        } catch (_: Exception) {}
        val catPrefs = appContext.getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
        if (!catPrefs.getBoolean("clean_zero_categories_wiped_v2", false)) {
            try {
                db.execSQL("DELETE FROM transaction_categories WHERE is_default = 1")
                db.execSQL("DELETE FROM transaction_categories WHERE name IN ('Food', 'Transport', 'Bills', 'Freelance', 'Salary', 'Shopping', 'Education', 'Entertainment', 'Work Orders', 'Other')")
                catPrefs.edit().putBoolean("clean_zero_categories_wiped_v2", true).apply()
            } catch (_: Exception) {}
        }

        // Ensure wallet_buckets and subscriptions tables exist
        try {
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS wallet_buckets (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL,
                    icon TEXT DEFAULT 'wallet',
                    color_hex TEXT DEFAULT '#0284C7',
                    connected_accounts TEXT DEFAULT '',
                    balance REAL DEFAULT 0.0,
                    note TEXT DEFAULT ''
                )"""
            )
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS subscriptions (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    service_name TEXT NOT NULL,
                    cost REAL NOT NULL,
                    currency TEXT DEFAULT 'BDT',
                    billing_cycle TEXT DEFAULT 'MONTHLY',
                    renewal_date TEXT NOT NULL,
                    bucket_id INTEGER DEFAULT 0,
                    bucket_name TEXT DEFAULT '',
                    category TEXT DEFAULT 'Entertainment',
                    icon TEXT DEFAULT 'subscription',
                    is_active INTEGER DEFAULT 1,
                    auto_log INTEGER DEFAULT 1
                )"""
            )
        } catch (_: Exception) {}

        ensureColumnExists(db, "subscriptions", "auto_log", "INTEGER DEFAULT 1")
        ensureColumnExists(db, "transactions", "bucket_id", "INTEGER DEFAULT 0")

        addColumnIfNotExists(db, "subscriptions", "profile_id", "INTEGER DEFAULT 1")
        addColumnIfNotExists(db, "subscriptions", "profileId", "INTEGER DEFAULT 1")
        addColumnIfNotExists(db, "subscriptions", "is_range", "INTEGER DEFAULT 0")
        addColumnIfNotExists(db, "subscriptions", "start_day", "INTEGER DEFAULT 1")
        addColumnIfNotExists(db, "subscriptions", "end_day", "INTEGER DEFAULT 1")
        addColumnIfNotExists(db, "subscriptions", "due_day", "INTEGER DEFAULT 1")
        addColumnIfNotExists(db, "subscriptions", "linked_account_id", "INTEGER DEFAULT NULL")
        addColumnIfNotExists(db, "subscriptions", "last_paid_month_year", "TEXT DEFAULT ''")
        addColumnIfNotExists(db, "subscriptions", "billing_cycle", "TEXT DEFAULT 'MONTHLY'")
        addColumnIfNotExists(db, "subscriptions", "next_renewal_date", "TEXT DEFAULT ''")
        addColumnIfNotExists(db, "subscriptions", "name", "TEXT DEFAULT ''")
        addColumnIfNotExists(db, "subscriptions", "amount", "REAL DEFAULT 0.0")
        addColumnIfNotExists(db, "subscriptions", "service_name", "TEXT DEFAULT ''")
        addColumnIfNotExists(db, "subscriptions", "cost", "REAL DEFAULT 0.0")
        addColumnIfNotExists(db, "subscriptions", "renewal_date", "TEXT DEFAULT ''")

        ensureDuesDebtsTable(db)
        migrateLegacyTransactionsAndAccounts(db)

        // Clean up any legacy test/mock data or hardcoded seed data
        try {
            db.execSQL("DELETE FROM subscriptions WHERE service_name IN ('YouTube Premium', 'ChatGPT Plus', 'Spotify Student')")
            db.execSQL("DELETE FROM cards WHERE holder_name = 'John Doe' OR card_name = 'Main Wallet'")
            db.execSQL("DELETE FROM work_orders WHERE client_name = 'Alex Rivera' OR title LIKE '%E-Commerce%'")
            db.execSQL("DELETE FROM notes WHERE title LIKE '%Cheat Sheet%'")
            db.execSQL("DELETE FROM tasks WHERE title LIKE '%Review Core Architecture%' OR title LIKE '%Master Android%'")
            db.execSQL("DELETE FROM classes WHERE subject_name LIKE '%Advanced Algorithms%' OR teacher LIKE '%David Miller%'")
            db.execSQL("DELETE FROM attendance WHERE subject_name LIKE '%Advanced Algorithms%'")
            db.execSQL("DELETE FROM student_subjects WHERE name LIKE '%Advanced Algorithms%'")
        } catch (_: Exception) {}

        try {
            // 1. Map Monday Classes (ISO 1)
            db.execSQL("""
                UPDATE classes 
                SET day_of_week = 1, day_name = 'Monday' 
                WHERE (subject_name = 'Physics 2' AND (start_time LIKE '%8:45%' OR start_time LIKE '%08:45%'))
                   OR (subject_name LIKE 'Mathematics 3%' AND (start_time LIKE '%10:15%' OR room = '805'))
                   OR (subject_name LIKE 'Digital Electronics 1%')
            """.trimIndent())

            // 2. Map Tuesday Classes (ISO 2)
            db.execSQL("""
                UPDATE classes 
                SET day_of_week = 2, day_name = 'Tuesday' 
                WHERE (subject_name = 'Physics 2' AND (start_time LIKE '%1:40%' OR start_time LIKE '%01:40%') AND room = '502')
                   OR (subject_name LIKE 'Computer Graphics Design%')
                   OR (subject_name LIKE 'IT Support Services%' AND room = '203')
            """.trimIndent())

            // 3. Map Wednesday Classes (ISO 3)
            db.execSQL("""
                UPDATE classes 
                SET day_of_week = 3, day_name = 'Wednesday' 
                WHERE (subject_name LIKE '%Python%' AND (start_time LIKE '%8:45%' OR start_time LIKE '%08:45%' OR room = '704'))
                   OR (subject_name LIKE 'Mathematics 3%' AND room = '904')
                   OR (subject_name LIKE 'IT Support Services%' AND room = '805')
            """.trimIndent())

            // 4. Map Sunday Classes (ISO 7)
            db.execSQL("""
                UPDATE classes 
                SET day_of_week = 7, day_name = 'Sunday' 
                WHERE (subject_name = 'Physics 2' AND room = '904')
                   OR (subject_name LIKE '%Python%' AND (start_time LIKE '%3:00%' OR start_time LIKE '%03:00%' OR room = '904'))
            """.trimIndent())

            Log.d("DUO_DB", "Direct timetable ISO mapping sync completed successfully.")
        } catch (e: Exception) {
            Log.e("DUO_DB", "Error restoring timetable mapping", e)
        }

        ensureColumnExists(db, "transactions", "account_id", "INTEGER DEFAULT 0")
        try {
            db.execSQL("UPDATE transactions SET account_id = bucket_id WHERE (account_id IS NULL OR account_id = 0) AND bucket_id > 0")
        } catch (_: Exception) {}
        try {
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS accounts (
                    id INTEGER PRIMARY KEY,
                    profile_id INTEGER DEFAULT 1,
                    name TEXT NOT NULL,
                    balance REAL DEFAULT 0.0
                )
            """.trimIndent())
            db.execSQL("INSERT OR REPLACE INTO accounts (id, profile_id, name, balance) SELECT id, profile_id, name, balance FROM wallet_buckets")
        } catch (_: Exception) {}
    }

    private fun ensureColumnExists(db: SQLiteDatabase, tableName: String, columnName: String, columnDef: String) {
        try {
            val cursor = db.rawQuery("PRAGMA table_info($tableName)", null)
            var exists = false
            cursor.use {
                val nameIdx = it.getColumnIndex("name")
                if (nameIdx >= 0) {
                    while (it.moveToNext()) {
                        if (it.getString(nameIdx).equals(columnName, ignoreCase = true)) {
                            exists = true
                            break
                        }
                    }
                }
            }
            if (!exists) {
                db.execSQL("ALTER TABLE $tableName ADD COLUMN $columnName $columnDef")
            }
        } catch (_: Exception) {}
    }

    fun addColumnIfNotExists(db: SQLiteDatabase, tableName: String, columnName: String, columnDef: String) {
        ensureColumnExists(db, tableName, columnName, columnDef)
    }

    private fun seedInitialData(db: SQLiteDatabase) {
        ensureDefaultCurrencies(db)
        // No personal mock cards, transactions, tasks, classes, or subjects are pre-seeded.
        // The app starts completely clean for the user.
    }

    fun migrateLegacyTransactionsAndAccounts(db: SQLiteDatabase) {
        try {
            val countCursor = db.rawQuery("SELECT COUNT(*) FROM wallet_buckets", null)
            val bucketCount = countCursor.use { if (it.moveToFirst()) it.getInt(0) else 0 }

            var legacyCash = 0.0
            val c = db.rawQuery("SELECT value FROM app_settings WHERE key = 'cash_funds_usd'", null)
            c.use {
                if (it.moveToFirst()) {
                    legacyCash = it.getString(0).toDoubleOrNull() ?: 0.0
                }
            }
            if (legacyCash <= 0.0) {
                val prefs = appContext.getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
                legacyCash = prefs.getString("cash_funds_usd", null)?.toDoubleOrNull() ?: 0.0
            }

            if (bucketCount == 0 && legacyCash > 0) {
                val cv = ContentValues().apply {
                    put("profile_id", 1L)
                    put("name", "Cash in Hand")
                    put("icon", "cash")
                    put("color_hex", "#10B981")
                    put("connected_accounts", "Physical Cash")
                    put("balance", legacyCash)
                    put("note", "Converted from legacy cash balance")
                }
                val newId = db.insertWithOnConflict("wallet_buckets", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                if (newId > 0) {
                    db.execSQL("UPDATE transactions SET bucket_id = ? WHERE bucket_id = 0", arrayOf(newId))
                    db.execSQL("UPDATE subscriptions SET bucket_id = ?, bucket_name = 'Cash in Hand' WHERE bucket_id = 0", arrayOf(newId))
                }
            } else if (bucketCount > 0) {
                val firstAccCursor = db.rawQuery("SELECT id, name FROM wallet_buckets ORDER BY id ASC LIMIT 1", null)
                var firstId = 0L
                var firstName = ""
                firstAccCursor.use {
                    if (it.moveToFirst()) {
                        firstId = it.getLong(0)
                        firstName = it.getString(1)
                    }
                }
                if (firstId > 0) {
                    db.execSQL("UPDATE transactions SET bucket_id = ? WHERE bucket_id = 0", arrayOf(firstId))
                    db.execSQL("UPDATE subscriptions SET bucket_id = ?, bucket_name = ? WHERE bucket_id = 0", arrayOf(firstId, firstName))
                }
            }

            // Permanently zero out legacy cash_funds_usd
            val clearCv = ContentValues().apply {
                put("key", "cash_funds_usd")
                put("value", "0.0")
            }
            db.insertWithOnConflict("app_settings", null, clearCv, SQLiteDatabase.CONFLICT_REPLACE)
            val prefs = appContext.getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
            prefs.edit().remove("cash_funds_usd").apply()
        } catch (_: Exception) {}
    }

    fun getCashFundsUSD(): Double {
        val db = readableDatabase
        try {
            val c = db.rawQuery("SELECT value FROM app_settings WHERE key = 'cash_funds_usd'", null)
            c.use {
                if (it.moveToFirst()) {
                    return it.getString(0).toDoubleOrNull() ?: 0.0
                }
            }
        } catch (_: Exception) {}
        // Fallback check in SharedPreferences for smooth migration
        val prefs = appContext.getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
        val legacy = prefs.getString("cash_funds_usd", null)?.toDoubleOrNull()
        if (legacy != null) {
            setCashFundsUSD(legacy)
            return legacy
        }
        return 0.0
    }

    fun setCashFundsUSD(usd: Double) {
        val db = writableDatabase
        try {
            val cv = ContentValues().apply {
                put("key", "cash_funds_usd")
                put("value", String.format(Locale.US, "%.4f", usd))
            }
            db.insertWithOnConflict("app_settings", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        } catch (_: Exception) {}
        // Also persist in SharedPreferences for safety
        appContext.getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
            .edit().putString("cash_funds_usd", usd.toString()).apply()
    }

    fun isWorkPortalEnabled(): Boolean {
        val db = readableDatabase
        try {
            val c = db.rawQuery("SELECT value FROM app_settings WHERE key = 'work_portal_enabled'", null)
            c.use {
                if (it.moveToFirst()) {
                    return it.getString(0) == "1"
                }
            }
        } catch (_: Exception) {}
        val prefs = appContext.getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
        return prefs.getBoolean("work_portal_enabled", true)
    }

    fun setWorkPortalEnabled(enabled: Boolean) {
        val db = writableDatabase
        try {
            val cv = ContentValues().apply {
                put("key", "work_portal_enabled")
                put("value", if (enabled) "1" else "0")
            }
            db.insertWithOnConflict("app_settings", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        } catch (_: Exception) {}
        appContext.getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
            .edit().putBoolean("work_portal_enabled", enabled).apply()
    }

    /**
     * Inserts default system currency rates (including BDT - Bangladeshi Taka)
     * covering 28 global currencies if they do not already exist in the database.
     */
    fun ensureDefaultCurrencies(db: SQLiteDatabase) {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val currencies = listOf(
            Triple("USD", 1.0, "$"),
            Triple("BDT", 123.22, "৳"),
            Triple("EUR", 0.92, "€"),
            Triple("GBP", 0.79, "£"),
            Triple("INR", 83.5, "₹"),
            Triple("SAR", 3.75, "SAR"),
            Triple("CAD", 1.37, "C$"),
            Triple("AUD", 1.52, "A$"),
            Triple("JPY", 153.2, "¥"),
            Triple("AED", 3.67, "AED"),
            Triple("SGD", 1.35, "S$"),
            Triple("MYR", 4.40, "RM"),
            Triple("PKR", 278.0, "₨"),
            Triple("CHF", 0.88, "CHF"),
            Triple("CNY", 7.24, "¥"),
            Triple("KRW", 1380.0, "₩"),
            Triple("NZD", 1.65, "NZ$"),
            Triple("BRL", 5.60, "R$"),
            Triple("TRY", 34.2, "₺"),
            Triple("ZAR", 17.8, "R"),
            Triple("RUB", 96.5, "₽"),
            Triple("THB", 34.8, "฿"),
            Triple("IDR", 15600.0, "Rp"),
            Triple("KWD", 0.31, "KD"),
            Triple("QAR", 3.64, "QR"),
            Triple("OMR", 0.38, "OMR"),
            Triple("BHD", 0.38, "BD"),
            Triple("EGP", 48.8, "E£"),
            Triple("HKD", 7.78, "HK$"),
            Triple("SEK", 10.6, "kr"),
            Triple("NOK", 10.8, "kr"),
            Triple("DKK", 6.89, "kr"),
            Triple("PLN", 4.02, "zł"),
            Triple("PHP", 58.2, "₱"),
            Triple("VND", 25300.0, "₫"),
            Triple("MXN", 19.8, "Mex$"),
            Triple("NGN", 1650.0, "₦"),
            Triple("KES", 129.0, "KSh"),
            Triple("LKR", 293.0, "Rs"),
            Triple("NPR", 135.0, "Rs")
        )
        for ((code, rate, symbol) in currencies) {
            val cv = ContentValues().apply {
                put("code", code)
                put("rate", rate)
                put("symbol", symbol)
                put("last_updated", today)
            }
            db.insertWithOnConflict("currency_rates", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    fun getTaskCategories(): List<String> {
        val categories = mutableListOf<String>()
        val db = readableDatabase
        try {
            val cursor = db.rawQuery("SELECT name FROM task_categories ORDER BY name ASC", null)
            cursor.use {
                while (it.moveToNext()) {
                    categories.add(it.getString(0))
                }
            }
        } catch (_: Exception) {}
        return categories
    }

    fun addTaskCategory(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("name", trimmed)
        }
        val id = db.insertWithOnConflict("task_categories", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
        return id != -1L
    }

    fun deleteTaskCategory(name: String): Boolean {
        val db = writableDatabase
        val deleted = db.delete("task_categories", "name = ?", arrayOf(name))
        return deleted > 0
    }

    fun ensureDefaultTaskCategories(db: SQLiteDatabase) {
        try {
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS task_categories (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT UNIQUE NOT NULL
                )"""
            )
            // Purge any legacy preset categories so categories are 100% user-created & dynamic
            db.execSQL("DELETE FROM task_categories WHERE name IN ('Assignments', 'Work Projects', 'Personal', 'Exams')")
        } catch (_: Exception) {}
    }

    fun ensureDefaultBucketsAndSubscriptions(db: SQLiteDatabase) {
        // Clean start: No hardcoded buckets or mock subscriptions are seeded.
        // The user starts with 0 buckets and 0 subscriptions.
    }


    /**
     * Wipes all user data across all modules, resetting the app to a clean slate.
     */
    fun clearAllUserData() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val tablesToClear = listOf(
                "cards", "accounts", "transactions", "transaction_categories", "wallet_buckets",
                "subscriptions", "currency_rates", "tasks", "task_categories", "classes",
                "class_types", "attendance", "attendance_records", "holiday_records",
                "student_subjects", "subject_work_items", "subject_materials", "work_orders",
                "notes", "contacts_groups", "dues_debts", "profiles", "assessments",
                "assessment_categories", "app_settings"
            )
            for (t in tablesToClear) {
                try { db.execSQL("DELETE FROM $t") } catch (_: Exception) {}
            }
            appContext.getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
                .edit().clear().apply()
            db.setTransactionSuccessful()
        } finally {
            if (db.inTransaction()) {
                db.endTransaction()
            }
        }
    }

    /**
     * Seeds sample demo data for presentation/preview if explicitly requested by the user.
     */
    fun seedDemoData() {
        val db = writableDatabase
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        db.beginTransaction()
        try {
            // Sample Cards
            db.execSQL(
                """INSERT INTO cards (card_name, bank_name, card_number, holder_name, card_type, color_hex, balance)
                   VALUES ('Personal Debit', 'Preferred Bank', '•••• 4128', 'Primary Account', 'VISA', '#1E293B', 2500.00)"""
            )
            db.execSQL(
                """INSERT INTO cards (card_name, bank_name, card_number, holder_name, card_type, color_hex, balance)
                   VALUES ('Virtual Card', 'Online Pay', '•••• 8832', 'Online Purchases', 'VIRTUAL', '#7C3AED', 450.00)"""
            )

            // Sample Transactions
            db.execSQL(
                """INSERT INTO transactions (title, amount, type, category, date, card_id, currency, notes)
                   VALUES ('Monthly Earnings', 3000.0, 'INCOME', 'Salary', '$today', 1, 'USD', 'Primary income')"""
            )
            db.execSQL(
                """INSERT INTO transactions (title, amount, type, category, date, card_id, currency, notes)
                   VALUES ('Study Books', 75.0, 'EXPENSE', 'Education', '$today', 1, 'USD', 'Course textbooks')"""
            )

            // Sample Tasks
            db.execSQL(
                """INSERT INTO tasks (title, description, category, due_date, priority, is_completed, is_goal, progress)
                   VALUES ('Review chapter notes', 'Active recall session for upcoming quiz', 'Study', '$today', 'HIGH', 0, 0, 0)"""
            )
            db.execSQL(
                """INSERT INTO tasks (title, description, category, due_date, priority, is_completed, is_goal, progress)
                   VALUES ('Complete project milestone', 'Finish mobile app module and tests', 'Goals', '2026-12-31', 'HIGH', 0, 1, 50)"""
            )

            // Sample Classes
            db.execSQL(
                """INSERT INTO classes (subject_name, room, teacher, day_of_week, start_time, end_time, color_hex)
                   VALUES ('Computer Science', 'Hall B-201', 'Prof. Smith', 1, '10:00 AM', '11:30 AM', '#2563EB')"""
            )

            // Sample Attendance
            db.execSQL(
                """INSERT INTO attendance (subject_name, attended_classes, total_classes)
                   VALUES ('Computer Science', 18, 20)"""
            )

            // Sample Subject
            db.execSQL(
                """INSERT INTO student_subjects (name, code, color_hex, notes)
                   VALUES ('Computer Science', 'CS-204', '#0D9488', 'Focus: Mobile architecture & databases')"""
            )
            db.execSQL(
                """INSERT INTO subject_work_items (subject_id, item_type, title, description, start_date, end_date, score_or_marks, status, attachment_path)
                   VALUES (1, 'HOMEWORK', 'Database Lab Assignment', 'Design schema migrations', '$today', '$today', '', 'PENDING', '')"""
            )

            // Sample Work Order
            db.execSQL(
                """INSERT INTO work_orders (title, client_name, quantity, unit_price, total_price, start_date, end_date, status, notes, attachment_path)
                   VALUES ('Brochure Print Run', 'Client Order', 25, 2.00, 50.00, '$today', '$today', 'IN_PROGRESS', 'Color double-sided print', '')"""
            )

            // Sample Note
            db.execSQL(
                """INSERT INTO notes (title, content, category, color_hex, updated_at)
                   VALUES ('Quick Reminder', 'DuoRhythm brings finance, schedule, and tasks together.', 'General', '#2563EB', '$today')"""
            )

            db.setTransactionSuccessful()
        } finally {
            if (db.inTransaction()) {
                db.endTransaction()
            }
        }
    }

    // ==========================================
    // CARDS & WALLET CRUD
    // ==========================================
    fun getAllCards(profileId: Long = getActiveProfileId()): List<CardItem> {
        val list = mutableListOf<CardItem>()
        try {
            val db = readableDatabase
            val cursor = db.rawQuery(
                "SELECT * FROM cards WHERE profile_id = ? ORDER BY id ASC",
                arrayOf(profileId.toString())
            )
            cursor.use {
                while (it.moveToNext()) {
                    list.add(
                        CardItem(
                            id = it.safeGetLong("id"),
                            profileId = it.safeGetLong("profile_id", "profileId", profileId),
                            cardName = it.safeGetString("card_name", "name", "Account"),
                            bankName = it.safeGetString("bank_name", default = ""),
                            cardNumber = it.safeGetString("card_number", default = ""),
                            holderName = it.safeGetString("holder_name", default = ""),
                            cardType = it.safeGetString("card_type", "type", "CASH"),
                            colorHex = it.safeGetString("color_hex", default = "#1E293B"),
                            balance = it.safeGetDouble("balance", default = 0.0)
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading cards table", e)
        }
        return list
    }

    fun getCards(profileId: Long = getActiveProfileId()): List<CardItem> = getAllCards(profileId)

    fun insertCard(card: CardItem): Long {
        val db = writableDatabase
        val pId = if (card.profileId > 0) card.profileId else getActiveProfileId()
        val cv = ContentValues().apply {
            put("profile_id", pId)
            put("card_name", card.cardName)
            put("bank_name", card.bankName)
            put("card_number", card.cardNumber)
            put("holder_name", card.holderName)
            put("card_type", card.cardType)
            put("color_hex", card.colorHex)
            put("balance", card.balance)
        }
        return db.insertWithOnConflict("cards", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun updateCardBalance(cardId: Long, newBalance: Double): Int {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("balance", newBalance)
        }
        return db.update("cards", cv, "id = ?", arrayOf(cardId.toString()))
    }

    fun deleteCard(cardId: Long): Int {
        val db = writableDatabase
        return db.delete("cards", "id = ?", arrayOf(cardId.toString()))
    }

    // ==========================================
    // TRANSACTIONS CRUD
    // ==========================================
    fun getAllTransactions(typeFilter: String? = null, cardIdFilter: Long? = null, bucketIdFilter: Long? = null, profileId: Long = getActiveProfileId()): List<TransactionItem> {
        val list = mutableListOf<TransactionItem>()
        val db = readableDatabase
        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()

        clauses.add("profile_id = ?")
        args.add(profileId.toString())

        if (!typeFilter.isNullOrEmpty() && typeFilter != "ALL") {
            clauses.add("type = ?")
            args.add(typeFilter)
        }
        if (cardIdFilter != null && cardIdFilter > 0) {
            clauses.add("card_id = ?")
            args.add(cardIdFilter.toString())
        }
        if (bucketIdFilter != null && bucketIdFilter > 0) {
            clauses.add("bucket_id = ?")
            args.add(bucketIdFilter.toString())
        }

        try {
            val where = if (clauses.isNotEmpty()) "WHERE " + clauses.joinToString(" AND ") else ""
            val cursor = db.rawQuery("SELECT * FROM transactions $where ORDER BY date DESC, id DESC", args.toTypedArray())
            cursor.use {
                while (it.moveToNext()) {
                    list.add(
                        TransactionItem(
                            id = it.safeGetLong("id"),
                            profileId = it.safeGetLong("profile_id", "profileId", profileId),
                            title = it.safeGetString("title", default = ""),
                            amount = it.safeGetDouble("amount", default = 0.0),
                            type = it.safeGetString("type", default = "EXPENSE"),
                            category = it.safeGetString("category", default = "General"),
                            date = it.safeGetString("date", default = ""),
                            cardId = it.safeGetLong("card_id", default = 0L),
                            currency = it.safeGetString("currency", default = "USD"),
                            notes = it.safeGetString("notes", default = ""),
                            bucketId = it.safeGetLong("bucket_id", default = 0L)
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading transactions table", e)
        }
        return list
    }

    private fun insertTransactionInternal(db: SQLiteDatabase, tx: TransactionItem): Long {
        val pId = if (tx.profileId > 0) tx.profileId else getActiveProfileId()
        val cv = ContentValues().apply {
            put("profile_id", pId)
            put("title", tx.title)
            put("amount", tx.amount)
            put("type", tx.type)
            put("category", tx.category)
            put("date", tx.date)
            put("card_id", tx.cardId)
            put("currency", tx.currency)
            put("notes", tx.notes)
            put("bucket_id", tx.bucketId)
        }
        val id = db.insertOrThrow("transactions", null, cv)
        val delta = if (tx.type == "INCOME") tx.amount else -tx.amount
        var targetBucketId = tx.bucketId
        if (targetBucketId <= 0L) {
            val c = db.rawQuery("SELECT id FROM wallet_buckets WHERE profile_id = ? ORDER BY id ASC LIMIT 1", arrayOf(pId.toString()))
            c.use {
                if (it.moveToFirst()) targetBucketId = it.getLong(0)
            }
            if (targetBucketId > 0L) {
                db.execSQL("UPDATE transactions SET bucket_id = ? WHERE id = ?", arrayOf(targetBucketId, id))
            }
        }
        if (targetBucketId > 0L) {
            db.execSQL("UPDATE wallet_buckets SET balance = balance + ? WHERE id = ?", arrayOf(delta, targetBucketId))
        }
        return id
    }

    fun insertTransaction(tx: TransactionItem): Long {
        val db = writableDatabase
        val id = insertTransactionInternal(db, tx)
        transactionUpdateFlow.tryEmit(Unit)
        walletUpdateFlow.tryEmit(Unit)
        return id
    }

    val transactionUpdateFlow = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 64)
    val walletUpdateFlow = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 64)
    val duesUpdateFlow = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 64)

    fun getMonthlyTransactions(profileId: Long, monthYear: String): List<TransactionItem> {
        val list = mutableListOf<TransactionItem>()
        try {
            val db = readableDatabase
            val cursor = db.rawQuery(
                "SELECT * FROM transactions WHERE profile_id = ? AND date LIKE ? ORDER BY date DESC, id DESC",
                arrayOf(profileId.toString(), "$monthYear%")
            )
            cursor.use {
                while (it.moveToNext()) {
                    list.add(
                        TransactionItem(
                            id = it.safeGetLong("id"),
                            profileId = it.safeGetLong("profile_id", "profileId", default = profileId),
                            title = it.safeGetString("title"),
                            amount = it.safeGetDouble("amount"),
                            type = it.safeGetString("type", default = "EXPENSE"),
                            category = it.safeGetString("category", default = "General"),
                            date = it.safeGetString("date"),
                            cardId = it.safeGetLong("card_id", "cardId"),
                            currency = it.safeGetString("currency", default = "USD"),
                            notes = it.safeGetString("notes"),
                            bucketId = it.safeGetLong("bucket_id", "bucketId")
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading monthly transactions for profile $profileId", e)
        }
        return list
    }

    fun getMonthlyTransactionsFlow(profileId: Long, monthYear: String): kotlinx.coroutines.flow.Flow<List<TransactionItem>> = kotlinx.coroutines.flow.flow {
        try {
            emit(getMonthlyTransactions(profileId, monthYear))
        } catch (e: Throwable) {
            e.printStackTrace()
            emit(emptyList())
        }
        transactionUpdateFlow.collect {
            try {
                emit(getMonthlyTransactions(profileId, monthYear))
            } catch (e: Throwable) {
                e.printStackTrace()
            }
        }
    }

    private fun deleteTransactionInternal(db: SQLiteDatabase, txId: Long): Int {
        val cursor = db.rawQuery("SELECT amount, type, card_id, bucket_id FROM transactions WHERE id = ?", arrayOf(txId.toString()))
        cursor.use {
            if (it.moveToFirst()) {
                val amt = it.getDouble(0)
                val type = it.getString(1)
                val bIdCol = it.getColumnIndex("bucket_id")
                val bucketId = if (bIdCol >= 0) it.getLong(bIdCol) else 0L
                val delta = if (type == "INCOME") -amt else amt
                if (bucketId > 0) {
                    db.execSQL("UPDATE wallet_buckets SET balance = balance + ? WHERE id = ?", arrayOf(delta, bucketId))
                }
            }
        }
        return db.delete("transactions", "id = ?", arrayOf(txId.toString()))
    }

    fun deleteTransaction(txId: Long): Int {
        val db = writableDatabase
        val count = deleteTransactionInternal(db, txId)
        transactionUpdateFlow.tryEmit(Unit)
        walletUpdateFlow.tryEmit(Unit)
        return count
    }

    private fun updateTransactionInternal(db: SQLiteDatabase, tx: TransactionItem): Int {
        val cursor = db.rawQuery("SELECT amount, type, card_id, bucket_id FROM transactions WHERE id = ?", arrayOf(tx.id.toString()))
        cursor.use {
            if (it.moveToFirst()) {
                val oldAmt = it.getDouble(0)
                val oldType = it.getString(1)
                val bIdCol = it.getColumnIndex("bucket_id")
                val oldBucketId = if (bIdCol >= 0) it.getLong(bIdCol) else 0L

                // 1. Revert old transaction effect on old bucket
                val revertDelta = if (oldType == "INCOME") -oldAmt else oldAmt
                if (oldBucketId > 0) {
                    db.execSQL("UPDATE wallet_buckets SET balance = balance + ? WHERE id = ?", arrayOf(revertDelta, oldBucketId))
                }

                // 2. Apply new transaction effect on new bucket
                val targetBucketId = if (tx.bucketId > 0) tx.bucketId else oldBucketId
                val applyDelta = if (tx.type == "INCOME") tx.amount else -tx.amount
                if (targetBucketId > 0) {
                    db.execSQL("UPDATE wallet_buckets SET balance = balance + ? WHERE id = ?", arrayOf(applyDelta, targetBucketId))
                }
            }
        }
        val cv = ContentValues().apply {
            put("title", tx.title)
            put("amount", tx.amount)
            put("type", tx.type)
            put("category", tx.category)
            put("date", tx.date)
            put("card_id", tx.cardId)
            put("currency", tx.currency)
            put("notes", tx.notes)
            put("bucket_id", tx.bucketId)
        }
        return db.update("transactions", cv, "id = ?", arrayOf(tx.id.toString()))
    }

    fun updateTransaction(tx: TransactionItem): Int {
        val db = writableDatabase
        val count = updateTransactionInternal(db, tx)
        transactionUpdateFlow.tryEmit(Unit)
        walletUpdateFlow.tryEmit(Unit)
        return count
    }

    fun clearAllTransactions(profileId: Long = getActiveProfileId()): Int {
        val db = writableDatabase
        val count = db.delete("transactions", "profile_id = ?", arrayOf(profileId.toString()))
        transactionUpdateFlow.tryEmit(Unit)
        walletUpdateFlow.tryEmit(Unit)
        return count
    }

    // ==========================================
    // DYNAMIC TRANSACTION CATEGORIES CRUD
    // ==========================================
    fun ensureTransactionCategoriesTable(db: SQLiteDatabase) {
        try {
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS transaction_categories (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT UNIQUE NOT NULL,
                    type TEXT DEFAULT 'BOTH',
                    is_default INTEGER DEFAULT 0,
                    color_hex TEXT DEFAULT '#0284C7',
                    icon TEXT DEFAULT 'category'
                )"""
            )
            ensureColumnExists(db, "transaction_categories", "color_hex", "TEXT DEFAULT '#0284C7'")
            ensureColumnExists(db, "transaction_categories", "icon", "TEXT DEFAULT 'category'")
        } catch (_: Exception) {}
    }

    fun seedDefaultTransactionCategories(db: SQLiteDatabase) {
        try {
            ensureTransactionCategoriesTable(db)
            val cursor = db.rawQuery("SELECT COUNT(*) FROM transaction_categories", null)
            val count = cursor.use { if (it.moveToFirst()) it.getInt(0) else 0 }
            if (count == 0) {
                db.execSQL("INSERT INTO transaction_categories (name, icon, color, type) VALUES ('Food & Dining', 'ic_food', '#F59E0B', 'EXPENSE')")
                db.execSQL("INSERT INTO transaction_categories (name, icon, color, type) VALUES ('Education', 'ic_book', '#00E5FF', 'EXPENSE')")
                db.execSQL("INSERT INTO transaction_categories (name, icon, color, type) VALUES ('Transport', 'ic_bus', '#10B981', 'EXPENSE')")
                db.execSQL("INSERT INTO transaction_categories (name, icon, color, type) VALUES ('Allowance', 'ic_wallet', '#8B5CF6', 'INCOME')")
            }
        } catch (_: Exception) {}
    }

    fun ensureDefaultTransactionCategories(db: SQLiteDatabase) {
        ensureTransactionCategoriesTable(db)
        seedDefaultTransactionCategories(db)
    }

    fun getAllTransactionCategories(typeFilter: String? = null): List<TransactionCategoryItem> {
        val list = mutableListOf<TransactionCategoryItem>()
        val db = readableDatabase
        ensureTransactionCategoriesTable(db)
        val query = if (typeFilter != null) {
            "SELECT id, name, type, is_default, color_hex, icon FROM transaction_categories WHERE type = ? OR type = 'BOTH' ORDER BY name ASC"
        } else {
            "SELECT id, name, type, is_default, color_hex, icon FROM transaction_categories ORDER BY name ASC"
        }
        val args = if (typeFilter != null) arrayOf(typeFilter) else null
        try {
            val cursor = db.rawQuery(query, args)
            cursor.use {
                val idCol = it.getColumnIndex("id")
                val nameCol = it.getColumnIndex("name")
                val typeCol = it.getColumnIndex("type")
                val defCol = it.getColumnIndex("is_default")
                val colorCol = it.getColumnIndex("color_hex")
                val iconCol = it.getColumnIndex("icon")
                while (it.moveToNext()) {
                    list.add(
                        TransactionCategoryItem(
                            id = if (idCol >= 0) it.getLong(idCol) else 0L,
                            name = if (nameCol >= 0) it.getString(nameCol) ?: "" else "",
                            type = if (typeCol >= 0) it.getString(typeCol) ?: "BOTH" else "BOTH",
                            isDefault = if (defCol >= 0) it.getInt(defCol) == 1 else false,
                            colorHex = if (colorCol >= 0) it.getString(colorCol) ?: "#0284C7" else "#0284C7",
                            icon = if (iconCol >= 0) it.getString(iconCol) ?: "category" else "category"
                        )
                    )
                }
            }
        } catch (_: Exception) {}
        return list
    }

    fun insertTransactionCategory(
        name: String,
        type: String = "BOTH",
        colorHex: String = "#0284C7",
        icon: String = "category"
    ): Long {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return -1L
        val db = writableDatabase
        ensureTransactionCategoriesTable(db)
        val cv = ContentValues().apply {
            put("name", trimmed)
            put("type", type)
            put("is_default", 0)
            put("color_hex", colorHex)
            put("icon", icon)
        }
        return db.insertWithOnConflict("transaction_categories", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun updateTransactionCategory(
        id: Long,
        newName: String,
        newType: String? = null,
        newColorHex: String? = null,
        newIcon: String? = null
    ): Int {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return 0
        val db = writableDatabase
        ensureTransactionCategoriesTable(db)
        var oldName: String? = null
        try {
            val cursor = db.rawQuery("SELECT name FROM transaction_categories WHERE id = ?", arrayOf(id.toString()))
            cursor.use {
                if (it.moveToFirst()) {
                    oldName = it.getString(0)
                }
            }
        } catch (_: Exception) {}

        val cv = ContentValues().apply {
            put("name", trimmed)
            if (newType != null) put("type", newType)
            if (newColorHex != null) put("color_hex", newColorHex)
            if (newIcon != null) put("icon", newIcon)
        }
        val count = db.update("transaction_categories", cv, "id = ?", arrayOf(id.toString()))
        if (count > 0 && oldName != null && oldName != trimmed) {
            try {
                val txCv = ContentValues().apply {
                    put("category", trimmed)
                }
                db.update("transactions", txCv, "category = ?", arrayOf(oldName))
            } catch (_: Exception) {}
        }
        return count
    }

    fun deleteTransactionCategory(id: Long): Int {
        val db = writableDatabase
        ensureTransactionCategoriesTable(db)
        return db.delete("transaction_categories", "id = ?", arrayOf(id.toString()))
    }

    fun getTransactionCountByCategory(categoryName: String): Int {
        val db = readableDatabase
        return try {
            val cursor = db.rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE LOWER(category) = LOWER(?)",
                arrayOf(categoryName.trim())
            )
            cursor.use {
                if (it.moveToFirst()) it.getInt(0) else 0
            }
        } catch (_: Exception) {
            0
        }
    }

    fun deleteCategoryAndReassignTransactions(
        id: Long,
        categoryName: String,
        fallbackCategory: String = "Uncategorized"
    ): Boolean {
        val db = writableDatabase
        ensureTransactionCategoriesTable(db)
        db.beginTransaction()
        return try {
            val cv = ContentValues().apply {
                put("category", fallbackCategory)
            }
            db.update("transactions", cv, "LOWER(category) = LOWER(?)", arrayOf(categoryName.trim()))
            db.delete("transaction_categories", "id = ?", arrayOf(id.toString()))
            db.setTransactionSuccessful()
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        } finally {
            if (db.inTransaction()) {
                db.endTransaction()
            }
        }
    }

    fun getTransactionCategoryByName(name: String): TransactionCategoryItem? {
        val db = readableDatabase
        ensureTransactionCategoriesTable(db)
        try {
            val cursor = db.rawQuery(
                "SELECT id, name, type, is_default, color_hex, icon FROM transaction_categories WHERE LOWER(name) = LOWER(?)",
                arrayOf(name.trim())
            )
            cursor.use {
                if (it.moveToFirst()) {
                    return TransactionCategoryItem(
                        id = it.safeGetLong("id"),
                        name = it.safeGetString("name"),
                        type = it.safeGetString("type", default = "BOTH"),
                        isDefault = it.safeGetBoolean("is_default", "isDefault"),
                        colorHex = it.safeGetString("color_hex", "colorHex", default = "#0284C7"),
                        icon = it.safeGetString("icon", default = "category")
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading transaction category $name", e)
        }
        return null
    }

    // ==========================================
    // WALLET BUCKETS CRUD
    // ==========================================
    fun getAllWalletBuckets(profileId: Long = getActiveProfileId()): List<WalletBucketItem> {
        val list = mutableListOf<WalletBucketItem>()
        try {
            val db = readableDatabase
            val cursor = db.rawQuery("SELECT * FROM wallet_buckets WHERE profile_id = ? ORDER BY id ASC", arrayOf(profileId.toString()))
            cursor.use {
                while (it.moveToNext()) {
                    list.add(
                        WalletBucketItem(
                            id = it.safeGetLong("id"),
                            profileId = it.safeGetLong("profile_id", "profileId", default = profileId),
                            name = it.safeGetString("name"),
                            icon = it.safeGetString("icon", default = "wallet"),
                            colorHex = it.safeGetString("color_hex", "colorHex", default = "#0284C7"),
                            connectedAccounts = it.safeGetString("connected_accounts", "connectedAccounts"),
                            balance = it.safeGetDouble("balance"),
                            note = it.safeGetString("note")
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading wallet buckets for profile $profileId", e)
        }
        return list
    }

    fun getWalletBucketById(id: Long): WalletBucketItem? {
        try {
            val db = readableDatabase
            val cursor = db.rawQuery("SELECT * FROM wallet_buckets WHERE id = ?", arrayOf(id.toString()))
            cursor.use {
                if (it.moveToFirst()) {
                    return WalletBucketItem(
                        id = it.safeGetLong("id", default = id),
                        profileId = it.safeGetLong("profile_id", "profileId", default = 1L),
                        name = it.safeGetString("name"),
                        icon = it.safeGetString("icon", default = "wallet"),
                        colorHex = it.safeGetString("color_hex", "colorHex", default = "#0284C7"),
                        connectedAccounts = it.safeGetString("connected_accounts", "connectedAccounts"),
                        balance = it.safeGetDouble("balance"),
                        note = it.safeGetString("note")
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading wallet bucket $id", e)
        }
        return null
    }

    fun insertWalletBucket(bucket: WalletBucketItem): Long {
        val db = writableDatabase
        val pId = if (bucket.profileId > 0) bucket.profileId else getActiveProfileId()
        val countCursor = db.rawQuery("SELECT COUNT(*) FROM wallet_buckets WHERE profile_id = ?", arrayOf(pId.toString()))
        var count = 0
        countCursor.use { if (it.moveToFirst()) count = it.getInt(0) }
        if (count >= 5) return -1L

        val cv = ContentValues().apply {
            put("profile_id", pId)
            put("name", bucket.name)
            put("icon", bucket.icon)
            put("color_hex", bucket.colorHex)
            put("connected_accounts", bucket.connectedAccounts)
            put("balance", bucket.balance)
            put("note", bucket.note)
        }
        val id = db.insertWithOnConflict("wallet_buckets", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        walletUpdateFlow.tryEmit(Unit)
        transactionUpdateFlow.tryEmit(Unit)
        return id
    }

    fun updateWalletBucket(bucket: WalletBucketItem): Int {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("name", bucket.name)
            put("icon", bucket.icon)
            put("color_hex", bucket.colorHex)
            put("connected_accounts", bucket.connectedAccounts)
            put("balance", bucket.balance)
            put("note", bucket.note)
        }
        val rows = db.update("wallet_buckets", cv, "id = ?", arrayOf(bucket.id.toString()))
        walletUpdateFlow.tryEmit(Unit)
        transactionUpdateFlow.tryEmit(Unit)
        return rows
    }

    fun updateBucketBalance(bucketId: Long, newBalance: Double): Int {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("balance", newBalance)
        }
        val rows = db.update("wallet_buckets", cv, "id = ?", arrayOf(bucketId.toString()))
        walletUpdateFlow.tryEmit(Unit)
        transactionUpdateFlow.tryEmit(Unit)
        return rows
    }

    fun deleteWalletBucket(bucketId: Long): Int {
        if (bucketId <= 0L) return 0
        val bucket = getWalletBucketById(bucketId) ?: return 0
        val db = writableDatabase
        var deleted = 0
        db.beginTransaction()
        try {
            // Delete all transactions associated with this bucket / category in the bucket's profile
            db.delete(
                "transactions",
                "(bucket_id = ? OR category = ?) AND profile_id = ?",
                arrayOf(bucketId.toString(), bucket.name, bucket.profileId.toString())
            )
            // Clear bucket link from subscriptions in the bucket's profile
            try {
                val cv = ContentValues().apply {
                    put("bucket_id", 0)
                    put("bucket_name", "")
                }
                db.update(
                    "subscriptions",
                    cv,
                    "(bucket_id = ? OR bucket_name = ?) AND profile_id = ?",
                    arrayOf(bucketId.toString(), bucket.name, bucket.profileId.toString())
                )
            } catch (_: Exception) {}
            try {
                db.delete("accounts", "id = ?", arrayOf(bucketId.toString()))
            } catch (_: Exception) {}
            deleted = db.delete("wallet_buckets", "id = ?", arrayOf(bucketId.toString()))
            db.setTransactionSuccessful()
        } finally {
            if (db.inTransaction()) {
                db.endTransaction()
            }
        }
        if (deleted > 0) {
            walletUpdateFlow.tryEmit(Unit)
            transactionUpdateFlow.tryEmit(Unit)
            subscriptionUpdateFlow.tryEmit(Unit)
        }
        return deleted
    }

    fun getTotalBucketBalance(profileId: Long = getActiveProfileId()): Double {
        val db = readableDatabase
        val cursor = db.rawQuery("SELECT SUM(balance) FROM wallet_buckets WHERE profile_id = ?", arrayOf(profileId.toString()))
        cursor.use {
            if (it.moveToFirst() && !it.isNull(0)) return it.getDouble(0)
        }
        return 0.0
    }

    /**
     * Pure 100% raw database total balance without any currency exchange division or multiplication.
     */
    fun getTotalBalance(): Double = getTotalBucketBalance()

    /**
     * Pure 100% raw monthly income without currency exchange division.
     */
    fun getMonthlyIncome(): Double {
        val monthPrefix = SimpleDateFormat("yyyy-MM", Locale.US).format(Date())
        return getTotalIncome(monthPrefix)
    }

    /**
     * Pure 100% raw monthly expenses without currency exchange division.
     */
    fun getMonthlyExpense(): Double {
        val monthPrefix = SimpleDateFormat("yyyy-MM", Locale.US).format(Date())
        return getTotalExpenses(monthPrefix)
    }

    fun getBucketIncome(bucketId: Long): Double {
        val db = readableDatabase
        val cursor = db.rawQuery("SELECT SUM(amount) FROM transactions WHERE bucket_id = ? AND type = 'INCOME'", arrayOf(bucketId.toString()))
        cursor.use {
            if (it.moveToFirst() && !it.isNull(0)) return it.getDouble(0)
        }
        return 0.0
    }

    fun getBucketExpenses(bucketId: Long): Double {
        val db = readableDatabase
        val cursor = db.rawQuery("SELECT SUM(amount) FROM transactions WHERE bucket_id = ? AND type = 'EXPENSE'", arrayOf(bucketId.toString()))
        cursor.use {
            if (it.moveToFirst() && !it.isNull(0)) return it.getDouble(0)
        }
        return 0.0
    }

    fun getTransactionsByBucket(bucketId: Long, typeFilter: String? = null): List<TransactionItem> {
        val list = mutableListOf<TransactionItem>()
        try {
            val db = readableDatabase
            val clauses = mutableListOf("bucket_id = ?")
            val args = mutableListOf(bucketId.toString())
            if (!typeFilter.isNullOrEmpty() && typeFilter != "ALL") {
                clauses.add("type = ?")
                args.add(typeFilter)
            }
            val where = "WHERE " + clauses.joinToString(" AND ")
            val cursor = db.rawQuery("SELECT * FROM transactions $where ORDER BY date DESC, id DESC", args.toTypedArray())
            cursor.use {
                while (it.moveToNext()) {
                    list.add(
                        TransactionItem(
                            id = it.safeGetLong("id"),
                            title = it.safeGetString("title"),
                            amount = it.safeGetDouble("amount"),
                            type = it.safeGetString("type", default = "EXPENSE"),
                            category = it.safeGetString("category", default = "General"),
                            date = it.safeGetString("date"),
                            cardId = it.safeGetLong("card_id", "cardId"),
                            currency = it.safeGetString("currency", default = "USD"),
                            notes = it.safeGetString("notes"),
                            bucketId = it.safeGetLong("bucket_id", "bucketId", default = bucketId),
                            profileId = it.safeGetLong("profile_id", "profileId", default = 1L)
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading transactions for bucket $bucketId", e)
        }
        return list
    }

    // ==========================================
    // RECURRING SUBSCRIPTIONS CRUD
    // ==========================================
    fun getAllSubscriptions(profileId: Long = getActiveProfileId()): List<SubscriptionItem> {
        val list = mutableListOf<SubscriptionItem>()
        try {
            ensureSubscriptionsTable()
            val db = readableDatabase
            val cursor = db.rawQuery("SELECT * FROM subscriptions WHERE profile_id = ? ORDER BY id ASC", arrayOf(profileId.toString()))
            cursor.use {
                while (it.moveToNext()) {
                    val autoLog = it.safeGetBoolean("auto_log", "autoLog", default = true)
                    val pId = it.safeGetLong("profile_id", "profileId", default = profileId)
                    val sName = it.safeGetString("service_name", "name")
                    val cost = it.safeGetDouble("cost", "amount")
                    var renewal = it.safeGetString("renewal_date", "renewalDate")
                    if (renewal.isBlank()) {
                        val dueDay = it.safeGetInt("dueDay", "due_day", default = 0)
                        if (dueDay > 0) {
                            val d = dueDay.coerceIn(1, 28)
                            val cal = java.util.Calendar.getInstance()
                            renewal = String.format(Locale.US, "%04d-%02d-%02d", cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH) + 1, d)
                        }
                    }

                    list.add(
                        SubscriptionItem(
                            id = it.safeGetLong("id"),
                            serviceName = sName,
                            cost = cost,
                            currency = it.safeGetString("currency", default = "BDT"),
                            billingCycle = it.safeGetString("billing_cycle", "billingCycle", default = "MONTHLY"),
                            renewalDate = renewal,
                            bucketId = it.safeGetLong("bucket_id", "linkedAccountId"),
                            bucketName = it.safeGetString("bucket_name", "bucketName"),
                            category = it.safeGetString("category", default = "Entertainment"),
                            icon = it.safeGetString("icon", default = "subscription"),
                            isActive = it.safeGetBoolean("is_active", "isActive", default = true),
                            autoLog = autoLog,
                            profileId = pId
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading subscriptions for profile $profileId", e)
        }
        return list
    }

    fun insertSubscription(sub: SubscriptionItem): Long {
        ensureSubscriptionsTable()
        val db = writableDatabase
        val pId = if (sub.profileId > 0) sub.profileId else getActiveProfileId()
        val cv = ContentValues().apply {
            put("service_name", sub.serviceName)
            put("name", sub.serviceName)
            put("cost", sub.cost)
            put("amount", sub.cost)
            put("currency", sub.currency)
            put("billing_cycle", sub.billingCycle)
            put("renewal_date", sub.renewalDate)
            put("bucket_id", sub.bucketId)
            put("linkedAccountId", sub.bucketId)
            put("linked_account_id", sub.bucketId)
            put("bucket_name", sub.bucketName)
            put("category", sub.category)
            put("icon", sub.icon)
            put("is_active", if (sub.isActive) 1 else 0)
            put("auto_log", if (sub.autoLog) 1 else 0)
            put("profile_id", pId)
            put("profileId", pId)
        }
        val rowId = db.insertWithOnConflict("subscriptions", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        subscriptionUpdateFlow.tryEmit(Unit)
        return rowId
    }

    fun updateSubscription(sub: SubscriptionItem): Int {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("service_name", sub.serviceName)
            put("cost", sub.cost)
            put("currency", sub.currency)
            put("billing_cycle", sub.billingCycle)
            put("renewal_date", sub.renewalDate)
            put("bucket_id", sub.bucketId)
            put("bucket_name", sub.bucketName)
            put("category", sub.category)
            put("icon", sub.icon)
            put("is_active", if (sub.isActive) 1 else 0)
            put("auto_log", if (sub.autoLog) 1 else 0)
        }
        val rows = db.update("subscriptions", cv, "id = ?", arrayOf(sub.id.toString()))
        subscriptionUpdateFlow.tryEmit(Unit)
        return rows
    }

    fun updateSubscriptionRenewalDate(subId: Long, newRenewalDate: String): Int {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("renewal_date", newRenewalDate)
        }
        val rows = db.update("subscriptions", cv, "id = ?", arrayOf(subId.toString()))
        subscriptionUpdateFlow.tryEmit(Unit)
        return rows
    }

    private fun cancelSubscriptionNotification(subId: Long) {
        try {
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
            nm?.cancel((92000 + subId).toInt())
        } catch (_: Exception) {}
    }

    fun deleteSubscription(subId: Long): Int {
        cancelSubscriptionNotification(subId)
        val db = writableDatabase
        val rows = db.delete("subscriptions", "id = ?", arrayOf(subId.toString()))
        subscriptionUpdateFlow.tryEmit(Unit)
        return rows
    }

    fun updateSubscriptionPaidState(subId: Long, monthYearKey: String, nextRenewalDate: String) {
        val db = this.writableDatabase
        val values = ContentValues().apply {
            put("last_paid_month_year", monthYearKey)
            put("next_renewal_date", nextRenewalDate)
        }
        db.update("subscriptions", values, "id = ?", arrayOf(subId.toString()))
        subscriptionUpdateFlow.tryEmit(Unit)
    }

    fun deductAccountBalance(accountId: Long, amount: Double) {
        val db = this.writableDatabase
        try {
            db.execSQL("UPDATE accounts SET balance = balance - ? WHERE id = ?", arrayOf(amount, accountId))
        } catch (_: Exception) {}
        try {
            db.execSQL("UPDATE wallet_buckets SET balance = balance - ? WHERE id = ?", arrayOf(amount, accountId))
        } catch (_: Exception) {}
        walletUpdateFlow.tryEmit(Unit)
    }

    fun getAccountById(id: Long): WalletBucketItem? {
        return getWalletBucketById(id)
    }

    fun insertTransaction(tx: com.duorhythm.app.data.model.TransactionEntity): Long {
        val db = writableDatabase
        val pId = if (tx.profileId > 0) tx.profileId else getActiveProfileId()
        val cv = ContentValues().apply {
            put("profile_id", pId)
            put("title", tx.title)
            put("amount", tx.amount)
            put("type", tx.type)
            put("category", tx.category)
            put("date", tx.date)
            put("card_id", tx.cardId ?: 0L)
            put("currency", tx.currency)
            put("notes", if (tx.note.isNotBlank()) tx.note else tx.notes)
            put("bucket_id", if (tx.accountId > 0) tx.accountId else tx.bucketId)
            put("account_id", if (tx.accountId > 0) tx.accountId else tx.bucketId)
        }
        val id = db.insertWithOnConflict("transactions", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        transactionUpdateFlow.tryEmit(Unit)
        walletUpdateFlow.tryEmit(Unit)
        return id
    }

    fun getTodayTotalExpense(dateStr: String, profileId: Long = getActiveProfileId()): Double {
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT SUM(amount) FROM transactions WHERE type = 'EXPENSE' AND date = ? AND profile_id = ?",
            arrayOf(dateStr, profileId.toString())
        )
        c.use {
            return if (it.moveToFirst() && !it.isNull(0)) it.getDouble(0) else 0.0
        }
    }

    fun getTotalIncome(monthPrefix: String? = null, profileId: Long = getActiveProfileId()): Double {
        return try {
            val db = readableDatabase
            val query = if (!monthPrefix.isNullOrEmpty()) {
                "SELECT SUM(amount) FROM transactions WHERE type = 'INCOME' AND date LIKE ? AND profile_id = ?"
            } else {
                "SELECT SUM(amount) FROM transactions WHERE type = 'INCOME' AND profile_id = ?"
            }
            val args = if (!monthPrefix.isNullOrEmpty()) {
                arrayOf("$monthPrefix%", profileId.toString())
            } else {
                arrayOf(profileId.toString())
            }
            val c = db.rawQuery(query, args)
            c.use {
                if (it.moveToFirst() && !it.isNull(0)) it.getDouble(0) else 0.0
            }
        } catch (_: Exception) {
            0.0
        }
    }

    fun getTotalExpenses(monthPrefix: String? = null, profileId: Long = getActiveProfileId()): Double {
        return try {
            val db = readableDatabase
            val query = if (!monthPrefix.isNullOrEmpty()) {
                "SELECT SUM(amount) FROM transactions WHERE type = 'EXPENSE' AND date LIKE ? AND profile_id = ?"
            } else {
                "SELECT SUM(amount) FROM transactions WHERE type = 'EXPENSE' AND profile_id = ?"
            }
            val args = if (!monthPrefix.isNullOrEmpty()) {
                arrayOf("$monthPrefix%", profileId.toString())
            } else {
                arrayOf(profileId.toString())
            }
            val c = db.rawQuery(query, args)
            c.use {
                if (it.moveToFirst() && !it.isNull(0)) it.getDouble(0) else 0.0
            }
        } catch (_: Exception) {
            0.0
        }
    }

    // ==========================================
    // CURRENCY RATES
    // ==========================================
    fun getAllCurrencyRates(): List<CurrencyRate> {
        val list = mutableListOf<CurrencyRate>()
        try {
            val db = readableDatabase
            val cursor = db.rawQuery("SELECT * FROM currency_rates", null)
            cursor.use {
                while (it.moveToNext()) {
                    list.add(
                        CurrencyRate(
                            code = it.safeGetString("code"),
                            rate = it.safeGetDouble("rate"),
                            symbol = it.safeGetString("symbol"),
                            lastUpdated = it.safeGetString("last_updated", "lastUpdated")
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading currency rates", e)
        }
        val priorityOrder = listOf(
            "BDT", "USD", "EUR", "GBP", "INR", "JPY",
            "CAD", "AUD", "AED", "SAR", "SGD", "MYR", "PKR"
        )
        return list.sortedWith(compareBy({
            val idx = priorityOrder.indexOf(it.code)
            if (idx >= 0) idx else 999
        }, { it.code }))
    }

    fun updateCurrencyRate(code: String, rate: Double, lastUpdated: String) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("rate", rate)
            put("last_updated", lastUpdated)
        }
        val affected = db.update("currency_rates", cv, "code = ?", arrayOf(code))
        if (affected == 0) {
            val defaultSymbol = when (code) {
                "BDT" -> "৳"
                "USD" -> "$"
                "EUR" -> "€"
                "GBP" -> "£"
                "INR" -> "₹"
                "JPY" -> "¥"
                "CAD" -> "C$"
                "AUD" -> "A$"
                "AED" -> "AED"
                "SAR" -> "SAR"
                "SGD" -> "S$"
                "MYR" -> "RM"
                "PKR" -> "₨"
                else -> code
            }
            cv.put("code", code)
            cv.put("symbol", defaultSymbol)
            db.insertWithOnConflict("currency_rates", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    // ==========================================
    // TASKS (TickTick style)
    // ==========================================
    fun getAllTasks(filter: String = "ALL", isGoal: Boolean? = null, profileId: Long = getActiveProfileId()): List<TaskItem> {
        val list = mutableListOf<TaskItem>()
        try {
            val db = readableDatabase
            val goalClause = when (isGoal) {
                true -> " AND is_goal = 1"
                false -> " AND is_goal = 0"
                null -> ""
            }
            val profileWhere = "profile_id = ?"
            val (query, args) = when (filter) {
                "TODAY" -> {
                    val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                    Pair("SELECT * FROM tasks WHERE due_date = '$today' AND is_completed = 0 AND $profileWhere$goalClause ORDER BY priority DESC, id DESC", arrayOf(profileId.toString()))
                }
                "COMPLETED" -> Pair("SELECT * FROM tasks WHERE is_completed = 1 AND $profileWhere$goalClause ORDER BY id DESC", arrayOf(profileId.toString()))
                "GOALS" -> Pair("SELECT * FROM tasks WHERE is_goal = 1 AND $profileWhere ORDER BY id DESC", arrayOf(profileId.toString()))
                "HIGH" -> Pair("SELECT * FROM tasks WHERE priority = 'HIGH' AND is_completed = 0 AND $profileWhere$goalClause ORDER BY id DESC", arrayOf(profileId.toString()))
                "ALL" -> Pair("SELECT * FROM tasks WHERE $profileWhere$goalClause ORDER BY is_completed ASC, priority DESC, id DESC", arrayOf(profileId.toString()))
                else -> Pair("SELECT * FROM tasks WHERE category = ? AND $profileWhere$goalClause ORDER BY is_completed ASC, priority DESC, id DESC", arrayOf(filter, profileId.toString()))
            }
            val cursor = db.rawQuery(query, args)
            cursor.use {
                while (it.moveToNext()) {
                    val rawDue = it.safeGetString("due_date", "dueDate")
                    val dueDate = if (rawDue.isBlank()) null else rawDue

                    val rawStart = it.safeGetString("start_date", "startDate")
                    val startDate = if (rawStart.isBlank()) null else rawStart
                    val pId = it.safeGetLong("profile_id", "profileId", default = profileId)

                    list.add(
                        TaskItem(
                            id = it.safeGetLong("id"),
                            profileId = pId,
                            title = it.safeGetString("title"),
                            description = it.safeGetString("description"),
                            category = it.safeGetString("category", default = "General"),
                            dueDate = dueDate,
                            priority = it.safeGetString("priority", default = "MEDIUM"),
                            isCompleted = it.safeGetBoolean("is_completed", "isCompleted"),
                            isGoal = it.safeGetBoolean("is_goal", "isGoal"),
                            progress = it.safeGetInt("progress"),
                            startDate = startDate
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading tasks for profile $profileId (filter=$filter)", e)
        }
        return list
    }

    val taskUpdateFlow = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 64)
    val timetableUpdateFlow = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 64)
    val courseUpdateFlow = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 64)
    val assessmentUpdateFlow = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 64)
    val directoryUpdateFlow = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 64)
    val workOrderUpdateFlow = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 64)

    fun getTasksFlow(profileId: Long = getActiveProfileId(), isGoal: Boolean? = null): kotlinx.coroutines.flow.Flow<List<TaskItem>> = kotlinx.coroutines.flow.flow {
        emit(getAllTasks("ALL", isGoal, profileId))
        taskUpdateFlow.collect {
            emit(getAllTasks("ALL", isGoal, profileId))
        }
    }

    fun getScheduleForDayFlow(dayOfWeek: Int, profileId: Long = getActiveProfileId()): kotlinx.coroutines.flow.Flow<List<ClassScheduleItem>> = kotlinx.coroutines.flow.flow {
        emit(getScheduleForDay(dayOfWeek, profileId))
        timetableUpdateFlow.collect {
            emit(getScheduleForDay(dayOfWeek, profileId))
        }
    }

    fun getCoursesFlow(profileId: Long = getActiveProfileId()): kotlinx.coroutines.flow.Flow<List<StudentSubject>> = kotlinx.coroutines.flow.flow {
        emit(getAllStudentSubjects(profileId))
        courseUpdateFlow.collect {
            emit(getAllStudentSubjects(profileId))
        }
    }

    fun getExamsFlow(profileId: Long = getActiveProfileId()): kotlinx.coroutines.flow.Flow<List<Pair<SubjectWorkItem, StudentSubject>>> = kotlinx.coroutines.flow.flow {
        emit(getAllExams(null, profileId))
        assessmentUpdateFlow.collect {
            emit(getAllExams(null, profileId))
        }
    }

    fun getContactsForPortalFlow(isStudent: Boolean, roleFilter: String? = null, profileId: Long = getActiveProfileId()): kotlinx.coroutines.flow.Flow<List<ContactGroupItem>> = kotlinx.coroutines.flow.flow {
        emit(getContactsForPortal(isStudent, roleFilter, profileId))
        directoryUpdateFlow.collect {
            emit(getContactsForPortal(isStudent, roleFilter, profileId))
        }
    }

    fun getClientOrdersFlow(profileId: Long = getActiveProfileId()): kotlinx.coroutines.flow.Flow<List<ClientOrder>> = kotlinx.coroutines.flow.flow {
        emit(getClientOrders(profileId))
        workOrderUpdateFlow.collect {
            emit(getClientOrders(profileId))
        }
    }

    fun getTasks(profileId: Long = getActiveProfileId()): List<TaskItem> = getAllTasks("ALL", null, profileId)

    fun insertTask(task: TaskItem): Long {
        val db = writableDatabase
        val pId = if (task.profileId > 0) task.profileId else getActiveProfileId()
        val cv = ContentValues().apply {
            put("profile_id", pId)
            put("title", task.title)
            put("description", task.description)
            put("category", task.category)
            if (!task.dueDate.isNullOrBlank()) {
                put("due_date", task.dueDate.trim())
            } else {
                putNull("due_date")
            }
            if (!task.startDate.isNullOrBlank()) {
                put("start_date", task.startDate.trim())
            } else {
                putNull("start_date")
            }
            put("priority", task.priority)
            put("is_completed", if (task.isCompleted) 1 else 0)
            put("is_goal", if (task.isGoal) 1 else 0)
            put("progress", task.progress)
        }
        val rowId = db.insertWithOnConflict("tasks", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        taskUpdateFlow.tryEmit(Unit)
        return rowId
    }

    fun updateTaskCompletion(taskId: Long, isCompleted: Boolean) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("is_completed", if (isCompleted) 1 else 0)
        }
        db.update("tasks", cv, "id = ?", arrayOf(taskId.toString()))
        taskUpdateFlow.tryEmit(Unit)
    }

    fun updateTaskProgress(taskId: Long, progress: Int) {
        val db = writableDatabase
        val validProgress = progress.coerceIn(0, 100)
        val cv = ContentValues().apply {
            put("progress", validProgress)
            if (validProgress == 100) {
                put("is_completed", 1)
            }
        }
        db.update("tasks", cv, "id = ?", arrayOf(taskId.toString()))
        taskUpdateFlow.tryEmit(Unit)
    }

    fun updateTask(task: TaskItem): Int {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("title", task.title)
            put("description", task.description)
            put("category", task.category)
            if (!task.dueDate.isNullOrBlank()) {
                put("due_date", task.dueDate.trim())
            } else {
                putNull("due_date")
            }
            if (!task.startDate.isNullOrBlank()) {
                put("start_date", task.startDate.trim())
            } else {
                putNull("start_date")
            }
            put("priority", task.priority)
            put("is_completed", if (task.isCompleted) 1 else 0)
            put("is_goal", if (task.isGoal) 1 else 0)
            put("progress", task.progress)
        }
        val rows = db.update("tasks", cv, "id = ?", arrayOf(task.id.toString()))
        taskUpdateFlow.tryEmit(Unit)
        return rows
    }

    fun deleteTask(taskId: Long): Int {
        try {
            com.duorhythm.app.scheduler.TaskAlarmScheduler.cancelTaskReminder(appContext, taskId)
        } catch (_: Exception) {}
        val db = writableDatabase
        val rows = db.delete("tasks", "id = ?", arrayOf(taskId.toString()))
        taskUpdateFlow.tryEmit(Unit)
        return rows
    }

    // ==========================================
    // SCHEDULE & ATTENDANCE
    // ==========================================
    fun getScheduleForDay(dayOfWeek: Int, profileId: Long = getActiveProfileId()): List<ClassScheduleItem> {
        val list = mutableListOf<ClassScheduleItem>()
        try {
            val db = readableDatabase
            val cursor = db.rawQuery(
                "SELECT * FROM classes WHERE profile_id = ? AND day_of_week = ? ORDER BY start_time ASC",
                arrayOf(profileId.toString(), dayOfWeek.toString())
            )
            cursor.use {
                while (it.moveToNext()) {
                    val pId = it.safeGetLong("profile_id", "profileId", default = profileId)
                    list.add(
                        ClassScheduleItem(
                            id = it.safeGetLong("id"),
                            profileId = pId,
                            subjectName = it.safeGetString("subject_name", "subjectName"),
                            room = it.safeGetString("room"),
                            teacher = it.safeGetString("teacher"),
                            dayOfWeek = it.safeGetInt("day_of_week", "dayOfWeek", default = dayOfWeek),
                            startTime = it.safeGetString("start_time", "startTime"),
                            endTime = it.safeGetString("end_time", "endTime"),
                            colorHex = it.safeGetString("color_hex", "colorHex", default = "#2563EB"),
                            classType = it.safeGetString("class_type", "classType", default = "LECTURE"),
                            buildingOrLink = it.safeGetString("building_or_link", "buildingOrLink")
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading schedule for day $dayOfWeek, profile $profileId", e)
        }
        return list.sortedBy { parseTimeToMinutesInternal(it.startTime) }
    }

    fun getAllClasses(profileId: Long = getActiveProfileId()): List<ClassScheduleItem> {
        val list = mutableListOf<ClassScheduleItem>()
        try {
            val db = readableDatabase
            val cursor = db.rawQuery(
                "SELECT * FROM classes WHERE profile_id = ? ORDER BY day_of_week ASC, start_time ASC",
                arrayOf(profileId.toString())
            )
            cursor.use {
                while (it.moveToNext()) {
                    val pId = it.safeGetLong("profile_id", "profileId", default = profileId)
                    list.add(
                        ClassScheduleItem(
                            id = it.safeGetLong("id"),
                            profileId = pId,
                            subjectName = it.safeGetString("subject_name", "subjectName"),
                            room = it.safeGetString("room"),
                            teacher = it.safeGetString("teacher"),
                            dayOfWeek = it.safeGetInt("day_of_week", "dayOfWeek", default = 1),
                            startTime = it.safeGetString("start_time", "startTime"),
                            endTime = it.safeGetString("end_time", "endTime"),
                            colorHex = it.safeGetString("color_hex", "colorHex", default = "#2563EB"),
                            classType = it.safeGetString("class_type", "classType", default = "LECTURE"),
                            buildingOrLink = it.safeGetString("building_or_link", "buildingOrLink")
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading all classes for profile $profileId", e)
        }
        return list
    }

    fun getClasses(profileId: Long = getActiveProfileId()): List<ClassScheduleItem> = getAllClasses(profileId)

    fun getClasses(profileId: Long = getActiveProfileId(), dayOfWeek: Int): List<ClassScheduleItem> {
        val dbDay = com.duorhythm.app.util.TimetableUtils.calendarDayToDbDay(dayOfWeek)
        val res = getScheduleForDay(dbDay, profileId)
        if (res.isNotEmpty()) return res
        val direct = getScheduleForDay(dayOfWeek, profileId)
        if (direct.isNotEmpty()) return direct
        return emptyList()
    }

    fun getClassesByDayName(profileId: Long = getActiveProfileId(), targetDayName: String): List<ClassEntity> {
        val isoDay = when (targetDayName.trim().lowercase()) {
            "monday", "mon" -> 1
            "tuesday", "tue" -> 2
            "wednesday", "wed" -> 3
            "thursday", "thu" -> 4
            "friday", "fri" -> 5
            "saturday", "sat" -> 6
            "sunday", "sun" -> 7
            else -> 1
        }
        val isoClasses = getClassesForIsoDay(profileId, isoDay)
        if (isoClasses.isNotEmpty()) return isoClasses

        val list = mutableListOf<ClassEntity>()
        val db = this.readableDatabase

        val query = """
            SELECT * FROM classes 
            WHERE profile_id = ? 
              AND (day_of_week = ? OR LOWER(day_name) = LOWER(?) OR day_name LIKE ?)
            ORDER BY start_time ASC
        """.trimIndent()

        var cursor: Cursor? = null
        try {
            cursor = db.rawQuery(query, arrayOf(profileId.toString(), isoDay.toString(), targetDayName, "%$targetDayName%"))
            val idIdx = cursor.getColumnIndexSafe("id")
            val subNameIdx = cursor.getColumnIndexSafe("subject_name")
            val teacherIdx = cursor.getColumnIndexSafe("teacher_name").takeIf { it != -1 } ?: cursor.getColumnIndexSafe("teacher")
            val roomIdx = cursor.getColumnIndexSafe("room")
            val startIdx = cursor.getColumnIndexSafe("start_time")
            val endIdx = cursor.getColumnIndexSafe("end_time")
            val dayNameIdx = cursor.getColumnIndexSafe("day_name")
            val dayOfWeekIdx = cursor.getColumnIndexSafe("day_of_week")
            val typeColIndex = cursor.getColumnIndexSafe("class_type").takeIf { it != -1 }
                ?: cursor.getColumnIndexSafe("type").takeIf { it != -1 }
                ?: cursor.getColumnIndexSafe("session_type").takeIf { it != -1 }

            while (cursor.moveToNext()) {
                val tName = if (teacherIdx != -1) cursor.getString(teacherIdx) else ""
                val resolvedClassType = if (typeColIndex != null) {
                    cursor.getString(typeColIndex)?.trim()?.uppercase() ?: "LECTURE"
                } else {
                    "LECTURE"
                }
                list.add(
                    ClassEntity(
                        id = if (idIdx != -1) cursor.getLong(idIdx) else 0L,
                        profileId = profileId,
                        subjectName = if (subNameIdx != -1) cursor.getString(subNameIdx) else "",
                        teacher = tName,
                        teacherName = tName,
                        room = if (roomIdx != -1) cursor.getString(roomIdx) else "",
                        startTime = if (startIdx != -1) cursor.getString(startIdx) else "",
                        endTime = if (endIdx != -1) cursor.getString(endIdx) else "",
                        dayName = if (dayNameIdx != -1 && !cursor.getString(dayNameIdx).isNullOrEmpty()) cursor.getString(dayNameIdx) else targetDayName,
                        dayOfWeek = if (dayOfWeekIdx != -1) cursor.getInt(dayOfWeekIdx) else isoDay,
                        classType = resolvedClassType,
                        type = resolvedClassType
                    )
                )
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_CLASS", "Error reading classes for $targetDayName", e)
        } finally {
            cursor?.close()
        }
        return list.sortedBy { parseTimeToMinutesInternal(it.startTime) }
    }

    @Volatile
    private var isDayMappingSynced = false

    fun syncDayMappingDirectly() {
        if (isDayMappingSynced) return
        val db = this.writableDatabase
        try {
            db.beginTransaction()

            // 1. Map Monday Classes (ISO 1)
            db.execSQL("""
                UPDATE classes 
                SET day_of_week = 1, day_name = 'Monday' 
                WHERE (subject_name = 'Physics 2' AND (start_time LIKE '%8:45%' OR start_time LIKE '%08:45%'))
                   OR (subject_name LIKE 'Mathematics 3%' AND (start_time LIKE '%10:15%' OR room = '805'))
                   OR (subject_name LIKE 'Digital Electronics 1%')
            """.trimIndent())

            // 2. Map Tuesday Classes (ISO 2)
            db.execSQL("""
                UPDATE classes 
                SET day_of_week = 2, day_name = 'Tuesday' 
                WHERE (subject_name = 'Physics 2' AND (start_time LIKE '%1:40%' OR start_time LIKE '%01:40%') AND room = '502')
                   OR (subject_name LIKE 'Computer Graphics Design%')
                   OR (subject_name LIKE 'IT Support Services%' AND room = '203')
            """.trimIndent())

            // 3. Map Wednesday Classes (ISO 3)
            db.execSQL("""
                UPDATE classes 
                SET day_of_week = 3, day_name = 'Wednesday' 
                WHERE (subject_name LIKE '%Python%' AND (start_time LIKE '%8:45%' OR start_time LIKE '%08:45%' OR room = '704'))
                   OR (subject_name LIKE 'Mathematics 3%' AND room = '904')
                   OR (subject_name LIKE 'IT Support Services%' AND room = '805')
            """.trimIndent())

            // 4. Map Sunday Classes (ISO 7)
            db.execSQL("""
                UPDATE classes 
                SET day_of_week = 7, day_name = 'Sunday' 
                WHERE (subject_name = 'Physics 2' AND room = '904')
                   OR (subject_name LIKE '%Python%' AND (start_time LIKE '%3:00%' OR start_time LIKE '%03:00%' OR room = '904'))
            """.trimIndent())

            db.setTransactionSuccessful()
            isDayMappingSynced = true
            Log.d("DUO_DB", "Direct timetable mapping sync completed successfully.")
        } catch (e: Exception) {
            Log.e("DUO_DB", "Error in syncDayMappingDirectly", e)
        } finally {
            if (db.inTransaction()) {
                db.endTransaction()
            }
        }
    }

    fun getClassesForDay(calDayOfWeek: Int, dayName: String): List<ClassEntity> =
        getClassesForDay(getActiveProfileId(), calDayOfWeek, dayName)

    fun getClassesForDay(profileId: Long = getActiveProfileId(), calDayOfWeek: Int, dayName: String): List<ClassEntity> {
        syncDayMappingDirectly()
        val list = mutableListOf<ClassEntity>()
        val db = this.readableDatabase
        val shortDay = dayName.take(3) // "Mon", "Tue", etc.

        val query = """
            SELECT * FROM classes 
            WHERE profile_id = ? 
              AND (
                  day_of_week = ? 
                  OR LOWER(TRIM(day_name)) = LOWER(TRIM(?))
                  OR LOWER(day_name) LIKE LOWER(?)
              )
            ORDER BY start_time ASC
        """.trimIndent()

        var cursor: Cursor? = null
        try {
            cursor = db.rawQuery(query, arrayOf(profileId.toString(), calDayOfWeek.toString(), dayName, "%$shortDay%"))
            val idIdx = cursor.getColumnIndex("id")
            val subNameIdx = cursor.getColumnIndex("subject_name")
            val teacherIdx = cursor.getColumnIndex("teacher_name").takeIf { it != -1 } ?: cursor.getColumnIndex("teacher")
            val roomIdx = cursor.getColumnIndex("room")
            val startIdx = cursor.getColumnIndex("start_time")
            val endIdx = cursor.getColumnIndex("end_time")
            val dayNameIdx = cursor.getColumnIndex("day_name")
            val dayOfWeekIdx = cursor.getColumnIndex("day_of_week")
            val typeColIndex = cursor.getColumnIndex("class_type").takeIf { it != -1 }
                ?: cursor.getColumnIndex("type").takeIf { it != -1 }
                ?: cursor.getColumnIndex("session_type").takeIf { it != -1 }

            while (cursor.moveToNext()) {
                val tName = if (teacherIdx != -1) cursor.getString(teacherIdx) else ""
                val resolvedClassType = if (typeColIndex != null) {
                    cursor.getString(typeColIndex)?.trim()?.uppercase() ?: "LECTURE"
                } else {
                    "LECTURE"
                }
                list.add(
                    ClassEntity(
                        id = if (idIdx != -1) cursor.getLong(idIdx) else 0L,
                        profileId = profileId,
                        subjectName = if (subNameIdx != -1) cursor.getString(subNameIdx) else "",
                        teacher = tName,
                        teacherName = tName,
                        room = if (roomIdx != -1) cursor.getString(roomIdx) else "",
                        startTime = if (startIdx != -1) cursor.getString(startIdx) else "",
                        endTime = if (endIdx != -1) cursor.getString(endIdx) else "",
                        dayName = if (dayNameIdx != -1) cursor.getString(dayNameIdx) else dayName,
                        dayOfWeek = if (dayOfWeekIdx != -1) cursor.getInt(dayOfWeekIdx) else calDayOfWeek,
                        classType = resolvedClassType,
                        type = resolvedClassType
                    )
                )
            }
        } catch (e: Exception) {
            Log.e("DUO_DB", "Error querying classes for day $calDayOfWeek ($dayName)", e)
        } finally {
            cursor?.close()
        }
        return list.sortedBy { parseTimeToMinutesInternal(it.startTime) }
    }

    fun getClassesByStrictDay(targetDayName: String): List<ClassEntity> =
        getClassesByStrictDay(getActiveProfileId(), targetDayName)

    fun getClassesByStrictDay(profileId: Long, targetDayName: String): List<ClassEntity> {
        syncDayMappingDirectly()
        val list = mutableListOf<ClassEntity>()
        val db = this.readableDatabase
        val query = """
            SELECT * FROM classes 
            WHERE profile_id = ? 
              AND LOWER(TRIM(day_name)) = LOWER(TRIM(?))
            ORDER BY start_time ASC
        """.trimIndent()

        var cursor: Cursor? = null
        try {
            cursor = db.rawQuery(query, arrayOf(profileId.toString(), targetDayName))
            val idIdx = cursor.getColumnIndex("id")
            val subNameIdx = cursor.getColumnIndex("subject_name")
            val teacherIdx = cursor.getColumnIndex("teacher_name").takeIf { it != -1 } ?: cursor.getColumnIndex("teacher")
            val roomIdx = cursor.getColumnIndex("room")
            val startIdx = cursor.getColumnIndex("start_time")
            val endIdx = cursor.getColumnIndex("end_time")
            val dayNameIdx = cursor.getColumnIndex("day_name")
            val dayOfWeekIdx = cursor.getColumnIndex("day_of_week")
            val typeColIndex = cursor.getColumnIndex("class_type").takeIf { it != -1 }
                ?: cursor.getColumnIndex("type").takeIf { it != -1 }
                ?: cursor.getColumnIndex("session_type").takeIf { it != -1 }

            while (cursor.moveToNext()) {
                val tName = if (teacherIdx != -1) cursor.getString(teacherIdx) else ""
                val resolvedClassType = if (typeColIndex != null) {
                    cursor.getString(typeColIndex)?.trim()?.uppercase() ?: "LECTURE"
                } else {
                    "LECTURE"
                }
                list.add(
                    ClassEntity(
                        id = if (idIdx != -1) cursor.getLong(idIdx) else 0L,
                        profileId = profileId,
                        subjectName = if (subNameIdx != -1) cursor.getString(subNameIdx) else "",
                        teacher = tName,
                        teacherName = tName,
                        room = if (roomIdx != -1) cursor.getString(roomIdx) else "",
                        startTime = if (startIdx != -1) cursor.getString(startIdx) else "",
                        endTime = if (endIdx != -1) cursor.getString(endIdx) else "",
                        dayName = if (dayNameIdx != -1) cursor.getString(dayNameIdx) else targetDayName,
                        dayOfWeek = if (dayOfWeekIdx != -1) cursor.getInt(dayOfWeekIdx) else 1,
                        classType = resolvedClassType,
                        type = resolvedClassType
                    )
                )
            }
        } catch (e: Exception) {
            Log.e("DUO_DB", "Error querying classes for $targetDayName", e)
        } finally {
            cursor?.close()
        }
        return list.sortedBy { parseTimeToMinutesInternal(it.startTime) }
    }

    fun parseTimeToMinutesInternal(timeStr: String): Int {
        return try {
            val regex = Regex("""(\d{1,2})[:.](\d{2})\s*([AaPp][Mm])?""")
            val match = regex.find(timeStr.trim()) ?: return 0
            var hour = match.groupValues[1].toIntOrNull() ?: 0
            val minute = match.groupValues[2].toIntOrNull() ?: 0
            val ampm = match.groupValues[3].uppercase(java.util.Locale.US)
            if (ampm == "PM" && hour < 12) hour += 12
            if (ampm == "AM" && hour == 12) hour = 0
            hour * 60 + minute
        } catch (_: Exception) { 0 }
    }

    fun getClassesForIsoDay(isoDayOfWeek: Int): List<ClassEntity> =
        getClassesForIsoDay(getActiveProfileId(), isoDayOfWeek)

    fun getClassesForIsoDay(profileId: Long, isoDayOfWeek: Int): List<ClassEntity> {
        syncDayMappingDirectly()
        val list = mutableListOf<ClassEntity>()
        val db = this.readableDatabase

        // Direct ISO matching: Monday=1, Tuesday=2, Wednesday=3, Thursday=4, Friday=5, Saturday=6, Sunday=7
        val query = """
            SELECT * FROM classes 
            WHERE profile_id = ? 
              AND day_of_week = ?
            ORDER BY start_time ASC
        """.trimIndent()

        var cursor: Cursor? = null
        try {
            cursor = db.rawQuery(query, arrayOf(profileId.toString(), isoDayOfWeek.toString()))
            val idIdx = cursor.getColumnIndex("id")
            val subNameIdx = cursor.getColumnIndex("subject_name")
            val teacherIdx = cursor.getColumnIndex("teacher_name").takeIf { it != -1 } ?: cursor.getColumnIndex("teacher")
            val roomIdx = cursor.getColumnIndex("room")
            val startIdx = cursor.getColumnIndex("start_time")
            val endIdx = cursor.getColumnIndex("end_time")
            val dayOfWeekIdx = cursor.getColumnIndex("day_of_week")

            val typeColIndex = cursor.getColumnIndex("class_type").takeIf { it != -1 }
                ?: cursor.getColumnIndex("type").takeIf { it != -1 }
                ?: cursor.getColumnIndex("session_type").takeIf { it != -1 }

            while (cursor.moveToNext()) {
                val tName = if (teacherIdx != -1) cursor.getString(teacherIdx) else ""
                val resolvedClassType = if (typeColIndex != null) {
                    cursor.getString(typeColIndex)?.trim()?.uppercase() ?: "LECTURE"
                } else {
                    "LECTURE"
                }
                list.add(
                    ClassEntity(
                        id = if (idIdx != -1) cursor.getLong(idIdx) else 0L,
                        profileId = profileId,
                        subjectName = if (subNameIdx != -1) cursor.getString(subNameIdx) else "",
                        teacher = tName,
                        teacherName = tName,
                        room = if (roomIdx != -1) cursor.getString(roomIdx) else "",
                        startTime = if (startIdx != -1) cursor.getString(startIdx) else "",
                        endTime = if (endIdx != -1) cursor.getString(endIdx) else "",
                        dayOfWeek = if (dayOfWeekIdx != -1) cursor.getInt(dayOfWeekIdx) else isoDayOfWeek,
                        classType = resolvedClassType,
                        type = resolvedClassType
                    )
                )
            }
        } catch (e: Exception) {
            Log.e("DUO_DB", "Error reading classes for ISO day: $isoDayOfWeek", e)
        } finally {
            cursor?.close()
        }
        return list.sortedBy { parseTimeToMinutesInternal(it.startTime) }
    }

    fun getClassesForIsoDay(profileId: Long, isoDayOfWeek: Int, dayName: String): List<ClassEntity> =
        getClassesForIsoDay(profileId, isoDayOfWeek)

    fun getCourseById(id: Long): StudentSubject? = getStudentSubjectById(id)

    fun getAssessments(profileId: Long = getActiveProfileId()): List<database.entities.AssessmentEntity> {
        ensureAssessmentsTable()
        val list = mutableListOf<database.entities.AssessmentEntity>()
        try {
            val db = readableDatabase
            val cursor = db.rawQuery(
                "SELECT * FROM assessments WHERE profile_id = ? ORDER BY id DESC",
                arrayOf(profileId.toString())
            )
            cursor.use {
                val idCol = it.getColumnIndex("id")
                val pIdCol = it.getColumnIndex("profile_id")
                val cIdCol = it.getColumnIndex("course_id")
                val titleCol = it.getColumnIndex("title")
                val typeCol = it.getColumnIndex("type")
                val descCol = it.getColumnIndex("description")
                val dueCol = it.getColumnIndex("due_date")
                val timeCol = it.getColumnIndex("due_time")
                val roomCol = it.getColumnIndex("room")
                val instCol = it.getColumnIndex("instructor")
                val statusCol = it.getColumnIndex("status")

                while (it.moveToNext()) {
                    val courseId = if (cIdCol >= 0) it.getLong(cIdCol) else 0L
                    var instructorName = if (instCol != -1) it.getString(instCol) ?: "" else ""
                    if (instructorName.isBlank() && courseId > 0) {
                        instructorName = getCourseById(courseId)?.instructorName ?: ""
                    }
                    val course = if (courseId > 0) getCourseById(courseId) else null
                    list.add(
                        database.entities.AssessmentEntity(
                            id = if (idCol >= 0) it.getLong(idCol) else 0L,
                            profileId = if (pIdCol >= 0) it.getLong(pIdCol) else profileId,
                            subjectId = courseId,
                            subjectName = course?.name ?: "",
                            courseCode = course?.code ?: "",
                            title = if (titleCol >= 0) it.getString(titleCol) ?: "" else "",
                            type = if (typeCol >= 0) it.getString(typeCol) ?: "Semester Final Exam" else "Semester Final Exam",
                            syllabus = if (descCol >= 0) it.getString(descCol) ?: "" else "",
                            date = if (dueCol >= 0) it.getString(dueCol) ?: "" else "",
                            time = if (timeCol >= 0) it.getString(timeCol) ?: "" else "",
                            room = if (roomCol >= 0) it.getString(roomCol) ?: "" else "",
                            teacher = instructorName,
                            instructor = instructorName,
                            status = if (statusCol >= 0) it.getString(statusCol) ?: "PENDING" else "PENDING"
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB", "Error in getAssessments", e)
        }

        try {
            val exams = assessmentDao.getAssessmentsByProfile(profileId)
            for (exam in exams) {
                if (list.none { it.id == exam.id && it.title == exam.title }) {
                    val inst = if (exam.instructor.isNotBlank()) exam.instructor else (getCourseById(exam.subjectId)?.instructorName ?: "")
                    list.add(exam.copy(instructor = inst, teacher = inst))
                }
            }
        } catch (_: Exception) {}

        return list
    }

    fun getPendingExamsForDate(dateStr: String, profileId: Long = getActiveProfileId()): List<database.entities.AssessmentEntity> {
        val cleanDate = dateStr.trim()
        if (cleanDate.isBlank()) return emptyList()

        val result = mutableListOf<database.entities.AssessmentEntity>()
        val seenKeys = mutableSetOf<String>()
        val completedStatuses = setOf("COMPLETED", "DONE", "FINISHED")
        val nonExamKeywords = listOf("HOMEWORK", "ASSIGNMENT", "TASK", "NOTE", "ROUTINE")
        val coursesById = getAllStudentSubjects(profileId).associateBy { it.id }

        fun isValidExamRow(typeRaw: String, statusRaw: String): Boolean {
            val statusUpper = statusRaw.trim().uppercase(Locale.US)
            if (statusUpper in completedStatuses) return false
            val typeUpper = typeRaw.trim().uppercase(Locale.US)
            val isExplicitExam = typeUpper.contains("EXAM") ||
                typeUpper.contains("TEST") ||
                typeUpper.contains("FINAL") ||
                typeUpper.contains("MIDTERM") ||
                typeUpper.contains("QUIZ") ||
                typeUpper.contains("VIVA") ||
                typeUpper.contains("LAB")
            val isNonExam = nonExamKeywords.any { typeUpper.contains(it) } && !isExplicitExam
            return !isNonExam
        }

        // 1. Primary assessments table
        try {
            ensureAssessmentsTable()
            val db = readableDatabase
            val cursor = db.rawQuery(
                "SELECT * FROM assessments WHERE profile_id = ? AND due_date = ? ORDER BY id DESC",
                arrayOf(profileId.toString(), cleanDate)
            )
            cursor.use {
                val idCol = it.getColumnIndex("id")
                val courseIdCol = it.getColumnIndex("course_id")
                val titleCol = it.getColumnIndex("title")
                val typeCol = it.getColumnIndex("type")
                val descCol = it.getColumnIndex("description")
                val dueTimeCol = it.getColumnIndex("due_time")
                val roomCol = it.getColumnIndex("room")
                val instCol = it.getColumnIndex("instructor")
                val statusCol = it.getColumnIndex("status")

                while (it.moveToNext()) {
                    val typeStr = if (typeCol >= 0) it.getString(typeCol) ?: "Exam" else "Exam"
                    val statusStr = if (statusCol >= 0) it.getString(statusCol) ?: "PENDING" else "PENDING"
                    if (!isValidExamRow(typeStr, statusStr)) continue

                    val courseId = if (courseIdCol >= 0) it.getLong(courseIdCol) else 0L
                    val course = if (courseId > 0L) coursesById[courseId] ?: getCourseById(courseId) else null
                    val titleStr = if (titleCol >= 0) it.getString(titleCol) ?: "" else ""
                    val instructorStr = (if (instCol >= 0) it.getString(instCol) else null)
                        ?.takeIf { s -> s.isNotBlank() }
                        ?: (course?.instructorName ?: "")

                    val entity = database.entities.AssessmentEntity(
                        id = if (idCol >= 0) it.getLong(idCol) else 0L,
                        profileId = profileId,
                        subjectId = courseId,
                        subjectName = course?.name ?: "",
                        courseCode = course?.code ?: "",
                        title = titleStr,
                        type = typeStr,
                        syllabus = if (descCol >= 0) it.getString(descCol) ?: "" else "",
                        date = cleanDate,
                        time = if (dueTimeCol >= 0) it.getString(dueTimeCol) ?: "" else "",
                        room = if (roomCol >= 0) it.getString(roomCol) ?: "" else "",
                        teacher = instructorStr,
                        instructor = instructorStr,
                        status = statusStr
                    )
                    val dedupKey = "${entity.subjectId}|${entity.title.trim().lowercase(Locale.US)}|${entity.type.trim().lowercase(Locale.US)}"
                    if (seenKeys.add(dedupKey)) {
                        result.add(entity)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading pending assessments for $cleanDate", e)
        }

        // 2. subject_work_items table (item_type = 'EXAM')
        try {
            val db = readableDatabase
            val cursor = db.rawQuery(
                "SELECT * FROM subject_work_items WHERE profile_id = ? AND item_type = 'EXAM' AND (end_date = ? OR start_date = ?) ORDER BY id DESC",
                arrayOf(profileId.toString(), cleanDate, cleanDate)
            )
            cursor.use {
                while (it.moveToNext()) {
                    val examType = it.safeGetString("exam_type", "examType")
                    val statusStr = it.safeGetString("status", default = "PENDING")
                    val resolvedType = if (examType.isNotBlank()) examType else "Semester Final Exam"
                    if (!isValidExamRow(resolvedType, statusStr)) continue

                    val subjectId = it.safeGetLong("subject_id", "subjectId")
                    val course = if (subjectId > 0L) coursesById[subjectId] ?: getCourseById(subjectId) else null
                    val workItem = SubjectWorkItem(
                        id = it.safeGetLong("id"),
                        profileId = profileId,
                        subjectId = subjectId,
                        itemType = "EXAM",
                        title = it.safeGetString("title"),
                        description = it.safeGetString("description"),
                        startDate = it.safeGetString("start_date", "startDate"),
                        endDate = it.safeGetString("end_date", "endDate"),
                        scoreOrMarks = it.safeGetString("score_or_marks", "scoreOrMarks"),
                        status = statusStr,
                        attachmentPath = it.safeGetString("attachment_path", "attachmentPath"),
                        examType = resolvedType
                    )
                    val entity = database.entities.AssessmentEntity.fromSubjectWorkItem(
                        workItem,
                        subjectName = course?.name ?: "",
                        courseCode = course?.code ?: "",
                        teacher = course?.instructorName ?: ""
                    ).copy(date = cleanDate)

                    val dedupKey = "${entity.subjectId}|${entity.title.trim().lowercase(Locale.US)}|${entity.type.trim().lowercase(Locale.US)}"
                    if (seenKeys.add(dedupKey)) {
                        result.add(entity)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading pending exam work items for $cleanDate", e)
        }

        return result
    }

    fun purgeDummyTestData(profileId: Long = getActiveProfileId()) {
        try {
            val db = writableDatabase
            // Delete garbage test items created during previous testing
            db.delete("assessments", "profile_id = ? AND LOWER(TRIM(title)) IN ('fg', 'gg', 'test', 'hh', 'asdf')", arrayOf(profileId.toString()))
            db.delete("assessments", "LOWER(TRIM(title)) IN ('fg', 'gg', 'test', 'hh', 'asdf')", null)
            try {
                db.delete("subject_work_items", "LOWER(TRIM(title)) IN ('fg', 'gg', 'test', 'hh', 'asdf')", null)
            } catch (_: Exception) {}
        } catch (_: Exception) {}
    }

    fun getUpcomingExamsForWidget(profileId: Long = getActiveProfileId()): List<com.duorhythm.app.data.local.entity.AssessmentEntity> {
        purgeDummyTestData(profileId)

        val allAssessments = getAssessments(profileId)
        val todayStr = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())

        // 1. STRICT FILTER: Discard Homework, Assignments, Practicals, and Tasks. Keep ONLY exams!
        val nonExamKeywords = listOf("HOMEWORK", "ASSIGNMENT", "PRACTICAL", "TASK", "NOTE", "ROUTINE")
        val validExams = allAssessments.filter { assessment ->
            val statusUpper = assessment.status.uppercase()
            val typeUpper = assessment.type.uppercase()
            val titleUpper = assessment.title.uppercase()

            val isCompleted = statusUpper in listOf("COMPLETED", "DONE", "FINISHED")
            val isNonExam = nonExamKeywords.any { typeUpper.contains(it) } && 
                            !typeUpper.contains("EXAM") && 
                            !typeUpper.contains("TEST") && 
                            !typeUpper.contains("FINAL")

            !isCompleted && !isNonExam
        }.map { it.toLocalEntity() }

        // 2. SMART SORTING: Today's exams FIRST -> Future exams SECOND -> Overdue LAST
        val todayExams = mutableListOf<com.duorhythm.app.data.local.entity.AssessmentEntity>()
        val futureExams = mutableListOf<com.duorhythm.app.data.local.entity.AssessmentEntity>()
        val overdueExams = mutableListOf<com.duorhythm.app.data.local.entity.AssessmentEntity>()

        for (exam in validExams) {
            when {
                exam.dueDate == todayStr -> todayExams.add(exam)
                exam.dueDate > todayStr -> futureExams.add(exam)
                else -> overdueExams.add(exam)
            }
        }

        todayExams.sortBy { it.dueTime }
        futureExams.sortWith(compareBy({ it.dueDate }, { it.dueTime }))
        overdueExams.sortWith(compareByDescending<com.duorhythm.app.data.local.entity.AssessmentEntity> { it.dueDate }.thenBy { it.dueTime })

        // Return the prioritized stream: Today -> Future -> Overdue
        val prioritized = mutableListOf<com.duorhythm.app.data.local.entity.AssessmentEntity>()
        prioritized.addAll(todayExams)
        prioritized.addAll(futureExams)
        prioritized.addAll(overdueExams)

        return prioritized.take(5)
    }

    fun getAssessmentsForCourse(courseId: Long, profileId: Long = getActiveProfileId()): List<database.entities.AssessmentEntity> {
        ensureAssessmentsTable()
        val list = mutableListOf<database.entities.AssessmentEntity>()
        try {
            val db = readableDatabase
            val cursor = db.rawQuery(
                "SELECT * FROM assessments WHERE course_id = ? AND profile_id = ? ORDER BY id DESC",
                arrayOf(courseId.toString(), profileId.toString())
            )
            cursor.use {
                val idCol = it.getColumnIndex("id")
                val pIdCol = it.getColumnIndex("profile_id")
                val cIdCol = it.getColumnIndex("course_id")
                val titleCol = it.getColumnIndex("title")
                val typeCol = it.getColumnIndex("type")
                val descCol = it.getColumnIndex("description")
                val startCol = it.getColumnIndex("start_date")
                val dueCol = it.getColumnIndex("due_date")
                val timeCol = it.getColumnIndex("due_time")
                val roomCol = it.getColumnIndex("room")
                val instCol = it.getColumnIndex("instructor")
                val marksCol = it.getColumnIndex("marks")
                val statusCol = it.getColumnIndex("status")

                while (it.moveToNext()) {
                    var instructorName = if (instCol != -1) it.getString(instCol) ?: "" else ""
                    if (instructorName.isBlank() && courseId > 0) {
                        instructorName = getCourseById(courseId)?.instructorName ?: ""
                    }
                    val course = getCourseById(courseId)
                    list.add(
                        database.entities.AssessmentEntity(
                            id = if (idCol >= 0) it.getLong(idCol) else 0L,
                            profileId = if (pIdCol >= 0) it.getLong(pIdCol) else profileId,
                            subjectId = if (cIdCol >= 0) it.getLong(cIdCol) else courseId,
                            subjectName = course?.name ?: "",
                            courseCode = course?.code ?: "",
                            title = if (titleCol >= 0) it.getString(titleCol) ?: "" else "",
                            type = if (typeCol >= 0) it.getString(typeCol) ?: "General" else "General",
                            syllabus = if (descCol >= 0) it.getString(descCol) ?: "" else "",
                            date = if (dueCol >= 0) it.getString(dueCol) ?: "" else "",
                            time = if (timeCol >= 0) it.getString(timeCol) ?: "" else "",
                            room = if (roomCol >= 0 && it.getString(roomCol)?.isNotBlank() == true) it.getString(roomCol) ?: "" else (if (marksCol >= 0) it.getString(marksCol) ?: "" else ""),
                            teacher = instructorName,
                            instructor = instructorName,
                            status = if (statusCol >= 0) it.getString(statusCol) ?: "PENDING" else "PENDING"
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB", "Error getAssessmentsForCourse", e)
        }

        try {
            val workItems = getItemsForSubject(courseId, null, profileId)
            for (w in workItems) {
                val t = if (w.examType.isNotBlank()) w.examType else w.itemType
                if (t.isNotBlank() && list.none { it.id == w.id && it.title == w.title }) {
                    list.add(
                        database.entities.AssessmentEntity(
                            id = w.id,
                            profileId = w.profileId,
                            subjectId = w.subjectId,
                            title = w.title,
                            type = t,
                            syllabus = w.description,
                            date = w.endDate.ifBlank { w.startDate },
                            status = w.status
                        )
                    )
                }
            }
        } catch (_: Exception) {}

        return list
    }

    fun getAssessmentCategories(profileId: Long = getActiveProfileId()): List<String> {
        ensureAssessmentCategoriesTable()
        val list = mutableListOf<String>()
        val db = this.readableDatabase
        val query = "SELECT category_name FROM assessment_categories WHERE profile_id = ? ORDER BY id ASC"
        var cursor: android.database.Cursor? = null
        try {
            cursor = db.rawQuery(query, arrayOf(profileId.toString()))
            val colIdx = cursor.getColumnIndex("category_name")
            while (cursor.moveToNext()) {
                if (colIdx != -1) {
                    val value = cursor.getString(colIdx)
                    if (!value.isNullOrBlank()) {
                        list.add(value)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB", "Error fetching assessment categories", e)
        } finally {
            cursor?.close()
        }
        return list.distinct()
    }

    fun addAssessmentCategory(profileId: Long = getActiveProfileId(), name: String): Boolean {
        ensureAssessmentCategoriesTable()
        val trimmed = name.trim()
        if (trimmed.isBlank()) return false
        val db = this.writableDatabase
        return try {
            val cv = ContentValues().apply {
                put("profile_id", profileId)
                put("category_name", trimmed)
                put("name", trimmed)
            }
            db.insertWithOnConflict("assessment_categories", null, cv, SQLiteDatabase.CONFLICT_IGNORE) > 0
        } catch (e: Exception) {
            Log.e("DUO_DB", "Error adding category", e)
            false
        }
    }

    fun updateAssessmentCategory(profileId: Long = getActiveProfileId(), oldName: String, newName: String): Boolean {
        ensureAssessmentCategoriesTable()
        ensureAssessmentsTable()
        val trimmed = newName.trim()
        if (trimmed.isBlank()) return false
        val db = this.writableDatabase
        return try {
            db.beginTransaction()
            // 1. Update Category table
            val cv = ContentValues().apply {
                put("category_name", trimmed)
                put("name", trimmed)
            }
            db.update("assessment_categories", cv, "profile_id = ? AND (category_name = ? OR name = ?)", arrayOf(profileId.toString(), oldName.trim(), oldName.trim()))

            // 2. Cascade rename to existing assessments
            val cvAssess = ContentValues().apply { put("type", trimmed) }
            try {
                db.update("assessments", cvAssess, "profile_id = ? AND type = ?", arrayOf(profileId.toString(), oldName.trim()))
            } catch (_: Exception) {}

            try {
                val cvWork = ContentValues().apply { put("exam_type", trimmed) }
                db.update("subject_work_items", cvWork, "profile_id = ? AND exam_type = ?", arrayOf(profileId.toString(), oldName.trim()))
            } catch (_: Exception) {}

            db.setTransactionSuccessful()
            true
        } catch (e: Exception) {
            Log.e("DUO_DB", "Error updating category", e)
            false
        } finally {
            if (db.inTransaction()) {
                db.endTransaction()
            }
        }
    }

    fun deleteAssessmentCategory(profileId: Long = getActiveProfileId(), name: String): Boolean {
        ensureAssessmentCategoriesTable()
        val db = this.writableDatabase
        return try {
            db.delete("assessment_categories", "profile_id = ? AND (category_name = ? OR name = ?)", arrayOf(profileId.toString(), name.trim(), name.trim())) > 0
        } catch (e: Exception) {
            Log.e("DUO_DB", "Error deleting category", e)
            false
        }
    }

    fun getCustomAssessmentCategories(profileId: Long = getActiveProfileId()): List<String> {
        return getAssessmentCategories(profileId)
    }

    fun addCustomAssessmentCategory(name: String): Boolean {
        return addAssessmentCategory(getActiveProfileId(), name)
    }

    fun deleteCustomAssessmentCategory(name: String): Boolean {
        return deleteAssessmentCategory(getActiveProfileId(), name)
    }

    fun ensureAssessmentsTable() {
        val db = writableDatabase
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS assessments (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER DEFAULT 1,
                course_id INTEGER NOT NULL DEFAULT 0,
                title TEXT NOT NULL DEFAULT '',
                type TEXT NOT NULL DEFAULT '',
                description TEXT DEFAULT '',
                start_date TEXT DEFAULT '',
                due_date TEXT DEFAULT '',
                due_time TEXT DEFAULT '',
                room TEXT DEFAULT '',
                instructor TEXT DEFAULT '',
                syllabus TEXT DEFAULT '',
                marks TEXT DEFAULT '',
                status TEXT DEFAULT 'PENDING',
                created_at INTEGER DEFAULT 0
            )"""
        )
        try {
            db.execSQL("ALTER TABLE assessments ADD COLUMN instructor TEXT DEFAULT ''")
        } catch (_: Exception) {}
        try {
            db.execSQL("ALTER TABLE assessments ADD COLUMN due_time TEXT DEFAULT ''")
        } catch (_: Exception) {}
        try {
            db.execSQL("ALTER TABLE assessments ADD COLUMN room TEXT DEFAULT ''")
        } catch (_: Exception) {}
        try {
            db.execSQL("ALTER TABLE assessments ADD COLUMN syllabus TEXT DEFAULT ''")
        } catch (_: Exception) {}
        try {
            db.execSQL("ALTER TABLE assessments ADD COLUMN created_at INTEGER DEFAULT 0")
        } catch (_: Exception) {}
    }

    fun insertAssessment(entity: com.duorhythm.app.data.local.entity.AssessmentEntity): Long {
        ensureAssessmentsTable()
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("profile_id", entity.profileId)
            put("course_id", entity.courseId)
            put("title", entity.title)
            put("type", entity.type)
            put("due_date", entity.dueDate)
            put("due_time", entity.dueTime)
            put("room", entity.room)
            put("instructor", entity.instructor)
            put("syllabus", entity.syllabus)
            put("status", entity.status)
            put("created_at", System.currentTimeMillis())
        }
        val id = db.insert("assessments", null, cv)
        try {
            val itemType = if (entity.type.contains("Exam", ignoreCase = true) ||
                entity.type.contains("Test", ignoreCase = true) ||
                entity.type.contains("Quiz", ignoreCase = true)) "EXAM" else "HOMEWORK"
            val workItem = com.duorhythm.app.data.model.SubjectWorkItem(
                id = if (id > 0) id else 0L,
                profileId = entity.profileId,
                subjectId = entity.courseId,
                itemType = itemType,
                title = entity.title,
                description = entity.syllabus,
                startDate = entity.dueDate,
                endDate = entity.dueDate,
                scoreOrMarks = entity.dueTime,
                attachmentPath = entity.room,
                status = entity.status,
                examType = entity.type
            )
            insertSubjectWorkItem(workItem)
        } catch (_: Exception) {}
        return id
    }

    fun updateAssessment(entity: com.duorhythm.app.data.local.entity.AssessmentEntity): Int {
        ensureAssessmentsTable()
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("course_id", entity.courseId)
            put("title", entity.title)
            put("type", entity.type)
            put("due_date", entity.dueDate)
            put("due_time", entity.dueTime)
            put("room", entity.room)
            put("instructor", entity.instructor)
            put("syllabus", entity.syllabus)
            put("status", entity.status)
        }
        val count = db.update("assessments", cv, "id = ?", arrayOf(entity.id.toString()))
        try {
            val itemType = if (entity.type.contains("Exam", ignoreCase = true) ||
                entity.type.contains("Test", ignoreCase = true) ||
                entity.type.contains("Quiz", ignoreCase = true)) "EXAM" else "HOMEWORK"
            val workItem = com.duorhythm.app.data.model.SubjectWorkItem(
                id = entity.id,
                profileId = entity.profileId,
                subjectId = entity.courseId,
                itemType = itemType,
                title = entity.title,
                description = entity.syllabus,
                startDate = entity.dueDate,
                endDate = entity.dueDate,
                scoreOrMarks = entity.dueTime,
                attachmentPath = entity.room,
                status = entity.status,
                examType = entity.type
            )
            updateSubjectWorkItem(workItem)
        } catch (_: Exception) {}
        return count
    }

    fun insertAssessment(entity: database.entities.AssessmentEntity): Long {
        return insertAssessment(
            com.duorhythm.app.data.local.entity.AssessmentEntity(
                id = entity.id,
                profileId = entity.profileId,
                courseId = entity.subjectId,
                title = entity.title,
                type = entity.type,
                dueDate = entity.date,
                dueTime = entity.time,
                room = entity.room,
                instructor = entity.instructor,
                syllabus = entity.syllabus,
                status = entity.status
            )
        )
    }

    fun updateAssessment(entity: database.entities.AssessmentEntity): Int {
        return updateAssessment(
            com.duorhythm.app.data.local.entity.AssessmentEntity(
                id = entity.id,
                profileId = entity.profileId,
                courseId = entity.subjectId,
                title = entity.title,
                type = entity.type,
                dueDate = entity.date,
                dueTime = entity.time,
                room = entity.room,
                instructor = entity.instructor,
                syllabus = entity.syllabus,
                status = entity.status
            )
        )
    }

    fun insertAssessment(
        profileId: Long = getActiveProfileId(),
        courseId: Long,
        title: String,
        type: String,
        description: String = "",
        startDate: String = "",
        dueDate: String = "",
        marks: String = "",
        status: String = "PENDING"
    ): Long {
        ensureAssessmentsTable()
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("profile_id", profileId)
            put("course_id", courseId)
            put("title", title)
            put("type", type)
            put("description", description)
            put("start_date", startDate)
            put("due_date", dueDate)
            put("marks", marks)
            put("status", status)
        }
        val newId = try {
            db.insert("assessments", null, cv)
        } catch (e: Exception) {
            -1L
        }

        // Also sync to subject_work_items so existing screens & schedules display it
        try {
            val itemType = if (type.contains("Exam", ignoreCase = true) ||
                type.contains("Test", ignoreCase = true) ||
                type.contains("Quiz", ignoreCase = true)) "EXAM" else "HOMEWORK"
            val workItem = com.duorhythm.app.data.model.SubjectWorkItem(
                profileId = profileId,
                subjectId = courseId,
                itemType = itemType,
                title = title,
                description = description,
                startDate = startDate,
                endDate = dueDate.ifBlank { startDate },
                scoreOrMarks = marks,
                status = status,
                examType = type
            )
            insertSubjectWorkItem(workItem)
        } catch (_: Exception) {}

        return newId
    }

    fun insertClassSchedule(item: ClassScheduleItem): Long {
        val db = writableDatabase
        val pId = if (item.profileId > 0) item.profileId else getActiveProfileId()
        val cv = ContentValues().apply {
            put("profile_id", pId)
            put("subject_name", item.subjectName)
            put("room", item.room)
            put("teacher", item.teacher)
            put("day_of_week", item.dayOfWeek)
            put("start_time", item.startTime)
            put("end_time", item.endTime)
            put("color_hex", item.colorHex)
            put("class_type", item.classType)
            put("building_or_link", item.buildingOrLink)
        }
        // Auto add to attendance if not already present
        ensureSubjectAttendance(item.subjectName)
        val res = db.insertWithOnConflict("classes", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        timetableUpdateFlow.tryEmit(Unit)
        try {
            com.duorhythm.app.widget.WidgetSyncHelper.refreshAllWidgets(appContext)
        } catch (_: Exception) {}
        return res
    }

    fun updateClassSchedule(item: ClassScheduleItem): Int {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("subject_name", item.subjectName)
            put("room", item.room)
            put("teacher", item.teacher)
            put("day_of_week", item.dayOfWeek)
            put("start_time", item.startTime)
            put("end_time", item.endTime)
            put("color_hex", item.colorHex)
            put("class_type", item.classType)
            put("building_or_link", item.buildingOrLink)
        }
        val res = db.update("classes", cv, "id = ?", arrayOf(item.id.toString()))
        timetableUpdateFlow.tryEmit(Unit)
        try {
            com.duorhythm.app.widget.WidgetSyncHelper.refreshAllWidgets(appContext)
        } catch (_: Exception) {}
        return res
    }

    fun deleteClassSchedule(id: Long): Int {
        try {
            com.duorhythm.app.scheduler.AlarmSyncManager.cancelClassAlarms(appContext, id)
            com.duorhythm.app.service.ReminderManager.cancelClassReminder(appContext, id)
        } catch (_: Exception) {}
        val db = writableDatabase
        val res = db.delete("classes", "id = ?", arrayOf(id.toString()))
        timetableUpdateFlow.tryEmit(Unit)
        try {
            com.duorhythm.app.widget.WidgetSyncHelper.refreshAllWidgets(appContext)
        } catch (_: Exception) {}
        return res
    }

    fun doesClassExistForActiveProfile(classId: Long, profileId: Long = getActiveProfileId()): Boolean {
        if (classId <= 0L) return false
        return try {
            val cursor = readableDatabase.rawQuery(
                "SELECT 1 FROM classes WHERE id = ? AND profile_id = ? LIMIT 1",
                arrayOf(classId.toString(), profileId.toString())
            )
            cursor.use { it.moveToFirst() }
        } catch (_: Exception) {
            false
        }
    }

    fun doesAssessmentExistForActiveProfile(assessmentId: Long, profileId: Long = getActiveProfileId()): Boolean {
        if (assessmentId <= 0L) return false
        return try {
            val cursor = readableDatabase.rawQuery(
                """SELECT 1 FROM subject_work_items w
                   LEFT JOIN student_subjects s ON w.subject_id = s.id
                   WHERE w.id = ?
                     AND w.profile_id = ?
                     AND w.status != 'DONE'
                     AND (w.subject_id <= 0 OR s.id IS NOT NULL)
                   LIMIT 1""",
                arrayOf(assessmentId.toString(), profileId.toString())
            )
            cursor.use { it.moveToFirst() }
        } catch (_: Exception) {
            false
        }
    }

    fun doesTaskExistForActiveProfile(taskId: Long, profileId: Long = getActiveProfileId()): Boolean {
        if (taskId <= 0L) return false
        return try {
            val cursor = readableDatabase.rawQuery(
                "SELECT 1 FROM tasks WHERE id = ? AND profile_id = ? AND is_completed = 0 LIMIT 1",
                arrayOf(taskId.toString(), profileId.toString())
            )
            cursor.use { it.moveToFirst() }
        } catch (_: Exception) {
            false
        }
    }

    fun doesSubscriptionExistForActiveProfile(subId: Long, profileId: Long = getActiveProfileId()): Boolean {
        if (subId <= 0L) return false
        return try {
            val cursor = readableDatabase.rawQuery(
                "SELECT 1 FROM subscriptions WHERE id = ? AND profile_id = ? AND is_active = 1 LIMIT 1",
                arrayOf(subId.toString(), profileId.toString())
            )
            cursor.use { it.moveToFirst() }
        } catch (_: Exception) {
            false
        }
    }

    fun doesDueDebtExistForActiveProfile(debtId: Long, profileId: Long = getActiveProfileId()): Boolean {
        if (debtId <= 0L) return false
        return try {
            ensureDuesDebtsTable(readableDatabase)
            val cursor = readableDatabase.rawQuery(
                "SELECT 1 FROM dues_debts WHERE id = ? AND profile_id = ? AND UPPER(COALESCE(status, '')) NOT IN ('PAID', 'SETTLED') LIMIT 1",
                arrayOf(debtId.toString(), profileId.toString())
            )
            cursor.use { it.moveToFirst() }
        } catch (_: Exception) {
            false
        }
    }

    fun doesWorkOrderExist(orderId: Long): Boolean {
        if (orderId <= 0L) return false
        return try {
            val cursor = readableDatabase.rawQuery(
                "SELECT 1 FROM work_orders WHERE id = ? AND UPPER(COALESCE(status, '')) NOT IN ('COMPLETED', 'DELIVERED') LIMIT 1",
                arrayOf(orderId.toString())
            )
            cursor.use { it.moveToFirst() }
        } catch (_: Exception) {
            false
        }
    }

    fun insertClass(classEntity: ClassScheduleItem): Long = insertClassSchedule(classEntity)
    fun updateClass(classEntity: ClassScheduleItem): Int = updateClassSchedule(classEntity)
    fun deleteClass(id: Long): Int = deleteClassSchedule(id)

    fun getAllAttendance(profileId: Long = getActiveProfileId()): List<SubjectAttendanceItem> {
        val list = mutableListOf<SubjectAttendanceItem>()
        try {
            val db = readableDatabase
            val cursor = db.rawQuery(
                "SELECT * FROM attendance WHERE profile_id = ? ORDER BY subject_name ASC",
                arrayOf(profileId.toString())
            )
            cursor.use {
                while (it.moveToNext()) {
                    list.add(
                        SubjectAttendanceItem(
                            id = it.safeGetLong("id"),
                            subjectName = it.safeGetString("subject_name", "subjectName"),
                            attendedClasses = it.safeGetInt("attended_classes", "attendedClasses"),
                            totalClasses = it.safeGetInt("total_classes", "totalClasses")
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading attendance", e)
        }
        return list
    }

    fun recordAttendance(subjectName: String, isPresent: Boolean, profileId: Long = getActiveProfileId()) {
        val db = writableDatabase
        val pId = if (profileId > 0) profileId else getActiveProfileId()
        ensureSubjectAttendance(subjectName, pId)
        if (isPresent) {
            db.execSQL(
                "UPDATE attendance SET attended_classes = attended_classes + 1, total_classes = total_classes + 1 WHERE subject_name = ? AND profile_id = ?",
                arrayOf(subjectName, pId)
            )
        } else {
            db.execSQL(
                "UPDATE attendance SET total_classes = total_classes + 1 WHERE subject_name = ? AND profile_id = ?",
                arrayOf(subjectName, pId)
            )
        }
    }

    fun resetAttendance(subjectName: String, profileId: Long = getActiveProfileId()) {
        val db = writableDatabase
        val pId = if (profileId > 0) profileId else getActiveProfileId()
        val cv = ContentValues().apply {
            put("attended_classes", 0)
            put("total_classes", 0)
        }
        db.update("attendance", cv, "subject_name = ? AND profile_id = ?", arrayOf(subjectName, pId.toString()))
    }

    fun deleteAttendance(subjectName: String, profileId: Long = getActiveProfileId()): Int {
        val db = writableDatabase
        val pId = if (profileId > 0) profileId else getActiveProfileId()
        return db.delete("attendance", "subject_name = ? AND profile_id = ?", arrayOf(subjectName, pId.toString()))
    }

    private fun ensureSubjectAttendance(subjectName: String, profileId: Long = getActiveProfileId()) {
        val db = writableDatabase
        val pId = if (profileId > 0) profileId else getActiveProfileId()
        val c = db.rawQuery("SELECT id FROM attendance WHERE subject_name = ? AND profile_id = ?", arrayOf(subjectName, pId.toString()))
        val exists = c.use { it.moveToFirst() }
        if (!exists) {
            val cv = ContentValues().apply {
                put("profile_id", pId)
                put("subject_name", subjectName)
                put("attended_classes", 0)
                put("total_classes", 0)
            }
            db.insertWithOnConflict("attendance", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    // ==========================================
    // CALENDAR ATTENDANCE RECORDS (Room Entity / DAO backing)
    // ==========================================
    private val attendanceRecordFlowTrigger = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(replay = 0, extraBufferCapacity = 1)

    fun recordAttendance(record: database.entities.AttendanceRecord) {
        val db = writableDatabase
        val pId = if (record.profileId > 0) record.profileId else getActiveProfileId()
        val cv = ContentValues().apply {
            put("profile_id", pId)
            put("subjectName", record.subjectName)
            put("date", record.date)
            put("dayOfWeek", record.dayOfWeek)
            put("status", record.status)
        }
        db.insertWithOnConflict("attendance_records", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        attendanceRecordFlowTrigger.tryEmit(Unit)
    }

    fun deleteAttendanceRecord(subjectName: String, date: String, profileId: Long = getActiveProfileId()) {
        val db = writableDatabase
        db.delete("attendance_records", "subjectName = ? AND date = ? AND profile_id = ?", arrayOf(subjectName, date, profileId.toString()))
        attendanceRecordFlowTrigger.tryEmit(Unit)
    }

    fun getAttendanceRecordsByDate(date: String, profileId: Long = getActiveProfileId()): List<database.entities.AttendanceRecord> {
        val list = mutableListOf<database.entities.AttendanceRecord>()
        try {
            val db = readableDatabase
            val cursor = db.rawQuery("SELECT * FROM attendance_records WHERE date = ? AND profile_id = ?", arrayOf(date, profileId.toString()))
            cursor.use {
                while (it.moveToNext()) {
                    list.add(
                        database.entities.AttendanceRecord(
                            id = it.safeGetLong("id"),
                            profileId = it.safeGetLong("profile_id", "profileId", default = profileId),
                            subjectName = it.safeGetString("subjectName", "subject_name"),
                            date = it.safeGetString("date", default = date),
                            dayOfWeek = it.safeGetString("dayOfWeek", "day_of_week"),
                            status = it.safeGetString("status")
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading attendance records for date $date, profile $profileId", e)
        }
        return list
    }

    fun getAttendanceRecordsFlow(date: String, profileId: Long = getActiveProfileId()): kotlinx.coroutines.flow.Flow<List<database.entities.AttendanceRecord>> = kotlinx.coroutines.flow.flow {
        emit(getAttendanceRecordsByDate(date, profileId))
        attendanceRecordFlowTrigger.collect {
            emit(getAttendanceRecordsByDate(date, profileId))
        }
    }

    val attendanceDao: database.dao.AttendanceDao by lazy {
        object : database.dao.AttendanceDao {
            override fun getRecordsByDate(date: String, currentProfileId: Long): kotlinx.coroutines.flow.Flow<List<database.entities.AttendanceRecord>> {
                return getAttendanceRecordsFlow(date, currentProfileId)
            }

            override fun getRecordsByDate(date: String): kotlinx.coroutines.flow.Flow<List<database.entities.AttendanceRecord>> {
                return getAttendanceRecordsFlow(date, getActiveProfileId())
            }

            override suspend fun recordAttendance(record: database.entities.AttendanceRecord) {
                this@DatabaseHelper.recordAttendance(record)
            }

            override suspend fun deleteRecord(subjectName: String, date: String, currentProfileId: Long) {
                this@DatabaseHelper.deleteAttendanceRecord(subjectName, date, currentProfileId)
            }

            override suspend fun deleteRecord(subjectName: String, date: String) {
                this@DatabaseHelper.deleteAttendanceRecord(subjectName, date, getActiveProfileId())
            }

            override fun deleteByProfileId(profileId: Long) {
                writableDatabase.delete("attendance_records", "profile_id = ?", arrayOf(profileId.toString()))
            }

            override fun syncCourseDetailsToAttendance(
                profileId: Long,
                oldCourseName: String,
                newCourseName: String
            ): Int {
                return this@DatabaseHelper.syncCourseDetailsToAttendance(profileId, oldCourseName, newCourseName)
            }
        }
    }

    val timetableDao: database.dao.TimetableDao by lazy {
        object : database.dao.TimetableDao {
            override fun getClassesForDay(dayOfWeek: Int, currentProfileId: Long): List<ClassScheduleItem> {
                return this@DatabaseHelper.getScheduleForDay(dayOfWeek, currentProfileId)
            }

            override fun getClassesForDay(dayOfWeek: Int): List<ClassScheduleItem> {
                return this@DatabaseHelper.getScheduleForDay(dayOfWeek, getActiveProfileId())
            }

            override fun getClassesForDay(dayOfWeekName: String): List<ClassScheduleItem> {
                return getScheduleForDay(dayOfWeekName)
            }

            override fun getScheduleForDay(dayOfWeek: Int): List<ClassScheduleItem> {
                return this@DatabaseHelper.getScheduleForDay(dayOfWeek, getActiveProfileId())
            }

            override fun getScheduleForDay(dayOfWeekName: String): List<ClassScheduleItem> {
                val dbDay = when (dayOfWeekName.trim().lowercase()) {
                    "monday", "mon" -> 1
                    "tuesday", "tue" -> 2
                    "wednesday", "wed" -> 3
                    "thursday", "thu" -> 4
                    "friday", "fri" -> 5
                    "saturday", "sat" -> 6
                    "sunday", "sun" -> 7
                    else -> 1
                }
                return this@DatabaseHelper.getScheduleForDay(dbDay, getActiveProfileId())
            }

            override fun deleteByProfileId(profileId: Long) {
                writableDatabase.delete("classes", "profile_id = ?", arrayOf(profileId.toString()))
            }

            override fun syncCourseDetailsToClasses(
                profileId: Long,
                courseCode: String,
                courseName: String,
                teacherName: String,
                room: String
            ): Int {
                return this@DatabaseHelper.syncCourseDetailsToClasses(profileId, courseCode, courseName, teacherName, room)
            }

            override fun getNextImmediateClass(
                profileId: Long,
                dayOfWeek: Int,
                currentClassEndTime: String
            ): ClassScheduleItem? {
                return this@DatabaseHelper.getNextImmediateClass(profileId, dayOfWeek, currentClassEndTime)
            }
        }
    }

    fun getNextImmediateClass(
        profileId: Long,
        dayOfWeek: Int,
        currentClassEndTime: String
    ): ClassScheduleItem? {
        val targetDay = if (dayOfWeek in 1..7) dayOfWeek else 1
        val pId = if (profileId > 0) profileId else getActiveProfileId()
        val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val rawClasses = getScheduleForDay(targetDay, pId)
        val classes = try {
            com.duorhythm.app.automation.EffectiveScheduleResolver.resolveDay(
                context = appContext,
                profileId = pId,
                dateStr = todayStr,
                isoDayOfWeek = targetDay,
                todayStr = todayStr,
                rawClassesOverride = rawClasses
            ).activeClasses
        } catch (_: Exception) {
            rawClasses
        }
        val endMinutes = com.duorhythm.app.scheduler.ClassAlarmScheduler.parseMinutes(currentClassEndTime)
        if (endMinutes <= 0) return null

        return classes
            .filter { candidate ->
                val startMinutes = com.duorhythm.app.scheduler.ClassAlarmScheduler.parseMinutes(candidate.startTime)
                val diff = startMinutes - endMinutes
                diff in -5..5
            }
            .minByOrNull { candidate ->
                val startMinutes = com.duorhythm.app.scheduler.ClassAlarmScheduler.parseMinutes(candidate.startTime)
                kotlin.math.abs(startMinutes - endMinutes)
            }
    }

    fun syncCourseDetailsToClasses(
        profileId: Long,
        courseCode: String,
        courseName: String,
        teacherName: String,
        room: String
    ): Int {
        val db = writableDatabase
        val cv = ContentValues().apply {
            if (teacherName.isNotBlank()) put("teacher", teacherName)
            if (room.isNotBlank()) put("room", room)
            if (courseName.isNotBlank()) put("subject_name", courseName)
        }
        val pId = if (profileId > 0) profileId else getActiveProfileId()
        val hasCode = courseCode.isNotBlank()
        val where = if (hasCode) {
            "profile_id = ? AND (LOWER(subject_name) = LOWER(?) OR LOWER(subject_name) = LOWER(?))"
        } else {
            "profile_id = ? AND LOWER(subject_name) = LOWER(?)"
        }
        val args = if (hasCode) arrayOf(pId.toString(), courseName, courseCode) else arrayOf(pId.toString(), courseName)
        return try {
            db.update("classes", cv, where, args)
        } catch (_: Exception) {
            0
        }
    }

    fun syncCourseDetailsToAttendance(
        profileId: Long,
        oldCourseName: String,
        newCourseName: String
    ): Int {
        if (oldCourseName.isBlank() || oldCourseName.equals(newCourseName, ignoreCase = true)) return 0
        val db = writableDatabase
        val pId = if (profileId > 0) profileId else getActiveProfileId()
        var updated = 0
        try {
            val cv = ContentValues().apply { put("subjectName", newCourseName) }
            updated += db.update("attendance_records", cv, "profile_id = ? AND LOWER(subjectName) = LOWER(?)", arrayOf(pId.toString(), oldCourseName))
            val cvSummary = ContentValues().apply { put("subject_name", newCourseName) }
            db.update("attendance", cvSummary, "LOWER(subject_name) = LOWER(?)", arrayOf(oldCourseName))
        } catch (_: Exception) {}
        return updated
    }

    private val holidayFlowTrigger = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(replay = 0, extraBufferCapacity = 1)

    fun isHoliday(date: String, profileId: Long = getActiveProfileId()): Boolean {
        val db = readableDatabase
        val cursor = db.rawQuery("SELECT 1 FROM holiday_records WHERE date = ? AND profile_id = ? LIMIT 1", arrayOf(date, profileId.toString()))
        return cursor.use { it.moveToFirst() }
    }

    fun setHoliday(date: String, title: String = "Holiday", profileId: Long = getActiveProfileId()) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("date", date)
            put("title", title)
            put("profile_id", profileId)
        }
        db.insertWithOnConflict("holiday_records", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        holidayFlowTrigger.tryEmit(Unit)
    }

    fun removeHoliday(date: String, profileId: Long = getActiveProfileId()) {
        val db = writableDatabase
        db.delete("holiday_records", "date = ? AND profile_id = ?", arrayOf(date, profileId.toString()))
        holidayFlowTrigger.tryEmit(Unit)
    }

    fun isHolidayFlow(date: String, profileId: Long = getActiveProfileId()): kotlinx.coroutines.flow.Flow<Boolean> = kotlinx.coroutines.flow.flow {
        emit(isHoliday(date, profileId))
        holidayFlowTrigger.collect {
            emit(isHoliday(date, profileId))
        }
    }

    val holidayDao: database.dao.HolidayDao by lazy {
        object : database.dao.HolidayDao {
            override fun isHoliday(date: String, currentProfileId: Long): kotlinx.coroutines.flow.Flow<Boolean> {
                return isHolidayFlow(date, currentProfileId)
            }

            override fun isHoliday(profileId: Long, date: String): Boolean {
                return this@DatabaseHelper.isHoliday(date, profileId)
            }

            override fun isHoliday(date: String): kotlinx.coroutines.flow.Flow<Boolean> {
                return isHolidayFlow(date, getActiveProfileId())
            }

            override suspend fun insertHoliday(record: database.entities.HolidayRecord) {
                this@DatabaseHelper.setHoliday(record.date, record.title, record.profileId)
            }

            override suspend fun setHoliday(date: String) {
                this@DatabaseHelper.setHoliday(date)
            }

            override suspend fun setHoliday(record: database.entities.HolidayRecord) {
                this@DatabaseHelper.setHoliday(record.date, record.title, record.profileId)
            }

            override suspend fun removeHoliday(date: String, currentProfileId: Long) {
                this@DatabaseHelper.removeHoliday(date, currentProfileId)
            }

            override suspend fun removeHoliday(date: String) {
                this@DatabaseHelper.removeHoliday(date, getActiveProfileId())
            }

            override fun deleteByProfileId(profileId: Long) {
                writableDatabase.delete("holiday_records", "profile_id = ?", arrayOf(profileId.toString()))
            }
        }
    }

    val categoryDao: database.dao.CategoryDao by lazy {
        object : database.dao.CategoryDao {
            override fun getAllCategories(): List<database.entities.CategoryEntity> {
                return getAllTransactionCategories(null).map { database.entities.CategoryEntity.fromItem(it) }
            }

            override fun getAllCategoriesFlow(): kotlinx.coroutines.flow.Flow<List<database.entities.CategoryEntity>> = kotlinx.coroutines.flow.flow {
                emit(getAllCategories())
            }

            override fun getCategoriesByType(type: String): List<database.entities.CategoryEntity> {
                return getAllTransactionCategories(type).map { database.entities.CategoryEntity.fromItem(it) }
            }

            override suspend fun insertCategory(category: database.entities.CategoryEntity): Long {
                return insertTransactionCategory(category.name, category.type, category.color_hex, category.icon)
            }

            override suspend fun deleteCategory(id: Long) {
                deleteTransactionCategory(id)
            }

            override fun getTransactionCountByCategory(categoryName: String): Int {
                return this@DatabaseHelper.getTransactionCountByCategory(categoryName)
            }

            override suspend fun deleteCategoryAndReassign(id: Long, categoryName: String): Boolean {
                return this@DatabaseHelper.deleteCategoryAndReassignTransactions(id, categoryName)
            }
        }
    }

    val classTypeDao: database.dao.ClassTypeDao by lazy {
        object : database.dao.ClassTypeDao {
            override fun getTypesByProfile(profileId: Long): List<database.entities.ClassTypeEntity> {
                ensureClassTypesTable()
                ensureDefaultTypes(profileId)
                val list = mutableListOf<database.entities.ClassTypeEntity>()
                val db = readableDatabase
                val cursor = db.rawQuery(
                    "SELECT * FROM class_types WHERE profile_id = ? ORDER BY is_default DESC, name ASC",
                    arrayOf(profileId.toString())
                )
                cursor.use {
                    while (it.moveToNext()) {
                        val colorHex = it.safeGetString("color_hex", default = "#0284C7")
                        list.add(
                            database.entities.ClassTypeEntity(
                                id = it.safeGetLong("id"),
                                profileId = it.safeGetLong("profile_id", "profileId", default = profileId),
                                name = it.safeGetString("name"),
                                isDefault = it.safeGetBoolean("is_default", "isDefault"),
                                colorHex = if (colorHex.isNotBlank()) colorHex else "#0284C7"
                            )
                        )
                    }
                }
                return list
            }

            override fun insertType(type: database.entities.ClassTypeEntity): Long {
                ensureClassTypesTable()
                val db = writableDatabase
                val cv = ContentValues().apply {
                    put("profile_id", type.profileId)
                    put("name", type.name)
                    put("color_hex", type.colorHex)
                    put("is_default", if (type.isDefault) 1 else 0)
                }
                return db.insert("class_types", null, cv)
            }

            override fun deleteType(id: Long) {
                ensureClassTypesTable()
                val db = writableDatabase
                db.delete("class_types", "id = ?", arrayOf(id.toString()))
            }

            override fun updateClassTypeName(id: Long, newName: String) {
                ensureClassTypesTable()
                val db = writableDatabase
                val cv = ContentValues().apply {
                    put("name", newName)
                }
                db.update("class_types", cv, "id = ?", arrayOf(id.toString()))
            }

            override fun updateClassType(id: Long, newName: String, newColorHex: String) {
                ensureClassTypesTable()
                val db = writableDatabase
                val cv = ContentValues().apply {
                    put("name", newName)
                    put("color_hex", newColorHex)
                }
                db.update("class_types", cv, "id = ?", arrayOf(id.toString()))
            }

            override fun updateClassTypeColor(id: Long, newColorHex: String) {
                ensureClassTypesTable()
                val db = writableDatabase
                val cv = ContentValues().apply {
                    put("color_hex", newColorHex)
                }
                db.update("class_types", cv, "id = ?", arrayOf(id.toString()))
            }

            override fun ensureDefaultTypes(profileId: Long) {
                ensureClassTypesTable()
                val db = writableDatabase
                val cursor = db.rawQuery(
                    "SELECT COUNT(*) FROM class_types WHERE profile_id = ?",
                    arrayOf(profileId.toString())
                )
                var count = 0
                cursor.use {
                    if (it.moveToFirst()) count = it.getInt(0)
                }
                if (count == 0) {
                    val defaults = listOf(
                        Pair("Lecture", "#0284C7"),
                        Pair("Lab", "#10B981"),
                        Pair("Tutorial", "#F59E0B"),
                        Pair("Seminar", "#8B5CF6")
                    )
                    for ((d, color) in defaults) {
                        val cv = ContentValues().apply {
                            put("profile_id", profileId)
                            put("name", d)
                            put("color_hex", color)
                            put("is_default", 1)
                        }
                        db.insert("class_types", null, cv)
                    }
                }
            }
        }
    }

    val courseDao: CourseDao by lazy {
        object : CourseDao {
            override fun getCoursesByProfile(profileId: Long): List<StudentSubject> = getAllStudentSubjects(profileId)
            override fun getCourseById(id: Long): StudentSubject? = getStudentSubjectById(id)
            override fun deleteCourseById(id: Long) {
                val course = getStudentSubjectById(id)
                deleteCourseCascade(id, course?.code ?: "", course?.profileId ?: getActiveProfileId())
            }
        }
    }

    val assessmentDao: AssessmentDao by lazy {
        object : AssessmentDao {
            override fun getAssessmentsByProfile(profileId: Long): List<AssessmentEntity> {
                return getAllExams(profileId = profileId).map { (item, subject) ->
                    AssessmentEntity.fromSubjectWorkItem(item, subject.name, subject.code, subject.teacher)
                }
            }

            override fun getAssessmentsByCourse(profileId: Long, courseId: Long): List<AssessmentEntity> {
                val subject = getStudentSubjectById(courseId)
                val name = subject?.name ?: ""
                val code = subject?.code ?: ""
                val teacher = subject?.teacher ?: ""
                return getItemsForSubject(courseId, null, profileId).filter { it.itemType == "EXAM" }.map {
                    AssessmentEntity.fromSubjectWorkItem(it, name, code, teacher)
                }
            }

            override fun insertAssessment(assessment: AssessmentEntity): Long {
                return insertSubjectWorkItem(assessment.toSubjectWorkItem())
            }

            override fun updateAssessment(assessment: AssessmentEntity) {
                updateSubjectWorkItem(assessment.toSubjectWorkItem())
            }

            override fun deleteAssessment(id: Long) {
                deleteSubjectWorkItem(id)
            }

            override fun deleteAssessmentsByCourse(profileId: Long, courseId: Long) {
                writableDatabase.delete(
                    "subject_work_items",
                    "subject_id = ? AND item_type = 'EXAM' AND profile_id = ?",
                    arrayOf(courseId.toString(), profileId.toString())
                )
                assessmentUpdateFlow.tryEmit(Unit)
            }
        }
    }

    val assessmentCategoryDao: database.dao.AssessmentCategoryDao by lazy {
        object : database.dao.AssessmentCategoryDao {
            override fun getCategoriesByProfile(profileId: Long): List<database.entities.AssessmentCategoryEntity> {
                ensureAssessmentCategoriesTable()
                ensureDefaultCategories(profileId)
                val list = mutableListOf<database.entities.AssessmentCategoryEntity>()
                val db = readableDatabase
                val cursor = db.rawQuery(
                    "SELECT * FROM assessment_categories WHERE profile_id = ? ORDER BY is_default DESC, name ASC",
                    arrayOf(profileId.toString())
                )
                cursor.use {
                    while (it.moveToNext()) {
                        val colorHex = it.safeGetString("color_hex", default = "#8B5CF6")
                        list.add(
                            database.entities.AssessmentCategoryEntity(
                                id = it.safeGetLong("id"),
                                profileId = it.safeGetLong("profile_id", "profileId", default = profileId),
                                name = it.safeGetString("name"),
                                isDefault = it.safeGetBoolean("is_default", "isDefault"),
                                colorHex = if (colorHex.isNotBlank()) colorHex else "#8B5CF6"
                            )
                        )
                    }
                }
                return list
            }

            override fun insertCategory(category: database.entities.AssessmentCategoryEntity): Long {
                ensureAssessmentCategoriesTable()
                val db = writableDatabase
                val cv = ContentValues().apply {
                    put("profile_id", category.profileId)
                    put("name", category.name)
                    put("color_hex", category.colorHex)
                    put("is_default", if (category.isDefault) 1 else 0)
                }
                return db.insert("assessment_categories", null, cv)
            }

            override fun deleteCategory(id: Long) {
                ensureAssessmentCategoriesTable()
                val db = writableDatabase
                db.delete("assessment_categories", "id = ?", arrayOf(id.toString()))
            }

            override fun updateCategoryName(id: Long, newName: String) {
                ensureAssessmentCategoriesTable()
                val db = writableDatabase
                val cv = ContentValues().apply {
                    put("name", newName)
                }
                db.update("assessment_categories", cv, "id = ?", arrayOf(id.toString()))
            }

            override fun updateCategory(id: Long, newName: String, newColorHex: String) {
                ensureAssessmentCategoriesTable()
                val db = writableDatabase
                val cv = ContentValues().apply {
                    put("name", newName)
                    put("color_hex", newColorHex)
                }
                db.update("assessment_categories", cv, "id = ?", arrayOf(id.toString()))
            }

            override fun updateCategoryColor(id: Long, newColorHex: String) {
                ensureAssessmentCategoriesTable()
                val db = writableDatabase
                val cv = ContentValues().apply {
                    put("color_hex", newColorHex)
                }
                db.update("assessment_categories", cv, "id = ?", arrayOf(id.toString()))
            }

            override fun ensureDefaultCategories(profileId: Long) {
                ensureAssessmentCategoriesTable()
                val db = writableDatabase
                val cursor = db.rawQuery(
                    "SELECT COUNT(*) FROM assessment_categories WHERE profile_id = ?",
                    arrayOf(profileId.toString())
                )
                var count = 0
                cursor.use {
                    if (it.moveToFirst()) count = it.getInt(0)
                }
                if (count == 0) {
                    val defaults = listOf(
                        Pair("Quiz", "#8B5CF6"),
                        Pair("Class Test", "#06B6D4"),
                        Pair("Midterm", "#F59E0B"),
                        Pair("Final", "#EF4444"),
                        Pair("Lab Exam", "#10B981"),
                        Pair("Viva", "#EC4899")
                    )
                    for ((d, color) in defaults) {
                        val cv = ContentValues().apply {
                            put("profile_id", profileId)
                            put("name", d)
                            put("color_hex", color)
                            put("is_default", 1)
                        }
                        db.insert("assessment_categories", null, cv)
                    }
                }
            }
        }
    }

    fun ensureClassTypesTable() {
        val db = writableDatabase
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS class_types (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER DEFAULT 1,
                name TEXT NOT NULL,
                is_default INTEGER DEFAULT 0,
                color_hex TEXT DEFAULT '#0284C7'
            )"""
        )
        ensureColumnExists(db, "class_types", "color_hex", "TEXT DEFAULT '#0284C7'")
    }

    fun ensureAssessmentCategoriesTable() {
        val db = writableDatabase
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS assessment_categories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER DEFAULT 1,
                name TEXT NOT NULL DEFAULT '',
                category_name TEXT NOT NULL DEFAULT '',
                is_default INTEGER DEFAULT 0,
                color_hex TEXT DEFAULT '#8B5CF6'
            )"""
        )
        ensureColumnExists(db, "assessment_categories", "color_hex", "TEXT DEFAULT '#8B5CF6'")
        ensureColumnExists(db, "assessment_categories", "category_name", "TEXT NOT NULL DEFAULT ''")
        ensureColumnExists(db, "assessment_categories", "name", "TEXT NOT NULL DEFAULT ''")
    }

    fun ensureSubscriptionsTable() {
        val db = writableDatabase
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS subscriptions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER DEFAULT 1,
                profileId INTEGER DEFAULT 1,
                name TEXT NOT NULL DEFAULT '',
                amount REAL NOT NULL DEFAULT 0.0,
                service_name TEXT,
                cost REAL,
                currency TEXT DEFAULT 'BDT',
                billing_cycle TEXT DEFAULT 'MONTHLY',
                renewal_date TEXT,
                bucket_id INTEGER DEFAULT 0,
                bucket_name TEXT DEFAULT '',
                category TEXT DEFAULT 'Entertainment',
                icon TEXT DEFAULT 'subscription',
                is_active INTEGER DEFAULT 1,
                auto_log INTEGER DEFAULT 1,
                isRange INTEGER DEFAULT 0,
                is_range INTEGER DEFAULT 0,
                startDay INTEGER DEFAULT 1,
                start_day INTEGER DEFAULT 1,
                endDay INTEGER DEFAULT 8,
                end_day INTEGER DEFAULT 8,
                dueDay INTEGER DEFAULT 5,
                due_day INTEGER DEFAULT 5,
                linkedAccountId INTEGER,
                linked_account_id INTEGER,
                lastPaidMonthYear TEXT,
                last_paid_month_year TEXT,
                last_paid_tx_id INTEGER
            )"""
        )
        ensureColumnExists(db, "subscriptions", "profileId", "INTEGER DEFAULT 1")
        ensureColumnExists(db, "subscriptions", "profile_id", "INTEGER DEFAULT 1")
        ensureColumnExists(db, "subscriptions", "name", "TEXT DEFAULT ''")
        ensureColumnExists(db, "subscriptions", "amount", "REAL DEFAULT 0.0")
        ensureColumnExists(db, "subscriptions", "service_name", "TEXT DEFAULT ''")
        ensureColumnExists(db, "subscriptions", "cost", "REAL DEFAULT 0.0")
        ensureColumnExists(db, "subscriptions", "isRange", "INTEGER DEFAULT 0")
        ensureColumnExists(db, "subscriptions", "is_range", "INTEGER DEFAULT 0")
        ensureColumnExists(db, "subscriptions", "startDay", "INTEGER DEFAULT 1")
        ensureColumnExists(db, "subscriptions", "start_day", "INTEGER DEFAULT 1")
        ensureColumnExists(db, "subscriptions", "endDay", "INTEGER DEFAULT 8")
        ensureColumnExists(db, "subscriptions", "end_day", "INTEGER DEFAULT 8")
        ensureColumnExists(db, "subscriptions", "dueDay", "INTEGER DEFAULT 5")
        ensureColumnExists(db, "subscriptions", "due_day", "INTEGER DEFAULT 5")
        ensureColumnExists(db, "subscriptions", "linkedAccountId", "INTEGER")
        ensureColumnExists(db, "subscriptions", "linked_account_id", "INTEGER")
        ensureColumnExists(db, "subscriptions", "lastPaidMonthYear", "TEXT")
        ensureColumnExists(db, "subscriptions", "last_paid_month_year", "TEXT DEFAULT ''")
        ensureColumnExists(db, "subscriptions", "last_paid_tx_id", "INTEGER")
        ensureColumnExists(db, "subscriptions", "billing_cycle", "TEXT DEFAULT 'MONTHLY'")
        ensureColumnExists(db, "subscriptions", "next_renewal_date", "TEXT DEFAULT ''")
        ensureColumnExists(db, "subscriptions", "renewal_date", "TEXT DEFAULT ''")
        try {
            db.execSQL("UPDATE subscriptions SET name = service_name WHERE (name IS NULL OR name = '') AND service_name IS NOT NULL AND service_name != ''")
            db.execSQL("UPDATE subscriptions SET service_name = name WHERE (service_name IS NULL OR service_name = '') AND name IS NOT NULL AND name != ''")
            db.execSQL("UPDATE subscriptions SET amount = cost WHERE (amount IS NULL OR amount = 0) AND cost IS NOT NULL AND cost != 0")
            db.execSQL("UPDATE subscriptions SET cost = amount WHERE (cost IS NULL OR cost = 0) AND amount IS NOT NULL AND amount != 0")
        } catch (_: Exception) {}
    }

    private fun mapCursorToSubscriptionEntity(it: android.database.Cursor): database.entities.SubscriptionEntity {
        val idCol = it.getColumnIndex("id")
        val id = if (idCol >= 0) it.getLong(idCol) else 0L
        val pIdCol = it.getColumnIndex("profileId").takeIf { it >= 0 } ?: it.getColumnIndex("profile_id")
        val profileId = if (pIdCol >= 0) it.getLong(pIdCol) else 1L

        val nameCol = it.getColumnIndex("name").takeIf { it >= 0 } ?: it.getColumnIndex("service_name")
        val name = if (nameCol >= 0) it.getString(nameCol) ?: "" else ""

        val amtCol = it.getColumnIndex("amount").takeIf { it >= 0 } ?: it.getColumnIndex("cost")
        val amount = if (amtCol >= 0) it.getDouble(amtCol) else 0.0

        val isRangeCol = it.getColumnIndex("isRange").takeIf { it >= 0 } ?: it.getColumnIndex("is_range")
        val isRange = if (isRangeCol >= 0) it.getInt(isRangeCol) == 1 else false

        val startDayCol = it.getColumnIndex("startDay").takeIf { it >= 0 } ?: it.getColumnIndex("start_day")
        val startDay = if (startDayCol >= 0) it.getInt(startDayCol).takeIf { it in 1..31 } ?: 1 else 1

        val endDayCol = it.getColumnIndex("endDay").takeIf { it >= 0 } ?: it.getColumnIndex("end_day")
        val endDay = if (endDayCol >= 0) it.getInt(endDayCol).takeIf { it in 1..31 } ?: 8 else 8

        val dueDayCol = it.getColumnIndex("dueDay").takeIf { it >= 0 } ?: it.getColumnIndex("due_day")
        val dueDay = if (dueDayCol >= 0) it.getInt(dueDayCol).takeIf { it in 1..31 } ?: 5 else 5

        val linkedCol = it.getColumnIndex("linkedAccountId").takeIf { it >= 0 }
            ?: it.getColumnIndex("linked_account_id").takeIf { it >= 0 }
            ?: it.getColumnIndex("bucket_id")
        val linkedAccountId = if (linkedCol >= 0 && !it.isNull(linkedCol)) {
            val v = it.getLong(linkedCol)
            if (v > 0) v else null
        } else null

        val paidCol = it.getColumnIndex("last_paid_month_year").takeIf { c -> c >= 0 } ?: it.getColumnIndex("lastPaidMonthYear")
        val rawPaid = if (paidCol >= 0 && !it.isNull(paidCol)) it.getString(paidCol)?.trim() else null
        val lastPaidMonthYear = rawPaid?.takeIf { s -> s.isNotEmpty() }

        val paidTxCol = it.getColumnIndex("last_paid_tx_id")
        val lastPaidTransactionId = if (paidTxCol >= 0 && !it.isNull(paidTxCol)) it.getLong(paidTxCol) else null

        val entity = database.entities.SubscriptionEntity(
            id = id,
            profileId = profileId,
            name = name,
            amount = amount,
            isRange = isRange,
            startDay = startDay,
            endDay = endDay,
            dueDay = dueDay,
            linkedAccountId = linkedAccountId,
            lastPaidMonthYear = lastPaidMonthYear,
            lastPaidTransactionId = lastPaidTransactionId
        )

        if (linkedAccountId != null) {
            val bucket = getWalletBucketById(linkedAccountId)
            entity.accountName = bucket?.name ?: "Account #$linkedAccountId"
        } else {
            entity.accountName = "None / External"
        }

        return entity
    }

    val subscriptionUpdateFlow = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 64)

    fun insertSubscription(sub: database.entities.SubscriptionEntity): Long {
        ensureSubscriptionsTable()
        val db = this.writableDatabase
        val pId = if (sub.profileId > 0L) sub.profileId else getActiveProfileId()
        val values = ContentValues().apply {
            put("profile_id", pId)
            put("profileId", pId)
            put("name", sub.name.trim())
            put("service_name", sub.name.trim())
            put("amount", sub.amount)
            put("cost", sub.amount)
            put("is_range", if (sub.isRange) 1 else 0)
            put("isRange", if (sub.isRange) 1 else 0)
            put("start_day", sub.startDay)
            put("startDay", sub.startDay)
            put("end_day", sub.endDay)
            put("endDay", sub.endDay)
            put("due_day", sub.dueDay)
            put("dueDay", sub.dueDay)
            if (sub.linkedAccountId != null && sub.linkedAccountId > 0) {
                put("linked_account_id", sub.linkedAccountId)
                put("linkedAccountId", sub.linkedAccountId)
                put("bucket_id", sub.linkedAccountId)
                val bucket = getWalletBucketById(sub.linkedAccountId)
                put("bucket_name", bucket?.name ?: "")
            } else {
                putNull("linked_account_id")
                putNull("linkedAccountId")
                put("bucket_id", 0)
                put("bucket_name", "")
            }
            val cleanPaidMonth = sub.lastPaidMonthYear?.trim()?.takeIf { it.isNotEmpty() }
            if (cleanPaidMonth != null) {
                put("last_paid_month_year", cleanPaidMonth)
                put("lastPaidMonthYear", cleanPaidMonth)
            } else {
                putNull("last_paid_month_year")
                putNull("lastPaidMonthYear")
            }
            if (sub.lastPaidTransactionId != null && sub.lastPaidTransactionId > 0L && cleanPaidMonth != null) {
                put("last_paid_tx_id", sub.lastPaidTransactionId)
            } else {
                putNull("last_paid_tx_id")
            }
            put("billing_cycle", "MONTHLY")
            put("next_renewal_date", "")
            put("renewal_date", "")
            put("is_active", 1)
        }
        val rowId = db.insertWithOnConflict("subscriptions", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        Log.d("DUO_SUB_INSERT", "Inserted subscription: ${sub.name}, rowId=$rowId")
        subscriptionUpdateFlow.tryEmit(Unit)
        return rowId
    }

    @JvmOverloads
    fun getWalletProjectedExpenses(
        profileId: Long = 1L,
        monthYear: String = java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.US).format(java.util.Date())
    ): Double {
        return try {
            val subs = getSubscriptions(profileId)
            subs.filter { !it.isExternal && !it.isPaidForMonth(monthYear) }.sumOf { it.amount }
        } catch (_: Exception) {
            0.0
        }
    }

    fun getSubscriptions(profileId: Long): List<database.entities.SubscriptionEntity> {
        ensureSubscriptionsTable()
        val list = mutableListOf<database.entities.SubscriptionEntity>()
        val db = this.readableDatabase
        val query = "SELECT * FROM subscriptions WHERE profile_id = ? ORDER BY id DESC"
        var cursor: android.database.Cursor? = null
        try {
            cursor = db.rawQuery(query, arrayOf(profileId.toString()))
            val idIdx = cursor.getColumnIndexSafe("id")
            val nameIdx = cursor.getColumnIndexSafe("name").takeIf { it != -1 } ?: cursor.getColumnIndexSafe("service_name")
            val amountIdx = cursor.getColumnIndexSafe("amount").takeIf { it != -1 } ?: cursor.getColumnIndexSafe("cost")
            val isRangeIdx = cursor.getColumnIndexSafe("is_range").takeIf { it != -1 } ?: cursor.getColumnIndexSafe("isRange")
            val startDayIdx = cursor.getColumnIndexSafe("start_day").takeIf { it != -1 } ?: cursor.getColumnIndexSafe("startDay")
            val endDayIdx = cursor.getColumnIndexSafe("end_day").takeIf { it != -1 } ?: cursor.getColumnIndexSafe("endDay")
            val dueDayIdx = cursor.getColumnIndexSafe("due_day").takeIf { it != -1 } ?: cursor.getColumnIndexSafe("dueDay")
            val linkedAccIdx = cursor.getColumnIndexSafe("linked_account_id").takeIf { it != -1 }
                ?: cursor.getColumnIndexSafe("linkedAccountId").takeIf { it != -1 }
                ?: cursor.getColumnIndexSafe("bucket_id")
            val lastPaidIdx = cursor.getColumnIndexSafe("last_paid_month_year").takeIf { it != -1 } ?: cursor.getColumnIndexSafe("lastPaidMonthYear")
            val lastPaidTxIdx = cursor.getColumnIndexSafe("last_paid_tx_id")
            val profileIdIdx = cursor.getColumnIndexSafe("profile_id").takeIf { it != -1 } ?: cursor.getColumnIndexSafe("profileId")

            while (cursor.moveToNext()) {
                val rawPaid = if (lastPaidIdx != -1 && !cursor.isNull(lastPaidIdx)) cursor.getString(lastPaidIdx)?.trim() else null
                val cleanPaid = rawPaid?.takeIf { it.isNotEmpty() }
                val paidTxId = if (lastPaidTxIdx != -1 && !cursor.isNull(lastPaidTxIdx)) cursor.getLong(lastPaidTxIdx) else null
                val entity = database.entities.SubscriptionEntity(
                    id = if (idIdx != -1) cursor.getLong(idIdx) else 0L,
                    profileId = if (profileIdIdx != -1 && !cursor.isNull(profileIdIdx)) cursor.getLong(profileIdIdx) else profileId,
                    name = if (nameIdx != -1) cursor.getString(nameIdx) ?: "" else "",
                    amount = if (amountIdx != -1) cursor.getDouble(amountIdx) else 0.0,
                    isRange = if (isRangeIdx != -1) cursor.getInt(isRangeIdx) == 1 else false,
                    startDay = if (startDayIdx != -1) cursor.getInt(startDayIdx).coerceIn(1, 31) else 1,
                    endDay = if (endDayIdx != -1) cursor.getInt(endDayIdx).coerceIn(1, 31) else 8,
                    dueDay = if (dueDayIdx != -1) cursor.getInt(dueDayIdx).coerceIn(1, 31) else 5,
                    linkedAccountId = if (linkedAccIdx != -1 && !cursor.isNull(linkedAccIdx)) {
                        val v = cursor.getLong(linkedAccIdx)
                        if (v > 0) v else null
                    } else null,
                    lastPaidMonthYear = cleanPaid,
                    lastPaidTransactionId = paidTxId
                )
                if (entity.linkedAccountId != null) {
                    val bucket = getWalletBucketById(entity.linkedAccountId)
                    entity.accountName = bucket?.name ?: "Account #${entity.linkedAccountId}"
                } else {
                    entity.accountName = "None / External"
                }
                list.add(entity)
            }
        } catch (e: Exception) {
            Log.e("DUO_SUB_QUERY", "Error fetching subscriptions", e)
        } finally {
            cursor?.close()
        }
        return list
    }

    /**
     * Atomically marks a subscription paid for [monthYear] and optionally records its
     * wallet expense transaction + balance deduction inside a single SQLite transaction.
     *
     * Aborts returning false (with zero mutations) if:
     * - the subscription does not exist for [profileId],
     * - it is already marked paid for [monthYear], or
     * - [tx] is non-null but the target wallet/account row does not exist.
     */
    fun markSubscriptionPaidWithTransaction(
        subId: Long,
        profileId: Long,
        monthYear: String,
        tx: com.duorhythm.app.data.model.TransactionEntity?
    ): Boolean {
        val cleanMonth = monthYear.trim()
        if (subId <= 0L || cleanMonth.isEmpty()) return false
        ensureSubscriptionsTable()
        val db = writableDatabase
        ensureColumnExists(db, "transactions", "account_id", "INTEGER DEFAULT 0")
        val targetProfileId = if (profileId > 0L) profileId else getActiveProfileId()

        var committed = false
        var insertedTxId: Long? = null
        db.beginTransaction()
        try {
            val subCursor = db.rawQuery(
                "SELECT last_paid_month_year, lastPaidMonthYear FROM subscriptions WHERE id = ? AND (profile_id = ? OR profileId = ?) LIMIT 1",
                arrayOf(subId.toString(), targetProfileId.toString(), targetProfileId.toString())
            )
            var foundSub = false
            var currentPaid: String? = null
            subCursor.use { c ->
                if (c.moveToFirst()) {
                    foundSub = true
                    val snake = if (!c.isNull(0)) c.getString(0)?.trim() else null
                    val camel = if (!c.isNull(1)) c.getString(1)?.trim() else null
                    currentPaid = snake?.takeIf { it.isNotEmpty() } ?: camel?.takeIf { it.isNotEmpty() }
                }
            }
            if (!foundSub || currentPaid == cleanMonth) {
                return false
            }

            if (tx != null) {
                val targetAccountId = if (tx.accountId > 0L) tx.accountId else tx.bucketId
                if (targetAccountId <= 0L) {
                    return false
                }
                val accCursor = db.rawQuery(
                    "SELECT id FROM wallet_buckets WHERE id = ? LIMIT 1",
                    arrayOf(targetAccountId.toString())
                )
                val accountExists = accCursor.use { it.moveToFirst() }
                if (!accountExists) {
                    return false
                }

                val txValues = ContentValues().apply {
                    put("profile_id", targetProfileId)
                    put("title", tx.title)
                    put("amount", tx.amount)
                    put("type", tx.type)
                    put("category", tx.category)
                    put("date", tx.date)
                    put("card_id", tx.cardId ?: 0L)
                    put("currency", tx.currency)
                    put("notes", if (tx.note.isNotBlank()) tx.note else tx.notes)
                    put("bucket_id", targetAccountId)
                    put("account_id", targetAccountId)
                }
                val rowId = db.insertOrThrow("transactions", null, txValues)
                if (rowId <= 0L) return false
                insertedTxId = rowId

                val delta = if (tx.type.equals("INCOME", ignoreCase = true)) tx.amount else -tx.amount
                db.execSQL(
                    "UPDATE wallet_buckets SET balance = balance + ? WHERE id = ?",
                    arrayOf(delta, targetAccountId)
                )
            }

            val subValues = ContentValues().apply {
                put("last_paid_month_year", cleanMonth)
                put("lastPaidMonthYear", cleanMonth)
                if (insertedTxId != null) {
                    put("last_paid_tx_id", insertedTxId)
                } else {
                    putNull("last_paid_tx_id")
                }
            }
            val updatedRows = db.update(
                "subscriptions",
                subValues,
                "id = ? AND (profile_id = ? OR profileId = ?)",
                arrayOf(subId.toString(), targetProfileId.toString(), targetProfileId.toString())
            )
            if (updatedRows != 1) {
                return false
            }

            db.setTransactionSuccessful()
            committed = true
        } catch (e: Exception) {
            Log.e("DUO_SUB_TX", "Failed atomic markSubscriptionPaidWithTransaction for sub=$subId", e)
            committed = false
        } finally {
            if (db.inTransaction()) {
                db.endTransaction()
            }
        }

        if (committed) {
            subscriptionUpdateFlow.tryEmit(Unit)
            if (insertedTxId != null) {
                transactionUpdateFlow.tryEmit(Unit)
                walletUpdateFlow.tryEmit(Unit)
            }
            cancelSubscriptionNotification(subId)
        }
        return committed
    }

    /**
     * Atomically clears a subscription's paid state and optionally deletes & refunds
     * the exact logged transaction row referenced by last_paid_tx_id.
     *
     * Never refunds sub.amount or sub.linkedAccountId (which may have been edited),
     * and never double-refunds if the transaction row was already manually deleted.
     */
    fun unmarkSubscriptionPaid(
        subId: Long,
        profileId: Long,
        reverseTransaction: Boolean
    ): Boolean {
        if (subId <= 0L) return false
        ensureSubscriptionsTable()
        val db = writableDatabase
        ensureColumnExists(db, "transactions", "account_id", "INTEGER DEFAULT 0")
        val targetProfileId = if (profileId > 0L) profileId else getActiveProfileId()

        var committed = false
        var deletedTx = false
        db.beginTransaction()
        try {
            val subCursor = db.rawQuery(
                "SELECT last_paid_tx_id FROM subscriptions WHERE id = ? AND (profile_id = ? OR profileId = ?) LIMIT 1",
                arrayOf(subId.toString(), targetProfileId.toString(), targetProfileId.toString())
            )
            var foundSub = false
            var txId: Long? = null
            subCursor.use { c ->
                if (c.moveToFirst()) {
                    foundSub = true
                    if (!c.isNull(0)) {
                        txId = c.getLong(0)
                    }
                }
            }
            if (!foundSub) {
                return false
            }

            val clearValues = ContentValues().apply {
                putNull("last_paid_month_year")
                putNull("lastPaidMonthYear")
                putNull("last_paid_tx_id")
            }
            val updatedRows = db.update(
                "subscriptions",
                clearValues,
                "id = ? AND (profile_id = ? OR profileId = ?)",
                arrayOf(subId.toString(), targetProfileId.toString(), targetProfileId.toString())
            )
            if (updatedRows != 1) {
                return false
            }

            if (reverseTransaction && txId != null) {
                val txCursor = db.rawQuery(
                    "SELECT amount, type, bucket_id, account_id FROM transactions WHERE id = ? LIMIT 1",
                    arrayOf(txId.toString())
                )
                var txFound = false
                var txAmount = 0.0
                var txType = "EXPENSE"
                var txBucketId = 0L
                txCursor.use { tc ->
                    if (tc.moveToFirst()) {
                        txFound = true
                        txAmount = if (!tc.isNull(0)) tc.getDouble(0) else 0.0
                        txType = if (!tc.isNull(1)) tc.getString(1) ?: "EXPENSE" else "EXPENSE"
                        val bId = if (!tc.isNull(2)) tc.getLong(2) else 0L
                        val aId = if (!tc.isNull(3)) tc.getLong(3) else 0L
                        txBucketId = if (bId > 0L) bId else aId
                    }
                }
                if (txFound) {
                    val deletedRows = db.delete("transactions", "id = ?", arrayOf(txId.toString()))
                    if (deletedRows == 1) {
                        deletedTx = true
                        if (txBucketId > 0L) {
                            val reverseDelta = if (txType.equals("INCOME", ignoreCase = true)) -txAmount else txAmount
                            db.execSQL(
                                "UPDATE wallet_buckets SET balance = balance + ? WHERE id = ?",
                                arrayOf(reverseDelta, txBucketId)
                            )
                        }
                    }
                }
            }

            db.setTransactionSuccessful()
            committed = true
        } catch (e: Exception) {
            Log.e("DUO_SUB_TX", "Failed atomic unmarkSubscriptionPaid for sub=$subId", e)
            committed = false
        } finally {
            if (db.inTransaction()) {
                db.endTransaction()
            }
        }

        if (committed) {
            subscriptionUpdateFlow.tryEmit(Unit)
            if (deletedTx) {
                transactionUpdateFlow.tryEmit(Unit)
                walletUpdateFlow.tryEmit(Unit)
            }
        }
        return committed
    }

    val subscriptionDao: database.dao.SubscriptionDao by lazy {
        object : database.dao.SubscriptionDao {
            override fun getSubscriptions(profileId: Long): List<database.entities.SubscriptionEntity> {
                return this@DatabaseHelper.getSubscriptions(profileId)
            }

            override fun getSubscriptionsSync(profileId: Long): List<database.entities.SubscriptionEntity> =
                this@DatabaseHelper.getSubscriptions(profileId)

            override fun getSubscriptionsFlow(profileId: Long): kotlinx.coroutines.flow.Flow<List<database.entities.SubscriptionEntity>> = kotlinx.coroutines.flow.flow {
                emit(this@DatabaseHelper.getSubscriptions(profileId))
                subscriptionUpdateFlow.collect {
                    emit(this@DatabaseHelper.getSubscriptions(profileId))
                }
            }

            override fun getActiveSubscriptions(profileId: Long): List<database.entities.SubscriptionEntity> {
                ensureSubscriptionsTable()
                val list = mutableListOf<database.entities.SubscriptionEntity>()
                val db = readableDatabase
                val cursor = db.rawQuery(
                    "SELECT * FROM subscriptions WHERE (profile_id = ? OR profileId = ?) AND COALESCE(is_active, 1) = 1 ORDER BY id DESC",
                    arrayOf(profileId.toString(), profileId.toString())
                )
                cursor.use {
                    while (it.moveToNext()) {
                        list.add(mapCursorToSubscriptionEntity(it))
                    }
                }
                return list
            }

            override fun getSubscriptionById(id: Long): database.entities.SubscriptionEntity? {
                ensureSubscriptionsTable()
                val db = readableDatabase
                val cursor = db.rawQuery("SELECT * FROM subscriptions WHERE id = ? LIMIT 1", arrayOf(id.toString()))
                return cursor.use {
                    if (it.moveToNext()) mapCursorToSubscriptionEntity(it) else null
                }
            }

            override fun insertSubscription(subscription: database.entities.SubscriptionEntity): Long {
                return this@DatabaseHelper.insertSubscription(subscription)
            }

            override fun updateSubscription(subscription: database.entities.SubscriptionEntity): Int {
                ensureSubscriptionsTable()
                val db = writableDatabase
                val cleanPaidMonth = subscription.lastPaidMonthYear?.trim()?.takeIf { it.isNotEmpty() }
                val cv = ContentValues().apply {
                    put("profileId", subscription.profileId)
                    put("profile_id", subscription.profileId)
                    put("name", subscription.name)
                    put("service_name", subscription.name)
                    put("amount", subscription.amount)
                    put("cost", subscription.amount)
                    put("isRange", if (subscription.isRange) 1 else 0)
                    put("is_range", if (subscription.isRange) 1 else 0)
                    put("startDay", subscription.startDay)
                    put("start_day", subscription.startDay)
                    put("endDay", subscription.endDay)
                    put("end_day", subscription.endDay)
                    put("dueDay", subscription.dueDay)
                    put("due_day", subscription.dueDay)
                    if (subscription.linkedAccountId != null && subscription.linkedAccountId > 0L) {
                        put("linkedAccountId", subscription.linkedAccountId)
                        put("linked_account_id", subscription.linkedAccountId)
                        put("bucket_id", subscription.linkedAccountId)
                        val bucket = getWalletBucketById(subscription.linkedAccountId)
                        put("bucket_name", bucket?.name ?: "")
                    } else {
                        putNull("linkedAccountId")
                        putNull("linked_account_id")
                        put("bucket_id", 0)
                        put("bucket_name", "")
                    }
                    if (cleanPaidMonth != null) {
                        put("lastPaidMonthYear", cleanPaidMonth)
                        put("last_paid_month_year", cleanPaidMonth)
                    } else {
                        putNull("lastPaidMonthYear")
                        putNull("last_paid_month_year")
                    }
                    if (subscription.lastPaidTransactionId != null && subscription.lastPaidTransactionId > 0L && cleanPaidMonth != null) {
                        put("last_paid_tx_id", subscription.lastPaidTransactionId)
                    } else {
                        putNull("last_paid_tx_id")
                    }
                }
                val updatedCount = db.update("subscriptions", cv, "id = ?", arrayOf(subscription.id.toString()))
                subscriptionUpdateFlow.tryEmit(Unit)
                return updatedCount
            }

            override fun updatePaidMonth(id: Long, monthYear: String?): Int {
                ensureSubscriptionsTable()
                val db = writableDatabase
                val cleanMonth = monthYear?.trim()?.takeIf { it.isNotEmpty() }
                var currentPaid: String? = null
                val cursor = db.rawQuery(
                    "SELECT last_paid_month_year, lastPaidMonthYear FROM subscriptions WHERE id = ? LIMIT 1",
                    arrayOf(id.toString())
                )
                cursor.use { c ->
                    if (c.moveToFirst()) {
                        val snake = if (!c.isNull(0)) c.getString(0)?.trim() else null
                        val camel = if (!c.isNull(1)) c.getString(1)?.trim() else null
                        currentPaid = snake?.takeIf { it.isNotEmpty() } ?: camel?.takeIf { it.isNotEmpty() }
                    }
                }
                val cv = ContentValues().apply {
                    if (cleanMonth != null) {
                        put("lastPaidMonthYear", cleanMonth)
                        put("last_paid_month_year", cleanMonth)
                    } else {
                        putNull("lastPaidMonthYear")
                        putNull("last_paid_month_year")
                    }
                    if (cleanMonth == null || cleanMonth != currentPaid) {
                        putNull("last_paid_tx_id")
                    }
                }
                val updatedCount = db.update("subscriptions", cv, "id = ?", arrayOf(id.toString()))
                subscriptionUpdateFlow.tryEmit(Unit)
                return updatedCount
            }

            override fun deleteSubscription(id: Long): Int {
                ensureSubscriptionsTable()
                cancelSubscriptionNotification(id)
                val db = writableDatabase
                val deletedCount = db.delete("subscriptions", "id = ?", arrayOf(id.toString()))
                subscriptionUpdateFlow.tryEmit(Unit)
                return deletedCount
            }

            override fun deleteByProfileId(profileId: Long): Int {
                ensureSubscriptionsTable()
                val db = writableDatabase
                val deletedCount = db.delete("subscriptions", "profile_id = ?", arrayOf(profileId.toString()))
                subscriptionUpdateFlow.tryEmit(Unit)
                return deletedCount
            }
        }
    }

    val accountDao: database.dao.AccountDao by lazy {
        object : database.dao.AccountDao {
            override fun getAccounts(profileId: Long): List<WalletBucketItem> {
                return getAllWalletBuckets(profileId)
            }

            override fun getAccountById(id: Long): WalletBucketItem? {
                return getWalletBucketById(id)
            }
        }
    }

    fun getActiveProfileId(): Long {
        return com.duorhythm.app.data.local.pref.ProfileManager.getActiveProfileId(appContext)
    }

    fun ensureDefaultProfileIfEmpty() {
        if (getProfileCount() == 0) {
            val userName = com.duorhythm.app.data.local.pref.UserProfileManager.getUserName(appContext, "Scholar")
            val institution = com.duorhythm.app.data.local.pref.UserProfileManager.getInstitutionName(appContext)
            val faculty = com.duorhythm.app.data.local.pref.UserProfileManager.getAcademicFaculty(appContext)
            val avatar = com.duorhythm.app.data.local.pref.UserProfileManager.getAvatarUri(appContext)
            val profile = database.entities.ProfileEntity(
                slotNumber = 1,
                name = userName.ifBlank { "Scholar" },
                email = "student@duorhythm.app",
                passwordHash = com.duorhythm.app.data.local.pref.ProfileManager.hashPassword("1234"),
                institution = institution,
                department = faculty,
                semester = "1st",
                avatarUri = avatar.ifBlank { null },
                rememberEmail = true
            )
            val id = insertProfile(profile)
            if (id > 0) {
                com.duorhythm.app.data.local.pref.ProfileManager.setActiveProfileId(appContext, id)
            }
        }
    }

    fun getAllProfiles(): List<database.entities.ProfileEntity> {
        val list = mutableListOf<database.entities.ProfileEntity>()
        val db = readableDatabase
        val cursor = db.rawQuery("SELECT * FROM profiles ORDER BY slotNumber ASC", null)
        cursor.use {
            val idIdx = it.getColumnIndex("id")
            val slotIdx = it.getColumnIndex("slotNumber")
            val nameIdx = it.getColumnIndex("name")
            val emailIdx = it.getColumnIndex("email")
            val passIdx = it.getColumnIndex("passwordHash")
            val instIdx = it.getColumnIndex("institution")
            val deptIdx = it.getColumnIndex("department")
            val semIdx = it.getColumnIndex("semester")
            val avIdx = it.getColumnIndex("avatarUri")
            val remIdx = it.getColumnIndex("rememberEmail")
            while (it.moveToNext()) {
                list.add(
                    database.entities.ProfileEntity(
                        id = if (idIdx >= 0) it.getLong(idIdx) else 0L,
                        slotNumber = if (slotIdx >= 0) it.getInt(slotIdx) else 1,
                        name = if (nameIdx >= 0) it.getString(nameIdx) ?: "" else "",
                        email = if (emailIdx >= 0) it.getString(emailIdx) ?: "" else "",
                        passwordHash = if (passIdx >= 0) it.getString(passIdx) ?: "" else "",
                        institution = if (instIdx >= 0) it.getString(instIdx) ?: "" else "",
                        department = if (deptIdx >= 0) it.getString(deptIdx) ?: "" else "",
                        semester = if (semIdx >= 0) it.getString(semIdx) ?: "" else "",
                        avatarUri = if (avIdx >= 0) it.getString(avIdx) else null,
                        rememberEmail = if (remIdx >= 0) it.getInt(remIdx) == 1 else false
                    )
                )
            }
        }
        return list
    }

    fun getProfileById(id: Long): database.entities.ProfileEntity? {
        val db = readableDatabase
        val cursor = db.rawQuery("SELECT * FROM profiles WHERE id = ? LIMIT 1", arrayOf(id.toString()))
        cursor.use {
            if (it.moveToNext()) {
                val idIdx = it.getColumnIndex("id")
                val slotIdx = it.getColumnIndex("slotNumber")
                val nameIdx = it.getColumnIndex("name")
                val emailIdx = it.getColumnIndex("email")
                val passIdx = it.getColumnIndex("passwordHash")
                val instIdx = it.getColumnIndex("institution")
                val deptIdx = it.getColumnIndex("department")
                val semIdx = it.getColumnIndex("semester")
                val avIdx = it.getColumnIndex("avatarUri")
                val remIdx = it.getColumnIndex("rememberEmail")
                return database.entities.ProfileEntity(
                    id = if (idIdx >= 0) it.getLong(idIdx) else id,
                    slotNumber = if (slotIdx >= 0) it.getInt(slotIdx) else 1,
                    name = if (nameIdx >= 0) it.getString(nameIdx) ?: "" else "",
                    email = if (emailIdx >= 0) it.getString(emailIdx) ?: "" else "",
                    passwordHash = if (passIdx >= 0) it.getString(passIdx) ?: "" else "",
                    institution = if (instIdx >= 0) it.getString(instIdx) ?: "" else "",
                    department = if (deptIdx >= 0) it.getString(deptIdx) ?: "" else "",
                    semester = if (semIdx >= 0) it.getString(semIdx) ?: "" else "",
                    avatarUri = if (avIdx >= 0) it.getString(avIdx) else null,
                    rememberEmail = if (remIdx >= 0) it.getInt(remIdx) == 1 else false
                )
            }
        }
        return null
    }

    fun getProfileBySlot(slotNumber: Int): database.entities.ProfileEntity? {
        val db = readableDatabase
        val cursor = db.rawQuery("SELECT * FROM profiles WHERE slotNumber = ? LIMIT 1", arrayOf(slotNumber.toString()))
        cursor.use {
            if (it.moveToNext()) {
                val idIdx = it.getColumnIndex("id")
                val slotIdx = it.getColumnIndex("slotNumber")
                val nameIdx = it.getColumnIndex("name")
                val emailIdx = it.getColumnIndex("email")
                val passIdx = it.getColumnIndex("passwordHash")
                val instIdx = it.getColumnIndex("institution")
                val deptIdx = it.getColumnIndex("department")
                val semIdx = it.getColumnIndex("semester")
                val avIdx = it.getColumnIndex("avatarUri")
                val remIdx = it.getColumnIndex("rememberEmail")
                return database.entities.ProfileEntity(
                    id = if (idIdx >= 0) it.getLong(idIdx) else 0L,
                    slotNumber = if (slotIdx >= 0) it.getInt(slotIdx) else slotNumber,
                    name = if (nameIdx >= 0) it.getString(nameIdx) ?: "" else "",
                    email = if (emailIdx >= 0) it.getString(emailIdx) ?: "" else "",
                    passwordHash = if (passIdx >= 0) it.getString(passIdx) ?: "" else "",
                    institution = if (instIdx >= 0) it.getString(instIdx) ?: "" else "",
                    department = if (deptIdx >= 0) it.getString(deptIdx) ?: "" else "",
                    semester = if (semIdx >= 0) it.getString(semIdx) ?: "" else "",
                    avatarUri = if (avIdx >= 0) it.getString(avIdx) else null,
                    rememberEmail = if (remIdx >= 0) it.getInt(remIdx) == 1 else false
                )
            }
        }
        return null
    }

    fun getProfileCount(): Int {
        val db = readableDatabase
        val cursor = db.rawQuery("SELECT COUNT(*) FROM profiles", null)
        cursor.use {
            if (it.moveToNext()) {
                return it.getInt(0)
            }
        }
        return 0
    }

    fun insertProfile(profile: database.entities.ProfileEntity): Long {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("slotNumber", profile.slotNumber)
            put("name", profile.name)
            put("email", profile.email)
            put("passwordHash", profile.passwordHash)
            put("institution", profile.institution)
            put("department", profile.department)
            put("semester", profile.semester)
            put("avatarUri", profile.avatarUri)
            put("rememberEmail", if (profile.rememberEmail) 1 else 0)
        }
        return db.insertWithOnConflict("profiles", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun updateProfile(profile: database.entities.ProfileEntity) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("slotNumber", profile.slotNumber)
            put("name", profile.name)
            put("email", profile.email)
            put("passwordHash", profile.passwordHash)
            put("institution", profile.institution)
            put("department", profile.department)
            put("semester", profile.semester)
            put("avatarUri", profile.avatarUri)
            put("rememberEmail", if (profile.rememberEmail) 1 else 0)
        }
        db.update("profiles", cv, "id = ?", arrayOf(profile.id.toString()))
    }

    fun deleteProfile(profile: database.entities.ProfileEntity) {
        val db = writableDatabase
        deleteByProfileId(profile.id)
        db.delete("profiles", "id = ?", arrayOf(profile.id.toString()))
    }

    fun deleteByProfileId(profileId: Long) {
        val pArg = arrayOf(profileId.toString())
        val db = writableDatabase
        try {
            walletDao.deleteByProfileId(profileId)
            taskDao.deleteByProfileId(profileId)
            timetableDao.deleteByProfileId(profileId)
            attendanceDao.deleteByProfileId(profileId)
            holidayDao.deleteByProfileId(profileId)
            subscriptionDao.deleteByProfileId(profileId)
        } catch (_: Exception) {}
        val scopedTables = listOf(
            "contacts_groups",
            "work_orders",
            "student_subjects",
            "subject_work_items",
            "assessments",
            "attendance",
            "notes",
            "class_types",
            "assessment_categories"
        )
        for (table in scopedTables) {
            try {
                db.delete(table, "profile_id = ?", pArg)
            } catch (_: Exception) {}
        }
        taskUpdateFlow.tryEmit(Unit)
        timetableUpdateFlow.tryEmit(Unit)
        courseUpdateFlow.tryEmit(Unit)
        assessmentUpdateFlow.tryEmit(Unit)
        directoryUpdateFlow.tryEmit(Unit)
        workOrderUpdateFlow.tryEmit(Unit)
    }

    interface WalletDao {
        fun deleteByProfileId(profileId: Long)
    }

    interface TaskDao : database.dao.TaskDao {
        override fun deleteByProfileId(profileId: Long): Int
    }

    val walletDao: WalletDao by lazy {
        object : WalletDao {
            override fun deleteByProfileId(profileId: Long) {
                val db = writableDatabase
                db.delete("wallet_buckets", "profile_id = ?", arrayOf(profileId.toString()))
                try { db.delete("accounts", "profile_id = ?", arrayOf(profileId.toString())) } catch (_: Exception) {}
                db.delete("cards", "profile_id = ?", arrayOf(profileId.toString()))
                db.delete("transactions", "profile_id = ?", arrayOf(profileId.toString()))
                db.delete("subscriptions", "profile_id = ?", arrayOf(profileId.toString()))
                db.delete("dues_debts", "profile_id = ?", arrayOf(profileId.toString()))
                transactionUpdateFlow.tryEmit(Unit)
                walletUpdateFlow.tryEmit(Unit)
                subscriptionUpdateFlow.tryEmit(Unit)
                duesUpdateFlow.tryEmit(Unit)
            }
        }
    }

    val taskDao: TaskDao by lazy {
        object : TaskDao {
            override fun getAllTasks(filter: String, isGoal: Boolean?, profileId: Long): List<TaskItem> {
                return this@DatabaseHelper.getAllTasks(filter, isGoal, profileId)
            }
            override fun insertTask(task: TaskItem): Long = this@DatabaseHelper.insertTask(task)
            override fun updateTask(task: TaskItem): Int = this@DatabaseHelper.updateTask(task)
            override fun deleteTask(id: Long): Int = this@DatabaseHelper.deleteTask(id)
            override fun deleteByProfileId(profileId: Long): Int {
                return writableDatabase.delete("tasks", "profile_id = ?", arrayOf(profileId.toString()))
            }
        }
    }

    val cardDao: database.dao.CardDao by lazy {
        object : database.dao.CardDao {
            override fun getCards(profileId: Long): List<CardItem> = getAllCards(profileId)
            override fun insertCard(card: CardItem): Long = this@DatabaseHelper.insertCard(card)
            override fun updateCardBalance(cardId: Long, newBalance: Double): Int = this@DatabaseHelper.updateCardBalance(cardId, newBalance)
            override fun deleteCard(cardId: Long): Int = this@DatabaseHelper.deleteCard(cardId)
        }
    }

    val studentSubjectDao: database.dao.StudentSubjectDao get() = courseDao

    // SCHEMA-SAFE WORKSPACE PROFILE DELETION: Only deletes from tables that genuinely contain profile_id
    fun deleteWorkspaceProfile(profileId: Long): Boolean {
        val db = writableDatabase
        db.beginTransaction()
        try {
            // Strictly target tables confirmed to have profile_id column
            val tablesWithProfileId = listOf(
                "accounts",
                "wallet_buckets",
                "cards",
                "transactions",
                "classes",
                "courses",
                "assessments",
                "client_orders",
                "subscriptions",
                "attendance_logs",
                "attendance",
                "attendance_records",
                "holiday_records",
                "tasks",
                "student_subjects",
                "subject_materials",
                "subject_work_items",
                "work_orders",
                "work_clients",
                "notes",
                "contacts_groups",
                "dues_debts"
            )

            for (tableName in tablesWithProfileId) {
                try {
                    // Verify column existence before compiling delete query
                    val cursor = db.rawQuery("PRAGMA table_info($tableName)", null)
                    var hasProfileCol = false
                    val nameIdx = cursor.getColumnIndex("name")
                    if (nameIdx != -1) {
                        while (cursor.moveToNext()) {
                            val colName = cursor.getString(nameIdx)
                            if (colName.equals("profile_id", ignoreCase = true)) {
                                hasProfileCol = true
                                break
                            }
                        }
                    }
                    cursor.close()

                    if (hasProfileCol) {
                        db.delete(tableName, "profile_id = ?", arrayOf(profileId.toString()))
                    }
                } catch (_: Exception) {}
            }

            // Finally delete or reset the profile slot
            db.delete("profiles", "id = ?", arrayOf(profileId.toString()))

            db.setTransactionSuccessful()
            return true
        } catch (e: Exception) {
            e.printStackTrace()
            return false
        } finally {
            if (db.inTransaction()) {
                db.endTransaction()
            }
        }
    }

    fun deleteWorkspaceData(profileId: Long) {
        deleteWorkspaceProfile(profileId)
    }

    fun deleteAndResetProfileSlot(context: Context, profileId: Long): Boolean {
        val db = writableDatabase
        var avatarToDelete: String? = null

        // 1. Fetch avatar path before deletion
        try {
            val cursor = db.rawQuery("SELECT avatarUri FROM profiles WHERE id = ?", arrayOf(profileId.toString()))
            if (cursor.moveToFirst()) {
                avatarToDelete = cursor.getString(0)
            }
            cursor.close()
        } catch (_: Exception) {}

        // 2. Perform schema-safe database purge
        val success = deleteWorkspaceProfile(profileId)

        // 3. Only delete files from disk IF database deletion succeeded
        if (success) {
            val legacyFile = java.io.File(context.filesDir, "avatar_profile_${profileId}.jpg")
            if (legacyFile.exists()) {
                try { legacyFile.delete() } catch (_: Exception) {}
            }

            if (!avatarToDelete.isNullOrBlank()) {
                try {
                    val cleanPath = when {
                        avatarToDelete.startsWith("file://") -> android.net.Uri.parse(avatarToDelete).path ?: avatarToDelete.removePrefix("file://")
                        avatarToDelete.contains("?") -> avatarToDelete.substringBefore("?")
                        else -> avatarToDelete
                    }
                    val f = java.io.File(cleanPath)
                    if (f.exists()) f.delete()
                } catch (_: Exception) {}
            }
        }
        return success
    }

    // QUERY DISTINCT TITLES FOR AUTO-SUGGESTIONS
    @JvmOverloads
    fun getDistinctTransactionTitles(profileId: Long = 1L): List<String> {
        val list = mutableListOf<String>()
        val db = readableDatabase
        try {
            val cursor = db.rawQuery(
                "SELECT DISTINCT title FROM transactions WHERE profile_id = ? AND title IS NOT NULL AND TRIM(title) != '' ORDER BY id DESC LIMIT 40",
                arrayOf(profileId.toString())
            )
            while (cursor.moveToNext()) {
                val t = cursor.getString(0)?.trim()
                if (!t.isNullOrBlank() && !list.contains(t)) {
                    list.add(t)
                }
            }
            cursor.close()
        } catch (_: Exception) {}
        return list
    }

    fun promoteProfileToSlot1(fromProfileId: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val slot1 = getProfileBySlot(1)
            val fromProfile = getProfileById(fromProfileId)
            val slot1Id = slot1?.id ?: 1L

            if (fromProfile != null) {
                // Delete existing Slot 1 data
                deleteWorkspaceData(slot1Id)

                // Re-link all records with profile_id = fromProfileId to slot1Id
                val tables = listOf(
                    "classes", "attendance_records", "holiday_records", "tasks",
                    "transactions", "wallet_buckets", "cards", "subscriptions",
                    "dues_debts", "subject_work_items", "student_subjects", "notes",
                    "work_orders", "work_clients"
                )
                for (table in tables) {
                    db.execSQL("UPDATE $table SET profile_id = ? WHERE profile_id = ?", arrayOf(slot1Id, fromProfileId))
                }

                // Copy avatar file if present
                var newAvatarUri: String? = null
                val oldFile = java.io.File(appContext.filesDir, "avatar_profile_${fromProfileId}.jpg")
                val newFile = java.io.File(appContext.filesDir, "avatar_profile_${slot1Id}.jpg")
                if (oldFile.exists()) {
                    try {
                        oldFile.copyTo(newFile, overwrite = true)
                        newAvatarUri = android.net.Uri.fromFile(newFile).toString() + "?t=" + System.currentTimeMillis()
                    } catch (_: Exception) {}
                }

                // Update Slot 1 entity with fromProfile's details
                val updatedSlot1 = fromProfile.copy(
                    id = slot1Id,
                    slotNumber = 1,
                    avatarUri = newAvatarUri ?: fromProfile.avatarUri
                )
                val cv = android.content.ContentValues().apply {
                    put("id", slot1Id)
                    put("slotNumber", 1)
                    put("name", updatedSlot1.name)
                    put("email", updatedSlot1.email)
                    put("passwordHash", updatedSlot1.passwordHash)
                    put("institution", updatedSlot1.institution)
                    put("department", updatedSlot1.department)
                    put("semester", updatedSlot1.semester)
                    put("avatarUri", updatedSlot1.avatarUri)
                    put("rememberEmail", if (updatedSlot1.rememberEmail) 1 else 0)
                }
                db.insertWithOnConflict("profiles", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)

                // Delete old profile from profiles table
                db.delete("profiles", "id = ?", arrayOf(fromProfileId.toString()))
            }
            db.setTransactionSuccessful()
        } finally {
            if (db.inTransaction()) {
                db.endTransaction()
            }
        }
    }

    val profileDao: database.dao.ProfileDao by lazy {
        object : database.dao.ProfileDao {
            override fun getAllProfiles(): List<database.entities.ProfileEntity> {
                return this@DatabaseHelper.getAllProfiles()
            }

            override fun getProfileById(id: Long): database.entities.ProfileEntity? {
                return this@DatabaseHelper.getProfileById(id)
            }

            override fun getProfileBySlot(slotNumber: Int): database.entities.ProfileEntity? {
                return this@DatabaseHelper.getProfileBySlot(slotNumber)
            }

            override fun getProfileCount(): Int {
                return this@DatabaseHelper.getProfileCount()
            }

            override fun insertProfile(profile: database.entities.ProfileEntity): Long {
                return this@DatabaseHelper.insertProfile(profile)
            }

            override fun updateProfile(profile: database.entities.ProfileEntity) {
                this@DatabaseHelper.updateProfile(profile)
            }

            override fun deleteProfile(profile: database.entities.ProfileEntity) {
                this@DatabaseHelper.deleteProfile(profile)
            }
        }
    }

    // ==========================================
    // STUDENT PORTAL (Sections, Homework, Exams)
    // ==========================================
    fun getAllStudentSubjects(profileId: Long = getActiveProfileId()): List<StudentSubject> {
        val list = mutableListOf<StudentSubject>()
        try {
            val db = readableDatabase
            val cursor = db.rawQuery("SELECT * FROM student_subjects WHERE profile_id = ? ORDER BY id ASC", arrayOf(profileId.toString()))
            cursor.use {
                while (it.moveToNext()) {
                    val codeIdx = it.getColumnIndexSafe("subject_code").takeIf { idx -> idx != -1 } ?: it.getColumnIndexSafe("code")
                    val nameIdx = it.getColumnIndexSafe("subject_name").takeIf { idx -> idx != -1 } ?: it.getColumnIndexSafe("name")
                    val teacherIdx = it.getColumnIndexSafe("teacher_name").takeIf { idx -> idx != -1 } ?: it.getColumnIndexSafe("instructor_name")
                    val roomIdx = it.getColumnIndexSafe("default_room").takeIf { idx -> idx != -1 } ?: it.getColumnIndexSafe("room")
                    val creditIdx = it.getColumnIndexSafe("credits")

                    val subjectCode = if (codeIdx != -1) it.getString(codeIdx) ?: "" else it.safeGetString("code")
                    val subjectName = if (nameIdx != -1) it.getString(nameIdx) ?: "" else it.safeGetString("name")
                    val teacherName = if (teacherIdx != -1) it.getString(teacherIdx) ?: "" else it.safeGetString("instructor_name", "instructorName")
                    val defaultRoom = if (roomIdx != -1) it.getString(roomIdx) ?: "" else it.safeGetString("room", "default_room")
                    val credits = if (creditIdx != -1) it.getInt(creditIdx) else 1

                    list.add(
                        StudentSubject(
                            id = it.safeGetLong("id"),
                            profileId = it.safeGetLong("profile_id", "profileId", default = profileId),
                            name = subjectName,
                            code = subjectCode,
                            colorHex = it.safeGetString("color_hex", "colorHex", default = "#2563EB"),
                            notes = it.safeGetString("notes"),
                            credits = credits,
                            instructorName = teacherName,
                            instructorEmail = it.safeGetString("instructor_email", "instructorEmail"),
                            instructorPhone = it.safeGetString("instructor_phone", "instructorPhone"),
                            syllabusText = it.safeGetString("syllabus_text", "syllabusText"),
                            syllabusPath = it.safeGetString("syllabus_path", "syllabusPath"),
                            room = defaultRoom
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading student subjects for profile $profileId", e)
        }
        return list
    }

    fun getStudentSubjects(profileId: Long = getActiveProfileId()): List<StudentSubject> = getAllStudentSubjects(profileId)

    fun getAllSubjectsSync(): List<StudentSubject> = getAllStudentSubjects()

    fun getStudentSubjectById(subjectId: Long): StudentSubject? {
        try {
            val db = readableDatabase
            val cursor = db.rawQuery("SELECT * FROM student_subjects WHERE id = ?", arrayOf(subjectId.toString()))
            cursor.use {
                if (it.moveToFirst()) {
                    val codeIdx = it.getColumnIndexSafe("subject_code").takeIf { idx -> idx != -1 } ?: it.getColumnIndexSafe("code")
                    val nameIdx = it.getColumnIndexSafe("subject_name").takeIf { idx -> idx != -1 } ?: it.getColumnIndexSafe("name")
                    val teacherIdx = it.getColumnIndexSafe("teacher_name").takeIf { idx -> idx != -1 } ?: it.getColumnIndexSafe("instructor_name")
                    val roomIdx = it.getColumnIndexSafe("default_room").takeIf { idx -> idx != -1 } ?: it.getColumnIndexSafe("room")
                    val creditIdx = it.getColumnIndexSafe("credits")

                    val subjectCode = if (codeIdx != -1) it.getString(codeIdx) ?: "" else it.safeGetString("code")
                    val subjectName = if (nameIdx != -1) it.getString(nameIdx) ?: "" else it.safeGetString("name")
                    val teacherName = if (teacherIdx != -1) it.getString(teacherIdx) ?: "" else it.safeGetString("instructor_name", "instructorName")
                    val defaultRoom = if (roomIdx != -1) it.getString(roomIdx) ?: "" else it.safeGetString("room", "default_room")
                    val credits = if (creditIdx != -1) it.getInt(creditIdx) else 1

                    return StudentSubject(
                        id = it.safeGetLong("id", default = subjectId),
                        profileId = it.safeGetLong("profile_id", "profileId", default = 1L),
                        name = subjectName,
                        code = subjectCode,
                        colorHex = it.safeGetString("color_hex", "colorHex", default = "#2563EB"),
                        notes = it.safeGetString("notes"),
                        credits = credits,
                        instructorName = teacherName,
                        instructorEmail = it.safeGetString("instructor_email", "instructorEmail"),
                        instructorPhone = it.safeGetString("instructor_phone", "instructorPhone"),
                        syllabusText = it.safeGetString("syllabus_text", "syllabusText"),
                        syllabusPath = it.safeGetString("syllabus_path", "syllabusPath"),
                        room = defaultRoom
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading student subject $subjectId", e)
        }
        return null
    }

    fun insertStudentSubject(subject: StudentSubject, autoTrackAttendance: Boolean = false): Long {
        val db = writableDatabase
        val pId = if (subject.profileId > 0) subject.profileId else getActiveProfileId()
        val cv = ContentValues().apply {
            put("profile_id", pId)
            put("name", subject.name)
            put("code", subject.code)
            put("color_hex", subject.colorHex)
            put("notes", subject.notes)
            put("credits", subject.credits)
            put("instructor_name", subject.instructorName)
            put("instructor_email", subject.instructorEmail)
            put("instructor_phone", subject.instructorPhone)
            put("syllabus_text", subject.syllabusText)
            put("syllabus_path", subject.syllabusPath)
        }
        if (autoTrackAttendance) {
            ensureSubjectAttendance(subject.name, pId)
        }
        val insertedId = db.insertWithOnConflict("student_subjects", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        courseUpdateFlow.tryEmit(Unit)
        return insertedId
    }

    fun updateStudentSubject(subject: StudentSubject): Int {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("name", subject.name)
            put("code", subject.code)
            put("color_hex", subject.colorHex)
            put("notes", subject.notes)
            put("credits", subject.credits)
            put("instructor_name", subject.instructorName)
            put("instructor_email", subject.instructorEmail)
            put("instructor_phone", subject.instructorPhone)
            put("syllabus_text", subject.syllabusText)
            put("syllabus_path", subject.syllabusPath)
        }
        val updated = db.update("student_subjects", cv, "id = ?", arrayOf(subject.id.toString()))
        if (updated > 0) {
            courseUpdateFlow.tryEmit(Unit)
        }
        return updated
    }

    fun deleteCourseCascade(courseId: Long, courseCode: String = "", profileId: Long = getActiveProfileId()): Boolean {
        val db = writableDatabase
        val course = getStudentSubjectById(courseId)
        val courseName = course?.name?.trim() ?: ""
        val code = (if (courseCode.isNotBlank()) courseCode else (course?.code ?: "")).trim()
        val effectiveProfileId = course?.profileId ?: profileId

        // Cancel scheduled alarms for matching classes & assessments before deleting rows
        try {
            val matchingClasses = getAllClasses(effectiveProfileId).filter { cls ->
                val clsSub = cls.subjectName.trim()
                (courseName.isNotBlank() && (clsSub.equals(courseName, ignoreCase = true) || clsSub.startsWith("$courseName (", ignoreCase = true))) ||
                    (code.isNotBlank() && clsSub.contains(code, ignoreCase = true))
            }
            for (cls in matchingClasses) {
                com.duorhythm.app.scheduler.AlarmSyncManager.cancelClassAlarms(appContext, cls.id)
                com.duorhythm.app.service.ReminderManager.cancelClassReminder(appContext, cls.id)
            }
            val workItems = getItemsForSubject(courseId)
            for (item in workItems) {
                com.duorhythm.app.scheduler.AssessmentAlarmScheduler.cancelAlarmsForAssessment(appContext, item.id)
                com.duorhythm.app.service.ReminderManager.cancelExamReminder(appContext, item.id)
            }
        } catch (_: Exception) {}

        db.beginTransaction()
        try {
            // 1. Delete Timetable Classes matching course name or course code
            val profileWhere = "profile_id = ?"
            if (courseName.isNotBlank() && code.isNotBlank()) {
                db.delete(
                    "classes",
                    "$profileWhere AND (LOWER(TRIM(subject_name)) = LOWER(?) OR subject_name LIKE ? OR subject_name LIKE ?)",
                    arrayOf(effectiveProfileId.toString(), courseName, "$courseName (%", "%$code%")
                )
            } else if (courseName.isNotBlank()) {
                db.delete(
                    "classes",
                    "$profileWhere AND (LOWER(TRIM(subject_name)) = LOWER(?) OR subject_name LIKE ?)",
                    arrayOf(effectiveProfileId.toString(), courseName, "$courseName (%")
                )
            } else if (code.isNotBlank()) {
                db.delete(
                    "classes",
                    "$profileWhere AND subject_name LIKE ?",
                    arrayOf(effectiveProfileId.toString(), "%$code%")
                )
            }

            // 2. Delete subject_work_items (exams, assignments, homework)
            db.delete("subject_work_items", "subject_id = ?", arrayOf(courseId.toString()))

            // 3. Delete subject_materials
            db.delete("subject_materials", "subject_id = ?", arrayOf(courseId.toString()))

            // 4. Delete attendance_records & attendance summary matching course name
            if (courseName.isNotBlank()) {
                try {
                    db.delete("attendance_records", "LOWER(TRIM(subjectName)) = LOWER(?) AND profile_id = ?", arrayOf(courseName, effectiveProfileId.toString()))
                    db.delete("attendance", "LOWER(TRIM(subject_name)) = LOWER(?) AND profile_id = ?", arrayOf(courseName, effectiveProfileId.toString()))
                } catch (_: Exception) {}
            }

            // 5. Delete student_subjects entry
            db.delete("student_subjects", "id = ?", arrayOf(courseId.toString()))

            db.setTransactionSuccessful()
            timetableUpdateFlow.tryEmit(Unit)
            courseUpdateFlow.tryEmit(Unit)
            assessmentUpdateFlow.tryEmit(Unit)
            try {
                com.duorhythm.app.widget.WidgetSyncHelper.refreshAllWidgets(appContext)
            } catch (_: Exception) {}
            return true
        } catch (e: Exception) {
            e.printStackTrace()
            return false
        } finally {
            if (db.inTransaction()) {
                db.endTransaction()
            }
        }
    }

    fun deleteStudentSubject(id: Long): Int {
        val course = getStudentSubjectById(id)
        val success = deleteCourseCascade(id, course?.code ?: "", course?.profileId ?: getActiveProfileId())
        return if (success) 1 else 0
    }

    // ==========================================
    // SUBJECT MATERIALS (PDFs, Images, Syllabus)
    // ==========================================
    fun getMaterialsForSubject(subjectId: Long): List<SubjectMaterial> {
        val list = mutableListOf<SubjectMaterial>()
        try {
            val db = readableDatabase
            val cursor = db.rawQuery(
                "SELECT * FROM subject_materials WHERE subject_id = ? ORDER BY id DESC",
                arrayOf(subjectId.toString())
            )
            cursor.use {
                while (it.moveToNext()) {
                    list.add(
                        SubjectMaterial(
                            id = it.safeGetLong("id"),
                            subjectId = it.safeGetLong("subject_id", "subjectId", default = subjectId),
                            title = it.safeGetString("title"),
                            type = it.safeGetString("type", default = "PDF_DOCUMENT"),
                            filePath = it.safeGetString("file_path", "filePath"),
                            createdAt = it.safeGetString("created_at", "createdAt"),
                            notes = it.safeGetString("notes")
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading materials for subject $subjectId", e)
        }
        return list
    }

    fun insertSubjectMaterial(material: SubjectMaterial): Long {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("subject_id", material.subjectId)
            put("title", material.title)
            put("type", material.type)
            put("file_path", material.filePath)
            put("created_at", material.createdAt)
            put("notes", material.notes)
        }
        return db.insertWithOnConflict("subject_materials", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteSubjectMaterial(id: Long): Int {
        val db = writableDatabase
        return db.delete("subject_materials", "id = ?", arrayOf(id.toString()))
    }

    // ==========================================
    // EXPENSE ANALYTICS
    // ==========================================
    fun getCategoryExpenses(monthPrefix: String? = null, profileId: Long = getActiveProfileId()): List<CategoryExpense> {
        val list = mutableListOf<CategoryExpense>()
        val db = readableDatabase
        val query = if (!monthPrefix.isNullOrEmpty()) {
            "SELECT category, SUM(amount) as cat_sum FROM transactions WHERE type = 'EXPENSE' AND date LIKE ? AND profile_id = ? GROUP BY category ORDER BY cat_sum DESC"
        } else {
            "SELECT category, SUM(amount) as cat_sum FROM transactions WHERE type = 'EXPENSE' AND profile_id = ? GROUP BY category ORDER BY cat_sum DESC"
        }
        val args = if (!monthPrefix.isNullOrEmpty()) {
            arrayOf("$monthPrefix%", profileId.toString())
        } else {
            arrayOf(profileId.toString())
        }
        val cursor = db.rawQuery(query, args)
        var total = 0.0
        val rawList = mutableListOf<Pair<String, Double>>()
        cursor.use {
            while (it.moveToNext()) {
                val cat = it.getString(0) ?: "Uncategorized"
                val sum = it.getDouble(1)
                rawList.add(Pair(cat, sum))
                total += sum
            }
        }
        val fallbackColors = listOf("#0284C7", "#10B981", "#F59E0B", "#EF4444", "#8B5CF6", "#EC4899", "#14B8A6", "#64748B")
        for ((idx, pair) in rawList.withIndex()) {
            val pct = if (total > 0) (pair.second / total * 100).toFloat() else 0f
            val customCat = getTransactionCategoryByName(pair.first)
            val color = customCat?.colorHex ?: fallbackColors[idx % fallbackColors.size]
            list.add(CategoryExpense(pair.first, pair.second, pct, color))
        }
        return list
    }

    fun getItemsForSubject(subjectId: Long, itemTypeFilter: String? = null, profileId: Long = getActiveProfileId()): List<SubjectWorkItem> {
        val list = mutableListOf<SubjectWorkItem>()
        try {
            val db = readableDatabase
            val query = if (itemTypeFilter != null && itemTypeFilter != "ALL") {
                "SELECT * FROM subject_work_items WHERE subject_id = ? AND item_type = ? AND profile_id = ? ORDER BY id DESC"
            } else {
                "SELECT * FROM subject_work_items WHERE subject_id = ? AND profile_id = ? ORDER BY id DESC"
            }
            val args = if (itemTypeFilter != null && itemTypeFilter != "ALL") {
                arrayOf(subjectId.toString(), itemTypeFilter, profileId.toString())
            } else {
                arrayOf(subjectId.toString(), profileId.toString())
            }
            val cursor = db.rawQuery(query, args)
            cursor.use {
                val attachUriIdx = it.getColumnIndex("attachment_uri")
                val attachNameIdx = it.getColumnIndex("attachment_name")
                while (it.moveToNext()) {
                    list.add(
                        SubjectWorkItem(
                            id = it.safeGetLong("id"),
                            profileId = it.safeGetLong("profile_id", "profileId", default = profileId),
                            subjectId = it.safeGetLong("subject_id", "subjectId", default = subjectId),
                            itemType = it.safeGetString("item_type", "itemType", default = "HOMEWORK"),
                            title = it.safeGetString("title"),
                            description = it.safeGetString("description"),
                            startDate = it.safeGetString("start_date", "startDate"),
                            endDate = it.safeGetString("end_date", "endDate"),
                            scoreOrMarks = it.safeGetString("score_or_marks", "scoreOrMarks"),
                            status = it.safeGetString("status", default = "PENDING"),
                            attachmentPath = it.safeGetString("attachment_path", "attachmentPath"),
                            examType = it.safeGetString("exam_type", "examType"),
                            attachmentUri = if (attachUriIdx >= 0) it.getString(attachUriIdx) else null,
                            attachmentName = if (attachNameIdx >= 0) it.getString(attachNameIdx) else null
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading items for subject $subjectId", e)
        }
        return list
    }

    fun getAllExams(examTypeFilter: String? = null, profileId: Long = getActiveProfileId()): List<Pair<SubjectWorkItem, StudentSubject>> {
        val list = mutableListOf<Pair<SubjectWorkItem, StudentSubject>>()
        try {
            val subjects = getAllStudentSubjects(profileId).associateBy { it.id }
            val db = readableDatabase
            val query = if (!examTypeFilter.isNullOrBlank()) {
                "SELECT * FROM subject_work_items WHERE item_type = 'EXAM' AND exam_type = ? AND profile_id = ? ORDER BY end_date ASC, start_date ASC"
            } else {
                "SELECT * FROM subject_work_items WHERE item_type = 'EXAM' AND profile_id = ? ORDER BY end_date ASC, start_date ASC"
            }
            val args = if (!examTypeFilter.isNullOrBlank()) arrayOf(examTypeFilter, profileId.toString()) else arrayOf(profileId.toString())
            val cursor = db.rawQuery(query, args)
            cursor.use {
                val attachUriIdx = it.getColumnIndex("attachment_uri")
                val attachNameIdx = it.getColumnIndex("attachment_name")
                while (it.moveToNext()) {
                    val subjectId = it.safeGetLong("subject_id", "subjectId")
                    val subject = subjects[subjectId] ?: StudentSubject(id = subjectId, profileId = profileId, name = "Subject")
                    val item = SubjectWorkItem(
                        id = it.safeGetLong("id"),
                        profileId = it.safeGetLong("profile_id", "profileId", default = profileId),
                        subjectId = subjectId,
                        itemType = it.safeGetString("item_type", "itemType", default = "EXAM"),
                        title = it.safeGetString("title"),
                        description = it.safeGetString("description"),
                        startDate = it.safeGetString("start_date", "startDate"),
                        endDate = it.safeGetString("end_date", "endDate"),
                        scoreOrMarks = it.safeGetString("score_or_marks", "scoreOrMarks"),
                        status = it.safeGetString("status", default = "PENDING"),
                        attachmentPath = it.safeGetString("attachment_path", "attachmentPath"),
                        examType = it.safeGetString("exam_type", "examType"),
                        attachmentUri = if (attachUriIdx >= 0) it.getString(attachUriIdx) else null,
                        attachmentName = if (attachNameIdx >= 0) it.getString(attachNameIdx) else null
                    )
                    list.add(Pair(item, subject))
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading all exams for profile $profileId", e)
        }
        return list
    }

    fun getTodayHomeworkDue(todayDate: String, profileId: Long = getActiveProfileId()): List<Pair<SubjectWorkItem, StudentSubject>> {
        val list = mutableListOf<Pair<SubjectWorkItem, StudentSubject>>()
        try {
            val subjects = getAllStudentSubjects(profileId).associateBy { it.id }
            val db = readableDatabase
            val cursor = db.rawQuery(
                "SELECT * FROM subject_work_items WHERE status != 'DONE' AND (item_type = 'HOMEWORK' OR item_type = 'ASSIGNMENT') AND profile_id = ? AND (end_date = ? OR (end_date = '' AND start_date = ?))",
                arrayOf(profileId.toString(), todayDate, todayDate)
            )
            cursor.use {
                while (it.moveToNext()) {
                    val subjectId = it.safeGetLong("subject_id", "subjectId")
                    val subject = subjects[subjectId] ?: StudentSubject(id = subjectId, profileId = profileId, name = "Subject")
                    list.add(
                        Pair(
                            SubjectWorkItem(
                                id = it.safeGetLong("id"),
                                profileId = it.safeGetLong("profile_id", "profileId", default = profileId),
                                subjectId = subjectId,
                                itemType = it.safeGetString("item_type", "itemType", default = "HOMEWORK"),
                                title = it.safeGetString("title"),
                                description = it.safeGetString("description"),
                                startDate = it.safeGetString("start_date", "startDate"),
                                endDate = it.safeGetString("end_date", "endDate"),
                                scoreOrMarks = it.safeGetString("score_or_marks", "scoreOrMarks"),
                                status = it.safeGetString("status", default = "PENDING"),
                                attachmentPath = it.safeGetString("attachment_path", "attachmentPath"),
                                examType = it.safeGetString("exam_type", "examType")
                            ),
                            subject
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading today's homework for profile $profileId", e)
        }
        return list
    }

    fun getTodayClassTests(todayDate: String, profileId: Long = getActiveProfileId()): List<Pair<SubjectWorkItem, StudentSubject>> {
        val list = mutableListOf<Pair<SubjectWorkItem, StudentSubject>>()
        try {
            val subjects = getAllStudentSubjects(profileId).associateBy { it.id }
            val db = readableDatabase
            val cursor = db.rawQuery(
                "SELECT * FROM subject_work_items WHERE item_type = 'EXAM' AND (exam_type = 'CLASS_TEST_QUIZ' OR exam_type = '') AND profile_id = ? AND (end_date = ? OR start_date = ?)",
                arrayOf(profileId.toString(), todayDate, todayDate)
            )
            cursor.use {
                while (it.moveToNext()) {
                    val subjectId = it.safeGetLong("subject_id", "subjectId")
                    val subject = subjects[subjectId] ?: StudentSubject(id = subjectId, profileId = profileId, name = "Subject")
                    list.add(
                        Pair(
                            SubjectWorkItem(
                                id = it.safeGetLong("id"),
                                profileId = it.safeGetLong("profile_id", "profileId", default = profileId),
                                subjectId = subjectId,
                                itemType = it.safeGetString("item_type", "itemType", default = "EXAM"),
                                title = it.safeGetString("title"),
                                description = it.safeGetString("description"),
                                startDate = it.safeGetString("start_date", "startDate"),
                                endDate = it.safeGetString("end_date", "endDate"),
                                scoreOrMarks = it.safeGetString("score_or_marks", "scoreOrMarks"),
                                status = it.safeGetString("status", default = "PENDING"),
                                attachmentPath = it.safeGetString("attachment_path", "attachmentPath"),
                                examType = it.safeGetString("exam_type", "examType")
                            ),
                            subject
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading today's class tests for profile $profileId", e)
        }
        return list
    }

    fun insertSubjectWorkItem(item: SubjectWorkItem): Long {
        val db = writableDatabase
        val pId = if (item.profileId > 0) item.profileId else getActiveProfileId()
        val cv = ContentValues().apply {
            put("profile_id", pId)
            put("subject_id", item.subjectId)
            put("item_type", item.itemType)
            put("title", item.title)
            put("description", item.description)
            put("start_date", item.startDate)
            put("end_date", item.endDate)
            put("score_or_marks", item.scoreOrMarks)
            put("status", item.status)
            put("attachment_path", item.attachmentPath)
            put("exam_type", item.examType)
            put("attachment_uri", item.attachmentUri ?: "")
            put("attachment_name", item.attachmentName ?: "")
        }
        val id = db.insertWithOnConflict("subject_work_items", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        assessmentUpdateFlow.tryEmit(Unit)
        try { com.duorhythm.app.widget.WidgetSyncHelper.refreshAllWidgets(appContext) } catch (_: Exception) {}
        return id
    }

    fun updateSubjectWorkItemStatus(id: Long, status: String) {
        val db = writableDatabase
        val cv = ContentValues().apply { put("status", status) }
        db.update("subject_work_items", cv, "id = ?", arrayOf(id.toString()))
        assessmentUpdateFlow.tryEmit(Unit)
        try { com.duorhythm.app.widget.WidgetSyncHelper.refreshAllWidgets(appContext) } catch (_: Exception) {}
    }

    fun updateAssessmentStatus(id: Long, status: String) {
        updateSubjectWorkItemStatus(id, status)
    }

    fun updateSubjectWorkItem(item: SubjectWorkItem): Int {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("subject_id", item.subjectId)
            put("item_type", item.itemType)
            put("title", item.title)
            put("description", item.description)
            put("start_date", item.startDate)
            put("end_date", item.endDate)
            put("score_or_marks", item.scoreOrMarks)
            put("status", item.status)
            put("attachment_path", item.attachmentPath)
            put("exam_type", item.examType)
            put("attachment_uri", item.attachmentUri ?: "")
            put("attachment_name", item.attachmentName ?: "")
        }
        val count = db.update("subject_work_items", cv, "id = ?", arrayOf(item.id.toString()))
        if (count > 0) {
            assessmentUpdateFlow.tryEmit(Unit)
            try { com.duorhythm.app.widget.WidgetSyncHelper.refreshAllWidgets(appContext) } catch (_: Exception) {}
        }
        return count
    }

    fun deleteSubjectWorkItem(id: Long): Int {
        try {
            com.duorhythm.app.scheduler.AssessmentAlarmScheduler.cancelAlarmsForAssessment(appContext, id)
            com.duorhythm.app.service.ReminderManager.cancelExamReminder(appContext, id)
        } catch (_: Exception) {}
        val db = writableDatabase
        val deleted = db.delete("subject_work_items", "id = ?", arrayOf(id.toString()))
        if (deleted > 0) {
            assessmentUpdateFlow.tryEmit(Unit)
            try { com.duorhythm.app.widget.WidgetSyncHelper.refreshAllWidgets(appContext) } catch (_: Exception) {}
        }
        return deleted
    }

    fun deleteById(id: Long): Int = deleteSubjectWorkItem(id)
    fun deleteExamById(id: Long): Int = deleteSubjectWorkItem(id)

    // ==========================================
    // WORK PORTAL (Orders & Jobs)
    // ==========================================
    fun getAllWorkOrders(profileId: Long = getActiveProfileId()): List<WorkOrder> {
        val list = mutableListOf<WorkOrder>()
        try {
            val db = readableDatabase
            val cursor = db.rawQuery(
                "SELECT * FROM work_orders WHERE profile_id = ? ORDER BY id DESC",
                arrayOf(profileId.toString())
            )
            cursor.use {
                while (it.moveToNext()) {
                    list.add(
                        WorkOrder(
                            id = it.safeGetLong("id"),
                            profileId = it.safeGetLong("profile_id", "profileId", default = profileId),
                            title = it.safeGetString("title"),
                            clientName = it.safeGetString("client_name", "clientName"),
                            quantity = it.safeGetInt("quantity"),
                            unitPrice = it.safeGetDouble("unit_price", "unitPrice"),
                            totalPrice = it.safeGetDouble("total_price", "totalPrice"),
                            startDate = it.safeGetString("start_date", "startDate"),
                            endDate = it.safeGetString("end_date", "endDate"),
                            status = it.safeGetString("status"),
                            notes = it.safeGetString("notes"),
                            attachmentPath = it.safeGetString("attachment_path", "attachmentPath")
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading work orders for profile $profileId", e)
        }
        return list
    }

    fun insertWorkOrder(order: WorkOrder): Long {
        val db = writableDatabase
        val pId = if (order.profileId > 0) order.profileId else getActiveProfileId()
        val cv = ContentValues().apply {
            put("profile_id", pId)
            put("title", order.title)
            put("client_name", order.clientName)
            put("quantity", order.quantity)
            put("unit_price", order.unitPrice)
            put("total_price", order.totalPrice)
            put("start_date", order.startDate)
            put("end_date", order.endDate)
            put("status", order.status)
            put("notes", order.notes)
            put("attachment_path", order.attachmentPath)
        }
        val id = db.insertWithOnConflict("work_orders", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        workOrderUpdateFlow.tryEmit(Unit)
        return id
    }

    fun updateWorkOrder(order: WorkOrder): Int {
        val db = writableDatabase
        val pId = if (order.profileId > 0) order.profileId else getActiveProfileId()
        val cv = ContentValues().apply {
            put("profile_id", pId)
            put("title", order.title)
            put("client_name", order.clientName)
            put("quantity", order.quantity)
            put("unit_price", order.unitPrice)
            put("total_price", order.totalPrice)
            put("start_date", order.startDate)
            put("end_date", order.endDate)
            put("status", order.status)
            put("notes", order.notes)
            put("attachment_path", order.attachmentPath)
        }
        val count = db.update("work_orders", cv, "id = ?", arrayOf(order.id.toString()))
        if (count > 0) workOrderUpdateFlow.tryEmit(Unit)
        return count
    }

    fun updateWorkOrderStatus(orderId: Long, status: String) {
        val db = writableDatabase
        val cv = ContentValues().apply { put("status", status) }
        db.update("work_orders", cv, "id = ?", arrayOf(orderId.toString()))
        workOrderUpdateFlow.tryEmit(Unit)
    }

    fun deleteWorkOrder(orderId: Long): Int {
        try {
            com.duorhythm.app.scheduler.OrderAlarmScheduler.cancelOrderReminders(appContext, orderId)
        } catch (_: Exception) {}
        val db = writableDatabase
        val deleted = db.delete("work_orders", "id = ?", arrayOf(orderId.toString()))
        if (deleted > 0) workOrderUpdateFlow.tryEmit(Unit)
        return deleted
    }

    fun getClientOrders(profileId: Long = getActiveProfileId()): List<ClientOrder> {
        return getAllWorkOrders(profileId).map { wo ->
            ClientOrder(
                id = wo.id,
                title = wo.title,
                clientName = wo.clientName.ifBlank { "Client Direct" },
                amount = if (wo.totalPrice > 0) String.format(Locale.US, "%.2f", wo.totalPrice) else String.format(Locale.US, "%.2f", wo.quantity * wo.unitPrice),
                status = wo.status.ifBlank { "IN PROGRESS" },
                dueDate = wo.endDate.ifBlank { wo.startDate },
                notes = wo.notes,
                profileId = wo.profileId
            )
        }
    }

    fun getUpcomingWorkDeadlines(profileId: Long = getActiveProfileId()): List<ClientOrder> {
        return getClientOrders(profileId).filter {
            it.status.uppercase() != "COMPLETED"
        }
    }

    fun deleteClientOrder(orderId: Long): Int {
        return deleteWorkOrder(orderId)
    }

    fun insertClientOrder(order: ClientOrder): Long {
        val pId = if (order.profileId > 0) order.profileId else getActiveProfileId()
        val wo = WorkOrder(
            id = order.id,
            profileId = pId,
            title = order.title,
            clientName = order.clientName,
            totalPrice = order.amount.toDoubleOrNull() ?: 0.0,
            startDate = order.startDate,
            endDate = order.dueDate,
            status = order.status,
            notes = order.notes
        )
        return if (order.id > 0) {
            updateWorkOrder(wo)
            order.id
        } else {
            insertWorkOrder(wo)
        }
    }

    fun updateClientOrderStatus(orderId: Long, status: String) {
        updateWorkOrderStatus(orderId, status)
        try {
            val cv = ContentValues().apply { put("status", status) }
            writableDatabase.update("client_orders", cv, "id = ?", arrayOf(orderId.toString()))
        } catch (_: Exception) {}
    }

    fun getAccounts(profileId: Long = getActiveProfileId()): List<WalletBucketItem> = getAllWalletBuckets(profileId)

    fun completeOrderAndDeposit(
        orderId: Long,
        profileId: Long,
        accountId: Long,
        orderTitle: String,
        clientName: String,
        amount: Double
    ): Boolean {
        val db = writableDatabase
        db.beginTransaction()
        try {
            // 1. Update Order Status
            val orderCv = ContentValues().apply {
                put("status", "COMPLETED")
            }
            db.update("work_orders", orderCv, "id = ?", arrayOf(orderId.toString()))
            try {
                db.update("client_orders", orderCv, "id = ?", arrayOf(orderId.toString()))
            } catch (_: Exception) {}

            // 2. Fetch current account balance
            var currentBalance = 0.0
            var accountName = "Wallet"
            val bucketCursor = db.rawQuery("SELECT name, balance FROM wallet_buckets WHERE id = ?", arrayOf(accountId.toString()))
            if (bucketCursor.moveToFirst()) {
                accountName = bucketCursor.getString(0) ?: "Wallet"
                currentBalance = bucketCursor.getDouble(1)
            }
            bucketCursor.close()

            val newBalance = currentBalance + amount

            // 3. Update Account Balance
            val accCv = ContentValues().apply {
                put("balance", newBalance)
            }
            db.update("wallet_buckets", accCv, "id = ?", arrayOf(accountId.toString()))
            try {
                db.update("accounts", accCv, "id = ?", arrayOf(accountId.toString()))
            } catch (_: Exception) {}

            // 4. Insert Income Transaction
            val transCv = ContentValues().apply {
                put("profile_id", profileId)
                put("bucket_id", accountId)
                put("title", "Payment: $orderTitle")
                put("amount", amount)
                put("type", "INCOME")
                put("category", "Project Income")
                put("date", java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date()))
                put("notes", "Completed client order for $clientName")
                put("currency", "BDT")
            }
            db.insert("transactions", null, transCv)

            db.setTransactionSuccessful()
            workOrderUpdateFlow.tryEmit(Unit)
            transactionUpdateFlow.tryEmit(Unit)
            walletUpdateFlow.tryEmit(Unit)
            return true
        } catch (_: Exception) {
            return false
        } finally {
            if (db.inTransaction()) {
                db.endTransaction()
            }
        }
    }

    fun getCourses(profileId: Long = getActiveProfileId()): List<StudentSubject> {
        return getAllStudentSubjects(profileId)
    }

    // ==========================================
    // NOTES & CONTACTS
    // ==========================================
    fun getAllNotes(profileId: Long = getActiveProfileId()): List<NoteItem> {
        val list = mutableListOf<NoteItem>()
        try {
            val db = readableDatabase
            val cursor = db.rawQuery("SELECT * FROM notes WHERE profile_id = ? ORDER BY id DESC", arrayOf(profileId.toString()))
            cursor.use {
                while (it.moveToNext()) {
                    list.add(
                        NoteItem(
                            id = it.safeGetLong("id"),
                            title = it.safeGetString("title"),
                            content = it.safeGetString("content"),
                            category = it.safeGetString("category"),
                            colorHex = it.safeGetString("color_hex", "colorHex"),
                            updatedAt = it.safeGetString("updated_at", "updatedAt"),
                            profileId = it.safeGetLong("profile_id", "profileId", default = profileId)
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading notes for profile $profileId", e)
        }
        return list
    }

    fun insertNote(note: NoteItem): Long {
        val db = writableDatabase
        val pId = if (note.profileId > 0) note.profileId else getActiveProfileId()
        val cv = ContentValues().apply {
            put("title", note.title)
            put("content", note.content)
            put("category", note.category)
            put("color_hex", note.colorHex)
            put("updated_at", note.updatedAt)
            put("profile_id", pId)
        }
        return db.insertWithOnConflict("notes", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun updateNote(note: NoteItem): Int {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("title", note.title)
            put("content", note.content)
            put("category", note.category)
            put("color_hex", note.colorHex)
            put("updated_at", note.updatedAt)
        }
        return db.update("notes", cv, "id = ?", arrayOf(note.id.toString()))
    }

    fun deleteNote(id: Long): Int {
        val db = writableDatabase
        return db.delete("notes", "id = ?", arrayOf(id.toString()))
    }

    fun getAllContactsGroups(profileId: Long = getActiveProfileId()): List<ContactGroupItem> {
        val list = mutableListOf<ContactGroupItem>()
        try {
            val db = readableDatabase
            val cursor = db.rawQuery(
                "SELECT * FROM contacts_groups WHERE profile_id = ? ORDER BY id DESC",
                arrayOf(profileId.toString())
            )
            cursor.use {
                while (it.moveToNext()) {
                    list.add(
                        ContactGroupItem(
                            id = it.safeGetLong("id"),
                            profileId = it.safeGetLong("profile_id", "profileId", default = profileId),
                            name = it.safeGetString("name"),
                            type = it.safeGetString("type"),
                            platform = it.safeGetString("platform"),
                            targetLink = it.safeGetString("target_link", "targetLink"),
                            notes = it.safeGetString("notes"),
                            phoneNumber = it.safeGetString("phone_number", "phoneNumber"),
                            role = it.safeGetString("role", default = "Classmate"),
                            scope = it.safeGetString("scope", default = "SHARED")
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading contacts groups for profile $profileId", e)
        }
        return list
    }

    fun getContactsForPortal(isStudent: Boolean, roleFilter: String? = null, profileId: Long = getActiveProfileId()): List<ContactGroupItem> {
        val list = mutableListOf<ContactGroupItem>()
        try {
            val db = readableDatabase
            val scopeClause = if (isStudent) {
                "(scope = 'STUDENT_ONLY' OR scope = 'SHARED' OR scope = '')"
            } else {
                "(scope = 'WORK_ONLY' OR scope = 'SHARED' OR scope = '')"
            }

            val query: String
            val args: Array<String>
            if (!roleFilter.isNullOrBlank() && roleFilter != "ALL") {
                query = "SELECT * FROM contacts_groups WHERE profile_id = ? AND $scopeClause AND role = ? ORDER BY id DESC"
                args = arrayOf(profileId.toString(), roleFilter)
            } else {
                query = "SELECT * FROM contacts_groups WHERE profile_id = ? AND $scopeClause ORDER BY id DESC"
                args = arrayOf(profileId.toString())
            }

            val cursor = db.rawQuery(query, args)
            cursor.use {
                while (it.moveToNext()) {
                    list.add(
                        ContactGroupItem(
                            id = it.safeGetLong("id"),
                            profileId = it.safeGetLong("profile_id", "profileId", default = profileId),
                            name = it.safeGetString("name"),
                            type = it.safeGetString("type"),
                            platform = it.safeGetString("platform"),
                            targetLink = it.safeGetString("target_link", "targetLink"),
                            notes = it.safeGetString("notes"),
                            phoneNumber = it.safeGetString("phone_number", "phoneNumber"),
                            role = it.safeGetString("role", default = "Classmate"),
                            scope = it.safeGetString("scope", default = "SHARED")
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading contacts for portal (isStudent=$isStudent, profileId=$profileId)", e)
        }
        return list
    }

    fun insertContactGroup(item: ContactGroupItem): Long {
        val db = writableDatabase
        val pId = if (item.profileId > 0) item.profileId else getActiveProfileId()
        val cv = ContentValues().apply {
            put("profile_id", pId)
            put("name", item.name)
            put("type", item.type)
            put("platform", item.platform)
            put("target_link", item.targetLink)
            put("notes", item.notes)
            put("phone_number", item.phoneNumber)
            put("role", item.role)
            put("scope", item.scope)
        }
        val id = db.insertWithOnConflict("contacts_groups", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        directoryUpdateFlow.tryEmit(Unit)
        return id
    }

    fun updateContactGroup(item: ContactGroupItem): Int {
        val db = writableDatabase
        val pId = if (item.profileId > 0) item.profileId else getActiveProfileId()
        val cv = ContentValues().apply {
            put("profile_id", pId)
            put("name", item.name)
            put("type", item.type)
            put("platform", item.platform)
            put("target_link", item.targetLink)
            put("notes", item.notes)
            put("phone_number", item.phoneNumber)
            put("role", item.role)
            put("scope", item.scope)
        }
        val count = db.update("contacts_groups", cv, "id = ?", arrayOf(item.id.toString()))
        if (count > 0) directoryUpdateFlow.tryEmit(Unit)
        return count
    }

    fun deleteContactGroup(id: Long): Int {
        val db = writableDatabase
        val deleted = db.delete("contacts_groups", "id = ?", arrayOf(id.toString()))
        if (deleted > 0) directoryUpdateFlow.tryEmit(Unit)
        return deleted
    }

    fun deleteContactGroupItem(id: Long): Int = deleteContactGroup(id)

    // ==========================================
    // BACKUP & CLOUD EXPORT / IMPORT (JSON)
    // ==========================================
    fun exportDatabaseToJson(): String {
        val root = JSONObject()
        val db = readableDatabase

        val tables = listOf(
            "app_settings", "cards", "accounts", "transactions", "transaction_categories", "wallet_buckets", "subscriptions",
            "currency_rates", "tasks", "task_categories", "classes", "attendance", "attendance_records", "holiday_records",
            "student_subjects", "subject_materials", "subject_work_items", "work_orders", "notes", "contacts_groups",
            "dues_debts", "profiles", "class_types", "assessments", "assessment_categories"
        )

        for (table in tables) {
            val arr = JSONArray()
            val cursor = try { db.rawQuery("SELECT * FROM $table", null) } catch (_: Exception) { null }
            cursor?.use {
                val colCount = it.columnCount
                while (it.moveToNext()) {
                    val obj = JSONObject()
                    for (i in 0 until colCount) {
                        val colName = it.getColumnName(i)
                        when (it.getType(i)) {
                            Cursor.FIELD_TYPE_INTEGER -> obj.put(colName, it.getLong(i))
                            Cursor.FIELD_TYPE_FLOAT -> obj.put(colName, it.getDouble(i))
                            Cursor.FIELD_TYPE_STRING -> obj.put(colName, it.getString(i))
                            Cursor.FIELD_TYPE_NULL -> obj.put(colName, JSONObject.NULL)
                            else -> obj.put(colName, it.getString(i))
                        }
                    }
                    arr.put(obj)
                }
            }
            root.put(table, arr)
        }

        // Export duorhythm_prefs settings preferences
        try {
            val prefs = appContext.getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE)
            val prefsObj = JSONObject()
            for ((key, value) in prefs.all) {
                when (value) {
                    is Boolean -> prefsObj.put(key, value)
                    is Int -> prefsObj.put(key, value)
                    is Long -> prefsObj.put(key, value)
                    is Float -> prefsObj.put(key, value.toDouble())
                    is Double -> prefsObj.put(key, value)
                    is String -> prefsObj.put(key, value)
                    is Set<*> -> {
                        val arr = JSONArray()
                        value.forEach { if (it is String) arr.put(it) }
                        prefsObj.put(key, arr)
                    }
                }
            }
            // Explicitly ensure critical settings preferences are included
            if (!prefsObj.has("exam_reminder_lead_minutes")) {
                prefsObj.put("exam_reminder_lead_minutes", com.duorhythm.app.scheduler.AssessmentAlarmScheduler.getExamReminderLeadMinutes(appContext))
            }
            val defaultExamTime = com.duorhythm.app.scheduler.AssessmentAlarmScheduler.getDefaultExamReminderTime(appContext)
            if (defaultExamTime != null) {
                prefsObj.put("pref_default_exam_hour", defaultExamTime.first)
                prefsObj.put("pref_default_exam_minute", defaultExamTime.second)
            } else {
                prefsObj.put("pref_default_exam_hour", -1)
            }
            root.put("settings_preferences", prefsObj)
        } catch (_: Exception) {}

        // Export Base64 profile avatars
        val avatarsObj = JSONObject()
        try {
            val profiles = getAllProfiles()
            for (p in profiles) {
                val avatarFile = com.duorhythm.app.util.ProfileAvatarHelper.resolveAvatarFile(appContext, p.id, p.avatarUri)
                val b64 = if (avatarFile != null && avatarFile.exists()) com.duorhythm.app.util.ImageUtils.encodeFileToBase64(avatarFile) else null
                if (!b64.isNullOrBlank()) {
                    avatarsObj.put(p.id.toString(), b64)
                    avatarsObj.put("slot_${p.slotNumber}", b64)
                }
            }
        } catch (_: Exception) {}
        root.put("profile_avatars", avatarsObj)

        root.put("exported_at", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
        return root.toString(2)
    }

    fun exportFullDatabaseAsJson(): String = exportDatabaseToJson()

    fun importFullDatabaseFromJson(jsonString: String): Boolean = importDatabaseFromJson(jsonString)

    fun importDatabaseFromJson(jsonString: String): Boolean {
        return try {
            val root = JSONObject(jsonString)
            val db = writableDatabase
            // Ensure all lazy tables and columns exist prior to restore so fresh installs never drop rows
            ensureSubscriptionsTable()
            ensureAssessmentsTable()
            ensureAssessmentCategoriesTable()
            ensureClassTypesTable()
            ensureDuesDebtsTable(db)
            try {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS accounts (
                        id INTEGER PRIMARY KEY,
                        profile_id INTEGER DEFAULT 1,
                        name TEXT NOT NULL,
                        balance REAL DEFAULT 0.0
                    )"""
                )
            } catch (_: Exception) {}
            db.beginTransaction()
            try {
                val tables = listOf(
                    "app_settings", "cards", "accounts", "transactions", "transaction_categories", "wallet_buckets", "subscriptions",
                    "currency_rates", "tasks", "task_categories", "classes", "attendance", "attendance_records", "holiday_records",
                    "student_subjects", "subject_materials", "subject_work_items", "work_orders", "notes", "contacts_groups",
                    "dues_debts", "profiles", "class_types", "assessments", "assessment_categories"
                )
                for (table in tables) {
                    if (root.has(table)) {
                        try {
                            db.delete(table, null, null)
                        } catch (e: Exception) {
                            Log.e("DUO_DB_RESTORE", "Failed clearing table $table before restore", e)
                        }
                        val arr = root.getJSONArray(table)
                        for (i in 0 until arr.length()) {
                            val obj = arr.getJSONObject(i)
                            val cv = ContentValues()
                            val keys = obj.keys()
                            while (keys.hasNext()) {
                                val key = keys.next()
                                val value = obj.get(key)
                                if (value is Int || value is Long) {
                                    cv.put(key, (value as Number).toLong())
                                } else if (value is Double || value is Float) {
                                    cv.put(key, (value as Number).toDouble())
                                } else if (value is String) {
                                    cv.put(key, value)
                                } else if (value is Boolean) {
                                    cv.put(key, if (value) 1 else 0)
                                } else if (value == JSONObject.NULL) {
                                    cv.putNull(key)
                                }
                            }
                            try {
                                db.insertWithOnConflict(table, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                            } catch (e: Exception) {
                                Log.e("DUO_DB_RESTORE", "Failed inserting row into $table", e)
                            }
                        }
                    }
                }

                // Restore duorhythm_prefs settings preferences
                if (root.has("settings_preferences")) {
                    try {
                        val prefsObj = root.optJSONObject("settings_preferences")
                        if (prefsObj != null) {
                            val editor = appContext.getSharedPreferences("duorhythm_prefs", Context.MODE_PRIVATE).edit()
                            val keys = prefsObj.keys()
                            while (keys.hasNext()) {
                                val key = keys.next()
                                val value = prefsObj.get(key)
                                when (value) {
                                    is Boolean -> editor.putBoolean(key, value)
                                    is Int -> editor.putInt(key, value)
                                    is Long -> editor.putLong(key, value)
                                    is Double -> editor.putFloat(key, value.toFloat())
                                    is Float -> editor.putFloat(key, value)
                                    is String -> editor.putString(key, value)
                                    is JSONArray -> {
                                        val set = mutableSetOf<String>()
                                        for (idx in 0 until value.length()) {
                                            set.add(value.getString(idx))
                                        }
                                        editor.putStringSet(key, set)
                                    }
                                }
                            }
                            editor.apply()
                        }
                    } catch (_: Exception) {}
                }

                // Restore profile avatars from Base64
                if (root.has("profile_avatars")) {
                    try {
                        val avatarsObj = root.getJSONObject("profile_avatars")
                        val profiles = getAllProfiles()
                        for (p in profiles) {
                            var b64: String? = null
                            if (avatarsObj.has(p.id.toString())) {
                                b64 = avatarsObj.optString(p.id.toString())
                            } else if (avatarsObj.has("slot_${p.slotNumber}")) {
                                b64 = avatarsObj.optString("slot_${p.slotNumber}")
                            }

                            if (!b64.isNullOrBlank()) {
                                val destFile = java.io.File(appContext.filesDir, "avatar_profile_${p.id}.jpg")
                                if (com.duorhythm.app.util.ImageUtils.decodeBase64ToFile(b64, destFile)) {
                                    val updatedUri = android.net.Uri.fromFile(destFile).toString() + "?t=" + System.currentTimeMillis()
                                    val pCv = ContentValues().apply { put("avatarUri", updatedUri) }
                                    db.update("profiles", pCv, "id = ?", arrayOf(p.id.toString()))
                                }
                            }
                        }
                    } catch (_: Exception) {}
                }

                db.setTransactionSuccessful()
                true
            } finally {
                if (db.inTransaction()) {
                    db.endTransaction()
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }.also { success ->
            if (success) {
                reactivateAllAlarms(appContext)
                try {
                    com.duorhythm.app.data.local.pref.ProfileManager.invalidateCache()
                    val allProfiles = getAllProfiles()
                    val currentActiveId = com.duorhythm.app.data.local.pref.ProfileManager.getActiveProfileId(appContext)
                    val activeProfile = allProfiles.firstOrNull { it.id == currentActiveId } ?: allProfiles.firstOrNull()
                    if (activeProfile != null) {
                        com.duorhythm.app.data.local.pref.ProfileManager.setActiveProfileId(appContext, activeProfile.id)
                        com.duorhythm.app.data.local.pref.ProfileManager.syncUserProfile(appContext, activeProfile)
                    }
                    com.duorhythm.app.data.repository.ProfileRepository.refreshProfiles(appContext)
                } catch (_: Exception) {}
                taskUpdateFlow.tryEmit(Unit)
                timetableUpdateFlow.tryEmit(Unit)
                courseUpdateFlow.tryEmit(Unit)
                assessmentUpdateFlow.tryEmit(Unit)
                directoryUpdateFlow.tryEmit(Unit)
                workOrderUpdateFlow.tryEmit(Unit)
                transactionUpdateFlow.tryEmit(Unit)
                walletUpdateFlow.tryEmit(Unit)
                subscriptionUpdateFlow.tryEmit(Unit)
                duesUpdateFlow.tryEmit(Unit)
                attendanceRecordFlowTrigger.tryEmit(Unit)
                holidayFlowTrigger.tryEmit(Unit)
                try {
                    com.duorhythm.app.widget.WidgetSyncHelper.refreshAllWidgets(appContext)
                } catch (_: Exception) {}
            }
        }
    }

    fun executeTransfer(
        fromBucketId: Long,
        toBucketId: Long,
        amount: Double,
        date: String,
        currency: String = "BDT",
        note: String = "",
        title: String = ""
    ): Boolean {
        if (fromBucketId <= 0L || toBucketId <= 0L || fromBucketId == toBucketId || amount <= 0.0) {
            return false
        }
        val db = writableDatabase
        db.beginTransaction()
        try {
            val fromBucket = getWalletBucketById(fromBucketId) ?: return false
            val toBucket = getWalletBucketById(toBucketId) ?: return false
            if (fromBucket.profileId != toBucket.profileId) return false

            val debitTitle = if (title.isNotBlank()) title else "Transfer to ${toBucket.name}"
            val creditTitle = if (title.isNotBlank()) title else "Transfer from ${fromBucket.name}"

            val debitTx = TransactionItem(
                title = debitTitle,
                amount = amount,
                type = "EXPENSE",
                category = "Transfer",
                date = date,
                cardId = 0L,
                currency = currency,
                notes = note,
                bucketId = fromBucketId,
                profileId = fromBucket.profileId
            )
            val creditTx = TransactionItem(
                title = creditTitle,
                amount = amount,
                type = "INCOME",
                category = "Transfer",
                date = date,
                cardId = 0L,
                currency = currency,
                notes = note,
                bucketId = toBucketId,
                profileId = toBucket.profileId
            )

            insertTransaction(debitTx)
            insertTransaction(creditTx)

            db.setTransactionSuccessful()
            walletUpdateFlow.tryEmit(Unit)
            transactionUpdateFlow.tryEmit(Unit)
            return true
        } catch (e: Exception) {
            e.printStackTrace()
            return false
        } finally {
            if (db.inTransaction()) {
                db.endTransaction()
            }
        }
    }

    fun ensureDuesDebtsTable(db: SQLiteDatabase) {
        try {
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS dues_debts (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    profile_id INTEGER DEFAULT 1,
                    person_name TEXT NOT NULL DEFAULT '',
                    phone_or_contact TEXT DEFAULT '',
                    amount REAL NOT NULL DEFAULT 0.0,
                    due_date TEXT DEFAULT '',
                    type TEXT NOT NULL DEFAULT 'LENT',
                    status TEXT DEFAULT 'UNPAID',
                    notes TEXT DEFAULT '',
                    created_at TEXT DEFAULT '',
                    linked_bucket_id INTEGER DEFAULT 0,
                    linked_transaction_id INTEGER DEFAULT 0,
                    settlement_transaction_id INTEGER DEFAULT 0
                )"""
            )
            ensureColumnExists(db, "dues_debts", "profile_id", "INTEGER DEFAULT 1")
            ensureColumnExists(db, "dues_debts", "person_name", "TEXT DEFAULT ''")
            ensureColumnExists(db, "dues_debts", "phone_or_contact", "TEXT DEFAULT ''")
            ensureColumnExists(db, "dues_debts", "amount", "REAL DEFAULT 0.0")
            ensureColumnExists(db, "dues_debts", "due_date", "TEXT DEFAULT ''")
            ensureColumnExists(db, "dues_debts", "type", "TEXT DEFAULT 'LENT'")
            ensureColumnExists(db, "dues_debts", "status", "TEXT DEFAULT 'UNPAID'")
            ensureColumnExists(db, "dues_debts", "notes", "TEXT DEFAULT ''")
            ensureColumnExists(db, "dues_debts", "created_at", "TEXT DEFAULT ''")
            ensureColumnExists(db, "dues_debts", "linked_bucket_id", "INTEGER DEFAULT 0")
            ensureColumnExists(db, "dues_debts", "linked_transaction_id", "INTEGER DEFAULT 0")
            ensureColumnExists(db, "dues_debts", "settlement_transaction_id", "INTEGER DEFAULT 0")
        } catch (e: Exception) {
            Log.e("DUO_DB_MIGRATION", "Failed ensuring dues_debts schema", e)
        }
    }

    fun getTransactionById(txId: Long): TransactionItem? {
        if (txId <= 0L) return null
        return try {
            val db = readableDatabase
            val cursor = db.rawQuery("SELECT * FROM transactions WHERE id = ? LIMIT 1", arrayOf(txId.toString()))
            cursor.use {
                if (it.moveToFirst()) {
                    TransactionItem(
                        id = it.safeGetLong("id", default = txId),
                        profileId = it.safeGetLong("profile_id", "profileId", default = 1L),
                        title = it.safeGetString("title"),
                        amount = it.safeGetDouble("amount"),
                        type = it.safeGetString("type", default = "EXPENSE"),
                        category = it.safeGetString("category", default = "General"),
                        date = it.safeGetString("date"),
                        cardId = it.safeGetLong("card_id", "cardId"),
                        currency = it.safeGetString("currency", default = "BDT"),
                        notes = it.safeGetString("notes"),
                        bucketId = it.safeGetLong("bucket_id", "bucketId")
                    )
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun insertDueDebt(item: DueDebtItem): Long {
        val db = writableDatabase
        ensureDuesDebtsTable(db)
        val pId = if (item.profileId > 0) item.profileId else getActiveProfileId()
        val cv = ContentValues().apply {
            put("person_name", item.personName.trim())
            put("phone_or_contact", item.phoneOrContact.trim())
            put("amount", item.amount)
            put("due_date", item.dueDate.trim())
            put("type", item.type)
            put("status", item.status)
            put("notes", item.notes.trim())
            put("created_at", if (item.createdAt.isNotBlank()) item.createdAt else SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()))
            put("profile_id", pId)
            put("linked_bucket_id", item.linkedBucketId)
            put("linked_transaction_id", item.linkedTransactionId)
            put("settlement_transaction_id", item.settlementTransactionId)
        }
        val id = try {
            db.insertOrThrow("dues_debts", null, cv)
        } catch (e: Exception) {
            Log.e("DUO_DB_WRITE", "Failed inserting due debt", e)
            -1L
        }
        if (id > 0L) duesUpdateFlow.tryEmit(Unit)
        return id
    }

    fun insertDueDebtWithWalletSync(
        item: DueDebtItem,
        syncWallet: Boolean,
        bucketId: Long,
        currency: String = "BDT"
    ): Long {
        val db = writableDatabase
        ensureDuesDebtsTable(db)
        val pId = if (item.profileId > 0L) item.profileId else getActiveProfileId()
        val createdDate = if (item.createdAt.isNotBlank()) item.createdAt else SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        var committedId = -1L
        var walletTouched = false

        db.beginTransaction()
        try {
            var linkedTxId = 0L
            var linkedBId = 0L
            if (syncWallet && bucketId > 0L) {
                val tx = TransactionItem(
                    profileId = pId,
                    title = if (item.type.equals("LENT", ignoreCase = true)) {
                        "Lent to ${item.personName.trim()}"
                    } else {
                        "Borrowed from ${item.personName.trim()}"
                    },
                    amount = item.amount,
                    type = if (item.type.equals("LENT", ignoreCase = true)) "EXPENSE" else "INCOME",
                    category = "Transfer",
                    date = createdDate,
                    currency = currency,
                    notes = item.notes.trim(),
                    bucketId = bucketId
                )
                linkedTxId = insertTransactionInternal(db, tx)
                if (linkedTxId <= 0L) {
                    throw IllegalStateException("Failed inserting linked wallet transaction")
                }
                linkedBId = bucketId
                walletTouched = true
            }

            val cv = ContentValues().apply {
                put("person_name", item.personName.trim())
                put("phone_or_contact", item.phoneOrContact.trim())
                put("amount", item.amount)
                put("due_date", item.dueDate.trim())
                put("type", item.type)
                put("status", item.status)
                put("notes", item.notes.trim())
                put("created_at", createdDate)
                put("profile_id", pId)
                put("linked_bucket_id", linkedBId)
                put("linked_transaction_id", linkedTxId)
                put("settlement_transaction_id", 0L)
            }
            val rowId = db.insertOrThrow("dues_debts", null, cv)
            if (rowId <= 0L) {
                throw IllegalStateException("Failed inserting due_debt row")
            }
            db.setTransactionSuccessful()
            committedId = rowId
        } catch (e: Exception) {
            Log.e("DUO_DB_WRITE", "insertDueDebtWithWalletSync rolled back", e)
            committedId = -1L
        } finally {
            if (db.inTransaction()) {
                db.endTransaction()
            }
        }

        if (committedId > 0L) {
            duesUpdateFlow.tryEmit(Unit)
            if (walletTouched) {
                transactionUpdateFlow.tryEmit(Unit)
                walletUpdateFlow.tryEmit(Unit)
            }
        }
        return committedId
    }

    fun updateDueDebt(item: DueDebtItem): Boolean {
        val db = writableDatabase
        ensureDuesDebtsTable(db)
        val cv = ContentValues().apply {
            put("person_name", item.personName.trim())
            put("phone_or_contact", item.phoneOrContact.trim())
            put("amount", item.amount)
            put("due_date", item.dueDate.trim())
            put("type", item.type)
            put("status", item.status)
            put("notes", item.notes.trim())
            put("linked_bucket_id", item.linkedBucketId)
            put("linked_transaction_id", item.linkedTransactionId)
            put("settlement_transaction_id", item.settlementTransactionId)
        }
        val updated = db.update("dues_debts", cv, "id = ?", arrayOf(item.id.toString())) > 0
        if (updated) duesUpdateFlow.tryEmit(Unit)
        return updated
    }

    fun updateDueDebtWithWalletSync(
        existing: DueDebtItem,
        updated: DueDebtItem,
        syncWallet: Boolean,
        bucketId: Long,
        currency: String = "BDT"
    ): Boolean {
        val db = writableDatabase
        ensureDuesDebtsTable(db)
        val pId = if (existing.profileId > 0L) existing.profileId else getActiveProfileId()
        var committed = false
        var walletTouched = false

        db.beginTransaction()
        try {
            if (existing.status.equals("SETTLED", ignoreCase = true)) {
                val cvMeta = ContentValues().apply {
                    put("person_name", updated.personName.trim())
                    put("phone_or_contact", updated.phoneOrContact.trim())
                    put("notes", updated.notes.trim())
                }
                val rows = db.update("dues_debts", cvMeta, "id = ?", arrayOf(existing.id.toString()))
                if (rows <= 0) {
                    throw IllegalStateException("No settled dues_debts row updated for id=${existing.id}")
                }
                db.setTransactionSuccessful()
                committed = true
            } else {
                var nextLinkedTxId = existing.linkedTransactionId
                var nextLinkedBucketId = existing.linkedBucketId
                val oldTxId = existing.linkedTransactionId
                val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                val newTxType = if (updated.type.equals("LENT", ignoreCase = true)) "EXPENSE" else "INCOME"
                val newTxTitle = if (updated.type.equals("LENT", ignoreCase = true)) {
                    "Lent to ${updated.personName.trim()}"
                } else {
                    "Borrowed from ${updated.personName.trim()}"
                }

                if (oldTxId > 0L && syncWallet && bucketId > 0L) {
                    val oldTx = getTransactionById(oldTxId)
                    if (oldTx != null) {
                        updateTransactionInternal(
                            db,
                            oldTx.copy(
                                title = newTxTitle,
                                amount = updated.amount,
                                type = newTxType,
                                bucketId = bucketId,
                                notes = updated.notes.trim()
                            )
                        )
                        nextLinkedTxId = oldTxId
                        nextLinkedBucketId = bucketId
                    } else {
                        val insertedTxId = insertTransactionInternal(
                            db,
                            TransactionItem(
                                profileId = pId,
                                title = newTxTitle,
                                amount = updated.amount,
                                type = newTxType,
                                category = "Transfer",
                                date = if (existing.createdAt.isNotBlank()) existing.createdAt else today,
                                currency = currency,
                                notes = updated.notes.trim(),
                                bucketId = bucketId
                            )
                        )
                        if (insertedTxId <= 0L) throw IllegalStateException("Failed inserting replacement wallet transaction")
                        nextLinkedTxId = insertedTxId
                        nextLinkedBucketId = bucketId
                    }
                    walletTouched = true
                } else if (oldTxId <= 0L && syncWallet && bucketId > 0L) {
                    val insertedTxId = insertTransactionInternal(
                        db,
                        TransactionItem(
                            profileId = pId,
                            title = newTxTitle,
                            amount = updated.amount,
                            type = newTxType,
                            category = "Transfer",
                            date = if (existing.createdAt.isNotBlank()) existing.createdAt else today,
                            currency = currency,
                            notes = updated.notes.trim(),
                            bucketId = bucketId
                        )
                    )
                    if (insertedTxId <= 0L) throw IllegalStateException("Failed inserting new linked wallet transaction")
                    nextLinkedTxId = insertedTxId
                    nextLinkedBucketId = bucketId
                    walletTouched = true
                } else if (oldTxId > 0L && !syncWallet) {
                    deleteTransactionInternal(db, oldTxId)
                    nextLinkedTxId = 0L
                    nextLinkedBucketId = 0L
                    walletTouched = true
                }

                val cv = ContentValues().apply {
                    put("person_name", updated.personName.trim())
                    put("phone_or_contact", updated.phoneOrContact.trim())
                    put("amount", updated.amount)
                    put("due_date", updated.dueDate.trim())
                    put("type", updated.type)
                    put("status", existing.status)
                    put("notes", updated.notes.trim())
                    put("linked_bucket_id", nextLinkedBucketId)
                    put("linked_transaction_id", nextLinkedTxId)
                }
                val rows = db.update("dues_debts", cv, "id = ?", arrayOf(existing.id.toString()))
                if (rows <= 0) {
                    throw IllegalStateException("No dues_debts row updated for id=${existing.id}")
                }
                db.setTransactionSuccessful()
                committed = true
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_WRITE", "updateDueDebtWithWalletSync rolled back", e)
            committed = false
        } finally {
            if (db.inTransaction()) {
                db.endTransaction()
            }
        }

        if (committed) {
            duesUpdateFlow.tryEmit(Unit)
            if (walletTouched) {
                transactionUpdateFlow.tryEmit(Unit)
                walletUpdateFlow.tryEmit(Unit)
            }
        }
        return committed
    }

    fun deleteDueDebt(id: Long, revertWalletTx: Boolean = true): Boolean {
        try {
            com.duorhythm.app.scheduler.DueDebtAlarmScheduler.cancelDueDebtAlarm(appContext, id)
        } catch (_: Exception) {}
        val db = writableDatabase
        ensureDuesDebtsTable(db)
        var committed = false
        var walletTouched = false

        db.beginTransaction()
        try {
            val existing = getDueDebtById(id)
            if (revertWalletTx && existing != null) {
                if (existing.linkedTransactionId > 0L) {
                    if (deleteTransactionInternal(db, existing.linkedTransactionId) > 0) {
                        walletTouched = true
                    }
                }
                if (existing.settlementTransactionId > 0L && existing.settlementTransactionId != existing.linkedTransactionId) {
                    if (deleteTransactionInternal(db, existing.settlementTransactionId) > 0) {
                        walletTouched = true
                    }
                }
            }
            val deleted = db.delete("dues_debts", "id = ?", arrayOf(id.toString())) > 0
            if (deleted) {
                db.setTransactionSuccessful()
                committed = true
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_WRITE", "deleteDueDebt rolled back", e)
            committed = false
        } finally {
            if (db.inTransaction()) {
                db.endTransaction()
            }
        }

        if (committed) {
            duesUpdateFlow.tryEmit(Unit)
            if (walletTouched) {
                transactionUpdateFlow.tryEmit(Unit)
                walletUpdateFlow.tryEmit(Unit)
            }
        }
        return committed
    }

    fun getAllDuesDebts(profileId: Long = getActiveProfileId()): List<DueDebtItem> {
        val list = mutableListOf<DueDebtItem>()
        val db = writableDatabase
        ensureDuesDebtsTable(db)
        try {
            val cursor = db.rawQuery("SELECT * FROM dues_debts WHERE profile_id = ? ORDER BY status ASC, id DESC", arrayOf(profileId.toString()))
            cursor.use {
                while (it.moveToNext()) {
                    list.add(
                        DueDebtItem(
                            id = it.safeGetLong("id"),
                            personName = it.safeGetString("person_name", "personName"),
                            phoneOrContact = it.safeGetString("phone_or_contact", "phoneOrContact"),
                            amount = it.safeGetDouble("amount"),
                            dueDate = it.safeGetString("due_date", "dueDate"),
                            type = it.safeGetString("type"),
                            status = it.safeGetString("status"),
                            notes = it.safeGetString("notes"),
                            createdAt = it.safeGetString("created_at", "createdAt"),
                            profileId = it.safeGetLong("profile_id", "profileId", default = profileId),
                            linkedBucketId = it.safeGetLong("linked_bucket_id", "linkedBucketId", default = 0L),
                            linkedTransactionId = it.safeGetLong("linked_transaction_id", "linkedTransactionId", default = 0L),
                            settlementTransactionId = it.safeGetLong("settlement_transaction_id", "settlementTransactionId", default = 0L)
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading dues debts for profile $profileId", e)
        }
        return list
    }

    fun getDueDebtById(id: Long): DueDebtItem? {
        val db = writableDatabase
        ensureDuesDebtsTable(db)
        try {
            val cursor = db.rawQuery("SELECT * FROM dues_debts WHERE id = ?", arrayOf(id.toString()))
            cursor.use {
                if (it.moveToFirst()) {
                    return DueDebtItem(
                        id = it.safeGetLong("id", default = id),
                        personName = it.safeGetString("person_name", "personName"),
                        phoneOrContact = it.safeGetString("phone_or_contact", "phoneOrContact"),
                        amount = it.safeGetDouble("amount"),
                        dueDate = it.safeGetString("due_date", "dueDate"),
                        type = it.safeGetString("type"),
                        status = it.safeGetString("status"),
                        notes = it.safeGetString("notes"),
                        createdAt = it.safeGetString("created_at", "createdAt"),
                        profileId = it.safeGetLong("profile_id", "profileId", default = 1L),
                        linkedBucketId = it.safeGetLong("linked_bucket_id", "linkedBucketId", default = 0L),
                        linkedTransactionId = it.safeGetLong("linked_transaction_id", "linkedTransactionId", default = 0L),
                        settlementTransactionId = it.safeGetLong("settlement_transaction_id", "settlementTransactionId", default = 0L)
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading due debt $id", e)
        }
        return null
    }

    fun getDuesDebts(profileId: Long = getActiveProfileId()): List<DueDebtItem> = getAllDuesDebts(profileId)

    fun settleDueDebt(
        id: Long,
        bucketId: Long? = null,
        recordTransaction: Boolean = false,
        note: String = "",
        currency: String = "BDT"
    ): Boolean {
        val db = writableDatabase
        ensureDuesDebtsTable(db)
        var committed = false
        var walletTouched = false

        db.beginTransaction()
        try {
            val item = getDueDebtById(id) ?: return false
            var settleTxId = 0L
            if (recordTransaction && bucketId != null && bucketId > 0) {
                val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                val tx = if (item.type == "LENT") {
                    // Money was lent to them, now received back -> INCOME into bucket
                    TransactionItem(
                        title = "Due Settled: ${item.personName}",
                        amount = item.amount,
                        type = "INCOME",
                        category = "Transfer",
                        date = today,
                        currency = currency,
                        notes = if (note.isNotBlank()) note else "Settled lent due from ${item.personName}",
                        bucketId = bucketId,
                        profileId = item.profileId
                    )
                } else {
                    // Money was borrowed from them, now paid back -> EXPENSE from bucket
                    TransactionItem(
                        title = "Debt Paid: ${item.personName}",
                        amount = item.amount,
                        type = "EXPENSE",
                        category = "Bills",
                        date = today,
                        currency = currency,
                        notes = if (note.isNotBlank()) note else "Paid borrowed debt to ${item.personName}",
                        bucketId = bucketId,
                        profileId = item.profileId
                    )
                }
                settleTxId = insertTransactionInternal(db, tx)
                if (settleTxId <= 0L) {
                    throw IllegalStateException("Failed inserting settlement wallet transaction")
                }
                walletTouched = true
            }

            val cv = ContentValues().apply {
                put("status", "SETTLED")
                if (settleTxId > 0L) {
                    put("settlement_transaction_id", settleTxId)
                }
            }
            val updated = db.update("dues_debts", cv, "id = ?", arrayOf(id.toString()))
            if (updated <= 0) {
                throw IllegalStateException("Failed updating dues_debts row $id to SETTLED")
            }

            db.setTransactionSuccessful()
            committed = true
        } catch (e: Exception) {
            Log.e("DUO_DB_WRITE", "settleDueDebt rolled back", e)
            committed = false
        } finally {
            if (db.inTransaction()) {
                db.endTransaction()
            }
        }

        if (committed) {
            duesUpdateFlow.tryEmit(Unit)
            if (walletTouched) {
                transactionUpdateFlow.tryEmit(Unit)
                walletUpdateFlow.tryEmit(Unit)
            }
        }
        return committed
    }

    fun getDuesDebtsSummary(profileId: Long = getActiveProfileId()): Pair<Double, Double> {
        val db = readableDatabase
        ensureDuesDebtsTable(db)
        var totalLentUnpaid = 0.0
        var totalBorrowedUnpaid = 0.0
        try {
            val cursorLent = db.rawQuery("SELECT SUM(amount) FROM dues_debts WHERE type = 'LENT' AND status = 'UNPAID' AND profile_id = ?", arrayOf(profileId.toString()))
            cursorLent.use {
                if (it.moveToFirst() && !it.isNull(0)) totalLentUnpaid = it.getDouble(0)
            }
            val cursorBorrowed = db.rawQuery("SELECT SUM(amount) FROM dues_debts WHERE type = 'BORROWED' AND status = 'UNPAID' AND profile_id = ?", arrayOf(profileId.toString()))
            cursorBorrowed.use {
                if (it.moveToFirst() && !it.isNull(0)) totalBorrowedUnpaid = it.getDouble(0)
            }
        } catch (e: Exception) {
            Log.e("DUO_DB_READ", "Failed reading dues debts summary for profile $profileId", e)
        }
        return Pair(totalLentUnpaid, totalBorrowedUnpaid)
    }
}
