package com.s3g.midixy;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.SortedMap;

/** Time ruler and recorded curves for the selected Control Clip, adapted from NOUT. */
final class RoutClipTimeline extends LinearLayout {
    private final RoutParameterClips clip;
    private final Ruler ruler;
    private final ArrayList<Track> tracks = new ArrayList<>();
    private final int labelWidth, valueWidth;
    private int tick = -1, length;
    private long time;
    private final String[] times = new String[5];

    RoutClipTimeline(Context context, RoutParameterClips clip, int[] colors) {
        super(context);
        this.clip = clip;
        labelWidth = dp(178);
        valueWidth = dp(88);
        setOrientation(VERTICAL);
        SortedMap<Integer, SortedMap<Integer, Integer>> curves = clip.curveSnapshot();
        if (curves.isEmpty()) {
            ruler = null;
            TextView empty = new TextView(context);
            empty.setText("Recorded control curves appear here.");
            PanelStyle.menuText(empty, true, false);
            empty.setTextColor(PanelStyle.DIM);
            empty.setGravity(Gravity.CENTER_VERTICAL);
            empty.setMinHeight(dp(54));
            empty.setPadding(dp(10), 0, dp(10), 0);
            addView(empty, new LayoutParams(-1, -2));
            return;
        }

        ruler = new Ruler(context);
        addView(ruler, new LayoutParams(-1, dp(30)));
        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(true);
        LinearLayout rows = new LinearLayout(context);
        rows.setOrientation(VERTICAL);
        for (Map.Entry<Integer, SortedMap<Integer, Integer>> lane : curves.entrySet()) {
            int key = lane.getKey();
            Track track = new Track(context, key, lane.getValue(), colors[RoutParameterClips.targetChannel(key)]);
            tracks.add(track);
            rows.addView(track, new LayoutParams(-1, dp(44)));
        }
        scroll.addView(rows, new ScrollView.LayoutParams(-1, -2));
        addView(scroll, new LayoutParams(-1, 0, 1));
    }

    void advance(long now) {
        if (ruler == null) return;
        time = now;
        int nextTick = clip.playing ? clip.phase(now) : -1;
        if (length != clip.length()) {
            length = clip.length();
            for (int i = 0; i < times.length; i++) {
                times[i] = i == 0 ? "0" : String.format(Locale.ROOT, "%.2f", length * i / 4000.0);
            }
            ruler.invalidate();
        }
        if (tick != nextTick) {
            tick = nextTick;
            ruler.invalidate();
            for (Track track : tracks) track.invalidate();
        }
    }

    private int dp(float value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }

    private float graphRight(View view) {
        return Math.max(labelWidth + 1, view.getWidth() - valueWidth);
    }

    private float timingX(View view, int position) {
        return labelWidth + (graphRight(view) - labelWidth) * position / RoutParameterClips.TICKS;
    }

    private Paint newInk() {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(PanelStyle.regular(getContext()));
        paint.setTextSize(dp(12));
        return paint;
    }

    private final class Ruler extends View {
        private final Paint paint = newInk();

        Ruler(Context context) {
            super(context);
            setContentDescription("Clip time in seconds");
        }

        @Override protected void onDraw(Canvas canvas) {
            if (length == 0) return;
            float baseline = getHeight() * .68f;
            paint.setColor(PanelStyle.DIM);
            paint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText("CONTROL", dp(10), baseline, paint);
            paint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText("VALUE", getWidth() - dp(10), baseline, paint);
            paint.setTextAlign(Paint.Align.CENTER);
            for (int i = 0; i < times.length; i++) {
                canvas.drawText(times[i], timingX(this, i * RoutParameterClips.TICKS / 4), baseline, paint);
            }
            if (tick >= 0) {
                float x = timingX(this, tick);
                paint.setColor(PanelStyle.ACCENT);
                canvas.drawRect(x - dp(3), getHeight() - dp(5), x + dp(3), getHeight(), paint);
            }
        }
    }

    private final class Track extends View {
        private final Paint paint = newInk();
        private final Path curve = new Path();
        private final SortedMap<Integer, Integer> points;
        private final int key, color, low, high;
        private final String title, scope;
        private int displayed = Integer.MIN_VALUE;
        private String displayText = "";

        Track(Context context, int key, SortedMap<Integer, Integer> points, int color) {
            super(context);
            this.key = key;
            this.points = points;
            this.color = color;
            title = RoutParameterClips.targetLabel(key);
            scope = RoutParameterClips.targetScope(key);
            int bottom = points.get(points.firstKey()), top = bottom;
            for (int value : points.values()) {
                bottom = Math.min(bottom, value);
                top = Math.max(top, value);
            }
            low = bottom;
            high = top;
            setContentDescription(title + " automation");
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            curve.rewind();
            curve.moveTo(labelWidth, valueY(points.get(points.firstKey())));
            boolean steps = RoutParameterClips.discrete(key);
            int prior = points.get(points.firstKey());
            for (Map.Entry<Integer, Integer> point : points.entrySet()) {
                float x = timingX(this, point.getKey());
                if (steps) curve.lineTo(x, valueY(prior));
                prior = point.getValue();
                curve.lineTo(x, valueY(prior));
            }
            curve.lineTo(graphRight(this), valueY(points.get(points.lastKey())));
        }

        private float valueY(float value) {
            if (low == high) return getHeight() * .5f;
            float padding = dp(8);
            float amount = Math.max(0, Math.min(1, (value - low) / (high - low)));
            return getHeight() - padding - amount * (getHeight() - 2 * padding);
        }

        @Override protected void onDraw(Canvas canvas) {
            float right = graphRight(this), height = getHeight();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(PanelStyle.PANEL);
            canvas.drawRect(0, 0, getWidth(), height - dp(2), paint);
            paint.setColor(PanelStyle.LINE);
            paint.setStrokeWidth(dp(1));
            for (int i = 0; i <= 4; i++) {
                float x = timingX(this, i * RoutParameterClips.TICKS / 4);
                canvas.drawLine(x, 0, x, height - dp(2), paint);
            }
            paint.setColor(tick >= 0 ? color : PanelStyle.DIM);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1.4f));
            canvas.drawPath(curve, paint);
            paint.setStyle(Paint.Style.FILL);

            float baseline = (height - paint.ascent() - paint.descent()) * .5f;
            paint.setTextAlign(Paint.Align.LEFT);
            if (scope.isEmpty()) {
                canvas.drawText(title, dp(10), baseline, paint);
            } else {
                paint.setColor(PanelStyle.DIM);
                canvas.drawText(scope, dp(10), baseline - dp(8), paint);
                paint.setColor(PanelStyle.TEXT);
                canvas.drawText(title, dp(10), baseline + dp(8), paint);
            }
            if (tick < 0) return;

            int value = clip.value(key, time, points.get(points.firstKey()));
            float x = Math.min(right, timingX(this, tick));
            paint.setColor(PanelStyle.ACCENT);
            canvas.drawLine(x, 0, x, height - dp(2), paint);
            paint.setColor(color);
            canvas.drawCircle(x, valueY(value), dp(3.5f), paint);
            if (displayed != value) {
                displayed = value;
                displayText = RoutParameterClips.targetValue(key, value);
            }
            paint.setColor(PanelStyle.TEXT);
            paint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(displayText, getWidth() - dp(10), baseline, paint);
        }
    }
}
