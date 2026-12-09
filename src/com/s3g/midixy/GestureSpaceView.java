package com.s3g.midixy;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/** Read-only XYZ view: screen position is XY and contact pressure is Z. */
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
    private final float[] traceX = new float[TRACE_STEPS + 1];
    private final float[] traceY = new float[TRACE_STEPS + 1];
    private final float[] traceDepth = new float[TRACE_STEPS + 1];
    private final float[] shadowX = new float[TRACE_STEPS + 1];
    private final float[] shadowY = new float[TRACE_STEPS + 1];
    private final float[] point = new float[3];
    private final float density;
    private float yaw = (float) Math.toRadians(-38);
    // Negative pitch places the camera above the Z plane in this projection.
    private float pitch = (float) Math.toRadians(-38);
    private float zoom = 1f;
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

    void select(int lane) {
        selected = lane;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.drawColor(FIELD);
        drawGrid(canvas);
        boolean hasPath = false;
        for (int i = 0; i < engine.lanes.length; i++) {
            GestureEngine.Lane lane = engine.lanes[i];
            if (lane.path.size() > 1) {
                hasPath = true;
                drawLane(canvas, lane, i);
            }
        }
        drawCube(canvas);
        drawLabels(canvas, hasPath);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(GRID);
        canvas.drawRect(dp(.5f), dp(.5f), getWidth() - dp(.5f), getHeight() - dp(.5f), paint);
        paint.setStyle(Paint.Style.FILL);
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
        if (cursor != null) drawCursor(canvas, cursor, lane.gate, color, focused);
    }

    private void drawCursor(Canvas canvas, GestureEngine.Sample sample, boolean gate,
                            int color, boolean focused) {
        project(clamp(sample.x), clamp(sample.y), 0, point);
        float floorX = point[0], floorY = point[1];
        project(clamp(sample.x), clamp(sample.y), clamp(sample.z), point);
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

    private void drawLabels(Canvas canvas, boolean hasPath) {
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(dp(12));
        paint.setColor(MUTED);
        canvas.drawText("Drag to orbit  ·  Pinch to zoom", getWidth() * .5f, dp(20), paint);
        if (!hasPath) {
            paint.setTextSize(dp(15));
            canvas.drawText("Record a path in Field", getWidth() * .5f, getHeight() * .5f, paint);
        }
        paint.setTextSize(dp(11));
        paint.setColor(INK);
        axis(canvas, "X", 1, 0, 0);
        axis(canvas, "Y", 0, 1, 0);
        axis(canvas, "Z", 0, 0, 1);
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
        x -= .5f;
        y -= .5f;
        z -= .5f;
        float cosYaw = (float) Math.cos(yaw), sinYaw = (float) Math.sin(yaw);
        float side = cosYaw * x - sinYaw * y;
        float forward = sinYaw * x + cosYaw * y;
        float cosPitch = (float) Math.cos(pitch), sinPitch = (float) Math.sin(pitch);
        float vertical = cosPitch * z + sinPitch * forward;
        float depth = cosPitch * forward - sinPitch * z;
        float perspective = 3f / (3.2f - depth);
        float scale = Math.min(getWidth(), getHeight()) * .62f * zoom * perspective;
        output[0] = getWidth() * .5f + side * scale;
        output[1] = getHeight() * .54f - vertical * scale;
        output[2] = depth;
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
                yaw += dx * (float) Math.PI * 1.4f / Math.max(1, getWidth());
                pitch = bounded(pitch - dy * (float) Math.PI / Math.max(1, getHeight()),
                        (float) Math.toRadians(-82), (float) Math.toRadians(82));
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
