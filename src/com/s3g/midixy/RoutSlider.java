package com.s3g.midixy;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.Gravity;
import android.widget.SeekBar;

/** ROUT slider styled to match the narrow vertical handles used by s3g NOUT. */
final class RoutSlider extends SeekBar {
    private static final int ACTIVE = 0xff8ee6ce;

    RoutSlider(Context context) {
        super(context);
        boolean thor = context instanceof GestureActivity
                && ((GestureActivity) context).thorBuild();
        int trackHeight = pixels(2);
        ColorStateList rail = colors(thor ? PanelStyle.LINE : 0xff4b6266, thor ? PanelStyle.PANEL : 0xff2b3d40);
        ColorStateList value = colors(thor ? PanelStyle.ACCENT : ACTIVE, 0xff698584);
        LayerDrawable track = new LayerDrawable(new Drawable[] {
                rectangle(-1, trackHeight, rail),
                new ClipDrawable(rectangle(-1, trackHeight, value),
                        Gravity.START, ClipDrawable.HORIZONTAL)
        });
        track.setId(0, android.R.id.background);
        track.setId(1, android.R.id.progress);
        for (int layer = 0; layer < 2; layer++) {
            track.setLayerHeight(layer, trackHeight);
            track.setLayerGravity(layer, Gravity.CENTER_VERTICAL | Gravity.FILL_HORIZONTAL);
        }
        setProgressTintList(null);
        setProgressBackgroundTintList(null);
        setProgressDrawable(track);
        setThumbTintList(null);
        setThumb(rectangle(pixels(thor ? 4 : 3), pixels(thor ? 19 : 20), value));
        setSplitTrack(false);
    }

    private int pixels(int dp) {
        return Math.max(1, Math.round(dp * getResources().getDisplayMetrics().density));
    }

    private static ColorStateList colors(int enabled, int disabled) {
        return new ColorStateList(new int[][] {{-android.R.attr.state_enabled}, {}},
                new int[] {disabled, enabled});
    }

    private static GradientDrawable rectangle(int width, int height, ColorStateList color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setSize(width, height);
        shape.setColor(color);
        return shape;
    }
}
