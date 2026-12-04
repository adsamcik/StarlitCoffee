package com.adsamcik.starlitcoffee.data.repository

internal sealed interface SavedCoffeeBagOwner {
    data class Record(val id: String) : SavedCoffeeBagOwner
    data class Pack(val id: Long) : SavedCoffeeBagOwner
}
