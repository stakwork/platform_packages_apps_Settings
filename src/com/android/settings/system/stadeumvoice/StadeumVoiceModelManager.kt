package com.android.settings.system.stadeumvoice

import android.app.ActivityManager
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.util.Log
import java.io.File
import java.util.concurrent.Executors

/**
 * Downloads, SHA-256 verifies, extracts, and installs pinned Stadeum Voice model packs
 * (ASR, optional SLM, optional TTS) read-only into [StadeumVoiceModelManifest.SHARED_MODEL_ROOT].
 *
 * Runs inside Settings (which already holds network access & DownloadManager), keeping
 * StadeumVoice itself at zero INTERNET permission (d1 = a).
 */
class StadeumVoiceModelManager(private val context: Context) {

    interface Listener {
        fun onDownloading(artifactName: String)
        fun onVerifying()
        fun onInstalled()
        fun onFailed(reason: String)
    }

    private val appContext = context.applicationContext
    private val downloadManager = appContext.getSystemService(DownloadManager::class.java)
    private val worker = Executors.newSingleThreadExecutor()

    private var activePack: VoiceModelPack = StadeumVoiceModelManifest.ASR_PACK
    private var activeListener: Listener? = null
    private var receiverRegistered = false
    private val pendingDownloads = LinkedHashMap<Long, Pair<VoiceModelArtifact, File>>()
    private val completedFiles = LinkedHashMap<String, File>()

    private val downloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            val entry = synchronized(pendingDownloads) { pendingDownloads.remove(id) } ?: return
            handleDownloadCompleted(id, entry.first, entry.second)
        }
    }

    fun checkDeviceFit(pack: VoiceModelPack): DeviceFitCheck {
        val am = appContext.getSystemService(ActivityManager::class.java)
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val totalRam = memInfo.totalMem

        val statDir = File(StadeumVoiceModelManifest.SHARED_MODEL_ROOT).takeIf { it.exists() }
            ?: Environment.getDataDirectory()
        val statFs = StatFs(statDir.path)
        val availableBytes = statFs.availableBytes
        return StadeumVoiceModelManifest.checkDeviceFit(totalRam, availableBytes, pack)
    }

    fun startDownload(
        pack: VoiceModelPack = StadeumVoiceModelManifest.ASR_PACK,
        listener: Listener,
    ) {
        activePack = pack
        activeListener = listener

        val fit = checkDeviceFit(pack)
        if (!fit.fits) {
            listener.onFailed(fit.reason ?: "Insufficient RAM or storage")
            return
        }

        val dm = downloadManager
        if (dm == null) {
            listener.onFailed("DownloadManager unavailable")
            return
        }

        val downloadDir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        if (downloadDir == null) {
            listener.onFailed("External downloads directory unavailable")
            return
        }

        registerReceiverIfNeeded()
        synchronized(pendingDownloads) {
            pendingDownloads.clear()
            completedFiles.clear()
        }

        val firstArtifact = pack.artifacts.first()
        listener.onDownloading(firstArtifact.displayName)

        for (artifact in pack.artifacts) {
            val destFile = File(downloadDir, "stadeum-voice-${pack.packId}-${artifact.fileName}")
            if (destFile.exists()) destFile.delete()

            val request = DownloadManager.Request(Uri.parse(artifact.url))
                .setTitle(artifact.displayName)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                .setDestinationUri(Uri.fromFile(destFile))
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)

            val downloadId = dm.enqueue(request)
            synchronized(pendingDownloads) {
                pendingDownloads[downloadId] = artifact to destFile
            }
        }
    }

    fun deleteInstalledPack(pack: VoiceModelPack = StadeumVoiceModelManifest.ASR_PACK): Boolean {
        val dir = StadeumVoiceModelManifest.packDirectory(pack)
        if (!dir.exists()) return true
        // Clear read-only flags before deleting.
        dir.walkBottomUp().forEach { it.setWritable(true, false) }
        return dir.deleteRecursively()
    }

    fun release() {
        activeListener = null
        unregisterReceiverIfNeeded()
        worker.shutdownNow()
    }

    private fun handleDownloadCompleted(
        downloadId: Long,
        artifact: VoiceModelArtifact,
        destFile: File,
    ) {
        val dm = downloadManager ?: return
        val query = DownloadManager.Query().setFilterById(downloadId)
        var status = DownloadManager.STATUS_FAILED
        var reason = 0
        dm.query(query)?.use { cursor ->
            if (cursor.moveToFirst()) {
                status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
            }
        }

        if (status != DownloadManager.STATUS_SUCCESSFUL || !destFile.isFile) {
            failAndCleanup("Download failed for ${artifact.displayName} (reason=$reason)")
            return
        }

        val allDone = synchronized(pendingDownloads) {
            completedFiles[artifact.id] = destFile
            pendingDownloads.isEmpty()
        }

        if (allDone) {
            activeListener?.onVerifying()
            val filesSnapshot = synchronized(pendingDownloads) { HashMap(completedFiles) }
            val packSnapshot = activePack
            worker.execute { verifyAndInstallPack(packSnapshot, filesSnapshot) }
        }
    }

    private fun verifyAndInstallPack(
        pack: VoiceModelPack,
        downloaded: Map<String, File>,
    ) {
        val rootDir = File(StadeumVoiceModelManifest.SHARED_MODEL_ROOT)
        val stagingDir = File(rootDir, "${pack.packId}.staging")
        val targetDir = StadeumVoiceModelManifest.packDirectory(pack)

        try {
            if (!rootDir.exists() && !rootDir.mkdirs()) {
                throw IllegalStateException("Unable to create model root $rootDir")
            }
            rootDir.setReadable(true, false)
            rootDir.setExecutable(true, false)

            if (stagingDir.exists()) {
                stagingDir.walkBottomUp().forEach { it.setWritable(true, false) }
                stagingDir.deleteRecursively()
            }
            if (!stagingDir.mkdirs()) {
                throw IllegalStateException("Unable to create staging dir $stagingDir")
            }

            for (artifact in pack.artifacts) {
                val file = downloaded[artifact.id]
                    ?: throw IllegalStateException("Missing downloaded artifact ${artifact.id}")
                if (file.length() != artifact.sizeBytes) {
                    throw SecurityException(
                        "Size mismatch for ${artifact.fileName}: expected ${artifact.sizeBytes}, got ${file.length()}",
                    )
                }
                if (!StadeumVoiceModelManifest.verifySha256(file, artifact.sha256)) {
                    throw SecurityException("SHA-256 mismatch for ${artifact.fileName}")
                }

                if (artifact.isArchive) {
                    extractTarBz2ToFlatStaging(
                        archive = file,
                        stagingDir = stagingDir,
                        expectedFiles = artifact.expectedFiles,
                        expectedDirs = artifact.expectedDirs,
                    )
                } else {
                    val out = File(stagingDir, artifact.fileName)
                    file.copyTo(out, overwrite = true)
                }
            }

            if (!StadeumVoiceModelManifest.isInstalled(stagingDir, pack)) {
                throw IllegalStateException("Installed pack ${pack.packId} missing required model files")
            }

            // Mark all installed model files world-readable and read-only so StadeumVoice (:session)
            // can open read-only FDs while never mutating model weights.
            stagingDir.walkTopDown().forEach { entry ->
                entry.setReadable(true, false)
                if (entry.isDirectory) {
                    entry.setExecutable(true, false)
                } else {
                    entry.setWritable(false, false)
                }
            }

            if (targetDir.exists()) {
                targetDir.walkBottomUp().forEach { it.setWritable(true, false) }
                targetDir.deleteRecursively()
            }
            if (!stagingDir.renameTo(targetDir)) {
                throw IllegalStateException("Failed to move staging pack into $targetDir")
            }

            cleanupTempFiles(downloaded.values)
            unregisterReceiverIfNeeded()
            Log.i(TAG, "Verified and installed Stadeum Voice pack ${pack.packId} at $targetDir")
            activeListener?.onInstalled()
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to verify/install voice model pack ${pack.packId}", t)
            stagingDir.walkBottomUp().forEach { it.setWritable(true, false) }
            stagingDir.deleteRecursively()
            cleanupTempFiles(downloaded.values)
            unregisterReceiverIfNeeded()
            activeListener?.onFailed(t.message ?: "Verification failed")
        }
    }

    private fun extractTarBz2ToFlatStaging(
        archive: File,
        stagingDir: File,
        expectedFiles: List<String>,
        expectedDirs: List<String>,
    ) {
        val extractDir = File(stagingDir, ".extract")
        if (!extractDir.mkdirs()) {
            throw IllegalStateException("Failed to create extract dir $extractDir")
        }
        try {
            val proc = ProcessBuilder("/system/bin/tar", "-xjf", archive.absolutePath, "-C", extractDir.absolutePath)
                .redirectErrorStream(true)
                .start()
            val output = proc.inputStream.bufferedReader().readText()
            val rc = proc.waitFor()
            if (rc != 0) {
                throw IllegalStateException("tar extraction failed (rc=$rc): ${output.take(300)}")
            }

            val extractCanonical = extractDir.canonicalPath
            val wantedFiles = expectedFiles.toSet()
            val wantedDirs = expectedDirs.toSet()
            extractDir.walkTopDown().forEach { candidate ->
                if (!candidate.canonicalPath.startsWith(extractCanonical)) {
                    throw SecurityException("Path traversal detected in archive: ${candidate.path}")
                }
                if (candidate.isFile && candidate.name in wantedFiles) {
                    candidate.copyTo(File(stagingDir, candidate.name), overwrite = true)
                } else if (candidate.isDirectory && candidate.name in wantedDirs) {
                    val destDir = File(stagingDir, candidate.name)
                    candidate.copyRecursively(destDir, overwrite = true)
                }
            }
        } finally {
            extractDir.deleteRecursively()
        }
    }

    private fun failAndCleanup(reason: String) {
        val files = synchronized(pendingDownloads) {
            val list = completedFiles.values.toList() + pendingDownloads.values.map { it.second }
            pendingDownloads.clear()
            completedFiles.clear()
            list
        }
        cleanupTempFiles(files)
        unregisterReceiverIfNeeded()
        activeListener?.onFailed(reason)
    }

    private fun cleanupTempFiles(files: Collection<File>) {
        files.forEach { runCatching { if (it.exists()) it.delete() } }
    }

    private fun registerReceiverIfNeeded() {
        if (receiverRegistered) return
        appContext.registerReceiver(
            downloadReceiver,
            IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            Context.RECEIVER_EXPORTED,
        )
        receiverRegistered = true
    }

    private fun unregisterReceiverIfNeeded() {
        if (!receiverRegistered) return
        runCatching { appContext.unregisterReceiver(downloadReceiver) }
        receiverRegistered = false
    }

    companion object {
        private const val TAG = "StadeumVoiceModels"
    }
}
