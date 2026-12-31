package io.github.impostor343.luma.sync

import android.content.Context
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Build
import android.os.Process
import java.security.MessageDigest
import java.util.Locale

enum class LumaMediaConnectionStatus(val label: String) {
    LINKED("Linked"),
    NOT_INSTALLED("Not Installed"),
    SIGNING_MISMATCH("Signing Mismatch")
}

/**
 * Signature-based mutual caller & target verification for offline
 * Luma Calendar <-> Luma Media ContentProvider IPC.
 */
object LumaMediaSyncAuth {

    private val allowedPeerPackages = setOf(
        LumaMediaSyncContract.LUMA_MEDIA_PACKAGE,
        "com.luma.media"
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

    fun isLumaMediaInstalled(context: Context): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(LumaMediaSyncContract.LUMA_MEDIA_PACKAGE, 0)
            true
        }.getOrDefault(false)
    }

    fun getConnectionStatus(context: Context): LumaMediaConnectionStatus {
        if (!isLumaMediaInstalled(context)) {
            return LumaMediaConnectionStatus.NOT_INSTALLED
        }
        return if (hasMatchingSignature(context, LumaMediaSyncContract.LUMA_MEDIA_PACKAGE)) {
            LumaMediaConnectionStatus.LINKED
        } else {
            LumaMediaConnectionStatus.SIGNING_MISMATCH
        }
    }

    fun isTrustedMediaProviderAvailable(context: Context): Boolean {
        if (getConnectionStatus(context) != LumaMediaConnectionStatus.LINKED) return false
        return runCatching {
            val provider = context.packageManager.resolveContentProvider(
                LumaMediaSyncContract.LUMA_MEDIA_AUTHORITY,
                0
            )
            provider != null && provider.packageName == LumaMediaSyncContract.LUMA_MEDIA_PACKAGE
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    fun hasMatchingSignature(context: Context, peerPackage: String): Boolean {
        return runCatching {
            val pm = context.packageManager
            if (pm.checkSignatures(context.packageName, peerPackage) != PackageManager.SIGNATURE_MATCH) {
                return false
            }
            val selfCerts = getCertSha256Set(pm, context.packageName)
            val peerCerts = getCertSha256Set(pm, peerPackage)
            selfCerts.isNotEmpty() && peerCerts.any { it in selfCerts }
        }.getOrDefault(false)
    }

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
