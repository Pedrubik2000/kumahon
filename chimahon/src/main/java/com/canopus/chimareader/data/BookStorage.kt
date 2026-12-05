package com.canopus.chimareader.data

import java.io.File

/** Trim 3: what is left of the novel storage: the JSON load/save the manga / Anki stats files use. */
object BookStorage {

    inline fun <reified T> save(`object`: T, directory: File, fileName: String) where T : Any {
        val targetFile = File(directory, fileName)
        directory.mkdirs()
        val data = kotlinx.serialization.json.Json.encodeToString(
            kotlinx.serialization.serializer<T>(),
            `object`,
        )
        targetFile.writeText(data)
    }

    inline fun <reified T> load(directory: File, fileName: String): T? {
        val file = File(directory, fileName)
        if (!file.exists()) return null
        return try {
            kotlinx.serialization.json.Json.decodeFromString<T>(file.readText())
        } catch (e: Exception) {
            null
        }
    }
}
