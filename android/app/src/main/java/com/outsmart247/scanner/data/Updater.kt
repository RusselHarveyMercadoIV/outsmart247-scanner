package com.outsmart247.scanner.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.outsmart247.scanner.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

@Serializable
private data class GhAsset(val name: String, val url: String, val size: Long = 0)

@Serializable
private data class GhRelease(val tag_name: String, val name: String? = null, val body: String? = null, val assets: List<GhAsset> = emptyList())

data class AvailableUpdate(val versionCode: Int, val versionName: String, val notes: String, val assetUrl: String, val sizeBytes: Long)

sealed interface UpdateState {
    data object UpToDate : UpdateState
    data class Available(val update: AvailableUpdate) : UpdateState
    data class Downloading(val update: AvailableUpdate, val progress: Float) : UpdateState
    data class ReadyToInstall(val update: AvailableUpdate, val file: File) : UpdateState
    data class Failed(val update: AvailableUpdate?, val message: String) : UpdateState
}

/**
 * Checks the repo's latest GitHub release (published by CI as tag `build-<versionCode>` with the APK attached)
 * and, when it is newer than this app, downloads it and hands it to Android's installer.
 * Updates keep the app's data because every build is signed with the same key.
 */
class Updater(private val context: Context) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true) // asset downloads redirect to GitHub's file storage; OkHttp drops the token on the host change
        .build()
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    private var lastCheck = 0L

    private val _state = MutableStateFlow<UpdateState>(UpdateState.UpToDate)
    val state: StateFlow<UpdateState> = _state

    val isEnabled get() = BuildConfig.UPDATE_TOKEN.isNotBlank()

    /** Checks at most every 30 minutes unless [force]. Errors are silent unless [force] (no internet is normal). */
    suspend fun check(force: Boolean = false) = lock.withLock {
        if (!isEnabled) return@withLock
        if (_state.value is UpdateState.Downloading || _state.value is UpdateState.ReadyToInstall) return@withLock
        val now = System.currentTimeMillis()
        if (!force && now - lastCheck < 30 * 60 * 1000L) return@withLock
        try {
            val release = withContext(Dispatchers.IO) { latestRelease() }
            lastCheck = now
            val code = Regex("\\d+").findAll(release.tag_name).lastOrNull()?.value?.toIntOrNull() ?: 0
            val apk = release.assets.firstOrNull { it.name.endsWith(".apk") }
            _state.value = if (code > BuildConfig.VERSION_CODE && apk != null) {
                UpdateState.Available(
                    AvailableUpdate(code, release.name ?: release.tag_name, release.body.orEmpty(), apk.url, apk.size)
                )
            } else {
                UpdateState.UpToDate
            }
        } catch (e: Exception) {
            if (force) _state.value = UpdateState.Failed(null, "Couldn't check for updates: ${e.message ?: "no connection"}")
        }
    }

    suspend fun download(update: AvailableUpdate) {
        _state.value = UpdateState.Downloading(update, 0f)
        try {
            val file = withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, "updates").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val out = File(dir, "outsmart247-${update.versionCode}.apk")
                val req = Request.Builder().url(update.assetUrl)
                    .header("Authorization", "Bearer ${BuildConfig.UPDATE_TOKEN}")
                    .header("Accept", "application/octet-stream")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                    val body = resp.body ?: throw IOException("empty download")
                    val total = body.contentLength().takeIf { it > 0 } ?: update.sizeBytes
                    body.byteStream().use { input ->
                        out.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                done += n
                                if (total > 0) _state.value = UpdateState.Downloading(update, (done.toFloat() / total).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
                out
            }
            _state.value = UpdateState.ReadyToInstall(update, file)
        } catch (e: Exception) {
            _state.value = UpdateState.Failed(update, "Download failed: ${e.message ?: "no connection"}")
        }
    }

    /** Android requires a one-time "Allow from this source" for apps that install updates. */
    fun canInstall() = context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(from: Context) {
        from.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Opens Android's "Update this app?" screen. */
    fun install(from: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        from.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    private fun latestRelease(): GhRelease {
        val req = Request.Builder()
            .url("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
            .header("Authorization", "Bearer ${BuildConfig.UPDATE_TOKEN}")
            .header("Accept", "application/vnd.github+json")
            .build()
        return client.newCall(req).execute().use { resp ->
            if (resp.code == 404) throw IOException("no releases yet")
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            json.decodeFromString(GhRelease.serializer(), resp.body!!.string())
        }
    }
}
