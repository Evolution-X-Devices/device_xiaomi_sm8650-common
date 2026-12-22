/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.screenantiburn;

import android.app.ActivityManager.RunningTaskInfo;
import android.app.ActivityTaskManager;
import android.app.Application;
import android.app.TaskStackListener;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.hardware.HardwareBuffer;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import android.view.WindowManager;
import android.view.WindowManagerGlobal;
import android.window.ScreenCaptureInternal;
import android.window.ScreenCaptureInternal.ScreenshotHardwareBuffer;

/**
 * Dims bars that apps leave at the top and bottom of the screen, like the YouTube tab bar, to
 * avoid OLED burn-in. Frames are only compared in memory, at a fraction of their size.
 */
public class ScreenAntiBurn extends Application {
    private static final String TAG = "ScreenAntiBurn";
    private static final String SETTING_ENABLED = "screen_anti_burn_enabled";
    private static final int CAPTURE_WIDTH = 180;
    private static final long INTERVAL_MS = 10_000;
    // Notice sooner that a dimmed bar is gone
    private static final long INTERVAL_DIMMED_MS = 3_000;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mCapture = this::capture;
    private final BarDetector mDetector = new BarDetector();
    private WindowManager mWindowManager;
    private Display mDisplay;
    private DimView mView;
    private boolean mRunning;
    private int mRotation;
    // Bumped on every reset, to drop frames requested before it
    private int mGeneration;

    private final DisplayManager.DisplayListener mDisplayListener =
            new DisplayManager.DisplayListener() {
        @Override
        public void onDisplayAdded(int displayId) {}

        @Override
        public void onDisplayRemoved(int displayId) {}

        @Override
        public void onDisplayChanged(int displayId) {
            if (displayId == Display.DEFAULT_DISPLAY) {
                update();
            }
        }
    };

    private final TaskStackListener mTaskListener = new TaskStackListener() {
        @Override
        public void onTaskMovedToFront(RunningTaskInfo taskInfo) {
            mHandler.post(() -> {
                if (mRunning) {
                    restart();
                }
            });
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        DisplayManager displayManager = getSystemService(DisplayManager.class);
        mDisplay = displayManager.getDisplay(Display.DEFAULT_DISPLAY);
        mWindowManager = getSystemService(WindowManager.class);
        displayManager.registerDisplayListener(mDisplayListener, mHandler);
        ActivityTaskManager.getInstance().registerTaskStackListener(mTaskListener);
        getContentResolver().registerContentObserver(Settings.Secure.getUriFor(SETTING_ENABLED),
                false, new ContentObserver(mHandler) {
            @Override
            public void onChange(boolean selfChange) {
                update();
            }
        });
        update();
    }

    private void update() {
        int rotation = mDisplay.getRotation();
        boolean portrait = rotation % 2 == 0;
        boolean run = portrait && mDisplay.getState() == Display.STATE_ON
                && Settings.Secure.getInt(getContentResolver(), SETTING_ENABLED, 1) != 0;
        if (run == mRunning && rotation == mRotation) {
            return;
        }
        mRunning = run;
        mRotation = rotation;
        restart();
    }

    private void restart() {
        mGeneration++;
        mDetector.reset();
        show(null);
        mHandler.removeCallbacks(mCapture);
        if (mRunning) {
            mHandler.postDelayed(mCapture, INTERVAL_MS);
        }
    }

    private void capture() {
        mHandler.postDelayed(mCapture, mView != null ? INTERVAL_DIMMED_MS : INTERVAL_MS);
        int generation = mGeneration;
        Point size = new Point();
        mDisplay.getRealSize(size);
        try {
            WindowManagerGlobal.getWindowManagerService().captureDisplay(Display.DEFAULT_DISPLAY,
                    new ScreenCaptureInternal.CaptureArgs.Builder<>()
                            .setFrameScale((float) CAPTURE_WIDTH / size.x)
                            .build(),
                    new ScreenCaptureInternal.ScreenCaptureListener((buffer, status) ->
                            mHandler.post(() -> onCaptured(buffer, status, generation))));
        } catch (Exception e) {
            Log.e(TAG, "Failed to capture the screen", e);
        }
    }

    private void onCaptured(ScreenshotHardwareBuffer screenshot, int status, int generation) {
        if (screenshot == null || screenshot.getHardwareBuffer() == null) {
            Log.w(TAG, "Failed to capture the screen: " + status);
            return;
        }
        try (HardwareBuffer buffer = screenshot.getHardwareBuffer()) {
            if (generation != mGeneration) {
                return;
            }
            Bitmap hardware = Bitmap.wrapHardwareBuffer(buffer, screenshot.getColorSpace());
            Bitmap bitmap = hardware.copy(Bitmap.Config.ARGB_8888, false);
            hardware.recycle();
            int width = bitmap.getWidth();
            int height = bitmap.getHeight();
            int[] pixels = new int[width * height];
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
            bitmap.recycle();
            mDetector.onFrame(pixels, width, height, SystemClock.elapsedRealtime());
        }
        show(mDetector.getAlpha());
    }

    private void show(int[] alpha) {
        if (alpha == null) {
            if (mView != null) {
                mWindowManager.removeViewImmediate(mView);
                mView = null;
            }
            return;
        }
        if (mView == null) {
            mView = new DimView(this);
            mWindowManager.addView(mView, createLayoutParams());
        }
        mView.setRows(alpha);
    }

    private static WindowManager.LayoutParams createLayoutParams() {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.TYPE_NAVIGATION_BAR_PANEL,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        // Like the rounded corners, keep it out of screenshots, and so out of our own captures
        lp.privateFlags |= WindowManager.LayoutParams.PRIVATE_FLAG_IS_ROUNDED_CORNERS_OVERLAY
                | WindowManager.LayoutParams.PRIVATE_FLAG_TRUSTED_OVERLAY
                | WindowManager.LayoutParams.PRIVATE_FLAG_NO_MOVE_ANIMATION
                | WindowManager.LayoutParams.PRIVATE_FLAG_COLOR_SPACE_AGNOSTIC
                | WindowManager.LayoutParams.SYSTEM_FLAG_SHOW_FOR_ALL_USERS;
        lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        lp.setFitInsetsTypes(0);
        lp.setTitle(TAG);
        return lp;
    }
}
