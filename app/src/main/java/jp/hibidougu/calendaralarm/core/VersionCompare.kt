package jp.hibidougu.calendaralarm.core

/** Semantic-ish version comparison for the GitHub Releases update checker. */
object VersionCompare {

    /** Parses "v1.2.3", "1.2", "1.2.3-beta" into numeric parts. Non-numeric suffixes are ignored. */
    fun parse(version: String): List<Int> {
        val cleaned = version.trim().removePrefix("v").removePrefix("V")
        if (cleaned.isEmpty()) return listOf(0)
        return cleaned.split(".").map { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
    }

    /** Returns >0 if a > b, <0 if a < b, 0 if equal. */
    fun compare(a: String, b: String): Int {
        val pa = parse(a)
        val pb = parse(b)
        val size = maxOf(pa.size, pb.size)
        for (i in 0 until size) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    fun isNewer(latest: String, current: String): Boolean = compare(latest, current) > 0
}
