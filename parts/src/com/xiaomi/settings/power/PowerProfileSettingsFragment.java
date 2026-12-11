/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.power;

import android.os.Bundle;

import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceManager;

import com.android.settingslib.widget.SettingsBasePreferenceFragment;

import com.xiaomi.settings.R;

/**
 * Lets the user pick a stock thermal scenario directly via sconfig and applies
 * it immediately via PowerProfileTileService.applyProfileExternally().
 */
public class PowerProfileSettingsFragment extends SettingsBasePreferenceFragment
        implements Preference.OnPreferenceChangeListener {

    private static final String POWER_PROFILE_PREF_KEY = "saved_power_profile";
    private static final String POWER_PROFILE_PREF = "power_profile_pref";

    private ListPreference mProfilePref;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        addPreferencesFromResource(R.xml.power_profile_settings);

        mProfilePref = findPreference(POWER_PROFILE_PREF);
        if (mProfilePref != null) {
            mProfilePref.setOnPreferenceChangeListener(this);
            syncFromCurrentState();
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        syncFromCurrentState();
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        if (!POWER_PROFILE_PREF.equals(preference.getKey()) || !(newValue instanceof String)) {
            return false;
        }

        String value = (String) newValue;
        updateSummary(value);
        PowerProfileTileService.applyProfileExternally(requireContext(), Integer.parseInt(value));
        return true;
    }

    private void syncFromCurrentState() {
        if (mProfilePref == null || getContext() == null) {
            return;
        }

        int value = PowerProfileTileService.readCurrentProfileValue();
        if (value < 0) {
            value = PreferenceManager.getDefaultSharedPreferences(requireContext())
                    .getInt(POWER_PROFILE_PREF_KEY, 0);
        }

        String strValue = String.valueOf(value);
        if (mProfilePref.findIndexOfValue(strValue) >= 0) {
            mProfilePref.setValue(strValue);
        }
        updateSummary(strValue);
    }

    private void updateSummary(String value) {
        int index = mProfilePref.findIndexOfValue(value);
        if (index >= 0) {
            mProfilePref.setSummary(mProfilePref.getEntries()[index]);
        } else {
            mProfilePref.setSummary(R.string.powerprofile_unknown);
        }
    }
}
