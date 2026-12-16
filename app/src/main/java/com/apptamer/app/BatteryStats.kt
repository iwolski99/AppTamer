package com.apptamer.app

/**
 * Parses `dumpsys batterystats --charged` (power use since the last full charge).
 * The "Estimated power use (mAh)" section lists each UID, e.g. on Android 13+:
 *     UID u0a250: 52.1 fg: 30.0 bg: 20.1 fgs: 2.0 cached: 0 ( cpu=20.1 wakelock=... )
 * and on older versions:
 *     Uid u0a250: 52.1 ( cpu=20.1 wake=... )
 */
object BatteryStats {

    data class UidDrain(val uid: Int, val total: Double, val fg: Double?, val bg: Double?, val fgs: Double?)

    data class Report(
        val capacity: Double?,
        val computedDrain: Double?,
        val actualDrain: String?,
        val timeOnBattery: String?,
        val uids: List<UidDrain>,
    )

    // "UID u0a250: 52.1 ..." / "Uid 1000: 3,4 ..." anywhere on a line (case and decimal comma tolerant)
    private val uidLine = Regex("""\buid\s+(u\d+a\d+|u\d+i\d+|\d+)\s*:\s*([\d]+(?:[.,]\d+)?)(.*)$""", RegexOption.IGNORE_CASE)
    private val fgRe = Regex("""\bfg:\s*([\d]+(?:[.,]\d+)?)""")
    private val bgRe = Regex("""\bbg:\s*([\d]+(?:[.,]\d+)?)""")
    private val fgsRe = Regex("""\bfgs:\s*([\d]+(?:[.,]\d+)?)""")
    private val capRe = Regex("""Capacity:\s*([\d.]+)""")
    private val compRe = Regex("""Computed drain:\s*([\d.]+)""")
    private val actualRe = Regex("""actual drain:\s*([\d.\-]+)""")
    private val timeRe = Regex("""Time on battery:\s*([^(\n]+)""")
    private val userAppRe = Regex("""^u(\d+)a(\d+)$""")

    private fun num(s: String?) = s?.replace(',', '.')?.toDoubleOrNull()

    fun uidFromLabel(label: String): Int? {
        label.toIntOrNull()?.let { return it }
        userAppRe.matchEntire(label.lowercase())?.let { m ->
            val user = m.groupValues[1].toInt()
            val app = m.groupValues[2].toInt()
            return user * 100_000 + 10_000 + app
        }
        return null // isolated (u0i..) and shared-gid UIDs are skipped
    }

    /** Parse the human-readable `dumpsys batterystats --charged` output. */
    fun parse(text: String): Report {
        val lines = text.lines()
        val start = lines.indexOfFirst { it.contains("Estimated power use") }
        require(start >= 0) { "No power estimates in batterystats (the phone may have just charged)" }
        val headerIndent = lines[start].indexOfFirst { !it.isWhitespace() }

        var capacity: Double? = null
        var computed: Double? = null
        var actual: String? = null
        val seen = LinkedHashMap<Int, UidDrain>()

        for (i in start + 1 until lines.size) {
            val line = lines[i]
            if (line.isBlank()) continue
            val indent = line.indexOfFirst { !it.isWhitespace() }
            // Stop at the next top-level section, but only once we've collected app rows,
            // because some Android builds print the per-app list in a sibling section.
            if (indent <= headerIndent && seen.isNotEmpty() && !line.contains("UID", true)) break
            if (i - start > 4000) break
            capRe.find(line)?.let { capacity = capacity ?: num(it.groupValues[1]) }
            compRe.find(line)?.let { computed = computed ?: num(it.groupValues[1]) }
            actualRe.find(line)?.let { actual = actual ?: it.groupValues[1] }
            val m = uidLine.find(line) ?: continue
            val uid = uidFromLabel(m.groupValues[1]) ?: continue
            if (uid in seen) continue
            val rest = m.groupValues[3].substringBefore('(')
            seen[uid] = UidDrain(
                uid = uid,
                total = num(m.groupValues[2]) ?: 0.0,
                fg = num(fgRe.find(rest)?.groupValues?.get(1)),
                bg = num(bgRe.find(rest)?.groupValues?.get(1)),
                fgs = num(fgsRe.find(rest)?.groupValues?.get(1)),
            )
        }
        val time = timeRe.find(text)?.groupValues?.get(1)?.trim()
        return Report(capacity, computed, actual, time, seen.values.sortedByDescending { it.total })
    }

    /**
     * Fallback: the machine-readable `--checkin` format, which is stable across versions.
     * Per-app power lines look like:  9,10250,l,pwi,uid,52.1,0,...
     */
    fun parseCheckin(text: String): List<UidDrain> {
        val out = LinkedHashMap<Int, Double>()
        text.lineSequence().forEach { line ->
            val f = line.split(',')
            if (f.size >= 6 && f[3] == "pwi" && f[4] == "uid") {
                val uid = f[1].toIntOrNull() ?: return@forEach
                val mah = f[5].toDoubleOrNull() ?: return@forEach
                out[uid] = (out[uid] ?: 0.0) + mah
            }
        }
        return out.map { (uid, mah) -> UidDrain(uid, mah, null, null, null) }.sortedByDescending { it.total }
    }

    /** Friendly names for system UIDs that don't map to a single app. */
    fun systemUidName(uid: Int): String? = when (uid) {
        0 -> "Kernel / root"
        1000 -> "Android System"
        1001 -> "Phone / radio"
        1002 -> "Bluetooth"
        1010 -> "Wi-Fi"
        1013 -> "Media server"
        1041 -> "Audio server"
        1047 -> "Camera server"
        1073 -> "Network stack"
        2000 -> "Shell (ADB / Shizuku)"
        else -> null
    }
}
