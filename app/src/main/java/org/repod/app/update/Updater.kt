package org.repod.app.update

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Administrator-started update from the public release repository. Nothing runs in the background
 * and no device data is sent. Android itself rejects an APK that is not signed with RePod's key;
 * this class additionally refuses other packages and versions that are not newer.
 */
// commit(), not apply(): Android ends this process during the install, the marker must already be on disk.
@SuppressLint("ApplySharedPref")
object Updater {
    private const val RELEASES = "https://github.com/matthiasfox/repod-releases/releases"
    const val ACTION_STATUS = "org.repod.app.update.STATUS"
    private const val MAX_BYTES = 200L * 1024 * 1024
    private const val MARKER = "repod_update"

    class UpdateException(val reason: Reason, cause: Throwable? = null) : IOException(reason.name, cause)
    enum class Reason { NETWORK, NOT_NEWER, WRONG_PACKAGE, INVALID, INSTALL }

    fun installedVersion(context: Context): Pair<String, Long> {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return (info.versionName ?: "?") to PackageInfoCompat.getLongVersionCode(info)
    }

    /** Release tag of "latest", read from GitHub's redirect without any API token or identifier. */
    fun latestTag(): String {
        val connection = open("$RELEASES/latest", followRedirects = false)
        try {
            val location = connection.getHeaderField("Location")
            if (connection.responseCode !in 300..399 || location == null) throw UpdateException(Reason.NETWORK)
            return location.substringAfter("/releases/tag/", "").takeIf { it.matches(Regex("[A-Za-z0-9._-]{1,64}")) }
                ?: throw UpdateException(Reason.NETWORK)
        } catch (error: IOException) {
            throw error as? UpdateException ?: UpdateException(Reason.NETWORK, error)
        } finally { connection.disconnect() }
    }

    /** "v0.15.0-preview" is newer than "0.14.0-preview"; suffixes are ignored. */
    fun isNewer(tag: String, installed: String): Boolean {
        fun numbers(version: String) = Regex("\\d+").findAll(version.removePrefix("v").substringBefore('-')).map { it.value.toInt() }.toList()
        val remote = numbers(tag); val local = numbers(installed)
        for (index in 0 until maxOf(remote.size, local.size)) {
            val difference = remote.getOrElse(index) { 0 } - local.getOrElse(index) { 0 }
            if (difference != 0) return difference > 0
        }
        return false
    }

    fun download(context: Context, tag: String, onProgress: (Float) -> Unit): File {
        val target = File(context.cacheDir, "update.apk").apply { delete() }
        val connection = open("$RELEASES/download/$tag/RePod.apk", followRedirects = true)
        try {
            if (connection.responseCode != 200) throw UpdateException(Reason.NETWORK)
            val total = connection.contentLengthLong
            if (total > MAX_BYTES) throw UpdateException(Reason.INVALID)
            var written = 0L
            connection.inputStream.use { input -> target.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    if (Thread.currentThread().isInterrupted) throw UpdateException(Reason.NETWORK)
                    val read = input.read(buffer).takeIf { it >= 0 } ?: break
                    written += read
                    if (written > MAX_BYTES) throw UpdateException(Reason.INVALID)
                    output.write(buffer, 0, read)
                    if (total > 0) onProgress(written.toFloat() / total)
                }
            } }
            if (total > 0 && written != total) throw UpdateException(Reason.NETWORK)
            return target
        } catch (error: IOException) {
            target.delete()
            throw error as? UpdateException ?: UpdateException(Reason.NETWORK, error)
        } finally { connection.disconnect() }
    }

    /** Refuses anything but a newer version of this exact package before Android verifies the signature. */
    fun verify(context: Context, apk: File) {
        val archive = context.packageManager.getPackageArchiveInfo(apk.absolutePath, 0) ?: run { apk.delete(); throw UpdateException(Reason.INVALID) }
        if (archive.packageName != context.packageName) { apk.delete(); throw UpdateException(Reason.WRONG_PACKAGE) }
        if (PackageInfoCompat.getLongVersionCode(archive) <= installedVersion(context).second) { apk.delete(); throw UpdateException(Reason.NOT_NEWER) }
    }

    /**
     * Hands the APK to Android's installer. As Device Owner, RePod updates itself without a
     * confirmation dialog; Android then stops the old process and [PackageReplacedReceiver]
     * returns to the kiosk.
     */
    fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(context.packageName) }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("RePod.apk", 0, apk.length()).use { output ->
                    apk.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
                context.getSharedPreferences(MARKER, Context.MODE_PRIVATE).edit().putLong("requestedAt", System.currentTimeMillis()).commit()
                val status = Intent(ACTION_STATUS).setPackage(context.packageName)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                session.commit(PendingIntent.getBroadcast(context, id, status, flags).intentSender)
            }
        } catch (error: Exception) {
            installer.abandonSession(id)
            clearRequest(context)
            throw UpdateException(Reason.INSTALL, error)
        } finally { apk.delete() }
    }

    /** True once, shortly after this app asked Android to replace it; ordinary reinstalls do not reopen RePod. */
    fun consumeRequest(context: Context): Boolean {
        val preferences = context.getSharedPreferences(MARKER, Context.MODE_PRIVATE)
        val requested = preferences.getLong("requestedAt", 0)
        preferences.edit().remove("requestedAt").commit()
        return requested > 0 && System.currentTimeMillis() - requested in 0..15 * 60_000
    }

    fun clearRequest(context: Context) { context.getSharedPreferences(MARKER, Context.MODE_PRIVATE).edit().remove("requestedAt").commit() }

    private fun open(url: String, followRedirects: Boolean) = (URL(url).openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = followRedirects
        connectTimeout = 15_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "RePod-Updater")
    }
}
