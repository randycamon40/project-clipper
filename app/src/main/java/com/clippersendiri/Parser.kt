package com.clippersendiri

data class Moment(val start: Int, val end: Int, val hook: String, val score: Int)

fun secs(t: String) = t.replace(" ", "").split(":").fold(0) { a, p -> a * 60 + (p.toIntOrNull() ?: 0) }
fun clock(s: Int) = "%02d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)

fun parseMoments(raw: String, duration: Int): List<Moment> {
    val text = raw.replace('“', '"').replace('”', '"')
    fun key(k: String) = k.toList().joinToString("[\\s_]*") + "[\"'\\s]*:\\s*"
    fun find(body: String, k: String, value: String) =
        Regex(key(k) + value, RegexOption.IGNORE_CASE).find(body)?.groupValues?.get(1)
    val time = "[\"']?\\s*(\\d[\\d\\s]*(?::[\\d\\s]+){1,2})"
    val all = Regex("\\{[^{}]*\\}").findAll(text).mapNotNull { m ->
        val s = find(m.value, "starttime", time) ?: return@mapNotNull null
        val e = find(m.value, "endtime", time) ?: return@mapNotNull null
        Moment(secs(s), secs(e),
            find(m.value, "hooktext", "\"((?:\\\\.|[^\"\\\\])*)\"")?.replace("\\\"", "\"") ?: "Clip",
            find(m.value, "score", "[\"']?(\\d+)")?.toIntOrNull() ?: 0)
    }.filter { it.start < it.end && it.end <= duration }.sortedByDescending { it.score }
    val kept = mutableListOf<Moment>()
    for (m in all) if (kept.none {
            minOf(it.end, m.end) - maxOf(it.start, m.start) > minOf(it.end - it.start, m.end - m.start) / 2
        }) kept += m
    return kept
}
