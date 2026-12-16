package com.apptamer.app

import android.os.BatteryManager
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import java.util.Locale

interface Screen {
    val view: View
    fun refresh()
}

class BatteryScreen(private val act: AppCompatActivity) : Screen {
    private val d = act.resources.displayMetrics.density
    private val adapter = RowAdapter(
        onClick = { r -> r.pkg?.let { AppActionsDialog.show(act, it) { refresh() } } }
    )
    private val header = TextView(act).apply {
        setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
    }
    private var sortBackground = false
    private var shareBtn: View? = null
    private var report: BatteryStats.Report? = null
    private var lastRaw: String = ""
    @Volatile private var rowErrors = 0
    @Volatile private var lastRowError: String? = null

    private fun shareRaw() {
        val stats = lastRaw.lines()
        val i = stats.indexOfFirst { it.contains("Estimated power use") }
        val excerpt = (if (i >= 0) stats.drop(i).take(300) else stats.take(300)).joinToString("\n")
        val checkin = lastRaw.substringAfter("===== checkin =====", "").lines()
            .filter { it.contains(",pwi,") }.take(100).joinToString("\n")
        act.startActivity(android.content.Intent.createChooser(
            android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_TEXT, excerpt + "\n\n--- checkin pwi ---\n" + checkin),
            "Share battery stats"))
    }

    override val view: View = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        val p = (16 * d).toInt()
        val top = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(p, p / 2, p, 0)
        }
        top.addView(header)
        val chips = ChipGroup(act).apply { isSingleSelection = true; isSelectionRequired = true }
        val total = Chip(act, null, com.google.android.material.R.attr.chipStyle).apply {
            text = "Total drain"; isCheckable = true; isChecked = true; id = View.generateViewId()
        }
        val bg = Chip(act, null, com.google.android.material.R.attr.chipStyle).apply {
            text = "Background drain"; isCheckable = true; id = View.generateViewId()
        }
        chips.addView(total); chips.addView(bg)
        chips.setOnCheckedStateChangeListener { _, ids ->
            sortBackground = ids.contains(bg.id); render()
        }
        val refreshBtn = MaterialButton(act, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
            text = "Refresh"; setOnClickListener { refresh() }
        }
        val shareBtn = MaterialButton(act, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
            text = "Share raw stats (for troubleshooting)"; setOnClickListener { shareRaw() }
        }
        this@BatteryScreen.shareBtn = shareBtn
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(chips, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(refreshBtn)
        top.addView(row)
        top.addView(shareBtn)
        addView(top)
        addView(RecyclerView(act).apply {
            layoutManager = LinearLayoutManager(act)
            adapter = this@BatteryScreen.adapter
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun level(): Int = act.getSystemService(BatteryManager::class.java)
        .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

    override fun refresh() {
        header.text = "Battery ${level()}% · reading battery stats…"
        Bg.run({
            val text = Shell.exec("dumpsys batterystats --charged")
            lastRaw = text
            var rep = BatteryStats.parse(text)
            if (rep.uids.isEmpty()) {
                val checkin = Shell.exec("dumpsys batterystats --checkin --charged")
                lastRaw = text + "\n\n===== checkin =====\n" + checkin
                rep = rep.copy(uids = BatteryStats.parseCheckin(checkin))
            }
            rep
        }) { r ->
            r.onSuccess { report = it; render() }
                .onFailure {
                    report = null
                    header.text = "Battery ${level()}%\n${it.message ?: it}"
                    adapter.rows = emptyList()
                }
        }
    }

    private fun bgOf(u: BatteryStats.UidDrain) = (u.bg ?: 0.0) + (u.fgs ?: 0.0)

    private fun render() {
        val rep = report ?: return
        val pm = act.packageManager
        val hasBg = rep.uids.any { it.bg != null }
        header.text = buildString {
            append("Battery ${level()}%")
            rep.timeOnBattery?.let { append(" · on battery for $it") }
            if (rep.computedDrain != null && rep.capacity != null)
                append("\nUsed ≈ ${rep.computedDrain.toInt()} of ${rep.capacity.toInt()} mAh since last full charge")
            if (sortBackground && !hasBg) append("\n(This Android version doesn't split foreground/background; showing totals.)")
            append("\nTap an app to restrict it.")
        }
        val sorted = if (sortBackground && hasBg) rep.uids.sortedByDescending { bgOf(it) } else rep.uids
        val metric: (BatteryStats.UidDrain) -> Double = if (sortBackground && hasBg) ::bgOf else { u -> u.total }
        val max = sorted.maxOfOrNull(metric)?.takeIf { it > 0 } ?: 1.0
        val drain = rep.computedDrain?.takeIf { it > 0 }
        rowErrors = 0
        header.append("\nFound ${rep.uids.size} entries in battery stats.")

        Bg.run({
            sorted.filter { metric(it) >= 0.05 }.take(80).mapNotNull { u -> runCatching {
                val pkgs = pm.getPackagesForUid(u.uid)?.toList().orEmpty()
                val sysName = BatteryStats.systemUidName(u.uid)
                val main = pkgs.firstOrNull()
                val ai = main?.let { Actions.appInfo(act, it) }
                val title = when {
                    sysName != null -> sysName
                    ai != null -> pm.getApplicationLabel(ai).toString() + if (pkgs.size > 1) " +${pkgs.size - 1}" else ""
                    else -> "UID ${u.uid}"
                }
                val sub = buildString {
                    if (u.bg != null || u.fgs != null) append(String.format(Locale.US, "bg %.1f · fg service %.1f · fg %.1f", u.bg ?: 0.0, u.fgs ?: 0.0, u.fg ?: 0.0))
                    drain?.let { append(String.format(Locale.US, "%s%.1f%% of drain", if (isNotEmpty()) " · " else "", 100 * u.total / it)) }
                }
                Row(
                    key = u.uid.toString(),
                    pkg = if (sysName == null && pkgs.size == 1) main else null,
                    title = title,
                    subtitle = sub,
                    value = String.format(Locale.US, "%.1f mAh", metric(u)),
                    icon = ai?.let { runCatching { pm.getApplicationIcon(it) }.getOrNull() } ?: act.getDrawable(R.drawable.ic_battery),
                    bar = (1000 * metric(u) / max).toInt(),
                )
            }.onFailure { rowErrors++; lastRowError = it.toString() }.getOrNull() }
        }) { r -> r.onFailure { header.append("\nError building list: $it") }.onSuccess {
            adapter.rows = it
            if (rowErrors > 0) header.append("\n$rowErrors rows failed: $lastRowError")
            if (it.isEmpty()) header.append("\nNo per-app data found — tap \"Share raw stats\" and send it.")
        } }
    }
}
