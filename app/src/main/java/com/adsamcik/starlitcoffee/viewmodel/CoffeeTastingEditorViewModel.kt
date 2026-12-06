package com.adsamcik.starlitcoffee.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeBagEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeTastingEntity
import com.adsamcik.starlitcoffee.data.model.BrewRating
import com.adsamcik.starlitcoffee.data.model.SharedCoffee
import com.adsamcik.starlitcoffee.data.repository.CoffeeTastingRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface TastingEditorState {
    data object Loading : TastingEditorState
    data object Missing : TastingEditorState
    data object LoadFailed : TastingEditorState
    data object Finished : TastingEditorState

    data class Ready(
        val initial: CoffeeTastingEntity,
        val isNew: Boolean,
        val isWorking: Boolean = false,
        val error: TastingEditError? = null,
    ) : TastingEditorState
}

internal enum class TastingEditError { SAVE, DELETE }

internal class CoffeeTastingEditorViewModel(
    private val repository: CoffeeTastingRepository,
    private val id: String,
    private val isNew: Boolean,
    private val requiresSourceBag: Boolean = false,
    private val importedCoffee: SharedCoffee? = null,
    private val loadSourceBag: suspend () -> CoffeeBagEntity?,
) : ViewModel() {
    private val _state = MutableStateFlow<TastingEditorState>(TastingEditorState.Loading)
    val state = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.value = TastingEditorState.Loading
        viewModelScope.launch {
            try {
                val saved = repository.find(id)
                _state.value = when {
                    saved != null -> TastingEditorState.Ready(saved, isNew = false)
                    isNew -> {
                        val bag = loadSourceBag()
                        if (requiresSourceBag && bag == null) {
                            _state.value = TastingEditorState.Missing
                            return@launch
                        }
                        TastingEditorState.Ready(
                            initial = CoffeeTastingEntity(
                                id = id,
                                coffeeName = importedCoffee?.name ?: bag?.name.orEmpty(),
                                roaster = importedCoffee?.roaster ?: bag?.roaster,
                                rating = null,
                                notes = importedCoffee?.details?.takeIf(String::isNotBlank),
                                loggedAt = 0L,
                                coffeeId = bag?.coffeeId,
                            ),
                            isNew = true,
                        )
                    }
                    else -> TastingEditorState.Missing
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _state.value = TastingEditorState.LoadFailed
            }
        }
    }

    fun save(coffeeName: String, roaster: String, rating: BrewRating?, notes: String, linkedCoffeeId: Long?) {
        if (coffeeName.isBlank()) return
        edit(TastingEditError.SAVE) { ready ->
            val name = coffeeName.trim()
            val savedRoaster = roaster.trim().takeIf(String::isNotEmpty)
            repository.save(
                tasting = ready.initial.copy(
                    coffeeName = name,
                    roaster = savedRoaster,
                    rating = rating?.storedValue,
                    notes = notes.trim().takeIf(String::isNotEmpty),
                    loggedAt = if (ready.isNew) System.currentTimeMillis() else ready.initial.loggedAt,
                    coffeeId = linkedCoffeeId ?: ready.initial.coffeeId.takeIf {
                        name == ready.initial.coffeeName && savedRoaster == ready.initial.roaster
                    },
                ),
                isNew = ready.isNew,
            )
        }
    }

    fun delete() = edit(TastingEditError.DELETE) { ready ->
        if (!ready.isNew) repository.delete(id)
    }

    private fun edit(
        failure: TastingEditError,
        operation: suspend (TastingEditorState.Ready) -> Unit,
    ) {
        val ready = _state.value as? TastingEditorState.Ready ?: return
        if (ready.isWorking) return
        _state.value = ready.copy(isWorking = true, error = null)
        viewModelScope.launch {
            try {
                operation(ready)
                _state.value = TastingEditorState.Finished
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _state.value = ready.copy(error = failure)
            }
        }
    }
}
