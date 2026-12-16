package com.apptamer.app

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Debloater: Samsung bloat list, all system/user apps, and removed/disabled apps. */
class AppsScreen(private val act: AppCompatActivity) : Screen {
    private enum class Filter { BLOAT, SYSTEM, USER, OFF }

    private data class App(val ai: ApplicationInfo, val label: String) {
        val pkg: String get() = ai.packageName
    }

    private val d = act.resources.displayMetrics.density
    private var filter = Filter.BLOAT
    private var query = ""
    private var apps: List<App> = emptyList()
    private val iconCache = HashMap<String, android.graphics.drawable.Drawable?>()

    private val adapter = RowAdapter(onClick = { r -> r.pkg?.let { AppActionsDialog.show(act, it) { refresh() } } })
    private val info = TextView(act).apply {
        setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
    }
    private val bulk = MaterialButton(act, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
        text = "Disable all ✅ Safe apps…"
        setOnClickListener { bulkDisable() }
    }

    override val view: View = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        val p = (16 * d).toInt()
        val top = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(p, p / 2, p, 0) }
        top.addView(EditText(act).apply {
            hint = "Search apps or package names"
            isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { query = s?.toString().orEmpty().trim(); render() }
            })
        })
        val chips = ChipGroup(act).apply { isSingleSelection = true; isSelectionRequired = true }
        val chipFor = mutableMapOf<Int, Filter>()
        listOf(Filter.BLOAT to "Samsung bloat", Filter.SYSTEM to "System", Filter.USER to "My apps", Filter.OFF to "Disabled / removed")
            .forEach { (f, t) ->
                val c = Chip(act, null, com.google.android.material.R.attr.chipStyle).apply {
                    text = t; isCheckable = true; id = View.generateViewId(); isChecked = f == Filter.BLOAT
                }
                chipFor[c.id] = f
                chips.addView(c)
            }
        chips.setOnCheckedStateChangeListener { _, ids ->
            filter = ids.firstOrNull()?.let { chipFor[it] } ?: Filter.BLOAT
            render()
        }
        top.addView(android.widget.HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        })
        top.addView(info)
        top.addView(bulk)
        addView(top)
        addView(RecyclerView(act).apply {
            layoutManager = LinearLayoutManager(act)
            adapter = this@AppsScreen.adapter
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    override fun refresh() {
        Catalog.refreshDynamic(act)
        info.text = "Loading apps…"
        Bg.run({
            val pm = act.packageManager
            pm.getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES or PackageManager.MATCH_DISABLED_COMPONENTS)
                .map { App(it, pm.getApplicationLabel(it).toString()) }
                .sortedBy { it.label.lowercase() }
        }) { r -> r.onSuccess { apps = it; render() } }
    }

    private fun icon(ai: ApplicationInfo) = iconCache.getOrPut(ai.packageName) {
        runCatching { act.packageManager.getApplicationIcon(ai) }.getOrNull()
    }

    private fun render() {
        val q = query.lowercase()
        val list = when (filter) {
            Filter.BLOAT -> {
                val byPkg = apps.associateBy { it.pkg }
                Catalog.bloat.mapNotNull { byPkg[it.pkg] }
            }
            Filter.SYSTEM -> apps.filter { Actions.isSystem(it.ai) && Actions.isInstalledForUser(it.ai) }
            Filter.USER -> apps.filter { !Actions.isSystem(it.ai) && Actions.isInstalledForUser(it.ai) }
            Filter.OFF -> apps.filter { !Actions.isInstalledForUser(it.ai) || Actions.isFrozen(it.ai) }
        }.filter { q.isEmpty() || it.label.lowercase().contains(q) || it.pkg.lowercase().contains(q) }

        bulk.visibility = if (filter == Filter.BLOAT) View.VISIBLE else View.GONE
        info.text = when (filter) {
            Filter.BLOAT -> "${list.size} known Samsung / partner apps found on this phone. ✅ = safe to remove, ⚠️ = other features may use it. Everything can be undone."
            Filter.SYSTEM -> "${list.size} system apps. 🔒 = protected, can't be changed."
            Filter.USER -> "${list.size} apps you installed."
            Filter.OFF -> "${list.size} disabled or removed apps. Tap one to restore it."
        }

        adapter.rows = list.map { a ->
            val entry = Catalog.bloatEntry(a.pkg)
            val removed = !Actions.isInstalledForUser(a.ai)
            val frozen = Actions.isFrozen(a.ai)
            val badge = when {
                removed -> "Removed"
                frozen -> "Disabled"
                Catalog.isProtected(a.pkg) -> "🔒"
                entry?.safety == Catalog.Safety.SAFE -> "✅"
                entry?.safety == Catalog.Safety.CAUTION -> "⚠️"
                else -> ""
            }
            Row(
                key = a.pkg, pkg = a.pkg, title = a.label,
                subtitle = entry?.note?.let { "$it\n${a.pkg}" } ?: a.pkg,
                value = badge, icon = icon(a.ai), dim = removed || frozen,
            )
        }
    }

    private fun bulkDisable() {
        val candidates = Catalog.bloat.filter { it.safety == Catalog.Safety.SAFE }.mapNotNull { e ->
            val a = apps.firstOrNull { it.pkg == e.pkg } ?: return@mapNotNull null
            if (!Actions.isInstalledForUser(a.ai) || Actions.isFrozen(a.ai) || Catalog.isProtected(a.pkg)) null else a to e
        }
        if (candidates.isEmpty()) {
            Toast.makeText(act, "Nothing left to disable 🎉", Toast.LENGTH_SHORT).show(); return
        }
        val checked = BooleanArray(candidates.size) { true }
        MaterialAlertDialogBuilder(act)
            .setTitle("Disable these apps?")
            .setMultiChoiceItems(candidates.map { (a, e) -> "${a.label} — ${e.note}" }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("Disable") { _, _ ->
                val chosen = candidates.filterIndexed { i, _ -> checked[i] }.map { it.first.pkg }
                Bg.run({
                    var ok = 0
                    chosen.forEach { pkg -> if (runCatching { Actions.freeze(act, pkg) }.isSuccess) ok++ }
                    ok
                }) { r ->
                    r.onSuccess { Toast.makeText(act, "Disabled $it of ${chosen.size} apps", Toast.LENGTH_LONG).show() }
                        .onFailure { Toast.makeText(act, it.message, Toast.LENGTH_LONG).show() }
                    refresh()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
