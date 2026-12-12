package chimahon.mine

import kumahub.srs.CardWire
import kumahub.srs.Srs
import kumahub.srs.WordKey
import org.json.JSONObject

object KumapieWire {
    fun card(word: String, reading: String, sentence: String, meaning: String, show: String?, episode: String?, image: String?, now: Long): CardWire.Wire? {
        val fields = JSONObject().put("Reading", reading).apply { if (image != null) put("Image", "<img src=\"$image\">") }.toString()
        return CardWire.of(Srs.Card(0, 0, 0, WordKey.furigana(word, reading), sentence, meaning, fields, "kumahon", show, episode, null, now, now, null, null, null, null))
    }

    fun card(m: MineCard, meaning: String, image: String?, now: Long) = card(m.word, m.reading, m.sentence, meaning, m.show, m.episode, image, now)

    fun context(m: MineCard, image: String?, time: Long): JSONObject =
        JSONObject().put("time", time).put("title", m.show ?: JSONObject.NULL).put("volume", m.episode ?: JSONObject.NULL)
            .put("page", JSONObject.NULL).put("sentence", m.sentence).put("image", image ?: JSONObject.NULL)
}
