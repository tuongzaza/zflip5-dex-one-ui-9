package dev.opencover.phone

import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import android.util.Log
import dev.opencover.watcher.CoverAccessibility
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal const val SHELL_UID = 2000
internal const val ROTATION_BINDER = "rotation"
internal const val REGISTER_ROTATION = "registerRotation"
internal const val ROTATION_START_HINT = "Mở Phone & display → Khởi động trên điện thoại."

internal object RotationBridge {
    private val main = Handler(Looper.getMainLooper())
    private val connection = MutableStateFlow<ICoverRotation?>(null)
    val service = connection.asStateFlow()

    @Synchronized
    fun attach(binder: IBinder): Boolean {
        if (connection.value?.asBinder()?.isBinderAlive == true) return false
        try {
            binder.linkToDeath({ detach(binder) }, 0)
        } catch (_: RemoteException) {
            return false
        }
        connection.value = ICoverRotation.Stub.asInterface(binder)
        notifyAccessibility()
        return true
    }

    @Synchronized
    private fun detach(binder: IBinder) {
        if (connection.value?.asBinder() !== binder) return
        connection.value = null
        notifyAccessibility()
    }

    fun rotate(service: ICoverRotation, turns: Int): Boolean = try {
        service.rotate(turns)
    } catch (e: RemoteException) {
        if (!service.asBinder().isBinderAlive) detach(service.asBinder())
        Log.w("OpenCoverRotation", "Rotation service call failed", e)
        false
    }

    private fun notifyAccessibility() {
        main.post {
            CoverAccessibility.instance?.let {
                it.rotationBackendChanged()
                dev.opencover.desk.Desk.backendChanged(it)
            }
        }
    }
}
