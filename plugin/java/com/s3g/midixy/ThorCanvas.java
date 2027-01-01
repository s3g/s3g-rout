package com.s3g.midixy;

import java.util.Arrays;
import org.graalvm.nativeimage.c.type.CFloatPointer;

/** Display list for the Thor drawing routines. Units are screen-local dp. */
final class ThorCanvas {
  static final class Typeface {
    static final Typeface MONOSPACE = new Typeface();
  }
  static final class PanelStyle {
    static int dp(Context context,int value) {return value;}
    static Typeface regular(Context c) { return Typeface.MONOSPACE; }
    static final int PANEL = 0xff1d231e, PERC_STRIKE = 0xffe6eceb,
                     SAMPLE_STRIKE = 0xffcfadeb, ACCENT = 0xffd8f1a6,
                     DIM = 0xffa4b1a5, LINE = 0xff3a453b, TEXT = 0xffeaf0e5;
  }
  static class Shader {
    enum TileMode { CLAMP }
  }
  static final class RadialGradient extends Shader {
    final float x, y, r;
    final int[] colors;
    final float[] stops;
    RadialGradient(float x, float y, float r, int[] colors, float[] stops,
                   TileMode mode) {
      this.x = x;
      this.y = y;
      this.r = r;
      this.colors = colors;
      this.stops = stops;
    }
  }
  static final class Paint {
    enum Style { FILL, STROKE }
    enum Align { LEFT, CENTER, RIGHT }
    enum Cap { ROUND }
    enum Join { ROUND }
    static final int ANTI_ALIAS_FLAG = 1;
    int color = 0xff000000;
    float width = 1, size = 12;
    Style style = Style.FILL;
    Align align = Align.LEFT;
    RadialGradient gradient;
    Paint() {}
    Paint(int flags) {}
    void setColor(int c) { color = c; }
    void setStyle(Style s) { style = s; }
    void setStrokeWidth(float w) { width = w; }
    void setShader(RadialGradient g) { gradient = g; }
    void setTextSize(float s) { size = s; }
    void setAlpha(int a) { color = (color & 0xffffff) | (a << 24); }
    float measureText(String text) { return text.length() * size * .6f; }
    void setTextAlign(Align a) { align = a; }
    boolean round;
    void setStrokeCap(Cap c) { round = c == Cap.ROUND; }
    void setStrokeJoin(Join j) {}
    void setTypeface(Typeface f) {}
    float ascent() { return -.80f * size; }
    float descent() { return .20f * size; }
  }
  static final class Path {
    enum Direction { CW, CCW }
    float[] data = new float[64];
    int n;
    void add(float x) {
      if (n == data.length)
        data = Arrays.copyOf(data, n * 2);
      data[n++] = x;
    }
    void reset() { n = 0; }
    void rewind() { n = 0; }
    boolean isEmpty() { return n == 0; }
    void moveTo(float x, float y) {
      add(1);
      add(x);
      add(y);
    }
    void lineTo(float x, float y) {
      add(2);
      add(x);
      add(y);
    }
    void close() { add(3); }
    void addCircle(float x, float y, float r, Direction d) {
      add(4);
      add(x);
      add(y);
      add(r);
    }
  }
  static final class Context {}
  static final class Resources {
    Resources getDisplayMetrics() { return this; }
    final float density = 1;
  }
  static class View {
    final Resources resources = new Resources();
    int w, h;
    long drawTime;
    final Context context;
    View(Context context) {this.context=context;}
    Context getContext() {return context;}
    Resources getResources() { return resources; }
    int getWidth() { return w; }
    int getHeight() { return h; }
    void size(int x, int y) {
      if (x != w || y != h) {
        int a = w, b = h;
        w = x;
        h = y;
        onSizeChanged(x, y, a, b);
      }
    }
    void setContentDescription(String text) {}
    void invalidate() {}
    boolean performClick() { return true; }
    Runnable scheduled;
    long scheduledAt;
    void postDelayed(Runnable callback, long delay) {
      scheduled = callback;
      scheduledAt = drawTime + delay;
    }
    void removeCallbacks(Runnable callback) {
      if (scheduled == callback)
        scheduled = null;
    }
    void advanceFrame(long time) {
      drawTime = time;
      if (scheduled != null && time >= scheduledAt) {
        Runnable next = scheduled;
        scheduled = null;
        next.run();
      }
    }
    protected void onDetachedFromWindow() {}
    void postInvalidateOnAnimation() {}
    View getParent() { return this; }
    void requestDisallowInterceptTouchEvent(boolean capture) {}
    protected void onSizeChanged(int x, int y, int oldX, int oldY) {}
    protected void onDraw(Canvas c) {}
    public boolean onTouchEvent(MotionEvent e) { return false; }
  }
  static final class ViewConfiguration {
    static ViewConfiguration get(Context c) { return new ViewConfiguration(); }
    int getScaledTouchSlop() { return 8; }
    static int getLongPressTimeout() { return 500; }
  }
  static final class MotionEvent {
    static final int ACTION_DOWN = 0, ACTION_MOVE = 2, ACTION_UP = 1,
                     ACTION_CANCEL = 3, ACTION_POINTER_DOWN = 5,
                     ACTION_POINTER_UP = 6;
    final int action, pointer;
    final float x, y;
    final long time;
    MotionEvent(int action, float x, float y, long time) {
      // Ring moves are sparse: each update describes just the changed contact.
      this.pointer = action >>> 8;
      this.action = action & 255;
      this.x = x;
      this.y = y;
      this.time = time;
    }
    int getActionMasked() { return action; }
    int getActionIndex() { return 0; }
    int getPointerId(int i) { return pointer; }
    int getPointerCount() { return 1; }
    int findPointerIndex(int id) { return id == pointer ? 0 : -1; }
    float getX() { return x; }
    float getY() { return y; }
    float getX(int i) { return x; }
    float getY(int i) { return y; }
    long getEventTime() { return time; }
  }
  static final class Canvas {
    static final int START = 49152;
    final CFloatPointer out;
    final int cap;
    int pos = START + 1;
    Canvas(CFloatPointer out, int cap) {
      this.out = out;
      this.cap = cap;
    }
    void put(float v) {
      if (pos >= cap)
        throw new IllegalStateException("Thor display capacity");
      out.write(pos++, v);
    }
    void color(int c) {
      put(c >>> 16);
      put(c & 65535);
    }
    void paint(Paint p) {
      color(p.color);
      put(p.style == Paint.Style.FILL ? 0 : p.width);
    }
    void path(Path p) {
      put(p.n);
      for (int i = 0; i < p.n; i++)
        put(p.data[i]);
    }
    void drawColor(int c) {
      put(1);
      color(c);
    }
    void drawRect(float l, float t, float r, float b, Paint p) {
      put(2);
      paint(p);
      put(l);
      put(t);
      put(r);
      put(b);
    }
    void drawLine(float x, float y, float xx, float yy, Paint p) {
      put(p.round ? 13 : 3);
      paint(p);
      put(p.width);
      put(x);
      put(y);
      put(xx);
      put(yy);
    }
    void drawCircle(float x, float y, float r, Paint p) {
      if (p.gradient != null) {
        RadialGradient g = p.gradient;
        put(10);
        put(g.x);
        put(g.y);
        put(g.r);
        put(g.colors.length);
        for (int i = 0; i < g.colors.length; i++) {
          put(g.stops[i]);
          color(g.colors[i]);
        }
        return;
      }
      put(4);
      paint(p);
      put(x);
      put(y);
      put(r);
    }
    void drawPath(Path p, Paint ink) {
      put(5);
      paint(ink);
      path(p);
    }
    void drawText(String s, float x, float y, Paint p) {
      put(6);
      color(p.color);
      put(p.size);
      put(p.align.ordinal());
      put(x);
      put(y);
      put(s.length());
      for (int i = 0; i < s.length(); i++)
        put(s.charAt(i));
    }
    void clipRect(float l, float t, float r, float b) {
      put(12);
      put(l);
      put(t);
      put(r);
      put(b);
    }
    void save() { put(7); }
    void restore() { put(8); }
    void clipPath(Path p) {
      put(9);
      path(p);
    }
    void drawArc(float l, float t, float r, float b, float start, float sweep,
                 boolean center, Paint p) {
      put(11);
      paint(p);
      put(l);
      put(t);
      put(r);
      put(b);
      put(start);
      put(sweep);
    }
    void finish() { out.write(START, pos); }
  }
}
