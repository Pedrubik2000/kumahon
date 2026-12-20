package chimahon.ocr

import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

class SplitBlocksTest {
    @Test
    fun `captions side by side under two portraits become two blocks`() {
        fun row(text: String, x0: Float, y: Float, x1: Float) = text to OcrLineGeometry(x0, y, x1, y + 0.013f)
        val merged = block(
            row("ユーヴァ", 0.660f, 0.188f, 0.803f),
            row("ミンサーベル", 0.367f, 0.188f, 0.582f),
            row("イグネリアの叔母であり、近衛戦", 0.365f, 0.215f, 0.575f),
            row("召集に応じ、近衛戦団の団員", 0.624f, 0.216f, 0.830f),
            row("団団長。議会により王都へ帰還", 0.367f, 0.233f, 0.579f),
            row("に任命された。とても力持ち。", 0.627f, 0.233f, 0.810f),
            row("させられた。", 0.365f, 0.253f, 0.443f),
        ).copy(vertical = false)
        merged.splitsApart() shouldBe true
        val parts = merged.splitApart()
        parts.map { it.lines } shouldBe listOf(
            listOf("ミンサーベル", "イグネリアの叔母であり、近衛戦", "団団長。議会により王都へ帰還", "させられた。"),
            listOf("ユーヴァ", "召集に応じ、近衛戦団の団員", "に任命された。とても力持ち。"),
        )
        parts[0].xmax shouldBe 0.582f
    }

    private fun block(vararg lines: Pair<String, OcrLineGeometry>) = OcrTextBlock(
        lines.minOf { it.second.xmin }, lines.minOf { it.second.ymin }, lines.maxOf { it.second.xmax }, lines.maxOf { it.second.ymax },
        lines.map { it.first },
        vertical = true,
        lineGeometries = lines.map { it.second },
    )

    private val gagaan = OcrLineGeometry(0.41065615f, 0.70165163f, 0.4817673f, 0.87977666f, 0.20568846f)
    private val shorui = OcrLineGeometry(0.54884005f, 0.788288f, 0.56884f, 0.8593818f, 0.055358883f)
    private val hougaii = OcrLineGeometry(0.5188565f, 0.7882868f, 0.5388565f, 0.84609926f, 0.045074463f)

    private val merged = block("書類整理の" to shorui, "方がいい" to hougaii, "ガガーン" to gagaan)

    private val page61 = listOf(
        block(
            "そんな男" to OcrLineGeometry(0.51112103f, 0.07265444f, 0.53667665f, 0.14218569f),
            "より" to OcrLineGeometry(0.4844527f, 0.07187319f, 0.5011194f, 0.10937318f),
        ),
        block(
            "ヤサシク" to OcrLineGeometry(0.32332557f, 0.16562621f, 0.3455478f, 0.23593871f),
            "するからさ" to OcrLineGeometry(0.29339308f, 0.16483556f, 0.31783754f, 0.25311682f),
        ),
        block(
            "トイレ掃除か" to OcrLineGeometry(0.6522243f, 0.70468724f, 0.6744466f, 0.78984344f),
            "一人で書類整理か" to OcrLineGeometry(0.62313646f, 0.7125196f, 0.6442476f, 0.81642586f),
            "だったら" to OcrLineGeometry(0.5999954f, 0.7054694f, 0.6177732f, 0.7625007f),
        ),
        merged,
    )

    private val cross = OcrTextBlock(
        0.69987595f, 0.5540034f, 0.83629364f, 0.62134147f,
        listOf("", "穏便に", "済まない", "でしょ。"),
        vertical = true,
        lineGeometries = listOf(
            OcrLineGeometry(0.81111f, 0.5540034f, 0.83629364f, 0.5906961f),
            OcrLineGeometry(0.7701888f, 0.5573356f, 0.7953725f, 0.604669f),
            OcrLineGeometry(0.731319f, 0.55467474f, 0.7554533f, 0.62134147f),
            OcrLineGeometry(0.69987595f, 0.5540034f, 0.7261089f, 0.61333674f),
        ),
    )

    @Test
    fun `a sound effect Lens joined to the bubble beside it becomes its own box`() {
        val parts = merged.splitApart()
        parts.map { it.lines } shouldBe listOf(listOf("ガガーン"), listOf("書類整理の", "方がいい"))
        parts[0].xmax shouldBe gagaan.xmax
        parts[1].xmin shouldBe hougaii.xmin
        parts[1].xmax shouldBe shorui.xmax
        parts[1].ymin shouldBe hougaii.ymin
        parts[1].ymax shouldBe shorui.ymax
    }

    @Test
    fun `the bubble keeps its words after Hayai reads each box`() {
        val parts = merged.splitApart()
        withHayaiTexts(parts, listOf("ガガーン", "書類整理の方がいい")).map { it.lines } shouldBe
            listOf(listOf("ガガーン"), listOf("書類整理の", "方がいい"))
    }

    @Test
    fun `the page's real bubbles stay whole`() {
        page61.filter { it.splitsApart() } shouldBe listOf(merged)
        cross.splitsApart() shouldBe false
    }

    @Test
    fun `a cached page with a joined box is read again`() {
        val storage = object : OcrFileStorage {
            var text: String? = null
            override fun read() = text
            override fun write(text: String): Boolean {
                this.text = text
                return true
            }
            override fun delete() {
                text = null
            }
        }
        val file = OcrFile(storage, Json { ignoreUnknownKeys = true })
        file.savePage(61, OcrPageData(page61, "ja", engine = HAYAI_ENGINE))
        file.savePage(62, OcrPageData(page61.dropLast(1), "ja", engine = HAYAI_ENGINE))
        file.load()!!.pages.keys shouldBe setOf(62)
    }
}
