package com.s3g.midixy;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/** Read-only 3D view of gesture pressure or a SYNTH bank’s pitches. */
final class GestureSpaceView extends View {
    private static final int TRACE_STEPS = 128;
    private static final int FIELD = 0xff171f23;
    private static final int GRID = 0xff344549;
    private static final int MUTED = 0xffa5b6b6;
    private static final int INK = 0xffeef2e7;
    private GestureEngine engine;
    private final int[] colors;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path trace = new Path();
    private final Path shadow = new Path();
    private final Path region = new Path();
    private final Path strike = new Path();
    private final Path[] pitchWidths = {new Path(), new Path(), new Path(), new Path(), new Path()};
    private final Path pitchOnsets = new Path();
    private boolean help = true, pitchView = true;
    private int lowNote, highNote;
    private final boolean[] sounding = new boolean[128];
    private final float[] traceX = new float[TRACE_STEPS + 1];
    private final float[] traceY = new float[TRACE_STEPS + 1];
    private final float[] traceDepth = new float[TRACE_STEPS + 1];
    private final float[] shadowX = new float[TRACE_STEPS + 1];
    private final float[] shadowY = new float[TRACE_STEPS + 1];
    private final float[] point = new float[3];
    private final float density;
    private final RoutSpaceProjection camera = new RoutSpaceProjection();
    private float zoom = 1f, viewScale, viewCenterY;
    private static final float[] STRIKE_X = new float[RoutPercussionGeometry.CIRCLE_STEPS];
    private static final float[] STRIKE_Y = new float[RoutPercussionGeometry.CIRCLE_STEPS];
    static {
        for (int i = 0; i < STRIKE_X.length; i++) {
            double angle = i * (2 * Math.PI / STRIKE_X.length);
            STRIKE_X[i] = (float) Math.cos(angle);
            STRIKE_Y[i] = (float) Math.sin(angle);
        }
    }
    private float previousX, previousY, previousDistance;
    private int previousPointers;
    private int selected = -1;
    private boolean moving;

    GestureSpaceView(Context context, GestureEngine engine, int[] colors) {
        super(context);
        this.engine = engine;
        this.colors = colors;
        density = getResources().getDisplayMetrics().density;
        paint.setTypeface(Typeface.MONOSPACE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        setContentDescription("3D gesture trajectories; drag to orbit and pinch to zoom");
    }

    void showBank(GestureEngine bank) {
        engine = bank;
        invalidate();
    }

    void setHelp(boolean enabled) { help = enabled; invalidate(); }

    void setPitchView(boolean enabled) {
        pitchView = enabled;
        setContentDescription(enabled && engine.synthMode()
                ? "3D pitch trajectories; drag to orbit and pinch to zoom"
                : "3D pressure trajectories; drag to orbit and pinch to zoom");
        invalidate();
    }

    void select(int lane) {
        selected = lane;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.drawColor(FIELD);
        boolean perc = engine.percussionMode(), synth = engine.synthMode();
        boolean pitches = synth && pitchView;
        camera.prepare();
        viewScale = Math.min(getWidth(), getHeight()) * (perc || synth ? .54f : .62f) * zoom;
        viewCenterY = getHeight() * (perc || synth ? .5f : .54f);
        if (perc) drawPercussion(canvas);
        else if (synth) drawSynthFloor(canvas);
        else drawGrid(canvas);
        if (pitches) setPitchRange();
        boolean hasPath = false;
        long now = android.os.SystemClock.uptimeMillis();
        for (GestureEngine.Lane lane : engine.lanes) {
            if (pitches) {
                if (lane.keys != null) {
                    hasPath = true;
                    drawKeyPhrase(canvas, lane);
                } else if (lane.duration > 0) {
                    hasPath = true;
                    drawPitchTrace(canvas, lane, now);
                }
            } else if (lane.path.size() > 1) {
                hasPath = true;
                drawLane(canvas, lane, lane.index);
            }
        }
        drawCube(canvas);
        if (pitches) {
            for (GestureEngine.Lane lane : engine.lanes) drawPitchCursor(canvas, lane);
        }
        drawLabels(canvas, hasPath, pitches);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(GRID);
        canvas.drawRect(dp(.5f), dp(.5f), getWidth() - dp(.5f), getHeight() - dp(.5f), paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawPercussion(Canvas canvas) {
        RoutPercussion kit = engine.percussion;
        RoutPercussionGeometry geometry = kit.geometry;
        geometry.update(kit);
        long now = android.os.SystemClock.uptimeMillis();
        boolean sample = engine.sampleMode();
        int strikeColor = sample ? PanelStyle.SAMPLE_STRIKE : PanelStyle.PERC_STRIKE;
        int boundaryColor = sample ? 0xff9c81b3 : 0xff7d8c8d;
        int evenCell = sample ? 0x55684e7d : 0x55424d4e;
        int oddCell = sample ? 0x557c5e93 : 0x55536061;
        float rx = RoutPercussion.RADIUS / kit.aspect, ry = RoutPercussion.RADIUS;
        for (int pad = 0; pad < RoutPercussion.PADS; pad++) {
            int count = geometry.count[pad];
            if (count == 0) continue;
            paint.setStrokeWidth(dp(.75f));
            for (int plane = 0; plane <= 1; plane++) {
                region.rewind();
                for (int i = 0; i < count; i++) {
                    float x = geometry.x[pad][i], y = geometry.y[pad][i];
                    addPoint(region, i, x, y, plane);
                    if (plane == 1) {
                        paint.setStyle(Paint.Style.STROKE);
                        paint.setColor(sample ? 0x299c81b3 : 0x296c8181);
                        line(canvas, x, y, 0, x, y, 1);
                    }
                }
                region.close();
                if (plane == 0) {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor((pad & 1) == 0 ? evenCell : oddCell);
                    canvas.drawPath(region, paint);
                }
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(alpha(boundaryColor, plane == 0 ? 148 : 71));
                canvas.drawPath(region, paint);
            }

            float phase = (float) (now - kit.flash[pad]);
            int flash = kit.flash[pad] > 0 && phase >= 0 && phase < 230
                    ? (int) (110 * (1 - phase / 230)) : 0;
            for (int plane = 0; plane <= 1; plane++) {
                strike.rewind();
                for (int i = 0; i < RoutPercussionGeometry.CIRCLE_STEPS; i++) {
                    float dx = STRIKE_X[i] * rx, dy = STRIKE_Y[i] * ry;
                    float fraction = geometry.strikeFraction(pad, dx, dy);
                    float x = kit.x[pad] + dx * fraction, y = kit.y[pad] + dy * fraction;
                    addPoint(strike, i, x, y, plane);
                    if (plane == 1 && i % 8 == 0) {
                        paint.setColor(alpha(strikeColor, 55 + flash / 2));
                        line(canvas, x, y, 0, x, y, 1);
                    }
                }
                strike.close();
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(alpha(strikeColor, (plane == 0 ? 60 : 22) + flash / 2));
                canvas.drawPath(strike, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(alpha(strikeColor, (plane == 0 ? 140 : 86) + flash));
                canvas.drawPath(strike, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(dp(11));
            paint.setColor(strikeColor);
            project(kit.x[pad], kit.y[pad], .04f, point);
            canvas.drawText(RoutPercussion.nodeName(pad), point[0], point[1], paint);
        }
    }

    private void drawSynthFloor(Canvas canvas) {
        RoutSynth synth = engine.synth;
        RoutSynthGeometry geometry = synth.geometry;
        geometry.update(synth);
        java.util.Arrays.fill(sounding, false);
        for (GestureEngine.Lane lane : engine.lanes) {
            int note = engine.synthNote(lane);
            if (note != RoutSynth.REST) sounding[note] = true;
        }
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(dp(10));
        for (int i = 0; i < geometry.size; i++) {
            int cell = geometry.cells[i];
            if (!geometry.contains(cell)) continue;
            int note = synth.note(cell);
            boolean rest = note == RoutSynth.REST;
            boolean active = !rest && sounding[note];
            region.rewind();
            for (int v = 0; v < geometry.count[cell]; v++) {
                addPoint(region, v, geometry.x[cell][v], geometry.y[cell][v], 0);
            }
            region.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(active ? 0xff435548 : rest ? 0xff1a2226
                    : (cell / 12 & 1) == 0 ? 0xff24312d : 0xff293935);
            canvas.drawPath(region, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(active ? 1.2f : .75f));
            paint.setColor(active ? 0xffa5b985 : 0xff465755);
            canvas.drawPath(region, paint);
            if (rest && viewScale < dp(240)) continue;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(active ? INK : rest ? 0xff70817e : 0xff98aca4);
            project(geometry.siteX[cell], geometry.siteY[cell], 0, point);
            canvas.drawText(synth.cellLabel(cell), point[0], point[1] + dp(3), paint);
        }
    }

    private void setPitchRange() {
        lowNote = engine.synth.note(0);
        highNote = lowNote + 12 * engine.synth.octaves - 1;
        for (GestureEngine.Lane lane : engine.lanes) {
            int active = engine.synthNote(lane);
            if (active != RoutSynth.REST) {
                lowNote = Math.min(lowNote, active);
                highNote = Math.max(highNote, active);
            }
            if (lane.keys == null) continue;
            for (RoutSynth.Key key : lane.keys) {
                lowNote = Math.min(lowNote, key.note);
                highNote = Math.max(highNote, key.note);
            }
        }
    }

    private float pitchHeight(int note) { return .08f + .86f * (note - lowNote) / (highNote - lowNote); }

    private void drawPitchTrace(Canvas canvas, GestureEngine.Lane lane, long now) {
        GestureEngine.SynthCycle cycle = engine.new SynthCycle(lane, now);
        clearPitchPaths();
        double lastPhase = cycle.length - .00001;
        int gridStride = Math.max(1, (int) Math.ceil(cycle.length * cycle.pulsesPerPhase / (2 * TRACE_STEPS)));
        int step = 1, previousNote = RoutSynth.REST;
        GestureEngine.Sample previous = null;
        double phase = 0;
        while (true) {
            GestureEngine.Sample sample = cycle.point(phase);
            int note = cycle.note();
            if (previousNote != RoutSynth.REST) {
                addPitchSegment(previous.x, previous.y, sample.x, sample.y, previousNote,
                        .5f * (previous.z + sample.z));
            }
            if (note != RoutSynth.REST && note != previousNote) {
                addOnset(sample.x, sample.y, note, cycle.velocity());
            }
            if (phase == lastPhase) break;
            previous = sample;
            previousNote = note;
            double uniform = (double) cycle.length * step / TRACE_STEPS;
            double boundary = cycle.nextBoundary(phase, gridStride);
            if (boundary <= phase) boundary = cycle.nextBoundary(phase + .00001, gridStride);
            if (uniform <= boundary + 1e-7) step++;
            phase = Math.min(lastPhase, Math.min(uniform, boundary));
        }
        drawPitchPaths(canvas, lane.index);
    }

    private void drawKeyPhrase(Canvas canvas, GestureEngine.Lane lane) {
        double step = engine.synthKeyStep(lane);
        clearPitchPaths();
        int count = lane.keys.size();
        int stride = Math.max(1, (count + 2 * TRACE_STEPS - 1) / (2 * TRACE_STEPS));
        for (int i = 0; i < count; i += stride) {
            RoutSynth.Key key = lane.keys.get(i);
            int start = GestureEngine.keyStart(key, step, lane.duration);
            int end = Math.min(lane.duration, GestureEngine.keyEnd(key, step, lane.duration));
            if (i + 1 < count) {
                end = Math.min(end, GestureEngine.keyStart(lane.keys.get(i + 1), step, lane.duration));
            }
            if (end <= start) continue;
            float x = key.strike.x, y = key.strike.y;
            float length = .026f + .29f * (end - start) / lane.duration;
            addPitchSegment(x, y, x < .64f ? x + length : x - length, y, key.note, key.strike.z);
            addOnset(x, y, key.note, key.velocity);
        }
        drawPitchPaths(canvas, lane.index);
    }

    private void clearPitchPaths() {
        for (Path path : pitchWidths) path.rewind();
        pitchOnsets.rewind();
    }

    private void addPitchSegment(float x, float y, float endX, float endY, int note, float contact) {
        float z = pitchHeight(note);
        Path path = pitchWidths[Math.round(clamp(contact) * (pitchWidths.length - 1))];
        project(clamp(x), clamp(y), z, point);
        path.moveTo(point[0], point[1]);
        project(clamp(endX), clamp(endY), z, point);
        path.lineTo(point[0], point[1]);
    }

    private void addOnset(float x, float y, int note, int velocity) {
        project(clamp(x), clamp(y), pitchHeight(note), point);
        pitchOnsets.addCircle(point[0], point[1], dp(1.4f + 3.4f * velocity / 127), Path.Direction.CW);
    }

    private void drawPitchPaths(Canvas canvas, int lane) {
        boolean focused = selected == lane;
        int color = colors[lane];
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(alpha(color, focused ? 229 : 155));
        for (int width = 0; width < pitchWidths.length; width++) {
            paint.setStrokeWidth(dp((focused ? 1.6f : 1.1f) + width));
            if (!pitchWidths[width].isEmpty()) canvas.drawPath(pitchWidths[width], paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(alpha(color, focused ? 255 : 215));
        canvas.drawPath(pitchOnsets, paint);
    }

    private void drawPitchCursor(Canvas canvas, GestureEngine.Lane lane) {
        int pitch = engine.synthNote(lane);
        GestureEngine.Sample sample = engine.visibleCursor(lane);
        if (sample == null || pitch == RoutSynth.REST && !lane.playing && lane.index != selected) return;
        boolean focused = selected == lane.index;
        if (pitch == RoutSynth.REST) {
            drawCursor(canvas, sample, 0f, false, colors[lane.index], focused);
        } else {
            drawCursor(canvas, sample, pitchHeight(pitch), true, colors[lane.index], focused);
        }
    }

    private void addPoint(Path path, int index, float x, float y, float z) {
        project(x, y, z, point);
        if (index == 0) path.moveTo(point[0], point[1]);
        else path.lineTo(point[0], point[1]);
    }

    private void drawGrid(Canvas canvas) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(.8f));
        paint.setColor(alpha(GRID, 125));
        for (int division = 0; division <= 4; division++) {
            float value = division / 4f;
            line(canvas, value, 0, 0, value, 1, 0);
            line(canvas, 0, value, 0, 1, value, 0);
        }
    }

    private void drawCube(Canvas canvas) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(alpha(GRID, 205));
        for (int x = 0; x <= 1; x++) {
            for (int y = 0; y <= 1; y++) line(canvas, x, y, 0, x, y, 1);
        }
        for (int z = 0; z <= 1; z++) {
            line(canvas, 0, 0, z, 1, 0, z);
            line(canvas, 1, 0, z, 1, 1, z);
            line(canvas, 1, 1, z, 0, 1, z);
            line(canvas, 0, 1, z, 0, 0, z);
        }
    }

    private void drawLane(Canvas canvas, GestureEngine.Lane lane, int index) {
        int count = lane.duration > 0 ? TRACE_STEPS + 1 : Math.min(TRACE_STEPS + 1, lane.path.size());
        if (count < 2) return;
        trace.reset();
        shadow.reset();
        for (int step = 0; step < count; step++) {
            GestureEngine.Sample sample;
            if (lane.duration > 0) {
                sample = engine.loopSample(lane, lane.duration * step / (float) (count - 1), 0);
            } else {
                int at = step * (lane.path.size() - 1) / (count - 1);
                sample = lane.path.get(at);
            }
            project(clamp(sample.x), clamp(sample.y), clamp(sample.z), point);
            traceX[step] = point[0];
            traceY[step] = point[1];
            traceDepth[step] = point[2];
            project(clamp(sample.x), clamp(sample.y), 0, point);
            shadowX[step] = point[0];
            shadowY[step] = point[1];
            if (step == 0) {
                trace.moveTo(traceX[step], traceY[step]);
                shadow.moveTo(shadowX[step], shadowY[step]);
            } else {
                trace.lineTo(traceX[step], traceY[step]);
                shadow.lineTo(shadowX[step], shadowY[step]);
            }
        }

        int color = colors[index];
        boolean focused = index == selected;
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(alpha(color, focused ? 70 : 38));
        paint.setStrokeWidth(dp(focused ? 1.5f : 1f));
        canvas.drawPath(shadow, paint);
        paint.setColor(alpha(color, focused ? 245 : 175));
        paint.setStrokeWidth(dp(focused ? 3.2f : 2f));
        canvas.drawPath(trace, paint);

        GestureEngine.Sample cursor = engine.visibleCursor(lane);
        if (cursor != null) drawCursor(canvas, cursor, cursor.z, lane.gate, color, focused);
    }

    private void drawCursor(Canvas canvas, GestureEngine.Sample sample, float height, boolean gate,
                            int color, boolean focused) {
        project(clamp(sample.x), clamp(sample.y), 0, point);
        float floorX = point[0], floorY = point[1];
        project(clamp(sample.x), clamp(sample.y), clamp(height), point);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(alpha(color, 90));
        canvas.drawLine(floorX, floorY, point[0], point[1], paint);
        paint.setColor(color);
        paint.setStrokeWidth(dp(focused ? 2 : 1.5f));
        paint.setStyle(gate ? Paint.Style.FILL : Paint.Style.STROKE);
        canvas.drawCircle(point[0], point[1], dp(focused ? 5 : 4), paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawLabels(Canvas canvas, boolean hasPath, boolean pitches) {
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(dp(12));
        paint.setColor(MUTED);
        if (help) canvas.drawText("Drag to orbit  ·  Pinch to zoom", getWidth() * .5f, dp(20), paint);
        if (help && !hasPath && !engine.percussionMode()) {
            paint.setTextSize(dp(15));
            canvas.drawText("Record a path in Field", getWidth() * .5f, getHeight() * .5f, paint);
        }
        paint.setTextSize(dp(11));
        paint.setColor(INK);
        axis(canvas, "X", 1, 0, 0);
        axis(canvas, "Y", 0, 1, 0);
        if (pitches) {
            project(0, 1, 0, point);
            float baseX = point[0], baseY = point[1];
            project(0, 1, 1, point);
            if (Math.hypot(point[0] - baseX, point[1] - baseY) > dp(44)) {
                int root = engine.synth.note(0);
                int firstOctave = root + 12 * Math.floorDiv(lowNote - root + 11, 12);
                for (int note = firstOctave; note <= highNote; note += 12) {
                    axis(canvas, RoutSynth.name(note), 0, 1, pitchHeight(note));
                }
            }
        } else axis(canvas, "Z", 0, 0, 1);
    }

    private void axis(Canvas canvas, String label, float x, float y, float z) {
        project(x, y, z, point);
        canvas.drawText(label, point[0], point[1] - dp(5), paint);
    }

    private void line(Canvas canvas, float ax, float ay, float az, float bx, float by, float bz) {
        project(ax, ay, az, point);
        float x = point[0], y = point[1];
        project(bx, by, bz, point);
        canvas.drawLine(x, y, point[0], point[1], paint);
    }

    private void project(float x, float y, float z, float[] output) {
        camera.project(x, y, z, output);
        output[0] = getWidth() * .5f + output[0] * viewScale;
        output[1] = viewCenterY + output[1] * viewScale;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            track(event, -1);
            moving = false;
            return true;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            int count = event.getPointerCount();
            float centerX = 0, centerY = 0;
            for (int i = 0; i < count; i++) {
                centerX += event.getX(i);
                centerY += event.getY(i);
            }
            centerX /= count;
            centerY /= count;
            float distance = count >= 2 ? distance(event, 0, 1) : 0;
            if (count == previousPointers) {
                float dx = centerX - previousX, dy = centerY - previousY;
                camera.orbit(dx * (float) Math.PI * 1.4f / Math.max(1, getWidth()),
                        -dy * (float) Math.PI / Math.max(1, getHeight()));
                if (count >= 2 && previousDistance > 0 && distance > 0) {
                    zoom = bounded(zoom * distance / previousDistance, .55f, 2.2f);
                }
                moving |= Math.abs(dx) + Math.abs(dy) > dp(1)
                        || count >= 2 && Math.abs(distance - previousDistance) > dp(1);
                invalidate();
            }
            previousX = centerX;
            previousY = centerY;
            previousDistance = distance;
            previousPointers = count;
            return true;
        }
        if (action == MotionEvent.ACTION_POINTER_UP) {
            track(event, event.getActionIndex());
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (!moving && action == MotionEvent.ACTION_UP) performClick();
            previousPointers = 0;
            previousDistance = 0;
            return true;
        }
        return super.onTouchEvent(event);
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }

    private void track(MotionEvent event, int excluded) {
        float x = 0, y = 0;
        int count = 0;
        int first = -1, second = -1;
        for (int i = 0; i < event.getPointerCount(); i++) {
            if (i == excluded) continue;
            if (first < 0) first = i;
            else if (second < 0) second = i;
            x += event.getX(i);
            y += event.getY(i);
            count++;
        }
        previousPointers = count;
        previousX = count == 0 ? 0 : x / count;
        previousY = count == 0 ? 0 : y / count;
        previousDistance = second < 0 ? 0 : distance(event, first, second);
    }

    private static float distance(MotionEvent event, int a, int b) {
        return (float) Math.hypot(event.getX(a) - event.getX(b), event.getY(a) - event.getY(b));
    }

    private float dp(float value) { return value * density; }
    private static float clamp(float value) { return Math.max(0, Math.min(1, value)); }
    private static float bounded(float value, float minimum, float maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }
    private static int alpha(int color, int opacity) {
        return (color & 0x00ffffff) | (opacity << 24);
    }
}
