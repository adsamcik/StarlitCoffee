package com.adsamcik.starlitcoffee.data.repository

import com.adsamcik.starlitcoffee.data.db.dao.CoffeeBagDao
import com.adsamcik.starlitcoffee.data.db.dao.CoffeeIdentityDao
import com.adsamcik.starlitcoffee.data.db.dao.CoffeeTastingDao
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeBagEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeIdentityEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeBarcodeEntity
import com.adsamcik.starlitcoffee.util.KnownFieldValues
import com.adsamcik.starlitcoffee.util.coffeeBarcodeKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf

class CoffeeBagRepository(
    private val coffeeBagDao: CoffeeBagDao,
    private val identityDao: CoffeeIdentityDao? = null,
    private val transactionRunner: TransactionRunner = TransactionRunner.Direct,
    private val tastingDao: CoffeeTastingDao? = null,
) {
    fun getActiveBags(): Flow<List<CoffeeBagEntity>> = coffeeBagDao.getActive()

    fun getAllBags(): Flow<List<CoffeeBagEntity>> = coffeeBagDao.getAll()

    fun getBagById(id: Long): Flow<CoffeeBagEntity?> = coffeeBagDao.getById(id)

    suspend fun getBagByIdOnce(id: Long): CoffeeBagEntity? = coffeeBagDao.getByIdOnce(id)

    suspend fun insertBag(entity: CoffeeBagEntity): Long = insertBag(entity, owner = null)

    internal suspend fun insertBag(
        entity: CoffeeBagEntity,
        owner: SavedCoffeeBagOwner?,
    ): Long = transactionRunner.runInTransaction {
        entity.scanSessionId?.let { token ->
            coffeeBagDao.findByScanSessionId(token)?.let { return@runInTransaction -1L }
        }
        val coffeeDao = identityDao ?: run {
            check(owner == null)
            return@runInTransaction coffeeBagDao.insert(entity)
        }
        val identity = resolvePackIdentity(coffeeDao, entity, owner)
        val caffeine = identity.decafStatus ?: entity.decafStatus.takeIf { owner != null }
        if (identity.decafStatus == null && caffeine != null) {
            coffeeDao.update(identity.copy(isDecaf = caffeine, decafStatusKnown = true))
        }
        val pack = entity.copy(
            coffeeId = identity.id,
            name = identity.name,
            roaster = identity.roaster,
            isDecaf = caffeine ?: identity.isDecaf,
            decafStatusKnown = caffeine != null,
            decafProcess = if (owner == null || caffeine == true) entity.decafProcess else null,
            packNumber = coffeeBagDao.nextPackNumber(identity.id),
        )
        val id = coffeeBagDao.insert(pack)
        check(id > 0) { "Pack could not be added" }
        coffeeBarcodeKey(pack.barcode)?.let { code ->
            coffeeDao.addBarcode(CoffeeBarcodeEntity(identity.id, code, requireNotNull(pack.barcode)))
        }
        id
    }

    private suspend fun resolvePackIdentity(
        coffeeDao: CoffeeIdentityDao,
        entity: CoffeeBagEntity,
        owner: SavedCoffeeBagOwner?,
    ): CoffeeIdentityEntity {
        val record = (owner as? SavedCoffeeBagOwner.Record)?.let { checkNotNull(tastingDao?.find(it.id)) }
        val sourcePack = (owner as? SavedCoffeeBagOwner.Pack)?.let { checkNotNull(coffeeBagDao.getByIdOnce(it.id)) }
        val identityId = when (owner) {
            is SavedCoffeeBagOwner.Record -> record?.coffeeId
            is SavedCoffeeBagOwner.Pack -> sourcePack?.coffeeId
            null -> entity.coffeeId
        }
        val identity = identityId?.let { id ->
            requireNotNull(coffeeDao.getById(id)) { "Unknown coffee identity" }
        } ?: CoffeeIdentityEntity(
            name = record?.coffeeName ?: sourcePack?.name ?: entity.name,
            roaster = when {
                record != null -> record.roaster
                sourcePack != null -> sourcePack.roaster
                else -> entity.roaster
            },
            isDecaf = sourcePack?.decafStatus ?: entity.isDecaf,
            decafStatusKnown = sourcePack?.decafStatus != null || entity.decafStatusKnown,
        ).let { it.copy(id = coffeeDao.insert(it)) }
        if (record != null && record.coffeeId == null) {
            check(tastingDao?.linkCoffee(record.id, identity.id) == 1)
        }
        if (sourcePack != null && sourcePack.coffeeId == null) {
            coffeeBagDao.update(sourcePack.copy(coffeeId = identity.id))
        }
        return identity
    }

    suspend fun updateBag(entity: CoffeeBagEntity) = transactionRunner.runInTransaction {
        val previous = coffeeBagDao.getByIdOnce(entity.id)
        coffeeBagDao.update(entity)
        val coffeeId = entity.coffeeId
        if (previous != null && coffeeId != null && previous.coffeeId == coffeeId) {
            identityDao?.let { coffeeDao ->
                val identity = coffeeDao.getById(coffeeId) ?: return@let
                // A sibling pack can retain older metadata. Only fields changed by this edit
                // correct the shared coffee; stock/date updates must not undo another correction.
                val decafStatus = if (entity.decafStatus != previous.decafStatus) entity.decafStatus else identity.decafStatus
                val corrected = identity.copy(
                    name = if (entity.name != previous.name) entity.name else identity.name,
                    roaster = if (entity.roaster != previous.roaster) entity.roaster else identity.roaster,
                    isDecaf = decafStatus == true,
                    decafStatusKnown = decafStatus != null,
                )
                if (corrected != identity) coffeeDao.update(corrected)
            }
        }
        if (coffeeId != null) coffeeBarcodeKey(entity.barcode)?.let { code ->
            identityDao?.addBarcode(CoffeeBarcodeEntity(coffeeId, code, requireNotNull(entity.barcode)))
        }
    }

    suspend fun deleteBag(entity: CoffeeBagEntity) = coffeeBagDao.delete(entity)

    suspend fun findByBarcode(barcode: String): CoffeeBagEntity? = coffeeBagDao.findByBarcode(barcode)

    suspend fun findByScanSessionId(scanSessionId: String): CoffeeBagEntity? =
        coffeeBagDao.findByScanSessionId(scanSessionId)

    suspend fun findNextSealed(name: String, roaster: String?): CoffeeBagEntity? =
        coffeeBagDao.findNextSealed(name, roaster)

    fun coffeeIdentities(): Flow<List<CoffeeIdentityEntity>> = identityDao?.getAll() ?: flowOf(emptyList())

    internal suspend fun savedCoffeeIdentityHints(): KnownFieldValues {
        val packs = coffeeBagDao.getAll().first()
        val tastings = tastingDao?.observeAll()?.first().orEmpty()
        val referencedIds = (packs.mapNotNull { it.coffeeId } + tastings.mapNotNull { it.coffeeId }).toSet()
        val identities = coffeeIdentities().first().filter { it.id in referencedIds }
        val resolvedIds = identities.mapTo(hashSetOf()) { it.id }
        val legacyPacks = packs.filter { it.coffeeId !in resolvedIds }
        val unlinkedTastings = tastings.filter { it.coffeeId !in resolvedIds }
        return KnownFieldValues(
            names = identities.map { it.name } + legacyPacks.map { it.name } + unlinkedTastings.map { it.coffeeName },
            roasters = identities.mapNotNull { it.roaster } + legacyPacks.mapNotNull { it.roaster } +
                unlinkedTastings.mapNotNull { it.roaster },
        )
    }

    suspend fun getCoffee(id: Long): CoffeeIdentityEntity? = identityDao?.getById(id)

    suspend fun findCoffeeIdentitiesByBarcode(barcode: String): List<CoffeeIdentityEntity> =
        coffeeBarcodeKey(barcode)?.let { identityDao?.findByBarcode(it) }.orEmpty()

    suspend fun findNextPack(coffeeId: Long, excludedId: Long): CoffeeBagEntity? =
        coffeeBagDao.findNextPack(coffeeId, excludedId)

    suspend fun markOpenedOnUse(id: Long, openedAt: Long) = coffeeBagDao.markOpenedOnUse(id, openedAt)

    suspend fun getDistinctOrigins(): List<String> = coffeeBagDao.getDistinctOrigins()

    suspend fun getDistinctRegions(): List<String> = coffeeBagDao.getDistinctRegions()

    suspend fun getDistinctVarieties(): List<String> = coffeeBagDao.getDistinctVarieties()

    suspend fun getDistinctProcessTypes(): List<String> = coffeeBagDao.getDistinctProcessTypes()

    suspend fun getDistinctRoastLevels(): List<String> = coffeeBagDao.getDistinctRoastLevels()

    suspend fun getDistinctFarms(): List<String> = coffeeBagDao.getDistinctFarms()
}
