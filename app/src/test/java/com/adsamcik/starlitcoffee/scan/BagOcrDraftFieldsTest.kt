package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.util.OcrFieldExtractor.OcrTextBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BagOcrDraftFieldsTest {
    @Test
    fun `uses table geometry instead of OCR order and keeps the printed pair together`() {
        val fields = BagOcrDraftFields.read(listOf(
            line("ORIGIN", 12, 10, 26),
            line("PROCESS", 12, 40, 34),
            line("REGION", 12, 65, 34),
            line("ROAST", 12, 90, 33),
            line("Brazil", 62, 11, 22),
            line("Washed", 62, 40, 25),
            line("Cerrado", 62, 65, 33),
            line("Light Roast", 62, 90, 35),
        )).associateBy { it.field }

        val origin = fields.getValue("origin")
        assertEquals("Brazil", origin.value)
        assertEquals("ORIGIN\nBrazil", origin.source.text)
        assertEquals(12, origin.source.leftPx)
        assertEquals(72, origin.source.widthPx)
        assertEquals("Washed", fields.getValue("processType").value)
        assertEquals("Cerrado", fields.getValue("region").value)
        assertEquals("Light Roast", fields.getValue("roastLevel").value)
        assertEquals("ROAST\nLight Roast", fields.getValue("roastLevel").source.text)
    }

    @Test
    fun `reads stacked captions and inline dates while ignoring a roast scale`() {
        val fields = BagOcrDraftFields.read(listOf(
            line("NET WEIGHT", 10, 10, 30),
            line("ROAST DATE", 60, 10, 32),
            line("250 g", 10, 26, 18),
            line("2026-10-06", 60, 26, 29),
            line("Best before 2027-01-06", 10, 59, 74),
            line("ROAST PROFILE", 10, 82, 35),
            line("Light     Dark", 10, 95, 35),
        )).associate { it.field to it.value }

        assertEquals(mapOf("weight" to "250 g", "roastDate" to "2026-10-06", "expiryDate" to "2027-01-06"), fields)
    }

    @Test
    fun `leaves role ambiguous text and conflicting readings unset`() {
        val fields = BagOcrDraftFields.read(listOf(
            line("ATLAS", 35, 5, 24),
            line("ROASTERY", 35, 21, 23),
            line("Fresh Coffee", 32, 36, 34),
            line("Origin: Colombia", 12, 59, 40),
            line("Origin: Brazil", 12, 73, 38),
            line("Roast: Buy two bags", 12, 87, 38),
            line("Weight: 250 g / 12 oz", 12, 102, 49),
            line("Best before 2027-01-06 / 2027-02-06", 12, 117, 61),
            line("Name: Contact person", 12, 132, 51),
            line("Ask us about our roastery", 12, 147, 51),
        )).associate { it.field to it.value }

        assertEquals(mapOf("roaster" to "ATLAS ROASTERY"), fields)
        assertFalse("name" in fields)
        assertTrue(BagOcrDraftFields.read(emptyList()).isEmpty())
    }

    @Test
    fun `finds a prominent standalone title between the roaster and the facts`() {
        val title = line("Moonlit Orchard", 30, 53, 90, height = 20)
        val name = BagOcrDraftFields.readUncaptionedName((titleLayout + title).reversed())

        assertEquals(BagOcrDraftFields.Reading("name", "Moonlit Orchard", title), name)
    }

    @Test
    fun `leaves the uncaptioned name blank when the layout has competing or weak text`() {
        val title = line("Moonlit Orchard", 30, 53, 90, height = 20)
        val competing = line("Quiet Valley", 37, 74, 76, height = 18)
        val explicitName = line("Coffee name: Orchard Lot", 18, 120, 102)

        assertNull(BagOcrDraftFields.readUncaptionedName(titleLayout + listOf(title, competing)))
        assertNull(BagOcrDraftFields.readUncaptionedName(titleLayout + title.copy(heightPx = 10)))
        assertNull(BagOcrDraftFields.readUncaptionedName(titleLayout + listOf(title, explicitName)))
        assertNull(BagOcrDraftFields.readUncaptionedName(titleLayout.drop(2) + title))
        assertNull(BagOcrDraftFields.readUncaptionedName(titleLayout.take(2) + title))
    }

    @Test
    fun `recognizes localized roastery labels without treating their wording as the coffee name`() {
        val title = line("Granite Trail", 28, 53, 95, height = 20)
        for (marker in listOf("KAFFEERÖSTEREI", "Kaffeeroesterei", "Pražírna kávy", "Torréfacteur", "ROA STER S")) {
            val label = titleLayout.toMutableList().apply { this[1] = this[1].copy(text = marker) }
            val name = BagOcrDraftFields.readUncaptionedName(label + title)

            assertEquals(marker, BagOcrDraftFields.Reading("name", title.text, title), name)
        }
    }

    @Test
    fun `finds one prominent title above a short tagline in a label with staggered columns`() {
        val brand = line("East Pier", 5, 19, 32, height = 14)
        val roastery = line("Roastery", 5, 39, 30)
        val title = line("Harbor Light", 33, 59, 93, height = 23)
        val tagline = line("Roasted by the sea", 41, 85, 78)
        val origin = line("Origin: Peru", 62, 99, 65)
        val lines = listOf(brand, roastery, title, tagline, origin)

        assertEquals(title, BagOcrDraftFields.readUncaptionedName(lines)?.source)
        assertNull(BagOcrDraftFields.readUncaptionedName(lines - title + title.copy(leftPx = 130)))
    }

    @Test
    fun `uses distinct printed details when columns do not form a recognized pair`() {
        val title = line("Copper Valley", 47, 61, 65, height = 20)
        val generic = line("ESPRESSO", 35, 50, 81, height = 10)
        val roast = line("ROAST", 73, 101, 27)
        val weight = line("250 g", 87, 115, 29)
        val lines = titleLayout.take(2) + listOf(generic, title, roast, weight)

        assertEquals(title, BagOcrDraftFields.readUncaptionedName(lines)?.source)
        assertNull(BagOcrDraftFields.readUncaptionedName(lines - weight))
        assertNull(BagOcrDraftFields.readUncaptionedName(lines - title))
        assertNull(BagOcrDraftFields.readUncaptionedName(emptyList()))
    }

    private val titleLayout = listOf(
        line("North Axis", 47, 18, 58, height = 16),
        line("ROASTERY", 55, 38, 42),
        line("ORIGIN", 19, 92, 30),
        line("Ethiopia", 88, 92, 34),
    )

    private fun line(text: String, left: Int, top: Int, width: Int, height: Int = 10) = OcrTextBlock(
        text = text,
        heightPx = height,
        topPx = top,
        leftPx = left,
        widthPx = width,
        imageWidthPx = 160,
        imageHeightPx = 200,
    )
}
