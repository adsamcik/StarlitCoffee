package com.adsamcik.starlitcoffee.scan

import com.adsamcik.starlitcoffee.data.model.DecafProcess
import com.adsamcik.starlitcoffee.util.OcrFieldExtractor.OcrTextBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BagOcrDraftFieldsTest {
    @Test
    fun `a heading does not select a nearby roast option on its own`() {
        val heading = line("Roast level", 10, 12, 50)
        val light = line("Light", 10, 26, 30)
        val dark = line("Dark", 102, 26, 30)
        val options = listOf(heading, light, dark)

        assertTrue(BagOcrDraftFields.read(options).isEmpty())
        assertEquals("Light", BagOcrDraftFields.read(listOf(heading, light)).single().value)
        val explicit = line("Roast: Medium", 10, 72, 90)
        assertEquals("Medium", BagOcrDraftFields.read(options + explicit).single().value)
    }

    @Test
    fun `reads pipe captions and separates processing from decaffeination with the original evidence`() {
        val process = line("Process | Washed Sugar Cane EA Decaf", 10, 52, 140)
        val elevation = line("Elevation | 1\u202f350–1\u00a0850 m. a. s. I.", 10, 24, 140)
        val fields = BagOcrDraftFields.read(listOf(
            line("Roastery | North Axis", 40, 12, 80),
            elevation,
            line("Variety ｜ Bourbon", 44, 38, 72),
            process,
        )).associateBy { it.field }

        assertEquals("North Axis", fields.getValue("roaster").value)
        assertEquals("Bourbon", fields.getValue("variety").value)
        assertEquals("1350-1850 m", fields.getValue("altitude").value)
        assertEquals(elevation, fields.getValue("altitude").source)
        for ((key, expected) in mapOf("processType" to "Washed", "isDecaf" to "true", "decafProcess" to DecafProcess.EA_SUGARCANE.name)) {
            assertEquals(expected, fields.getValue(key).value)
            assertEquals(process, fields.getValue(key).source)
        }
    }

    @Test
    fun `does not map isolated numbers malformed elevation or negated decaf`() {
        val fields = BagOcrDraftFields.read(listOf(
            line("8", 74, 5, 12, height = 20),
            line("Elevation | 1 4 mm", 12, 40, 82),
            line("Process | Not sugarcane decaf", 15, 55, 120),
            line("Lot | 1850 m", 49, 70, 61),
            line("Contact | Quinn Morgan", 26, 85, 78),
        ))

        assertTrue(fields.isEmpty())
        assertTrue(BagOcrDraftFields.read(listOf(line("Process | Sugarcane", 25, 10, 87))).isEmpty())
    }

    @Test
    fun `folds missing diacritics on descriptive captions without discarding the printed reading`() {
        val process = line("Zpracovani: promytý", 12, 12, 100)
        val notes = line("Chut: švestka, lískový ořech", 12, 40, 100)
        val fields = BagOcrDraftFields.read(listOf(process, notes)).associateBy { it.field }

        assertEquals("promytý", fields.getValue("processType").value)
        assertEquals(process, fields.getValue("processType").source)
        assertEquals("švestka, lískový ořech", fields.getValue("tastingNotes").value)
        assertEquals(notes, fields.getValue("tastingNotes").source)
    }

    @Test
    fun `reads tasting notes across a sloped row without borrowing the next heading`() {
        val caption = line("Chut:", 12, 20, 24)
        val nextCaption = line("Nadmořská výška:", 12, 36, 82)
        val printedValue = line("Švestka, lískový ořech", 80, 29, 103)

        assertTrue(BagOcrDraftFields.read(listOf(caption, nextCaption)).isEmpty())
        val notes = BagOcrDraftFields.read(listOf(caption, nextCaption, printedValue)).single()
        assertEquals("tastingNotes", notes.field)
        assertEquals(printedValue.text, notes.value)
        assertEquals("${caption.text}\n${printedValue.text}", notes.source.text)
        val competingValue = line("Peach, honey", 80, 10, 54)
        assertTrue(BagOcrDraftFields.read(listOf(caption, nextCaption, printedValue, competingValue)).isEmpty())
        val otherField = line("Process:", 12, 31, 32)
        val processValue = line("Honey", 80, 32, 35)
        assertEquals(listOf("processType"), BagOcrDraftFields.read(listOf(caption, otherField, processValue)).map { it.field })

        val ocrTypo = printedValue.copy(text = "Ribiz, šipka, med")
        val correctedRow = BagOcrDraftFields.read(listOf(caption, nextCaption, ocrTypo)).single()
        assertEquals(ocrTypo.text, correctedRow.value)
        assertEquals("${caption.text}\n${ocrTypo.text}", correctedRow.source.text)
    }

    @Test
    fun `binds a leading country and prominent display title to the captioned panel below`() {
        val title = line("Alder Terrace", 34, 48, 92, height = 22)
        val country = line("Peru", 60, 25, 40, height = 20)
        val roaster = line("Roastery | North Axis", 35, 75, 90)
        val variety = line("Variety | Bourbon", 39, 88, 82)
        val elevation = line("Altitude | 1 350–1 850 m", 20, 101, 120)
        val label = listOf(line("8", 74, 3, 12, height = 20), country, title, roaster, variety, elevation)

        val originalReadings = BagOcrDraftFields.read(label)
        val layout = BagOcrTitles.readCountryLedTitle(label, originalReadings)
        assertEquals(title, layout?.name?.source)
        assertEquals(country, layout?.origin?.source)
        assertEquals("Alder Terrace", BagOcrTitles.readUncaptionedName(label.reversed())?.value)
        assertNull(BagOcrTitles.readUncaptionedName(label - roaster))
        assertNull(BagOcrTitles.readUncaptionedName(label - elevation))
        assertNull(BagOcrTitles.readUncaptionedName(label - country))
        assertNull(BagOcrTitles.readUncaptionedName(label - title + title.copy(heightPx = 10)))
        assertNull(BagOcrTitles.readUncaptionedName(label + line("Producer | Alder Terrace", 21, 114, 118)))
    }

    @Test
    fun `explicit origin anywhere in the scan defeats an original country heading`() {
        val label = listOf(
            line("Peru", 60, 25, 40, height = 20),
            line("Alder Terrace", 34, 48, 92, height = 22),
            line("Roastery | North Axis", 35, 75, 90),
            line("Variety | Bourbon", 39, 88, 82),
            line("Altitude | 1 350–1 850 m", 20, 101, 120),
        )
        val original = BagOcrDraftFields.read(label)
        val enhanced = label + line("Origin | Brazil", 45, 114, 70)
        val back = listOf(line("Process | Washed", 10, 112, 80), line("Origin | Rwanda", 15, 127, 72))

        assertEquals("Peru", BagOcrTitles.readCountryLedOrigin(label, original, listOf(label))?.value)
        assertEquals("Brazil", BagOcrDraftFields.read(enhanced).single { it.field == "origin" }.value)
        assertNull(BagOcrTitles.readCountryLedOrigin(label, original, listOf(label, enhanced)))
        assertEquals("Rwanda", BagOcrDraftFields.read(back).single { it.field == "origin" }.value)
        assertNull(BagOcrTitles.readCountryLedOrigin(label, original, listOf(label, back)))
        assertEquals("Alder Terrace", BagOcrTitles.readUncaptionedName(label)?.value)
    }

    @Test
    fun `a compact captioned panel supports a title with a modest size advantage`() {
        val title = line("Juniper Ridge", 35, 44, 90, height = 20)
        val label = listOf(
            line("Kenya", 57, 20, 46, height = 21),
            title,
            line("Roastery | East Wharf", 27, 68, 106, height = 17),
            line("Variety | SL28", 39, 87, 82, height = 17),
            line("Process | Washed", 31, 108, 98, height = 16),
        )

        assertEquals(title, BagOcrTitles.readUncaptionedName(label)?.source)
        assertNull(BagOcrTitles.readUncaptionedName(label - title + title.copy(heightPx = 17)))
        assertNull(BagOcrTitles.readUncaptionedName(label.dropLast(1)))
    }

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
    fun `split date columns keep their own values even when OCR returns them in the wrong order`() {
        val fields = BagOcrDraftFields.read(listOf(
            line("Datum praženi", 10, 70, 36),
            line("05.09.26", 126, 73, 25),
            line("minimalni trvanlivost do", 92, 58, 60),
            line("05.03.26", 12, 82, 25),
        )).associateBy { it.field }

        assertEquals("05.03.26", fields.getValue("roastDate").value)
        assertEquals("Datum praženi\n05.03.26", fields.getValue("roastDate").source.text)
        assertEquals("05.09.26", fields.getValue("expiryDate").value)
    }

    @Test
    fun `one nearby date cannot satisfy two captions`() {
        val fields = BagOcrDraftFields.read(listOf(
            line("ROAST DATE", 8, 12, 31),
            line("BEST BEFORE", 49, 12, 35),
            line("2027-01-06", 90, 12, 31),
        )).associate { it.field to it.value }

        assertEquals(mapOf("expiryDate" to "2027-01-06"), fields)
    }

    @Test
    fun `wide tables pair dates on a clear row but cannot read past another label`() {
        val caption = line("ROAST DATE", 20, 12, 80, height = 18).copy(imageWidthPx = 800)
        val date = line("2026-10-06", 230, 12, 80, height = 18).copy(imageWidthPx = 800)
        val packing = line("PACKED ON", 146, 12, 70, height = 18).copy(imageWidthPx = 800)

        assertEquals("2026-10-06", BagOcrDraftFields.read(listOf(caption, date)).single().value)
        assertTrue(BagOcrDraftFields.read(listOf(caption, date, packing)).isEmpty())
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
        val name = BagOcrTitles.readUncaptionedName((titleLayout + title).reversed())

        assertEquals(BagOcrDraftFields.Reading("name", "Moonlit Orchard", title), name)
    }

    @Test
    fun `leaves the uncaptioned name blank when the layout has competing or weak text`() {
        val title = line("Moonlit Orchard", 30, 53, 90, height = 20)
        val competing = line("Quiet Valley", 37, 74, 76, height = 18)
        val explicitName = line("Coffee name: Orchard Lot", 18, 120, 102)

        assertNull(BagOcrTitles.readUncaptionedName(titleLayout + listOf(title, competing)))
        assertNull(BagOcrTitles.readUncaptionedName(titleLayout + title.copy(heightPx = 10)))
        assertNull(BagOcrTitles.readUncaptionedName(titleLayout + listOf(title, explicitName)))
        assertNull(BagOcrTitles.readUncaptionedName(titleLayout.drop(2) + title))
        assertNull(BagOcrTitles.readUncaptionedName(titleLayout.take(2) + title))
    }

    @Test
    fun `recognizes localized roastery labels without treating their wording as the coffee name`() {
        val title = line("Granite Trail", 28, 53, 95, height = 20)
        for (marker in listOf("KAFFEERÖSTEREI", "Kaffeeroesterei", "Pražírna kávy", "Torréfacteur", "ROA STER S")) {
            val label = titleLayout.toMutableList().apply { this[1] = this[1].copy(text = marker) }
            val name = BagOcrTitles.readUncaptionedName(label + title)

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

        assertEquals(title, BagOcrTitles.readUncaptionedName(lines)?.source)
        assertNull(BagOcrTitles.readUncaptionedName(lines - title + title.copy(leftPx = 130)))
    }

    @Test
    fun `uses distinct printed details when columns do not form a recognized pair`() {
        val title = line("Copper Valley", 47, 61, 65, height = 20)
        val generic = line("ESPRESSO", 35, 50, 81, height = 10)
        val roast = line("ROAST", 73, 101, 27)
        val weight = line("250 g", 87, 115, 29)
        val lines = titleLayout.take(2) + listOf(generic, title, roast, weight)

        assertEquals(title, BagOcrTitles.readUncaptionedName(lines)?.source)
        assertNull(BagOcrTitles.readUncaptionedName(lines - weight))
        assertNull(BagOcrTitles.readUncaptionedName(lines - title))
        assertNull(BagOcrTitles.readUncaptionedName(emptyList()))
    }

    @Test
    fun `finds a retail title above a decaf declaration and country in the same column`() {
        val title = line("Hill Garden -", 51, 19, 59, height = 12)
        val decaf = line("BEZKOFEINOVÁ KÁVA", 50, 34, 76)
        val lines = listOf(
            line("DECAF", 1, 3, 27, height = 20), title, decaf, line("ETIOPIE", 52, 48, 33),
            line("Datum pražení: 3.3.2026", 53, 70, 86), line("Hmotnost: 250 g", 54, 86, 61),
        )

        assertEquals(BagOcrDraftFields.Reading("name", "Hill Garden", title), BagOcrTitles.readUncaptionedName(lines))
        assertNull(BagOcrTitles.readUncaptionedName(lines - decaf))
        assertNull(BagOcrTitles.readUncaptionedName(lines - title))

        val brandOnly = listOf(
            title.copy(text = "Acme Coffee"), decaf, line("Colombia", 52, 48, 33),
            line("Light Roast", 53, 70, 54), line("250 g", 54, 86, 26),
        )
        assertNull(BagOcrTitles.readUncaptionedName(brandOnly))
    }

    @Test
    fun `uses a prominent title repeated with its country and leaves a brand-like header alone`() {
        val title = line("Sun Valley", 28, 40, 70, height = 20)
        val repeat = line("Peru SUN VALLEY - Limited Edition", 105, 6, 100)
        val weight = line("200 g", 43, 99, 25)
        val lines = listOf(title, repeat, line("Peru", 40, 64, 26), line("FILTR", 44, 80, 24), weight)

        assertEquals(BagOcrDraftFields.Reading("name", title.text, title), BagOcrTitles.readUncaptionedName(lines))
        assertNull(BagOcrTitles.readUncaptionedName(lines - repeat))
        assertNull(BagOcrTitles.readUncaptionedName(lines - weight))
    }

    @Test
    fun `an edition subtitle supports the title on a short label with matching layout`() {
        val title = line("Sea Gate Coffee", 28, 40, 100, height = 20)
        val edition = line("Limited edition", 39, 63, 84, height = 15)
        val label = listOf(title, edition)
        assertEquals(title, BagOcrTitles.readUncaptionedName(label, forEnrichment = true)?.source)
        assertNull(BagOcrTitles.readUncaptionedName(label))
        assertNull(BagOcrTitles.readUncaptionedName(listOf(title), forEnrichment = true))
        assertNull(BagOcrTitles.readUncaptionedName(listOf(title, edition.copy(topPx = 120)), forEnrichment = true))
    }

    @Test
    fun `separates a brand subtitle and distinct product with nearby facts`() {
        val title = line("Birch Grove", 35, 53, 85, height = 22)
        val label = titleLayout.toMutableList().apply { this[1] = this[1].copy(text = "COFFEE") } + title
        assertEquals(title, BagOcrTitles.readUncaptionedName(label, forEnrichment = true)?.source)
        assertNull(BagOcrTitles.readUncaptionedName(label - title, forEnrichment = true))
        val competing = title.copy(text = "Other Title", topPx = 76, heightPx = 16)
        assertNull(BagOcrTitles.readUncaptionedName(label + competing, forEnrichment = true))
    }

    @Test
    fun `pairs a net mass with its own column when OCR lists the cells out of order`() {
        val net = line("NET WT.", 12, 40, 40)
        val batch = line("BATCH", 98, 40, 37)
        val weight = line("12 oz / 340 g", 13, 56, 65)
        val lot = line("23-08", 99, 56, 36)
        val label = listOf(net, batch, lot, weight)

        val recovered = BagOcrDraftFields.readLocatedNetWeights(label).single()
        assertEquals("340 g", recovered.value)
        assertEquals("NET WT.\n12 oz / 340 g", recovered.source.text)
    }

    @Test
    fun `a net caption cannot borrow a mass from across another heading`() {
        val caption = line("NET WT", 8, 40, 36)
        val dose = line("DOSE", 53, 40, 34)
        val amount = line("18 g", 96, 40, 31)

        assertTrue(BagOcrDraftFields.readLocatedNetWeights(listOf(caption, dose, amount)).isEmpty())
        assertTrue(BagOcrDraftFields.readLocatedNetWeights(listOf(dose, amount)).isEmpty())
        val verticalDose = dose.copy(leftPx = 65, topPx = 24, widthPx = 25)
        val verticalAmount = amount.copy(leftPx = 62)
        assertTrue(BagOcrDraftFields.readLocatedNetWeights(listOf(caption, verticalDose, verticalAmount)).isEmpty())
    }

    @Test
    fun `recognizes a validated dual-unit net mass despite OCR confusion in the caption and separator`() {
        val read = BagOcrDraftFields.readLocatedNetWeights(listOf(line("NET WI. 340 GI12OZ", 8, 40, 110))).single()
        assertEquals("340 G", read.value)
        assertEquals("NET WI. 340 GI12OZ", read.source.text)
        assertTrue(BagOcrDraftFields.readLocatedNetWeights(listOf(line("NET WI. 340 G", 8, 40, 110))).isEmpty())
        assertTrue(BagOcrDraftFields.readLocatedNetWeights(listOf(line("NET WI. 340 GI4OZ", 8, 40, 110))).isEmpty())
    }

    @Test
    fun `finds a title above its printed subtitle even when the tilted text boxes overlap`() {
        val brand = line("Copper Lane", 29, 20, 95, height = 24)
        val marker = line("ROASTERS", 48, 33, 65)
        val title = line("Spring Hollow", 27, 66, 100, height = 29)
        val subtitle = line("WHOLE BEAN COFFEE", 31, 90, 95, height = 19)
        val origin = line("Origin: Peru", 38, 117, 90)
        val process = line("Process: Washed", 38, 132, 97)
        val label = listOf(brand, marker, title, subtitle, origin, process)

        assertEquals(title, BagOcrTitles.readUncaptionedName(label, forEnrichment = true)?.source)
        assertNull(BagOcrTitles.readUncaptionedName(label - marker - brand, forEnrichment = true))
        assertNull(BagOcrTitles.readUncaptionedName(label - marker - brand + marker.copy(text = "COFFEE"), forEnrichment = true))
        val distant = label - origin - process + listOf(origin.copy(topPx = 520), process.copy(topPx = 540))
        assertNull(BagOcrTitles.readUncaptionedName(distant, forEnrichment = true))
    }

    @Test
    fun `uses a repeated product title above the retail panel and preserves the original writing`() {
        val title = line("Žlutý Pruh", 28, 95, 92, height = 22)
        val front = repeatTitleLayout(title)
        val back = listOf(
            title.copy(text = "ŽLUTÝ PRUH", topPx = 64),
            line("Store in a cool dry place", 20, 98, 128),
        )

        assertEquals(title, BagOcrTitles.readRepeatedProductName(listOf(front, back))?.source)
        assertEquals("Žlutý Pruh", BagOcrTitles.readRepeatedProductName(listOf(front, back))?.value)
        assertNull(BagOcrTitles.readRepeatedProductName(listOf(front, front.reversed())))
        val unaccented = back.map { it.copy(text = "ZLUTY PRUH") }
        assertNull(BagOcrTitles.readRepeatedProductName(listOf(front, unaccented)))
    }

    @Test
    fun `a repeated brand, product description or value inside the retail panel cannot become a title`() {
        val front = repeatTitleLayout(line("Single Serve Ground Coffee", 22, 94, 122, height = 19))
        val back = front.map { it.copy(topPx = it.topPx + 10) }
        assertNull(BagOcrTitles.readRepeatedProductName(listOf(front, back)))

        val note = line("Wild Berries", 30, 129, 83, height = 20)
        val panel = front + note + line("NET WT: 125 g", 25, 167, 80)
        assertNull(BagOcrTitles.readRepeatedProductName(listOf(panel, listOf(note.copy(topPx = 79)))))
    }

    @Test
    fun `declines a repeated roaster logo printed on a separate line from its marker`() {
        val logo = line("Pioneer", 51, 35, 57, height = 20)
        val front = repeatTitleLayout(logo.copy(topPx = 95, heightPx = 27)).drop(1)
        for (marker in listOf("ROASTERS", "COFFEE")) {
            val label = listOf(logo, line(marker, 49, 56, 61)) + front
            assertNull(BagOcrTitles.readRepeatedProductName(listOf(label, listOf(logo.copy(topPx = 70)))))
        }
        val spacedLogo = logo.copy(topPx = 10, heightPx = 10)
        val spacedLabel = listOf(spacedLogo, line("ROASTERS", 49, 39, 61)) + front
        assertNull(BagOcrTitles.readRepeatedProductName(listOf(spacedLabel, listOf(logo.copy(topPx = 70)))))
    }

    @Test
    fun `declines a repeated name already supported as a farm value`() {
        val farm = line("River Slow", 28, 95, 92, height = 18)
        val front = repeatTitleLayout(farm) + line("Farm", 30, 78, 35)
        assertEquals("River Slow", BagOcrDraftFields.read(front).single { it.field == "farm" }.value)
        assertNull(BagOcrTitles.readRepeatedProductName(listOf(front, listOf(farm.copy(topPx = 57)))))
    }

    @Test
    fun `declines two repeated prominent names between the same brand and package details`() {
        val first = line("River Slow", 28, 82, 92, height = 18)
        val second = line("Evening Current", 24, 105, 97, height = 17)
        val front = repeatTitleLayout(first) + second
        val back = listOf(first.copy(topPx = 45), second.copy(topPx = 65))
        assertNull(BagOcrTitles.readRepeatedProductName(listOf(front, back)))
    }

    @Test
    fun `reads two original display lines as one title only inside a bounded label`() {
        val brand = line("ROASTERS", 39, 42, 84, height = 13)
        val upper = line("Long Meadow", 25, 59, 113, height = 25)
        val lower = line("Reserve", 47, 81, 69, height = 20)
        val badge = line("DARK ROAST", 36, 104, 92, height = 13)
        val origin = line("Origin: Peru", 22, 126, 67)
        val process = line("Process: Washed", 62, 149, 86)
        val label = listOf(brand, upper, lower, badge, origin, process)

        val read = BagOcrTitles.readUncaptionedName(label, forEnrichment = true)
        assertEquals("Long Meadow Reserve", read?.value)
        assertEquals("Long Meadow\nReserve", read?.source?.text)
        assertNull(BagOcrTitles.readUncaptionedName(label - brand, forEnrichment = true))
        val sideways = label - lower + lower.copy(leftPx = 110)
        assertNull(BagOcrTitles.readUncaptionedName(sideways, forEnrichment = true))
        val tagline = label - lower + lower.copy(text = "LIMITED EDITION")
        val tagged = BagOcrTitles.readUncaptionedName(tagline, forEnrichment = true)
        assertTrue(tagged == null || tagged.value == "Long Meadow")
    }

    @Test
    fun `localized profiles support a title layout without assigning a roast value`() {
        val brand = line("PRAŽÍRNA", 52, 33, 72)
        val title = line("Lesní Údolí", 29, 55, 112, height = 24)
        val description = line("Jemná espresso směs", 38, 84, 100, height = 13)
        val origin = line("Původ: Brazílie", 31, 108, 91)
        val profile = line("Profil praženi: Vyvážený", 28, 132, 106)
        val label = listOf(brand, title, description, origin, profile)

        assertEquals("Lesní Údolí", BagOcrTitles.readUncaptionedName(label, forEnrichment = true)?.value)
        assertTrue(BagOcrDraftFields.read(label).none { it.field == "roastLevel" })
    }

    private fun repeatTitleLayout(title: OcrTextBlock) = listOf(
        line("North Axis Roasting", 30, 24, 109, height = 18),
        title,
        line("Origin: Peru", 22, 120, 55),
        line("Process: Washed", 62, 148, 77),
    )

    @Test
    fun `early title reading includes a located printed title number`() {
        val title = line("River Stone", 35, 51, 85, height = 22)
        val number = line("No.4", 68, 74, 19)
        val label = (titleLayout + title + number).reversed()

        for (enrichment in listOf(false, true)) {
            val reading = BagOcrTitles.readUncaptionedName(label, forEnrichment = enrichment)
            assertEquals("River Stone No.4", reading?.value)
            assertEquals("River Stone\nNo.4", reading?.source?.text)
            assertEquals(number.topPx + number.heightPx, reading?.source?.let { it.topPx + it.heightPx })
        }

        val unrelatedNumber = number.copy(text = "BATCH No.4", leftPx = 123)
        val otherColumn = number.copy(leftPx = 135)
        assertEquals("River Stone", BagOcrTitles.readUncaptionedName(titleLayout + title + unrelatedNumber)?.value)
        assertEquals("River Stone", BagOcrTitles.readUncaptionedName(titleLayout + title + otherColumn)?.value)
    }

    @Test
    fun `transformed title role keeps its matched original text and crop together`() {
        val original = line("Svítání", 35, 51, 85, height = 22)
        val transformed = titleLayout + original.copy(text = "Svitani")

        assertNull(BagOcrTitles.readUncaptionedName(listOf(original), forEnrichment = true))
        val reading = BagOcrTitles.readCorroboratedTitle(listOf(original), listOf(transformed))
        assertEquals(BagOcrDraftFields.Reading("name", "Svítání", original), reading)

        val punctuated = original.copy(text = "Sví-tání")
        val unrelated = original.copy(text = "Zátiší")
        assertNull(BagOcrTitles.readCorroboratedTitle(listOf(punctuated), listOf(transformed)))
        assertNull(BagOcrTitles.readCorroboratedTitle(listOf(unrelated), listOf(transformed)))
        assertNull(BagOcrTitles.readCorroboratedTitle(emptyList(), listOf(transformed, titleLayout + original)))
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
