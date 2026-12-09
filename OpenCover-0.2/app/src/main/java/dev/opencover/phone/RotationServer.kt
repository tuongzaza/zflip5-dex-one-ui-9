package dev.opencover.phone

import android.app.ActivityManager
import android.content.AttributionSource
import android.content.Context
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.IInterface
import android.os.Looper
import android.os.Process
import android.util.Log
import dev.opencover.BuildConfig
import dev.opencover.COVER_DISPLAY
import dev.opencover.desk.DeskService
import dev.opencover.nav.RECENTS_ACTIVITY
import dev.opencover.nav.RECENTS_PACKAGE
import dev.opencover.quick.await
import java.io.File
import java.util.concurrent.CountDownLatch

/** Started explicitly by ADB from the installed APK. Only OpenCover may call this service. */
object RotationServer {
    private const val TAG = "OpenCoverRotation"
    private const val AUTHORITY = BuildConfig.APPLICATION_ID + ".rotation"

    @JvmStatic
    fun main(args: Array<String>) {
        check(Process.myUid() == SHELL_UID) { "Start with ADB shell" }
        val appUid = args.singleOrNull()?.toIntOrNull()?.takeIf { it in 10000..19999 }
            ?: error("Expected OpenCover's UID for the owner profile")
        val apk = File(System.getenv("CLASSPATH") ?: error("Missing OpenCover APK"))
        Looper.prepareMainLooper()
        val desk = runCatching {
            val thread = Class.forName("android.app.ActivityThread")
            val system = thread.getMethod("getSystemContext").invoke(thread.getMethod("systemMain").invoke(null)) as Context
            DeskService(system.createPackageContext(BuildConfig.APPLICATION_ID, 0), appUid)
        }.onFailure { Log.w(TAG, "Could not initialize Desk", it) }.getOrNull()
        val service = object : ICoverRotation.Stub() {
            override fun openCoverRecents(): Boolean {
                if (Binder.getCallingUid() != appUid) throw SecurityException("OpenCover required")
                if (!apk.canRead()) return false
                return runCatching {
                    // Show the phone's tasks while keeping the overview itself on the cover.
                    val command = ProcessBuilder(
                        "/system/bin/am", "start", "-W", "--display", "$COVER_DISPLAY", "-f", "0x10008000",
                        "-n", "$RECENTS_PACKAGE/$RECENTS_ACTIVITY",
                        "--ei", "com.samsung.android.activity.displayid", "0",
                        "--ei", "com.samsung.android.activity.recent.displayId", "0",
                        "--ez", "com.android.systemui.recents.extra.RESET_RECENTS", "true",
                        "--ez", "com.android.launcher3.intent.extra.FORCE_OVERVIEW", "true",
                    ).redirectErrorStream(true).start()
                    val result = await(command, 3)
                    result?.exit == 0 && result.out.lineSequence().any { it.trim() == "Status: ok" }
                }.onFailure { Log.w(TAG, "Could not open cover recents", it) }.getOrDefault(false)
            }

            override fun desktop(): DeskService? {
                if (Binder.getCallingUid() != appUid) throw SecurityException("OpenCover required")
                return desk?.takeIf { apk.canRead() }
            }

            @Synchronized
            override fun rotate(turns: Int): Boolean {
                if (Binder.getCallingUid() != appUid) throw SecurityException("OpenCover required")
                if (turns !in 0..3 || !apk.canRead()) return false
                return runCatching {
                    val command = ProcessBuilder("/system/bin/sh", "-c", holdRotation(turns)).start()
                    val result = await(command, 2)
                    if (result?.exit == 0) Log.i(TAG, "Applied cover rotation ${turns * 90}°")
                    result?.exit == 0
                }.onFailure { Log.w(TAG, "Could not rotate the cover", it) }.getOrDefault(false)
            }
        }
        Thread {
            try {
                while (apk.canRead()) {
                    val provider = register(service) ?: break
                    Log.i(TAG, "Cover rotation service connected")
                    val disconnected = CountDownLatch(1)
                    try {
                        provider.linkToDeath({ disconnected.countDown() }, 0)
                        disconnected.await()
                    } catch (_: android.os.RemoteException) {
                        // OpenCover restarted between registration and linkToDeath.
                    }
                    desk?.release()
                    Thread.sleep(1000)
                }
            } finally {
                kotlin.system.exitProcess(0)
            }
        }.start()
        Looper.loop()
    }

    private fun register(service: IBinder): IBinder? {
        // These Android interfaces are available to the app_process started by ADB.
        val activityManager = ActivityManager::class.java.getMethod("getService").invoke(null)
        val manager = Class.forName("android.app.IActivityManager")
        val holder = manager.getMethod("getContentProviderExternal", String::class.java,
            Int::class.javaPrimitiveType, IBinder::class.java, String::class.java)
            .invoke(activityManager, AUTHORITY, 0, null, TAG) ?: return null
        try {
            val provider = holder.javaClass.getField("provider").get(holder) as IInterface
            val attribution = AttributionSource.Builder(SHELL_UID).setPackageName("com.android.shell").build()
            val extras = Bundle().apply { putBinder(ROTATION_BINDER, service) }
            val reply = Class.forName("android.content.IContentProvider")
                .getMethod("call", AttributionSource::class.java, String::class.java, String::class.java,
                    String::class.java, Bundle::class.java)
                .invoke(provider, attribution, AUTHORITY, REGISTER_ROTATION, null, extras)
            return if (reply != null) provider.asBinder() else null
        } finally {
            manager.getMethod("removeContentProviderExternalAsUser", String::class.java,
                IBinder::class.java, Int::class.javaPrimitiveType).invoke(activityManager, AUTHORITY, null, 0)
        }
    }
}
