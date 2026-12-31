package io.github.impostor343.luma.sync

import android.content.Context
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Process
import java.security.MessageDigest
import java.util.Locale

enum class LumaCollegeConnectionStatus(val label: String) {
    LINKED("Auto-sync connected"),
    PROVIDER_PENDING("Auto-sync ready when Luma updates"),
    NOT_INSTALLED("Local mode (Luma app not installed)"),
    SIGNING_MISMATCH("Signing key differs from Luma")
}

/**
 * Signature-based mutual caller & target verification for offline
 * Luma <-> Luma College ContentProvider IPC.
 */
object LumaCollegeSyncAuth {

    private val allowedPeerPackages = setOf(
        LumaCollegeSyncContract.LUMA_PACKAGE
    )

    fun isCallerAuthorized(context: Context?): Boolean {
        val ctx = context ?: return false
        val callingUid = Binder.getCallingUid()
        if (callingUid == Process.myUid()) return true

        val pm = ctx.packageManager
        val packages = pm.getPackagesForUid(callingUid) ?: return false
        val matchedPackage = packages.firstOrNull { it in allowedPeerPackages } ?: return false

        return hasMatchingSignature(ctx, matchedPackage)
    }

    fun isLumaInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(LumaCollegeSyncContract.LUMA_PACKAGE, 0)
        true
    }.getOrDefault(false)

    fun isTrustedLumaProviderAvailable(context: Context): Boolean {
        if (!isLumaInstalled(context)) return false
        if (!hasMatchingSignature(context, LumaCollegeSyncContract.LUMA_PACKAGE)) return false
        val resolved = runCatching {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                PackageManager.ComponentInfoFlags.of(0L)
            } else {
                null
            }
            val provider = if (flags != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.resolveContentProvider(LumaCollegeSyncContract.LUMA_AUTHORITY, flags)
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.resolveContentProvider(LumaCollegeSyncContract.LUMA_AUTHORITY, 0)
            }
            provider != null && provider.packageName == LumaCollegeSyncContract.LUMA_PACKAGE
        }.getOrDefault(false)
        if (resolved) return true

        // Fallback handshake probe in case package visibility cache lags after an app update
        return runCatching {
            val resp = context.contentResolver.call(
                LumaCollegeSyncContract.LUMA_URI,
                LumaCollegeSyncContract.METHOD_HANDSHAKE,
                null,
                Bundle().apply { putString(LumaCollegeSyncContract.KEY_CALLER_PACKAGE, context.packageName) }
            )
            resp != null && resp.getBoolean(LumaCollegeSyncContract.KEY_OK, false)
        }.getOrDefault(false)
    }

    fun getConnectionStatus(context: Context): LumaCollegeConnectionStatus {
        if (!isLumaInstalled(context)) {
            return LumaCollegeConnectionStatus.NOT_INSTALLED
        }
        if (!hasMatchingSignature(context, LumaCollegeSyncContract.LUMA_PACKAGE)) {
            return LumaCollegeConnectionStatus.SIGNING_MISMATCH
        }
        return if (isTrustedLumaProviderAvailable(context)) {
            LumaCollegeConnectionStatus.LINKED
        } else {
            LumaCollegeConnectionStatus.PROVIDER_PENDING
        }
    }

    @Suppress("DEPRECATION")
    fun hasMatchingSignature(context: Context, peerPackage: String): Boolean = runCatching {
        val pm = context.packageManager
        if (pm.checkSignatures(context.packageName, peerPackage) != PackageManager.SIGNATURE_MATCH) {
            return false
        }
        val selfCerts = getCertSha256Set(pm, context.packageName)
        val peerCerts = getCertSha256Set(pm, peerPackage)
        selfCerts.isNotEmpty() && peerCerts.any { it in selfCerts }
    }.getOrDefault(false)

    @Suppress("DEPRECATION")
    private fun getCertSha256Set(pm: PackageManager, packageName: String): Set<String> {
        val out = mutableSetOf<String>()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                val si = info.signingInfo ?: return out
                val sigs = if (si.hasMultipleSigners()) {
                    si.apkContentsSigners
                } else {
                    si.signingCertificateHistory ?: si.apkContentsSigners
                }
                sigs?.forEach { sig -> sha256Hex(sig.toByteArray())?.let(out::add) }
            } else {
                val info = pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
                info.signatures?.forEach { sig -> sha256Hex(sig.toByteArray())?.let(out::add) }
            }
        }
        return out
    }

    private fun sha256Hex(bytes: ByteArray): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        digest.joinToString("") { String.format(Locale.US, "%02x", it.toInt() and 0xff) }
    }.getOrNull()
}
