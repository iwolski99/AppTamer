package com.apptamer.app

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import rikka.shizuku.Shizuku
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Connection to Shizuku and to our ShellService running with ADB-shell privileges. */
object Shell {
    private const val TAG = "Shell"
    private const val REQ_CODE = 42

    enum class State { NOT_RUNNING, NO_PERMISSION, CONNECTING, READY }

    @Volatile private var service: IShellService? = null
    @Volatile private var readyLatch = CountDownLatch(1)
    private var bound = false
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<() -> Unit>()

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }
    private fun notifyChanged() = main.post { listeners.toList().forEach { it() } }

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(BuildConfig.APPLICATION_ID, ShellService::class.java.name))
            .daemon(false)
            .processNameSuffix("shell")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder != null && binder.pingBinder()) {
                service = IShellService.Stub.asInterface(binder)
                readyLatch.countDown()
                Log.i(TAG, "Shell service connected")
                notifyChanged()
            }
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            bound = false
            readyLatch = CountDownLatch(1)
            notifyChanged()
        }
    }

    private var initialized = false

    fun init() {
        if (initialized) return
        initialized = true
        Shizuku.addBinderReceivedListenerSticky { bindIfPermitted(); notifyChanged() }
        Shizuku.addBinderDeadListener {
            service = null; bound = false; readyLatch = CountDownLatch(1); notifyChanged()
        }
        Shizuku.addRequestPermissionResultListener { code, result ->
            if (code == REQ_CODE && result == PackageManager.PERMISSION_GRANTED) bindIfPermitted()
            notifyChanged()
        }
    }

    private fun binderAlive() = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    private fun hasPermission() = binderAlive() &&
        !Shizuku.isPreV11() &&
        runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)

    fun state(): State = when {
        !binderAlive() -> State.NOT_RUNNING
        !hasPermission() -> State.NO_PERMISSION
        service == null -> State.CONNECTING
        else -> State.READY
    }

    fun requestPermission() {
        if (binderAlive() && !hasPermission()) Shizuku.requestPermission(REQ_CODE)
    }

    fun bindIfPermitted() {
        if (bound || !hasPermission()) return
        try {
            Shizuku.bindUserService(args, conn)
            bound = true
        } catch (t: Throwable) {
            Log.w(TAG, "bindUserService failed", t)
        }
    }

    class NotReady(msg: String) : Exception(msg)

    /** Run a shell command as the ADB shell user. Blocking — call from a background thread. */
    fun exec(command: String): String {
        bindIfPermitted()
        val svc = service ?: run {
            if (state() == State.NOT_RUNNING) throw NotReady("Shizuku isn't running")
            if (state() == State.NO_PERMISSION) throw NotReady("AppTamer doesn't have Shizuku permission")
            readyLatch.await(8, TimeUnit.SECONDS)
            service
        } ?: throw NotReady("Couldn't connect to Shizuku")
        val pfd = svc.run(command)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
    }
}

/** Tiny helper to run work off the main thread and deliver the result back on it. */
object Bg {
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())
    fun <T> run(work: () -> T, done: (Result<T>) -> Unit) {
        pool.execute {
            val r = runCatching(work)
            main.post { done(r) }
        }
    }
}
