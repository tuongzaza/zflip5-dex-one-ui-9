package dev.opencover.phone

import android.content.Context
import android.os.Build
import android.util.AtomicFile
import android.util.Log
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbConnection
import io.github.muntashirakon.adb.android.AdbMdns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.io.FileNotFoundException
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec
import java.util.Date
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

internal object RotationActivation {
    private const val HOST = "127.0.0.1"
    private const val DEVICE_NAME = "OpenCover"
    private val operation = Mutex()
    private val message = MutableStateFlow<String?>(null)
    val status = message.asStateFlow()

    suspend fun pair(ctx: Context, code: String) = run("Đang ghép đôi…", "Ghép đôi chưa thành công. Mở mã mới và thử lại.") {
        runInterruptible(Dispatchers.IO) {
            val port = localPort(ctx, AdbMdns.SERVICE_TYPE_TLS_PAIRING)
                ?: return@runInterruptible "Không tìm thấy mã đang mở trong Gỡ lỗi không dây."
            val (key, certificate) = identity(ctx)
            val manager = object : AbsAdbConnectionManager() {
                override fun getPrivateKey() = key
                override fun getCertificate() = certificate
                override fun getDeviceName() = DEVICE_NAME
            }
            if (manager.pair(HOST, port, code)) "Đã ghép đôi. Quay lại OpenCover và bấm Khởi động."
            else "Mã ghép đôi đã hết hạn hoặc không đúng."
        }
    }

    suspend fun start(ctx: Context) = run("Đang khởi động…", "Không kết nối được. Kiểm tra Gỡ lỗi không dây hoặc ghép đôi lại.") {
        withContext(Dispatchers.IO) {
            if (RotationBridge.service.value != null) return@withContext "Dịch vụ xoay đang chạy."
            val port = runInterruptible { localPort(ctx, AdbMdns.SERVICE_TYPE_TLS_CONNECT) }
                ?: return@withContext "Bật Gỡ lỗi không dây khi điện thoại đang kết nối Wi-Fi."
            val (key, certificate) = identity(ctx)
            val script = ctx.assets.open("start-cover-rotation.sh").bufferedReader().use { it.readText() }
            AdbConnection.Builder(HOST, port).setApi(Build.VERSION.SDK_INT).setDeviceName(DEVICE_NAME)
                .setPrivateKey(key).setCertificate(certificate).build().use { connection ->
                    if (!runInterruptible { connection.connect(4, TimeUnit.SECONDS, true) })
                        return@withContext "Hãy ghép đôi OpenCover trước."
                    runInterruptible { connection.open("shell:$script") }.use {
                        val connected = withTimeoutOrNull(4500) { RotationBridge.service.filterNotNull().first() }
                        if (connected == null) "Chưa khởi động được dịch vụ xoay." else "Dịch vụ xoay đang chạy."
                    }
                }
        }
    }

    private suspend fun run(progress: String, error: String, block: suspend () -> String): String {
        if (!operation.tryLock()) return "OpenCover đang xử lý yêu cầu trước đó."
        message.value = progress
        try {
            return block().also { message.value = it }
        } catch (e: CancellationException) {
            message.value = null
            throw e
        } catch (e: Exception) {
            Log.w("OpenCoverRotation", "Wireless debugging: ${e.javaClass.simpleName}")
            message.value = error
            return error
        } finally {
            operation.unlock()
        }
    }

    private fun localPort(ctx: Context, type: String): Int? {
        val ready = CountDownLatch(1)
        val port = AtomicInteger()
        // AdbMdns filters advertisements to local addresses. The connection itself uses loopback only.
        val discovery = AdbMdns(ctx.applicationContext, type) { _, found ->
            if (found in 1..65535 && port.compareAndSet(0, found)) ready.countDown()
        }
        discovery.start()
        return try {
            if (ready.await(5, TimeUnit.SECONDS)) port.get() else null
        } finally {
            discovery.stop()
        }
    }

    private fun identity(ctx: Context): Pair<RSAPrivateCrtKey, X509Certificate> {
        val storage = AtomicFile(File(ctx.noBackupFilesDir, "rotation-adb-key"))
        val rsa = KeyFactory.getInstance("RSA")
        val key = try {
            rsa.generatePrivate(PKCS8EncodedKeySpec(storage.readFully())) as RSAPrivateCrtKey
        } catch (_: FileNotFoundException) {
            val privateKey = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
                .generateKeyPair().private as RSAPrivateCrtKey
            val out = storage.startWrite()
            try {
                out.write(privateKey.encoded)
                storage.finishWrite(out)
            } catch (e: Exception) {
                storage.failWrite(out)
                throw e
            }
            privateKey
        }
        val publicKey = rsa.generatePublic(RSAPublicKeySpec(key.modulus, key.publicExponent))
        val name = X500Name("CN=$DEVICE_NAME")
        val now = System.currentTimeMillis()
        val certificate = JcaX509v3CertificateBuilder(name, BigInteger(127, SecureRandom()).setBit(126),
            Date(now - TimeUnit.DAYS.toMillis(1)), Date(now + TimeUnit.DAYS.toMillis(3650)), name, publicKey)
            .build(JcaContentSignerBuilder("SHA256withRSA").build(key))
        return key to JcaX509CertificateConverter().getCertificate(certificate)
    }
}
