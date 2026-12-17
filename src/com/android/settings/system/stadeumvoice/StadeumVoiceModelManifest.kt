package com.android.settings.system.stadeumvoice

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * Pinned on-demand voice model manifest for Settings -> System -> Stadeum Voice.
 * Matches vendor/peel/voice/src/com/stadeum/voice/model/VoiceModelManifest.kt.
 *
 * Per d3 = c, zero model weights are baked into the OS image; Settings downloads,
 * SHA-256 verifies, and installs each pack read-only into [SHARED_MODEL_ROOT].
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
    val expectedDirs: List<String> = emptyList(),
)

data class VoiceModelPack(
    val packId: String,
    val displayName: String,
    val requiredFiles: List<String>,
    val artifacts: List<VoiceModelArtifact>,
    val minRamMb: Long,
    val minFreeStorageMb: Long,
)

data class DeviceFitCheck(
    val fits: Boolean,
    val reason: String? = null,
)

object StadeumVoiceModelManifest {
    const val PACK_ID = "stadeum-asr-en-v1"
    const val SLM_PACK_ID = "stadeum-slm-qwen3-0.6b-v1"
    const val TTS_PACK_ID = "stadeum-tts-en-piper-v1"
    const val KWS_PACK_ID = "stadeum-kws-en-v1"
    const val SPEAKER_ID_PACK_ID = "stadeum-speaker-id-en-v1"
    const val SHARED_MODEL_ROOT = "/data/system_ce/0/stadeum-voice/models"

    const val FILE_VAD = "silero_vad.onnx"
    const val FILE_ENCODER = "encoder.onnx"
    const val FILE_DECODER = "decoder.onnx"
    const val FILE_JOINER = "joiner.onnx"
    const val FILE_TOKENS = "tokens.txt"

    const val FILE_SLM_GGUF = "Qwen3-0.6B-Q4_K_M.gguf"

    const val FILE_TTS_MODEL = "en_US-lessac-medium.onnx"
    const val FILE_TTS_TOKENS = "tokens.txt"
    const val DIR_TTS_ESPEAK_DATA = "espeak-ng-data"

    const val FILE_KWS_ENCODER = "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx"
    const val FILE_KWS_DECODER = "decoder-epoch-12-avg-2-chunk-16-left-64.onnx"
    const val FILE_KWS_JOINER = "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx"
    const val FILE_KWS_TOKENS = "tokens.txt"

    const val FILE_SPEAKER_MODEL = "3dspeaker_speech_eres2net_sv_en_voxceleb_16k.onnx"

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

    val ASR_PACK = VoiceModelPack(
        packId = PACK_ID,
        displayName = "English streaming ASR + Silero VAD",
        requiredFiles = REQUIRED_FILES,
        artifacts = ARTIFACTS,
        minRamMb = 2048L,
        minFreeStorageMb = 192L,
    )

    val SLM_PACK = VoiceModelPack(
        packId = SLM_PACK_ID,
        displayName = "Qwen3 0.6B On-Device Planner (Q4_K_M)",
        requiredFiles = listOf(FILE_SLM_GGUF),
        artifacts = listOf(
            VoiceModelArtifact(
                id = "qwen3-0.6b-q4km",
                displayName = "Qwen3 0.6B Planner (Q4_K_M)",
                fileName = FILE_SLM_GGUF,
                url = "https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/resolve/main/Qwen3-0.6B-Q4_K_M.gguf",
                sizeBytes = 396_705_472L,
                sha256 = "ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a",
                isArchive = false,
                expectedFiles = listOf(FILE_SLM_GGUF),
            ),
        ),
        minRamMb = 4096L,
        minFreeStorageMb = 1024L,
    )

    val TTS_PACK = VoiceModelPack(
        packId = TTS_PACK_ID,
        displayName = "Piper English Offline Voice (int8)",
        requiredFiles = listOf(FILE_TTS_MODEL, FILE_TTS_TOKENS),
        artifacts = listOf(
            VoiceModelArtifact(
                id = "piper-en-us-lessac-int8",
                displayName = "Piper English Voice",
                fileName = "vits-piper-en_US-lessac-medium-int8.tar.bz2",
                url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-lessac-medium-int8.tar.bz2",
                sizeBytes = 20_969_179L,
                sha256 = "f1c6d0295cf16087b05f80fdca5b44daca5cd78e2c425d419a42ba34929805f9",
                isArchive = true,
                expectedFiles = listOf(FILE_TTS_MODEL, FILE_TTS_TOKENS),
                expectedDirs = listOf(DIR_TTS_ESPEAK_DATA),
            ),
        ),
        minRamMb = 2048L,
        minFreeStorageMb = 128L,
    )

    val KWS_PACK = VoiceModelPack(
        packId = KWS_PACK_ID,
        displayName = "Hands-free wake word (Zipformer KWS 3.3M)",
        requiredFiles = listOf(
            FILE_KWS_ENCODER,
            FILE_KWS_DECODER,
            FILE_KWS_JOINER,
            FILE_KWS_TOKENS,
        ),
        artifacts = listOf(
            VoiceModelArtifact(
                id = "kws-zipformer-gigaspeech-en",
                displayName = "English Keyword Spotting (Zipformer 3.3M)",
                fileName = "sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01.tar.bz2",
                url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01.tar.bz2",
                sizeBytes = 17_626_723L,
                sha256 = "f170013b4716e41b62b9bfd809687c207cef798ef9bc6534d524e17af9b6561a",
                isArchive = true,
                expectedFiles = listOf(
                    FILE_KWS_ENCODER,
                    FILE_KWS_DECODER,
                    FILE_KWS_JOINER,
                    FILE_KWS_TOKENS,
                ),
            ),
        ),
        minRamMb = 2048L,
        minFreeStorageMb = 64L,
    )

    val SPEAKER_ID_PACK = VoiceModelPack(
        packId = SPEAKER_ID_PACK_ID,
        displayName = "Personal voice recognition (3D-Speaker ERes2Net)",
        requiredFiles = listOf(FILE_SPEAKER_MODEL),
        artifacts = listOf(
            VoiceModelArtifact(
                id = "3dspeaker-eres2net-en-voxceleb",
                displayName = "Speaker Verification (3D-Speaker ERes2Net EN)",
                fileName = FILE_SPEAKER_MODEL,
                url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/speaker-recongition-models/3dspeaker_speech_eres2net_sv_en_voxceleb_16k.onnx",
                sizeBytes = 26_485_264L,
                sha256 = "c4947caf150b8502fdd75bbe4089b971ab1ec42e90ee3ba547faca2cde44d9ee",
                isArchive = false,
                expectedFiles = listOf(FILE_SPEAKER_MODEL),
            ),
        ),
        minRamMb = 2048L,
        minFreeStorageMb = 96L,
    )

    private val SHA256_REGEX = Regex("^[0-9a-f]{64}$")

    fun packDirectory(pack: VoiceModelPack = ASR_PACK): File = File(SHARED_MODEL_ROOT, pack.packId)

    fun isInstalled(
        packDir: File = packDirectory(ASR_PACK),
        pack: VoiceModelPack = ASR_PACK,
    ): Boolean {
        if (!packDir.isDirectory) return false
        return pack.requiredFiles.all { name ->
            val f = File(packDir, name)
            f.isFile && f.length() > 0L
        }
    }

    fun installedSizeBytes(
        packDir: File = packDirectory(ASR_PACK),
        pack: VoiceModelPack = ASR_PACK,
    ): Long {
        if (!packDir.isDirectory) return 0L
        return pack.requiredFiles.sumOf { name ->
            val f = File(packDir, name)
            if (f.isFile) f.length() else 0L
        }
    }

    fun checkDeviceFit(
        totalRamBytes: Long,
        availableStorageBytes: Long,
        pack: VoiceModelPack,
    ): DeviceFitCheck {
        val totalRamMb = totalRamBytes / (1024L * 1024L)
        val freeStorageMb = availableStorageBytes / (1024L * 1024L)
        if (totalRamMb < pack.minRamMb) {
            return DeviceFitCheck(
                fits = false,
                reason = "Needs at least ${pack.minRamMb} MB RAM (device has $totalRamMb MB)",
            )
        }
        if (freeStorageMb < pack.minFreeStorageMb) {
            return DeviceFitCheck(
                fits = false,
                reason = "Needs at least ${pack.minFreeStorageMb} MB free storage ($freeStorageMb MB available)",
            )
        }
        return DeviceFitCheck(fits = true)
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
