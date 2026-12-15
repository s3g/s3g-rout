package com.s3g.midixy;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Log-frequency response of the stereo output high pass. */
final class RoutHighPassPlot extends View {
    private static final int[] FREQUENCIES = {10, 20, 50, 100, 200, 500, 1000};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path curve = new Path();
    private int cutoff = -1;

    RoutHighPassPlot(Context context) {
        super(context);
        paint.setTypeface(PanelStyle.regular(context));
        paint.setTextSize(dp(11));
    }

    void show(int hz) {
        if (cutoff == hz) return;
        cutoff = hz;
        setContentDescription(hz == 0 ? "High pass off" : "High pass at " + hz + " hertz, 12 decibels per octave");
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.drawColor(PanelStyle.PANEL);
        float left = dp(56), top = dp(18), right = getWidth() - dp(20), bottom = getHeight() - dp(28);
        float width = right - left, height = bottom - top;
        if (width <= 0 || height <= 0) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.RIGHT);
        for (int db = 0; db <= 48; db += 12) {
            float y = top + height * db / 48;
            paint.setColor(PanelStyle.LINE);
            canvas.drawLine(left, y, right, y, paint);
            paint.setColor(PanelStyle.DIM);
            canvas.drawText((db == 0 ? "0" : "−" + db) + " dB", left - dp(6), y + dp(4), paint);
        }
        paint.setTextAlign(Paint.Align.CENTER);
        for (int hz : FREQUENCIES) {
            float x = frequencyX(hz, left, width);
            paint.setColor(PanelStyle.LINE);
            canvas.drawLine(x, top, x, bottom, paint);
            paint.setColor(PanelStyle.DIM);
            canvas.drawText(hz == 1000 ? "1 kHz" : hz + " Hz", x, bottom + dp(17), paint);
        }
        if (cutoff > 0) {
            float x = frequencyX(cutoff, left, width);
            paint.setColor(PanelStyle.DIM);
            canvas.drawLine(x, top, x, bottom, paint);
        }
        curve.rewind();
        for (int i = 0; i <= 96; i++) {
            float pos = i / 96f;
            double frequency = 10 * Math.pow(100, pos);
            double ratio = Math.max(0, cutoff) / frequency;
            double squared = ratio * ratio;
            float attenuation = (float) Math.min(48, 10 * Math.log10(1 + squared * squared));
            float x = left + width * pos, y = top + height * attenuation / 48;
            if (i == 0) curve.moveTo(x, y);
            else curve.lineTo(x, y);
        }
        paint.setColor(cutoff > 0 ? PanelStyle.ACCENT : PanelStyle.DIM);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        canvas.drawPath(curve, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private static float frequencyX(int hz, float left, float width) {
        return left + width * (float) (Math.log10(hz / 10.0) * .5);
    }

    private int dp(int value) { return PanelStyle.dp(getContext(), value); }
}
