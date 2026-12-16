package com.apptamer.app

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import org.json.JSONArray
import org.json.JSONObject

/** Every change AppTamer makes goes through here, so it can be logged and undone. */
object Actions {
    private val PKG_RE = Regex("^[A-Za-z0-9_.]+$")

    class Failed(msg: String) : Exception(msg)

    private fun check(pkg: String) {
        require(PKG_RE.matches(pkg)) { "Invalid package name" }
    }

    private fun run(cmd: String): String {
        val out = Shell.exec(cmd).trim()
        val bad = listOf("Error", "Failure", "Exception", "Unknown package", "not found", "Security")
        if (bad.any { out.contains(it, ignoreCase = false) }) throw Failed(out.lineSequence().firstOrNull() ?: out)
        return out
    }

    private fun guard(pkg: String) {
        check(pkg)
        if (Catalog.isProtected(pkg)) throw Failed("$pkg is protected — changing it could break your phone")
    }

    // ---------- Background / battery ----------

    fun backgroundRestricted(pkg: String): Boolean {
        check(pkg)
        return Shell.exec("cmd appops get $pkg RUN_ANY_IN_BACKGROUND").contains("ignore")
    }

    fun setBackgroundRestricted(ctx: Context, pkg: String, restricted: Boolean) {
        guard(pkg)
        val mode = if (restricted) "ignore" else "allow"
        val undo = if (restricted) "allow" else "ignore"
        run("cmd appops set $pkg RUN_ANY_IN_BACKGROUND $mode")
        History.add(ctx, pkg, if (restricted) "Restricted background" else "Allowed background",
            "cmd appops set $pkg RUN_ANY_IN_BACKGROUND $undo")
    }

    private val bucketNames = mapOf(5 to "exempted", 10 to "active", 20 to "working_set", 30 to "frequent", 40 to "rare", 45 to "restricted", 50 to "never")

    fun standbyBucket(pkg: String): Int? {
        check(pkg)
        return Shell.exec("am get-standby-bucket $pkg").trim().lines().lastOrNull()?.trim()?.toIntOrNull()
    }

    fun bucketLabel(b: Int?): String = when (b) {
        null -> "unknown"
        5 -> "Exempt"
        10 -> "Active"
        20 -> "Working set"
        30 -> "Frequent"
        40 -> "Rare"
        45 -> "Restricted"
        50 -> "Never"
        else -> b.toString()
    }

    fun setRestrictedBucket(ctx: Context, pkg: String, restricted: Boolean) {
        guard(pkg)
        val prev = standbyBucket(pkg)
        val target = if (restricted) "restricted" else "active"
        run("am set-standby-bucket $pkg $target")
        val undoName = bucketNames[prev]?.takeIf { it != "exempted" && it != "never" } ?: "active"
        History.add(ctx, pkg, if (restricted) "Moved to Restricted standby bucket" else "Moved to Active bucket",
            "am set-standby-bucket $pkg $undoName")
    }

    fun forceStop(ctx: Context, pkg: String) {
        guard(pkg)
        run("am force-stop $pkg")
        History.add(ctx, pkg, "Force stopped", null)
    }

    // ---------- Freeze / debloat ----------

    fun freeze(ctx: Context, pkg: String, log: Boolean = true) {
        guard(pkg)
        run("pm disable-user --user 0 $pkg")
        if (log) History.add(ctx, pkg, "Disabled / frozen", "pm enable --user 0 $pkg")
    }

    fun unfreeze(ctx: Context, pkg: String, log: Boolean = true) {
        check(pkg)
        run("pm enable --user 0 $pkg")
        if (log) History.add(ctx, pkg, "Enabled / unfrozen", if (Catalog.isProtected(pkg)) null else "pm disable-user --user 0 $pkg")
    }

    fun uninstallForUser(ctx: Context, pkg: String) {
        guard(pkg)
        run("pm uninstall -k --user 0 $pkg")
        History.add(ctx, pkg, "Removed for this user (restorable)", "cmd package install-existing --user 0 $pkg")
    }

    fun restore(ctx: Context, pkg: String) {
        check(pkg)
        run("cmd package install-existing --user 0 $pkg")
        History.add(ctx, pkg, "Restored", null)
    }

    fun undo(ctx: Context, entry: History.Entry) {
        val cmd = entry.undo ?: throw Failed("This action can't be undone")
        run(cmd)
        History.markUndone(ctx, entry.time)
    }

    // ---------- Package state helpers (no Shizuku needed) ----------

    fun appInfo(ctx: Context, pkg: String): ApplicationInfo? = runCatching {
        ctx.packageManager.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES or PackageManager.MATCH_DISABLED_COMPONENTS)
    }.getOrNull()

    fun isInstalledForUser(ai: ApplicationInfo) = (ai.flags and ApplicationInfo.FLAG_INSTALLED) != 0
    fun isSystem(ai: ApplicationInfo) = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
    fun isFrozen(ai: ApplicationInfo) = !ai.enabled
}

/** Persistent log of changes with the command that reverses each one. */
object History {
    data class Entry(val time: Long, val pkg: String, val label: String, val action: String, val undo: String?, val undone: Boolean)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("history", Context.MODE_PRIVATE)

    @Synchronized
    fun all(ctx: Context): List<Entry> {
        val arr = runCatching { JSONArray(prefs(ctx).getString("log", "[]")) }.getOrDefault(JSONArray())
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Entry(o.getLong("t"), o.getString("p"), o.optString("l"), o.getString("a"),
                o.optString("u").ifEmpty { null }, o.optBoolean("d"))
        }
    }

    @Synchronized
    private fun save(ctx: Context, list: List<Entry>) {
        val arr = JSONArray()
        list.takeLast(400).forEach {
            arr.put(JSONObject().put("t", it.time).put("p", it.pkg).put("l", it.label).put("a", it.action)
                .put("u", it.undo ?: "").put("d", it.undone))
        }
        prefs(ctx).edit().putString("log", arr.toString()).apply()
    }

    fun add(ctx: Context, pkg: String, action: String, undo: String?) {
        val label = runCatching {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES or PackageManager.MATCH_DISABLED_COMPONENTS)).toString()
        }.getOrDefault(pkg)
        var t = System.currentTimeMillis()
        val list = all(ctx)
        while (list.any { it.time == t }) t++
        save(ctx, list + Entry(t, pkg, label, action, undo, false))
    }

    fun markUndone(ctx: Context, time: Long) {
        save(ctx, all(ctx).map { if (it.time == time) it.copy(undone = true) else it })
    }

    fun clear(ctx: Context) = save(ctx, emptyList())
}

/** Apps the user has added to the Freezer. */
object FreezerList {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("freezer", Context.MODE_PRIVATE)
    fun get(ctx: Context): Set<String> = prefs(ctx).getStringSet("apps", emptySet())!!.toSet()
    fun add(ctx: Context, pkg: String) = prefs(ctx).edit().putStringSet("apps", get(ctx) + pkg).apply()
    fun remove(ctx: Context, pkg: String) = prefs(ctx).edit().putStringSet("apps", get(ctx) - pkg).apply()
    fun autoFreeze(ctx: Context) = prefs(ctx).getBoolean("auto", false)
    fun setAutoFreeze(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("auto", on).apply()

    /** Freeze every app in the list that's currently enabled. Returns how many were frozen. */
    fun freezeAll(ctx: Context): Int {
        var n = 0
        for (pkg in get(ctx)) {
            val ai = Actions.appInfo(ctx, pkg) ?: continue
            if (!Actions.isFrozen(ai) && !Catalog.isProtected(pkg)) {
                runCatching { Actions.freeze(ctx, pkg, log = false); n++ }
            }
        }
        return n
    }
}
