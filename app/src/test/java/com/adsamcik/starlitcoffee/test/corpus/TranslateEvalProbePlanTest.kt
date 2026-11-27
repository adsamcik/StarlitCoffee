package com.adsamcik.starlitcoffee.test.corpus

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class TranslateEvalProbePlanTest {

    private val seed: TranslateEvalSeed = generateSequence(File(System.getProperty("user.dir") ?: ".").absoluteFile) {
        it.parentFile
    }
        .map { it.resolve("app/src/androidTest/assets/translate-eval-seed.json") }
        .first { it.isFile }
        .let { TranslateEvalSeedLoader.parse(it.readText()) }

    @Test
    fun `default plan covers every seed term once across all nine languages`() {
        val probes = seed.languages.flatMap { planTranslateEvalProbes(it, seed.chunkSize) }

        assertEquals(9, probes.map { it.language }.toSet().size)
        assertEquals(55, probes.size)
        assertEquals(55, probes.map { it.id }.toSet().size)
        assertEquals(220, probes.sumOf { probe -> probe.expected.values.sumOf { it.size } })

        for (language in seed.languages) {
            val planned = probes.filter { it.language == language.lang }
            assertEquals(language.tastingNotes, planned.flatMap { it.expected["tastingNotes"].orEmpty() })
            assertEquals(language.process, planned.flatMap { it.expected["process"].orEmpty() })
            assertEquals(language.roastLevel, planned.flatMap { it.expected["roastLevel"].orEmpty() })
            assertEquals(language.origin, planned.flatMap { it.expected["origin"].orEmpty() })
        }
    }

    @Test
    fun `each planned term appears under its localized label caption`() {
        for (language in seed.languages) {
            val captions = mapOf(
                "tastingNotes" to language.labels.notes,
                "process" to language.labels.process,
                "roastLevel" to language.labels.roast,
                "origin" to language.labels.origin,
            )
            for (probe in planTranslateEvalProbes(language, seed.chunkSize)) {
                for ((field, caption) in captions) {
                    val prefix = "$caption: "
                    val actual = probe.label.lineSequence()
                        .filter { it.startsWith(prefix) }
                        .map { it.removePrefix(prefix) }
                        .toList()
                    val expected = probe.expected[field]?.joinToString(", ") { it.src }
                    assertEquals("${probe.id}/$field", listOfNotNull(expected), actual)
                }
            }
        }
    }
}
