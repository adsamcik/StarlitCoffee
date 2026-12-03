package com.adsamcik.starlitcoffee.ui.component

import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeBagEntity
import com.adsamcik.starlitcoffee.util.CoffeeBagInsights
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BagCardPresentationTest {

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `missing roast date prioritizes freshness warning and action`() {
        val bag = bag(
            roastDate = null,
            weightG = 250f,
            initialWeightG = 250f,
        )

        val summary = buildBagCardSummary(
            bag = bag,
            freshness = CoffeeBagInsights.freshnessInsight(
                roastDateMillis = bag.roastDate,
                nowMillis = NOW,
            ),
        )

        assertEquals(R.string.action_inventory_add_roast_date, summary.primaryActionRes)
        assertEquals(ChipEmphasis.WARNING, summary.freshnessEmphasis)
        assertEquals(R.string.msg_inventory_missing_roast, summary.warningRes)
        assertEquals(R.string.label_inventory_full_bag, summary.stockSupportingRes)
    }

    @Test
    fun `low stock highlights the bag and keeps compact stock math`() {
        val bag = bag(
            status = "OPEN",
            roastDate = NOW - DAYS * 10,
            weightG = 18f,
            initialWeightG = 250f,
        )

        val summary = buildBagCardSummary(
            bag = bag,
            freshness = CoffeeBagInsights.freshnessInsight(
                roastDateMillis = bag.roastDate,
                nowMillis = NOW,
            ),
        )

        assertEquals(R.string.action_inventory_review_bag, summary.primaryActionRes)
        assertEquals(ChipEmphasis.CRITICAL, summary.stockEmphasis)
        assertEquals(R.string.msg_inventory_low_coffee, summary.warningRes)
        assertEquals(R.string.format_inventory_stock_fraction, summary.stockSupportingRes)
        assertEquals(18f / 250f, summary.stockProgress ?: error("Missing stock progress"), 0.0001f)
    }

    @Test
    fun `missing weight asks the user to add it before tracking stock`() {
        val bag = bag(
            roastDate = NOW - DAYS * 12,
            weightG = null,
            initialWeightG = null,
        )

        val summary = buildBagCardSummary(
            bag = bag,
            freshness = CoffeeBagInsights.freshnessInsight(
                roastDateMillis = bag.roastDate,
                nowMillis = NOW,
            ),
        )

        assertEquals(R.string.action_add_weight_tracking, summary.primaryActionRes)
        assertEquals(R.string.msg_inventory_add_weight, summary.stockSupportingRes)
        assertNull(summary.stockProgress)
        assertEquals(R.string.msg_inventory_add_weight, summary.warningRes)
    }

    @Test
    fun `missing roast date and weight collapse into one follow-up action`() {
        val bag = bag(
            roastDate = null,
            weightG = null,
            initialWeightG = null,
        )

        val summary = buildBagCardSummary(
            bag = bag,
            freshness = CoffeeBagInsights.freshnessInsight(
                roastDateMillis = bag.roastDate,
                nowMillis = NOW,
            ),
        )

        assertEquals(R.string.action_inventory_complete_details, summary.primaryActionRes)
        assertEquals(R.string.msg_inventory_missing_roast_and_weight, summary.warningRes)
    }

    private fun bag(
        status: String = "SEALED",
        roastDate: Long?,
        weightG: Float?,
        initialWeightG: Float?,
    ) = CoffeeBagEntity(
        name = "Test Bag",
        status = status,
        roastDate = roastDate,
        weightG = weightG,
        initialWeightG = initialWeightG,
    )

    private companion object {
        const val DAYS = 24L * 60 * 60 * 1000
        const val NOW = DAYS * 30
    }
}
