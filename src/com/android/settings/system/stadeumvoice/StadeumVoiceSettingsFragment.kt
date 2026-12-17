package com.android.settings.system.stadeumvoice

import android.app.settings.SettingsEnums
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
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
 * confirmation policy strictness, on-demand SHA-256-verified offline ASR/VAD model download,
 * and the local hash-chained action audit-log viewer.
 */
class StadeumVoiceSettingsFragment : DashboardFragment() {

    private val auditExecutor = Executors.newSingleThreadExecutor()

    private lateinit var modelManager: StadeumVoiceModelManager
    private var enabledPref: SwitchPreferenceCompat? = null
    private var homePillPref: SwitchPreferenceCompat? = null
    private var policyPref: ListPreference? = null
    private var statusPref: Preference? = null
    private var downloadPref: Preference? = null
    private var removePref: Preference? = null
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
        policyPref = findPreference(KEY_CONFIRMATION_POLICY)
        statusPref = findPreference(KEY_STATUS)
        downloadPref = findPreference(KEY_DOWNLOAD)
        removePref = findPreference(KEY_REMOVE)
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
                }
            )
            true
        }

        policyPref?.setOnPreferenceChangeListener { _, newValue ->
            val policy = (newValue as? String) ?: POLICY_STANDARD
            Settings.Secure.putString(requireContext().contentResolver, SECURE_KEY_CONFIRMATION_POLICY, policy)
            updatePolicySummary(policy)
            true
        }

        downloadPref?.setOnPreferenceClickListener {
            if (!busy) {
                startModelDownload()
            }
            true
        }
        removePref?.setOnPreferenceClickListener {
            if (!busy) {
                modelManager.deleteInstalledPack()
                Toast.makeText(requireContext(), R.string.stadeum_voice_model_removed, Toast.LENGTH_SHORT).show()
                refreshState()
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

    private fun startModelDownload() {
        busy = true
        downloadPref?.isEnabled = false
        removePref?.isEnabled = false

        modelManager.startDownload(object : StadeumVoiceModelManager.Listener {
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

    private fun refreshState() {
        val cr = requireContext().contentResolver
        val enabled = Settings.Secure.getInt(cr, SECURE_KEY_ENABLED, 1) != 0
        val homePillVisible = Settings.Secure.getInt(cr, SECURE_KEY_HOME_PILL_VISIBLE, 1) != 0
        val policy = Settings.Secure.getString(cr, SECURE_KEY_CONFIRMATION_POLICY) ?: POLICY_STANDARD

        enabledPref?.isChecked = enabled
        homePillPref?.isChecked = homePillVisible
        policyPref?.value = policy
        updatePolicySummary(policy)
        updateDependentState(enabled)

        val installed = StadeumVoiceModelManifest.isInstalled()
        if (!busy) {
            if (installed) {
                val mb = String.format(
                    Locale.US,
                    "%.1f",
                    StadeumVoiceModelManifest.installedSizeBytes() / (1024.0 * 1024.0),
                )
                statusPref?.summary = getString(R.string.stadeum_voice_model_status_installed, mb)
                downloadPref?.setTitle(R.string.stadeum_voice_model_redownload_title)
            } else {
                statusPref?.summary = getString(R.string.stadeum_voice_model_status_not_installed)
                downloadPref?.setTitle(R.string.stadeum_voice_model_download_title)
            }
            downloadPref?.isEnabled = true
            removePref?.isEnabled = installed
        }

        refreshAuditIntegrity()
    }

    private fun updateDependentState(enabled: Boolean) {
        homePillPref?.isEnabled = enabled
        policyPref?.isEnabled = enabled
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
        private const val KEY_CONFIRMATION_POLICY = "stadeum_voice_confirmation_policy"
        private const val KEY_STATUS = "stadeum_voice_model_status"
        private const val KEY_DOWNLOAD = "stadeum_voice_model_download"
        private const val KEY_REMOVE = "stadeum_voice_model_remove"
        private const val KEY_AUDIT_INTEGRITY = "stadeum_voice_audit_integrity"
        private const val KEY_AUDIT_OPEN = "stadeum_voice_audit_open"

        const val SECURE_KEY_ENABLED = "stadeum_voice_enabled"
        const val SECURE_KEY_HOME_PILL_VISIBLE = "stadeum_voice_home_pill_visible"
        const val SECURE_KEY_CONFIRMATION_POLICY = "stadeum_voice_confirmation_policy"

        private const val POLICY_STANDARD = "STANDARD"
        private const val POLICY_STRICT = "STRICT"
        private const val POLICY_PARANOID = "PARANOID"

        private const val ACTION_SYNC_HOME_PILL = "com.stadeum.launcher.action.SYNC_VOICE_PILL"
        private const val EXTRA_SHOW_QSB_ON_HOMESCREEN = "pref_show_qsb_on_homescreen"
    }
}
