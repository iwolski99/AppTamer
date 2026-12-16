package com.apptamer.app

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Bottom-line action sheet for one app, shared by every screen. */
object AppActionsDialog {

    fun show(act: AppCompatActivity, pkg: String, onChanged: () -> Unit = {}) {
        val pm = act.packageManager
        val ai = Actions.appInfo(act, pkg)
        val label = ai?.let { pm.getApplicationLabel(it).toString() } ?: pkg
        val d = act.resources.displayMetrics.density
        val pad = (20 * d).toInt()

        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (8 * d).toInt(), pad, 0)
        }
        val status = TextView(act).apply {
            text = "Loading status…"
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
        }
        root.addView(status)

        val isProtected = Catalog.isProtected(pkg)
        val bloat = Catalog.bloatEntry(pkg)

        lateinit var dialog: AlertDialog

        fun button(text: String, onClick: () -> Unit): MaterialButton =
            MaterialButton(act, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                this.text = text
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                setOnClickListener { onClick() }
                visibility = View.GONE
            }

        fun perform(desc: String, work: () -> Unit) {
            Bg.run(work) { r ->
                r.onSuccess {
                    Toast.makeText(act, "$label: $desc", Toast.LENGTH_SHORT).show()
                    onChanged()
                    dialog.dismiss()
                }.onFailure {
                    Toast.makeText(act, it.message ?: it.toString(), Toast.LENGTH_LONG).show()
                }
            }
        }

        fun confirm(title: String, msg: String, go: () -> Unit) {
            MaterialAlertDialogBuilder(act).setTitle(title).setMessage(msg)
                .setPositiveButton("Continue") { _, _ -> go() }
                .setNegativeButton(android.R.string.cancel, null).show()
        }

        val btnBg = button("") {}
        val btnBucket = button("") {}
        val btnStop = button("Force stop") { perform("force stopped") { Actions.forceStop(act, pkg) } }
        val btnFreeze = button("") {}
        val btnFreezer = button("") {}
        val btnRemove = button("Remove for this user (restorable)") {
            confirm("Remove $label?",
                "The app is uninstalled for your user but kept on the system, so it can be restored any time from Apps → Removed or the History tab.") {
                perform("removed") { Actions.uninstallForUser(act, pkg) }
            }
        }
        val btnRestore = button("Restore app") { perform("restored") { Actions.restore(act, pkg) } }
        val btnInfo = button("Open Android app info") {
            act.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
        }
        listOf(btnBg, btnBucket, btnStop, btnFreeze, btnFreezer, btnRemove, btnRestore, btnInfo).forEach(root::addView)

        dialog = MaterialAlertDialogBuilder(act)
            .setTitle(label)
            .setView(root)
            .setNegativeButton("Close", null)
            .show()

        btnInfo.visibility = View.VISIBLE
        val installed = ai != null && Actions.isInstalledForUser(ai)
        if (!installed) {
            status.text = "$pkg\nNot installed for your user."
            btnRestore.visibility = View.VISIBLE
            return
        }

        Bg.run({
            Triple(runCatching { Actions.backgroundRestricted(pkg) }.getOrNull(),
                runCatching { Actions.standbyBucket(pkg) }.getOrNull(),
                runCatching { Shell.state() }.getOrNull())
        }) { r ->
            val (bgRestricted, bucket, _) = r.getOrDefault(Triple(null, null, null))
            val frozen = ai?.let { Actions.isFrozen(Actions.appInfo(act, pkg) ?: it) } ?: false
            status.text = buildString {
                append(pkg)
                bloat?.let { append("\n${if (it.safety == Catalog.Safety.SAFE) "✅ Safe to remove" else "⚠️ Caution"}: ${it.note}") }
                if (isProtected) append("\n🔒 Protected system app — changes are blocked to keep your phone working.")
                append("\nState: ${if (frozen) "Frozen / disabled" else "Enabled"}")
                append("\nBackground: ${when (bgRestricted) { true -> "Restricted"; false -> "Allowed"; null -> "unknown (Shizuku needed)" }}")
                append("\nStandby bucket: ${Actions.bucketLabel(bucket)}")
            }
            if (isProtected) return@run

            btnBg.text = if (bgRestricted == true) "Allow background activity" else "Restrict background activity"
            btnBg.setOnClickListener {
                val restrict = bgRestricted != true
                perform(if (restrict) "background restricted" else "background allowed") { Actions.setBackgroundRestricted(act, pkg, restrict) }
            }
            btnBucket.text = if (bucket == 45) "Return to normal standby bucket" else "Put in Restricted standby bucket"
            btnBucket.setOnClickListener {
                val restrict = bucket != 45
                perform(if (restrict) "restricted bucket" else "normal bucket") { Actions.setRestrictedBucket(act, pkg, restrict) }
            }
            btnFreeze.text = if (frozen) "Unfreeze (enable)" else "Freeze (disable)"
            btnFreeze.setOnClickListener {
                if (frozen) perform("unfrozen") { Actions.unfreeze(act, pkg) }
                else confirm("Freeze $label?", "It disappears from your home screen and can't run until you unfreeze it here.") {
                    perform("frozen") { Actions.freeze(act, pkg) }
                }
            }
            val inList = pkg in FreezerList.get(act)
            btnFreezer.text = if (inList) "Remove from Freezer list" else "Add to Freezer list"
            btnFreezer.setOnClickListener {
                if (inList) FreezerList.remove(act, pkg) else FreezerList.add(act, pkg)
                Toast.makeText(act, if (inList) "Removed from Freezer" else "Added to Freezer", Toast.LENGTH_SHORT).show()
                onChanged(); dialog.dismiss()
            }
            listOf(btnBg, btnBucket, btnStop, btnFreeze, btnFreezer, btnRemove).forEach { it.visibility = View.VISIBLE }
        }
    }
}
