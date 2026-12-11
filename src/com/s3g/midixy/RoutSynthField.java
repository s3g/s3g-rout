package com.s3g.midixy;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;

/** Draws and highlights the same pitch cells used by live touch and loop playback. */
final class RoutSynthField {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path[] polygons = new Path[RoutSynth.FIELD_CELLS];
    private final int[] playing = new int[GestureEngine.LANES];
    private RoutSynthGeometry geometry;
    private int width, height, revision;

    RoutSynthField() {
        for (int i = 0; i < polygons.length; i++) polygons[i] = new Path();
    }

    void draw(Canvas canvas, GestureEngine engine, int width, int height, float density,
              Typeface typeface, int selected) {
        RoutSynth synth = engine.synth;
        synth.geometry.update(synth);
        if (geometry != synth.geometry || width != this.width || height != this.height
                || revision != geometry.revision) rebuild(synth.geometry, width, height);
        for (GestureEngine.Lane lane : engine.lanes) playing[lane.index] = engine.synthNote(lane);
        paint.setTypeface(typeface);
        paint.setTextAlign(Paint.Align.CENTER);
        float labelSize = Math.min(density * 14, .36f * height / synth.rows());
        for (int i = 0; i < geometry.size; i++) {
            int cell = geometry.cells[i];
            if (!geometry.contains(cell)) continue;
            int note = synth.note(cell);
            boolean rest = note == RoutSynth.REST;
            boolean active = !rest && isPlaying(note), focused = cell == selected;
            int idle = rest ? 0xff171d20 : (cell / 12 & 1) == 0 ? 0xff212b27 : 0xff26312c;
            paint.setColor(focused || active ? 0xff334231 : idle);
            canvas.drawPath(polygons[cell], paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1, density * (focused ? 2 : 1)));
            paint.setColor(focused || active ? PanelStyle.ACCENT : PanelStyle.LINE);
            canvas.drawPath(polygons[cell], paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(focused || active ? PanelStyle.ACCENT : rest ? PanelStyle.DIM : PanelStyle.TEXT);
            paint.setTextSize(rest ? labelSize * .82f : labelSize);
            float px = geometry.siteX[cell] * width, py = (1 - geometry.siteY[cell]) * height;
            if (selected >= 0) {
                canvas.drawCircle(px, py - 7 * density, (focused ? 3 : 2) * density, paint);
                py += 6 * density;
            }
            canvas.save();
            canvas.clipPath(polygons[cell]);
            canvas.drawText(synth.cellLabel(cell), px, py - (paint.ascent() + paint.descent()) / 2, paint);
            canvas.restore();
        }
    }

    private void rebuild(RoutSynthGeometry next, int width, int height) {
        this.geometry = next;
        this.width = width;
        this.height = height;
        this.revision = next.revision;
        for (int i = 0; i < next.size; i++) {
            int cell = next.cells[i];
            Path path = polygons[cell];
            path.rewind();
            if (!next.contains(cell)) continue;
            path.moveTo(next.x[cell][0] * width, (1 - next.y[cell][0]) * height);
            for (int v = 1; v < next.count[cell]; v++) {
                path.lineTo(next.x[cell][v] * width, (1 - next.y[cell][v]) * height);
            }
            path.close();
        }
    }

    private boolean isPlaying(int note) {
        for (int pitch : playing) if (pitch == note) return true;
        return false;
    }
}
