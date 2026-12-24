package net.suhock.ktvolte

import android.content.Context
import android.content.pm.PackageManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.flyfishxu.kadb.Kadb
import com.flyfishxu.kadb.cert.KadbCert
import com.flyfishxu.kadb.cert.KadbCertPolicy
import com.flyfishxu.kadb.cert.KadbPrivateKeyStore
import kotlinx.coroutines.runBlocking
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyStore
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class AdbFailure(val kind: Kind, message: String) : Exception(message) {
    enum class Kind { NO_PERMISSION, DEV_OPTIONS_OFF, UNTRUSTED_WIFI, NO_PORT, NOT_PAIRED, OTHER }
}

/** Local wireless-debugging client on 127.0.0.1, built on Kadb (Apache-2.0). */
object Adb {
    private const val WIFI_SETTING = "adb_wifi_enabled"
    private val loopback: InetAddress = InetAddress.getByName("127.0.0.1")
    private var configured = false

    private fun init(ctx: Context) = synchronized(this) {
        if (!configured) {
            KadbCert.configure(
                KeystoreWrappedKey(File(ctx.noBackupFilesDir, "adbkey.enc")),
                KadbCertPolicy(autoHealInvalidPrivateKey = false),
            )
            configured = true
        }
    }

    /** One-time pairing with the code (and optional port) from "Pair device with pairing code". */
    fun pair(ctx: Context, port: Int?, code: String) {
        init(ctx)
        val p = port ?: nsdPort(ctx, "_adb-tls-pairing._tcp", 10_000)
            ?: throw AdbFailure(
                AdbFailure.Kind.NO_PORT,
                "Pairing service not found. Enter both the port and the code from the pairing dialog.",
            )
        runBlocking { Kadb.pair("127.0.0.1", p, code, "KT VoLTE (on-device)") }
    }

    /** How long to wait for adbd after turning wireless debugging on: room to answer Android's Allow dialog. */
    private const val PROMPT_WAIT_MS = 60_000L

    /** adbd on trusted Wi-Fi starts within a few seconds; later than this, someone answered Android's dialog. */
    private const val PROMPTED_AFTER_MS = 6_000L

    /** Whether the last [withAdb] that turned wireless debugging on needed Android's Allow (this Wi-Fi not trusted). */
    @Volatile
    var lastNeededAllow = false
        private set

    /**
     * Runs [block] with wireless debugging on, then restores the previous state.
     *
     * On Wi-Fi the user marked "Always allow", adbd starts within seconds. On any other Wi-Fi, Android turns the
     * setting straight back off and shows "Allow wireless debugging on this network?"; tapping Allow (even without
     * "Always allow") starts adbd for this connection. So a 0 read back after enabling is not a refusal: the run
     * waits up to [PROMPT_WAIT_MS] for adbd before reporting the Wi-Fi as untrusted.
     */
    fun <T> withAdb(ctx: Context, block: (port: Int) -> T): T {
        init(ctx)
        val cr = ctx.contentResolver
        // Android 17 (QPR1+) redacts developer state for third-party apps: development_settings_enabled and,
        // on later builds, adb_wifi_enabled always read 0. So from API 37 on a 0 means "unknown", not "off";
        // a 1 is still trustworthy. Whether wireless debugging is on is then decided by adbd's loopback port.
        val redacted = Build.VERSION.SDK_INT >= 37
        // On but enabled by this app: an Allow tapped after an earlier run stopped waiting. Use it, then turn it off.
        val enabledByApp = marker(ctx).exists()
        val wasOn = Settings.Global.getInt(cr, WIFI_SETTING, 0) == 1 || (redacted && findAdbPort() != null)
        val turnOffAfter = !wasOn || enabledByApp
        if (!wasOn) {
            if (!redacted && Settings.Global.getInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) != 1) {
                throw AdbFailure(AdbFailure.Kind.DEV_OPTIONS_OFF, "Developer options are off")
            }
            if (ctx.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") !=
                PackageManager.PERMISSION_GRANTED
            ) {
                throw AdbFailure(AdbFailure.Kind.NO_PERMISSION, "WRITE_SECURE_SETTINGS not granted")
            }
            marker(ctx).createNewFile() // survives a crash, so cleanup() can still turn it off
            Settings.Global.putInt(cr, WIFI_SETTING, 1)
        }
        var port: Int? = null
        try {
            val start = System.currentTimeMillis()
            val deadline = start + if (wasOn) 15_000L else PROMPT_WAIT_MS
            var refused = false
            Thread.sleep(if (wasOn) 0L else 1500L)
            while (true) {
                // Before Android 17 a 0 here means adbd is not running yet (dialog open or not answered): skip the scan.
                val settingOn = !redacted && Settings.Global.getInt(cr, WIFI_SETTING, 0) == 1
                if (!redacted && !settingOn) refused = true
                if (redacted || settingOn) port = findAdbPort()
                if (port != null || System.currentTimeMillis() >= deadline) break
                Thread.sleep(1000)
            }
            if (!wasOn && port != null) {
                lastNeededAllow = refused || System.currentTimeMillis() - start > PROMPTED_AFTER_MS
            }
            return block(
                port ?: throw if (!wasOn) {
                    AdbFailure(
                        AdbFailure.Kind.UNTRUSTED_WIFI,
                        "wireless debugging did not start within ${PROMPT_WAIT_MS / 1000} s: this Wi-Fi is not " +
                            "trusted and Android's \"Allow\" was not tapped, or Wi-Fi or Developer options are off",
                    )
                } else {
                    AdbFailure(AdbFailure.Kind.NO_PORT, "wireless debugging port not found")
                },
            )
        } finally {
            if (turnOffAfter) {
                cleanup(ctx)
                // Android's dialog may still be on screen. If Allow is tapped later, wireless debugging comes on
                // with no run using it: keep the marker so the next run or boot turns it off (or a forced run uses it).
                if (port == null && !wasOn) marker(ctx).createNewFile()
            }
        }
    }

    private fun marker(ctx: Context) = File(ctx.noBackupFilesDir, "adb_wifi_enabled_by_app")

    /** Turns wireless debugging back off if this app enabled it and was killed before restoring it
     *  (the setting persists across reboots). Call only while no [withAdb] block is running. */
    fun cleanup(ctx: Context) {
        if (marker(ctx).exists() &&
            runCatching { Settings.Global.putInt(ctx.contentResolver, WIFI_SETTING, 0) }.isSuccess
        ) {
            marker(ctx).delete()
        }
    }

    fun shell(port: Int, command: String): String = try {
        Kadb.create("127.0.0.1", port, 5_000, 180_000).use { it.shell(command).allOutput }
    } catch (e: Exception) {
        val msg = generateSequence(e as Throwable) { it.cause }.joinToString(" / ") { it.toString() }
        val unpaired = listOf("Pairing required", "CERTIFICATE", "certificate", "Need adb authority").any { it in msg }
        throw AdbFailure(if (unpaired) AdbFailure.Kind.NOT_PAIRED else AdbFailure.Kind.OTHER, msg.take(300))
    }

    /**
     * adbd's TLS port is random. Busy loopback ports are found by a failing bind (no traffic), then confirmed by
     * ADB's CNXN -> STLS handshake.
     *
     * Adapted from KeepADB's LoopbackAdbScan.java by m00sfett (https://github.com/m00sfett/KeepADB), together with
     * [speaksAdbTls]. These two functions remain under the GNU AGPL v3.0, combined with this GPL-3.0 app as GPL-3.0
     * section 13 allows.
     */
    private fun findAdbPort(): Int? {
        val pool = Executors.newFixedThreadPool(8)
        try {
            val busy = (30000..65535).chunked(1024).map { c ->
                pool.submit<List<Int>> {
                    c.filter { p ->
                        runCatching {
                            ServerSocket().use {
                                it.reuseAddress = false
                                it.bind(InetSocketAddress(loopback, p), 1)
                            }
                        }.isFailure
                    }
                }
            }.flatMap { it.get(20, TimeUnit.SECONDS) }
            return busy.firstOrNull(::speaksAdbTls)
        } finally {
            pool.shutdownNow()
        }
    }

    private fun speaksAdbTls(port: Int): Boolean = runCatching {
        Socket().use { s ->
            s.connect(InetSocketAddress(loopback, port), 300)
            s.soTimeout = 700
            val banner = "host::\u0000".toByteArray()
            val cnxn = 0x4e584e43
            s.getOutputStream().write(
                ByteBuffer.allocate(24 + banner.size).order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(cnxn).putInt(0x01000001).putInt(256 * 1024).putInt(banner.size)
                    .putInt(banner.sumOf { it.toInt() and 0xff }).putInt(cnxn.inv()).put(banner).array(),
            )
            val reply = ByteArray(24)
            var n = 0
            while (n < 24) {
                val r = s.getInputStream().read(reply, n, 24 - n)
                if (r < 0) break
                n += r
            }
            val b = ByteBuffer.wrap(reply).order(ByteOrder.LITTLE_ENDIAN)
            n == 24 && b.getInt(0) == 0x534c5453 && b.getInt(20) == 0x534c5453.inv()
        }
    }.getOrDefault(false)

    /** Finds this device's own service of [type] via Android's mDNS (other phones on the LAN may advertise too). */
    private fun nsdPort(ctx: Context, type: String, timeoutMs: Long): Int? {
        val nsd = ctx.getSystemService(NsdManager::class.java)
        val own = NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }.toSet()
        val found = LinkedBlockingQueue<Int>()
        // A direct executor, never shut down: NsdManager still delivers callbacks (onServiceInfoCallbackUnregistered,
        // late onServiceUpdated) after discovery stops, and a shut-down executor rejects them with a
        // RejectedExecutionException on ConnectivityThread, which kills the app. The callbacks only offer to a queue.
        val exec = Executor { it.run() }
        val callbacks = mutableListOf<NsdManager.ServiceInfoCallback>()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                val cb = object : NsdManager.ServiceInfoCallback {
                    override fun onServiceUpdated(i: NsdServiceInfo) {
                        if (i.hostAddresses.any { it in own }) found.offer(i.port)
                    }
                    override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {}
                    override fun onServiceLost() {}
                    override fun onServiceInfoCallbackUnregistered() {}
                }
                synchronized(callbacks) { callbacks += cb }
                runCatching { nsd.registerServiceInfoCallback(info, exec, cb) }
            }
            override fun onServiceLost(info: NsdServiceInfo) {}
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
        try {
            return found.poll(timeoutMs, TimeUnit.MILLISECONDS)
        } finally {
            runCatching { nsd.stopServiceDiscovery(listener) }
            synchronized(callbacks) { callbacks.forEach { runCatching { nsd.unregisterServiceInfoCallback(it) } } }
        }
    }
}

/** The ADB private key, AES-GCM encrypted at rest with a non-exportable Android Keystore key. */
private class KeystoreWrappedKey(private val file: File) : KadbPrivateKeyStore {
    private val alias = "adb-key-wrap"

    private fun secret(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(
                        KeyProperties.BLOCK_MODE_GCM,
                    ).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build(),
            )
        }.generateKey()
    }

    override fun readPrivateKeyPem(): ByteArray? {
        if (!file.exists()) return null
        val blob = file.readBytes()
        return Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, blob, 0, 12))
            doFinal(blob, 12, blob.size - 12)
        }
    }

    override fun writePrivateKeyPemAtomic(privateKeyPem: ByteArray) {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secret()) }
        val tmp = File(file.path + ".tmp")
        tmp.writeBytes(c.iv + c.doFinal(privateKeyPem))
        check(tmp.renameTo(file)) { "cannot store ADB key" }
    }

    override fun clear() {
        file.delete()
    }
}
