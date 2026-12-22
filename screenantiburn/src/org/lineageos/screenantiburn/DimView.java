/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.screenantiburn;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Draws a black strip of the given alpha over each row of the screen. */
class DimView extends View {
    private final Paint mPaint = new Paint();
    private int[] mAlpha = {};

    DimView(Context context) {
        super(context);
    }

    void setRows(int[] alpha) {
        mAlpha = alpha;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        for (int row = 0; row < mAlpha.length; row++) {
            if (mAlpha[row] > 0) {
                mPaint.setColor(mAlpha[row] << 24);
                canvas.drawRect(0, row * getHeight() / mAlpha.length,
                        getWidth(), (row + 1) * getHeight() / mAlpha.length, mPaint);
            }
        }
    }
}
