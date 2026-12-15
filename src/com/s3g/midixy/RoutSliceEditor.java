package com.s3g.midixy;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

/** The slice draft stays separate from the performing brush and the saved bank. */
final class RoutSliceEditor extends View {
    interface Preview { void start(int first, int end); void stop(); }

    private static final int SELECT = 0, MARKER = 1, PINCH = 2;
    private static final int MARKER_TOUCH_HEIGHT_DP = 48, MARKER_TOUCH_RADIUS_DP = 28;
    private final RoutSliceSample sample;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ScaleGestureDetector pinch;
    private final Preview preview;
    private final IntSupplier preRollFrames;
    private final float density;
    private final int slop;
    private final ArrayDeque<Draft> undo = new ArrayDeque<>();
    private final Consumer<RoutSliceEditor> change;
    private final Runnable previewEnded = this::finishPreview;
    private ArrayList<RoutWavCues.Cue> markers;
    private int selected, cursor, first, span, gesture, previousFirst;
    private float downX, downY;
    private boolean moved;
    private long audition;
    private int previewStart, previewEnd;
    private Draft markerDrag;

    RoutSliceEditor(Context context, RoutSliceSample sample, List<RoutWavCues.Cue> markers,
                    int selected, Preview preview, IntSupplier preRollFrames, Consumer<RoutSliceEditor> change) {
        super(context);
        this.sample = sample;
        this.preview = preview;
        this.preRollFrames = preRollFrames;
        this.change = change;
        this.markers = new ArrayList<>(markers);
        this.selected = selected;
        cursor = start();
        span = sample.frames();
        density = getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        paint.setTypeface(PanelStyle.regular(context));
        setContentDescription("Slice waveform. Drag near a top marker to move it. Drag lower to pan, or tap to position the cursor.");
        pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                float position = fraction(detector.getFocusX());
                viewport(Math.round(span / detector.getScaleFactor()), frameAt(detector.getFocusX()), position);
                return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
    }

    List<RoutWavCues.Cue> markers() { return new ArrayList<>(markers); }
    int selected() { return selected; }
    int count() { return markers.size(); }
    int start() { return markers.get(selected).frame; }
    private int auditionStart() { return Math.max(0, start() - preRollFrames.getAsInt()); }
    private int end() { return selected + 1 == count() ? sample.frames() : markers.get(selected + 1).frame; }
    String markerName() { return markers.get(selected).name; }
    boolean canUndo() { return !undo.isEmpty(); }
    boolean canCut() { return cursor > start() && count() < RoutWavCues.MAX_CUES; }
    boolean auditioning() { return audition != 0; }
    boolean canMoveMarker() { return selected > 0; }
    boolean canNudge(int frames) { return canMoveMarker() && clampMarker(start() + frames) != start(); }

    String status() {
        String name = markerName().isEmpty() ? "" : markerName() + "  ·  ";
        return name + time(start()) + " – " + time(end()) + "  ·  " + time(end() - start());
    }

    String cursorStatus() { return cursor == start() ? "" : "Cursor " + time(cursor); }
    String selectionLabel() { return sliceLabel(selected) + " / " + count(); }
    String choiceLabel(int index) {
        RoutWavCues.Cue cue = markers.get(index);
        return sliceLabel(index) + "  ·  " + time(cue.frame) + (cue.name.isEmpty() ? "" : "  ·  " + cue.name);
    }

    private static String sliceLabel(int index) { return (index < 9 ? "S0" : "S") + (index + 1); }
    private String time(int frame) { return String.format(Locale.US, "%.2f ms", frame * 1000d / sample.rate); }
    String markerPosition() { return String.format(Locale.US, "%.3f", start() * 1000d / sample.rate); }

    void select(int index) {
        stopPreview();
        selected = Math.max(0, Math.min(count() - 1, index));
        cursor = start();
        reveal(cursor);
        changed();
    }

    void setMap(List<RoutWavCues.Cue> next) {
        remember();
        markers = new ArrayList<>(next);
        selected = cursor = 0;
        fit();
        changed();
    }

    void cut() {
        if (!canCut()) return;
        remember();
        markers.add(++selected, new RoutWavCues.Cue(cursor, ""));
        changed();
    }

    void deleteCut() {
        if (selected == 0) return;
        remember();
        markers.remove(selected);
        select(Math.min(selected, count() - 1));
    }

    void nudge(int frames) {
        if (canNudge(frames)) moveMarker(clampMarker(start() + frames));
    }

    boolean setMarkerPosition(double milliseconds) {
        if (!canMoveMarker() || !Double.isFinite(milliseconds) || milliseconds < 0) return false;
        long frame = Math.round(milliseconds * sample.rate / 1000);
        if (frame <= markers.get(selected - 1).frame || frame >= end()) return false;
        if (frame != start()) moveMarker((int) frame);
        return true;
    }

    private void moveMarker(int frame) {
        remember();
        move(frame);
        reveal(frame);
        changed();
    }

    void rename(String name) {
        RoutWavCues.Cue next = new RoutWavCues.Cue(start(), name);
        if (markers.get(selected).equals(next)) return;
        remember();
        markers.set(selected, next);
        changed();
    }

    private int clampMarker(int frame) {
        return Math.max(markers.get(selected - 1).frame + 1, Math.min(end() - 1, frame));
    }

    private void move(int frame) {
        markers.set(selected, new RoutWavCues.Cue(frame, markerName()));
        cursor = frame;
    }

    private void remember() {
        stopPreview();
        push(new Draft(markers, selected, cursor));
    }

    private void push(Draft draft) {
        if (undo.size() == 32) undo.removeLast();
        undo.push(draft);
    }

    void undo() {
        if (!canUndo()) return;
        stopPreview();
        Draft previous = undo.pop();
        markers = previous.markers;
        selected = previous.selected;
        cursor = previous.cursor;
        reveal(cursor);
        changed();
    }

    void toggleAudition() {
        if (auditioning()) {
            stopPreview();
            return;
        }
        previewStart = auditionStart();
        previewEnd = end();
        preview.start(previewStart, previewEnd);
        audition = SystemClock.uptimeMillis();
        long duration = (long) Math.ceil((previewEnd - previewStart) * 1000d / sample.rate);
        postDelayed(previewEnded, duration);
        changed();
    }

    void stopPreview() {
        if (auditioning()) {
            removeCallbacks(previewEnded);
            preview.stop();
            finishPreview();
        }
    }

    private void finishPreview() {
        audition = 0;
        changed();
    }

    @Override protected void onDetachedFromWindow() {
        stopPreview();
        super.onDetachedFromWindow();
    }

    void fit() { viewport(sample.frames(), 0, 0); }
    void zoom(boolean in) { viewport(in ? span / 2 : span * 2, cursor, .5f); }

    private void viewport(int length, int anchor, float fraction) {
        span = Math.min(sample.frames(), Math.max(32, length));
        shift(anchor - Math.round(span * fraction));
    }

    private void shift(int frame) {
        first = Math.max(0, Math.min(sample.frames() - span, frame));
        invalidate();
    }

    private void reveal(int frame) {
        if (frame < first || frame >= first + span) shift(frame - span / 2);
    }

    private void changed() { change.accept(this); invalidate(); }
    private float left() { return 3 * density; }
    private float width() { return Math.max(1, getWidth() - 2 * left()); }
    private float handleHeight() { return 21 * density; }
    private float fraction(float x) { return Math.max(0, Math.min(1, (x - left()) / width())); }
    private float xAt(int frame) { return left() + width() * (frame - first) / span; }
    private int frameAt(float x) {
        return Math.min(sample.frames() - 1, first + Math.round(span * fraction(x)));
    }

    private int markerAt(float x, float y) {
        if (y > MARKER_TOUCH_HEIGHT_DP * density) return -1;
        int closest = -1;
        float distance = MARKER_TOUCH_RADIUS_DP * density;
        for (int i = 0; i < count(); i++) {
            float at = xAt(markers.get(i).frame);
            if (at < left() || at > left() + width()) continue;
            float delta = Math.abs(x - at);
            if (delta < distance || (delta == distance && (closest < 0 || i == selected))) {
                closest = i;
                distance = delta;
            }
        }
        return closest;
    }

    @Override protected void onDraw(Canvas c) {
        float bottom = getHeight();
        if (bottom <= handleHeight()) return;
        float left = left(), right = left + width(), middle = (handleHeight() + bottom) * .5f;
        paint.setColor(PanelStyle.PANEL);
        c.drawRect(left, 0, right, bottom, paint);
        c.save();
        c.clipRect(left, 0, right, bottom);
        paint.setColor(0xff304137);
        c.drawRect(xAt(start()), 0, xAt(end()), bottom, paint);
        if (auditionStart() < start()) {
            paint.setColor(0xff343040);
            c.drawRect(xAt(auditionStart()), 0, xAt(start()), bottom, paint);
        }
        paint.setColor(PanelStyle.LINE);
        c.drawLine(left, middle, right, middle, paint);
        drawWave(c, middle, (bottom - handleHeight()) * .47f);
        float selectedX = xAt(start());
        float lastLabelEnd = left - 5 * density;
        paint.setTextSize(11 * density);
        for (int i = 0; i < count(); i++) {
            float x = xAt(markers.get(i).frame);
            if (i == selected || x < left || x > right) continue;
            paint.setColor(PanelStyle.DIM);
            paint.setAlpha(105);
            drawMarker(c, x, bottom, false);
            if (x > lastLabelEnd + 4 * density && Math.abs(x - selectedX) > 40 * density && x < right - 35 * density) {
                String label = sliceLabel(i);
                paint.setColor(PanelStyle.DIM);
                c.drawText(label, x + 4 * density, 12 * density, paint);
                lastLabelEnd = x + 4 * density + paint.measureText(label);
            }
        }
        if (selectedX >= left && selectedX <= right) {
            paint.setColor(PanelStyle.ACCENT);
            drawMarker(c, selectedX, bottom, true);
            paint.setTextSize(13 * density);
            String label = sliceLabel(selected);
            float labelX = Math.min(selectedX + 4 * density, right - paint.measureText(label) - 3 * density);
            c.drawText(label, labelX, 13 * density, paint);
        }
        if (cursor != start()) {
            paint.setColor(0xffffc96c);
            c.drawLine(xAt(cursor), handleHeight(), xAt(cursor), bottom, paint);
        }
        if (auditioning()) {
            int playhead = previewStart + (int) ((SystemClock.uptimeMillis() - audition) * sample.rate / 1000);
            if (playhead < previewEnd) {
                paint.setColor(PanelStyle.TEXT);
                paint.setAlpha(175);
                c.drawLine(xAt(playhead), handleHeight(), xAt(playhead), bottom, paint);
                postInvalidateOnAnimation();
            }
        }
        c.restore();
    }

    private void drawMarker(Canvas c, float x, float bottom, boolean selected) {
        c.drawLine(x, handleHeight(), x, bottom, paint);
        float half = (selected ? 5 : 3) * density;
        float height = (selected ? 9 : 7) * density;
        c.drawRect(x - half, handleHeight() - height, x + half, handleHeight(), paint);
    }

    private void drawWave(Canvas c, float middle, float scale) {
        paint.setColor(PanelStyle.TEXT);
        float left = left();
        int columns = Math.max(1, Math.min(1280, (int) width()));
        float dx = width() / columns;
        float gain = scale / 32768f;
        if (span < columns / 2) {
            float last = mono(first);
            for (int i = 1; i < span; i++) {
                float next = mono(first + i);
                c.drawLine(xAt(first + i - 1), middle - gain * last,
                        xAt(first + i), middle - gain * next, paint);
                last = next;
            }
            return;
        }
        for (int x = 0; x < columns; x++) {
            int from = first + (int) ((long) span * x / columns);
            int to = Math.max(from + 1, first + (int) ((long) span * (x + 1) / columns));
            int lo = 0, hi = 0;
            while (from < to) {
                if (from % RoutSliceSample.PEAK_BIN == 0 && to - from >= RoutSliceSample.PEAK_BIN) {
                    int bin = from / RoutSliceSample.PEAK_BIN;
                    lo = Math.min(lo, sample.low[bin]);
                    hi = Math.max(hi, sample.high[bin]);
                    from += RoutSliceSample.PEAK_BIN;
                } else {
                    int a = sample.pcm[2 * from], b = sample.pcm[2 * from + 1];
                    lo = Math.min(lo, Math.min(a, b));
                    hi = Math.max(hi, Math.max(a, b));
                    from++;
                }
            }
            float at = left + (x + .5f) * dx;
            c.drawLine(at, middle - gain * hi, at, middle - gain * lo, paint);
        }
    }

    private float mono(int frame) { return .5f * (sample.pcm[2 * frame] + sample.pcm[2 * frame + 1]); }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_POINTER_DOWN) {
            finishDrag();
            gesture = PINCH;
        }
        pinch.onTouchEvent(event);
        if (gesture == PINCH && action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL
                && action != MotionEvent.ACTION_DOWN) return true;
        float x = event.getX(), y = event.getY();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                downX = x;
                downY = y;
                previousFirst = first;
                moved = false;
                gesture = SELECT;
                int closest = markerAt(x, y);
                if (closest >= 0) {
                    select(closest);
                    if (canMoveMarker()) {
                        gesture = MARKER;
                        markerDrag = new Draft(markers, selected, cursor);
                    }
                }
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = x - downX;
                moved |= Math.abs(dx) > slop;
                if (gesture == MARKER) {
                    if (!moved) return true;
                    int offset = Math.round(dx * span / width());
                    int target = clampMarker(markerDrag.cursor + offset);
                    if (target != start()) {
                        move(target);
                        changed();
                    }
                } else {
                    moved |= Math.abs(y - downY) > slop;
                    if (moved) shift(previousFirst - Math.round(dx * span / width()));
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (gesture == SELECT && !moved) {
                    stopPreview();
                    cursor = frameAt(x);
                    selected = 0;
                    while (selected + 1 < count() && markers.get(selected + 1).frame <= cursor) selected++;
                    performClick();
                    changed();
                }
                finishDrag();
                gesture = SELECT;
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (markerDrag != null) {
                    markers = markerDrag.markers;
                    selected = markerDrag.selected;
                    cursor = markerDrag.cursor;
                    markerDrag = null;
                    changed();
                }
                gesture = SELECT;
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            default: return true;
        }
    }

    private void finishDrag() {
        if (markerDrag != null) {
            if (!markerDrag.markers.equals(markers)) push(markerDrag);
            markerDrag = null;
            changed();
        }
    }

    @Override public boolean performClick() { return super.performClick(); }

    private static final class Draft {
        final ArrayList<RoutWavCues.Cue> markers;
        final int selected, cursor;

        Draft(List<RoutWavCues.Cue> markers, int selected, int cursor) {
            this.markers = new ArrayList<>(markers);
            this.selected = selected;
            this.cursor = cursor;
        }
    }
}
