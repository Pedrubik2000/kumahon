package chimahon.ocr

fun interface PageRecognizer {
    suspend fun recognize(bytes: ByteArray, language: OcrLanguage): List<OcrResult>
}

suspend fun PageRecognizer.pageBlocks(
    bytes: ByteArray,
    language: OcrLanguage,
    blockLanguage: String = "",
): List<OcrTextBlock> = retryOcr { recognize(bytes, language) }.dropNonJapanese(language).toTextBlocks(blockLanguage)

private val japaneseChar = Regex("[぀-ヿ㐀-䶿一-鿿豈-﫿ｦ-ﾟ々〆]")

fun List<OcrResult>.dropNonJapanese(language: OcrLanguage): List<OcrResult> =
    if (language == OcrLanguage.JAPANESE) filter { japaneseChar.containsMatchIn(it.text) } else this
