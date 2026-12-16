package com.apptamer.app

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * Apps you rarely use: frozen (disabled) so they can't run or drain battery, and launched
 * from here with one tap, which unfreezes them first.
 */
class FreezerScreen(private val act: AppCompatActivity) : Screen {
    private val d = act.resources.displayMetrics.density
    private val main = Handler(Looper.getMainLooper())

    private val adapter = RowAdapter(
        onClick = { r -> r.pkg?.let { launch(it) } },
        onLongClick = { r -> r.pkg?.let { AppActionsDialog.show(act, it) { refresh() } } },
    )
    private val empty = TextView(act).apply {
        setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
    }

    override val view: View = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        val p = (16 * d).toInt()
        val top = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(p, p / 2, p, 0) }
        val buttons = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(MaterialButton(act).apply {
            text = "Add apps"; setOnClickListener { pickApps() }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        buttons.addView(View(act), LinearLayout.LayoutParams((8 * d).toInt(), 1))
        buttons.addView(MaterialButton(act, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Freeze all now"; setOnClickListener { freezeAll() }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(buttons)
        top.addView(MaterialSwitch(act).apply {
            text = "Auto-freeze when the screen turns off"
            isChecked = FreezerList.autoFreeze(act)
            setOnCheckedChangeListener { _, on ->
                FreezerList.setAutoFreeze(act, on)
                if (on) FreezeService.start(act) else FreezeService.stop(act)
            }
        })
        top.addView(empty)
        addView(top)
        addView(RecyclerView(act).apply {
            layoutManager = LinearLayoutManager(act)
            adapter = this@FreezerScreen.adapter
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    override fun refresh() {
        val pm = act.packageManager
        val list = FreezerList.get(act).mapNotNull { pkg -> Actions.appInfo(act, pkg)?.let { pkg to it } }
            .sortedBy { (_, ai) -> pm.getApplicationLabel(ai).toString().lowercase() }
        empty.text = if (list.isEmpty())
            "Add apps you only use now and then. Frozen apps vanish from your home screen and can't run in the background. Tap one here to open it; it refreezes with \"Freeze all now\" or when the screen turns off. Long-press for more options."
        else "Tap to open · long-press for options"
        adapter.rows = list.map { (pkg, ai) ->
            val frozen = Actions.isFrozen(ai)
            Row(
                key = pkg, pkg = pkg, title = pm.getApplicationLabel(ai).toString(),
                subtitle = if (frozen) "❄️ Frozen" else "Running allowed",
                icon = runCatching { pm.getApplicationIcon(ai) }.getOrNull(), dim = frozen,
            )
        }
    }

    private fun launch(pkg: String) {
        val ai = Actions.appInfo(act, pkg) ?: return
        val start = {
            val intent = act.packageManager.getLaunchIntentForPackage(pkg)
            if (intent != null) act.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            else Toast.makeText(act, "This app has no screen to open", Toast.LENGTH_SHORT).show()
        }
        if (!Actions.isFrozen(ai)) { start(); return }
        Bg.run({ Actions.unfreeze(act, pkg, log = false) }) { r ->
            r.onSuccess { main.postDelayed({ refresh(); start() }, 400) }
                .onFailure { Toast.makeText(act, it.message, Toast.LENGTH_LONG).show() }
        }
    }

    private fun freezeAll() {
        Bg.run({ FreezerList.freezeAll(act) }) { r ->
            r.onSuccess { Toast.makeText(act, "Froze $it app(s)", Toast.LENGTH_SHORT).show() }
                .onFailure { Toast.makeText(act, it.message, Toast.LENGTH_LONG).show() }
            refresh()
        }
    }

    private fun pickApps() {
        val pm = act.packageManager
        val current = FreezerList.get(act)
        val launchable = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_ALL
        ).map { it.activityInfo.packageName }.toSet()
        val candidates = launchable
            .filter { it != act.packageName && !Catalog.isProtected(it) && it !in current }
            .mapNotNull { pkg -> Actions.appInfo(act, pkg)?.let { pkg to pm.getApplicationLabel(it).toString() } }
            .sortedBy { it.second.lowercase() }
        if (candidates.isEmpty()) return
        val checked = BooleanArray(candidates.size)
        MaterialAlertDialogBuilder(act)
            .setTitle("Add to Freezer")
            .setMultiChoiceItems(candidates.map { it.second }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("Add") { _, _ ->
                candidates.filterIndexed { i, _ -> checked[i] }.forEach { FreezerList.add(act, it.first) }
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}

class HistoryScreen(private val act: AppCompatActivity) : Screen {
    private val d = act.resources.displayMetrics.density
    private val list = RecyclerView(act).apply { layoutManager = LinearLayoutManager(act) }
    private val empty = TextView(act)

    override val view: View = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        val p = (16 * d).toInt()
        val top = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; setPadding(p, p / 2, p, 0) }
        top.addView(empty, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(MaterialButton(act, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
            text = "Clear log"
            setOnClickListener {
                MaterialAlertDialogBuilder(act).setTitle("Clear history?")
                    .setMessage("Only the log is cleared — your apps stay as they are. Removed apps can still be restored from Debloat → Disabled / removed.")
                    .setPositiveButton("Clear") { _, _ -> History.clear(act); refresh() }
                    .setNegativeButton(android.R.string.cancel, null).show()
            }
        })
        addView(top)
        addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    override fun refresh() {
        val entries = History.all(act).reversed()
        empty.text = if (entries.isEmpty()) "Nothing changed yet." else "${entries.size} changes · newest first"
        list.adapter = HistoryAdapter(entries) { e ->
            Bg.run({ Actions.undo(act, e) }) { r ->
                r.onSuccess { Toast.makeText(act, "Undone", Toast.LENGTH_SHORT).show() }
                    .onFailure { Toast.makeText(act, it.message, Toast.LENGTH_LONG).show() }
                refresh()
            }
        }
    }

    private class HistoryAdapter(val items: List<History.Entry>, val onUndo: (History.Entry) -> Unit) :
        RecyclerView.Adapter<HistoryAdapter.VH>() {
        class VH(val b: com.apptamer.app.databinding.ItemHistoryBinding) : RecyclerView.ViewHolder(b.root)
        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int) =
            VH(com.apptamer.app.databinding.ItemHistoryBinding.inflate(android.view.LayoutInflater.from(parent.context), parent, false))
        override fun getItemCount() = items.size
        override fun onBindViewHolder(h: VH, pos: Int) {
            val e = items[pos]
            h.b.title.text = "${e.label}: ${e.action}"
            h.b.subtitle.text = android.text.format.DateUtils.getRelativeTimeSpanString(e.time).toString() +
                (if (e.undone) " · undone" else "") + "\n" + e.pkg
            h.b.undo.visibility = if (e.undo != null && !e.undone) View.VISIBLE else View.GONE
            h.b.undo.setOnClickListener { onUndo(e) }
        }
    }
}
