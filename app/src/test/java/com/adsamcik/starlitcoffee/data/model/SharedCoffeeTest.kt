package com.adsamcik.starlitcoffee.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SharedCoffeeTest {
    @Test
    fun `coffee file preserves the text and editable identity`() {
        val coffee = SharedCoffee("La Esperanza · 艾斯佩兰萨", "Pražírna", "Origin: Colombia\nV60 · 18 g")
        val received = SharedCoffeeFile.read(SharedCoffeeFile.encode(coffee).byteInputStream())

        assertEquals(coffee, received)
        assertEquals("La Esperanza · 艾斯佩兰萨\n\nPražírna\n\nOrigin: Colombia\nV60 · 18 g", received.asText())
    }

    @Test
    fun `unrelated unsupported and incomplete files are rejected`() {
        val valid = SharedCoffeeFile.encode(SharedCoffee("El Cedro", null, ""))
        for (invalid in listOf(
            """{"name":"El Cedro"}""",
            valid.replace("starlit-coffee", "another-app"),
            valid.replace("\"version\":1", "\"version\":2"),
            valid.replace("El Cedro", " "),
            valid.dropLast(1),
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                SharedCoffeeFile.read(invalid.byteInputStream())
            }
        }
    }

    @Test
    fun `import rejects an oversized document with a valid prefix`() {
        val valid = SharedCoffeeFile.encode(SharedCoffee("El Cedro", null, ""))
        val oversized = valid + " ".repeat(24 * 1024)
        assertThrows(IllegalArgumentException::class.java) {
            SharedCoffeeFile.read(oversized.byteInputStream())
        }
    }
}
