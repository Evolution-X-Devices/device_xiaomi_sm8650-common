/*
 * Copyright (C) 2024 Paranoid Android
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package com.xiaomi.settings.power;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.graphics.drawable.Icon;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.util.Log;

import androidx.preference.PreferenceManager;

import com.xiaomi.settings.R;
import com.xiaomi.settings.utils.FileUtils;

/**
 * Quick Settings tile and state coordinator for Xiaomi thermal_message/sconfig
 * scenarios backed by stock odm/etc/thermal-*.conf and thermal-map*.conf.
 */
public class PowerProfileTileService extends TileService {
    private static final String TAG = "PowerProfileTileService";
    private static final String POWER_PROFILE_PATH = "/sys/class/thermal/thermal_message/sconfig";
    private static final String POWER_ENABLED_KEY = "power_enabled";
    private static final String POWER_PROFILE_PREF_KEY = "saved_power_profile";
    private static final String PREV_POWER_PROFILE_PREF_KEY = "prev_power_profile";
    private static final int NOTIFICATION_ID_POWER_MODE = 1001;

    private enum PowerProfile {
        DEFAULT(0, R.string.powerprofile_default, R.drawable.ic_power_default),
        BATTERY(1, R.string.powerprofile_battery, R.drawable.ic_power_battery_saver),
        GAME(19, R.string.powerprofile_game, R.drawable.ic_power_boost),
        BOOST(18, R.string.powerprofile_boost, R.drawable.ic_power_ultimate),
        ULTIMATE(6, R.string.powerprofile_ultimate, R.drawable.ic_power_ultimate),
        UNKNOWN(-1, R.string.powerprofile_unknown, R.drawable.ic_power_default);

        private final int value;
        private final int nameResId;
        private final int iconResId;

        PowerProfile(int value, int nameResId, int iconResId) {
            this.value = value;
            this.nameResId = nameResId;
            this.iconResId = iconResId;
        }

        public int getValue() {
            return value;
        }

        public int getNameResId() {
            return nameResId;
        }

        public int getIconResId() {
            return iconResId;
        }

        public static PowerProfile fromValue(int value) {
            for (PowerProfile profile : values()) {
                if (profile.value == value) {
                    return profile;
                }
            }
            return UNKNOWN;
        }

        /**
         * Cycles the safe stock profiles on QS tap: 0 -> 1 -> 19 -> 18 -> 0.
         * ULTIMATE (6) stays user-selectable from Settings and returns to DEFAULT on tap.
         */
        public PowerProfile getNext() {
            switch (this) {
                case DEFAULT:
                    return BATTERY;
                case BATTERY:
                    return GAME;
                case GAME:
                    return BOOST;
                case BOOST:
                case ULTIMATE:
                case UNKNOWN:
                default:
                    return DEFAULT;
            }
        }
    }

    private SharedPreferences mSharedPrefs;
    private ContentObserver mBatterySaverObserver;

    @Override
    public void onCreate() {
        super.onCreate();
        mSharedPrefs = PreferenceManager.getDefaultSharedPreferences(this);
        ensureNotificationChannel(this, getSystemService(NotificationManager.class));
        registerBatterySaverObserver();
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        if (!isPowerEnabled()) {
            updateTileState(PowerProfile.UNKNOWN, false);
            return;
        }

        if (isFirstBoot()) {
            Log.i(TAG, "First boot detected, initializing DEFAULT profile");
            applyProfile(PowerProfile.DEFAULT);
            return;
        }

        PowerProfile current = getCurrentProfile();
        if (current == PowerProfile.UNKNOWN) {
            Log.w(TAG, "Unknown thermal profile detected, falling back to DEFAULT");
            applyProfile(PowerProfile.DEFAULT);
        } else {
            // Preserve live sconfig set externally; only refresh tile UI.
            updateTileState(current, true);
        }
    }

    @Override
    public void onClick() {
        super.onClick();
        if (!isPowerEnabled()) {
            Log.w(TAG, "Power profiles are disabled");
            return;
        }

        PowerProfile current = getCurrentProfile();
        PowerProfile next = current.getNext();
        applyProfile(next);
        Log.d(TAG, "Profile changed: " + current + " -> " + next);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (mBatterySaverObserver != null) {
            getContentResolver().unregisterContentObserver(mBatterySaverObserver);
            mBatterySaverObserver = null;
        }
        mSharedPrefs = null;
    }

    /**
     * Reads the live sconfig profile value if known, or -1 if missing/unknown.
     */
    public static int readCurrentProfileValue() {
        return getCurrentProfile().getValue();
    }

    /**
     * Applies a profile directly from callers outside the bound TileService
     * (e.g. PowerProfileSettingsFragment), then requests a best-effort QS refresh.
     */
    public static void applyProfileExternally(Context context, int profileValue) {
        PowerProfile profile = PowerProfile.fromValue(profileValue);
        if (profile == PowerProfile.UNKNOWN) {
            Log.w(TAG, "Ignoring unknown external profile value: " + profileValue);
            return;
        }

        if (!applyProfileState(context, profile)) {
            return;
        }

        TileService.requestListeningState(
                context, new ComponentName(context, PowerProfileTileService.class));
    }

    private void applyProfile(PowerProfile profile) {
        if (!applyProfileState(this, profile)) {
            return;
        }
        updateTileState(profile, true);
    }

    private static boolean applyProfileState(Context context, PowerProfile profile) {
        PowerProfile previous = (profile == PowerProfile.BATTERY) ? getCurrentProfile() : null;

        if (!FileUtils.writeLine(POWER_PROFILE_PATH, String.valueOf(profile.getValue()))) {
            Log.e(TAG, "Failed to write power profile: " + profile);
            return false;
        }

        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        SharedPreferences.Editor editor = prefs.edit()
                .putInt(POWER_PROFILE_PREF_KEY, profile.getValue());
        if (previous != null && previous != PowerProfile.BATTERY && previous != PowerProfile.UNKNOWN) {
            editor.putInt(PREV_POWER_PROFILE_PREF_KEY, previous.getValue());
        }
        editor.apply();

        boolean charging = isCharging(context);
        PowerManager pm = context.getSystemService(PowerManager.class);
        boolean saverCurrentlyOn = pm != null && pm.isPowerSaveMode();

        switch (profile) {
            case BATTERY:
                setBatterySaver(context, saverCurrentlyOn, !charging);
                cancelPowerModeNotification(context);
                break;
            case BOOST:
            case ULTIMATE:
                setBatterySaver(context, saverCurrentlyOn, false);
                showPowerModeNotification(context, profile);
                break;
            case DEFAULT:
            case GAME:
            default:
                setBatterySaver(context, saverCurrentlyOn, false);
                cancelPowerModeNotification(context);
                break;
        }

        Log.d(TAG, "Applied power profile: " + context.getString(profile.getNameResId()));
        return true;
    }

    private static PowerProfile getCurrentProfile() {
        String value = FileUtils.readOneLine(POWER_PROFILE_PATH);
        if (value == null) {
            Log.e(TAG, "Failed to read power profile");
            return PowerProfile.UNKNOWN;
        }

        try {
            return PowerProfile.fromValue(Integer.parseInt(value.trim()));
        } catch (NumberFormatException e) {
            Log.e(TAG, "Invalid power profile value: " + value, e);
            return PowerProfile.UNKNOWN;
        }
    }

    private boolean isPowerEnabled() {
        return mSharedPrefs == null || mSharedPrefs.getBoolean(POWER_ENABLED_KEY, true);
    }

    private boolean isFirstBoot() {
        return mSharedPrefs != null && !mSharedPrefs.contains(POWER_PROFILE_PREF_KEY);
    }

    private static boolean isCharging(Context context) {
        Intent batteryStatus = context.registerReceiver(
                null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (batteryStatus == null) {
            return false;
        }
        int status = batteryStatus.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        return status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;
    }

    private static void setBatterySaver(Context context, boolean currentlyOn, boolean wantOn) {
        if (currentlyOn == wantOn) {
            return;
        }
        try {
            Settings.Global.putInt(context.getContentResolver(),
                    Settings.Global.LOW_POWER_MODE, wantOn ? 1 : 0);
        } catch (Exception e) {
            Log.e(TAG, "Failed to toggle battery saver", e);
        }
    }

    private void updateTileState(PowerProfile profile, boolean enabled) {
        Tile tile = getQsTile();
        if (tile == null) {
            return;
        }

        tile.setLabel(getString(R.string.powerprofile_title));
        tile.setIcon(Icon.createWithResource(this, profile.getIconResId()));

        if (enabled && profile != PowerProfile.UNKNOWN) {
            tile.setState(Tile.STATE_ACTIVE);
            tile.setSubtitle(getString(profile.getNameResId()));
        } else {
            tile.setState(Tile.STATE_UNAVAILABLE);
            tile.setSubtitle(getString(R.string.power_tile_disabled_subtitle));
        }

        tile.updateTile();
    }

    private static void ensureNotificationChannel(Context context, NotificationManager nm) {
        if (nm == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                TAG,
                context.getString(R.string.power_mode_channel_title),
                NotificationManager.IMPORTANCE_LOW);
        channel.setBlockable(true);
        nm.createNotificationChannel(channel);
    }

    private static void showPowerModeNotification(Context context, PowerProfile profile) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) {
            return;
        }
        ensureNotificationChannel(context, nm);

        Intent intent = new Intent(context, PowerProfileActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        int contentTextResId = profile == PowerProfile.ULTIMATE
                ? R.string.ultimate_mode_notification
                : R.string.boost_mode_notification;

        Notification notification = new Notification.Builder(context, TAG)
                .setContentTitle(context.getString(profile.getNameResId()))
                .setContentText(context.getString(contentTextResId))
                .setSmallIcon(profile.getIconResId())
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .build();

        nm.notify(NOTIFICATION_ID_POWER_MODE, notification);
    }

    private static void cancelPowerModeNotification(Context context) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.cancel(NOTIFICATION_ID_POWER_MODE);
        }
    }

    private void registerBatterySaverObserver() {
        mBatterySaverObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
            @Override
            public void onChange(boolean selfChange) {
                boolean isBatterySaverOn = Settings.Global.getInt(
                        getContentResolver(), Settings.Global.LOW_POWER_MODE, 0) == 1;

                PowerProfile current = getCurrentProfile();
                if (isBatterySaverOn && !isCharging(PowerProfileTileService.this)
                        && current != PowerProfile.GAME
                        && current != PowerProfile.BOOST
                        && current != PowerProfile.ULTIMATE) {
                    if (current != PowerProfile.BATTERY) {
                        Log.d(TAG, "Battery saver enabled, switching to battery profile");
                        applyProfile(PowerProfile.BATTERY);
                    }
                } else if (!isBatterySaverOn && current == PowerProfile.BATTERY) {
                    PowerProfile prevProfile = getPreviousProfile();
                    if (prevProfile != PowerProfile.BATTERY && prevProfile != PowerProfile.UNKNOWN) {
                        Log.d(TAG, "Battery saver disabled, restoring profile: " + prevProfile);
                        applyProfile(prevProfile);
                    } else {
                        Log.d(TAG, "Battery saver disabled, switching to DEFAULT");
                        applyProfile(PowerProfile.DEFAULT);
                    }
                }
            }
        };

        getContentResolver().registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.LOW_POWER_MODE),
                false, mBatterySaverObserver);
    }

    private PowerProfile getPreviousProfile() {
        if (mSharedPrefs == null) {
            return PowerProfile.DEFAULT;
        }
        int prevValue = mSharedPrefs.getInt(
                PREV_POWER_PROFILE_PREF_KEY, PowerProfile.DEFAULT.getValue());
        return PowerProfile.fromValue(prevValue);
    }
}
