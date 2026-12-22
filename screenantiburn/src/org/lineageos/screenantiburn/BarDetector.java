/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.screenantiburn;

/**
 * Finds bright bars at the top and bottom of the screen that stay put while the content between
 * them moves, and works out how much to dim each of their rows.
 */
class BarDetector {
    /** Height of a row, in pixels of the downscaled frame. */
    static final int ROW_PX = 2;
    // Stock dims title bars to 75% and most bottom bars to 50%
    static final int MAX_ALPHA_TOP = 64;
    static final int MAX_ALPHA_BOTTOM = 128;

    private static final float TOP_BAND = 0.10f;
    private static final float BOTTOM_BAND = 0.14f;
    private static final int LUMA_TOLERANCE = 24;
    private static final int MIN_BRIGHT_LUMA = 80;
    // A row may change this much (e.g. a notification badge) and still count as static
    private static final float ROW_CHANGE = 0.10f;
    // The content has to change this much for time to count, so still pages are never dimmed
    private static final float CONTENT_CHANGE = 0.04f;
    private static final long DIM_START_MS = 20_000;
    private static final long DIM_FULL_MS = 60_000;
    private static final long MAX_STEP_MS = 15_000;

    private int mWidth, mHeight;
    // Luma of the previous frame, and of each row when it last changed
    private int[] mPrevious, mReference;
    private long[] mStaticMs;
    private int[] mAlpha;
    private long mLastTime;

    void reset() {
        mPrevious = null;
        mAlpha = null;
    }

    /** Dim alpha (0-255) of each row, or null if there is nothing to dim. */
    int[] getAlpha() {
        if (mAlpha != null) {
            for (int alpha : mAlpha) {
                if (alpha > 0) {
                    return mAlpha.clone();
                }
            }
        }
        return null;
    }

    void onFrame(int[] argb, int width, int height, long now) {
        int[] luma = new int[argb.length];
        for (int i = 0; i < argb.length; i++) {
            int c = argb[i];
            luma[i] = (54 * ((c >> 16) & 0xff) + 183 * ((c >> 8) & 0xff) + 19 * (c & 0xff)) >> 8;
        }
        int rows = height / ROW_PX;
        if (mPrevious == null || width != mWidth || height != mHeight) {
            mWidth = width;
            mHeight = height;
            mPrevious = luma;
            mReference = luma.clone();
            mStaticMs = new long[rows];
            mAlpha = new int[rows];
            mLastTime = now;
            return;
        }

        int topEnd = Math.round(rows * TOP_BAND);
        int bottomStart = rows - Math.round(rows * BOTTOM_BAND);
        int contentStart = topEnd * ROW_PX * width;
        int contentEnd = bottomStart * ROW_PX * width;
        int changed = countChanged(luma, mPrevious, contentStart, contentEnd);
        boolean moving = changed >= (contentEnd - contentStart) * CONTENT_CHANGE;
        long step = moving ? Math.min(now - mLastTime, MAX_STEP_MS) : 0;

        int rowSize = ROW_PX * width;
        for (int row = 0; row < rows; row++) {
            if (row == topEnd) {
                row = bottomStart;
            }
            int start = row * rowSize;
            if (countChanged(luma, mReference, start, start + rowSize) > rowSize * ROW_CHANGE) {
                System.arraycopy(luma, start, mReference, start, rowSize);
                mStaticMs[row] = 0;
            } else {
                mStaticMs[row] += step;
            }
            int maxAlpha = row < topEnd ? MAX_ALPHA_TOP : MAX_ALPHA_BOTTOM;
            mAlpha[row] = isBright(luma, start, start + rowSize)
                    ? alphaFor(mStaticMs[row], maxAlpha) : 0;
        }
        mPrevious = luma;
        mLastTime = now;
    }

    private static int countChanged(int[] a, int[] b, int start, int end) {
        int count = 0;
        for (int i = start; i < end; i++) {
            if (Math.abs(a[i] - b[i]) > LUMA_TOLERANCE) {
                count++;
            }
        }
        return count;
    }

    private static boolean isBright(int[] luma, int start, int end) {
        for (int i = start; i < end; i++) {
            if (luma[i] >= MIN_BRIGHT_LUMA) {
                return true;
            }
        }
        return false;
    }

    private static int alphaFor(long staticMs, int maxAlpha) {
        long progress = Math.min(staticMs, DIM_FULL_MS) - DIM_START_MS;
        return progress <= 0 ? 0 : (int) (maxAlpha * progress / (DIM_FULL_MS - DIM_START_MS));
    }
}
