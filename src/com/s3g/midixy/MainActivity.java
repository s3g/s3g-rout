package com.s3g.midixy;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.midi.MidiDevice;
import android.media.midi.MidiDeviceInfo;
import android.media.midi.MidiInputPort;
import android.media.midi.MidiManager;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import java.io.IOException;

public final class MainActivity extends Activity {
    private static final String TAG = "S3GMidiXY";

    private final Handler mainHandler = new Handler();
    private MidiManager midiManager;
    private MidiDevice midiDevice;
    private MidiInputPort midiOutput;
    private PadView padView;
    private String midiStatus = "LOOKING FOR USB MIDI";
    private boolean midiConnected;
    private boolean runDiagnosticOnConnect;
    private long sentMessages;

    private final MidiManager.DeviceCallback deviceCallback =
            new MidiManager.DeviceCallback() {
                @Override
                public void onDeviceAdded(MidiDeviceInfo device) {
                    if (isPeripheralPort(device)) {
                        connectTo(device);
                    }
                }

                @Override
                public void onDeviceRemoved(MidiDeviceInfo device) {
                    if (midiDevice != null && midiDevice.getInfo().getId() == device.getId()) {
                        closeMidi("USB MIDI DISCONNECTED");
                        scanForMidi();
                    }
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        enterImmersiveMode();
        runDiagnosticOnConnect = getIntent().getBooleanExtra("midi_test", false);

        midiManager = (MidiManager) getSystemService(Context.MIDI_SERVICE);
        padView = new PadView(this);
        setContentView(padView);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (midiManager != null) {
            midiManager.registerDeviceCallback(deviceCallback, mainHandler);
            scanForMidi();
        } else {
            setMidiStatus("ANDROID MIDI SERVICE UNAVAILABLE", false);
        }
    }

    @Override
    protected void onStop() {
        if (midiManager != null) {
            midiManager.unregisterDeviceCallback(deviceCallback);
        }
        closeMidi("USB MIDI PAUSED");
        super.onStop();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            enterImmersiveMode();
        }
    }

    private void enterImmersiveMode() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    private void scanForMidi() {
        if (midiManager == null || midiOutput != null) {
            return;
        }
        MidiDeviceInfo[] devices = midiManager.getDevices();
        for (MidiDeviceInfo device : devices) {
            if (isPeripheralPort(device)) {
                connectTo(device);
                return;
            }
        }
        setMidiStatus("CONNECT USB HOST • MIDI MODE", false);
    }

    private boolean isPeripheralPort(MidiDeviceInfo info) {
        if (info == null || info.getInputPortCount() < 1) {
            return false;
        }
        Bundle properties = info.getProperties();
        String name = properties.getString(MidiDeviceInfo.PROPERTY_NAME, "");
        String product = properties.getString(MidiDeviceInfo.PROPERTY_PRODUCT, "");
        return info.getType() == MidiDeviceInfo.TYPE_USB
                || name.contains("USB Peripheral Port")
                || product.contains("USB Peripheral Port");
    }

    private void connectTo(final MidiDeviceInfo info) {
        if (midiManager == null || midiOutput != null) {
            return;
        }
        setMidiStatus("OPENING USB MIDI", false);
        midiManager.openDevice(info, device -> {
            if (device == null) {
                setMidiStatus("USB MIDI OPEN FAILED", false);
                return;
            }
            closeMidi(null);
            MidiInputPort port = device.openInputPort(0);
            if (port == null) {
                try {
                    device.close();
                } catch (IOException ignored) {
                }
                setMidiStatus("USB MIDI OUTPUT UNAVAILABLE", false);
                return;
            }
            midiDevice = device;
            midiOutput = port;
            sentMessages = 0;
            setMidiStatus("USB MIDI READY • CH 1", true);
            Log.i(TAG, "Opened Android USB Peripheral Port input 0");

            if (runDiagnosticOnConnect) {
                runDiagnosticOnConnect = false;
                mainHandler.postDelayed(() -> {
                    if (midiOutput == port) {
                        Log.i(TAG, "Sending diagnostic sequence on CC 119");
                        sendController(119, 1);
                        sendController(119, 64);
                        sendController(119, 127);
                    }
                }, 500);
            }
        }, mainHandler);
    }

    private void closeMidi(String nextStatus) {
        if (midiOutput != null) {
            try {
                midiOutput.close();
            } catch (IOException ignored) {
            }
            midiOutput = null;
        }
        if (midiDevice != null) {
            try {
                midiDevice.close();
            } catch (IOException ignored) {
            }
            midiDevice = null;
        }
        if (nextStatus != null) {
            setMidiStatus(nextStatus, false);
        }
    }

    private void setMidiStatus(String status, boolean connected) {
        midiStatus = status;
        midiConnected = connected;
        if (padView != null) {
            padView.postInvalidate();
        }
    }

    private void sendController(int controller, int value) {
        MidiInputPort output = midiOutput;
        if (output == null) {
            return;
        }
        byte[] message = new byte[] {
                (byte) 0xB0,
                (byte) (controller & 0x7F),
                (byte) (value & 0x7F)
        };
        try {
            output.send(message, 0, message.length, System.nanoTime());
            sentMessages++;
            Log.d(TAG, "TX B0 " + hex(controller) + " " + hex(value)
                    + " (CC " + controller + " = " + value + ")");
            if (padView != null) {
                padView.postInvalidate();
            }
        } catch (IOException error) {
            Log.e(TAG, "USB MIDI send failed", error);
            closeMidi("USB MIDI SEND ERROR");
            scanForMidi();
        }
    }

    private static String hex(int value) {
        String text = Integer.toHexString(value & 0x7F).toUpperCase();
        return text.length() < 2 ? "0" + text : text;
    }

    private static final class Pad {
        final int xController;
        final int yController;
        final int color;
        final RectF bounds = new RectF();
        int x = 64;
        int y = 64;
        int pointerId = -1;

        Pad(int xController, int yController, int color) {
            this.xController = xController;
            this.yController = yController;
            this.color = color;
        }
    }

    private final class PadView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Pad[] pads = new Pad[] {
                new Pad(16, 17, Color.rgb(72, 205, 255)),
                new Pad(18, 19, Color.rgb(255, 95, 170)),
                new Pad(20, 21, Color.rgb(126, 238, 136)),
                new Pad(22, 23, Color.rgb(255, 188, 82))
        };
        private float density;
        private float headerHeight;

        PadView(Context context) {
            super(context);
            density = getResources().getDisplayMetrics().density;
            setBackgroundColor(Color.rgb(8, 11, 17));
            setFocusable(true);
        }

        @Override
        protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            headerHeight = Math.max(74f * density, height * 0.085f);
            float outer = 18f * density;
            float gap = 14f * density;
            float usableWidth = width - outer * 2f;
            float usableHeight = height - headerHeight - outer;
            float padWidth = (usableWidth - gap) * 0.5f;
            float padHeight = (usableHeight - gap) * 0.5f;

            for (int index = 0; index < pads.length; ++index) {
                int column = index & 1;
                int row = index >> 1;
                float left = outer + column * (padWidth + gap);
                float top = headerHeight + row * (padHeight + gap);
                pads[index].bounds.set(left, top, left + padWidth, top + padHeight);
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            drawHeader(canvas);
            for (int index = 0; index < pads.length; ++index) {
                drawPad(canvas, pads[index], index + 1);
            }
        }

        private void drawHeader(Canvas canvas) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.rgb(13, 18, 28));
            canvas.drawRect(0f, 0f, getWidth(), headerHeight, paint);

            paint.setTypeface(android.graphics.Typeface.create("sans-serif-medium",
                    android.graphics.Typeface.NORMAL));
            paint.setTextSize(24f * density);
            paint.setColor(Color.WHITE);
            canvas.drawText("s3g  •  MIDI XY FOUR", 22f * density,
                    headerHeight * 0.58f, paint);

            paint.setTypeface(android.graphics.Typeface.create("sans-serif",
                    android.graphics.Typeface.NORMAL));
            paint.setTextSize(14f * density);
            paint.setColor(midiConnected ? Color.rgb(100, 255, 170)
                    : Color.rgb(255, 190, 95));
            paint.setTextAlign(Paint.Align.RIGHT);
            String displayStatus = midiStatus;
            if (midiConnected) {
                displayStatus += " • TX " + sentMessages;
            }
            canvas.drawText(displayStatus, getWidth() - 22f * density,
                    headerHeight * 0.56f, paint);
            paint.setTextAlign(Paint.Align.LEFT);
        }

        private void drawPad(Canvas canvas, Pad pad, int number) {
            float radius = 14f * density;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.rgb(18, 24, 35));
            canvas.drawRoundRect(pad.bounds, radius, radius, paint);

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth((pad.pointerId >= 0 ? 4f : 2f) * density);
            paint.setColor(withAlpha(pad.color, pad.pointerId >= 0 ? 255 : 145));
            canvas.drawRoundRect(pad.bounds, radius, radius, paint);

            float cursorX = pad.bounds.left + (pad.x / 127f) * pad.bounds.width();
            float cursorY = pad.bounds.bottom - (pad.y / 127f) * pad.bounds.height();
            paint.setStrokeWidth(1f * density);
            paint.setColor(withAlpha(pad.color, 75));
            canvas.drawLine(cursorX, pad.bounds.top, cursorX, pad.bounds.bottom, paint);
            canvas.drawLine(pad.bounds.left, cursorY, pad.bounds.right, cursorY, paint);

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(withAlpha(pad.color, 45));
            canvas.drawCircle(cursorX, cursorY, 34f * density, paint);
            paint.setColor(pad.color);
            canvas.drawCircle(cursorX, cursorY, 10f * density, paint);

            paint.setTypeface(android.graphics.Typeface.create("sans-serif-medium",
                    android.graphics.Typeface.NORMAL));
            paint.setTextSize(18f * density);
            paint.setColor(Color.WHITE);
            canvas.drawText("PAD " + number, pad.bounds.left + 18f * density,
                    pad.bounds.top + 32f * density, paint);

            paint.setTypeface(android.graphics.Typeface.create("monospace",
                    android.graphics.Typeface.NORMAL));
            paint.setTextSize(14f * density);
            paint.setColor(withAlpha(Color.WHITE, 175));
            canvas.drawText("X  CC " + pad.xController + "   " + valueString(pad.x),
                    pad.bounds.left + 18f * density,
                    pad.bounds.bottom - 42f * density, paint);
            canvas.drawText("Y  CC " + pad.yController + "   " + valueString(pad.y),
                    pad.bounds.left + 18f * density,
                    pad.bounds.bottom - 18f * density, paint);
        }

        private String valueString(int value) {
            if (value < 10) return "  " + value;
            if (value < 100) return " " + value;
            return Integer.toString(value);
        }

        private int withAlpha(int color, int alpha) {
            return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            int actionIndex = event.getActionIndex();

            if (action == MotionEvent.ACTION_DOWN
                    || action == MotionEvent.ACTION_POINTER_DOWN) {
                int pointerId = event.getPointerId(actionIndex);
                Pad pad = padAt(event.getX(actionIndex), event.getY(actionIndex));
                if (pad != null && pad.pointerId < 0) {
                    pad.pointerId = pointerId;
                    updatePad(pad, event.getX(actionIndex), event.getY(actionIndex), true);
                }
            } else if (action == MotionEvent.ACTION_MOVE) {
                for (int index = 0; index < event.getPointerCount(); ++index) {
                    Pad pad = padForPointer(event.getPointerId(index));
                    if (pad != null) {
                        updatePad(pad, event.getX(index), event.getY(index), false);
                    }
                }
            } else if (action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_POINTER_UP) {
                Pad pad = padForPointer(event.getPointerId(actionIndex));
                if (pad != null) {
                    updatePad(pad, event.getX(actionIndex), event.getY(actionIndex), false);
                    pad.pointerId = -1;
                    invalidate();
                }
            } else if (action == MotionEvent.ACTION_CANCEL) {
                for (Pad pad : pads) {
                    pad.pointerId = -1;
                }
                invalidate();
            }
            return true;
        }

        private Pad padAt(float x, float y) {
            for (Pad pad : pads) {
                if (pad.bounds.contains(x, y)) {
                    return pad;
                }
            }
            return null;
        }

        private Pad padForPointer(int pointerId) {
            for (Pad pad : pads) {
                if (pad.pointerId == pointerId) {
                    return pad;
                }
            }
            return null;
        }

        private void updatePad(Pad pad, float rawX, float rawY, boolean force) {
            float clampedX = Math.max(pad.bounds.left, Math.min(pad.bounds.right, rawX));
            float clampedY = Math.max(pad.bounds.top, Math.min(pad.bounds.bottom, rawY));
            int nextX = Math.round(127f * (clampedX - pad.bounds.left) / pad.bounds.width());
            int nextY = Math.round(127f * (pad.bounds.bottom - clampedY) / pad.bounds.height());

            if (force || nextX != pad.x) {
                pad.x = nextX;
                sendController(pad.xController, nextX);
            }
            if (force || nextY != pad.y) {
                pad.y = nextY;
                sendController(pad.yController, nextY);
            }
            invalidate();
        }
    }
}
