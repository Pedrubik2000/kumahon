package eu.kanade.tachiyomi.ui.glass.popup

import eu.kanade.tachiyomi.ui.glass.popup.WordCardLogic.Cand
import eu.kanade.tachiyomi.ui.glass.popup.WordCardLogic.Kind
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class WordCardLogicTest {
    private val all = listOf(
        Cand("書ける", "かける", "書ける"), Cand("書ける", "かきける", "書ける"), Cand("書く", "かく", "書"),
        Cand("書けると", "かけると", "書けると"), Cand("掛ける", "かける", "書けると"), Cand("下", "した", "書"),
    )

    @Test
    fun `alternatives group by reading, shorter and other words`() {
        val g = WordCardLogic.groups(all, 0)
        g.map { it.kind } shouldBe listOf(Kind.READINGS, Kind.SHORTER, Kind.WORDS)
        g.map { it.indices } shouldBe listOf(listOf(1), listOf(2, 5), listOf(3, 4))
        WordCardLogic.groups(all.take(1), 0) shouldBe emptyList()
        WordCardLogic.groups(all, 2).first().indices shouldBe listOf(0, 1) // the shown one never repeats
        // one row per word under SHORTER: 給 with many readings is one row
        WordCardLogic.groups(listOf(Cand("給食", "きゅうしょく", "給食"), Cand("給", "きゅう", "給"), Cand("給", "こう", "給")), 0).single().indices shouldBe listOf(1)
        // a sub-entry with the same word and reading (給食センター under 給食) is not another reading
        WordCardLogic.groups(listOf(Cand("給食", "きゅうしょく", "給食"), Cand("給食", "きゅうしょく", "給食"), Cand("給食", "きゅうしょくせんたー", "給食"), Cand("給食", "", "給食"), Cand("給食", "キフショク", "給食"), Cand("給食", "キフしょく", "給食")), 0) shouldBe emptyList()
    }

    @Test
    fun `four rows or more fold to two`() {
        val g = WordCardLogic.groups(all, 0) // 5 rows
        val (shown, more) = WordCardLogic.fold(g, false)
        shown.map { it.indices } shouldBe listOf(listOf(1), listOf(2))
        more shouldBe 3
        WordCardLogic.fold(g, true) shouldBe (g to 0)
        WordCardLogic.fold(WordCardLogic.groups(all.take(3), 0), false).second shouldBe 0
    }

    @Test
    fun `particles open no card`() {
        for (p in listOf("は", "が", "を", "に", "の", "へ", "で", "と", "も", "や", "か", "て", "って", " は ")) WordCardLogic.opensCard(p) shouldBe false
        for (n in listOf("", "あ", "々", "第3回", "12", "。", "abc")) WordCardLogic.opensCard(n) shouldBe false
        for (w in listOf("食べる", "はい", "猫", "ねこ", "から")) WordCardLogic.opensCard(w) shouldBe true
    }
}
