package com.adsamcik.starlitcoffee.viewmodel

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.adsamcik.starlitcoffee.StarlitCoffeeApp
import com.adsamcik.starlitcoffee.data.db.AppDatabase
import com.adsamcik.starlitcoffee.data.model.GrinderDataSource
import com.adsamcik.starlitcoffee.data.network.llm.StubLlmInferenceProvider
import com.adsamcik.starlitcoffee.data.repository.BrewLogRepository
import com.adsamcik.starlitcoffee.data.repository.CoffeeBagRepository
import com.adsamcik.starlitcoffee.data.repository.GrindMemoryRepository
import com.adsamcik.starlitcoffee.data.repository.CoffeeUsageRepository
import com.adsamcik.starlitcoffee.data.repository.RatioPresetRepository
import com.adsamcik.starlitcoffee.data.repository.RecipeRepository
import com.adsamcik.starlitcoffee.data.repository.TransactionRunner
import com.adsamcik.starlitcoffee.data.repository.UserPreferencesRepository
import com.adsamcik.starlitcoffee.notification.AndroidBagAnalysisNotifier
import com.adsamcik.starlitcoffee.notification.AndroidBrewSessionNotifier
import com.adsamcik.starlitcoffee.notification.RatingReminderScheduler

// Manual wiring: DI is intentional per repo convention; replace with Hilt @Provides
// if a DI framework is adopted later.
class BrewViewModelFactory(
    private val application: Application,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(BrewViewModel::class.java)) {
            val database = AppDatabase.getInstance(application)
            val starlitCoffeeApp = application as? StarlitCoffeeApp
            val llm = starlitCoffeeApp?.llmProvider ?: StubLlmInferenceProvider()
            val ocr = starlitCoffeeApp?.ocrService
            return BrewViewModel(
                application = application,
                recipeRepository = RecipeRepository(database.recipeDao()),
                brewLogRepository = BrewLogRepository(database, database.brewLogDao(), database.flavorTagDao()),
                coffeeBagRepository = CoffeeBagRepository(
                    database.coffeeBagDao(), database.coffeeIdentityDao(), TransactionRunner.room(database),
                    tastingDao = database.coffeeTastingDao(),
                ),
                grindMemoryRepository = GrindMemoryRepository(database.grindMemoryDao()),
                coffeeUsageRepository = CoffeeUsageRepository(
                    coffeeUsageDao = database.coffeeUsageDao(),
                    coffeeBagDao = database.coffeeBagDao(),
                    transactionRunner = TransactionRunner.room(database),
                ),
                ratioPresetRepository = RatioPresetRepository(database.ratioPresetDao()),
                userPreferencesRepository = UserPreferencesRepository(application),
                grinderData = GrinderDataSource.getInstance(application),
                llmProvider = llm,
                ocrService = ocr,
                userBarcodeStemDao = database.userBarcodeStemDao(),
                ratingReminderScheduler = RatingReminderScheduler(application),
                transactionRunner = TransactionRunner.room(database),
                brewSessionNotifier = AndroidBrewSessionNotifier(application),
                bagAnalysisNotifier = AndroidBagAnalysisNotifier(application),
                bagExtractionStartupRecovery = starlitCoffeeApp?.let { app ->
                    app::awaitBagExtractionStartupRecovery
                },
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
