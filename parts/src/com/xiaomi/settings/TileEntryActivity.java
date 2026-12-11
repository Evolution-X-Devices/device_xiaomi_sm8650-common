/*
 * Copyright (C) 2021 Chaldeaprjkt
 * Copyright (C) 2025-2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

import androidx.annotation.Nullable;

import com.xiaomi.settings.power.PowerProfileActivity;
import com.xiaomi.settings.power.PowerProfileTileService;

public class TileEntryActivity extends Activity {
    private static final String TAG = "TileEntryActivity";
    private static final String POWER_PROFILE_TILE = PowerProfileTileService.class.getName();

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ComponentName sourceComponent =
                getIntent().getParcelableExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName.class);
        if (sourceComponent == null) {
            Log.e(TAG, "ComponentName is null, finishing activity");
            finish();
            return;
        }

        String sourceClassName = sourceComponent.getClassName();
        if (!POWER_PROFILE_TILE.equals(sourceClassName)) {
            Log.e(TAG, "Unknown tile: " + sourceClassName);
            finish();
            return;
        }

        try {
            Intent dest = new Intent(this, PowerProfileActivity.class);
            dest.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_TASK_ON_HOME);
            startActivity(dest);
        } catch (ActivityNotFoundException e) {
            Log.e(TAG, "No activity found for PowerProfileActivity", e);
        } finally {
            finish();
        }
    }
}
