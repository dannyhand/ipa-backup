package us.dannyhand.ipabackup.util

/**
 * Version names as the app uses them: x.y.z, optionally "-beta.N" (a leading "v", as in release tags, is ignored).
 * A release is newer than any of its betas: 3.11.0 > 3.11.0-beta.11 > 3.11.0-beta.2 > 3.10.0.
 */
object Versions {
    private data class V(val nums: List<Int>, val pre: List<String>?)

    private fun parse(s: String): V? {
        val t = s.trim().removePrefix("v").removePrefix("V")
        val main = t.substringBefore('-').substringBefore('+')
        val nums = main.split('.').map { it.toIntOrNull() ?: return null }
        if (nums.isEmpty()) return null
        val pre = if ('-' in t) t.substringAfter('-').substringBefore('+').split('.') else null
        return V(nums, pre)
    }

    /** Negative, zero or positive as [a] is older than, the same as, or newer than [b]; null if either can't be read. */
    fun compare(a: String, b: String): Int? {
        val x = parse(a) ?: return null
        val y = parse(b) ?: return null
        for (i in 0 until maxOf(x.nums.size, y.nums.size)) {
            val d = x.nums.getOrElse(i) { 0 } - y.nums.getOrElse(i) { 0 }
            if (d != 0) return d
        }
        if (x.pre == null || y.pre == null) return (if (x.pre == null) 1 else 0) - (if (y.pre == null) 1 else 0)
        for (i in 0 until maxOf(x.pre.size, y.pre.size)) {
            val p = x.pre.getOrNull(i) ?: return -1
            val q = y.pre.getOrNull(i) ?: return 1
            val pn = p.toIntOrNull()
            val qn = q.toIntOrNull()
            val d = if (pn != null && qn != null) pn - qn else p.compareTo(q)
            if (d != 0) return d
        }
        return 0
    }

    fun isNewer(candidate: String, current: String) = (compare(candidate, current) ?: 0) > 0
}
