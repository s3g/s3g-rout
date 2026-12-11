package com.s3g.midixy;

import java.util.Arrays;

/** One weighted Voronoi field for pitch and rest cells. */
final class RoutSynthGeometry {
    private static final int VERTICES = RoutSynth.FIELD_CELLS + 4;
    private static final float[] EDGE_REST_X = {.055f, .085f, .942f, .902f};
    private static final float[] EDGE_REST_Y = {.102f, .828f, .238f, .945f};

    final int[] cells = new int[RoutSynth.FIELD_CELLS], count = new int[RoutSynth.FIELD_CELLS];
    final float[] siteX = new float[RoutSynth.FIELD_CELLS], siteY = new float[RoutSynth.FIELD_CELLS];
    final float[][] x = new float[RoutSynth.FIELD_CELLS][VERTICES];
    final float[][] y = new float[RoutSynth.FIELD_CELLS][VERTICES];
    private final float[] clipX = new float[VERTICES], clipY = new float[VERTICES];
    private final float[] power = new float[RoutSynth.FIELD_CELLS];
    private int scale = -1, octaves, sourceRevision;
    private float aspect, aspectSquared;
    int size, revision;

    boolean contains(int cell) { return cell >= 0 && cell < count.length && count[cell] > 0; }

    void update(RoutSynth synth) {
        if (scale == synth.scale && octaves == synth.octaves
                && sourceRevision == synth.geometryRevision && aspect == synth.aspect) return;
        scale = synth.scale;
        octaves = synth.octaves;
        sourceRevision = synth.geometryRevision;
        aspect = synth.aspect;
        aspectSquared = aspect * aspect;
        size = 0;
        revision++;
        Arrays.fill(count, 0);

        int rows = synth.rows();
        for (int octave = 0; octave < octaves; octave++) {
            for (int row = 0; row < rows; row++) {
                float height = (row + .5f) / rows;
                double phase = 1.7 * octave + 7.4 * height;
                float lean = .18f * (float) Math.sin(phase) + .065f * (float) Math.sin(2 * phase + .9);
                float stagger = .13f * (float) Math.sin(row * 1.8 + octave * 2.3) / rows;
                addSite(octave * 12 + synth.interval(row), (octave + .5f + lean) / octaves,
                        .06f + .88f * (height + stagger));
            }
        }
        for (int i = 0; i < EDGE_REST_X.length; i++) {
            addSite(RoutSynth.CELLS + i, EDGE_REST_X[i], EDGE_REST_Y[i]);
        }
        for (int gap = 1; gap < octaves; gap++) {
            float center = gap / (float) octaves;
            int rest = RoutSynth.CELLS + EDGE_REST_X.length + 2 * (gap - 1);
            float shift = (gap % 2 == 1 ? .08f : -.08f) / octaves;
            addSite(rest, center - shift, .21f + .11f * (gap - 1));
            addSite(rest + 1, center + shift, .69f + .075f * (gap % 2));
        }

        for (int i = 0; i < size; i++) {
            int cell = cells[i];
            float nx = synth.cellX[cell], ny = synth.cellY[cell];
            if (nx >= 0 && ny >= 0 && clearSite(cell, nx, ny, rows)) {
                siteX[cell] = nx;
                siteY[cell] = ny;
            }
        }
        for (int i = 0; i < size; i++) {
            int cell = cells[i];
            float nearest = Float.POSITIVE_INFINITY;
            for (int j = 0; j < size; j++) {
                int other = cells[j];
                if (other == cell) continue;
                nearest = Math.min(nearest, distance(cell, siteX[other], siteY[other]));
            }
            // Bound weights by neighbor spacing so even a shrunken cell keeps its site.
            power[cell] = .004f * synth.cellSize[cell] * nearest;
        }
        for (int i = 0; i < size; i++) buildCell(cells[i]);
    }

    private void addSite(int cell, float sx, float sy) {
        cells[size++] = cell;
        siteX[cell] = sx;
        siteY[cell] = sy;
    }

    private void buildCell(int cell) {
        float[] px = x[cell], py = y[cell];
        px[0] = px[3] = py[0] = py[1] = 0;
        px[1] = px[2] = py[2] = py[3] = 1;
        int length = 4;
        for (int i = 0; i < size && length > 0; i++) {
            int other = cells[i];
            if (other == cell) continue;
            float ux = (siteX[other] - siteX[cell]) * aspectSquared;
            float uy = siteY[other] - siteY[cell];
            float cx = (siteX[other] + siteX[cell]) * .5f;
            float cy = (siteY[other] + siteY[cell]) * .5f;
            float offset = (power[cell] - power[other]) * .5f;
            length = RoutVoronoi.clip(px, py, length, ux, uy, cx, cy, offset, clipX, clipY);
        }
        count[cell] = length;
    }

    int cellAt(float px, float py) {
        if (px < 0 || px > 1 || py < 0 || py > 1) return RoutSynth.REST;
        int closest = RoutSynth.REST;
        float best = Float.POSITIVE_INFINITY;
        for (int i = 0; i < size; i++) {
            int cell = cells[i];
            float score = distance(cell, px, py) - power[cell];
            if (score < best) {
                closest = cell;
                best = score;
            }
        }
        return closest;
    }

    void move(RoutSynth synth, int cell, float px, float py) {
        update(synth);
        if (!contains(cell)) return;
        float nx = clampSite(px), ny = clampSite(py);
        if (!clearSite(cell, nx, ny, synth.rows())) return;
        synth.cellX[cell] = nx;
        synth.cellY[cell] = ny;
        synth.geometryRevision++;
    }

    private boolean clearSite(int cell, float nx, float ny, int rows) {
        float minimum = .176f / rows;
        for (int i = 0; i < size; i++) {
            int other = cells[i];
            if (other == cell) continue;
            if (distance(other, nx, ny) < minimum * minimum) return false;
        }
        return true;
    }

    private static float clampSite(float fraction) { return Math.max(.018f, Math.min(.982f, fraction)); }

    private float distance(int cell, float px, float py) {
        float dx = siteX[cell] - px, dy = siteY[cell] - py;
        return dx * dx * aspectSquared + dy * dy;
    }
}
