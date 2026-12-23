package com.example.util

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import com.example.crypto.CryptoEngine
import com.example.crypto.KeystoreHardwareTier
import java.io.File

data class DeviceSecurityStatus(
    val isRootedOrCustomRom: Boolean,
    val romFlavor: String?,
    val isLowRamDevice: Boolean,
    val memoryClassMb: Int,
    val keystoreTier: KeystoreHardwareTier,
    val hasStrongBox: Boolean,
    val hasTee: Boolean,
    val hasGooglePlayServices: Boolean,
    val thermalStatus: Int
) {
    val shouldWarnRoot: Boolean get() = isRootedOrCustomRom
}

object DeviceCompat {
    private val suPaths = arrayOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/system/sd/xbin/su",
        "/system/bin/failsafe/su",
        "/data/local/xbin/su",
        "/data/local/bin/su",
        "/data/local/su",
        "/su/bin/su",
        "/magisk/.core/bin/su"
    )

    private val rootPackages = arrayOf(
        "com.topjohnwu.magisk",
        "eu.chainfire.supersu",
        "com.koushikdutta.superuser",
        "me.phh.superuser",
        "com.noshufou.android.su"
    )

    fun detectStatus(context: Context): DeviceSecurityStatus {
        val (rooted, flavor) = detectRootAndRom(context)
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        runCatching { am?.getMemoryInfo(memInfo) }
        val memClass = runCatching { am?.memoryClass ?: 256 }.getOrDefault(256)
        val totalRamGbBytes = 4_500_000_000L
        val lowRam = runCatching {
            (am?.isLowRamDevice == true) ||
                memClass <= 256 ||
                (memInfo.totalMem in 1L..totalRamGbBytes)
        }.getOrDefault(false)

        val tier = CryptoEngine.getKeystoreHardwareTier()
        val thermal = getThermalStatus(context)

        return DeviceSecurityStatus(
            isRootedOrCustomRom = rooted || flavor != null,
            romFlavor = flavor,
            isLowRamDevice = lowRam,
            memoryClassMb = memClass,
            keystoreTier = tier,
            hasStrongBox = tier == KeystoreHardwareTier.STRONGBOX,
            hasTee = tier == KeystoreHardwareTier.TEE || tier == KeystoreHardwareTier.STRONGBOX,
            hasGooglePlayServices = checkPlayServicesPresent(context),
            thermalStatus = thermal
        )
    }

    fun isLowRamDevice(context: Context): Boolean {
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            am.isLowRamDevice || am.memoryClass <= 256 || (memInfo.totalMem in 1L..4_500_000_000L)
        }.getOrDefault(false)
    }

    fun shouldReduceAnimations(context: Context): Boolean {
        val lowRam = isLowRamDevice(context)
        val powerSave = runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isPowerSaveMode == true
        }.getOrDefault(false)
        return lowRam || powerSave
    }

    fun getThermalStatus(context: Context): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        return runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.currentThermalStatus ?: 0
        }.getOrDefault(0)
    }

    fun detectRootAndRom(context: Context): Pair<Boolean, String?> {
        var rooted = false
        for (path in suPaths) {
            if (runCatching { File(path).exists() }.getOrDefault(false)) {
                rooted = true
                break
            }
        }
        if (!rooted) {
            val pm = context.packageManager
            for (pkg in rootPackages) {
                val installed = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getPackageInfo(pkg, 0)
                    }
                    true
                }.getOrDefault(false)
                if (installed) {
                    rooted = true
                    break
                }
            }
        }
        val tags = Build.TAGS.orEmpty()
        val display = Build.DISPLAY.orEmpty()
        val fingerprint = Build.FINGERPRINT.orEmpty()
        val flavor = when {
            display.contains("graphene", ignoreCase = true) ||
                fingerprint.contains("graphene", ignoreCase = true) -> "GrapheneOS"
            display.contains("lineage", ignoreCase = true) ||
                fingerprint.contains("lineage", ignoreCase = true) -> "LineageOS"
            display.contains("calyx", ignoreCase = true) ||
                fingerprint.contains("calyx", ignoreCase = true) -> "CalyxOS"
            tags.contains("test-keys", ignoreCase = true) -> "Custom ROM (test-keys)"
            else -> null
        }
        if (tags.contains("test-keys", ignoreCase = true)) {
            rooted = true
        }
        return rooted to flavor
    }

    private fun checkPlayServicesPresent(context: Context): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo("com.google.android.gms", PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo("com.google.android.gms", 0)
            }
            true
        }.getOrDefault(false)
    }
}
