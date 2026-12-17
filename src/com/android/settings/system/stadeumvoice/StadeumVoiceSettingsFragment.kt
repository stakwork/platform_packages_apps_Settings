package com.android.settings.system.stadeumvoice

import android.app.settings.SettingsEnums
import android.os.Bundle
import android.widget.Toast
import androidx.preference.Preference
import com.android.settings.R
import com.android.settings.dashboard.DashboardFragment
import java.util.Locale

/**
 * Settings -> System -> Stadeum Voice.
 * Manages on-demand SHA-256-verified offline ASR/VAD model download and removal.
 */
class StadeumVoiceSettingsFragment : DashboardFragment() {

    private lateinit var modelManager: StadeumVoiceModelManager
    private var statusPref: Preference? = null
    private var downloadPref: Preference? = null
    private var removePref: Preference? = null
    private var busy = false

    override fun getLogTag(): String = TAG

    override fun getPreferenceScreenResId(): Int = R.xml.stadeum_voice_settings

    override fun getMetricsCategory(): Int = SettingsEnums.PAGE_VISIBLE

    override fun onCreate(icicle: Bundle?) {
        super.onCreate(icicle)
        modelManager = StadeumVoiceModelManager(requireContext())
        statusPref = findPreference(KEY_STATUS)
        downloadPref = findPreference(KEY_DOWNLOAD)
        removePref = findPreference(KEY_REMOVE)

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
    }

    override fun onResume() {
        super.onResume()
        refreshState()
    }

    override fun onDestroy() {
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
    }

    companion object {
        private const val TAG = "StadeumVoiceSettings"
        private const val KEY_STATUS = "stadeum_voice_model_status"
        private const val KEY_DOWNLOAD = "stadeum_voice_model_download"
        private const val KEY_REMOVE = "stadeum_voice_model_remove"
    }
}
