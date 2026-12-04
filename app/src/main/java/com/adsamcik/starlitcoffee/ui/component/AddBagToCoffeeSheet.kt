package com.adsamcik.starlitcoffee.ui.component

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.adsamcik.starlitcoffee.R
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeBagEntity
import com.adsamcik.starlitcoffee.data.repository.SavedCoffeeBagOwner
import com.adsamcik.starlitcoffee.viewmodel.BrewViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID

data class BagFormCoffee(
    val name: String,
    val roaster: String?,
    val decafStatus: Boolean?,
)

@Composable
internal fun AddBagToCoffeeSheet(
    coffee: BagFormCoffee,
    owner: SavedCoffeeBagOwner,
    existingBags: List<CoffeeBagEntity>,
    brewViewModel: BrewViewModel,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val operationId = rememberSaveable(owner) { UUID.randomUUID().toString() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var saving by remember { mutableStateOf(false) }
    var saveError by rememberSaveable { mutableStateOf<Int?>(null) }

    fun finish() {
        Toast.makeText(context, R.string.msg_bag_saved, Toast.LENGTH_SHORT).show()
        onSaved()
    }

    LaunchedEffect(operationId) {
        try {
            if (brewViewModel.findScannedCoffeeBagId(operationId) != null) finish()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Submission uses the same ID and can safely retry if this lookup failed.
        }
    }

    AddBagSheet(
        existingBags = existingBags,
        savedCoffee = coffee,
        isSaving = saving,
        saveErrorResId = saveError,
        onDismiss = onDismiss,
        onSave = save@{ name, roaster, origin, region, farm, altitude, roastLevel, barcode, weightG,
            notes, variety, processType, tastingNotes, isDecaf, decafProcess, roastDate, expiryDate ->
            if (saving || !brewViewModel.beginScannedBagSave(operationId)) return@save
            saving = true
            saveError = null
            scope.launch {
                try {
                    brewViewModel.addBagToSavedCoffee(
                        BrewViewModel.CoffeeBagInput(
                            name = name,
                            roaster = roaster,
                            origin = origin,
                            region = region,
                            farm = farm,
                            altitude = altitude,
                            roastLevel = roastLevel,
                            barcode = barcode,
                            weightG = weightG,
                            notes = notes,
                            variety = variety,
                            processType = processType,
                            tastingNotes = tastingNotes,
                            isDecaf = isDecaf,
                            decafProcess = decafProcess,
                            roastDate = roastDate,
                            expiryDate = expiryDate,
                            scanSessionId = operationId,
                        ),
                        owner,
                    )
                    finish()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    saveError = R.string.msg_review_save_failed
                } finally {
                    brewViewModel.finishScannedBagSave(operationId)
                    saving = false
                }
            }
        },
    )
}
