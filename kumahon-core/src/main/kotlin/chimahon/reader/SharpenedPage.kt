package chimahon.reader

object SharpenedPage {
    const val ALIGNMENT_HEADER = "X-Kumahon-Aligned"

    fun needsAlignment(model: String) = model == "mangajanai48" || model == "illustrationjanai"

    fun cacheName(model: String) = if (needsAlignment(model)) "$model-aligned" else model

    fun accepts(model: String, header: String?) = !needsAlignment(model) || header == "1"
}
