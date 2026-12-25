/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.display;

import android.graphics.Point;
import android.os.Bundle;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.Log;
import android.view.Display;
import android.view.IWindowManager;
import android.view.WindowManagerGlobal;

import androidx.preference.ListPreference;
import androidx.preference.Preference;

import com.android.settingslib.widget.SettingsBasePreferenceFragment;

import com.xiaomi.settings.R;

/**
 * Switches the rendering resolution between the native one and FHD+. The panel always runs at its
 * native resolution. The window manager stores the choice, so there is nothing to restore on boot.
 */
public class ResolutionSettingsFragment extends SettingsBasePreferenceFragment
        implements Preference.OnPreferenceChangeListener {
    private static final String TAG = "ResolutionSettings";

    private static final String RESOLUTION_PREF = "resolution_pref";
    private static final String VALUE_NATIVE = "native";
    private static final String VALUE_FHD = "fhd";
    private static final int FHD_WIDTH = 1080;

    private final IWindowManager mWindowManager = WindowManagerGlobal.getWindowManagerService();
    private ListPreference mResolutionPref;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        addPreferencesFromResource(R.xml.resolution_settings);

        mResolutionPref = findPreference(RESOLUTION_PREF);
        mResolutionPref.setOnPreferenceChangeListener(this);
    }

    @Override
    public void onResume() {
        super.onResume();
        try {
            Point size = new Point();
            mWindowManager.getBaseDisplaySize(Display.DEFAULT_DISPLAY, size);
            mResolutionPref.setValue(size.x == FHD_WIDTH ? VALUE_FHD : VALUE_NATIVE);
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to get the resolution", e);
        }
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        if (newValue.equals(mResolutionPref.getValue())) {
            return false;
        }
        try {
            setResolution(VALUE_FHD.equals(newValue));
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to set the resolution", e);
            return false;
        }
        return true;
    }

    private void setResolution(boolean fhd) throws RemoteException {
        Point nativeSize = new Point();
        Point oldSize = new Point();
        mWindowManager.getInitialDisplaySize(Display.DEFAULT_DISPLAY, nativeSize);
        mWindowManager.getBaseDisplaySize(Display.DEFAULT_DISPLAY, oldSize);
        int oldDensity = mWindowManager.getBaseDisplayDensity(Display.DEFAULT_DISPLAY);

        int width = fhd ? FHD_WIDTH : nativeSize.x;
        if (fhd) {
            mWindowManager.setForcedDisplaySize(Display.DEFAULT_DISPLAY, width,
                    nativeSize.y * width / nativeSize.x);
        } else {
            mWindowManager.clearForcedDisplaySize(Display.DEFAULT_DISPLAY);
        }
        // Scale the density along, so that everything keeps its size on screen, including the
        // display size picked by the user
        mWindowManager.setForcedDisplayDensityForUser(Display.DEFAULT_DISPLAY,
                Math.round((float) oldDensity * width / oldSize.x), UserHandle.USER_CURRENT);
    }
}
