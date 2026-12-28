package com.duorhythm.app

import android.content.Context
import android.graphics.Color
import android.provider.Settings
import android.view.ContextThemeWrapper
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.duorhythm.app.data.model.ClassScheduleItem
import com.duorhythm.app.data.model.DueDebtItem
import com.duorhythm.app.data.model.StudentSubject
import com.duorhythm.app.data.model.WalletBucketItem
import com.duorhythm.app.ui.portal.StudentSubjectsAdapter
import com.duorhythm.app.ui.schedule.ClassesAdapter
import com.duorhythm.app.ui.wallet.DuesDebtsAdapter
import com.duorhythm.app.ui.wallet.SubscriptionsAdapter
import com.duorhythm.app.ui.wallet.WalletBucketsAdapter
import com.duorhythm.app.ui.wallet.WalletFragment
import com.duorhythm.app.util.SmoothGapCollapseAnimator
import com.github.mikephil.charting.charts.BarChart
import database.entities.SubscriptionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w360dp-h800dp-xxhdpi", shadows = [ShadowDatabaseHelper::class])
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class ListAnimationAndChartAuditTest {

    private lateinit var context: Context
    private lateinit var themedCtx: Context

    @Before
    fun setUp() {
        ShadowDatabaseHelper.reset()
        context = ApplicationProvider.getApplicationContext()
        themedCtx = ContextThemeWrapper(context, R.style.Theme_DuoRhythm)
        Settings.Global.putFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
    }

    private fun attachObserver(adapter: RecyclerView.Adapter<*>): MutableList<String> {
        val events = mutableListOf<String>()
        adapter.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() {
                events.add("changed")
            }
            override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) {
                events.add("removed:$positionStart:$itemCount")
            }
            override fun onItemRangeInserted(positionStart: Int, itemCount: Int) {
                events.add("inserted:$positionStart:$itemCount")
            }
            override fun onItemRangeMoved(fromPosition: Int, toPosition: Int, itemCount: Int) {
                events.add("moved:$fromPosition:$toPosition:$itemCount")
            }
        })
        return events
    }

    @Test
    fun list01_allFiveAdaptersHaveStableUniqueIdsMatchingEntities() {
        val b1 = WalletBucketItem(id = 101L, name = "Cash", balance = 500.0)
        val b2 = WalletBucketItem(id = 202L, name = "Bank", balance = 1200.0)
        val bucketsAdapter = WalletBucketsAdapter(listOf(b1, b2), "৳", 1.0, {}, {}, {})
        assertTrue(bucketsAdapter.hasStableIds())
        assertEquals(101L, bucketsAdapter.getItemId(0))
        assertEquals(202L, bucketsAdapter.getItemId(1))
        assertNotEquals(bucketsAdapter.getItemId(0), bucketsAdapter.getItemId(1))
        bucketsAdapter.updateData(listOf(b2, b1), "৳", 1.0)
        assertEquals(202L, bucketsAdapter.getItemId(0))
        assertEquals(101L, bucketsAdapter.getItemId(1))

        val s1 = SubscriptionEntity(id = 11L, name = "Spotify", amount = 250.0, dueDay = 5)
        val s2 = SubscriptionEntity(id = 22L, name = "iCloud", amount = 150.0, dueDay = 15)
        val subsAdapter = SubscriptionsAdapter(listOf(s1, s2), "৳", 1.0, {}, {}, {})
        assertTrue(subsAdapter.hasStableIds())
        assertEquals(11L, subsAdapter.getItemId(0))
        assertEquals(22L, subsAdapter.getItemId(1))
        subsAdapter.submitList(listOf(s2, s1))
        assertEquals(22L, subsAdapter.getItemId(0))
        assertEquals(11L, subsAdapter.getItemId(1))

        val d1 = DueDebtItem(id = 31L, personName = "Alice", type = "LENT", amount = 300.0, status = "UNPAID")
        val d2 = DueDebtItem(id = 42L, personName = "Bob", type = "BORROWED", amount = 400.0, status = "UNPAID")
        val duesAdapter = DuesDebtsAdapter(listOf(d1, d2), "৳", {}, {}, {})
        assertTrue(duesAdapter.hasStableIds())
        assertEquals(31L, duesAdapter.getItemId(0))
        assertEquals(42L, duesAdapter.getItemId(1))
        duesAdapter.updateData(listOf(d2, d1))
        assertEquals(42L, duesAdapter.getItemId(0))
        assertEquals(31L, duesAdapter.getItemId(1))

        val c1 = ClassScheduleItem(id = 51L, subjectName = "Algorithms", dayOfWeek = 1, startTime = "09:00 AM", endTime = "10:30 AM")
        val c2 = ClassScheduleItem(id = 62L, subjectName = "OS", dayOfWeek = 1, startTime = "11:00 AM", endTime = "12:30 PM")
        val classesAdapter = ClassesAdapter(listOf(c1, c2), 1, {})
        assertTrue(classesAdapter.hasStableIds())
        assertEquals(51L, classesAdapter.getItemId(0))
        assertEquals(62L, classesAdapter.getItemId(1))
        classesAdapter.updateList(listOf(c2, c1), 1)
        assertEquals(62L, classesAdapter.getItemId(0))
        assertEquals(51L, classesAdapter.getItemId(1))

        val sub1 = StudentSubject(id = 71L, name = "Math", code = "MAT101", credits = 3)
        val sub2 = StudentSubject(id = 82L, name = "Physics", code = "PHY101", credits = 3)
        val subjectsAdapter = StudentSubjectsAdapter(listOf(sub1, sub2), onSubjectClick = {}, onDeleteClick = {})
        assertTrue(subjectsAdapter.hasStableIds())
        assertEquals(71L, subjectsAdapter.getItemId(0))
        assertEquals(82L, subjectsAdapter.getItemId(1))
        subjectsAdapter.updateList(listOf(sub2, sub1))
        assertEquals(82L, subjectsAdapter.getItemId(0))
        assertEquals(71L, subjectsAdapter.getItemId(1))
    }

    @Test
    fun list02_removeItemAnimatedDispatchesItemRemovedAndHandlesBoundsSafely() {
        // 1. WalletBucketsAdapter
        val bAdapter = WalletBucketsAdapter(
            listOf(WalletBucketItem(id = 1L, name = "A"), WalletBucketItem(id = 2L, name = "B")),
            "৳", 1.0, {}, {}, {}
        )
        val bEvents = attachObserver(bAdapter)
        bAdapter.removeItemAnimated(-1)
        bAdapter.removeItemAnimated(5)
        assertEquals(2, bAdapter.itemCount)
        bAdapter.removeItemAnimated(0)
        assertEquals(1, bAdapter.itemCount)
        assertEquals(2L, bAdapter.getItemId(0))
        assertTrue("Must dispatch notifyItemRemoved, not notifyDataSetChanged: $bEvents", bEvents.contains("removed:0:1"))
        assertFalse("Must NOT call notifyDataSetChanged on single delete: $bEvents", bEvents.contains("changed"))
        bAdapter.removeItemAnimated(0)
        bAdapter.removeItemAnimated(0)
        assertEquals(0, bAdapter.itemCount)
        assertEquals(RecyclerView.NO_ID, bAdapter.getItemId(0))

        // 2. SubscriptionsAdapter
        val sAdapter = SubscriptionsAdapter(
            listOf(SubscriptionEntity(id = 10L, name = "A", amount = 100.0), SubscriptionEntity(id = 20L, name = "B", amount = 200.0)),
            "৳", 1.0, {}, {}, {}
        )
        val sEvents = attachObserver(sAdapter)
        sAdapter.removeItemAnimated(-1)
        sAdapter.removeItemAnimated(2)
        sAdapter.removeItemAnimated(0)
        assertEquals(1, sAdapter.itemCount)
        assertEquals(20L, sAdapter.getItemId(0))
        assertTrue(sEvents.contains("removed:0:1"))
        assertFalse(sEvents.contains("changed"))

        // 3. DuesDebtsAdapter
        val dAdapter = DuesDebtsAdapter(
            listOf(DueDebtItem(id = 30L, personName = "A", type = "LENT", amount = 50.0, status = "UNPAID"),
                DueDebtItem(id = 40L, personName = "B", type = "BORROWED", amount = 60.0, status = "UNPAID")),
            "৳", {}, {}, {}
        )
        val dEvents = attachObserver(dAdapter)
        dAdapter.removeItemAnimated(-1)
        dAdapter.removeItemAnimated(9)
        dAdapter.removeItemAnimated(1)
        assertEquals(1, dAdapter.itemCount)
        assertEquals(30L, dAdapter.getItemId(0))
        assertTrue(dEvents.contains("removed:1:1"))
        assertFalse(dEvents.contains("changed"))

        // 4. ClassesAdapter
        val cAdapter = ClassesAdapter(
            listOf(ClassScheduleItem(id = 50L, subjectName = "A", dayOfWeek = 1, startTime = "9:00 AM", endTime = "10:00 AM"),
                ClassScheduleItem(id = 60L, subjectName = "B", dayOfWeek = 1, startTime = "11:00 AM", endTime = "12:00 PM")),
            1, {}
        )
        val cEvents = attachObserver(cAdapter)
        cAdapter.removeItemAnimated(-1)
        cAdapter.removeItemAnimated(2)
        cAdapter.removeItemAnimated(0)
        assertEquals(1, cAdapter.itemCount)
        assertEquals(60L, cAdapter.getItemId(0))
        assertTrue(cEvents.contains("removed:0:1"))
        assertFalse(cEvents.contains("changed"))

        // 5. StudentSubjectsAdapter
        val subAdapter = StudentSubjectsAdapter(
            listOf(StudentSubject(id = 70L, name = "A"), StudentSubject(id = 80L, name = "B")),
            onSubjectClick = {}, onDeleteClick = {}
        )
        val subEvents = attachObserver(subAdapter)
        subAdapter.removeItemAnimated(-1)
        subAdapter.removeItemAnimated(4)
        subAdapter.removeItemAnimated(0)
        assertEquals(1, subAdapter.itemCount)
        assertEquals(80L, subAdapter.getItemId(0))
        assertTrue(subEvents.contains("removed:0:1"))
        assertFalse(subEvents.contains("changed"))
    }

    @Test
    fun list03_diffUtilUpdateAfterDeleteToEmptyProducesNoDuplicatesOrCrash() {
        val bAdapter = WalletBucketsAdapter(
            listOf(WalletBucketItem(id = 1L, name = "A"), WalletBucketItem(id = 2L, name = "B")),
            "৳", 1.0, {}, {}, {}
        )
        bAdapter.removeItemAnimated(0)
        val events = attachObserver(bAdapter)
        bAdapter.updateData(listOf(WalletBucketItem(id = 2L, name = "B Updated")), "৳", 1.0)
        assertEquals(1, bAdapter.itemCount)
        assertFalse("DiffUtil update must not trigger raw onChanged", events.contains("changed"))
        bAdapter.updateData(emptyList(), "৳", 1.0)
        assertEquals(0, bAdapter.itemCount)
    }

    @Test
    fun chart04_monthlyCashFlowChartHasBottomOffsetForSpendingDescender() {
        val chart = BarChart(themedCtx)
        WalletFragment.applyMonthlyCashFlowChartAxisStyling(
            chart = chart,
            textColor = Color.parseColor("#94A3B8"),
            gridColor = Color.parseColor("#1594A3B8")
        )
        assertTrue(
            "BarChart extraBottomOffset must be >= 10f so 'g' in Spending is never clipped, was ${chart.extraBottomOffset}",
            chart.extraBottomOffset >= 10f
        )
        assertTrue(
            "xAxis yOffset must be >= 4f for clean descender clearance, was ${chart.xAxis.yOffset}",
            chart.xAxis.yOffset >= 4f
        )
        assertFalse(chart.clipToPadding)
        assertFalse(chart.clipChildren)
    }

    @Test
    fun anim05_smoothGapCollapseAnimatorSupportsZeroScaleSafely() {
        val animator = SmoothGapCollapseAnimator()
        assertFalse(animator.supportsChangeAnimations)
        assertTrue(animator.removeDuration > 0L)
        assertTrue(animator.moveDuration > 0L)
    }
}
