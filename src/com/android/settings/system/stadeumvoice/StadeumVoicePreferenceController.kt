package com.android.settings.system.stadeumvoice

import android.content.Context
import android.provider.Settings
import com.android.settings.R
import com.android.settings.core.BasePreferenceController

/**
 * PreferenceController for the "Stadeum Voice" entry under Settings -> System.
 */
class StadeumVoicePreferenceController(context: Context, key: String) :
    BasePreferenceController(context, key) {

    override fun getAvailabilityStatus(): Int = AVAILABLE

    override fun getSummary(): CharSequence {
        val enabled = Settings.Secure.getInt(
            mContext.contentResolver,
            StadeumVoiceSettingsFragment.SECURE_KEY_ENABLED,
            1,
        ) != 0
        if (!enabled) {
            return mContext.getText(R.string.stadeum_voice_settings_summary_disabled)
        }
        return if (StadeumVoiceModelManifest.isInstalled()) {
            mContext.getText(R.string.stadeum_voice_settings_summary_installed)
        } else {
            mContext.getText(R.string.stadeum_voice_settings_summary_not_installed)
        }
    }
}
