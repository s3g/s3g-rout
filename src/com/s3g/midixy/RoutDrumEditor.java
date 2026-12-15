package com.s3g.midixy;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Arrays;

import static com.s3g.midixy.PanelStyle.ACCENT;
import static com.s3g.midixy.PanelStyle.BACK;
import static com.s3g.midixy.PanelStyle.DIM;
import static com.s3g.midixy.PanelStyle.LINE;
import static com.s3g.midixy.PanelStyle.PANEL;
import static com.s3g.midixy.PanelStyle.TEXT;

final class RoutDrumEditor extends LinearLayout {
    enum Page {
        AMP("AMP ADSR"), FILTER("FILTER ADSR"), HIT("HIT");
        final String label;
        Page(String label) { this.label = label; }
    }

    private static final int TRAVEL = 1000;
    private static final int[] PERC_AMP_SHAPE = {
        0, RoutDrumPatch.AMP_ATTACK_CURVE, 1, 2, 3, RoutDrumPatch.GATE, RoutDrumPatch.TUNE
    };
    private static final int[] SYNTH_AMP_SHAPE = {
        0, RoutDrumPatch.AMP_ATTACK_CURVE, 1, 2, 3, RoutDrumPatch.TUNE
    };
    private static final int[] FILTER_SHAPE = {
        RoutDrumPatch.FILTER, RoutDrumPatch.FILTER_ATTACK_CURVE, RoutDrumPatch.FILTER + 1,
        RoutDrumPatch.FILTER + 2, RoutDrumPatch.FILTER + 3,
        RoutDrumPatch.CUTOFF, RoutDrumPatch.RESONANCE, RoutDrumPatch.PEAK, RoutDrumPatch.AMOUNT
    };
    private final GestureActivity owner;
    private final RoutPercussion kit;
    private final RoutSynth synth;
    private final int pad;
    private final String address;
    private final Button[] tabs = new Button[Page.values().length];
    private final Button mediumLink;
    private final LinearLayout content;
    private final ScrollView contentScroll;
    private final boolean wide;
    private final TextView hint;
    private Page page;
    private final TonePages.Selection tonePages = new TonePages.Selection();
    private int tonePage;
    private int[] visibleTone = new int[0];
    private Button previousTonePage, nextTonePage;
    private TextView tonePageName;
    private Field[] fields;
    private Field cutoffField;
    private EnvelopePlot plot;
    private int focus;
    private boolean adjusting, adjusted;
    private long auditionTime;
    private RoutDrumPatch renderedPatch;
    private float cutoffModulation = Float.NaN;
    private RoutModulation.Status cutoffStatus = RoutModulation.Status.UNMAPPED;

    RoutDrumEditor(GestureActivity owner, RoutPercussion kit, RoutSynth synth, int pad, String address, Page page, int tonePage) {
        super(owner);
        this.owner = owner;
        this.kit = kit;
        this.synth = synth;
        this.pad = pad;
        this.address = address;
        this.tonePage = tonePage;
        wide = getResources().getConfiguration().screenWidthDp >= 720;
        setOrientation(VERTICAL);
        setBackgroundColor(BACK);
        setPadding(dp(18), dp(8), dp(18), dp(8));
        setClickable(true);
        setFocusableInTouchMode(true);
        setDefaultFocusHighlightEnabled(false);

        String sound = synth == null ? RoutPercussion.SOUNDS[patch().sound].label
                : synth.patches[pad] == null ? "Basic" : synth.soundName(pad);
        owner.addClipEditorHeader(this, address + "  ·  " + patch().engine.label + "  ·  "
                + sound.toUpperCase(java.util.Locale.ROOT), owner::closeUpperPanel);
        LinearLayout modes = row(this, dp(42));
        for (Page option : Page.values()) {
            String label = option == Page.HIT && patch().engine.pages != null ? patch().engine.label : option.label;
            tabs[option.ordinal()] = button(modes, label, () -> show(option));
            if (sharedBody() && option != Page.HIT) tabs[option.ordinal()].setVisibility(GONE);
        }

        mediumLink = sharedBody() ? button(modes, "", this::toggleMediumLink) : null;
        if (mediumLink != null) refreshMediumLink();

        content = new LinearLayout(owner);
        content.setOrientation(VERTICAL);
        contentScroll = new ScrollView(owner);
        contentScroll.setFillViewport(true);
        contentScroll.setVerticalScrollBarEnabled(false);
        contentScroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        LayoutParams body = new LayoutParams(-1, 0, 1);
        body.topMargin = dp(8);
        addView(contentScroll, body);
        hint = text("", 12, DIM);
        if (owner.soundBrowserHelpers()) addView(hint, new LayoutParams(-1, dp(22)));
        LinearLayout footer = row(this, dp(44));
        button(footer, "Play / Pause", owner::toggleControllerTransport);
        button(footer, "Audition", this::audition);
        button(footer, "Reset", () -> reset(focus));
        button(footer, "Random", this::randomizePage);
        PanelStyle.menuButton(button(footer, "Save", () -> owner.nameSoundPreset(patch(), synth != null)), true, true);
        show(page);
    }

    void focusCutoff() {
        show(Page.FILTER);
        for (int i = 0; i < FILTER_SHAPE.length; i++) {
            if (FILTER_SHAPE[i] == RoutDrumPatch.CUTOFF) focus(i);
        }
    }

    Page page() { return page; }
    int tonePage() { return tonePage; }
    boolean melodic() { return synth != null; }

    void showModulation(int bank, RoutModulationMixer mixer) {
        if (!melodic() || page != Page.FILTER) return;
        float base = RoutModulation.cutoffPosition(displayPatch().cutoff);
        float effective = mixer.effective(bank, true, pad, RoutModulation.Parameter.CUTOFF, base);
        RoutModulation.Status status = mixer.cutoffStatus(bank, pad);
        if (status == cutoffStatus && Float.compare(effective, cutoffModulation) == 0) return;
        cutoffModulation = effective;
        cutoffStatus = status;
        cutoffField.refreshValue();
        if (plot != null) plot.invalidate();
    }
    private RoutDrumPatch patch() { return synth == null ? kit.patches[pad] : synth.editPatch(pad); }
    private double lastStrike() { return synth == null ? kit.flash[pad] : synth.noteStart[pad]; }

    private boolean sharedBody() { return patch().engine == RoutDrumPatch.Engine.MEDIUM; }

    private void toggleMediumLink() {
        owner.rememberUndo();
        kit.mediumLinked = !kit.mediumLinked;
        refreshMediumLink();
        owner.scheduleWorkingSession();
    }

    private void refreshMediumLink() {
        mediumLink.setText(kit.mediumLinked ? "Link Nodes On" : "Link Nodes Off");
        PanelStyle.tab(mediumLink, kit.mediumLinked, ACCENT);
    }

    private void show(Page next) {
        if (sharedBody()) next = Page.HIT;
        if (page == next) return;
        page = next;
        rebuild(-1);
        contentScroll.scrollTo(0, 0);
        owner.refreshSoundModulation(this);
    }

    private boolean fullTone() { return page == Page.HIT && patch().engine.pages != null; }

    private void rebuild(int preferredField) {
        focus = 0;
        adjusting = adjusted = false;
        for (Page option : Page.values()) {
            PanelStyle.tab(tabs[option.ordinal()], page == option, ACCENT);
        }
        content.removeAllViews();
        cutoffField = null;
        plot = null;
        if (page != Page.HIT) {
            plot = new EnvelopePlot();
            content.addView(plot, new LayoutParams(-1, dp(page == Page.AMP ? 140 : 108), 1));
        }
        if (fullTone()) {
            tonePage = tonePages.update(patch().engine.pages, this::fullValue).page(tonePage);
            visibleTone = tonePages.fields(tonePage);
            LinearLayout navigation = row(content, dp(40));
            previousTonePage = button(navigation, "‹", () -> advanceTonePage(-1));
            previousTonePage.setContentDescription("Previous engine page");
            tonePageName = text("", 13, TEXT);
            tonePageName.setGravity(Gravity.CENTER);
            tonePageName.setHorizontallyScrolling(false);
            navigation.addView(tonePageName, new LayoutParams(0, -1, 6));
            nextTonePage = button(navigation, "›", () -> advanceTonePage(1));
            nextTonePage.setContentDescription("Next engine page");
            updateToneNavigation();
            for (int i = 0; i < visibleTone.length; i++) if (visibleTone[i] == preferredField) focus = i;
        }
        int count = fullTone() ? visibleTone.length : page == Page.HIT ? patch().engine.parameters.length
                : shapeFields().length;
        fields = new Field[count];
        for (int i = 0; i < count; i++) {
            fields[i] = new Field(i);
            if (page == Page.FILTER && shapeIndex(i) == RoutDrumPatch.CUTOFF) cutoffField = fields[i];
        }
        RoutParameterField.addGrid(content, fields, columns(), page == Page.HIT ? 94 : 68);
        refreshFocus();
    }

    private int columns() {
        if (page == Page.HIT) return 4;
        return page == Page.AMP && wide ? shapeFields().length : 5;
    }

    private int[] shapeFields() {
        if (page == Page.FILTER) return FILTER_SHAPE;
        return synth == null ? PERC_AMP_SHAPE : SYNTH_AMP_SHAPE;
    }

    private int shapeIndex(int index) { return shapeFields()[index]; }

    private int toneField(int index) {
        return fullTone() ? visibleTone[index] - patch().engine.pages.first : index;
    }

    private int fullValue(int field) {
        RoutDrumPatch current = patch();
        return current.tone(field - current.engine.pages.first);
    }

    private int value(RoutDrumPatch patch, int index) {
        if (page != Page.HIT) return patch.shape(shapeIndex(index));
        int value = patch.tone(toneField(index));
        if (patch.engine == RoutDrumPatch.Engine.NOISE_FULL) {
            int first = FullNoisePatch.FIRST;
            return FullNoisePatch.resolved(visibleTone[index], value, patch.tone(FullNoisePatch.STYLE - first));
        }
        return value;
    }

    private RoutDrumPatch displayPatch() {
        return renderedPatch == null ? patch() : renderedPatch;
    }

    private int parameterId(int index) {
        boolean tone = page == Page.HIT;
        return RoutParameterClips.sound(melodic(), pad, patch().engine, tone, tone ? toneField(index) : shapeIndex(index));
    }

    private boolean change(int index, int value, boolean undo) {
        RoutDrumPatch current = patch();
        if (value == value(current, index)
                && (!owner.parameterClips().recording || value == value(displayPatch(), index))
                && (!sharedBody() || !kit.linkedMediumValueDiffers(pad, toneField(index), value))) return false;
        RoutDrumPatch next = page == Page.HIT ? current.editTone(toneField(index), value)
                : current.editShape(shapeIndex(index), value);
        if (undo) owner.rememberUndo();
        applyPatch(next, parameterId(index));
        fields[index].refresh();
        if (plot != null) plot.invalidate();
        return true;
    }

    private void updateToneNavigation() {
        int position = tonePages.position(tonePage);
        tonePageName.setText(tonePages.name(tonePage) + "   " + (position + 1) + "/" + tonePages.count());
        previousTonePage.setEnabled(position > 0);
        nextTonePage.setEnabled(position + 1 < tonePages.count());
    }

    private void refreshTonePage() {
        if (!fullTone()) return;
        int selected = visibleTone[focus];
        tonePage = tonePages.update(patch().engine.pages, this::fullValue).page(tonePage);
        if (!Arrays.equals(visibleTone, tonePages.fields(tonePage))) rebuild(selected);
        else {
            updateToneNavigation();
            refreshFocus();
        }
    }

    private void advanceTonePage(int delta) {
        int next = tonePages.advance(tonePage, delta);
        if (next == tonePage) return;
        tonePage = next;
        rebuild(-1);
    }

    private void applyPatch(RoutDrumPatch next, int touched) {
        long now = SystemClock.uptimeMillis();
        RoutParameterClips clips = owner.parameterClips();
        if (synth == null) {
            kit.editNodeSound(pad, next, clips, now, touched);
        } else {
            patch().recordChanges(clips, true, pad, next, now, touched);
            if (synth.patches[pad] == null) synth.soundNames[pad] = next.engine.label;
            synth.patches[pad] = next;
        }
        owner.scheduleWorkingSession();
        refreshClip(now);
        owner.refreshEngineClip();
    }

    private void randomizePage() {
        RoutDrumPatch before = patch();
        int[] indices = new int[fields.length];
        for (int i = 0; i < indices.length; i++) indices[i] = page == Page.HIT ? toneField(i) : shapeIndex(i);
        RoutDrumPatch next = before.randomizePage(page == Page.HIT, indices, java.util.concurrent.ThreadLocalRandom.current());
        if (next == before) return;
        owner.rememberUndo();
        applyPatch(next, -1);
        if (fullTone()) refreshTonePage();
        else refreshFocus();
        if (plot != null) plot.invalidate();
    }

    private void reset(int index) {
        fields[index].clearTap();
        adjusted = false;
        RoutDrumPatch current = patch();
        RoutDrumPatch defaults = synth == null ? RoutDrumPatch.preset(current.sound, current.engine)
                : RoutSynthPresets.defaults(current.engine, current.sound);
        if (change(index, value(defaults, index), true)) refreshTonePage();
    }

    private void audition() {
        auditionTime = SystemClock.uptimeMillis();
        if (synth == null) owner.previewDrumPatch(displayPatch());
        else owner.previewSynthPatch(displayPatch(), patch().sound);
        if (plot != null) plot.invalidate();
    }

    private void focus(int index) {
        focus = index;
        adjusting = adjusted = false;
        refreshFocus();
        Field field = fields[index];
        field.requestRectangleOnScreen(new Rect(0, 0, field.getWidth(), field.getHeight()));
    }

    private void refreshFocus() {
        for (Field field : fields) field.refresh();
        hint.setText(adjusting ? "D-pad adjusts  ·  SELECT done" : "D-pad selects  ·  SELECT adjusts"
                + (fullTone() ? "  ·  L2/R2 pages" : "") + (mediumLink != null ? "  ·  L1 links" : "")
                + "  ·  X auditions  ·  Y resets");
    }

    void move(int dx, int dy) {
        Field field = fields[focus];
        if (adjusting) {
            int step = (dx != 0 ? dx : -dy * 10) * (field.param.full == null ? 1 : field.param.full.step);
            int value = Math.max(field.param.min, Math.min(field.param.max, value(displayPatch(), focus) + step));
            if (focusIsPeak() && value < 40) value = step > 0 ? 40 : 0;
            if (change(focus, value, !adjusted)) adjusted = true;
            return;
        }
        int next = RoutParameterField.neighbor(fields, columns(), focus, dx, dy);
        if (next != focus) focus(next);
    }

    boolean key(KeyEvent event) {
        boolean press = event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0;
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_BUTTON_SELECT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (press) {
                    if (fields[focus].param.choices != null) fields[focus].choose();
                    else {
                        adjusting = !adjusting;
                        adjusted = false;
                        if (adjusting) refreshFocus();
                        else refreshTonePage();
                        if (!fullTone()) refreshFocus();
                    }
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_L2:
            case KeyEvent.KEYCODE_BUTTON_R2:
                if (!fullTone()) return false;
                if (press) advanceTonePage(event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_L2 ? -1 : 1);
                return true;
            case KeyEvent.KEYCODE_BUTTON_Y:
                if (press) reset(focus);
                return true;
            case KeyEvent.KEYCODE_BUTTON_X:
                if (press) audition();
                return true;
            case KeyEvent.KEYCODE_BUTTON_L1:
            case KeyEvent.KEYCODE_BUTTON_R1:
                if (mediumLink != null) {
                    if (press && event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_L1) toggleMediumLink();
                    return true;
                }
                if (press) {
                    int step = event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_L1 ? -1 : 1;
                    show(Page.values()[Math.floorMod(page.ordinal() + step, tabs.length)]);
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_BACK:
                if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) owner.closeUpperPanel();
                return true;
            default:
                return false;
        }
    }

    private boolean focusIsPeak() { return page == Page.FILTER && shapeIndex(focus) == RoutDrumPatch.PEAK; }

    private RoutDrumPatch.Parameter parameterAt(int index) {
        return page == Page.HIT ? patch().engine.parameters[toneField(index)]
                : RoutDrumPatch.SHAPE[shapeIndex(index)];
    }

    private final class Field extends RoutParameterField {
        final int index;
        final RoutDrumPatch.Parameter param;
        final boolean peak, curved, attackCurve;

        Field(int index) { this(index, parameterAt(index)); }

        Field(int index, RoutDrumPatch.Parameter param) {
            super(owner, param.label, param.choices == null ? TRAVEL : 0);
            this.index = index;
            this.param = param;
            int shape = page == Page.HIT ? -1 : shapeIndex(index);
            peak = shape == RoutDrumPatch.PEAK;
            attackCurve = shape == RoutDrumPatch.AMP_ATTACK_CURVE || shape == RoutDrumPatch.FILTER_ATTACK_CURVE;
            curved = param.max >= 500 && (" MS".equals(param.unit) || " HZ".equals(param.unit));
        }

        @Override void focusField() { focus(index); }
        @Override boolean adjustPosition(int position, boolean undo) {
            return change(index, valueAt(position), undo);
        }
        @Override void finishChange() { refreshTonePage(); }
        @Override void restoreDefault() { reset(index); }

        @Override void choose() {
            focus(index);
            owner.chooseDrumField(address, param, value(displayPatch(), index),
                    choice -> {
                        if (change(index, choice, true)) refreshTonePage();
                    });
        }

        void refresh() {
            refreshValue();
            showFocus(index == focus, index == focus && adjusting, true);
        }

        void refreshValue() {
            int value = value(displayPatch(), index);
            String display = param.value(value);
            if (attackCurve) display = value == 0 ? "LINEAR" : (value > 0 ? "FAST " : "SLOW ") + Math.abs(value) + "%";
            if (page == Page.HIT && patch().engine == RoutDrumPatch.Engine.FM_FULL) {
                display = FullFmPatch.display(visibleTone[index], value).toUpperCase(java.util.Locale.ROOT);
            }
            boolean live = page == Page.FILTER && shapeIndex(index) == RoutDrumPatch.CUTOFF
                    && !Float.isNaN(cutoffModulation);
            int effective = live ? Math.round(RoutModulation.cutoffHz(cutoffModulation)) : value;
            if (live) display = param.value(effective);
            boolean automated = owner.parameterClips().has(parameterId(index));
            showValue(peak && value == 0 ? "OFF" : display, position(value), live || automated,
                    live ? position(effective) / (float) TRAVEL : Float.NaN);
        }

        private int position(int value) {
            if (param.full != null) return (int) Math.round(TRAVEL * param.full.sliderPosition(value));
            double offset = value - param.min, span = param.max - param.min;
            return (int) Math.round(TRAVEL * (curved ? Math.log1p(offset / 20) / Math.log1p(span / 20) : offset / span));
        }

        private int valueAt(int position) {
            double fraction = Math.max(0, Math.min(TRAVEL, position)) / (double) TRAVEL;
            if (param.full != null) return param.full.sliderValue(fraction);
            double span = param.max - param.min;
            int value = param.min + (int) Math.round(curved ? 20 * Math.expm1(Math.log1p(span / 20) * fraction) : span * fraction);
            return peak && value < 40 ? 0 : value;
        }
    }

    private final class EnvelopePlot extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path curve = new Path();
        private RoutDrumPatch drawnPatch;
        private int drawnWidth, drawnHeight;
        private double lastHit;

        EnvelopePlot() {
            super(owner);
            paint.setTypeface(PanelStyle.regular(owner));
            setContentDescription(page == Page.FILTER ? "Filter cutoff envelope" : "Amplitude envelope");
        }

        @Override protected void onDraw(Canvas canvas) {
            boolean filter = page == Page.FILTER;
            RoutDrumPatch patch = displayPatch();
            RoutDrumPatch.Envelope envelope = filter ? patch.filter : patch.amp;
            float end = filter || patch.ampAdsr ? envelope.end() : patch.decay * 1.55f + patch.attack;
            end = Math.max(1, end);
            float left = dp(11), right = getWidth() - dp(11), top = dp(25), bottom = getHeight() - dp(18);
            if (bottom <= top || right <= left) return;
            canvas.drawColor(PANEL);
            paint.setColor(LINE);
            paint.setStrokeWidth(dp(1));
            for (int i = 0; i < 5; i++) {
                float y = bottom - i * (bottom - top) / 4;
                canvas.drawLine(left, y, right, y, paint);
            }
            float gateX = left + (right - left) * (float) Math.sqrt(envelope.gate / end);
            if (gateX <= right) canvas.drawLine(gateX, top, gateX, bottom, paint);

            // Compress elapsed time so fast attacks remain visible.
            if (patch != drawnPatch || drawnWidth != getWidth() || drawnHeight != getHeight()) {
                curve.reset();
                for (int i = 0; i <= 160; i++) {
                    float fraction = i / 160f;
                    float y = plotY(patch, filter, fraction * fraction * end, bottom, top);
                    float x = left + (right - left) * fraction;
                    if (i == 0) curve.moveTo(x, y);
                    else curve.lineTo(x, y);
                }
                drawnPatch = patch;
                drawnWidth = getWidth();
                drawnHeight = getHeight();
            }
            paint.setColor(ACCENT);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            canvas.drawPath(curve, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(DIM);
            paint.setTextSize(dp(12));
            String title = filter ? "FILTER CUTOFF" : "AMPLITUDE";
            canvas.drawText(title, left, dp(17), paint);
            if (filter && cutoffStatus != RoutModulation.Status.UNMAPPED) {
                String readout = cutoffStatus.label;
                if (cutoffStatus == RoutModulation.Status.LIVE) {
                    paint.setColor(PanelStyle.MODULATION);
                    float y = bottom - cutoffModulation * (bottom - top);
                    canvas.drawLine(left, y, right, y, paint);
                    readout += "  " + Math.round(RoutModulation.cutoffHz(cutoffModulation)) + " HZ";
                }
                canvas.drawText(readout, right - paint.measureText(readout), dp(17), paint);
                paint.setColor(DIM);
            }
            String duration = Math.round(end) + " ms";
            canvas.drawText(duration, right - paint.measureText(duration), getHeight() - dp(4), paint);

            double strike = Math.max(auditionTime, lastStrike());
            float age = (float) (SystemClock.uptimeMillis() - strike);
            if (strike > 0 && age >= 0 && age < end) {
                float x = left + (right - left) * (float) Math.sqrt(age / end);
                float y = plotY(patch, filter, age, bottom, top);
                canvas.drawLine(x, top, x, bottom, paint);
                paint.setColor(ACCENT);
                canvas.drawCircle(x, y, dp(4), paint);
                postInvalidateOnAnimation();
            }
        }

        void updateHit() {
            double hit = lastStrike();
            if (lastHit == hit) return;
            lastHit = hit;
            invalidate();
        }

        private float plotY(RoutDrumPatch patch, boolean filter, float ms, float bottom, float top) {
            float level;
            if (filter) level = (float) (Math.log(patch.sweptCutoff(ms) / 40f) / Math.log(500));
            else if (patch.ampAdsr) level = patch.amp.level(ms);
            else level = (float) (patch.amp.attackLevel(ms / patch.attack) * Math.exp(-4.60517 * ms / patch.decay));
            return bottom - level * (bottom - top);
        }
    }

    void refreshClip(long now) {
        RoutDrumPatch value = owner.parameterClips().soundPatch(melodic(), pad, patch(), now);
        if (value != renderedPatch) {
            renderedPatch = value;
            for (Field field : fields) field.refreshValue();
            if (plot != null) plot.invalidate();
        }
        if (plot != null) plot.updateHit();
    }

    private int dp(int value) { return PanelStyle.dp(owner, value); }

    private TextView text(String label, int size, int color) {
        TextView view = new TextView(owner);
        PanelStyle.menuText(view, true, false);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setText(label);
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setSingleLine();
        return view;
    }

    private LinearLayout row(LinearLayout parent, int height) {
        LinearLayout row = new LinearLayout(owner);
        row.setBaselineAligned(false);
        row.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(row, new LayoutParams(-1, height));
        return row;
    }

    private Button button(LinearLayout parent, String label, Runnable action) {
        Button button = new Button(owner);
        PanelStyle.menuButton(button, true, false);
        button.setText(label);
        button.setOnClickListener(view -> action.run());
        LayoutParams layout = new LayoutParams(0, -1, 1);
        if (parent.getChildCount() > 0) layout.leftMargin = dp(5);
        parent.addView(button, layout);
        return button;
    }
}
