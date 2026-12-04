package com.adsamcik.starlitcoffee.ui.screen

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.data.db.AppDatabase
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeBagEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeTastingEntity
import com.adsamcik.starlitcoffee.data.model.BrewRating
import com.adsamcik.starlitcoffee.data.repository.CoffeeBagRepository
import com.adsamcik.starlitcoffee.data.repository.CoffeeTastingRepository
import com.adsamcik.starlitcoffee.data.repository.TransactionRunner
import com.adsamcik.starlitcoffee.ui.theme.StarlitCoffeeTheme
import com.adsamcik.starlitcoffee.viewmodel.BrewViewModel
import com.adsamcik.starlitcoffee.viewmodel.CoffeeTastingEditorViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoffeeCollectionUiTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun namedCoffeeCanGainItsFirstPackFromTheSameEntry() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val bags = CoffeeBagRepository(
            db.coffeeBagDao(), db.coffeeIdentityDao(), TransactionRunner.room(db), db.coffeeTastingDao(),
        )
        val records = CoffeeTastingRepository(db.coffeeTastingDao())
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
        var editorOpen by mutableStateOf(false)
        var editingSavedCoffee by mutableStateOf(false)
        try {
            runBlocking {
                val bagId = bags.insertBag(CoffeeBagEntity(name = "Karatu", roaster = "Sample Roastery", weightG = 250f))
                val bag = checkNotNull(bags.getBagByIdOnce(bagId))
                records.save(
                    CoffeeTastingEntity(
                        id = "bag-record",
                        coffeeName = bag.name,
                        roaster = bag.roaster,
                        rating = BrewRating.GOOD.storedValue,
                        notes = "Peach and black tea",
                        loggedAt = 123L,
                        coffeeId = bag.coffeeId,
                    ),
                    isNew = true,
                )
            }
            composeRule.setContent {
                StarlitCoffeeTheme(dynamicColor = false) {
                    val brew: BrewViewModel = viewModel(viewModelStoreOwner = owner) {
                        BrewViewModel(coffeeBagRepository = bags)
                    }
                    if (editorOpen) {
                        val editor: CoffeeTastingEditorViewModel = viewModel(
                            viewModelStoreOwner = owner, key = if (editingSavedCoffee) "existing-coffee" else "new-coffee",
                        ) {
                            CoffeeTastingEditorViewModel(records, "quick-entry", isNew = !editingSavedCoffee) { null }
                        }
                        CoffeeTastingEditorScreen(
                            viewModel = editor, repository = records, brewViewModel = brew,
                            isNew = !editingSavedCoffee, isCurrent = true,
                            onBack = { editorOpen = false }, onFinished = { editorOpen = false },
                        )
                    } else {
                        BagInventoryScreen(
                            brewViewModel = brew, coffeeRepository = records,
                            onAddCoffee = { editorOpen = true },
                            onEditCoffee = { _, _ ->
                                editingSavedCoffee = true
                                editorOpen = true
                            },
                            onNavigateToScan = {}, onNavigateToBrewWithBag = {}, onLogTasting = {},
                        )
                    }
                }
            }

            composeRule.onNodeWithContentDescription(context.getString(R.string.action_add_coffee)).performClick()
            composeRule.onNodeWithText(context.getString(R.string.label_name_required))
                .assertIsFocused().performTextInput("Limu")
            composeRule.onNodeWithText(context.getString(R.string.action_save_simple)).performClick()
            composeRule.waitUntil(timeoutMillis = 5_000) { !editorOpen }
            waitForCoffeeRow()
            composeRule.onNodeWithText("Limu").assertIsDisplayed()
            composeRule.onNodeWithText("Karatu").assertIsDisplayed()
            composeRule.onNodeWithText("Peach and black tea").assertIsDisplayed()

            runBlocking {
                val record = checkNotNull(records.find("quick-entry"))
                assertEquals("Limu", record.coffeeName)
                assertNull(record.roaster)
                assertNull(record.rating)
                assertNull(record.notes)
                assertEquals(listOf(250f), bags.getAllBags().first().map { it.weightG })
                assertTrue(db.brewLogDao().getAll().first().isEmpty())
            }

            composeRule.onNodeWithText("Limu").performClick()
            val addPackLabel = context.getString(R.string.prep_add_pack)
            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithText(addPackLabel).fetchSemanticsNodes().size == 1
            }
            composeRule.onNodeWithText(addPackLabel).performClick()
            composeRule.onNodeWithText(context.getString(R.string.prep_new_pack)).assertIsDisplayed()
            val inBagForm = hasAnyAncestor(isDialog())
            composeRule.onNode(hasText(context.getString(R.string.label_name_required)) and inBagForm)
                .assertDoesNotExist()
            composeRule.onNode(hasContentDescription(context.getString(R.string.action_back)) and inBagForm).performClick()
            composeRule.onNodeWithText(context.getString(R.string.prep_new_pack)).assertDoesNotExist()
            composeRule.onNodeWithText(addPackLabel).performClick()
            composeRule.onNode(hasText(context.getString(R.string.action_save_simple)) and inBagForm).performClick()
            composeRule.waitUntil(timeoutMillis = 5_000) { !editorOpen }
            waitForCoffeeRow()
            composeRule.onAllNodesWithText("Limu").assertCountEquals(1)

            runBlocking {
                val record = checkNotNull(records.find("quick-entry"))
                val allPacks = bags.getAllBags().first()
                val pack = allPacks.single { it.name == "Limu" }
                assertEquals(2, allPacks.size)
                assertEquals(checkNotNull(record.coffeeId), pack.coffeeId)
                assertNull(pack.weightG)
                assertEquals(250f, allPacks.single { it.name == "Karatu" }.weightG)
                assertTrue(db.brewLogDao().getAll().first().isEmpty())
            }
        } finally {
            composeRule.runOnIdle { owner.viewModelStore.clear() }
            db.close()
        }
    }

    private fun waitForCoffeeRow() {
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Limu").fetchSemanticsNodes().size == 1 &&
                composeRule.onNodeWithText("Limu").isDisplayed()
        }
    }
}
