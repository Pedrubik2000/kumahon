package com.canopus.chimareader.data

import android.content.Context
import android.net.Uri
import java.io.File

object FontManager {
    val defaultFonts = listOf("System Serif", "System Sans-Serif")

    const val KANJI_STROKE_FONT_NAME = "KanjiStrokeOrders"
    const val KANJI_STROKE_FONT_URL = "https://drive.google.com/uc?export=download&id=1TELymEhF0YMK0Ma-fQlpHNmZLg9Xw3zx"

    fun getFontsDir(context: Context): File {
        val dir = File(context.filesDir, "fonts")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun getFontFile(context: Context, fontName: String): File? {
        val dir = getFontsDir(context)
        return dir.listFiles()?.find { it.nameWithoutExtension == fontName }
    }

    fun getKanjiStrokeFontFile(context: Context): File {
        return File(getFontsDir(context), "$KANJI_STROKE_FONT_NAME.ttf")
    }

    fun hasKanjiStrokeFont(context: Context): Boolean {
        return getKanjiStrokeFontFile(context).exists()
    }

    private fun getFileName(context: Context, uri: Uri): String? {
        var result: String? = null
        if (uri.scheme == "content") {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex("_display_name")
                    if (index >= 0) {
                        result = cursor.getString(index)
                    }
                }
            }
        }
        if (result == null) {
            result = uri.path?.let { File(it).name }
        }
        return result
    }
}
