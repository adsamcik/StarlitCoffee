package com.adsamcik.starlitcoffee.ui.component

import org.junit.Assert.assertEquals
import org.junit.Test

class BagReviewEnrichmentTest {
    @Test
    fun `late enrichment fills an untouched decaf method and preserves a custom method`() {
        val initial = BagFormSnapshot(name = "Coffee", isDecaf = true)
        val incoming = initial.copy(decafProcess = "SWISS_WATER")
        val custom = initial.copy(decafProcess = "Cold-water steep")

        assertEquals("SWISS_WATER", mergeBagFormEnrichment(initial, initial, incoming).decafProcess)
        assertEquals(
            "Cold-water steep",
            mergeBagFormEnrichment(custom, initial, incoming, setOf("decafProcess")).decafProcess,
        )
    }

    @Test
    fun `explicitly leaving an already blank field empty protects it from late recognition`() {
        val initial = BagFormSnapshot(name = "Coffee")
        val incoming = initial.copy(originCountry = "Brazil", roaster = "Roaster")

        val merged = mergeBagFormEnrichment(initial, initial, incoming, protectedFields = setOf("origin"))

        assertEquals("", merged.originCountry)
        assertEquals("Roaster", merged.roaster)
    }

    @Test
    fun `explicit value stays protected even when it happens to equal the previous automatic value`() {
        val initial = BagFormSnapshot(name = "My coffee", weight = "250")
        val incoming = initial.copy(name = "Different coffee", weight = "750", farm = "Farm")

        val merged = mergeBagFormEnrichment(initial, initial, incoming, protectedFields = setOf("name", "weight"))

        assertEquals("My coffee", merged.name)
        assertEquals("250", merged.weight)
        assertEquals("Farm", merged.farm)
    }
}
