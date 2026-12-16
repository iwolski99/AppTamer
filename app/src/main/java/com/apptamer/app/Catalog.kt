package com.apptamer.app

import android.content.Context
import android.content.Intent
import android.provider.Settings

/** Curated knowledge about packages: what's safe to remove and what must never be touched. */
object Catalog {

    enum class Safety { SAFE, CAUTION }

    data class Entry(val pkg: String, val safety: Safety, val note: String)

    /**
     * Commonly removed Samsung / carrier / partner apps. "SAFE" = removing only loses that
     * feature. "CAUTION" = other features may depend on it; disable rather than uninstall.
     * Everything here can be restored from the app or the History tab.
     */
    val bloat: List<Entry> = listOf(
        // Bixby
        Entry("com.samsung.android.bixby.agent", Safety.SAFE, "Bixby Voice"),
        Entry("com.samsung.android.bixby.wakeup", Safety.SAFE, "\"Hi Bixby\" wake word"),
        Entry("com.samsung.android.bixby.service", Safety.CAUTION, "Bixby service (used by some routines)"),
        Entry("com.samsung.android.visionintelligence", Safety.SAFE, "Bixby Vision"),
        Entry("com.samsung.android.bixbyvision.framework", Safety.CAUTION, "Bixby Vision framework (some camera modes)"),
        Entry("com.samsung.android.app.spage", Safety.SAFE, "Samsung Free / Bixby Home panel"),
        // Games / AR / stickers
        Entry("com.samsung.android.game.gamehome", Safety.SAFE, "Game Launcher"),
        Entry("com.samsung.android.game.gametools", Safety.SAFE, "Game Tools overlay"),
        Entry("com.samsung.android.game.gos", Safety.CAUTION, "Game Optimizing Service (game performance)"),
        Entry("com.samsung.android.arzone", Safety.SAFE, "AR Zone"),
        Entry("com.samsung.android.aremoji", Safety.SAFE, "AR Emoji"),
        Entry("com.samsung.android.aremojieditor", Safety.SAFE, "AR Emoji editor"),
        Entry("com.samsung.android.ardrawing", Safety.SAFE, "AR Doodle"),
        Entry("com.samsung.android.livestickers", Safety.SAFE, "Live stickers"),
        Entry("com.samsung.android.stickercenter", Safety.CAUTION, "Sticker center (keyboard stickers)"),
        // Samsung services you may not use
        Entry("com.samsung.android.app.tips", Safety.SAFE, "Tips"),
        Entry("com.samsung.android.voc", Safety.SAFE, "Samsung Members"),
        Entry("com.samsung.android.tvplus", Safety.SAFE, "Samsung TV Plus"),
        Entry("com.samsung.sree", Safety.SAFE, "Samsung Global Goals"),
        Entry("com.samsung.android.kidsinstaller", Safety.SAFE, "Samsung Kids installer"),
        Entry("com.samsung.android.app.watchmanagerstub", Safety.SAFE, "Galaxy Wearable stub"),
        Entry("com.samsung.android.oneconnect", Safety.SAFE, "SmartThings"),
        Entry("com.samsung.android.ipsgeofence", Safety.SAFE, "Visit In (location offers)"),
        Entry("com.samsung.android.service.peoplestripe", Safety.SAFE, "Edge panel: People"),
        Entry("com.sec.android.easyMover", Safety.SAFE, "Smart Switch"),
        Entry("com.samsung.android.smartswitchassistant", Safety.SAFE, "Smart Switch assistant"),
        Entry("com.sec.android.app.sbrowser", Safety.CAUTION, "Samsung Internet (keep if it's your browser)"),
        Entry("com.samsung.android.spay", Safety.CAUTION, "Samsung Wallet / Pay"),
        Entry("com.samsung.android.samsungpass", Safety.CAUTION, "Samsung Pass"),
        Entry("com.samsung.android.app.routines", Safety.CAUTION, "Modes and Routines"),
        Entry("com.samsung.android.app.reminder", Safety.CAUTION, "Samsung Reminder"),
        Entry("com.samsung.android.forest", Safety.CAUTION, "Digital Wellbeing (Samsung)"),
        Entry("com.samsung.android.scloud", Safety.CAUTION, "Samsung Cloud"),
        Entry("com.samsung.android.da.daagent", Safety.CAUTION, "Dual Messenger"),
        Entry("com.samsung.android.dynamiclock", Safety.CAUTION, "Dynamic Lock screen"),
        // Partner / preloaded third-party
        Entry("com.facebook.appmanager", Safety.SAFE, "Facebook App Manager (preload)"),
        Entry("com.facebook.services", Safety.SAFE, "Facebook Services (preload)"),
        Entry("com.facebook.system", Safety.SAFE, "Facebook App Installer (preload)"),
        Entry("com.microsoft.skydrive", Safety.SAFE, "OneDrive"),
        Entry("com.microsoft.office.officehubrow", Safety.SAFE, "Microsoft 365 (Office)"),
        Entry("com.microsoft.appmanager", Safety.SAFE, "Link to Windows"),
        Entry("com.linkedin.android", Safety.SAFE, "LinkedIn"),
        Entry("com.netflix.partner.activation", Safety.SAFE, "Netflix partner activation"),
        // Google extras
        Entry("com.google.android.apps.tachyon", Safety.SAFE, "Google Meet"),
        Entry("com.google.android.videos", Safety.SAFE, "Google TV"),
        Entry("com.google.android.apps.youtube.music", Safety.SAFE, "YouTube Music"),
        Entry("com.google.android.apps.books", Safety.SAFE, "Google Play Books"),
    )

    private val bloatMap = bloat.associateBy { it.pkg }
    fun bloatEntry(pkg: String): Entry? = bloatMap[pkg]

    /** Removing or freezing any of these can break the phone. Actions are blocked for them. */
    private val protectedExact = setOf(
        "android", "com.android.systemui", "com.android.settings", "com.android.phone",
        "com.android.shell", "com.android.server.telecom", "com.android.bluetooth",
        "com.android.nfc", "com.android.se", "com.android.networkstack",
        "com.android.permissioncontroller", "com.google.android.permissioncontroller",
        "com.android.packageinstaller", "com.google.android.packageinstaller",
        "com.android.vending", "com.google.android.gms", "com.google.android.gsf",
        "com.google.android.ext.services", "com.google.android.webview", "com.android.webview",
        "com.android.inputmethod.latin", "com.google.android.inputmethod.latin",
        "com.sec.android.app.launcher", "com.samsung.android.honeyboard",
        "com.samsung.android.incallui", "com.samsung.android.dialer", "com.samsung.android.messaging",
        "com.samsung.android.lool", "com.samsung.android.biometrics.app.setting",
        "com.samsung.android.knox.containercore", "com.samsung.android.kgclient",
        "com.sec.android.app.SecSetupWizard", "com.google.android.setupwizard",
        "moe.shizuku.privileged.api", "com.termux",
        "com.budseq.app", BuildConfig.APPLICATION_ID,
    )
    private val protectedPrefixes = listOf(
        "com.android.providers.", "com.samsung.android.providers.", "com.sec.android.provider.",
        "com.samsung.android.server.", "com.android.cellbroadcast", "com.samsung.android.networkstack",
        "com.android.ons", "com.sec.imsservice", "com.samsung.ims", "com.android.modulemetadata",
    )

    private var dynamicProtected: Set<String> = emptySet()

    /** Also protect whatever launcher and keyboard the user currently uses. */
    fun refreshDynamic(ctx: Context) {
        val set = mutableSetOf<String>()
        runCatching {
            ctx.packageManager.resolveActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0
            )?.activityInfo?.packageName?.let { set += it }
        }
        runCatching {
            Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
                ?.substringBefore('/')?.let { set += it }
        }
        dynamicProtected = set
    }

    fun isProtected(pkg: String): Boolean =
        pkg in protectedExact || pkg in dynamicProtected || protectedPrefixes.any { pkg.startsWith(it) }
}
