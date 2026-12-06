package com.adsamcik.starlitcoffee.data.model

import java.io.InputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Portable reference content. Details are kept as readable notes in the sender's language. */
@Serializable
internal data class SharedCoffee(
    val name: String,
    val roaster: String?,
    val details: String,
) {
    fun asText(): String = listOfNotNull(name, roaster, details.takeIf(String::isNotBlank))
        .joinToString("\n\n")
}

internal object SharedCoffeeFile {
    @Serializable
    private data class Document(val format: String, val version: Int, val coffee: SharedCoffee)

    private const val FORMAT = "starlit-coffee"
    private const val VERSION = 1
    // The reviewed document also needs to fit in Android's saved navigation state.
    private const val MAX_BYTES = 24 * 1024

    // Android Bluetooth file transfer accepts text/plain and checks the filename suffix.
    const val MIME_TYPE = "text/plain"
    const val EXTENSION = ".starlitcoffee.txt"

    fun encode(coffee: SharedCoffee): String {
        require(coffee.name.isNotBlank())
        return Json.encodeToString(Document(FORMAT, VERSION, coffee)).also {
            require(it.encodeToByteArray().size <= MAX_BYTES)
        }
    }

    fun read(input: InputStream): SharedCoffee {
        val bytes = ByteArray(MAX_BYTES + 1)
        var size = 0
        while (size < bytes.size) {
            val count = input.read(bytes, size, bytes.size - size)
            if (count < 0) break
            size += count
        }
        require(size <= MAX_BYTES)
        return decode(bytes.decodeToString(endIndex = size, throwOnInvalidSequence = true))
    }

    fun decode(encoded: String): SharedCoffee {
        require(encoded.encodeToByteArray().size <= MAX_BYTES)
        val document = Json.decodeFromString<Document>(encoded)
        require(document.format == FORMAT && document.version == VERSION)
        require(document.coffee.name.isNotBlank())
        return document.coffee
    }
}
