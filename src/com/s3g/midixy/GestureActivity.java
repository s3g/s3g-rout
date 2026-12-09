package com.s3g.midixy;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.hardware.display.DisplayManager;
import android.media.midi.MidiDevice;
import android.media.midi.MidiDeviceInfo;
import android.media.midi.MidiInputPort;
import android.media.midi.MidiManager;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Choreographer;
import android.view.Display;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class GestureActivity extends Activity {
    private static final String TAG = "S3GROUT";
    private static final int STICK_SCRUB_POINTER = Integer.MAX_VALUE;
    private static final int CHOOSE_ROUT_FOLDER = 420, OPEN_ROUT_PROJECT = 421;
    private static final int FOLDER_ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
    private static final String PROJECT_TREE = "projectTree", PROJECT_FOLDER = "projectFolder";
    private static final ExecutorService SCENE_FILES = Executors.newSingleThreadExecutor();
    private static final int BACKGROUND = 0xff11171a;
    private static final int SURFACE = 0xff171f23;
    private static final int CONTROL_PANEL = 0xff1d282c;
    private static final int SURFACE_EDGE = 0xff344549;
    private static final int TRANSPORT_ACTIVE = 0xff243339;
    private static final int INK = 0xffeef2e7;
    private static final int MUTED = 0xffa5b6b6;
    private static final int RECORD = 0xffffa89b;
    private static final int MAX_PATH_POINTS = 12;
    private static final int MIDI_MONITOR_LINES = 4;
    private static final int CONTROL_PANEL_GAP_DP = 6;
    private static final int THOR_LANES = 0, THOR_GROUPS = 1, THOR_CREATE = 2, THOR_SETUP = 3;
    private static final int THOR_PAGE_COUNT = 4;
    private static final int THOR_LANE_GAP_DP = 4, THOR_BUTTON_HEIGHT_DP = 42;
    private static final int EDIT_PATH = 0, EDIT_ROTATE = 1, EDIT_XY = 2;
    private static final int[] COLORS = {
            0xff8ee6ce, 0xffffa89b, 0xffbec5ff, 0xffeac582, 0xffb9dc8a, 0xff9ad6ff
    };

    private GestureEngine engine;
    private GestureEngine[] banks;
    private int activeBank;
    private final int[] bankSelections = new int[GestureEngine.MIDI_BANKS];
    private final byte[] midiBytes = new byte[GestureEngine.MIDI_BUFFER_BYTES];
    private GestureMidiMap midiMap;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Button[] laneButtons = new Button[GestureEngine.LANES];
    private final LaneTile[] laneTiles = new LaneTile[GestureEngine.LANES];
    private final Runnable retry = this::scanMidi;
    private final Choreographer.FrameCallback frame = this::onFrame;
    private MidiManager midiManager;
    private MidiDevice midiDevice;
    private MidiInputPort midiPort;
    private SurfaceView surface;
    private GestureRingsView rings;
    private GestureSpaceView space;
    private Button fieldTab, ringsTab, spaceTab;
    private LinearLayout header, captureRow, captureActions;
    private boolean ringsMode, spaceMode;
    private TextView connection;
    private TextView touchReadout;
    private Button captureButton, captureModeButton;
    private Button clearAllButton;
    private Button rotateButton;
    private Button directionButton, seamButton, normalizeZButton, takeoverButton;
    private Button controlsDirectionButton, translationDirectionButton;
    private Button clearPathButton;
    private Button controlsButton, clearControlsButton;
    private Button translationButton, clearTranslationButton;
    private TextView speedLabel, controlsSpeedLabel, translationSpeedLabel;
    private TextView gainLabel, scaleLabel, angleLabel;
    private SeekBar speedBar, controlsSpeedBar, translationSpeedBar;
    private SeekBar gainBar, scaleBar, angleBar;
    private View inspector;
    private Button groupButton, clearGroupButton;
    private View pathActions;
    private View pathToolbar;
    private final Button[] groupTabs = new Button[GestureEngine.GROUPS];
    private RoutLoopTimeline groupShapeTimeline, groupXyTimeline;
    private View groupTransport;
    private Button groupMotionButton, clearGroupMotionButton, groupDirectionButton;
    private TextView groupRateLabel;
    private SeekBar groupRateBar;
    private LinearLayout groupMotionPage, groupBlendPage;
    private Button groupBlendToggle, blendFromButton, blendToButton;
    private TextView blendLabel, blendOutputLabel;
    private SeekBar blendBar;
    private boolean groupBlendVisible;
    private boolean grouping;
    private final Random seeds = new Random();
    private final ArrayList<GestureEngine.Sample> pathPoints = new ArrayList<>();
    private View randomPathPanel;
    private Button makePathButton, pathDurationButton, pathSeedButton;
    private TextView pathWanderLabel;
    private boolean buildingRandomPath;
    private int pathDuration = 4000, pathSeed = 1;
    private float pathWander = .4f;
    private View monitorPanel;
    private TextView monitorReadout, monitorCount;
    private final ArrayDeque<Integer> monitorMessages = new ArrayDeque<>(MIDI_MONITOR_LINES);
    private boolean monitorOpen, monitorPaused, monitorRenderQueued;
    private long monitorSent;
    private long lastMonitorRender;
    private RoutSceneLibrary scenes;
    private boolean sceneWorkPending;
    private int selection = -1;
    private int takeoverLane = -1;
    private boolean analysisEnabled;
    private boolean started;
    private boolean capture;
    private boolean captureControls;
    private boolean scaleTracking, angleTracking;
    private boolean captureLaneSliders, laneSliderCanceled;
    private GestureEngine.Lane sliderLane;
    private boolean framePending;
    private boolean opening, midiDeviceAvailable, midiSwitchPending;
    private RoutUsbMidi usbMidiSwitch;
    private Button enableUsbMidiButton;
    private final Runnable midiSwitchExpired = () -> {
        midiSwitchPending = false;
        refreshUsbMidiButton();
        if (started && midiPort == null) toast("USB MIDI port did not appear. Check the USB data cable.");
    };
    private int connectionGeneration;
    private int zFullScale;
    private long lastReadout;
    private int reportedDevice = Integer.MIN_VALUE;
    private DisplayManager thorDisplays;
    private RoutThorPresentation thorPresentation;
    private View thorControls;
    private RoutController controller;
    private GestureEngine.Lane scrubLane, offsetLane;
    private float scrubStick, rightStickX, rightStickY;
    private long lastStickFrame;
    private final boolean[][] pausedLanes = new boolean[GestureEngine.MIDI_BANKS][GestureEngine.LANES];
    private Button videoModeButton, videoButton;
    private boolean videoBoth, videoFinishing;
    private RoutVideo video;
    private RoutWebShare webShare;
    private AlertDialog webDialog;
    private int webRequest;
    private boolean webStarting;
    private final LinearLayout[] thorPages = new LinearLayout[THOR_PAGE_COUNT];
    private final Button[] thorPageButtons = new Button[THOR_PAGE_COUNT];
    private final Button[] bankOptions = new Button[GestureEngine.MIDI_BANKS];
    private Button bankButton;
    private View bankPicker;
    private boolean bankPickerVisible;
    private final View[] thorEditPages = new View[3];
    private final Button[] thorEditButtons = new Button[3];
    private final RoutLoopTimeline[] loopTimelines = new RoutLoopTimeline[3];
    private TextView thorEditEmpty;
    private int activeThorPage;
    private int activeThorEditPage;

    private final DisplayManager.DisplayListener thorDisplayListener =
            new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int displayId) { showThorPresentation(); }
        @Override public void onDisplayChanged(int displayId) {
            if (thorPresentation == null) showThorPresentation();
        }
        @Override public void onDisplayRemoved(int displayId) {
            if (thorPresentation != null
                    && thorPresentation.getDisplay().getDisplayId() == displayId) {
                stopThorPresentation();
            }
        }
    };

    private final MidiManager.DeviceCallback deviceCallback = new MidiManager.DeviceCallback() {
        @Override public void onDeviceAdded(MidiDeviceInfo device) {
            scanMidi();
        }

        @Override public void onDeviceRemoved(MidiDeviceInfo device) {
            if (midiDevice != null && midiDevice.getInfo().getId() == device.getId()) {
                closeMidi();
                scanMidi();
            }
        }
    };

    @Override protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        zFullScale = getPreferences(MODE_PRIVATE).getInt("zFullScalePx", 40);
        analysisEnabled = getPreferences(MODE_PRIVATE).getBoolean("spatialMidi", false);
        midiMap = GestureMidiMap.fromPreference(
                getPreferences(MODE_PRIVATE).getBoolean("midiPaired", true),
                getPreferences(MODE_PRIVATE).getString("midiCc7", null));
        banks = new GestureEngine[thorBuild() ? GestureEngine.MIDI_BANKS : 1];
        for (int i = 0; i < banks.length; i++) banks[i] = new GestureEngine(i);
        engine = banks[0];
        Arrays.fill(bankSelections, -1);
        updateMidiRouting(midiMap, analysisEnabled);
        scenes = new RoutSceneLibrary(getFilesDir());
        midiManager = (MidiManager) getSystemService(MIDI_SERVICE);
        if (thorBuild()) {
            thorDisplays = getSystemService(DisplayManager.class);
            usbMidiSwitch = ShizukuUsbMidi.create(this, handler);
        }
        buildInterface();
        if (!thorBuild()) {
            int orientation = getPreferences(MODE_PRIVATE).getInt("orientation",
                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
            if (orientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
                setRequestedOrientation(orientation);
            }
        }
        immersive();
    }

    boolean thorBuild() { return "com.s3g.rout.thor".equals(getPackageName()); }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        stopVideo();
        if (ringsMode) {
            long now = SystemClock.uptimeMillis();
            rings.releaseAll(now);
            flushMidi(now);
        }
        updateRotateLabel();
        layoutCaptureActions();
        immersive();
    }

    private void updateRotateLabel() {
        boolean wide = getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
        rotateButton.setText(wide ? "Portrait" : "Landscape");
    }

    private void rotateScreen() {
        boolean wide = getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
        int orientation = wide ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
        getPreferences(MODE_PRIVATE).edit().putInt("orientation", orientation).apply();
        setRequestedOrientation(orientation);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) immersive();
    }

    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        if (thorDisplays != null) {
            thorDisplays.registerDisplayListener(thorDisplayListener, handler);
            showThorPresentation();
        }
        if (midiManager != null) midiManager.registerDeviceCallback(deviceCallback, handler);
        scanMidi();
        refreshEditor();
    }

    @Override protected void onStop() {
        stopVideo();
        stopWebShare();
        if (controller != null) controller.reset();
        long now = SystemClock.uptimeMillis();
        for (GestureEngine bank : banks) bank.pause(now);
        takeoverLane = -1;
        flushMidi(now);
        started = false;
        handler.removeCallbacks(retry);
        Choreographer.getInstance().removeFrameCallback(frame);
        framePending = false;
        if (midiManager != null) midiManager.unregisterDeviceCallback(deviceCallback);
        if (thorDisplays != null) {
            thorDisplays.unregisterDisplayListener(thorDisplayListener);
            stopThorPresentation();
        }
        closeMidi();
        refreshLanes();
        super.onStop();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(midiSwitchExpired);
        if (usbMidiSwitch != null) usbMidiSwitch.close();
        super.onDestroy();
    }

    private void scanMidi() {
        if (!started || midiPort != null || opening) return;
        if (midiManager == null) {
            connection.setText("Android MIDI unavailable");
            return;
        }
        MidiDeviceInfo candidate = null;
        for (MidiDeviceInfo info : midiManager.getDevices()) {
            Bundle props = info.getProperties();
            String target = props.getString(MidiDeviceInfo.PROPERTY_NAME, "") + " "
                    + props.getString(MidiDeviceInfo.PROPERTY_PRODUCT, "");
            if (info.getInputPortCount() == 0) continue;
            if (target.contains("USB Peripheral Port")) {
                candidate = info;
                break;
            }
            if (candidate == null && info.getType() == MidiDeviceInfo.TYPE_USB) candidate = info;
        }
        midiDeviceAvailable = candidate != null;
        refreshUsbMidiButton();
        if (candidate != null) {
            opening = true;
            int generation = connectionGeneration;
            connection.setText("Opening USB MIDI…");
            midiManager.openDevice(candidate, device -> finishOpen(generation, device), handler);
            return;
        }
        connection.setText(midiSwitchPending ? "Waiting for USB MIDI port"
                : thorBuild() ? "USB MIDI disconnected" : "Connect USB MIDI or enable MIDI USB mode");
        scheduleRetry();
    }

    private void finishOpen(int generation, MidiDevice device) {
        if (!started || generation != connectionGeneration) {
            closeQuietly(device);
            return;
        }
        opening = false;
        MidiInputPort port = device == null ? null : device.openInputPort(0);
        if (port == null) {
            closeQuietly(device);
            connection.setText("Waiting for USB MIDI port");
            scheduleRetry();
            return;
        }
        midiDevice = device;
        midiPort = port;
        if (midiSwitchPending) {
            midiSwitchPending = false;
            handler.removeCallbacks(midiSwitchExpired);
            if (usbMidiSwitch != null) usbMidiSwitch.close();
        }
        refreshUsbMidiButton();
        for (GestureEngine bank : banks) bank.resetMidi();
        showMidiConnection();
        Log.i(TAG, "Opened USB MIDI input 0");
        flushMidi(SystemClock.uptimeMillis());
    }

    private void refreshUsbMidiButton() {
        if (enableUsbMidiButton == null) return;
        enableUsbMidiButton.setVisibility(started && !midiDeviceAvailable && midiPort == null
                ? View.VISIBLE : View.INVISIBLE);
        enableUsbMidiButton.setEnabled(!midiSwitchPending);
        setText(enableUsbMidiButton, midiSwitchPending ? "Enabling MIDI…" : "Enable USB MIDI");
    }

    private void enableUsbMidi() {
        if (usbMidiSwitch == null || midiSwitchPending || midiDeviceAvailable || midiPort != null) return;
        midiSwitchPending = true;
        refreshUsbMidiButton();
        usbMidiSwitch.enable(() -> !isFinishing() && !isDestroyed() && midiPort == null && !midiDeviceAvailable,
                this::usbMidiResult);
    }

    private void usbMidiResult(RoutUsbMidi.Result result) {
        if (result == RoutUsbMidi.Result.SENT && midiPort == null) {
            handler.postDelayed(midiSwitchExpired, 8_000);
            scanMidi();
            return;
        }
        midiSwitchPending = false;
        refreshUsbMidiButton();
        if (result == RoutUsbMidi.Result.START_SHIZUKU || result == RoutUsbMidi.Result.WRONG_BACKEND) {
            showShizukuHelp("Start Shizuku using Wireless debugging, then return to ROUT and tap Enable USB MIDI.");
        } else if (result == RoutUsbMidi.Result.DENIED) {
            showShizukuHelp("Allow ROUT in Shizuku’s authorized applications, then try again.");
        } else if (result == RoutUsbMidi.Result.FAILED) {
            toast("Could not switch USB mode. Check Shizuku and try again.");
            scanMidi();
        }
    }

    private void showShizukuHelp(String message) {
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Enable USB MIDI")
                .setMessage(message).setNegativeButton("Close", null)
                .setPositiveButton("Open Shizuku", (ignored, button) -> {
                    Intent open = getPackageManager().getLaunchIntentForPackage(RoutUsbMidi.SHIZUKU_PACKAGE);
                    if (open == null) open = new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://shizuku.rikka.app/download/"));
                    try { startActivity(open); }
                    catch (ActivityNotFoundException unavailable) { toast("Open Shizuku to continue."); }
                }).show();
        squareDialog(dialog);
    }

    private void showThorPresentation() {
        if (thorDisplays == null || thorPresentation != null || thorControls == null) return;
        for (Display display : thorDisplays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) {
            if (display.getDisplayId() == Display.DEFAULT_DISPLAY || !display.isValid()) continue;
            RoutThorPresentation presentation =
                    new RoutThorPresentation(this, display, thorControls);
            presentation.setOnDismissListener(dialog -> {
                if (thorPresentation == presentation) {
                    thorPresentation = null;
                    if (videoBoth) stopVideo();
                }
            });
            try {
                presentation.show();
                thorPresentation = presentation;
            } catch (WindowManager.InvalidDisplayException unavailable) {
                presentation.dismiss();
            }
            break;
        }
    }

    private void stopThorPresentation() {
        RoutThorPresentation presentation = thorPresentation;
        thorPresentation = null;
        if (presentation != null) presentation.dismiss();
    }

    private void scheduleRetry() {
        handler.removeCallbacks(retry);
        if (started) handler.postDelayed(retry, 1200);
    }

    private void closeMidi() {
        connectionGeneration++;
        opening = false;
        closeQuietly(midiPort);
        closeQuietly(midiDevice);
        midiPort = null;
        midiDevice = null;
        midiDeviceAvailable = false;
        refreshUsbMidiButton();
    }

    private static void closeQuietly(Closeable resource) {
        if (resource == null) return;
        try {
            resource.close();
        } catch (IOException error) {
            Log.w(TAG, "Closing MIDI connection", error);
        }
    }

    private void flushMidi(long now) {
        if (midiPort == null) return;
        for (GestureEngine bank : banks) sendMidi(bank.encodeMidi(midiBytes, now));
    }

    private void updateMidiRouting(GestureMidiMap map, boolean spatial) {
        midiMap = map;
        analysisEnabled = spatial;
        for (GestureEngine bank : banks) {
            sendMidi(bank.changeMidiMap(map, midiBytes));
            bank.setAnalysisEnabled(spatial);
        }
    }

    private void showMidiConnection() {
        if (midiPort != null) {
            connection.setText("USB MIDI  /  " + midiMap.formatLabel() + "  /  CH " + (activeBank * 2 + 1));
        }
    }

    private void sendMidi(int length) {
        if (midiPort == null || length == 0) return;
        try {
            midiPort.send(midiBytes, 0, length, System.nanoTime());
            if (monitorOpen && !monitorPaused) recordMonitorMessages(length);
        } catch (IOException error) {
            Log.w(TAG, "USB MIDI send failed", error);
            closeMidi();
            scheduleRetry();
            connection.setText("Reconnecting USB MIDI…");
        }
    }

    private void recordMonitorMessages(int length) {
        for (int i = 0; i + 2 < length; i += 3) {
            if (monitorMessages.size() == MIDI_MONITOR_LINES) monitorMessages.removeFirst();
            int message = (midiBytes[i] & 255) << 16 | (midiBytes[i + 1] & 127) << 8
                    | midiBytes[i + 2] & 127;
            monitorMessages.addLast(message);
            monitorSent++;
        }
        long now = SystemClock.uptimeMillis();
        if (now - lastMonitorRender >= 125) renderMidiMonitor();
        else if (!monitorRenderQueued) {
            monitorRenderQueued = true;
            handler.postAtTime(this::renderMidiMonitor, lastMonitorRender + 125);
        }
    }

    private void renderMidiMonitor() {
        monitorRenderQueued = false;
        if (!monitorOpen) return;
        lastMonitorRender = SystemClock.uptimeMillis();
        setText(monitorCount, "MIDI out · " + monitorSent + " CC");
        StringBuilder lines = new StringBuilder();
        for (int message : monitorMessages) {
            if (lines.length() != 0) lines.append('\n');
            lines.append(String.format(Locale.US, "CH %02d   CC %03d   %03d",
                    ((message >> 16) & 15) + 1, (message >> 8) & 127, message & 127));
        }
        setText(monitorReadout, lines.length() == 0 ? "Waiting for outgoing CC…" : lines.toString());
    }

    private void buildMidiMonitor(LinearLayout root) {
        boolean thor = thorBuild();
        LinearLayout box = controlPanel(thor ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(8), dp(6), dp(5), dp(6));
        LinearLayout log = new LinearLayout(this);
        log.setOrientation(LinearLayout.VERTICAL);
        monitorCount = label("", 12, INK);
        log.addView(monitorCount);
        monitorReadout = label("", 11, MUTED);
        monitorReadout.setTypeface(Typeface.MONOSPACE);
        monitorReadout.setLines(thor ? 3 : MIDI_MONITOR_LINES);
        log.addView(monitorReadout);
        box.addView(log, new LinearLayout.LayoutParams(thor ? -1 : 0, -2, thor ? 0 : 1));
        LinearLayout actions = thor ? new LinearLayout(this) : box;
        Button pause = button("Pause");
        fixButtonWidth(pause, "Pause", "Resume");
        pause.setOnClickListener(view -> {
            monitorPaused = !monitorPaused;
            pause.setText(monitorPaused ? "Resume" : "Pause");
        });
        appendButton(actions, pause);
        Button clear = button("Clear");
        clear.setContentDescription("Clear MIDI monitor");
        clear.setOnClickListener(view -> {
            monitorMessages.clear();
            monitorSent = 0;
            renderMidiMonitor();
        });
        appendButton(actions, clear);
        Button close = button("Close");
        close.setContentDescription("Close MIDI monitor");
        close.setOnClickListener(view -> toggleMidiMonitor());
        appendButton(actions, close);
        if (thor) {
            LinearLayout.LayoutParams actionLayout = new LinearLayout.LayoutParams(-1, -2);
            actionLayout.topMargin = dp(3);
            box.addView(actions, actionLayout);
        }
        addPanelBelow(root, box, -1);
        box.setVisibility(View.GONE);
        monitorPanel = box;
    }

    private void toggleMidiMonitor() {
        if (thorBuild()) activateThorPage(THOR_SETUP);
        monitorOpen = !monitorOpen;
        monitorPanel.setVisibility(monitorOpen ? View.VISIBLE : View.GONE);
        renderMidiMonitor();
    }

    private void onFrame(long frameTimeNanos) {
        framePending = false;
        long now = SystemClock.uptimeMillis();
        boolean sticksMoving = tickController(now);
        boolean active = false;
        for (GestureEngine bank : banks) active |= bank.tick(now);
        flushMidi(now);
        invalidateSurface();
        refreshAutomation();
        for (int i = 0; i < laneTiles.length; i++) {
            if (engine.lanes[i].playing || engine.lanes[i].scrubPointer >= 0) laneTiles[i].invalidate();
        }
        if (active || sticksMoving) nextFrame();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        return handleControllerKey(event) || super.dispatchKeyEvent(event);
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        return handleControllerMotion(event) || super.dispatchGenericMotionEvent(event);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        controllerTouch(event);
        return super.dispatchTouchEvent(event);
    }

    boolean handleControllerKey(KeyEvent event) { return controller != null && controller.key(event); }
    boolean handleControllerMotion(MotionEvent event) { return controller != null && controller.motion(event); }

    void controllerTouch(MotionEvent event) {
        if (controller != null && event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            controller.clearFocus();
            if (scrubLane != null) controllerSticks(0, rightStickX, rightStickY);
        }
    }

    View controllerDefaultFocus() {
        return bankPickerVisible ? bankOptions[activeBank] : thorPageButtons[activeThorPage];
    }

    boolean controllerButton(int code, boolean press) {
        switch (code) {
            case KeyEvent.KEYCODE_BUTTON_A:
                if (press && selection >= 0) editLane(selection, false);
                return true;
            case KeyEvent.KEYCODE_BUTTON_B:
                if (press && selection >= 0 && fieldMode() && !grouping && !buildingRandomPath) armTakeover(selection);
                return true;
            case KeyEvent.KEYCODE_BUTTON_X:
                if (press) setSurfaceMode(fieldMode() ? 1 : ringsMode ? 2 : 0);
                return true;
            case KeyEvent.KEYCODE_BUTTON_Y:
                if (press && activeThorPage == THOR_LANES) activateThorEditPage((activeThorEditPage + 1) % 3);
                else if (press && activeThorPage == THOR_GROUPS) groupBlendToggle.performClick();
                return true;
            case KeyEvent.KEYCODE_BUTTON_L1:
            case KeyEvent.KEYCODE_BUTTON_R1:
                if (press) stepControllerLane(code == KeyEvent.KEYCODE_BUTTON_L1 ? -1 : 1);
                return true;
            case KeyEvent.KEYCODE_BUTTON_L2:
            case KeyEvent.KEYCODE_BUTTON_R2:
                if (press) {
                    int step = code == KeyEvent.KEYCODE_BUTTON_L2 ? -1 : 1;
                    switchBank(Math.floorMod(activeBank + step, banks.length));
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_START:
                if (press) toggleControllerTransport();
                return true;
            case KeyEvent.KEYCODE_BUTTON_THUMBL:
                if (press && selectedLoop() != null) {
                    long now = SystemClock.uptimeMillis();
                    finishControllerScrub(now);
                    scrubStick = 0;
                    engine.rewind(selectedLoop(), now);
                    updateAfterLoopEdit(now);
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_THUMBR:
                if (press && controllerCanBlend()) {
                    setGroupBlend(.5f, SystemClock.uptimeMillis());
                    blendBar.setProgress(50);
                }
                return true;
            default:
                return false;
        }
    }

    private void stepControllerLane(int step) {
        long now = SystemClock.uptimeMillis();
        finishControllerScrub(now);
        selection = selection == -1 ? (step > 0 ? 0 : engine.lanes.length - 1)
                : Math.floorMod(selection + step, engine.lanes.length);
        takeoverLane = -1;
        updateAfterLoopEdit(now);
    }

    private void resetPausedLanes() {
        for (boolean[] paused : pausedLanes) Arrays.fill(paused, false);
    }

    private void toggleControllerTransport() {
        long now = SystemClock.uptimeMillis();
        boolean anyPlaying = false, anyPaused = false;
        for (int bank = 0; bank < banks.length; bank++) {
            for (int i = 0; i < GestureEngine.LANES; i++) {
                anyPlaying |= banks[bank].lanes[i].playing;
                anyPaused |= pausedLanes[bank][i];
            }
        }
        for (int bank = 0; bank < banks.length; bank++) {
            GestureEngine current = banks[bank];
            for (int i = 0; i < current.lanes.length; i++) {
                GestureEngine.Lane lane = current.lanes[i];
                boolean play = !anyPlaying && (!anyPaused || pausedLanes[bank][i]);
                pausedLanes[bank][i] = anyPlaying && lane.playing;
                if (lane.playing != play) current.toggle(lane, now);
            }
        }
        updateAfterLoopEdit(now);
    }

    void controllerSticks(float scrub, float rightX, float rightY) {
        long now = SystemClock.uptimeMillis();
        if (scrubStick == 0 && rightStickX == 0 && rightStickY == 0) lastStickFrame = now;
        scrubStick = scrub;
        rightStickX = rightX;
        rightStickY = rightY;
        if (scrub == 0) finishControllerScrub(now);
        if (scrub != 0 || rightX != 0 || rightY != 0 || offsetLane != null) nextFrame();
    }

    private void finishControllerScrub(long now) {
        if (scrubLane == null) return;
        if (scrubLane.scrubPointer == STICK_SCRUB_POINTER) engine.endScrub(scrubLane, now);
        scrubLane = null;
        flushMidi(now);
        nextFrame();
    }

    private boolean controllerCanBlend() {
        return activeThorPage == THOR_GROUPS && !bankPickerVisible && groupBlendVisible && blendBar.isEnabled();
    }

    private boolean tickController(long now) {
        float seconds = Math.min(50, Math.max(0, now - lastStickFrame)) / 1000f;
        lastStickFrame = now;
        GestureEngine.Lane lane = selectedLoop();
        boolean scrubbing = scrubStick != 0 && lane != null && !buildingRandomPath;
        if (scrubLane != null && (!scrubbing || scrubLane != lane)) finishControllerScrub(now);
        if (scrubbing) {
            if (scrubLane == null && engine.beginScrub(lane, STICK_SCRUB_POINTER, now)) scrubLane = lane;
            if (scrubLane == lane && lane.scrubPointer == STICK_SCRUB_POINTER && seconds > 0) {
                float delta = Math.copySign(scrubStick * scrubStick, scrubStick) * seconds;
                engine.scrubTo(lane, engine.playhead(lane) + delta, now, true);
            } else if (lane.scrubPointer != STICK_SCRUB_POINTER) scrubLane = null;
        }
        boolean movingPath = activeThorPage == THOR_LANES && !bankPickerVisible && !buildingRandomPath
                && (rightStickX != 0 || rightStickY != 0);
        routeLiveOffset(movingPath ? lane : null, now);
        boolean blending = rightStickX != 0 && controllerCanBlend();
        if (blending && seconds > 0) {
            float old = engine.activeGroupBlend().amount;
            float amount = Math.max(0, Math.min(1, old + rightStickX * seconds));
            if (amount != old) {
                setGroupBlend(amount, now);
                blendBar.setProgress(Math.round(amount * 100f));
            }
        }
        return scrubbing || blending;
    }

    private void routeLiveOffset(GestureEngine.Lane lane, long now) {
        if (offsetLane != null && offsetLane != lane) engine.setLiveOffset(offsetLane, 0, 0, now);
        offsetLane = lane;
        if (lane != null) engine.setLiveOffset(lane, rightStickX, rightStickY, now);
    }

    private void invalidateSurface() {
        if (spaceMode) space.invalidate();
        else if (ringsMode) rings.invalidate();
        else surface.invalidate();
    }

    private void nextFrame() {
        if (!started || framePending) return;
        framePending = true;
        Choreographer.getInstance().postFrameCallback(frame);
    }

    private void buildInterface() {
        boolean thor = thorBuild();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setMotionEventSplittingEnabled(true);
        root.setPadding(thor ? dp(8) : dp(16), thor ? dp(8) : dp(12),
                thor ? dp(8) : dp(16), thor ? dp(8) : dp(9));
        root.setBackgroundColor(BACKGROUND);

        LinearLayout controls = root;
        if (thor) {
            controls = new LinearLayout(this) {
                @Override protected void dispatchDraw(Canvas canvas) {
                    super.dispatchDraw(canvas);
                    if (controller != null) controller.drawFocus(canvas);
                }
            };
            controls.setOrientation(LinearLayout.VERTICAL);
            controls.setMotionEventSplittingEnabled(true);
            controls.setPadding(dp(18), dp(6), dp(18), dp(4));
            controls.setBackgroundColor(PanelStyle.BACK);
        }

        header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        connection = label("Connecting USB MIDI…", 11, MUTED);
        if (!thor) connection.setTypeface(Typeface.MONOSPACE);
        connection.setSingleLine();
        if (!thor) {
            LinearLayout identity = new LinearLayout(this);
            identity.setOrientation(LinearLayout.VERTICAL);
            TextView title = label("s3g ROUT", 24, INK);
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            identity.addView(title);
            identity.addView(connection);
            header.addView(identity, new LinearLayout.LayoutParams(0, -2, 1));
        }
        LinearLayout viewActions = thor ? new LinearLayout(this) : controlPanel(LinearLayout.HORIZONTAL);
        buildSurfaceTabs(viewActions);
        rotateButton = button("");
        fixButtonWidth(rotateButton, "Portrait", "Landscape");
        rotateButton.setOnClickListener(view -> rotateScreen());
        updateRotateLabel();
        appendButton(viewActions, rotateButton);
        rotateButton.setVisibility(thor ? View.GONE : View.VISIBLE);
        header.addView(viewActions, new LinearLayout.LayoutParams(thor ? 0 : -2, -2, thor ? 1 : 0));
        captureActions = thor ? new LinearLayout(this) : controlPanel(LinearLayout.HORIZONTAL);
        captureModeButton = button("Path");
        fixButtonWidth(captureModeButton, "Path", "Controls");
        captureModeButton.setContentDescription("Capture mode: Path");
        captureModeButton.setOnClickListener(view -> {
            captureControls = !captureControls;
            String mode = captureControls ? "Controls" : "Path";
            captureModeButton.setText(mode);
            captureModeButton.setContentDescription("Capture mode: " + mode);
            refreshCapture();
        });
        if (!thor) appendButton(captureActions, captureModeButton);
        captureButton = button("Capture off");
        fixButtonWidth(captureButton, "Capture off", "● Capture on");
        captureButton.setOnClickListener(view -> {
            capture = !capture;
            refreshCapture();
        });
        appendButton(captureActions, captureButton);
        if (thor) appendButton(captureActions, captureModeButton);
        controls.addView(header, new LinearLayout.LayoutParams(-1, -2));
        captureRow = new LinearLayout(this);
        captureRow.setGravity(Gravity.END);
        if (!thor) controls.addView(captureRow);
        layoutCaptureActions();
        LinearLayout strip = new LinearLayout(this);
        LinearLayout.LayoutParams stripLayout = new LinearLayout.LayoutParams(-1, -2);
        stripLayout.topMargin = dp(thor ? 8 : 9);
        if (thor) {
            controls.addView(strip, stripLayout);
            buildThorPages(controls);
        }
        if (!thor) buildMidiMonitor(controls);

        surface = new SurfaceView();
        rings = new GestureRingsView(this, engine, COLORS, this::ringChanged);
        rings.setVisibility(View.GONE);
        space = new GestureSpaceView(this, engine, COLORS);
        space.setVisibility(View.GONE);
        FrameLayout surfaces = new FrameLayout(this);
        surfaces.addView(surface, new FrameLayout.LayoutParams(-1, -1));
        surfaces.addView(rings, new FrameLayout.LayoutParams(-1, -1));
        surfaces.addView(space, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams fieldLayout = new LinearLayout.LayoutParams(-1, 0, 1);
        if (!thor) fieldLayout.topMargin = dp(CONTROL_PANEL_GAP_DP);
        root.addView(surfaces, fieldLayout);
        LinearLayout createPage = thor ? thorPages[THOR_CREATE] : controls;
        LinearLayout lanesPage = thor ? thorPages[THOR_LANES] : controls;
        buildRandomPathPanel(createPage);
        buildPathToolbar(createPage);
        if (thor) buildGroupsPage(thorPages[THOR_GROUPS]);
        else buildLegacyGroupMotion(lanesPage);

        // The SM-T700 GPU can lose strip backgrounds during live rotation.
        strip.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        for (int i = 0; i < laneButtons.length; i++) {
            final int laneIndex = i;
            LinearLayout column = new LinearLayout(this);
            column.setOrientation(LinearLayout.VERTICAL);
            LaneTile tile = new LaneTile(i);
            tile.setOnClickListener(view -> selectLane(laneIndex));
            tile.setOnLongClickListener(view -> {
                if (!grouping && fieldMode()) armTakeover(laneIndex);
                return true;
            });
            column.addView(tile, new LinearLayout.LayoutParams(-1, dp(thor ? 52 : 56)));
            laneTiles[i] = tile;
            Button control = button("");
            control.setOnClickListener(view -> editLane(laneIndex, false));
            control.setOnLongClickListener(view -> {
                editLane(laneIndex, true);
                return true;
            });
            LinearLayout.LayoutParams transport = new LinearLayout.LayoutParams(-1, dp(thor ? THOR_BUTTON_HEIGHT_DP : 38));
            transport.topMargin = dp(2);
            if (thor) transport.bottomMargin = dp(2);
            column.addView(control, transport);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) params.leftMargin = dp(thor ? THOR_LANE_GAP_DP : 5);
            strip.addView(column, params);
            laneButtons[i] = control;
        }
        if (!thor) controls.addView(strip, stripLayout);
        buildInspector(lanesPage);
        touchReadout = label("Tap a lane to edit  ·  hold to take over", 12, MUTED);
        if (!thor) touchReadout.setTypeface(Typeface.MONOSPACE);
        Button settings = button("Settings");
        settings.setOnClickListener(view -> tuneSettings());
        Button sceneButton = button("Scenes");
        sceneButton.setOnClickListener(view -> showScenes());
        Button midiButton = button("MIDI");
        midiButton.setContentDescription("MIDI monitor");
        midiButton.setOnClickListener(view -> toggleMidiMonitor());
        clearAllButton = button(thor ? "Clear Bank" : "Clear All");
        clearAllButton.setTextColor(RECORD);
        clearAllButton.setContentDescription(thor ? "Clear recorded loops in this bank" : "Clear all recorded loops");
        clearAllButton.setOnClickListener(view -> {
            engine.clearRecordedLoops();
            Arrays.fill(pausedLanes[activeBank], false);
            selection = -1;
            setGrouping(false);
            closeRandomPath();
            takeoverLane = -1;
            updateAfterLoopEdit(SystemClock.uptimeMillis());
        });
        if (thor) {
            LinearLayout utilities = controlPanel(LinearLayout.HORIZONTAL);
            appendButton(utilities, settings);
            appendButton(utilities, sceneButton);
            appendButton(utilities, midiButton);
            LinearLayout setup = thorPages[THOR_SETUP];
            addPanelBelow(setup, utilities, -1);
            buildMidiMonitor(setup);

            LinearLayout files = controlPanel(LinearLayout.HORIZONTAL);
            videoModeButton = button("Upper only");
            videoModeButton.setOnClickListener(view -> {
                videoBoth = !videoBoth;
                refreshVideoButtons();
            });
            appendButton(files, videoModeButton);
            videoButton = button("Record MP4");
            videoButton.setOnClickListener(view -> {
                if (video != null) stopVideo();
                else startVideo();
            });
            appendButton(files, videoButton);
            Button transferButton = button("Web transfer");
            transferButton.setOnClickListener(view -> showWebOptions());
            appendButton(files, transferButton);
            addPanelBelow(setup, files, -1);

            LinearLayout status = new LinearLayout(this);
            status.setGravity(Gravity.CENTER_VERTICAL);
            status.addView(connection, new LinearLayout.LayoutParams(0, -1, 1));
            touchReadout.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            touchReadout.setSingleLine();
            touchReadout.setEllipsize(android.text.TextUtils.TruncateAt.END);
            status.addView(touchReadout, new LinearLayout.LayoutParams(0, -1, 2));
            LinearLayout.LayoutParams statusLayout = new LinearLayout.LayoutParams(-1, dp(25));
            statusLayout.topMargin = dp(3);
            controls.addView(status, statusLayout);
            addPanelRule(controls);
            LinearLayout.LayoutParams captureSize = new LinearLayout.LayoutParams(0, -2, 2);
            captureRow.addView(captureActions, captureSize);
            enableUsbMidiButton = button("Enable USB MIDI");
            enableUsbMidiButton.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE);
            enableUsbMidiButton.setTextSize(11);
            enableUsbMidiButton.setOnClickListener(view -> enableUsbMidi());
            appendButton(captureRow, enableUsbMidiButton);
            refreshUsbMidiButton();
            appendButton(captureRow, clearAllButton);
            controls.addView(captureRow, new LinearLayout.LayoutParams(-1, -2));
            thorControls = controls;
            controller = new RoutController(this, controls);
            activateThorPage(THOR_LANES);
        } else {
            LinearLayout footer = new LinearLayout(this);
            footer.setGravity(Gravity.CENTER_VERTICAL);
            footer.addView(touchReadout, new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout utilities = controlPanel(LinearLayout.HORIZONTAL);
            appendButton(utilities, settings);
            appendButton(utilities, sceneButton);
            appendButton(utilities, midiButton);
            LinearLayout.LayoutParams utilitiesLayout = new LinearLayout.LayoutParams(-2, -2);
            utilitiesLayout.leftMargin = dp(6);
            footer.addView(utilities, utilitiesLayout);
            appendButton(footer, clearAllButton);
            LinearLayout.LayoutParams footerLayout = new LinearLayout.LayoutParams(-1, -2);
            footerLayout.topMargin = dp(6);
            controls.addView(footer, footerLayout);
        }
        setContentView(root);
        refreshLanes();
        refreshEditor();
    }

    private void buildThorPages(LinearLayout controls) {
        LinearLayout tabs = new LinearLayout(this);
        String[] labels = {"Lanes", "Groups", "Create", "Setup"};
        for (int i = 0; i < labels.length; i++) {
            int page = i;
            Button tab = button(labels[i]);
            tab.setOnClickListener(view -> activateThorPage(page));
            appendButton(tabs, tab);
            thorPageButtons[i] = tab;
        }
        bankButton = button("Bank 1");
        bankButton.setOnClickListener(view -> setBankPickerVisible(!bankPickerVisible));
        appendButton(tabs, bankButton);
        controls.addView(tabs, 0, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout content = new FrameLayout(this);
        for (int i = 0; i < thorPages.length; i++) {
            LinearLayout page = new LinearLayout(this);
            page.setOrientation(LinearLayout.VERTICAL);
            page.setPadding(0, dp(4), 0, 0);
            thorPages[i] = page;
            content.addView(page, new FrameLayout.LayoutParams(-1, -1));
        }
        buildBankPicker(content);
        LinearLayout.LayoutParams contentLayout = new LinearLayout.LayoutParams(-1, 0, 1);
        controls.addView(content, contentLayout);
    }

    private void buildBankPicker(FrameLayout content) {
        LinearLayout picker = controlPanel(LinearLayout.VERTICAL);
        for (int first = 0; first < banks.length; first += 4) {
            LinearLayout row = controlPanel(LinearLayout.HORIZONTAL);
            for (int i = first; i < first + 4; i++) {
                int bank = i, laneChannel = 2 * i + 1, spatialChannel = laneChannel + 1;
                Button choice = button((i + 1) + "   CH " + laneChannel + "/" + spatialChannel);
                choice.setContentDescription("Bank " + (i + 1) + ", lanes on MIDI channel "
                        + laneChannel + ", spatial on channel " + spatialChannel);
                choice.setOnClickListener(view -> switchBank(bank));
                bankOptions[i] = choice;
                appendButton(row, choice);
            }
            picker.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        picker.setVisibility(View.GONE);
        bankPicker = picker;
        content.addView(picker, new FrameLayout.LayoutParams(-1, -1));
    }

    private void setBankPickerVisible(boolean visible) {
        if (bankPickerVisible != visible && controller != null) controller.clearFocus();
        bankPickerVisible = visible;
        bankPicker.setVisibility(visible ? View.VISIBLE : View.GONE);
        thorPages[activeThorPage].setVisibility(visible ? View.GONE : View.VISIBLE);
        PanelStyle.tab(bankButton, visible, PanelStyle.ACCENT);
        for (int i = 0; i < banks.length; i++) {
            PanelStyle.tab(bankOptions[i], i == activeBank, PanelStyle.ACCENT);
        }
        nextFrame();
    }

    private void switchBank(int bank) {
        setBankPickerVisible(false);
        if (bank == activeBank) return;
        long now = SystemClock.uptimeMillis();
        cancelBankTouch(now);
        closeRandomPath();
        bankSelections[activeBank] = selection;
        showBank(bank);
        updateAfterLoopEdit(now);
    }

    private void cancelBankTouch(long now) {
        scrubStick = rightStickX = rightStickY = 0;
        routeLiveOffset(null, now);
        finishControllerScrub(now);
        rings.releaseAll(now);
        surface.cancelTouches(now);
        takeoverLane = -1;
    }

    private void showBank(int bank) {
        activeBank = bank;
        engine = banks[bank];
        selection = bankSelections[bank];
        rings.showBank(engine);
        space.showBank(engine);
        if (bankButton != null) {
            bankButton.setText("Bank " + (bank + 1));
            touchReadout.setText(grouping ? "Tap lane traces to assign" : "Tap a lane to edit  ·  hold to take over");
        }
        showMidiConnection();
    }

    private void activateThorPage(int page) {
        if (!thorBuild()) return;
        if (controller != null && activeThorPage != page) controller.clearFocus();
        if (bankPickerVisible) setBankPickerVisible(false);
        activeThorPage = page;
        for (int i = 0; i < thorPages.length; i++) {
            if (thorPages[i] == null) continue;
            boolean selected = i == activeThorPage;
            thorPages[i].setVisibility(selected ? View.VISIBLE : View.GONE);
            PanelStyle.tab(thorPageButtons[i], selected, PanelStyle.ACCENT);
        }
        boolean wasGrouping = grouping;
        if (page == THOR_GROUPS && !wasGrouping) {
            takeoverLane = -1;
            if (buildingRandomPath) closeRandomPath();
        }
        setGrouping(page == THOR_GROUPS);
        clearAllButton.setVisibility(page == THOR_LANES ? View.VISIBLE : View.INVISIBLE);
        if (wasGrouping != grouping) {
            touchReadout.setText(grouping ? "Tap lane traces to assign"
                    : "Tap a lane to edit  ·  hold to take over");
            refreshLanes();
            refreshEditor();
            invalidateSurface();
        }
        refreshLoopTimeline(selectedLoop());
        nextFrame();
    }

    private void buildSurfaceTabs(LinearLayout row) {
        fieldTab = button("Field");
        ringsTab = button("Rings");
        spaceTab = button("Space");
        fixButtonWidth(fieldTab, "Field", "Rings", "Space");
        fixButtonWidth(ringsTab, "Field", "Rings", "Space");
        fixButtonWidth(spaceTab, "Field", "Rings", "Space");
        fieldTab.setOnClickListener(view -> setSurfaceMode(0));
        ringsTab.setOnClickListener(view -> setSurfaceMode(1));
        spaceTab.setOnClickListener(view -> setSurfaceMode(2));
        appendButton(row, fieldTab);
        appendButton(row, ringsTab);
        appendButton(row, spaceTab);
        refreshSurfaceTabs();
    }

    private boolean fieldMode() {
        return !ringsMode && !spaceMode;
    }

    private void layoutCaptureActions() {
        if (thorBuild()) {
            captureActions.setVisibility(fieldMode() ? View.VISIBLE : View.INVISIBLE);
            return;
        }
        boolean compact = getResources().getConfiguration().screenWidthDp < 480;
        LinearLayout row = compact ? captureRow : header;
        if (captureActions.getParent() != row) {
            if (captureActions.getParent() != null) {
                ((LinearLayout) captureActions.getParent()).removeView(captureActions);
            }
            LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-2, -2);
            if (compact) layout.topMargin = dp(CONTROL_PANEL_GAP_DP);
            else layout.leftMargin = dp(8);
            row.addView(captureActions, layout);
        }
        captureRow.setVisibility(compact && fieldMode() ? View.VISIBLE : View.GONE);
        captureActions.setVisibility(fieldMode() ? View.VISIBLE : View.INVISIBLE);
    }

    private void refreshSurfaceTabs() {
        if (thorBuild()) {
            PanelStyle.tab(fieldTab, fieldMode(), PanelStyle.ACCENT);
            PanelStyle.tab(ringsTab, ringsMode, PanelStyle.ACCENT);
            PanelStyle.tab(spaceTab, spaceMode, PanelStyle.ACCENT);
            return;
        }
        fieldTab.setSelected(fieldMode());
        ringsTab.setSelected(ringsMode);
        spaceTab.setSelected(spaceMode);
        setButtonFill(fieldTab, fieldMode() ? TRANSPORT_ACTIVE : SURFACE);
        setButtonFill(ringsTab, ringsMode ? TRANSPORT_ACTIVE : SURFACE);
        setButtonFill(spaceTab, spaceMode ? TRANSPORT_ACTIVE : SURFACE);
    }

    private void setSurfaceMode(int mode) {
        boolean nextRings = mode == 1;
        boolean nextSpace = mode == 2;
        if (ringsMode == nextRings && spaceMode == nextSpace) return;
        long now = SystemClock.uptimeMillis();
        if (ringsMode) rings.releaseAll(now);
        else if (!spaceMode) surface.cancelTouches(now);
        ringsMode = nextRings;
        spaceMode = nextSpace;
        if (!fieldMode() && selection >= 0 && engine.lanes[selection].duration == 0) {
            selection = -1;
        }
        surface.setVisibility(fieldMode() ? View.VISIBLE : View.GONE);
        rings.setVisibility(ringsMode ? View.VISIBLE : View.GONE);
        space.setVisibility(spaceMode ? View.VISIBLE : View.GONE);
        layoutCaptureActions();
        refreshSurfaceTabs();
        takeoverLane = -1;
        touchReadout.setText(spaceMode ? "Orbit above  ·  select a lane to edit below"
                : ringsMode ? "Scrub above  ·  select a lane to edit below"
                : "Tap a lane to edit  ·  hold to take over");
        updateAfterLoopEdit(now);
    }

    private void ringChanged(int lane, long time) {
        if (lane >= 0) {
            selection = lane;
            rings.select(lane);
            if (thorBuild() && !grouping) activateThorPage(THOR_LANES);
        }
        if (selection >= 0) laneTiles[selection].invalidate();
        refreshEditor();
        flushMidi(time);
        nextFrame();
    }

    private void buildPathToolbar(LinearLayout createPage) {
        boolean thor = thorBuild();
        LinearLayout paths = controlPanel(LinearLayout.HORIZONTAL);
        Button draw = button("Random path");
        draw.setOnClickListener(view -> openRandomPath());
        appendButton(paths, draw);
        Button fill = button("Fill lanes");
        fill.setOnClickListener(view -> {
            long now = SystemClock.uptimeMillis();
            int added = engine.fillRandomPaths(nextSeed(), pathWander, now);
            if (added == 0) {
                toast("All six lanes are in use");
                return;
            }
            touchReadout.setText(added + (added == 1 ? " path generated" : " paths generated"));
            closeRandomPath();
            updateAfterLoopEdit(now);
        });
        appendButton(paths, fill);
        pathActions = paths;
        if (thor) {
            pathToolbar = paths;
            addPanelBelow(createPage, paths, -1);
            return;
        }
        groupButton = button("Group");
        fixButtonWidth(groupButton, "Group", "Done");
        groupButton.setOnClickListener(view -> {
            setGrouping(!grouping);
            selection = -1;
            takeoverLane = -1;
            closeRandomPath();
            updateAfterLoopEdit(SystemClock.uptimeMillis());
        });
        LinearLayout groupActions = controlPanel(LinearLayout.HORIZONTAL);
        appendButton(groupActions, groupButton);
        clearGroupButton = button("Deselect all");
        clearGroupButton.setOnClickListener(view -> unassignGroup());
        appendButton(groupActions, clearGroupButton);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(groupActions, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams pathsLayout = new LinearLayout.LayoutParams(-2, -2);
        pathsLayout.leftMargin = dp(6);
        bar.addView(paths, pathsLayout);
        pathToolbar = bar;
        addPanelBelow(createPage, bar, -1);
    }

    private void buildLegacyGroupMotion(LinearLayout lanesPage) {
        LinearLayout motion = controlPanel(LinearLayout.HORIZONTAL);
        groupMotionButton = button("Group motion empty");
        fixAutomationWidth(groupMotionButton, "Group motion");
        groupMotionButton.setOnClickListener(view -> editGroupMotion(false));
        appendButton(motion, groupMotionButton);
        clearGroupMotionButton = button("Clear motion");
        clearGroupMotionButton.setContentDescription("Clear group motion");
        clearGroupMotionButton.setOnClickListener(view -> editGroupMotion(true));
        appendButton(motion, clearGroupMotionButton);
        addPanelBelow(lanesPage, motion, -2);
        groupTransport = motion;
        setGrouping(false);
    }

    private void buildGroupsPage(LinearLayout page) {
        LinearLayout tabs = new LinearLayout(this);
        for (int i = 0; i < groupTabs.length; i++) {
            int group = i;
            Button tab = button(groupName(i));
            tab.setContentDescription("Group " + (i + 1));
            tab.setOnClickListener(view -> {
                if (engine.activeGroup == group || groupTouchInProgress()) return;
                engine.activeGroup = group;
                refreshLanes();
                refreshEditor();
                invalidateSurface();
            });
            groupTabs[i] = tab;
            addLaneCell(tabs, tab, 1);
        }
        groupBlendToggle = button("Blend");
        groupBlendToggle.setOnClickListener(view -> {
            groupBlendVisible = !groupBlendVisible;
            refreshGroupControls();
            refreshAutomation();
        });
        addLaneCell(tabs, groupBlendToggle, 1);
        clearGroupButton = button("Unassign");
        clearGroupButton.setContentDescription("Unassign all lanes in this group");
        clearGroupButton.setOnClickListener(view -> unassignGroup());
        addLaneCell(tabs, clearGroupButton, 1);
        appendLaneRow(page, tabs);

        groupMotionPage = new LinearLayout(this);
        groupMotionPage.setOrientation(LinearLayout.VERTICAL);
        addPanelBelow(page, groupMotionPage, -1);
        buildGroupBlendPage(page);

        groupMotionButton = button("Play");
        groupMotionButton.setOnClickListener(view -> editGroupMotion(false));
        clearGroupMotionButton = button("Clear");
        clearGroupMotionButton.setContentDescription("Clear group motion");
        clearGroupMotionButton.setOnClickListener(view -> editGroupMotion(true));
        groupShapeTimeline = new RoutLoopTimeline(this, "Group Scale/Rotate", "SCALE", "ANGLE");
        appendLaneRow(groupMotionPage, laneRow(groupShapeTimeline, 4, groupMotionButton, clearGroupMotionButton));
        groupXyTimeline = new RoutLoopTimeline(this, "Group XY", "X", "Y");
        appendLaneRow(groupMotionPage, laneRow(groupXyTimeline, 4));

        LinearLayout timing = new LinearLayout(this);
        timing.setGravity(Gravity.CENTER_VERTICAL);
        groupRateLabel = label("", 12, INK);
        timing.addView(groupRateLabel, new LinearLayout.LayoutParams(dp(90), -2));
        groupRateBar = slider(16, progress -> changeGroupRate(
                (float) Math.pow(2, (progress - 8) / 4f)));
        groupRateBar.setContentDescription("Group motion rate");
        timing.addView(groupRateBar, new LinearLayout.LayoutParams(0, dp(38), 1));
        groupDirectionButton = button("Forward");
        groupDirectionButton.setContentDescription("Group motion direction");
        groupDirectionButton.setOnClickListener(view -> cycleGroupDirection());
        appendLaneRow(groupMotionPage, laneRow(timing, 3, groupDirectionButton));
    }

    private void buildGroupBlendPage(LinearLayout page) {
        groupBlendPage = new LinearLayout(this);
        groupBlendPage.setOrientation(LinearLayout.VERTICAL);
        addPanelBelow(page, groupBlendPage, -1);
        groupBlendPage.setVisibility(View.GONE);

        LinearLayout endpoints = new LinearLayout(this);
        blendFromButton = button("From");
        blendFromButton.setOnClickListener(view -> chooseBlendLane(true));
        addLaneCell(endpoints, blendFromButton, 3);
        blendToButton = button("To");
        blendToButton.setOnClickListener(view -> chooseBlendLane(false));
        addLaneCell(endpoints, blendToButton, 3);
        appendLaneRow(groupBlendPage, endpoints);

        LinearLayout fader = new LinearLayout(this);
        blendLabel = addPercentLabel(fader);
        blendBar = addPercentSlider(fader, "Path blend amount", progress -> {
            setGroupBlend(progress / 100f, SystemClock.uptimeMillis());
        });
        appendLaneRow(groupBlendPage, fader);
        blendOutputLabel = label("", 12, MUTED);
        groupBlendPage.addView(blendOutputLabel, new LinearLayout.LayoutParams(-1, -2));
    }

    private void setGroupBlend(float amount, long now) {
        engine.setGroupBlend(amount, now);
        int percent = Math.round(engine.activeGroupBlend().amount * 100f);
        setText(blendLabel, "MIX " + percent + "%");
        int from = engine.activeGroupBlend().from;
        if (from != GestureEngine.NO_LANE) laneTiles[from].invalidate();
        updateAutomationOutput(now);
    }

    private void chooseBlendLane(boolean from) {
        int group = engine.activeGroup;
        GestureEngine.GroupBlend blend = engine.activeGroupBlend();
        int current = from ? blend.from : blend.to;
        List<Integer> candidates = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < engine.lanes.length; i++) {
            GestureEngine.Lane lane = engine.lanes[i];
            if (lane.group == group && lane.duration > 0) {
                candidates.add(i);
                labels.add("Lane " + (i + 1));
            }
        }
        if (candidates.size() < 2) return;
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(from ? "From lane" : "To lane")
                .setSingleChoiceItems(labels.toArray(new String[0]), candidates.indexOf(current), (choice, which) -> {
                    if (engine.activeGroup == group) {
                        long now = SystemClock.uptimeMillis();
                        engine.setBlendLane(from, candidates.get(which), now);
                        updateAfterLoopEdit(now);
                    }
                    choice.dismiss();
                })
                .setNegativeButton("Cancel", null).show();
        squareDialog(dialog);
    }

    private void refreshGroupBlendControls() {
        GestureEngine.GroupBlend blend = engine.activeGroupBlend();
        boolean ready = blend.to != GestureEngine.NO_LANE;
        setText(blendFromButton, blend.from == GestureEngine.NO_LANE ? "From —" : "From " + (blend.from + 1));
        setText(blendToButton, ready ? "To " + (blend.to + 1) : "To —");
        blendFromButton.setTextColor(ready ? COLORS[blend.from] : MUTED);
        blendToButton.setTextColor(ready ? COLORS[blend.to] : MUTED);
        blendFromButton.setEnabled(ready);
        blendToButton.setEnabled(ready);
        blendBar.setEnabled(ready);
        int percent = Math.round(blend.amount * 100f);
        blendBar.setProgress(percent);
        setText(blendLabel, "MIX " + percent + "%");
        setText(blendOutputLabel, ready ? "Follows lane " + (blend.from + 1) + " playhead and MIDI output"
                : "Assign two recorded lanes to this group");
    }

    private static String groupName(int group) {
        return "G" + (group + 1);
    }

    private boolean groupTouchInProgress() {
        return surface.dragging && surface.transformingGroup || engine.activeGroupMotion().recording();
    }

    private void setGrouping(boolean active) {
        if (grouping && !active) surface.cancelGroupTouch(SystemClock.uptimeMillis());
        grouping = active;
        if (groupButton != null) {
            setText(groupButton, grouping ? "Done" : "Group");
            pathActions.setVisibility(grouping ? View.GONE : View.VISIBLE);
            clearGroupButton.setVisibility(grouping ? View.VISIBLE : View.GONE);
        }
        refreshGroupControls();
    }

    private void refreshGroupControls() {
        if (thorBuild()) {
            if (!grouping) return;
            for (int i = 0; i < groupTabs.length; i++) {
                PanelStyle.tab(groupTabs[i], engine.activeGroup == i, PanelStyle.ACCENT);
            }
            clearGroupButton.setEnabled(engine.groupSize() > 0);
            setText(groupBlendToggle, groupBlendVisible ? "Motion" : "Blend");
            groupMotionPage.setVisibility(groupBlendVisible ? View.GONE : View.VISIBLE);
            groupBlendPage.setVisibility(groupBlendVisible ? View.VISIBLE : View.GONE);
            if (groupBlendVisible) refreshGroupBlendControls();
        } else {
            groupTransport.setVisibility(grouping && fieldMode() ? View.VISIBLE : View.GONE);
        }
    }

    private void unassignGroup() {
        if (groupTouchInProgress()) return;
        long now = SystemClock.uptimeMillis();
        for (GestureEngine.Lane lane : engine.lanes) {
            if (lane.group == engine.activeGroup) engine.assignGroup(lane, GestureEngine.NO_GROUP, now);
        }
        updateAfterLoopEdit(now);
    }

    private void editGroupMotion(boolean clear) {
        if (groupTouchInProgress()) return;
        long now = SystemClock.uptimeMillis();
        GestureGroupMotion motion = engine.activeGroupMotion();
        if (clear) motion.load(null, now);
        else motion.toggle(now);
        updateGroupMotionOutput(now);
    }

    private void changeGroupRate(float rate) {
        if (groupTouchInProgress()) return;
        long now = SystemClock.uptimeMillis();
        engine.activeGroupMotion().setSpeed(rate, now);
        updateGroupMotionOutput(now);
    }

    private void cycleGroupDirection() {
        if (groupTouchInProgress()) return;
        long now = SystemClock.uptimeMillis();
        GestureGroupMotion motion = engine.activeGroupMotion();
        motion.setDirection(nextDirection(motion.translation().direction), now);
        updateGroupMotionOutput(now);
    }

    private void updateGroupMotionOutput(long now) {
        engine.updateGroupPlayback(now);
        updateAutomationOutput(now);
    }

    private void buildInspector(LinearLayout root) {
        boolean thor = thorBuild();
        LinearLayout drawer = new LinearLayout(this);
        drawer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout time = new LinearLayout(this);
        time.setGravity(Gravity.CENTER_VERTICAL);
        speedLabel = label("", 12, INK);
        time.addView(speedLabel);
        speedBar = slider(16, progress -> changeSpeed(
                (float) Math.pow(2, (progress - 8) / 4f)));
        time.addView(speedBar, new LinearLayout.LayoutParams(0, dp(38), 1));
        directionButton = button("");
        fixButtonWidth(directionButton, "Forward", "Reverse", "Ping-pong");
        directionButton.setOnClickListener(view -> cycleDirection());
        if (!thor) appendButton(time, directionButton);
        seamButton = button("");
        fixButtonWidth(seamButton, "Retrigger", "Continuous");
        seamButton.setOnClickListener(view -> toggleSeam());
        if (!thor) appendButton(time, seamButton);

        LinearLayout controlsTiming = new LinearLayout(this);
        controlsTiming.setGravity(Gravity.CENTER_VERTICAL);
        controlsSpeedLabel = label("", 12, INK);
        controlsTiming.addView(controlsSpeedLabel, new LinearLayout.LayoutParams(dp(thor ? 90 : 145), -2));
        controlsSpeedBar = slider(16, progress -> changeAutomationSpeed(false,
                (float) Math.pow(2, (progress - 8) / 4f)));
        controlsSpeedBar.setContentDescription("Scale and rotation automation speed");
        controlsTiming.addView(controlsSpeedBar, new LinearLayout.LayoutParams(0, dp(38), 1));
        controlsDirectionButton = button("Forward");
        fixButtonWidth(controlsDirectionButton, "Forward", "Reverse", "Ping-pong");
        controlsDirectionButton.setContentDescription("Scale and rotation automation direction");
        controlsDirectionButton.setOnClickListener(view -> cycleAutomationDirection(false));
        if (!thor) appendButton(controlsTiming, controlsDirectionButton);

        LinearLayout translationTiming = new LinearLayout(this);
        translationTiming.setGravity(Gravity.CENTER_VERTICAL);
        translationSpeedLabel = label("", 12, INK);
        translationTiming.addView(translationSpeedLabel, new LinearLayout.LayoutParams(dp(thor ? 90 : 145), -2));
        translationSpeedBar = slider(16, progress -> changeAutomationSpeed(true,
                (float) Math.pow(2, (progress - 8) / 4f)));
        translationSpeedBar.setContentDescription("XY automation speed");
        translationTiming.addView(translationSpeedBar, new LinearLayout.LayoutParams(0, dp(38), 1));
        translationDirectionButton = button("Forward");
        fixButtonWidth(translationDirectionButton, "Forward", "Reverse", "Ping-pong");
        translationDirectionButton.setContentDescription("XY automation direction");
        translationDirectionButton.setOnClickListener(view -> cycleAutomationDirection(true));
        if (!thor) appendButton(translationTiming, translationDirectionButton);
        LinearLayout geometry = new LinearLayout(this);
        geometry.setGravity(Gravity.CENTER_VERTICAL);
        gainLabel = label("", 12, INK);
        geometry.addView(gainLabel);
        gainBar = slider(32, progress -> updateZGain(progress / 8f));
        geometry.addView(gainBar, new LinearLayout.LayoutParams(0, dp(38), 1));
        normalizeZButton = button("Normalize Z");
        normalizeZButton.setOnClickListener(view -> normalizeZ());
        if (!thor) appendButton(geometry, normalizeZButton);
        Button resetPath = button(thor ? "Reset base" : "Reset");
        resetPath.setContentDescription("Reset path, Z normalization, and Z gain");
        resetPath.setOnClickListener(view -> changePlacement(GestureEngine.Placement.IDENTITY, true));
        if (!thor) appendButton(geometry, resetPath);
        takeoverButton = button("Takeover");
        fixButtonWidth(takeoverButton, "Takeover", "Armed");
        takeoverButton.setOnClickListener(view -> {
            if (selection >= 0) armTakeover(selection);
        });
        if (!thor) appendButton(geometry, takeoverButton);

        LinearLayout transform = new LinearLayout(this);
        transform.setGravity(Gravity.CENTER_VERTICAL);
        scaleLabel = label("", 12, INK);
        scaleLabel.setAllCaps(thor);
        transform.addView(scaleLabel, new LinearLayout.LayoutParams(dp(thor ? 90 : 66), -2));
        scaleBar = slider(200, progress -> changeScaleOrAngle(progress, true),
                () -> beginLaneSlider(true), keep -> finishLaneSlider(true, keep));
        scaleBar.setContentDescription("Path scale");
        transform.addView(scaleBar, new LinearLayout.LayoutParams(0, dp(38), 1));
        LinearLayout angleField = thor ? new LinearLayout(this) : transform;
        angleField.setGravity(Gravity.CENTER_VERTICAL);
        angleLabel = label("", 12, INK);
        angleLabel.setAllCaps(thor);
        angleField.addView(angleLabel, new LinearLayout.LayoutParams(dp(thor ? 90 : 70), -2));
        angleBar = slider(360, progress -> changeScaleOrAngle(progress, false),
                () -> beginLaneSlider(false), keep -> finishLaneSlider(false, keep));
        angleBar.setContentDescription("Path rotation angle");
        angleField.addView(angleBar, new LinearLayout.LayoutParams(0, dp(38), 1));
        controlsButton = button(thor ? "Play" : "Controls empty");
        fixAutomationWidth(controlsButton, "Controls");
        controlsButton.setOnClickListener(view -> editControls(false));
        clearControlsButton = button(thor ? "Clear" : "Clear controls");
        clearControlsButton.setContentDescription("Clear scale and rotation automation");
        clearControlsButton.setOnClickListener(view -> editControls(true));
        translationButton = button(thor ? "Play" : "XY empty");
        fixAutomationWidth(translationButton, "XY");
        translationButton.setOnClickListener(view -> editTranslation(false));
        clearTranslationButton = button(thor ? "Clear" : "Clear XY");
        clearTranslationButton.setContentDescription("Clear XY automation");
        clearTranslationButton.setOnClickListener(view -> editTranslation(true));
        clearPathButton = button("Delete lane");
        if (thor) clearPathButton.setTextColor(RECORD);
        clearPathButton.setContentDescription("Delete the selected lane and all of its automation");
        clearPathButton.setOnClickListener(view -> {
            if (selection >= 0) editLane(selection, true);
        });
        LinearLayout.LayoutParams layout;
        if (thor) {
            LinearLayout pathPage = loopPage(EDIT_PATH, "Path", "POSITION", "", takeoverButton, clearPathButton);
            appendLaneRow(pathPage, laneRow(time, 4, directionButton, seamButton));
            appendLaneRow(pathPage, laneRow(geometry, 4, normalizeZButton, resetPath));
            LinearLayout rotationPage = loopPage(EDIT_ROTATE, "Scale and rotation", "SCALE", "ANGLE",
                    controlsButton, clearControlsButton);
            appendLaneRow(rotationPage, laneRow(controlsTiming, 3, controlsDirectionButton));
            LinearLayout transforms = new LinearLayout(this);
            addLaneCell(transforms, transform, 3);
            addLaneCell(transforms, angleField, 3);
            appendLaneRow(rotationPage, transforms);
            LinearLayout xyPage = loopPage(EDIT_XY, "XY", "X", "Y", translationButton, clearTranslationButton);
            appendLaneRow(xyPage, laneRow(translationTiming, 3, translationDirectionButton));
            buildThorEditPages(drawer, pathPage, rotationPage, xyPage);
            layout = new LinearLayout.LayoutParams(-1, 0, 1);
        } else {
            LinearLayout timing = controlPanel(LinearLayout.VERTICAL);
            timing.addView(time);
            LinearLayout.LayoutParams controlsTimingLayout = new LinearLayout.LayoutParams(-1, -2);
            controlsTimingLayout.topMargin = dp(4);
            timing.addView(controlsTiming, controlsTimingLayout);
            LinearLayout.LayoutParams translationTimingLayout = new LinearLayout.LayoutParams(-1, -2);
            translationTimingLayout.topMargin = dp(2);
            timing.addView(translationTiming, translationTimingLayout);
            drawer.addView(timing);
            LinearLayout placement = controlPanel(LinearLayout.VERTICAL);
            placement.addView(geometry);
            placement.addView(transform);
            addPanelBelow(drawer, placement, -1);
            LinearLayout automation = controlPanel(LinearLayout.VERTICAL);
            LinearLayout controls = new LinearLayout(this);
            controls.setGravity(Gravity.CENTER_VERTICAL);
            appendButton(controls, controlsButton);
            appendButton(controls, clearControlsButton);
            automation.addView(controls);
            LinearLayout translation = new LinearLayout(this);
            appendButton(translation, translationButton);
            appendButton(translation, clearTranslationButton);
            appendButton(translation, clearPathButton);
            LinearLayout.LayoutParams translationLayout = new LinearLayout.LayoutParams(-1, -2);
            translationLayout.topMargin = dp(4);
            automation.addView(translation, translationLayout);
            addPanelBelow(drawer, automation, -1);
            layout = new LinearLayout.LayoutParams(-1, -2);
            layout.topMargin = dp(6);
        }
        root.addView(drawer, layout);
        inspector = drawer;
    }

    private LinearLayout loopPage(int index, String name, String firstLabel, String secondLabel, Button first, Button second) {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        RoutLoopTimeline timeline = new RoutLoopTimeline(this, name, firstLabel, secondLabel);
        loopTimelines[index] = timeline;
        appendLaneRow(page, laneRow(timeline, 4, first, second));
        return page;
    }

    private LinearLayout laneRow(View field, int columns, Button... buttons) {
        LinearLayout row = new LinearLayout(this);
        addLaneCell(row, field, columns);
        for (Button button : buttons) addLaneCell(row, button, 1);
        int unused = GestureEngine.LANES - columns - buttons.length;
        if (unused > 0) addLaneCell(row, new android.widget.Space(this), unused);
        return row;
    }

    private void addLaneCell(LinearLayout row, View view, int columns) {
        int gap = dp(THOR_LANE_GAP_DP);
        if (view instanceof Button) ((Button) view).setHorizontallyScrolling(false);
        // A spanning cell includes the gaps that would separate its individual columns.
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams((columns - 1) * gap, -1, columns);
        if (row.getChildCount() > 0) params.leftMargin = gap;
        row.addView(view, params);
    }

    private void appendLaneRow(LinearLayout page, LinearLayout row) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(THOR_BUTTON_HEIGHT_DP));
        if (page.getChildCount() > 0) params.topMargin = dp(THOR_LANE_GAP_DP);
        page.addView(row, params);
    }

    private void buildThorEditPages(LinearLayout drawer, View path, View rotation, View xy) {
        LinearLayout tabs = new LinearLayout(this);
        String[] labels = {"Path", "Scale / Rotate", "XY"};
        for (int i = 0; i < labels.length; i++) {
            int page = i;
            Button tab = button(labels[i]);
            tab.setOnClickListener(view -> activateThorEditPage(page));
            appendButton(tabs, tab);
            thorEditButtons[i] = tab;
        }
        drawer.addView(tabs, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout content = new FrameLayout(this);
        thorEditPages[EDIT_PATH] = path;
        thorEditPages[EDIT_ROTATE] = rotation;
        thorEditPages[EDIT_XY] = xy;
        for (View page : thorEditPages) {
            content.addView(page, new FrameLayout.LayoutParams(-1, -2));
        }
        thorEditEmpty = label("Select a lane on the Lanes page", 14, MUTED);
        thorEditEmpty.setGravity(Gravity.CENTER);
        content.addView(thorEditEmpty, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams contentLayout = new LinearLayout.LayoutParams(-1, 0, 1);
        contentLayout.topMargin = dp(3);
        drawer.addView(content, contentLayout);
        activeThorEditPage = EDIT_PATH;
    }

    private void activateThorEditPage(int page) {
        if (!thorBuild()) return;
        activeThorEditPage = page;
        refreshThorEditPage();
    }

    private void refreshThorEditPage() {
        if (!thorBuild() || thorEditEmpty == null) return;
        boolean laneReady = selectedLoop() != null && !buildingRandomPath && !grouping;
        for (int i = 0; i < thorEditPages.length; i++) {
            boolean selected = i == activeThorEditPage;
            thorEditPages[i].setVisibility(selected && laneReady ? View.VISIBLE : View.GONE);
            thorEditButtons[i].setEnabled(laneReady);
            thorEditButtons[i].setAlpha(laneReady ? 1f : .45f);
            PanelStyle.tab(thorEditButtons[i], selected, PanelStyle.ACCENT);
        }
        thorEditEmpty.setText(selection >= 0 && engine.lanes[selection].duration == 0
                ? "Lane " + (selection + 1) + " targeted for the next Path capture"
                : "Select a lane on the Lanes page");
        thorEditEmpty.setVisibility(laneReady ? View.GONE : View.VISIBLE);
        refreshLoopTimeline(selectedLoop());
    }

    private TextView addPercentLabel(LinearLayout row) {
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView view = label("", 12, INK);
        row.addView(view, new LinearLayout.LayoutParams(dp(78), -2));
        return view;
    }

    private SeekBar addPercentSlider(LinearLayout row, String description, SliderChange change) {
        SeekBar bar = slider(100, change);
        bar.setContentDescription(description);
        row.addView(bar, new LinearLayout.LayoutParams(0, dp(36), 1));
        return bar;
    }

    private void editTranslation(boolean clear) {
        GestureEngine.Lane lane = selectedLoop();
        if (lane == null) return;
        long now = SystemClock.uptimeMillis();
        if (clear) lane.translation.clear();
        else lane.translation.toggle(now);
        engine.updateLaneTransform(lane, now);
        updateAutomationOutput(now);
    }

    private int nextSeed() {
        return 1 + seeds.nextInt(999999);
    }

    private void buildRandomPathPanel(LinearLayout root) {
        LinearLayout panel = controlPanel(LinearLayout.VERTICAL);
        LinearLayout settings = new LinearLayout(this);
        settings.setPadding(dp(6), 0, dp(6), 0);
        pathWanderLabel = addPercentLabel(settings);
        setText(pathWanderLabel, "Wander 40%");
        SeekBar wander = addPercentSlider(settings, "Random path wander", progress -> {
            pathWander = progress / 100f;
            setText(pathWanderLabel, "Wander " + progress + "%");
        });
        wander.setProgress(40);
        pathDurationButton = button("4s");
        fixButtonWidth(pathDurationButton, "2s", "4s", "8s");
        pathDurationButton.setContentDescription("Random path duration");
        pathDurationButton.setOnClickListener(view -> {
            pathDuration = pathDuration >= 8000 ? 2000 : 2 * pathDuration;
            pathDurationButton.setText(pathDuration / 1000 + "s");
        });
        appendButton(settings, pathDurationButton);
        panel.addView(settings);

        LinearLayout actions = new LinearLayout(this);
        pathSeedButton = button("Seed 1");
        fixButtonWidth(pathSeedButton, "Seed 000000");
        pathSeedButton.setContentDescription("New random path seed");
        pathSeedButton.setOnClickListener(view -> {
            pathSeed = nextSeed();
            pathSeedButton.setText("Seed " + pathSeed);
        });
        appendButton(actions, pathSeedButton);
        Button undo = button("Undo point");
        undo.setOnClickListener(view -> {
            if (!pathPoints.isEmpty()) pathPoints.remove(pathPoints.size() - 1);
            makePathButton.setEnabled(pathPoints.size() >= 2);
            invalidateSurface();
        });
        appendButton(actions, undo);
        makePathButton = button("Make loop");
        makePathButton.setOnClickListener(view -> makeRandomPath());
        appendButton(actions, makePathButton);
        Button cancel = button("Cancel");
        cancel.setOnClickListener(view -> closeRandomPath());
        appendButton(actions, cancel);
        panel.addView(actions);
        addPanelBelow(root, panel, -1);
        randomPathPanel = panel;
        panel.setVisibility(View.GONE);
    }

    private void openRandomPath() {
        if (buildingRandomPath) return;
        if (engine.freeLane() == null) {
            toast("Clear a lane to make a path");
            return;
        }
        buildingRandomPath = true;
        if (thorBuild()) activateThorPage(THOR_CREATE);
        pathPoints.clear();
        pathSeed = nextSeed();
        pathSeedButton.setText("Seed " + pathSeed);
        makePathButton.setEnabled(false);
        randomPathPanel.setVisibility(View.VISIBLE);
        takeoverLane = -1;
        setGrouping(false);
        refreshEditor();
        invalidateSurface();
    }

    private void closeRandomPath() {
        buildingRandomPath = false;
        pathPoints.clear();
        randomPathPanel.setVisibility(View.GONE);
        refreshEditor();
        invalidateSurface();
    }

    private void makeRandomPath() {
        long now = SystemClock.uptimeMillis();
        GestureEngine.Lane lane = engine.generatePath(pathPoints, pathWander, pathSeed, pathDuration, now);
        if (lane == null) {
            toast("Tap at least two points and leave a lane free");
            return;
        }
        for (int i = 0; i < engine.lanes.length; i++) {
            if (engine.lanes[i] == lane) selection = i;
        }
        closeRandomPath();
        updateAfterLoopEdit(now);
        if (thorBuild()) activateThorPage(THOR_LANES);
    }

    private interface SliderChange { void update(int progress); }
    private interface SliderTouch { void update(boolean keep); }

    private SeekBar slider(int max, SliderChange change) {
        return slider(max, change, null, null);
    }

    private SeekBar slider(int max, SliderChange change, Runnable start, SliderTouch end) {
        SeekBar bar = new RoutSlider(this);
        bar.setMax(max);
        boolean[] canceled = { false };
        if (end != null) {
            bar.setOnTouchListener((view, event) -> {
                canceled[0] = event.getActionMasked() == MotionEvent.ACTION_CANCEL;
                return false;
            });
        }
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar slider, int progress, boolean user) {
                if (user) change.update(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar slider) {
                if (start != null) start.run();
            }
            @Override public void onStopTrackingTouch(SeekBar slider) {
                if (end != null) end.update(!canceled[0]);
            }
        });
        return bar;
    }

    private GestureEngine.Lane selectedLoop() {
        return selection >= 0 && engine.lanes[selection].duration > 0 ? engine.lanes[selection] : null;
    }

    private void selectLane(int index) {
        finishControllerScrub(SystemClock.uptimeMillis());
        GestureEngine.Lane lane = engine.lanes[index];
        if (grouping && (thorBuild() || fieldMode())) {
            if (lane.duration == 0 || groupTouchInProgress()) return;
            int group = lane.group == engine.activeGroup ? GestureEngine.NO_GROUP : engine.activeGroup;
            long now = SystemClock.uptimeMillis();
            engine.assignGroup(lane, group, now);
            updateAfterLoopEdit(now);
            return;
        }
        if (lane.duration == 0 && !fieldMode()) return;
        boolean openEditor = thorBuild() && activeThorPage != THOR_LANES;
        selection = selection == index && !openEditor ? -1 : index;
        if (openEditor) activateThorPage(THOR_LANES);
        takeoverLane = -1;
        if (selection == index && lane.duration == 0) {
            touchReadout.setText("Lane " + (index + 1)
                    + " targeted  ·  choose Path + Capture on, then draw above");
        } else if (fieldMode()) {
            touchReadout.setText("Tap a lane to edit  ·  hold to take over");
        }
        refreshLanes();
        refreshEditor();
        invalidateSurface();
    }

    private void armTakeover(int index) {
        if (!engine.lanes[index].playing || engine.lanes[index].pointer >= 0) return;
        selection = index;
        setGrouping(false);
        takeoverLane = takeoverLane == index ? -1 : index;
        touchReadout.setText(takeoverLane < 0 ? "Takeover canceled"
                : "Touch the field to take over lane " + (index + 1));
        refreshEditor();
        invalidateSurface();
    }

    private void changeSpeed(float speed) {
        GestureEngine.Lane lane = selectedLoop();
        if (lane != null) changeTransport(lane, speed, lane.direction, lane.retrigger);
    }

    private void changeAutomationSpeed(boolean translation, float speed) {
        GestureEngine.Lane lane = selectedLoop();
        if (lane == null) return;
        GestureAutomation track = translation ? lane.translation : lane.controls;
        long now = SystemClock.uptimeMillis();
        track.setSpeed(speed, now);
        updateAutomationOutput(now);
    }

    private void cycleAutomationDirection(boolean translation) {
        GestureEngine.Lane lane = selectedLoop();
        if (lane == null) return;
        GestureAutomation track = translation ? lane.translation : lane.controls;
        long now = SystemClock.uptimeMillis();
        track.setDirection(nextDirection(track.direction), now);
        updateAutomationOutput(now);
    }

    private void cycleDirection() {
        GestureEngine.Lane lane = selectedLoop();
        if (lane == null) return;
        changeTransport(lane, lane.speed, nextDirection(lane.direction), lane.retrigger);
    }

    private static GestureEngine.Direction nextDirection(GestureEngine.Direction current) {
        GestureEngine.Direction[] directions = GestureEngine.Direction.values();
        return directions[(current.ordinal() + 1) % directions.length];
    }

    private void toggleSeam() {
        GestureEngine.Lane lane = selectedLoop();
        if (lane != null) changeTransport(lane, lane.speed, lane.direction, !lane.retrigger);
    }

    private void changeTransport(GestureEngine.Lane lane, float speed,
                                 GestureEngine.Direction direction, boolean retrigger) {
        long now = SystemClock.uptimeMillis();
        engine.setTransport(lane, speed, direction, retrigger, now);
        updateAfterLoopEdit(now);
    }

    private void updateZGain(float gain) {
        GestureEngine.Lane lane = selectedLoop();
        if (lane == null) return;
        GestureEngine.Placement p = lane.placement;
        changePlacement(new GestureEngine.Placement(p.dx, p.dy, p.scale, p.angle,
                gain, p.zLow, p.zHigh), true);
    }

    private void normalizeZ() {
        GestureEngine.Lane lane = selectedLoop();
        if (lane == null) return;
        long now = SystemClock.uptimeMillis();
        if (!engine.normalizeZ(lane, now)) {
            toast("Pressure range is too narrow to normalize");
            return;
        }
        touchReadout.setText(String.format(Locale.US, "Z %.2f–%.2f expanded to full range",
                lane.placement.zLow, lane.placement.zHigh));
        updateAfterLoopEdit(now);
    }

    private void beginLaneSlider(boolean scale) {
        if (!scaleTracking && !angleTracking) {
            sliderLane = selectedLoop();
            laneSliderCanceled = false;
            if (sliderLane != null && surface.editCaptureLane == sliderLane) sliderLane = null;
            captureLaneSliders = capture && captureControls && fieldMode();
            if (sliderLane != null) {
                long now = SystemClock.uptimeMillis();
                if (captureLaneSliders) engine.beginControls(sliderLane, now);
                else if (sliderLane.controls.playing) engine.editControls(sliderLane, now, false);
            }
        }
        if (scale) scaleTracking = true;
        else angleTracking = true;
        nextFrame();
    }

    private void finishLaneSlider(boolean scale, boolean keep) {
        laneSliderCanceled |= !keep;
        if (scale) scaleTracking = false;
        else angleTracking = false;
        long now = SystemClock.uptimeMillis();
        if (scaleTracking || angleTracking) {
            if (sliderLane != null && captureLaneSliders) {
                engine.releaseControl(sliderLane, now,
                        scale ? GestureAutomation.FIRST : GestureAutomation.SECOND);
                updateAutomationOutput(now);
            }
            return;
        }
        if (sliderLane != null && captureLaneSliders) {
            engine.finishControls(sliderLane, now, !laneSliderCanceled);
        }
        sliderLane = null;
        captureLaneSliders = false;
        updateAutomationOutput(now);
    }

    private void changeScaleOrAngle(int progress, boolean scale) {
        GestureEngine.Lane lane = scaleTracking || angleTracking ? sliderLane : selectedLoop();
        if (lane == null || lane.duration == 0) return;
        if (captureLaneSliders && !lane.controls.recording()) return;
        float nextScale = scale ? (float) Math.pow(2, (progress - 120) / 40f)
                : GestureEngine.controlScale(lane);
        float nextAngle = scale ? GestureEngine.controlAngle(lane)
                : (float) Math.toRadians(progress - 180);
        long now = SystemClock.uptimeMillis();
        engine.setControls(lane, nextScale, nextAngle, now,
                scale ? GestureAutomation.FIRST : GestureAutomation.SECOND);
        updateAutomationOutput(now);
    }

    private void refreshTransform(GestureEngine.Lane lane) {
        float scale = GestureEngine.controlScale(lane);
        int scaleProgress = Math.round(120 + 40 * (float) (Math.log(scale) / Math.log(2)));
        if (!scaleTracking) scaleBar.setProgress(scaleProgress);
        int degrees = (int) Math.round(Math.toDegrees(GestureEngine.controlAngle(lane)));
        if (!angleTracking) angleBar.setProgress(degrees + 180);
        setText(scaleLabel, String.format(Locale.US, "Scale %.2f×", scale));
        setText(angleLabel, "Angle " + degrees + "°");
    }

    private void refreshCapture() {
        captureButton.setText(capture ? "● Capture on" : "Capture off");
        captureButton.setTextColor(capture ? (thorBuild() ? PanelStyle.BACK : BACKGROUND) : INK);
        setButtonFill(captureButton, capture ? RECORD : SURFACE);
        invalidateSurface();
    }

    private boolean editingSelectedPath() {
        return fieldMode() && capture && captureControls && !grouping
                && !buildingRandomPath && selectedLoop() != null;
    }

    private void editControls(boolean clear) {
        GestureEngine.Lane lane = selectedLoop();
        if (lane == null) return;
        long now = SystemClock.uptimeMillis();
        engine.editControls(lane, now, clear);
        updateAutomationOutput(now);
    }

    private void updateAutomationOutput(long now) {
        flushMidi(now);
        refreshAutomation();
        invalidateSurface();
        if (selection >= 0) laneTiles[selection].invalidate();
        nextFrame();
    }

    private void refreshAutomation() {
        if (grouping) {
            GestureGroupMotion motion = engine.activeGroupMotion();
            if (thorBuild()) {
                if (!groupBlendVisible) {
                    groupShapeTimeline.showAutomation(motion.shape(), PanelStyle.ACCENT);
                    groupXyTimeline.showAutomation(motion.translation(), PanelStyle.ACCENT);
                    refreshLoopActions(motion.translation(), "group", groupMotionButton, clearGroupMotionButton);
                    refreshAutomationTiming(motion.translation(), "RATE",
                            groupRateLabel, groupRateBar, groupDirectionButton);
                }
            } else {
                refreshAutomationButtons(motion.duration(), motion.recording(), motion.playing(),
                        "Group motion", groupMotionButton, clearGroupMotionButton);
            }
        }
        GestureEngine.Lane lane = selectedLoop();
        boolean thor = thorBuild();
        if (lane != null) refreshTransform(lane);
        if (lane != null || thor) {
            GestureAutomation rotation = lane == null ? null : lane.controls;
            GestureAutomation xy = lane == null ? null : lane.translation;
            refreshAutomationTiming(rotation, thor ? "RATE" : "Scale/rotate",
                    controlsSpeedLabel, controlsSpeedBar, controlsDirectionButton);
            refreshAutomationTiming(xy, thor ? "RATE" : "XY",
                    translationSpeedLabel, translationSpeedBar, translationDirectionButton);
            if (thor) {
                clearPathButton.setEnabled(lane != null && !lane.capturing);
                refreshLoopActions(rotation, "scale and rotation", controlsButton, clearControlsButton);
                refreshLoopActions(xy, "XY", translationButton, clearTranslationButton);
                refreshLoopTimeline(lane);
            } else {
                refreshAutomationButtons(rotation, "Controls", controlsButton, clearControlsButton);
                refreshAutomationButtons(xy, "XY", translationButton, clearTranslationButton);
            }
        }
    }

    private void refreshLoopTimeline(GestureEngine.Lane lane) {
        if (lane == null || activeThorPage != THOR_LANES) return;
        RoutLoopTimeline timeline = loopTimelines[activeThorEditPage];
        if (timeline == null || !timeline.isShown()) return;
        int color = COLORS[selection];
        if (activeThorEditPage == EDIT_PATH)
            timeline.showPath(lane.duration, Math.round(engine.playhead(lane) * lane.duration), color);
        else timeline.showAutomation(activeThorEditPage == EDIT_ROTATE ? lane.controls : lane.translation, color);
    }

    private static void refreshLoopActions(GestureAutomation track, String name, Button play, Button clear) {
        boolean recording = track != null && track.recording();
        boolean available = track != null && track.take != null && !recording;
        play.setEnabled(available);
        clear.setEnabled(available);
        String action = recording ? "Recording" : available && track.playing ? "Pause" : "Play";
        setText(play, action);
        String description = action + " " + name + " automation";
        if (!description.contentEquals(play.getContentDescription() == null ? "" : play.getContentDescription()))
            play.setContentDescription(description);
    }

    private static void refreshAutomationButtons(GestureAutomation track, String title,
                                                 Button transport, Button clear) {
        refreshAutomationButtons(track.take == null ? 0 : track.take.duration, track.recording(),
                track.playing, title, transport, clear);
    }

    private static void refreshAutomationTiming(GestureAutomation track, String title,
                                                TextView label, SeekBar bar, Button direction) {
        boolean available = track != null && track.take != null && !track.recording();
        float speed = track == null ? 1 : track.speed;
        setText(label, available ? String.format(Locale.US, "%s %.2f×", title, speed)
                : title + " —");
        bar.setProgress(Math.round(8f + 4f * (float) (Math.log(speed) / Math.log(2))));
        bar.setEnabled(available);
        bar.setAlpha(available ? 1 : .45f);
        direction.setText(track == null ? "Forward" : track.direction.label);
        direction.setEnabled(available);
        direction.setAlpha(available ? 1 : .45f);
    }

    private static void refreshAutomationButtons(int duration, boolean recording, boolean playing,
                                                 String title, Button transport, Button clear) {
        boolean saved = duration > 0 && !recording;
        transport.setEnabled(saved);
        clear.setEnabled(saved);
        String text = recording ? "● " + title + (duration == 0 ? " recording" : " overdub")
                : duration == 0 ? title + " empty"
                : (playing ? "Ⅱ " : "▶ ") + title + " · "
                    + String.format(Locale.US, "%.1fs", duration / 1000f);
        setText(transport, text);
    }

    private static void setText(TextView view, String value) {
        if (!value.contentEquals(view.getText())) view.setText(value);
    }

    private void changePlacement(GestureEngine.Placement placement, boolean refreshControls) {
        GestureEngine.Lane lane = selectedLoop();
        if (lane == null) return;
        long now = SystemClock.uptimeMillis();
        engine.setPlacement(lane, placement, now);
        flushMidi(now);
        if (refreshControls) refreshEditor();
        else refreshTransform(lane);
        invalidateSurface();
        if (selection >= 0) laneTiles[selection].invalidate();
        nextFrame();
    }

    private void refreshEditor() {
        GestureEngine.Lane lane = selectedLoop();
        boolean emptyTarget = selection >= 0 && engine.lanes[selection].duration == 0;
        if (takeoverLane >= 0 && !engine.lanes[takeoverLane].playing) takeoverLane = -1;
        if (thorBuild()) {
            boolean editorAvailable = (lane != null || emptyTarget)
                    && !buildingRandomPath && !grouping;
            inspector.setVisibility(editorAvailable ? View.VISIBLE : View.GONE);
            refreshThorEditPage();
        } else {
            inspector.setVisibility(lane == null || buildingRandomPath || grouping
                    ? View.GONE : View.VISIBLE);
        }
        pathToolbar.setVisibility(fieldMode() ? View.VISIBLE : View.GONE);
        refreshGroupControls();
        randomPathPanel.setVisibility(buildingRandomPath && fieldMode() ? View.VISIBLE : View.GONE);
        rings.select(selection);
        space.select(selection);
        refreshAutomation();
        if (lane != null) {
            speedLabel.setText(String.format(Locale.US, thorBuild() ? "RATE %.2f×" : "%.2f×", lane.speed));
            speedBar.setProgress(Math.round(8f + 4f * (float) (Math.log(lane.speed) / Math.log(2))));
            speedBar.setContentDescription("Playback speed");
            directionButton.setText(lane.direction.label);
            seamButton.setText(lane.retrigger ? "Retrigger" : "Continuous");
            GestureEngine.Placement placement = lane.placement;
            boolean normalizedZ = placement.zLow > .0005f || placement.zHigh < .9995f;
            gainLabel.setText(normalizedZ
                    ? String.format(Locale.US, "Z %.2f–%.2f · %.2f×",
                        placement.zLow, placement.zHigh, placement.zGain)
                    : String.format(Locale.US, "Z %.2f×", placement.zGain));
            gainBar.setProgress(Math.round(lane.placement.zGain * 8f));
            gainBar.setContentDescription("Loop Z gain");
            normalizeZButton.setContentDescription(normalizedZ
                    ? String.format(Locale.US, "Normalize pressure; current low %.2f, high %.2f",
                        placement.zLow, placement.zHigh)
                    : "Normalize recorded pressure to the full Z range");
            setButtonFill(normalizeZButton, normalizedZ ? TRANSPORT_ACTIVE : SURFACE);
            takeoverButton.setEnabled(fieldMode() && lane.playing && lane.pointer < 0);
            takeoverButton.setAlpha(fieldMode() ? 1 : .45f);
            takeoverButton.setText(takeoverLane == selection ? "Armed" : "Takeover");
        }
        for (LaneTile tile : laneTiles) tile.invalidate();
    }

    private interface SceneWork<T> { T run() throws IOException; }
    private interface SceneResult<T> { void accept(T value); }

    private <T> void runSceneWork(String failure, SceneWork<T> work, SceneResult<T> finished) {
        if (sceneWorkPending) {
            toast("Scene operation in progress");
            return;
        }
        sceneWorkPending = true;
        SCENE_FILES.execute(() -> {
            try {
                T value = work.run();
                handler.post(() -> {
                    sceneWorkPending = false;
                    if (!isDestroyed() && !isFinishing()) finished.accept(value);
                });
            } catch (IOException | RuntimeException error) {
                Log.w(TAG, failure, error);
                handler.post(() -> {
                    sceneWorkPending = false;
                    if (!isDestroyed() && !isFinishing()) toast(failure);
                });
            }
        });
    }

    private void showScenes() {
        runSceneWork("Could not open the scene library", scenes::list, this::showSceneLibrary);
    }

    private void showSceneLibrary(List<RoutSceneLibrary.Entry> entries) {
        LinearLayout body = controlPanel(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(4), dp(16), dp(8));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Scenes")
                .setView(body).setNegativeButton("Close", null).create();

        LinearLayout actions = new LinearLayout(this);
        Button create = button("New Scene");
        create.setOnClickListener(view -> {
            dialog.dismiss();
            nameScene("Save new scene", "Scene " + (entries.size() + 1), name -> {
                GestureScenes.Scene working = snapshotScene();
                runSceneWork("Could not save the scene", () -> scenes.save(name, working), entry -> {
                    toast("Saved " + entry.name);
                    showScenes();
                });
            });
        });
        appendButton(actions, create);
        Button project = button("Project");
        project.setOnClickListener(view -> {
            dialog.dismiss();
            showProjectOptions();
        });
        appendButton(actions, project);
        body.addView(actions, new LinearLayout.LayoutParams(-1, -2));

        if (entries.isEmpty()) {
            TextView empty = label("No saved scenes", 14, MUTED);
            empty.setGravity(Gravity.CENTER);
            body.addView(empty, new LinearLayout.LayoutParams(-1, dp(60)));
        } else {
            ListView list = new ListView(this);
            list.setDivider(new ColorDrawable(SURFACE_EDGE));
            list.setDividerHeight(dp(1));
            ArrayAdapter<RoutSceneLibrary.Entry> adapter = new ArrayAdapter<RoutSceneLibrary.Entry>(
                    this, android.R.layout.simple_list_item_1, entries) {
                @Override public View getView(int position, View recycled, ViewGroup parent) {
                    TextView row = recycled instanceof TextView ? (TextView) recycled : label("", 14, INK);
                    row.setText(getItem(position).name);
                    row.setSingleLine();
                    row.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(8), 0, dp(8), 0);
                    row.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1, dp(42)));
                    return row;
                }
            };
            list.setAdapter(adapter);
            list.setOnItemClickListener((parent, row, position, id) -> {
                dialog.dismiss();
                showSceneActions(adapter.getItem(position));
            });
            if (entries.size() > 6) {
                EditText search = new EditText(this);
                search.setSingleLine();
                search.setHint("Find a scene");
                search.setInputType(InputType.TYPE_CLASS_TEXT);
                search.addTextChangedListener(new TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
                    @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                        adapter.getFilter().filter(text);
                    }
                    @Override public void afterTextChanged(Editable text) { }
                });
                body.addView(search, new LinearLayout.LayoutParams(-1, dp(43)));
                body.setFocusableInTouchMode(true);
                body.requestFocus();
            }
            int maxHeight = Math.min(dp(240), getResources().getDisplayMetrics().heightPixels / 2);
            body.addView(list, new LinearLayout.LayoutParams(-1,
                    Math.min(maxHeight, entries.size() * dp(43))));
        }
        dialog.show();
        squareDialog(dialog);
    }

    private void showSceneActions(RoutSceneLibrary.Entry entry) {
        String[] labels = {"Recall", "Update from current", "Rename", "Delete"};
        AlertDialog actions = new AlertDialog.Builder(this).setTitle(entry.name)
                .setItems(labels, (dialog, which) -> {
                    switch (which) {
                        case 0:
                            runSceneWork("Could not recall the scene", () -> scenes.read(entry), this::loadScene);
                            break;
                        case 1:
                            confirmSceneAction("Update " + entry.name + "?", "Update", () -> {
                                GestureScenes.Scene working = snapshotScene();
                                runSceneWork("Could not update the scene", () -> {
                                    scenes.update(entry, working);
                                    return entry;
                                }, ignored -> showScenes());
                            });
                            break;
                        case 2:
                            nameScene("Rename scene", entry.name, name ->
                                    runSceneWork("Could not rename the scene", () -> scenes.rename(entry, name),
                                            ignored -> showScenes()));
                            break;
                        case 3:
                            confirmSceneAction("Delete " + entry.name + "?", "Delete", () ->
                                    runSceneWork("Could not delete the scene", () -> {
                                        scenes.delete(entry);
                                        return entry;
                                    }, ignored -> showScenes()));
                            break;
                    }
                })
                .setNegativeButton("Back", (dialog, which) -> showScenes()).show();
        squareDialog(actions);
    }

    private void nameScene(String title, String proposed, SceneResult<String> accept) {
        LinearLayout body = new LinearLayout(this);
        body.setPadding(dp(16), 0, dp(16), 0);
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(RoutSceneLibrary.MAX_NAME)});
        input.setText(proposed);
        input.setSelectAllOnFocus(true);
        input.setHint("Scene name");
        body.addView(input, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(title).setView(body)
                .setPositiveButton("Save", null).setNegativeButton("Cancel", (view, which) -> showScenes()).create();
        dialog.show();
        squareDialog(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String name = input.getText().toString().trim();
            if (name.isEmpty()) {
                input.setError("Enter a scene name");
                return;
            }
            dialog.dismiss();
            accept.accept(name);
        });
        input.requestFocus();
        if (dialog.getWindow() != null) dialog.getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }

    private void confirmSceneAction(String title, String action, Runnable confirmed) {
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(title)
                .setPositiveButton(action, (view, which) -> confirmed.run())
                .setNegativeButton("Cancel", null).show();
        squareDialog(dialog);
    }

    private File pendingVideos() { return new File(getFilesDir(), "recordings"); }

    private String videoModeText() { return videoBoth ? "Both screens" : "Upper only"; }

    private void refreshVideoButtons() {
        if (videoButton == null) return;
        videoModeButton.setText(videoModeText());
        videoModeButton.setEnabled(video == null && !videoFinishing);
        videoButton.setEnabled(!videoFinishing);
        videoButton.setText(videoFinishing ? "Saving…" : video == null ? "Record MP4" : "Stop MP4");
    }

    private void startVideo() {
        if (video != null || videoFinishing) return;
        Window upper = getWindow();
        Window lower = videoBoth && thorPresentation != null ? thorPresentation.getWindow() : null;
        if (videoBoth && lower == null) {
            toast("Open the lower screen to record both screens");
            return;
        }
        Rect upperBounds = videoBounds(upper);
        Rect lowerBounds = lower == null ? null : videoBounds(lower);
        if (upperBounds.isEmpty() || lowerBounds != null && lowerBounds.isEmpty()) {
            toast("Wait for the screens to finish opening");
            return;
        }
        RoutScreenVideo.Source source = new RoutScreenVideo.Source(
                upper, upperBounds, lower, lowerBounds, controller.capture);
        String timestamp = new SimpleDateFormat("yyyy-MM-dd_HHmmss-SSS", Locale.US).format(new Date());
        File target = new File(pendingVideos(), "ROUT-" + timestamp + ".mp4");
        String tree = linkedTree();
        video = new RoutVideo(source, target, (file, error) -> finishVideo(file, error, tree));
        refreshVideoButtons();
    }

    private static Rect videoBounds(Window window) {
        View decor = window.getDecorView();
        return new Rect(0, 0, decor.getWidth(), decor.getHeight());
    }

    private void stopVideo() {
        if (video == null) return;
        video.stop();
        videoFinishing = true;
        refreshVideoButtons();
    }

    private void finishVideo(File file, Exception error, String tree) {
        String message;
        if (error != null) {
            Log.w(TAG, "Screen recording failed", error);
            message = "Could not save the video";
        } else if (file == null) message = "No video frames recorded";
        else if (tree == null) message = "Video ready in Web transfer";
        else {
            try (InputStream input = new FileInputStream(file)) {
                RoutDocuments folder = RoutDocuments.open(getContentResolver(), Uri.parse(tree));
                String name = folder.receive(file.getName(), file.length(), input, true);
                if (!file.delete()) Log.w(TAG, "Could not clear the saved video from pending recordings");
                message = "Saved " + name;
            } catch (IOException | RuntimeException failure) {
                Log.w(TAG, "Could not copy the video to Documents", failure);
                message = "Video ready in Web transfer. Check the ROUT folder to save future videos.";
            }
        }
        String result = message;
        handler.post(() -> {
            video = null;
            videoFinishing = false;
            if (isDestroyed() || isFinishing()) return;
            refreshVideoButtons();
            if (started) toast(result);
        });
    }

    private String linkedTree() { return getPreferences(MODE_PRIVATE).getString(PROJECT_TREE, null); }

    private void showWebOptions() {
        if (webShare != null) {
            showWebAddress();
            return;
        }
        if (webStarting) return;
        AlertDialog choice = new AlertDialog.Builder(this).setTitle("Web transfer")
                .setItems(new String[] {"Share over Wi-Fi", "Share over USB", "Choose ROUT folder"}, (view, index) -> {
                    if (index == 2) chooseBackupFolder();
                    else startWebShare(index == 0);
                }).setNegativeButton("Close", null).show();
        squareDialog(choice);
    }

    private void startWebShare(boolean wifi) {
        String tree = linkedTree();
        int request = ++webRequest;
        webStarting = true;
        SCENE_FILES.execute(() -> {
            RoutWebShare opened = null;
            String error = null;
            try {
                InetAddress address = wifi ? wifiAddress() : InetAddress.getByName("127.0.0.1");
                RoutDocuments folder = tree == null ? null : RoutDocuments.open(getContentResolver(), Uri.parse(tree));
                opened = new RoutWebShare(getAssets()::open, address, RoutWebShare.PORT,
                        new RoutTransferLibrary(getContentResolver(), folder, pendingVideos()));
            } catch (IOException | RuntimeException failure) {
                Log.w(TAG, "Web transfer could not start", failure);
                error = failure.getMessage();
            }
            RoutWebShare server = opened;
            String issue = error;
            handler.post(() -> {
                if (request != webRequest || !started || isFinishing()) {
                    if (server != null) server.close();
                    return;
                }
                webStarting = false;
                webShare = server;
                if (server == null) toast(issue == null ? "Could not start Web transfer" : issue);
                else showWebAddress();
            });
        });
    }

    private InetAddress wifiAddress() throws IOException {
        ConnectivityManager manager = getSystemService(ConnectivityManager.class);
        if (manager != null) {
            for (Network network : manager.getAllNetworks()) {
                NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
                if (capabilities == null || !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue;
                LinkProperties properties = manager.getLinkProperties(network);
                if (properties == null) continue;
                for (LinkAddress link : properties.getLinkAddresses()) {
                    InetAddress address = link.getAddress();
                    if (address instanceof Inet4Address && !address.isLinkLocalAddress() && !address.isLoopbackAddress())
                        return address;
                }
            }
        }
        throw new IOException("Connect the Thor to Wi-Fi first");
    }

    private void showWebAddress() {
        String instructions = webShare.wifi ? "Open this address on the same Wi-Fi\n" + webShare.url()
                : "Connect over USB with USB debugging on. Run this on your computer\n"
                        + "python3 ROUT-USB-Share.py\nhttp://127.0.0.1:8768/";
        instructions += "\n\nPairing code  " + webShare.code;
        if (linkedTree() == null) instructions += "\n\nChoose a ROUT folder before sending files to the Thor.";
        webDialog = new AlertDialog.Builder(this)
                .setTitle(webShare.wifi ? "Web transfer over Wi-Fi" : "Web transfer over USB")
                .setMessage(instructions)
                .setPositiveButton("Done", null)
                .setNegativeButton("Stop sharing", (view, which) -> stopWebShare()).show();
        webDialog.setOnDismissListener(view -> webDialog = null);
        squareDialog(webDialog);
    }

    private void stopWebShare() {
        webRequest++;
        webStarting = false;
        if (webShare != null) {
            webShare.close();
            webShare = null;
        }
        if (webDialog != null) webDialog.dismiss();
    }

    private void showProjectOptions() {
        boolean linked = getPreferences(MODE_PRIVATE).contains(PROJECT_TREE);
        String[] options = {"Back up project", "Restore project", linked ? "Change backup folder" : "Choose backup folder"};
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("ROUT project")
                .setItems(options, (view, which) -> {
                    if (which == 0 && linked) backupProject();
                    else if (which == 1) chooseProject();
                    else chooseBackupFolder();
                })
                .setNegativeButton("Back", (view, which) -> showScenes()).show();
        squareDialog(dialog);
    }

    private void chooseBackupFolder() {
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("ROUT folder")
                .setMessage("Choose Documents in Android Files. ROUT creates s3g ROUT inside it for project backups, recordings and browser transfer.")
                .setPositiveButton("Choose folder", (view, which) -> openFiles(
                        new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                                .addFlags(FOLDER_ACCESS | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                                        | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION),
                        RoutDocuments.DOCUMENTS, CHOOSE_ROUT_FOLDER))
                .setNegativeButton("Cancel", null).show();
        squareDialog(dialog);
    }

    private void chooseProject() {
        String linked = getPreferences(MODE_PRIVATE).getString(PROJECT_FOLDER, null);
        Uri start = linked == null ? RoutDocuments.DOCUMENTS : Uri.parse(linked);
        openFiles(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), start, OPEN_ROUT_PROJECT);
    }

    private void openFiles(Intent intent, Uri initial, int request) {
        if (Build.VERSION.SDK_INT >= 26) intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, initial);
        try {
            startActivityForResult(intent, request);
        } catch (ActivityNotFoundException unavailable) {
            toast("Android Files is unavailable");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (request == CHOOSE_ROUT_FOLDER) {
            if ((data.getFlags() & FOLDER_ACCESS) != FOLDER_ACCESS) {
                toast("Choose a folder ROUT can read and write");
                return;
            }
            runSceneWork("Could not set up the ROUT backup folder", () -> {
                RoutDocuments documents = RoutDocuments.open(getContentResolver(), uri);
                getContentResolver().takePersistableUriPermission(uri, FOLDER_ACCESS);
                String previous = getPreferences(MODE_PRIVATE).getString(PROJECT_TREE, null);
                getPreferences(MODE_PRIVATE).edit().putString(PROJECT_TREE, uri.toString())
                        .putString(PROJECT_FOLDER, documents.root.toString()).apply();
                if (previous != null && !previous.equals(uri.toString())) {
                    try {
                        getContentResolver().releasePersistableUriPermission(Uri.parse(previous), FOLDER_ACCESS);
                    } catch (SecurityException unavailable) {
                        Log.w(TAG, "Previous backup folder grant was already unavailable", unavailable);
                    }
                }
                return documents;
            }, ignored -> {
                toast("ROUT backup folder ready");
                showProjectOptions();
            });
        } else if (request == OPEN_ROUT_PROJECT) {
            AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Restore ROUT project?")
                    .setMessage("Restoring adds the saved scenes to your library and opens the backup’s working lanes and MIDI settings.")
                    .setPositiveButton("Restore", (view, which) -> restoreProject(uri))
                    .setNegativeButton("Cancel", null).show();
            squareDialog(dialog);
        }
    }

    private void backupProject() {
        String tree = getPreferences(MODE_PRIVATE).getString(PROJECT_TREE, null);
        if (tree == null) {
            chooseBackupFolder();
            return;
        }
        GestureScenes.Scene working = snapshotScene();
        GestureMidiMap routing = midiMap;
        boolean spatial = analysisEnabled;
        String timestamp = new SimpleDateFormat("yyyy-MM-dd_HHmmss-SSS", Locale.US).format(new Date());
        String name = "ROUT-" + timestamp + RoutSceneLibrary.PROJECT_EXTENSION;
        runSceneWork("Backup failed. Check the folder in Android Files and try again.", () -> {
            File staged = File.createTempFile("rout-project-", ".tmp", getCacheDir());
            try {
                scenes.exportProject(staged, working, routing, spatial);
                RoutDocuments.open(getContentResolver(), Uri.parse(tree)).writeBackup(staged, name);
                return name;
            } finally {
                staged.delete();
            }
        }, saved -> toast("Saved " + saved));
    }

    private void restoreProject(Uri uri) {
        runSceneWork("Could not restore this ROUT project", () -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IOException("Cannot read this backup");
                return scenes.importProject(in);
            }
        }, project -> {
            updateMidiRouting(project.midi, project.spatialMidi);
            getPreferences(MODE_PRIVATE).edit().putInt("zFullScalePx", project.working.zRange)
                    .putBoolean("spatialMidi", analysisEnabled).putBoolean("midiPaired", midiMap.paired)
                    .putString("midiCc7", midiMap.preference()).apply();
            loadScene(project.working);
            toast("Restored project · " + project.scenes + " scenes added");
        });
    }

    private GestureScenes.Scene snapshotScene() {
        GestureScenes.Scene[] saved = new GestureScenes.Scene[banks.length];
        for (int i = 0; i < banks.length; i++) {
            GestureEngine bank = banks[i];
            saved[i] = new GestureScenes.Scene(bank.snapshot(), zFullScale,
                    bank.snapshotGroupMotions(), bank.snapshotGroupBlends());
        }
        return GestureScenes.Scene.withBanks(saved, activeBank);
    }

    private void loadScene(GestureScenes.Scene scene) {
        long now = SystemClock.uptimeMillis();
        cancelBankTouch(now);
        for (GestureEngine bank : banks) bank.pause(now);
        flushMidi(now);
        for (int i = 0; i < banks.length; i++) {
            GestureScenes.Scene saved = scene.bank(i);
            if (saved == null) banks[i].clearRecordedLoops();
            else banks[i].load(saved.takes, saved.groupMotions, saved.groupBlends, now);
        }
        resetPausedLanes();
        zFullScale = scene.zRange;
        Arrays.fill(bankSelections, -1);
        if (thorBuild()) setBankPickerVisible(false);
        else setGrouping(false);
        showBank(thorBuild() ? scene.activeBank : 0);
        closeRandomPath();
        updateAfterLoopEdit(now);
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private void editLane(int index, boolean clear) {
        GestureEngine.Lane lane = engine.lanes[index];
        long now = SystemClock.uptimeMillis();
        if (lane.duration == 0) return;
        if (clear) {
            engine.clear(lane);
            if (lane.duration == 0) {
                selection = index;
                touchReadout.setText("Lane " + (index + 1)
                        + " deleted  ·  ready as a Path capture target");
            }
        } else {
            engine.toggle(lane, now);
        }
        if (clear || lane.playing) pausedLanes[activeBank][index] = false;
        updateAfterLoopEdit(now);
    }

    private void updateAfterLoopEdit(long now) {
        flushMidi(now);
        refreshLanes();
        refreshEditor();
        invalidateSurface();
        nextFrame();
    }

    private void refreshLanes() {
        boolean hasLoops = false;
        for (int i = 0; i < laneButtons.length; i++) {
            GestureEngine.Lane lane = engine.lanes[i];
            hasLoops |= lane.duration > 0;
            Button control = laneButtons[i];
            String state;
            if (lane.capturing) state = "●  Rec";
            else if (lane.pointer >= 0) state = "Live";
            else if (lane.duration == 0) state = selection == i && fieldMode() ? "Target" : "Empty";
            else state = String.format(Locale.US, "%s  %.1fs",
                    lane.playing ? "Ⅱ" : "▶", lane.duration * .001f);
            control.setText(state);
            control.setEnabled(lane.duration > 0);
            control.setTextColor(COLORS[i]);
            setButtonFill(control, lane.playing || lane.duration == 0 && selection == i && fieldMode()
                    ? TRANSPORT_ACTIVE : SURFACE);
            control.setContentDescription("Gesture " + (i + 1) + ", " + state
                    + (lane.duration > 0 ? ", tap to play or pause, hold to delete lane" : ""));
            String laneAction;
            if (grouping && (thorBuild() || fieldMode())) {
                if (lane.duration == 0) laneAction = "";
                else if (lane.group == engine.activeGroup) laneAction = ", tap to unassign";
                else laneAction = ", tap to assign to " + groupName(engine.activeGroup);
            } else if (lane.duration == 0) {
                laneAction = fieldMode() ? ", tap to target for Path capture" : "";
            } else if (ringsMode) laneAction = ", tap to select and edit ring";
            else if (spaceMode) laneAction = ", tap to highlight and edit trajectory";
            else laneAction = ", tap to edit, hold for takeover";
            laneTiles[i].setContentDescription("Lane " + (i + 1) + ", " + state
                    + (lane.group == GestureEngine.NO_GROUP ? "" : ", " + groupName(lane.group))
                    + laneAction);
            laneTiles[i].invalidate();
        }
        clearAllButton.setEnabled(hasLoops);
        clearAllButton.setTextColor(hasLoops ? RECORD : MUTED);
        clearAllButton.setAlpha(hasLoops ? 1f : .5f);
        if (groupButton != null) groupButton.setEnabled(hasLoops || grouping);
    }

    private void tuneSettings() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(22), dp(12), dp(22), 0);
        TextView summary = label("", 15, INK);
        SeekBar scale = new RoutSlider(this);
        scale.setMax(112);
        scale.setProgress(zFullScale - 8);
        summary.setText("Full scale at " + zFullScale + " contact pixels");
        scale.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                summary.setText("Full scale at " + (value + 8) + " contact pixels");
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        content.addView(summary);
        content.addView(scale);
        Switch spatialMidi = new Switch(this);
        spatialMidi.setText(thorBuild() ? "Spatial MIDI  /  EVEN CH" : "Spatial MIDI  /  CH 2");
        spatialMidi.setTextColor(INK);
        spatialMidi.setChecked(analysisEnabled);
        content.addView(spatialMidi, new LinearLayout.LayoutParams(-1, dp(50)));
        Switch paired = new Switch(this);
        paired.setText("14-bit CC");
        paired.setTextColor(INK);
        paired.setChecked(midiMap.paired);
        content.addView(paired, new LinearLayout.LayoutParams(-1, dp(50)));
        int[] assignments = midiMap.standardCopy();
        TextView format = label("", 12, MUTED);
        format.setText(formatDescription(paired.isChecked()));
        paired.setOnCheckedChangeListener((button, checked) -> format.setText(formatDescription(checked)));
        content.addView(format);
        Button editCc = button("CC assignments");
        editCc.setOnClickListener(view -> new CcEditor(paired.isChecked(), assignments).show());
        LinearLayout.LayoutParams ccLayout = new LinearLayout.LayoutParams(-1, dp(48));
        ccLayout.topMargin = dp(10);
        content.addView(editCc, ccLayout);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Settings")
                .setView(scrollSettings(content))
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Apply", (confirmation, which) -> {
                    zFullScale = scale.getProgress() + 8;
                    analysisEnabled = spatialMidi.isChecked();
                    GestureMidiMap updated = new GestureMidiMap(paired.isChecked(), assignments);
                    updateMidiRouting(updated, analysisEnabled);
                    getPreferences(MODE_PRIVATE).edit().putInt("zFullScalePx", zFullScale)
                            .putBoolean("spatialMidi", analysisEnabled)
                            .putBoolean("midiPaired", midiMap.paired)
                            .putString("midiCc7", midiMap.preference()).apply();
                    showMidiConnection();
                    flushMidi(SystemClock.uptimeMillis());
                })
                .show();
        squareDialog(dialog);
    }

    private static String formatDescription(boolean paired) {
        return paired ? "14-bit · Automatic pairs (MSB + 32)"
                : "7-bit · One CC per control";
    }

    private ScrollView scrollSettings(LinearLayout content) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(content);
        return scroll;
    }

    private final class CcEditor {
        private final boolean paired;
        private final int[] settingsDraft;
        private final int[] editing;
        private final GestureMidiMap automatic;
        private final TextView[] values = new TextView[GestureMidiMap.SIGNALS];
        private final Button[] laneSelectors = new Button[GestureEngine.LANES];
        private TextView help;
        private int lane;

        CcEditor(boolean paired, int[] settingsDraft) {
            this.paired = paired;
            this.settingsDraft = settingsDraft;
            editing = settingsDraft.clone();
            automatic = paired ? new GestureMidiMap(true, editing) : null;
        }

        void show() {
            LinearLayout content = new LinearLayout(GestureActivity.this);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPadding(dp(18), dp(8), dp(18), dp(6));
            content.setFocusableInTouchMode(true);
            LinearLayout selectors = new LinearLayout(GestureActivity.this);
            for (int i = 0; i < laneSelectors.length; i++) {
                int index = i;
                Button selector = button(Integer.toString(i + 1));
                selector.setContentDescription("Map lane " + (i + 1));
                selector.setOnClickListener(view -> {
                    if (index == lane || !readLane()) return;
                    lane = index;
                    renderLane();
                });
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, dp(42), 1);
                if (i > 0) size.leftMargin = dp(3);
                selectors.addView(selector, size);
                laneSelectors[i] = selector;
            }
            content.addView(selectors);
            help = label("", 12, MUTED);
            help.setPadding(0, dp(8), 0, dp(4));
            content.addView(help);
            for (int i = 0; i < values.length; i += 2) {
                LinearLayout row = new LinearLayout(GestureActivity.this);
                addField(row, i);
                if (i + 1 < values.length) addField(row, i + 1);
                content.addView(row);
            }

            AlertDialog.Builder builder = new AlertDialog.Builder(GestureActivity.this)
                    .setTitle(paired ? "Automatic 14-bit CCs" : "Edit 7-bit CCs")
                    .setView(scrollSettings(content)).setPositiveButton("Done", null);
            if (!paired) builder.setNegativeButton("Cancel", null).setNeutralButton("Defaults", null);
            AlertDialog dialog = builder.show();
            squareDialog(dialog);
            renderLane();
            content.requestFocus();
            Window window = dialog.getWindow();
            if (window != null) window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            if (!paired) {
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view -> {
                    System.arraycopy(GestureMidiMap.defaults(), 0, editing, 0, editing.length);
                    renderLane();
                });
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                if (!readLane()) return;
                String problem = GestureMidiMap.validate(editing);
                if (problem != null) {
                    help.setText(problem);
                    help.setTextColor(RECORD);
                    return;
                }
                System.arraycopy(editing, 0, settingsDraft, 0, editing.length);
                dialog.dismiss();
            });
        }

        private void addField(LinearLayout row, int signal) {
            String name = GestureMidiMap.signalName(signal);
            LinearLayout group = new LinearLayout(GestureActivity.this);
            group.setOrientation(LinearLayout.VERTICAL);
            group.setPadding(dp(4), dp(3), dp(4), 0);
            group.addView(label(name, 12, MUTED));
            if (paired) {
                TextView value = label("", 15, INK);
                value.setTypeface(Typeface.MONOSPACE);
                values[signal] = value;
            } else {
                EditText input = new EditText(GestureActivity.this);
                input.setSingleLine(true);
                input.setInputType(InputType.TYPE_CLASS_NUMBER);
                input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(3)});
                input.setHint("Off");
                input.setHintTextColor(MUTED);
                input.setTextColor(INK);
                input.setTextSize(15);
                values[signal] = input;
            }
            values[signal].setContentDescription(name + " CC");
            group.addView(values[signal], new LinearLayout.LayoutParams(-1, -2));
            row.addView(group, new LinearLayout.LayoutParams(0, -2, 1));
        }

        private void renderLane() {
            help.setTextColor(MUTED);
            help.setText(paired ? "MSB / LSB · Gate and Ready use one CC each"
                    : "CC 0–119 · Leave a field blank to turn it off");
            for (int i = 0; i < laneSelectors.length; i++) {
                setButtonFill(laneSelectors[i], i == lane ? TRANSPORT_ACTIVE : SURFACE);
                laneSelectors[i].setTextColor(i == lane ? COLORS[i] : INK);
                laneSelectors[i].setSelected(i == lane);
            }
            for (int signal = 0; signal < values.length; signal++) {
                if (paired) {
                    int msb = automatic.cc(lane, signal);
                    values[signal].setText(signal < GestureMidiMap.GATE
                            ? msb + " / " + (msb + GestureMidiMap.LSB_OFFSET) : Integer.toString(msb));
                } else {
                    int cc = editing[GestureMidiMap.index(lane, signal)];
                    EditText input = (EditText) values[signal];
                    input.setError(null);
                    input.setText(cc == GestureMidiMap.OFF ? "" : Integer.toString(cc));
                }
            }
        }

        private boolean readLane() {
            if (paired) return true;
            for (int signal = 0; signal < values.length; signal++) {
                EditText input = (EditText) values[signal];
                String text = input.getText().toString().trim();
                int cc = GestureMidiMap.OFF;
                if (!text.isEmpty()) {
                    try {
                        cc = Integer.parseInt(text);
                    } catch (NumberFormatException error) {
                        cc = GestureMidiMap.MAX_CC + 1;
                    }
                    if (cc < 0 || cc > GestureMidiMap.MAX_CC) {
                        input.setError("Use 0–119 or leave blank");
                        return false;
                    }
                }
                editing[GestureMidiMap.index(lane, signal)] = cc;
            }
            return true;
        }
    }

    private static void squareDialog(AlertDialog dialog) {
        Window window = dialog.getWindow();
        if (window != null) window.setBackgroundDrawable(new ColorDrawable(SURFACE));
    }

    private TextView label(String text, int size, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        if (thorBuild()) {
            view.setTypeface(PanelStyle.regular(this));
            view.setIncludeFontPadding(false);
        }
        view.setTextColor(!thorBuild() ? color : color == MUTED ? PanelStyle.DIM : color == INK ? PanelStyle.TEXT : color);
        return view;
    }

    private LinearLayout controlPanel(int orientation) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(orientation);
        if (thorBuild()) {
            panel.setPadding(0, dp(3), 0, dp(3));
            return panel;
        }
        GradientDrawable outline = new GradientDrawable();
        outline.setColor(CONTROL_PANEL);
        outline.setStroke(dp(1), SURFACE_EDGE);
        panel.setBackground(outline);
        int horizontal = dp(5);
        int vertical = dp(6);
        panel.setPadding(horizontal, vertical, horizontal, vertical);
        return panel;
    }

    private void addPanelBelow(LinearLayout parent, View panel, int width) {
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(width, -2);
        layout.topMargin = dp(thorBuild() ? 4 : CONTROL_PANEL_GAP_DP);
        parent.addView(panel, layout);
    }

    private void addPanelRule(LinearLayout parent) {
        View line = new View(this);
        line.setBackgroundColor(PanelStyle.LINE);
        line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        parent.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
    }

    private Button button(String text) {
        Button view = new Button(this);
        view.setText(text);
        view.setTextSize(13);
        view.setTextColor(INK);
        view.setAllCaps(false);
        view.setMinWidth(0);
        view.setMinimumWidth(0);
        view.setStateListAnimator(null);
        if (thorBuild()) PanelStyle.typography(view);
        setButtonFill(view, SURFACE);
        view.setPadding(dp(thorBuild() ? 4 : 9), dp(thorBuild() ? 1 : 0),
                dp(thorBuild() ? 4 : 9), dp(thorBuild() ? 1 : 0));
        return view;
    }

    private void setButtonFill(Button view, int color) {
        if (thorBuild()) {
            int ink = view.getCurrentTextColor();
            int background = color == SURFACE ? PanelStyle.PANEL : color == TRANSPORT_ACTIVE ? PanelStyle.ACTIVE_PANEL : color;
            PanelStyle.action(view, background, ink == INK ? PanelStyle.TEXT : ink);
            return;
        }
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff),
                new ColorDrawable(color), null));
    }

    private void appendButton(LinearLayout parent, Button view) {
        LinearLayout.LayoutParams params = thorBuild()
                ? new LinearLayout.LayoutParams(0, dp(THOR_BUTTON_HEIGHT_DP), 1)
                : new LinearLayout.LayoutParams(-2, dp(48));
        if (!thorBuild() || parent.getChildCount() != 0) params.leftMargin = dp(thorBuild() ? 5 : 6);
        if (thorBuild()) {
            params.topMargin = dp(2);
            params.bottomMargin = dp(2);
        }
        parent.addView(view, params);
    }

    private void fixAutomationWidth(Button view, String title) {
        fixButtonWidth(view, title + " empty", "● " + title + " recording",
                "● " + title + " overdub", "Ⅱ " + title + " · 20.0s", "▶ " + title + " · 20.0s");
    }

    private void fixButtonWidth(Button view, String... labels) {
        if (thorBuild()) return;
        float textWidth = 0;
        for (String label : labels) textWidth = Math.max(textWidth, view.getPaint().measureText(label));
        view.setWidth((int) Math.ceil(textWidth) + view.getPaddingLeft() + view.getPaddingRight());
        view.setSingleLine();
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void reportAxes(MotionEvent event) {
        InputDevice device = event.getDevice();
        if (device == null || reportedDevice == device.getId()) return;
        reportedDevice = device.getId();
        StringBuilder axes = new StringBuilder(device.getName());
        for (InputDevice.MotionRange range : device.getMotionRanges()) {
            if (range.getSource() == event.getSource()) {
                axes.append(' ').append(MotionEvent.axisToString(range.getAxis()))
                        .append('=').append(range.getMin()).append("..").append(range.getMax());
            }
        }
        Log.i(TAG, "Touch axes: " + axes);
    }

    private float z(float major, float minor) {
        return GestureEngine.clamp((minor > 0f
                ? (float) Math.sqrt(major * minor) : major) / zFullScale);
    }

    private void readTouch(MotionEvent event, int index, float major, float minor, boolean force) {
        long now = SystemClock.uptimeMillis();
        if (!force && now - lastReadout < 150) return;
        lastReadout = now;
        String value = String.format(Locale.US, "Z %.2f  ·  contact %.1f × %.1f px  ·  %d touch%s",
                z(major, minor), major, minor, event.getPointerCount(),
                event.getPointerCount() == 1 ? "" : "es");
        touchReadout.setText(value);
        Log.d(TAG, value + " pressure=" + event.getPressure(index)
                + " size=" + event.getSize(index));
    }

    private final class LaneTile extends View {
        private final int index;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        LaneTile(int index) {
            super(GestureActivity.this);
            this.index = index;
            setFocusable(true);
            setForeground(new RippleDrawable(ColorStateList.valueOf(0x22ffffff),
                    null, new ColorDrawable(0xffffffff)));
        }

        @Override public CharSequence getAccessibilityClassName() {
            return Button.class.getName();
        }

        @Override protected void onDraw(Canvas canvas) {
            GestureEngine.Lane lane = engine.lanes[index];
            int color = COLORS[index];
            int inset = dp(6);
            float left = inset, right = getWidth() - inset;
            float bottom = getHeight() - inset;
            float height = Math.max(1, bottom - dp(23));
            boolean thor = thorBuild();
            boolean groupMember = lane.group == engine.activeGroup;
            boolean selected = thor && grouping ? groupMember
                    : index == selection || grouping && fieldMode() && groupMember;
            if (thor) {
                paint.setColor(PanelStyle.PANEL);
                canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
                paint.setColor(selected ? color : PanelStyle.LINE);
                canvas.drawRect(0, 0, getWidth(), dp(selected ? 2 : 1), paint);
            } else {
                paint.setColor(selected ? color : SURFACE_EDGE);
                canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
                paint.setColor(SURFACE);
                canvas.drawRect(dp(1), dp(1), getWidth() - dp(1), getHeight() - dp(1), paint);
            }
            paint.setTypeface(thor ? PanelStyle.regular(getContext()) : Typeface.MONOSPACE);
            paint.setTextSize(dp(12));
            paint.setColor(color);
            canvas.drawText(Integer.toString(index + 1), left, dp(16), paint);
            if (takeoverLane == index || lane.overriding) {
                paint.setColor(RECORD);
                canvas.drawRect(right - dp(7), dp(7), right, dp(14), paint);
            } else if (thor && lane.group != GestureEngine.NO_GROUP) {
                String membership = groupName(lane.group);
                paint.setColor(grouping && groupMember ? PanelStyle.ACCENT : PanelStyle.DIM);
                canvas.drawText(membership, right - paint.measureText(membership), dp(16), paint);
            } else if (!thor && grouping && fieldMode() && groupMember) {
                canvas.drawRect(right - dp(7), dp(7), right, dp(14), paint);
            }
            paint.setStrokeWidth(dp(1));
            paint.setColor(thor ? PanelStyle.LINE : SURFACE_EDGE);
            canvas.drawLine(left, bottom, right, bottom, paint);
            if (lane.path.isEmpty()) return;
            if (lane.duration > 0) {
                paint.setColor(color);
                float previousY = 0;
                for (int step = 0; step <= 32; step++) {
                    float u = step / 32f;
                    float x = left + (right - left) * u;
                    float y = bottom - height * engine.loopSample(lane, u * lane.duration, 1f).z;
                    if (step > 0) canvas.drawLine(x - (right - left) / 32f, previousY, x, y, paint);
                    previousY = y;
                }
                paint.setColor(lane.playing ? INK : MUTED);
                float head = left + (right - left) * engine.playhead(lane);
                canvas.drawLine(head, dp(22), head, bottom, paint);
            }
        }
    }

    private final class SurfaceView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF field = new RectF();
        private final Typeface mono = Typeface.MONOSPACE;
        private boolean dragging;
        private boolean transforming;
        private boolean transformingGroup;
        private boolean captureGroupEdit, groupTouchCancelled;
        private float groupX, groupY;
        private int previousPointerCount;
        private boolean recordingEdit;
        private GestureEngine.Lane editCaptureLane;
        private GestureAutomation editTrack;
        private float previousX, previousY, previousDistance, previousAngle;

        SurfaceView() {
            super(GestureActivity.this);
            setContentDescription("Shared multitouch gesture surface");
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        void cancelTouches(long time) {
            for (GestureEngine.Lane lane : engine.lanes) {
                if (lane.pointer >= 0) engine.end(lane, time, false);
            }
            finishEditCapture(time, false);
            cancelGroupTouch(time);
            dragging = transforming = false;
        }

        void cancelGroupTouch(long time) {
            GestureGroupMotion motion = engine.activeGroupMotion();
            if (motion.recording()) {
                motion.finish(time, false);
                engine.updateGroupPlayback(time);
            }
            if (transformingGroup) {
                groupTouchCancelled = true;
                captureGroupEdit = false;
                dragging = false;
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            field.set(0, 0, getWidth(), getHeight());
            paint.setColor(SURFACE);
            canvas.drawRect(field, paint);
            paint.setColor(0xff36474a);
            int step = dp(20);
            for (int x = step; x < getWidth(); x += step) {
                for (int y = step; y < getHeight(); y += step) {
                    canvas.drawCircle(x, y, dp(1) * .55f, paint);
                }
            }
            long now = SystemClock.uptimeMillis();
            boolean hasGesture = false;
            for (int i = 0; i < engine.lanes.length; i++) {
                GestureEngine.Lane lane = engine.lanes[i];
                hasGesture |= lane.gate || lane.duration > 0;
                drawPath(canvas, lane, COLORS[i], now,
                        editingSelectedPath() && i == selection);
                GestureEngine.Sample cursor = engine.visibleCursor(lane);
                if (cursor != null) drawContact(canvas, cursor, lane.gate, i);
            }
            if (buildingRandomPath) drawRandomPathPoints(canvas);
            if (buildingRandomPath || grouping || editingSelectedPath() || !hasGesture) {
                paint.setTypeface(mono);
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setColor(MUTED);
                paint.setTextSize(dp(15));
                if (buildingRandomPath) {
                    canvas.drawText("Tap points for the path  ·  " + pathPoints.size() + "/" + MAX_PATH_POINTS,
                            getWidth() / 2f, dp(30), paint);
                } else if (grouping) {
                    String hint = engine.groupSize() == 0 ? "Tap lane strips to group paths"
                            : capture && captureControls ? "Drag, pinch or twist to record the group"
                            : engine.groupSize() + " selected · drag, pinch or twist";
                    canvas.drawText(hint, getWidth() / 2f, dp(30), paint);
                } else if (editingSelectedPath()) {
                    canvas.drawText("Pinch and twist · 3 fingers for XY capture",
                            getWidth() / 2f, dp(30), paint);
                } else {
                    canvas.drawText(capture ? captureControls ? "Record Scale, Angle, or XY."
                            : "Draw a gesture. Lift to loop it."
                            : "Touch anywhere to play", getWidth() / 2f, getHeight() / 2f, paint);
                }
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            paint.setColor(grouping ? INK : editingSelectedPath()
                    ? COLORS[selection] : capture ? RECORD : SURFACE_EDGE);
            field.inset(dp(1) * .5f, dp(1) * .5f);
            canvas.drawRect(field, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        private void drawRandomPathPoints(Canvas canvas) {
            paint.setColor(INK);
            paint.setStrokeWidth(dp(1));
            for (int i = 0; i < pathPoints.size(); i++) {
                GestureEngine.Sample point = pathPoints.get(i);
                GestureEngine.Sample next = pathPoints.get((i + 1) % pathPoints.size());
                float x = point.x * getWidth(), y = (1 - point.y) * getHeight();
                if (pathPoints.size() > 1) {
                    canvas.drawLine(x, y, next.x * getWidth(), (1 - next.y) * getHeight(), paint);
                }
                canvas.drawRect(x - dp(3), y - dp(3), x + dp(3), y + dp(3), paint);
            }
        }

        private void drawPath(Canvas canvas, GestureEngine.Lane lane, int color, long now,
                              boolean showOriginal) {
            ArrayList<GestureEngine.Sample> path = lane.path;
            boolean loop = lane.duration > 0;
            if (path.size() < 2) return;
            long idle = now - lane.lastContact;
            if (!lane.gate && lane.duration == 0 && idle >= 900) return;
            int segments = Math.min(96, path.size() - 1);
            GestureEngine.Sample a = path.get(0);
            GestureEngine.Sample shownA = loop ? engine.loopSample(lane, 0, 1f) : a;
            for (int index = 1; index <= segments; index++) {
                float u = (float) index / segments;
                GestureEngine.Sample b = path.get(index * (path.size() - 1) / segments);
                float position = lane.duration * u;
                GestureEngine.Sample shownB = loop ? engine.loopSample(lane, position, 1f) : b;
                if (showOriginal) {
                    paint.setColor(withAlpha(INK, 60));
                    paint.setStrokeWidth(dp(1));
                    canvas.drawLine(x(a), y(a), x(b), y(b), paint);
                }
                float strength = (shownA.z + shownB.z) * .5f;
                int alpha;
                if (loop) {
                    int age = Math.round(Math.abs(engine.playhead(lane) * lane.duration - position));
                    alpha = lane.playing && age >= 0 && age < 520
                            ? 80 + (520 - age) * 145 / 520 : showOriginal ? 120 : 47;
                    if (grouping && lane.group == engine.activeGroup) alpha = Math.max(alpha, 120);
                } else {
                    float fade = lane.gate ? 1f : GestureEngine.clamp(1f - idle / 900f);
                    alpha = Math.round(fade * (44f + 166f * u));
                }
                paint.setColor(withAlpha(color, alpha));
                paint.setStrokeWidth(dp(1) * (1.2f + 5f * strength));
                canvas.drawLine(x(shownA), y(shownA), x(shownB), y(shownB), paint);
                shownA = shownB;
                a = b;
            }
        }

        private void drawContact(Canvas canvas, GestureEngine.Sample point, boolean gate, int index) {
            int color = COLORS[index];
            float radius = gate ? dp(4) + point.z * dp(6) : dp(4);
            float x = Math.max(radius, Math.min(getWidth() - radius, x(point)));
            float y = Math.max(radius, Math.min(getHeight() - radius, y(point)));
            if (gate) {
                paint.setColor(withAlpha(color, 55));
                canvas.drawCircle(x, y, dp(10) + point.z * dp(15), paint);
                paint.setColor(color);
                canvas.drawCircle(x, y, radius, paint);
            } else {
                paint.setColor(withAlpha(color, 190));
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1.5f));
                canvas.drawCircle(x, y, radius, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            paint.setTypeface(mono);
            paint.setTextSize(dp(11));
            paint.setTextAlign(Paint.Align.CENTER);
            float labelY = y - radius - dp(8);
            if (labelY < dp(11)) labelY = y + radius + dp(15);
            canvas.drawText(Integer.toString(index + 1), x, labelY, paint);
        }

        private int withAlpha(int color, int alpha) {
            return (alpha << 24) | (color & 0x00ffffff);
        }

        private float x(GestureEngine.Sample point) { return point.x * getWidth(); }
        private float y(GestureEngine.Sample point) { return (1f - point.y) * getHeight(); }
        private float normalizedX(float x) { return GestureEngine.clamp(x / getWidth()); }
        private float normalizedY(float y) { return GestureEngine.clamp(1f - y / getHeight()); }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int index = event.getActionIndex();
            int action = event.getActionMasked();
            long now = SystemClock.uptimeMillis();
            if (buildingRandomPath) {
                if (action == MotionEvent.ACTION_DOWN && pathPoints.size() < MAX_PATH_POINTS) {
                    pathPoints.add(new GestureEngine.Sample(0, normalizedX(event.getX(index)),
                            normalizedY(event.getY(index)), .65f, 0, 0));
                    makePathButton.setEnabled(pathPoints.size() >= 2);
                    invalidate();
                }
                return true;
            }
            if (action == MotionEvent.ACTION_DOWN) {
                transformingGroup = grouping;
                transforming = transformingGroup || editingSelectedPath();
            }
            if (transforming) {
                return editPathTouch(event);
            }
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_POINTER_DOWN:
                    reportAxes(event);
                    float major = event.getTouchMajor(index);
                    float minor = event.getTouchMinor(index);
                    int pointer = event.getPointerId(index);
                    float x = normalizedX(event.getX(index));
                    float y = normalizedY(event.getY(index));
                    float contact = z(major, minor);
                    GestureEngine.Lane added;
                    if (takeoverLane >= 0) {
                        int armed = takeoverLane;
                        takeoverLane = -1;
                        added = engine.beginTakeover(engine.lanes[armed], pointer,
                                event.getEventTime(), x, y, contact);
                    } else {
                        boolean recordingPath = capture && !captureControls;
                        GestureEngine.Lane target = recordingPath && selection >= 0
                                && engine.lanes[selection].duration == 0
                                && engine.lanes[selection].pointer < 0
                                ? engine.lanes[selection] : null;
                        added = target == null
                                ? engine.begin(pointer, recordingPath,
                                    event.getEventTime(), x, y, contact)
                                : engine.begin(target, pointer, true,
                                    event.getEventTime(), x, y, contact);
                        if (added != null && recordingPath) {
                            for (int laneIndex = 0; laneIndex < engine.lanes.length; laneIndex++) {
                                if (engine.lanes[laneIndex] == added) {
                                    selection = laneIndex;
                                    break;
                                }
                            }
                        }
                    }
                    if (added == null) touchReadout.setText("All six lanes in use  ·  hold a loop to clear");
                    else readTouch(event, index, major, minor, true);
                    refreshLanes();
                    refreshEditor();
                    flushMidi(now);
                    break;
                case MotionEvent.ACTION_MOVE:
                    for (int history = 0; history < event.getHistorySize(); history++) {
                        updateTouches(event, history);
                    }
                    updateTouches(event, -1);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_POINTER_UP:
                    GestureEngine.Lane lane = engine.laneForPointer(event.getPointerId(index));
                    if (lane != null) {
                        engine.move(lane, event.getEventTime(), normalizedX(event.getX(index)),
                                normalizedY(event.getY(index)), lane.current.z);
                        engine.end(lane, event.getEventTime(), true);
                        refreshLanes();
                        refreshEditor();
                        flushMidi(now);
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    for (GestureEngine.Lane active : engine.lanes) {
                        if (active.pointer >= 0) engine.end(active, now, false);
                    }
                    refreshLanes();
                    refreshEditor();
                    flushMidi(now);
                    break;
                default:
                    return false;
            }
            invalidate();
            nextFrame();
            return true;
        }

        private boolean editPathTouch(MotionEvent event) {
            int action = event.getActionMasked();
            if (groupTouchCancelled && action != MotionEvent.ACTION_DOWN) return true;
            long time = event.getEventTime();
            GestureEngine.Lane lane = selectedLoop();
            if (action == MotionEvent.ACTION_DOWN) {
                groupTouchCancelled = false;
                recordingEdit = !transformingGroup && capture && captureControls;
                captureGroupEdit = transformingGroup && capture && captureControls;
                previousPointerCount = 0;
                if (transformingGroup) {
                    float[] center = engine.groupCenter();
                    groupX = center[0];
                    groupY = center[1];
                    if (captureGroupEdit && engine.groupSize() > 0) {
                        engine.activeGroupMotion().begin(groupX, groupY, time);
                        updateAutomationOutput(time);
                    }
                }
            }
            if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) {
                finishEditCapture(time, action == MotionEvent.ACTION_UP);
                if (captureGroupEdit) {
                    engine.activeGroupMotion().finish(time, action == MotionEvent.ACTION_UP);
                    engine.updateGroupPlayback(time);
                    updateAutomationOutput(time);
                }
                dragging = false;
                return true;
            }
            int lifted = action == MotionEvent.ACTION_POINTER_UP ? event.getActionIndex() : -1;
            int count = 0;
            float x = 0, y = 0, distance = 0, angle = 0;
            for (int i = 0; i < event.getPointerCount() && count < 3; i++) {
                if (i == lifted) continue;
                float px = normalizedX(event.getX(i)), py = normalizedY(event.getY(i));
                if (count == 1) {
                    distance = (float) Math.hypot(px - x, py - y);
                    angle = (float) Math.atan2(py - y, px - x);
                }
                x += px;
                y += py;
                count++;
            }
            x /= count;
            y /= count;
            if (captureGroupEdit && previousPointerCount == 2 && count != 2) {
                engine.activeGroupMotion().releaseShape(time);
            }
            if (recordingEdit) {
                GestureAutomation track = null;
                if (lane != null && count >= 2) {
                    track = count >= 3 ? lane.translation : lane.controls;
                }
                if (track != editTrack || lane != editCaptureLane) {
                    finishEditCapture(time, lane != null && lane == editCaptureLane);
                }
                if (action == MotionEvent.ACTION_POINTER_DOWN && track != null
                        && editTrack == null && sliderLane != lane) {
                    editCaptureLane = lane;
                    editTrack = track;
                    track.begin(time, track.first, track.second);
                    nextFrame();
                }
            }
            if (dragging && action == MotionEvent.ACTION_MOVE) {
                boolean pinch = count == 2 && distance > .004f && previousDistance > .004f;
                float turn = pinch ? GestureEngine.angleDelta(angle - previousAngle) : 0f;
                float ratio = pinch ? distance / previousDistance : 1f;
                if (transformingGroup && grouping && engine.groupSize() > 0) {
                    float dx = x - previousX, dy = y - previousY;
                    if (captureGroupEdit) {
                        engine.activeGroupMotion().move(dx, dy, ratio, turn, time);
                        engine.updateGroupPlayback(time);
                    } else {
                        engine.transformGroup(groupX, groupY, dx, dy, ratio, turn, time);
                        groupX += dx;
                        groupY += dy;
                    }
                    updateAutomationOutput(time);
                } else if (!transformingGroup && editingSelectedPath() && lane != null) {
                    movePath(lane, count, pinch, ratio, turn, x, y, time);
                }
            }
            dragging = true;
            previousX = x;
            previousY = y;
            previousDistance = distance;
            previousAngle = angle;
            previousPointerCount = count;
            return true;
        }

        private void movePath(GestureEngine.Lane lane, int count, boolean pinch, float ratio,
                              float turn, float x, float y, long time) {
            if (!recordingEdit && lane.controls.playing && pinch) engine.editControls(lane, time, false);
            float oldScale = GestureEngine.controlScale(lane);
            float scale = Math.max(.125f, Math.min(4f, oldScale * ratio));
            float[] local = engine.localPoint(lane, x, y);
            float[] previous = engine.localPoint(lane, previousX, previousY);
            float localX = local[0], localY = local[1];
            float oldX = previous[0], oldY = previous[1];
            if (recordingEdit) {
                if (editTrack == null || !editTrack.recording()) return;
                if (count >= 3 && editTrack == lane.translation) {
                    float dx = Math.max(-2, Math.min(2, editTrack.first + localX - oldX));
                    float dy = Math.max(-2, Math.min(2, editTrack.second + localY - oldY));
                    editTrack.record(time, dx, dy, GestureAutomation.BOTH);
                    engine.updateLaneTransform(lane, time);
                } else if (pinch && editTrack == lane.controls) {
                    engine.setControls(lane, scale, GestureEngine.controlAngle(lane) + turn, time);
                }
                updateAutomationOutput(time);
                return;
            }
            GestureEngine.Placement p = lane.placement;
            ratio = scale / oldScale;
            float cos = (float) Math.cos(turn) * ratio;
            float sin = (float) Math.sin(turn) * ratio;
            float dx = lane.pivotX + p.dx - oldX;
            float dy = lane.pivotY + p.dy - oldY;
            changePlacement(new GestureEngine.Placement(
                    localX + cos * dx - sin * dy - lane.pivotX,
                    localY + sin * dx + cos * dy - lane.pivotY, p.scale * ratio,
                    p.angle + turn, p.zGain, p.zLow, p.zHigh), false);
        }

        private void finishEditCapture(long time, boolean keep) {
            if (editTrack == null) return;
            editTrack.finish(time, keep);
            engine.updateLaneTransform(editCaptureLane, time);
            editTrack = null;
            editCaptureLane = null;
            updateAutomationOutput(time);
        }

        private void updateTouches(MotionEvent event, int history) {
            boolean live = history < 0;
            long time = live ? event.getEventTime() : event.getHistoricalEventTime(history);
            for (int index = 0; index < event.getPointerCount(); index++) {
                GestureEngine.Lane lane = engine.laneForPointer(event.getPointerId(index));
                if (lane == null) continue;
                float x = live ? event.getX(index) : event.getHistoricalX(index, history);
                float y = live ? event.getY(index) : event.getHistoricalY(index, history);
                float major = live ? event.getTouchMajor(index)
                        : event.getHistoricalTouchMajor(index, history);
                float minor = live ? event.getTouchMinor(index)
                        : event.getHistoricalTouchMinor(index, history);
                engine.move(lane, time, normalizedX(x), normalizedY(y), z(major, minor));
                if (live) readTouch(event, index, major, minor, false);
            }
        }
    }
}
