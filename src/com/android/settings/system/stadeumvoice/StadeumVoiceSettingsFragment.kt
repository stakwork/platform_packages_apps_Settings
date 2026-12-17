package com.android.settings.system.stadeumvoice

import android.app.AlertDialog
import android.app.settings.SettingsEnums
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.EditText
import android.widget.Toast
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import com.android.settings.R
import com.android.settings.core.SubSettingLauncher
import com.android.settings.dashboard.DashboardFragment
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Settings -> System -> Stadeum Voice.
 * Controls master enable/disable, home-screen voice pill visibility (synced with Launcher3),
 * spoken confirmations (TTS), confirmation policy strictness, on-demand SHA-256-verified
 * offline ASR/VAD, SLM, and TTS model packs (with RAM/storage fit checks), and the local
 * hash-chained action audit-log viewer.
 */
class StadeumVoiceSettingsFragment : DashboardFragment() {

    private val auditExecutor = Executors.newSingleThreadExecutor()

    private lateinit var modelManager: StadeumVoiceModelManager
    private var enabledPref: SwitchPreferenceCompat? = null
    private var homePillPref: SwitchPreferenceCompat? = null
    private var spokenRepliesPref: SwitchPreferenceCompat? = null
    private var policyPref: ListPreference? = null

    private var asrStatusPref: Preference? = null
    private var asrDownloadPref: Preference? = null
    private var asrRemovePref: Preference? = null

    private var slmStatusPref: Preference? = null
    private var slmDownloadPref: Preference? = null
    private var slmRemovePref: Preference? = null

    private var ttsStatusPref: Preference? = null
    private var ttsDownloadPref: Preference? = null
    private var ttsRemovePref: Preference? = null

    private var wakeWordModePref: ListPreference? = null
    private var kwsStatusPref: Preference? = null
    private var kwsDownloadPref: Preference? = null
    private var kwsRemovePref: Preference? = null

    private var lockScreenVoicePref: SwitchPreferenceCompat? = null
    private var voiceprintEnrollPref: Preference? = null
    private var voiceprintResetPref: Preference? = null
    private var speakerStatusPref: Preference? = null
    private var speakerDownloadPref: Preference? = null
    private var speakerRemovePref: Preference? = null

    private var personalVocabPref: Preference? = null
    private var personalRoutinesPref: Preference? = null
    private var nightlyAdaptPref: Preference? = null

    private var auditIntegrityPref: Preference? = null
    private var auditOpenPref: Preference? = null
    private var busy = false

    override fun getLogTag(): String = TAG

    override fun getPreferenceScreenResId(): Int = R.xml.stadeum_voice_settings

    override fun getMetricsCategory(): Int = SettingsEnums.PAGE_VISIBLE

    override fun onCreate(icicle: Bundle?) {
        super.onCreate(icicle)
        modelManager = StadeumVoiceModelManager(requireContext())
        enabledPref = findPreference(KEY_ENABLED)
        homePillPref = findPreference(KEY_HOME_PILL)
        spokenRepliesPref = findPreference(KEY_SPOKEN_REPLIES)
        policyPref = findPreference(KEY_CONFIRMATION_POLICY)

        asrStatusPref = findPreference(KEY_STATUS)
        asrDownloadPref = findPreference(KEY_DOWNLOAD)
        asrRemovePref = findPreference(KEY_REMOVE)

        slmStatusPref = findPreference(KEY_SLM_STATUS)
        slmDownloadPref = findPreference(KEY_SLM_DOWNLOAD)
        slmRemovePref = findPreference(KEY_SLM_REMOVE)

        ttsStatusPref = findPreference(KEY_TTS_STATUS)
        ttsDownloadPref = findPreference(KEY_TTS_DOWNLOAD)
        ttsRemovePref = findPreference(KEY_TTS_REMOVE)

        wakeWordModePref = findPreference(KEY_WAKE_WORD_MODE)
        kwsStatusPref = findPreference(KEY_KWS_STATUS)
        kwsDownloadPref = findPreference(KEY_KWS_DOWNLOAD)
        kwsRemovePref = findPreference(KEY_KWS_REMOVE)

        lockScreenVoicePref = findPreference(KEY_LOCK_SCREEN_ENABLED)
        voiceprintEnrollPref = findPreference(KEY_VOICEPRINT_ENROLL)
        voiceprintResetPref = findPreference(KEY_VOICEPRINT_RESET)
        speakerStatusPref = findPreference(KEY_SPEAKER_STATUS)
        speakerDownloadPref = findPreference(KEY_SPEAKER_DOWNLOAD)
        speakerRemovePref = findPreference(KEY_SPEAKER_REMOVE)

        personalVocabPref = findPreference(KEY_PERSONAL_VOCAB)
        personalRoutinesPref = findPreference(KEY_PERSONAL_ROUTINES)
        nightlyAdaptPref = findPreference(KEY_NIGHTLY_ADAPT)

        auditIntegrityPref = findPreference(KEY_AUDIT_INTEGRITY)
        auditOpenPref = findPreference(KEY_AUDIT_OPEN)

        enabledPref?.setOnPreferenceChangeListener { _, newValue ->
            val enabled = newValue as Boolean
            Settings.Secure.putInt(requireContext().contentResolver, SECURE_KEY_ENABLED, if (enabled) 1 else 0)
            updateDependentState(enabled)
            true
        }

        homePillPref?.setOnPreferenceChangeListener { _, newValue ->
            val visible = newValue as Boolean
            val cr = requireContext().contentResolver
            Settings.Secure.putInt(cr, SECURE_KEY_HOME_PILL_VISIBLE, if (visible) 1 else 0)
            // Broadcast sync hint for Launcher3's pref_show_qsb_on_homescreen.
            requireContext().sendBroadcast(
                Intent(ACTION_SYNC_HOME_PILL).apply {
                    putExtra(EXTRA_SHOW_QSB_ON_HOMESCREEN, visible)
                },
            )
            true
        }

        spokenRepliesPref?.setOnPreferenceChangeListener { _, newValue ->
            val spoken = newValue as Boolean
            Settings.Secure.putInt(
                requireContext().contentResolver,
                SECURE_KEY_SPOKEN_REPLIES,
                if (spoken) 1 else 0,
            )
            true
        }

        policyPref?.setOnPreferenceChangeListener { _, newValue ->
            val policy = (newValue as? String) ?: POLICY_STANDARD
            Settings.Secure.putString(requireContext().contentResolver, SECURE_KEY_CONFIRMATION_POLICY, policy)
            updatePolicySummary(policy)
            true
        }

        bindPackControls(
            pack = StadeumVoiceModelManifest.ASR_PACK,
            statusPref = asrStatusPref,
            downloadPref = asrDownloadPref,
            removePref = asrRemovePref,
        )
        bindPackControls(
            pack = StadeumVoiceModelManifest.SLM_PACK,
            statusPref = slmStatusPref,
            downloadPref = slmDownloadPref,
            removePref = slmRemovePref,
        )
        bindPackControls(
            pack = StadeumVoiceModelManifest.TTS_PACK,
            statusPref = ttsStatusPref,
            downloadPref = ttsDownloadPref,
            removePref = ttsRemovePref,
        )
        bindPackControls(
            pack = StadeumVoiceModelManifest.KWS_PACK,
            statusPref = kwsStatusPref,
            downloadPref = kwsDownloadPref,
            removePref = kwsRemovePref,
        )
        bindPackControls(
            pack = StadeumVoiceModelManifest.SPEAKER_ID_PACK,
            statusPref = speakerStatusPref,
            downloadPref = speakerDownloadPref,
            removePref = speakerRemovePref,
        )

        wakeWordModePref?.setOnPreferenceChangeListener { _, newValue ->
            val mode = (newValue as? String) ?: WAKE_WORD_OFF
            Settings.Secure.putString(requireContext().contentResolver, SECURE_KEY_WAKE_WORD_MODE, mode)
            updateWakeWordSummary(mode)
            true
        }

        lockScreenVoicePref?.setOnPreferenceChangeListener { _, newValue ->
            val allowed = newValue as Boolean
            Settings.Secure.putInt(
                requireContext().contentResolver,
                SECURE_KEY_LOCK_SCREEN_ENABLED,
                if (allowed) 1 else 0,
            )
            true
        }

        voiceprintEnrollPref?.setOnPreferenceClickListener {
            val intent = Intent(ACTION_ENROLL_VOICEPRINT)
            try {
                startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(
                    requireContext(),
                    R.string.stadeum_voice_speaker_status_not_installed,
                    Toast.LENGTH_SHORT,
                ).show()
            }
            true
        }

        voiceprintResetPref?.setOnPreferenceClickListener {
            auditExecutor.execute {
                callPersonalizationProvider(METHOD_RESET_VOICEPRINT)
                activity?.runOnUiThread {
                    context?.let {
                        Toast.makeText(it, R.string.stadeum_voice_voiceprint_reset_done, Toast.LENGTH_SHORT).show()
                    }
                    refreshPersonalizationSummary()
                }
            }
            true
        }

        personalVocabPref?.setOnPreferenceClickListener {
            showAddVocabularyDialog()
            true
        }

        personalRoutinesPref?.setOnPreferenceClickListener {
            showAddRoutineDialog()
            true
        }

        nightlyAdaptPref?.setOnPreferenceClickListener {
            auditExecutor.execute {
                val res = callPersonalizationProvider(METHOD_RUN_ADAPTATION)
                val count = res?.getInt(KEY_COMPILED_ENTRIES, 0) ?: 0
                activity?.runOnUiThread {
                    context?.let {
                        Toast.makeText(
                            it,
                            getString(R.string.stadeum_voice_nightly_adapt_done, count),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
            true
        }

        auditOpenPref?.setOnPreferenceClickListener {
            SubSettingLauncher(requireContext())
                .setDestination(StadeumVoiceAuditLogFragment::class.java.name)
                .setTitleRes(R.string.stadeum_voice_audit_viewer_title)
                .setSourceMetricsCategory(metricsCategory)
                .launch()
            true
        }
    }

    override fun onResume() {
        super.onResume()
        refreshState()
    }

    override fun onDestroy() {
        auditExecutor.shutdownNow()
        modelManager.release()
        super.onDestroy()
    }

    private fun bindPackControls(
        pack: VoiceModelPack,
        statusPref: Preference?,
        downloadPref: Preference?,
        removePref: Preference?,
    ) {
        downloadPref?.setOnPreferenceClickListener {
            if (!busy) {
                startModelDownload(pack, statusPref)
            }
            true
        }
        removePref?.setOnPreferenceClickListener {
            if (!busy) {
                modelManager.deleteInstalledPack(pack)
                Toast.makeText(requireContext(), R.string.stadeum_voice_model_removed, Toast.LENGTH_SHORT).show()
                refreshState()
            }
            true
        }
    }

    private fun startModelDownload(pack: VoiceModelPack, statusPref: Preference?) {
        busy = true
        setAllPackControlsEnabled(false)

        modelManager.startDownload(pack, object : StadeumVoiceModelManager.Listener {
            override fun onDownloading(artifactName: String) {
                activity?.runOnUiThread {
                    statusPref?.summary = getString(R.string.stadeum_voice_model_status_downloading, artifactName)
                }
            }

            override fun onVerifying() {
                activity?.runOnUiThread {
                    statusPref?.summary = getString(R.string.stadeum_voice_model_status_verifying)
                }
            }

            override fun onInstalled() {
                activity?.runOnUiThread {
                    busy = false
                    context?.let {
                        Toast.makeText(it, R.string.stadeum_voice_download_complete, Toast.LENGTH_SHORT).show()
                    }
                    refreshState()
                }
            }

            override fun onFailed(reason: String) {
                activity?.runOnUiThread {
                    busy = false
                    context?.let {
                        Toast.makeText(
                            it,
                            getString(R.string.stadeum_voice_download_failed, reason),
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                    refreshState()
                }
            }
        })
    }

    private fun setAllPackControlsEnabled(enabled: Boolean) {
        asrDownloadPref?.isEnabled = enabled
        asrRemovePref?.isEnabled = enabled
        slmDownloadPref?.isEnabled = enabled
        slmRemovePref?.isEnabled = enabled
        ttsDownloadPref?.isEnabled = enabled
        ttsRemovePref?.isEnabled = enabled
        kwsDownloadPref?.isEnabled = enabled
        kwsRemovePref?.isEnabled = enabled
        speakerDownloadPref?.isEnabled = enabled
        speakerRemovePref?.isEnabled = enabled
    }

    private fun refreshState() {
        val cr = requireContext().contentResolver
        val enabled = Settings.Secure.getInt(cr, SECURE_KEY_ENABLED, 1) != 0
        val homePillVisible = Settings.Secure.getInt(cr, SECURE_KEY_HOME_PILL_VISIBLE, 1) != 0
        val spokenReplies = Settings.Secure.getInt(cr, SECURE_KEY_SPOKEN_REPLIES, 0) != 0
        val policy = Settings.Secure.getString(cr, SECURE_KEY_CONFIRMATION_POLICY) ?: POLICY_STANDARD
        val wakeWordMode = Settings.Secure.getString(cr, SECURE_KEY_WAKE_WORD_MODE) ?: WAKE_WORD_OFF
        val lockScreenEnabled = Settings.Secure.getInt(cr, SECURE_KEY_LOCK_SCREEN_ENABLED, 1) != 0

        enabledPref?.isChecked = enabled
        homePillPref?.isChecked = homePillVisible
        spokenRepliesPref?.isChecked = spokenReplies
        policyPref?.value = policy
        wakeWordModePref?.value = wakeWordMode
        lockScreenVoicePref?.isChecked = lockScreenEnabled
        updatePolicySummary(policy)
        updateWakeWordSummary(wakeWordMode)
        updateDependentState(enabled)

        if (!busy) {
            refreshPackUi(
                pack = StadeumVoiceModelManifest.ASR_PACK,
                statusPref = asrStatusPref,
                downloadPref = asrDownloadPref,
                removePref = asrRemovePref,
                installedSummaryRes = R.string.stadeum_voice_model_status_installed,
                notInstalledSummaryRes = R.string.stadeum_voice_model_status_not_installed,
                downloadTitleRes = R.string.stadeum_voice_model_download_title,
                redownloadTitleRes = R.string.stadeum_voice_model_redownload_title,
            )
            refreshPackUi(
                pack = StadeumVoiceModelManifest.SLM_PACK,
                statusPref = slmStatusPref,
                downloadPref = slmDownloadPref,
                removePref = slmRemovePref,
                installedSummaryRes = R.string.stadeum_voice_slm_status_installed,
                notInstalledSummaryRes = R.string.stadeum_voice_slm_status_not_installed,
                downloadTitleRes = R.string.stadeum_voice_slm_download_title,
                redownloadTitleRes = R.string.stadeum_voice_slm_redownload_title,
            )
            refreshPackUi(
                pack = StadeumVoiceModelManifest.TTS_PACK,
                statusPref = ttsStatusPref,
                downloadPref = ttsDownloadPref,
                removePref = ttsRemovePref,
                installedSummaryRes = R.string.stadeum_voice_tts_status_installed,
                notInstalledSummaryRes = R.string.stadeum_voice_tts_status_not_installed,
                downloadTitleRes = R.string.stadeum_voice_tts_download_title,
                redownloadTitleRes = R.string.stadeum_voice_tts_redownload_title,
            )
            refreshPackUi(
                pack = StadeumVoiceModelManifest.KWS_PACK,
                statusPref = kwsStatusPref,
                downloadPref = kwsDownloadPref,
                removePref = kwsRemovePref,
                installedSummaryRes = R.string.stadeum_voice_kws_status_installed,
                notInstalledSummaryRes = R.string.stadeum_voice_kws_status_not_installed,
                downloadTitleRes = R.string.stadeum_voice_kws_download_title,
                redownloadTitleRes = R.string.stadeum_voice_kws_redownload_title,
            )
            refreshPackUi(
                pack = StadeumVoiceModelManifest.SPEAKER_ID_PACK,
                statusPref = speakerStatusPref,
                downloadPref = speakerDownloadPref,
                removePref = speakerRemovePref,
                installedSummaryRes = R.string.stadeum_voice_speaker_status_installed,
                notInstalledSummaryRes = R.string.stadeum_voice_speaker_status_not_installed,
                downloadTitleRes = R.string.stadeum_voice_speaker_download_title,
                redownloadTitleRes = R.string.stadeum_voice_speaker_redownload_title,
            )
        }

        refreshPersonalizationSummary()
        refreshAuditIntegrity()
    }

    private fun refreshPackUi(
        pack: VoiceModelPack,
        statusPref: Preference?,
        downloadPref: Preference?,
        removePref: Preference?,
        installedSummaryRes: Int,
        notInstalledSummaryRes: Int,
        downloadTitleRes: Int,
        redownloadTitleRes: Int,
    ) {
        val packDir = StadeumVoiceModelManifest.packDirectory(pack)
        val installed = StadeumVoiceModelManifest.isInstalled(packDir, pack)
        if (installed) {
            val mb = String.format(
                Locale.US,
                "%.1f",
                StadeumVoiceModelManifest.installedSizeBytes(packDir, pack) / (1024.0 * 1024.0),
            )
            statusPref?.summary = getString(installedSummaryRes, mb)
            downloadPref?.setTitle(redownloadTitleRes)
        } else {
            statusPref?.summary = getString(notInstalledSummaryRes)
            downloadPref?.setTitle(downloadTitleRes)
        }
        downloadPref?.isEnabled = true
        removePref?.isEnabled = installed
    }

    private fun updateDependentState(enabled: Boolean) {
        homePillPref?.isEnabled = enabled
        spokenRepliesPref?.isEnabled = enabled
        policyPref?.isEnabled = enabled
        wakeWordModePref?.isEnabled = enabled
        lockScreenVoicePref?.isEnabled = enabled
        voiceprintEnrollPref?.isEnabled = enabled
        personalVocabPref?.isEnabled = enabled
        personalRoutinesPref?.isEnabled = enabled
        nightlyAdaptPref?.isEnabled = enabled
    }

    private fun updateWakeWordSummary(mode: String) {
        val summaryRes = when (mode) {
            WAKE_WORD_SCREEN_ON -> R.string.stadeum_voice_wake_word_mode_screen_on_summary
            WAKE_WORD_CHARGING -> R.string.stadeum_voice_wake_word_mode_charging_summary
            WAKE_WORD_BOTH -> R.string.stadeum_voice_wake_word_mode_both_summary
            else -> R.string.stadeum_voice_wake_word_mode_off_summary
        }
        wakeWordModePref?.setSummary(summaryRes)
    }

    private fun callPersonalizationProvider(
        method: String,
        arg: String? = null,
        extras: Bundle? = null,
    ): Bundle? {
        val ctx = context ?: return null
        return runCatching {
            ctx.contentResolver.call(PERSONALIZATION_URI, method, arg, extras)
        }.getOrNull()
    }

    private fun refreshPersonalizationSummary() {
        auditExecutor.execute {
            val res = callPersonalizationProvider(METHOD_SUMMARY)
            val vocabCount = res?.getInt(KEY_VOCAB_COUNT, 0) ?: 0
            val routineCount = res?.getInt(KEY_ROUTINE_COUNT, 0) ?: 0
            val enrolled = res?.getBoolean(KEY_VOICEPRINT_ENROLLED, false) ?: false
            activity?.runOnUiThread {
                personalVocabPref?.summary = getString(R.string.stadeum_voice_personal_vocab_summary, vocabCount)
                personalRoutinesPref?.summary = getString(R.string.stadeum_voice_personal_routines_summary, routineCount)
                voiceprintEnrollPref?.setSummary(
                    if (enrolled) {
                        R.string.stadeum_voice_voiceprint_enrolled_summary
                    } else {
                        R.string.stadeum_voice_voiceprint_not_enrolled_summary
                    },
                )
                voiceprintResetPref?.isEnabled = enrolled
            }
        }
    }

    private fun showAddVocabularyDialog() {
        val ctx = context ?: return
        val input = EditText(ctx).apply {
            setHint(R.string.stadeum_voice_personal_vocab_dialog_hint)
        }
        AlertDialog.Builder(ctx)
            .setTitle(R.string.stadeum_voice_personal_vocab_title)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val raw = input.text?.toString().orEmpty().trim()
                if (raw.isEmpty()) return@setPositiveButton
                val parts = raw.split('=', limit = 2)
                val phrase = parts[0].trim()
                val alias = parts.getOrNull(1)?.trim().orEmpty()
                if (phrase.isEmpty()) return@setPositiveButton
                auditExecutor.execute {
                    val extras = Bundle().apply {
                        putString(KEY_PHRASE, phrase)
                        putString(KEY_ALIAS, alias)
                    }
                    callPersonalizationProvider(METHOD_ADD_VOCAB, extras = extras)
                    activity?.runOnUiThread {
                        context?.let {
                            Toast.makeText(it, R.string.stadeum_voice_personal_vocab_saved, Toast.LENGTH_SHORT).show()
                        }
                        refreshPersonalizationSummary()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showAddRoutineDialog() {
        val ctx = context ?: return
        val input = EditText(ctx).apply {
            setHint(R.string.stadeum_voice_personal_routines_dialog_hint)
        }
        AlertDialog.Builder(ctx)
            .setTitle(R.string.stadeum_voice_personal_routines_title)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val raw = input.text?.toString().orEmpty().trim()
                val colon = raw.indexOf(':')
                if (colon <= 0 || colon >= raw.lastIndex) return@setPositiveButton
                val trigger = raw.substring(0, colon).trim()
                val commands = ArrayList(
                    raw.substring(colon + 1).split(';').map { it.trim() }.filter { it.isNotEmpty() },
                )
                if (trigger.isEmpty() || commands.isEmpty()) return@setPositiveButton
                auditExecutor.execute {
                    val extras = Bundle().apply {
                        putString(KEY_TRIGGER, trigger)
                        putStringArrayList(KEY_COMMANDS, commands)
                    }
                    callPersonalizationProvider(METHOD_ADD_ROUTINE, extras = extras)
                    activity?.runOnUiThread {
                        context?.let {
                            Toast.makeText(it, R.string.stadeum_voice_personal_routines_saved, Toast.LENGTH_SHORT).show()
                        }
                        refreshPersonalizationSummary()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun updatePolicySummary(policy: String) {
        val summaryRes = when (policy) {
            POLICY_STRICT -> R.string.stadeum_voice_policy_strict_summary
            POLICY_PARANOID -> R.string.stadeum_voice_policy_paranoid_summary
            else -> R.string.stadeum_voice_policy_standard_summary
        }
        policyPref?.setSummary(summaryRes)
    }

    private fun refreshAuditIntegrity() {
        val ctx = context ?: return
        auditExecutor.execute {
            val status = StadeumVoiceAuditReader.verify(ctx)
            activity?.runOnUiThread {
                val pref = auditIntegrityPref ?: return@runOnUiThread
                pref.summary = when (status) {
                    is StadeumVoiceAuditReader.IntegrityStatus.Valid -> {
                        if (status.entryCount == 0) {
                            getString(R.string.stadeum_voice_audit_integrity_empty)
                        } else {
                            getString(
                                R.string.stadeum_voice_audit_integrity_valid,
                                status.entryCount,
                                status.headHash.take(12),
                            )
                        }
                    }
                    is StadeumVoiceAuditReader.IntegrityStatus.Tampered -> {
                        getString(
                            R.string.stadeum_voice_audit_integrity_tampered,
                            status.sequence,
                            status.reason,
                        )
                    }
                    StadeumVoiceAuditReader.IntegrityStatus.Unavailable -> {
                        getString(R.string.stadeum_voice_audit_integrity_unavailable)
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "StadeumVoiceSettings"
        private const val KEY_ENABLED = "stadeum_voice_enabled"
        private const val KEY_HOME_PILL = "stadeum_voice_home_pill"
        private const val KEY_SPOKEN_REPLIES = "stadeum_voice_spoken_replies"
        private const val KEY_CONFIRMATION_POLICY = "stadeum_voice_confirmation_policy"
        private const val KEY_STATUS = "stadeum_voice_model_status"
        private const val KEY_DOWNLOAD = "stadeum_voice_model_download"
        private const val KEY_REMOVE = "stadeum_voice_model_remove"
        private const val KEY_SLM_STATUS = "stadeum_voice_slm_status"
        private const val KEY_SLM_DOWNLOAD = "stadeum_voice_slm_download"
        private const val KEY_SLM_REMOVE = "stadeum_voice_slm_remove"
        private const val KEY_TTS_STATUS = "stadeum_voice_tts_status"
        private const val KEY_TTS_DOWNLOAD = "stadeum_voice_tts_download"
        private const val KEY_TTS_REMOVE = "stadeum_voice_tts_remove"
        private const val KEY_WAKE_WORD_MODE = "stadeum_voice_wake_word_mode"
        private const val KEY_KWS_STATUS = "stadeum_voice_kws_status"
        private const val KEY_KWS_DOWNLOAD = "stadeum_voice_kws_download"
        private const val KEY_KWS_REMOVE = "stadeum_voice_kws_remove"
        private const val KEY_LOCK_SCREEN_ENABLED = "stadeum_voice_lock_screen_enabled"
        private const val KEY_VOICEPRINT_ENROLL = "stadeum_voice_voiceprint_enroll"
        private const val KEY_VOICEPRINT_RESET = "stadeum_voice_voiceprint_reset"
        private const val KEY_SPEAKER_STATUS = "stadeum_voice_speaker_status"
        private const val KEY_SPEAKER_DOWNLOAD = "stadeum_voice_speaker_download"
        private const val KEY_SPEAKER_REMOVE = "stadeum_voice_speaker_remove"
        private const val KEY_PERSONAL_VOCAB = "stadeum_voice_personal_vocab"
        private const val KEY_PERSONAL_ROUTINES = "stadeum_voice_personal_routines"
        private const val KEY_NIGHTLY_ADAPT = "stadeum_voice_nightly_adapt"
        private const val KEY_AUDIT_INTEGRITY = "stadeum_voice_audit_integrity"
        private const val KEY_AUDIT_OPEN = "stadeum_voice_audit_open"

        const val SECURE_KEY_ENABLED = "stadeum_voice_enabled"
        const val SECURE_KEY_HOME_PILL_VISIBLE = "stadeum_voice_home_pill_visible"
        const val SECURE_KEY_SPOKEN_REPLIES = "stadeum_voice_spoken_replies"
        const val SECURE_KEY_CONFIRMATION_POLICY = "stadeum_voice_confirmation_policy"
        const val SECURE_KEY_WAKE_WORD_MODE = "stadeum_voice_wake_word_mode"
        const val SECURE_KEY_LOCK_SCREEN_ENABLED = "stadeum_voice_lock_screen_enabled"

        private const val POLICY_STANDARD = "STANDARD"
        private const val POLICY_STRICT = "STRICT"
        private const val POLICY_PARANOID = "PARANOID"

        private const val WAKE_WORD_OFF = "OFF"
        private const val WAKE_WORD_SCREEN_ON = "SCREEN_ON"
        private const val WAKE_WORD_CHARGING = "CHARGING"
        private const val WAKE_WORD_BOTH = "SCREEN_ON_OR_CHARGING"

        private const val ACTION_ENROLL_VOICEPRINT = "com.stadeum.voice.action.ENROLL_VOICEPRINT"
        private val PERSONALIZATION_URI: Uri = Uri.parse("content://com.stadeum.voice.personalization")
        private const val METHOD_SUMMARY = "summary"
        private const val METHOD_ADD_VOCAB = "add_vocab"
        private const val METHOD_ADD_ROUTINE = "add_routine"
        private const val METHOD_RUN_ADAPTATION = "run_adaptation"
        private const val METHOD_RESET_VOICEPRINT = "reset_voiceprint"
        private const val KEY_VOCAB_COUNT = "vocab_count"
        private const val KEY_ROUTINE_COUNT = "routine_count"
        private const val KEY_VOICEPRINT_ENROLLED = "voiceprint_enrolled"
        private const val KEY_PHRASE = "phrase"
        private const val KEY_ALIAS = "alias"
        private const val KEY_TRIGGER = "trigger"
        private const val KEY_COMMANDS = "commands"
        private const val KEY_COMPILED_ENTRIES = "compiled_entries"

        private const val ACTION_SYNC_HOME_PILL = "com.stadeum.launcher.action.SYNC_VOICE_PILL"
        private const val EXTRA_SHOW_QSB_ON_HOMESCREEN = "pref_show_qsb_on_homescreen"
    }
}
