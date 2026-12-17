package com.android.settings.system.stadeumvoice

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * Pinned on-demand voice model manifest for Settings -> System -> Stadeum Voice.
 * Matches vendor/peel/voice/src/com/stadeum/voice/model/VoiceModelManifest.kt.
 *
 * Per d3 = c, zero model weights are baked into the OS image; Settings downloads,
 * SHA-256 verifies, and installs the pack read-only into [SHARED_MODEL_ROOT].
 */
data class VoiceModelArtifact(
    val id: String,
    val displayName: String,
    val fileName: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
    val isArchive: Boolean,
    val expectedFiles: List<String>,
)

object StadeumVoiceModelManifest {
    const val PACK_ID = "stadeum-asr-en-v1"
    const val SHARED_MODEL_ROOT = "/data/system_ce/0/stadeum-voice/models"

    const val FILE_VAD = "silero_vad.onnx"
    const val FILE_ENCODER = "encoder.onnx"
    const val FILE_DECODER = "decoder.onnx"
    const val FILE_JOINER = "joiner.onnx"
    const val FILE_TOKENS = "tokens.txt"

    val REQUIRED_FILES: List<String> = listOf(
        FILE_VAD,
        FILE_ENCODER,
        FILE_DECODER,
        FILE_JOINER,
        FILE_TOKENS,
    )

    val ARTIFACTS: List<VoiceModelArtifact> = listOf(
        VoiceModelArtifact(
            id = "silero-vad",
            displayName = "Silero VAD",
            fileName = FILE_VAD,
            url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx",
            sizeBytes = 643_854L,
            sha256 = "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6",
            isArchive = false,
            expectedFiles = listOf(FILE_VAD),
        ),
        VoiceModelArtifact(
            id = "zipformer-en-streaming",
            displayName = "English Streaming ASR",
            fileName = "sherpa-onnx-streaming-zipformer-en-kroko-2025-08-06.tar.bz2",
            url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-streaming-zipformer-en-kroko-2025-08-06.tar.bz2",
            sizeBytes = 57_269_840L,
            sha256 = "c8676e5ff9ac2a85296e53ee0fd4d5fb1db6770e7a7647166eeafe349ade6834",
            isArchive = true,
            expectedFiles = listOf(FILE_ENCODER, FILE_DECODER, FILE_JOINER, FILE_TOKENS),
        ),
    )

    private val SHA256_REGEX = Regex("^[0-9a-f]{64}$")

    fun packDirectory(): File = File(SHARED_MODEL_ROOT, PACK_ID)

    fun isInstalled(packDir: File = packDirectory()): Boolean {
        if (!packDir.isDirectory) return false
        return REQUIRED_FILES.all { name ->
            val f = File(packDir, name)
            f.isFile && f.length() > 0L
        }
    }

    fun installedSizeBytes(packDir: File = packDirectory()): Long {
        if (!packDir.isDirectory) return 0L
        return REQUIRED_FILES.sumOf { name ->
            val f = File(packDir, name)
            if (f.isFile) f.length() else 0L
        }
    }

    fun verifySha256(file: File, expectedSha256: String): Boolean {
        if (!file.isFile || !SHA256_REGEX.matches(expectedSha256)) return false
        return file.inputStream().use { sha256Hex(it) } == expectedSha256
    }

    fun sha256Hex(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            digest.update(buf, 0, n)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
