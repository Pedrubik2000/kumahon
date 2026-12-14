package chimahon.anilist

enum class Length(val gt: Int?, val lt: Int?) {
    SHORT(null, 6), MEDIUM(5, 16), LONG(15, 31), VERY_LONG(30, null);

    fun contains(volumes: Int?): Boolean =
        volumes != null && volumes > 0 && (gt == null || volumes > gt) && (lt == null || volumes < lt)
}

object LocalVolumes {
    fun here(numbers: List<Double>, total: Int?, learned: Boolean = false): Int {
        if (total == null) return numbers.size
        var top = total
        if (learned) while ((top + 1).toDouble() in numbers) top++
        return numbers.count { it >= 1 && it <= top }
    }

    fun unread(numbers: List<Double>, readHere: List<Boolean>, progress: Int): Int =
        numbers.indices.count { i -> !(readHere.getOrElse(i) { false } || numbers[i] >= 1 && numbers[i] <= progress) }
}
