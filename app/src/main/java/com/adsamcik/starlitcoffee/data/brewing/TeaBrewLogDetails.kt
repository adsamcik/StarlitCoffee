package com.adsamcik.starlitcoffee.data.brewing

import com.adsamcik.starlitcoffee.data.brewing.snapshot.BrewingPersistenceMapper
import com.adsamcik.starlitcoffee.data.brewing.snapshot.StoredBrewRecordPayload
import com.adsamcik.starlitcoffee.data.db.entity.BrewLogEntity
import com.adsamcik.starlitcoffee.domain.brewing.TeaPreset

internal val BrewLogEntity.isTeaBrew: Boolean
    get() = methodFamilyId == TeaPreset.METHOD_FAMILY_ID

internal data class TeaBrewLogDetails(val temperatureC: Int?, val steepSeconds: Int?)

internal fun BrewLogEntity.teaDetails(): TeaBrewLogDetails? {
    if (!isTeaBrew) return null
    val snapshot = (BrewingPersistenceMapper.brewLogRecord(this).payload as? StoredBrewRecordPayload.Versioned)?.snapshot
    return TeaBrewLogDetails(snapshot?.recipe?.temperatureC, brewTimeSeconds?.takeIf { it > 0 })
}
