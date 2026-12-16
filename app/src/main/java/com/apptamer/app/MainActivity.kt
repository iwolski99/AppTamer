package com.apptamer.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.apptamer.app.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private lateinit var screens: Map<Int, Screen>
    private var current: Screen? = null
    private var lastState: Shell.State? = null

    private val shellListener: () -> Unit = { updateShizukuCard() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        Shell.init()
        Catalog.refreshDynamic(this)

        screens = mapOf(
            R.id.nav_battery to BatteryScreen(this),
            R.id.nav_apps to AppsScreen(this),
            R.id.nav_freezer to FreezerScreen(this),
            R.id.nav_history to HistoryScreen(this),
        )
        b.nav.setOnItemSelectedListener { show(it.itemId); true }
        b.nav.selectedItemId = savedInstanceState?.getInt("tab") ?: R.id.nav_battery

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)

        if (FreezerList.autoFreeze(this)) FreezeService.start(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", b.nav.selectedItemId)
    }

    private fun show(id: Int) {
        val s = screens[id] ?: return
        current = s
        b.content.removeAllViews()
        (s.view.parent as? ViewGroup)?.removeView(s.view)
        b.content.addView(s.view)
        s.refresh()
    }

    override fun onStart() {
        super.onStart()
        Shell.addListener(shellListener)
        Shell.bindIfPermitted()
        updateShizukuCard()
    }

    override fun onStop() {
        Shell.removeListener(shellListener)
        super.onStop()
    }

    private fun updateShizukuCard() {
        val st = Shell.state()
        when (st) {
            Shell.State.READY -> b.shizukuCard.visibility = View.GONE
            Shell.State.CONNECTING -> {
                b.shizukuCard.visibility = View.VISIBLE
                b.shizukuText.text = "Connecting to Shizuku…"
                b.shizukuButton.visibility = View.GONE
            }
            Shell.State.NO_PERMISSION -> {
                b.shizukuCard.visibility = View.VISIBLE
                b.shizukuText.text = "AppTamer needs permission to use Shizuku."
                b.shizukuButton.visibility = View.VISIBLE
                b.shizukuButton.text = "Allow"
                b.shizukuButton.setOnClickListener { Shell.requestPermission() }
            }
            Shell.State.NOT_RUNNING -> {
                b.shizukuCard.visibility = View.VISIBLE
                b.shizukuText.text = "Shizuku isn't running. Start it in the Shizuku app (needed again after each reboot). Frozen and removed apps stay that way without it."
                b.shizukuButton.visibility = View.VISIBLE
                b.shizukuButton.text = "Open Shizuku"
                b.shizukuButton.setOnClickListener {
                    val i = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                    if (i != null) startActivity(i)
                    else Toast.makeText(this, "Shizuku isn't installed", Toast.LENGTH_LONG).show()
                }
            }
        }
        // When Shizuku becomes ready, reload the current tab so it shows real data.
        if (st == Shell.State.READY && lastState != null && lastState != Shell.State.READY) current?.refresh()
        lastState = st
    }
}
