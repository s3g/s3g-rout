package com.s3g.midixy;

import android.app.Activity;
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
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.hardware.display.DisplayManager;
import android.media.AudioManager;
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
import android.util.AtomicFile;
import android.util.Log;
import android.util.SparseArray;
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
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public final class GestureActivity extends Activity implements RoutModEditor.Host, RoutMidiInput.Listener, RoutDj44.Host {
    private static final String TAG = "S3GROUT";
    private static final int STICK_SCRUB_POINTER = Integer.MAX_VALUE;
    private static final int CHOOSE_ROUT_FOLDER = 420, OPEN_ROUT_PROJECT = 421, OPEN_SAMPLE_WAV = 422, OPEN_SAMPLE_FOLDER = 423, SAVE_SLICE_WAV = 424;
    private static final int FOLDER_ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
    private static final String OUTPUT_BUFFER = "outputBuffer";
    private static final int CHOOSE_PROJECT_SAVE_FOLDER = 462;
    private static final String LAST_PROJECT_NAME = "lastProjectName";
    private static final String PROJECT_TREE = "projectTree", PROJECT_FOLDER = "projectFolder";
    private static final ExecutorService SCENE_FILES = Executors.newSingleThreadExecutor();
    private static RoutSceneLibrary.Working pendingWorking; // Accessed by the UI thread.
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
    private static final int THOR_LANES = 0, THOR_GROUPS = 1, THOR_CREATE = 2, THOR_SCENES = 3;
    private static final int THOR_SETUP = 4, THOR_PERC = 5, THOR_SYNTH = 6, THOR_MIDI_CC = 7, THOR_PAGE_COUNT = 8;
    private enum BankInstrument { MIDI_CC, PERC, SYNTH, SAMPLE }
    private static final int SCENES_PER_PAGE = 6;
    private static final int SCENE_SLOT = 0xff293747, SCENE_CURRENT = 0xff3d5368;
    private static final int SCENE_NAV = 0xff33475a, SCENE_INACTIVE = 0xff202930;
    private static final int THOR_LANE_GAP_DP = 4, THOR_BUTTON_HEIGHT_DP = 42;
    private static final int EDIT_PATH = 0, EDIT_ROTATE = 1, EDIT_XY = 2;
    private static final int[] COLORS = {
            0xff8ee6ce, 0xffffa89b, 0xffbec5ff, 0xffeac582, 0xffb9dc8a, 0xff9ad6ff
    };

    private static final int[] PERC_COLORS = {
            0xffff866f, 0xffc896ff, 0xffffd55e, 0xff75efd9, 0xff8ea8ff, 0xffffa65d
    };
    private final int[] laneColors = COLORS.clone();

    private GestureEngine engine;
    private GestureEngine[] banks;
    private int activeBank;
    private final int[] bankSelections = new int[GestureEngine.MIDI_BANKS];
    private final int[] laneEditorSelections = new int[GestureEngine.MIDI_BANKS];
    private final int[] bankPads = new int[GestureEngine.MIDI_BANKS];
    private final byte[] midiBytes = new byte[GestureEngine.MIDI_BUFFER_BYTES];
    private final RoutMidiNotes[] noteBanks = new RoutMidiNotes[GestureEngine.MIDI_BANKS];
    private final RoutMidiNotes.Gates noteGates = new RoutMidiNotes.Gates();
    private final RoutMidiNotes.Wire noteWire = this::sendNote;
    private final RoutPercussion.HitSink[] strikeSinks = new RoutPercussion.HitSink[GestureEngine.MIDI_BANKS];
    private GestureMidiMap midiMap;
    private RoutBankChannels bankChannels = RoutBankChannels.DEFAULT;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final RoutPercussionAudio percussionAudio = new RoutPercussionAudio(handler, this::refreshAudioOutput,
            () -> handler.post(() -> { if (this.started) toast("ROUT audio output stopped"); }));
    private final RoutPercussion.HitSink sampleOutput = percussionAudio::strike;
    private final RoutMidiClock clockOut = new RoutMidiClock();
    private Button clockOutButton;
    private final RoutPercussion.Clock tempoClock = new RoutPercussion.Clock();
    private static final String MAIN_LEVEL_LABEL = "MAIN";
    private int masterLevel = 100;
    private SeekBar outputMainSlider;
    private TextView outputMainValue;
    private TextView audioStatus;
    private Button audioRestart;
    private Button outputBuffer, outputJack;
    private TextView outputTrimValue;
    private SeekBar outputTrimSlider;
    private enum PercPage {
        SOUND, MIX, EQ, INSERTS, SENDS, FX;

        String tabLabel() { return this == INSERTS ? "INS" : name(); }
    }
    private PercPage percPage = PercPage.SOUND, synthPage = PercPage.SOUND, previousNotePage = PercPage.MIX;
    private final java.util.EnumMap<PercPage, RoutMixerNavigation.Position> mixerFocus =
            new java.util.EnumMap<>(PercPage.class);
    private RoutMixerNavigation mixerNavigation;
    private BankMeter[] bankMeters;
    private boolean groupMixPage;
    private final RoutMixerControl[] bankMixFaders = new RoutMixerControl[RoutModulation.CROSSFADE - RoutModulation.MIX_BASE + 1];
    private final Button[] bankMuteButtons = new Button[GestureEngine.MIDI_BANKS];
    private LinearLayout groupAssignments;
    private final Button[] groupMuteButtons = new Button[2];
    private final TextView[] mixerStripTitles = new TextView[GestureEngine.LANES];
    private Button crossEnable;
    private RoutMixerControl activeBankFader;
    private SeekBar outputBankSlider;
    private TextView outputBankValue;
    private final Runnable meterUpdate = this::refreshBankMeters;
    private RoutModPatchView modPatch;
    private LinearLayout modReminder;
    private Button modReminderButton;
    private ScrollView modReminderList;
    private int reminderBank = -1;
    private List<RoutModulation.Mapping> reminderRoutes;
    private int insertStrip = -1;
    private RoutInsert[] editorInserts;
    private RoutInsert displayedInsert;
    private int displayedPrimary, displayedSecondary;
    private PercPage mixerPage;
    private int mixerBank = -1;
    private boolean followedMixer;
    private int touchScreens, openDialogs;
    private boolean resumed;
    private RoutDj44.FollowPage pendingFollowPage;
    private int pendingFollowBank, pendingFollowStrip, pendingPickup;
    private String pendingFollowControl;
    private final Runnable showPendingFollow = this::showDjFollow;
    private TextView ccChannels;
    private Button ccFormat, ccSpatial;
    private enum BankOverlay { NONE, MIXER, TEMPO, OUTPUT, EFFECT, SYNTH_EFFECT, EDITOR, BROWSER, SAMPLE_EDITOR, HIGH_PASS }
    private enum SamplePage {
        AMP("Amp ADSR"), FILTER("Filter ADSR"), ENGINE("Engine"), PLAYBACK("Playback"), BRUSH("Brush"), REPEAT_FX("Repeat FX"), REGION("Region"), CLOUD("Cloud"), PROCESS("Process");
        private static final SamplePage[] ONESHOT_PAGES = {AMP, FILTER, ENGINE, PLAYBACK, BRUSH};
        private static final SamplePage[] SLICER_PAGES = {AMP, FILTER, ENGINE, PLAYBACK, BRUSH, REPEAT_FX};
        private static final SamplePage[] GRAIN_PAGES = {AMP, FILTER, ENGINE, CLOUD, PROCESS, REGION, PLAYBACK, BRUSH};
        private static final SamplePage[] WAVESET_PAGES = {AMP, FILTER, ENGINE, PROCESS, REGION, PLAYBACK, BRUSH};
        final String label;
        SamplePage(String label) { this.label = label; }

        private static final SamplePage[] GRAIN_CELL_PAGES = {AMP, FILTER, ENGINE, CLOUD, PROCESS, REGION, PLAYBACK};
        private static final SamplePage[] WAVE_CELL_PAGES = {AMP, FILTER, ENGINE, PROCESS, REGION, PLAYBACK};
        static SamplePage[] forEngine(RoutSampler.Engine engine, boolean cells) {
            if (cells) return engine == RoutSampler.Engine.GRAINS ? GRAIN_CELL_PAGES : WAVE_CELL_PAGES;
            if (engine == RoutSampler.Engine.GRAINS) return GRAIN_PAGES;
            if (engine == RoutSampler.Engine.WAVESETS) return WAVESET_PAGES;
            return engine == RoutSampler.Engine.SLICER ? SLICER_PAGES : ONESHOT_PAGES;
        }
    }
    private enum SynthEffect { ENSEMBLE, DRIVE }
    private static final class BankView {
        final PercPage page;
        final BankOverlay overlay;
        final RoutPercussionMix.Bus bus;
        final SynthEffect synthEffect;
        final SamplePage samplePage;
        int insertStrip = -1;

        BankView(PercPage page, BankOverlay overlay, RoutPercussionMix.Bus bus, SynthEffect synthEffect,
                 SamplePage samplePage) {
            this.samplePage = samplePage;
            this.synthEffect = synthEffect;
            this.page = page;
            this.overlay = overlay;
            this.bus = bus;
        }
    }
    private BankView carriedBankView;
    private boolean editingOutput;
    private RoutDrumEditor drumEditor;
    private int drumTonePage, synthTonePage;
    private RoutDrumEditor.Page drumEditPage = RoutDrumEditor.Page.AMP, synthEditPage = RoutDrumEditor.Page.AMP;
    private boolean movingPercussionNodes;
    private RoutSampler.CellGate samplePreview;
    private RoutPercussionMix.Settings percEffects = RoutPercussionMix.Settings.DEFAULT;
    private RoutPercussionMix.Bus editingBus;
    private SynthEffect editingSynthEffect;
    private RoutFxEditor fxEditor;
    private RoutHighPassPlot highPassPlot;
    private TextView highPassProfile;
    private Button percHighPass, synthHighPass;
    private RoutSoundBrowser soundBrowser;
    private boolean readingDrumPresets, readingSynthPresets;
    private List<RoutDrumPresets.Preset> savedDrumPresets, savedSynthPresets;
    private final Runnable releaseSynthAudition = () -> percussionAudio.previewSynth(null, RoutSynth.REST);
    private Button midiBankMode, percBankMode, synthBankMode, percTempo, percOutput, movePercussionNodes, undoButton;
    private Button synthRoot, synthScale, synthOctave, synthRange, synthOutput, synthTempo;
    private Button synthCellEdit, synthEdit, synthBrowse, synthInput, percEdit, percBrowse;
    private Button synthDelay, synthReverb, synthEnsemble, synthDrive, synthDuck;
    private LinearLayout synthCellControls, synthPitchControls, synthSoundControls, synthEffectsControls;
    private final Button[] synthTabs = new Button[PercPage.values().length];
    private SeekBar synthSize;
    private TextView synthSizeLabel;
    private boolean movingSynthCells;
    private int selectedSynthCell;
    private final Button[] percTabs = new Button[PercPage.values().length];
    private final Button[] effectTabs = new Button[RoutPercussionMix.BUSES.length];
    private final Button[] mixerNodes = new Button[RoutPercussion.PADS];
    private LinearLayout percNodes, percSoundControls, percEffectControls;
    private boolean editingTempo;
    private Runnable percLinkBack;
    private FrameLayout upperSurfaces;
    private View upperPanel;
    private boolean showHelpers = true;
    private static final class EditState {
        final GestureScenes.Scene scene;
        RoutSceneLibrary.Entry entry;

        EditState(GestureScenes.Scene scene, RoutSceneLibrary.Entry entry) {
            this.scene = scene;
            this.entry = entry;
        }

        boolean sameEdit(EditState other) {
            boolean sameEntry = entry == other.entry
                    || entry != null && other.entry != null && entry.file.equals(other.entry.file);
            return sameEntry && scene.sameEdit(other.scene);
        }
    }

    private final RoutHistory<EditState> edits = new RoutHistory<>();
    private final RoutHistory<RoutSceneChain> chainEdits = new RoutHistory<>();
    private RoutClipboard clipboard;
    private RoutDialog soundDestinationDialog;
    private int soundVariationPercent = 8;
    private Button redoButton;
    private RoutSceneLibrary.Entry currentScene, editingChain;
    private List<RoutSceneLibrary.Entry> sceneEntries = Collections.emptyList();
    private int scenePageIndex;
    private final Button[] scenePads = new Button[SCENES_PER_PAGE];
    private Button previousScenePage, nextScenePage, saveSceneButton, updateSceneButton, duplicateSceneButton;
    private TextView scenePageNumber, sceneEmpty;
    private View sceneGrid;
    private RoutSceneChain.Cursor chainCursor;
    private List<GestureScenes.Scene> chainScenes;
    private GestureEngine.PausedLoops[] chainPausedLoops;
    private long chainDraft;
    private volatile long chainLoadRequest;
    private boolean chainLoading;
    private ChainLaunch lastChain;
    private Runnable chainBack;
    private final Map<File, Button> chainLibraryButtons = new LinkedHashMap<>();
    private TextView chainStatus;
    private Button chainPlay, chainPause, chainStop, chainLoop, chainRewind, chainStopAndExit;
    private int chainStatusBeat;
    private final ArrayList<RoutSceneChain.Step> chainSteps = new ArrayList<>();
    private String chainTitle = "";
    private boolean chainLoops = true, chainOverlay, chainEditorVisible, chainHasInternalSound;
    private RoutSceneChain.Phrase scenePhrase = RoutSceneChain.Phrase.AUTO;
    private Button chainsButton;

    private static final class ChainLaunch {
        final String title;
        final File file;
        final long draft;
        final RoutSceneChain chain;

        ChainLaunch(String title, File file, long draft, RoutSceneChain chain) {
            this.title = title;
            this.file = file;
            this.draft = draft;
            this.chain = chain;
        }
    }
    private int selectedPad = -1;
    private Button sampleBankMode, sceneClips, percClips, synthClips;
    private Button clipBackButton, clipStopButton, clipRewindButton;
    private RoutClipTimeline controlClipTimeline;
    private SampleNodeEditor sampleNodePanel;
    private View sampleSoundPanel;
    private SamplePage samplePage = SamplePage.ENGINE;
    private RoutSliceEditor sliceEditor;
    private SliceExport pendingSliceExport;
    private SampleImport sampleImportTarget;

    private static final class SampleImport {
        final RoutPercussion kit;
        final int zone;

        SampleImport(RoutPercussion kit, int zone) {
            this.kit = kit;
            this.zone = zone;
        }
    }
    private final Button[] laneButtons = new Button[GestureEngine.LANES];
    private final LaneTile[] laneTiles = new LaneTile[GestureEngine.LANES];
    private final Runnable retry = this::scanMidi;
    private final Choreographer.FrameCallback frame = this::onFrame;
    private MidiManager midiManager;
    private MidiDevice midiDevice;
    private MidiInputPort midiPort;
    private RoutMidiInput.Endpoint midiEndpoint, midiOpeningPort;
    private RoutMidiInput midiInput;
    private RoutDj44 dj44;
    private String djPort = RoutMidiInput.OFF;
    private Button djButton;
    private TextView djInputReadout, djFocusReadout;
    private RoutSceneLibrary.Entry djScene;
    private Toast djToast;
    private boolean djPathsDirty;
    private final Runnable djTick = this::refreshDj44;
    private String midiInChoice = RoutMidiInput.AUTOMATIC, midiOutChoice = RoutMidiInput.AUTOMATIC;
    private String midiInLabel = "", midiOutLabel = "";
    private RoutModEditor.Learn midiLearn;
    private final RoutModulationMixer modulationMixer = new RoutModulationMixer();
    private List<RoutModulation.Mapping> learnedMappings = java.util.Collections.emptyList();
    private final java.util.Map<String, int[]> midiModulation = new java.util.HashMap<>();
    private Button ccOutput;
    private SurfaceView surface;
    private GestureRingsView rings;
    private FrameLayout ringsPanel;
    private GestureEngine.GroupLoop[] groupLoops;
    private final Button[][] loopButtons = new Button[2][6];
    private final TextView[] loopStatus = new TextView[2];
    private final TextView[] loopCrossfade = new TextView[2];
    private final long[] loopUiState = {-1,-1};
    private GestureSpaceView space;
    private Button fieldTab, ringsTab, spaceTab, pitchSpaceTab, pressureSpaceTab;
    private LinearLayout synthSpaceModes;
    private boolean synthSpacePitch = true;
    private LinearLayout header, captureRow, captureActions;
    private boolean ringsMode, spaceMode;
    private TextView connection;
    private String midiStatus = "Connecting USB MIDI…";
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
    private TextView gainLabel, scaleLabel, angleLabel, pathXLabel, pathYLabel;
    private SeekBar speedBar, controlsSpeedBar, translationSpeedBar;
    private SeekBar gainBar, scaleBar, angleBar, pathXBar, pathYBar;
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
    private enum PathShape {
        RANDOM("Random path", 2, MAX_PATH_POINTS, "Tap the path points"),
        LINE("Line", 2, 2, "Tap the two endpoints"),
        POLYGON("Polygon", 3, MAX_PATH_POINTS, "Tap the vertices");
        final String label, hint;
        final int min, max;
        PathShape(String label, int min, int max, String hint) {
            this.label = label;
            this.min = min;
            this.max = max;
            this.hint = hint;
        }
    }
    private PathShape pathShape;
    private View pathBuilder, randomPathSettings;
    private Button makePathButton, fillSelectedPath, pathSeedButton, undoPathPoint;
    private static final int PATH_DURATION_STEP_MS = 100;
    private int pathDuration = 4000, pathSeed = 1, pathZ = 65;
    private float pathWander = .4f;
    private View monitorPanel;
    private TextView monitorReadout, monitorCount;
    private final ArrayDeque<Integer> monitorMessages = new ArrayDeque<>(MIDI_MONITOR_LINES);
    private boolean monitorOpen, monitorPaused, monitorRenderQueued;
    private long monitorSent;
    private long lastMonitorRender;
    private View midiIoPanel;
    private Button midiInButton, midiOutButton;
    private TextView midiInStatus, midiOutStatus, midiRxActivity, midiTxActivity;
    private long midiLastRx, midiLastTx, midiReceived, midiTransmitted;
    private final Runnable midiIoTick = this::refreshMidiIo;
    private RoutSceneLibrary scenes;
    private boolean sceneWorkPending;
    private final Runnable workingCheckpoint = this::saveWorkingSession;
    private int selection = -1;
    private int takeoverLane = -1;
    private boolean analysisEnabled;
    private boolean started;
    private boolean capture;
    private boolean captureControls;
    private int laneSliderAxes;
    private boolean laneSliderTranslation;
    private boolean captureLaneSliders, laneSliderCanceled;
    private GestureEngine.Lane sliderLane;
    private boolean framePending;
    private boolean midiDeviceAvailable, midiSwitchPending;
    private RoutUsbMidi usbMidiSwitch;
    private Button enableUsbMidiButton;
    private final Runnable midiSwitchExpired = () -> {
        midiSwitchPending = false;
        refreshUsbMidiButton();
        if (started && !midiDeviceAvailable) toast("USB MIDI port did not appear. Check the USB data cable.");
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
    private boolean pathTransportPaused;
    private Button captureTakeButton, resampleButton, setupOutput;
    private LinearLayout setupPrimary, setupMidi, setupFileActions, setupShareActions, setupRecordActions;
    private android.widget.ScrollView setupMidiDetail;
    private enum SetupDesk { HOME, FILES, RECORD, IO, MONITOR }
    private SetupDesk setupDesk = SetupDesk.HOME;
    private boolean resampling;
    private enum RecordingMode {
        UPPER("Upper only", "MP4"), BOTH("Both screens", "MP4"), WAVE("Audio only", "WAV");
        final String label, extension;

        RecordingMode(String label, String extension) {
            this.label = label;
            this.extension = extension;
        }
    }
    private RecordingMode recordingMode = RecordingMode.UPPER;
    private RoutWaveCapture wave;
    private boolean recordingFinishing;
    private RoutVideo video;
    private RoutWebShare webShare;
    private RoutDialog webDialog;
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
            if (midiInput != null) midiInput.refresh();
            scanMidi();
        }

        @Override public void onDeviceRemoved(MidiDeviceInfo device) {
            if (midiInput != null) {
                midiInput.remove(device.getId());
                midiInput.refresh();
            }
            if (midiEndpoint != null && midiEndpoint.device.getId() == device.getId()
                    || midiOpeningPort != null && midiOpeningPort.device.getId() == device.getId()) {
                closeMidi();
            }
            scanMidi();
        }
    };

    @Override protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        String stagedName = savedState == null ? null : savedState.getString("preparedScenePack");
        if (stagedName != null && stagedName.matches("scene-pack-[-0-9]+\\.tmp"))
            preparedPack = new File(getCacheDir(), stagedName);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        zFullScale = getPreferences(MODE_PRIVATE).getInt("zFullScalePx", 40);
        analysisEnabled = getPreferences(MODE_PRIVATE).getBoolean("spatialMidi", false);
        midiMap = GestureMidiMap.fromPreference(
                getPreferences(MODE_PRIVATE).getBoolean("midiPaired", true),
                getPreferences(MODE_PRIVATE).getString("midiCc7", null));
        groupMixPage = getPreferences(MODE_PRIVATE).getBoolean("bankMixGroupsTab", false);
        showHelpers = getPreferences(MODE_PRIVATE).getBoolean("showHelpers", true);
        tempoClock.reset(SystemClock.uptimeMillis(), getPreferences(MODE_PRIVATE)
                .getInt("globalBpm", RoutPercussion.DEFAULT_BPM));
        updateMidiClockGrid();
        clockOut.mode(RoutMidiClock.Mode.saved(getPreferences(MODE_PRIVATE).getString("midiClockOut", "OFF")));
        masterLevel = getPreferences(MODE_PRIVATE).getInt("percMaster", 100);
        percussionAudio.setMaster(masterLevel);
        percussionAudio.setBuffer(RoutOutputBuffer.fromPreference(
                getPreferences(MODE_PRIVATE).getString(OUTPUT_BUFFER, null)));
        for (RoutOutputTrim.Preset preset : RoutOutputTrim.Preset.values()) {
            percussionAudio.outputTrim.setDb(preset, getPreferences(MODE_PRIVATE)
                    .getInt("outputTrim." + preset.name(), preset.defaultDb));
        }
        for (RoutOutputTrim.Profile profile : RoutOutputTrim.Profile.values()) {
            percussionAudio.outputTrim.setHighPass(profile, getPreferences(MODE_PRIVATE)
                    .getInt("outputHighPass." + profile.name(), 0));
        }
        updatePercussionEffects();
        banks = new GestureEngine[thorBuild() ? GestureEngine.MIDI_BANKS : 1];
        bankChannels = RoutBankChannels.fromPreference(getPreferences(MODE_PRIVATE).getString("bankMidiChannels", null));
        for (int i = 0; i < banks.length; i++) {
            banks[i] = new GestureEngine(i, tempoClock);
            banks[i].changeMidiChannels(bankChannels.get(i, RoutBankChannels.Role.PATH),
                    bankChannels.get(i, RoutBankChannels.Role.SPATIAL), midiBytes);
        }
        for (GestureEngine bank : banks) bank.timingBanks = banks;
        engine = banks[0];
        groupLoops = new GestureEngine.GroupLoop[] {
                new GestureEngine.GroupLoop(banks, 1), new GestureEngine.GroupLoop(banks, 2)
        };
        Arrays.fill(bankSelections, -1);
        Arrays.fill(laneEditorSelections, -1);
        Arrays.fill(bankPads, -1);
        updateMidiRouting(midiMap, analysisEnabled);
        scenes = new RoutSceneLibrary(getFilesDir());
        for (int bank = 0; bank < noteBanks.length; bank++) {
            int index = bank;
            noteBanks[bank] = new RoutMidiNotes(bankChannels.get(bank, RoutBankChannels.Role.NOTES), noteGates);
            strikeSinks[bank] = hit -> routePercussionHit(index, hit);
        }
        midiManager = (MidiManager) getSystemService(MIDI_SERVICE);
        if (thorBuild()) {
            midiInChoice = getPreferences(MODE_PRIVATE).getString("midiInPort", RoutMidiInput.AUTOMATIC);
            midiOutChoice = getPreferences(MODE_PRIVATE).getString("midiOutPort", RoutMidiInput.AUTOMATIC);
            midiInLabel = getPreferences(MODE_PRIVATE).getString("midiInLabel", "");
            midiOutLabel = getPreferences(MODE_PRIVATE).getString("midiOutLabel", "");
            dj44 = new RoutDj44(banks, this, groupLoops);
            dj44.followOnThor = getPreferences(MODE_PRIVATE).getBoolean("dj44Follow", false);
            boolean pathPercent = getPreferences(MODE_PRIVATE).getBoolean("dj44PercentDisplay", true);
            dj44.setDisplayScales(pathPercent, getPreferences(MODE_PRIVATE).getBoolean("dj44BankPercent", pathPercent));
            djPort = getPreferences(MODE_PRIVATE).getString("dj44Port", RoutMidiInput.OFF);
            readLearnedMappings();
            if (midiManager != null) {
                midiInput = new RoutMidiInput(midiManager, handler, this);
                midiInput.select(midiInChoice);
                midiInput.surface(djPort);
            }
            setVolumeControlStream(AudioManager.STREAM_MUSIC);
            thorDisplays = getSystemService(DisplayManager.class);
            usbMidiSwitch = ShizukuUsbMidi.create(this, handler);
        }
        buildInterface();
        if (thorBuild()) recoverWorkingSession();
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
        if (video != null) stopRecording();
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
        if (midiInput != null) midiInput.start();
        refreshDj44();
        scanMidi();
        refreshMidiIo();
        syncPercussionAudio();
        if (bankMeters != null) {
            percussionAudio.enableBankMeters(true);
            refreshBankMeters();
        }
        refreshPercussionPanel();
        refreshEditor();
        nextFrame();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
    }

    @Override protected void onPause() {
        resumed = false;
        touchScreens = 0;
        if (surface != null) surface.releaseMissingSynthTouches(0, SystemClock.uptimeMillis());
        cancelDjFollow();
        super.onPause();
    }

    @Override protected void onStop() {
        stopRecording();
        stopWebShare();
        clearChain();
        if (controller != null) controller.reset();
        long now = SystemClock.uptimeMillis();
        finishKeyCapture(now, false);
        saveWorkingSession();
        clockOut.stop(true);
        pathTransportPaused = true;
        for (GestureEngine bank : banks) {
            bank.pause(now);
            bank.clips.restart(now);
        }
        stopSoundPreview();
        percussionAudio.close();
        takeoverLane = -1;
        if (bankMeters != null) {
            handler.removeCallbacks(meterUpdate);
            percussionAudio.enableBankMeters(false);
        }
        flushMidi(now);
        started = false;
        handler.removeCallbacks(retry);
        handler.removeCallbacks(midiIoTick);
        Choreographer.getInstance().removeFrameCallback(frame);
        framePending = false;
        if (midiManager != null) midiManager.unregisterDeviceCallback(deviceCallback);
        midiLearn = null;
        handler.removeCallbacks(djTick);
        if (midiInput != null) midiInput.stop();
        if (thorDisplays != null) {
            thorDisplays.unregisterDisplayListener(thorDisplayListener);
            stopThorPresentation();
        }
        closeMidi();
        refreshLanes();
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (preparedPack != null) outState.putString("preparedScenePack", preparedPack.getName());
    }

    @Override protected void onDestroy() {
        stopUsbShare();
        handler.removeCallbacks(midiSwitchExpired);
        if (usbMidiSwitch != null) usbMidiSwitch.close();
        super.onDestroy();
    }

    private MidiDeviceInfo[] midiDevices() {
        return midiManager == null ? new MidiDeviceInfo[0] : midiManager.getDevices();
    }

    private void scanMidi() {
        if (!started) return;
        if (midiManager == null) {
            setMidiStatus("Android MIDI unavailable");
            return;
        }
        MidiDeviceInfo[] devices = midiDevices();
        List<RoutMidiInput.Endpoint> outputs = RoutMidiInput.endpoints(devices, false);
        refreshUsbMidiAvailability(devices, outputs);
        outputs.removeIf(port -> port.key.equals(djPort));
        boolean automatic = midiOutChoice.equals(RoutMidiInput.AUTOMATIC);
        if (midiOutChoice.equals(RoutMidiInput.OFF)) {
            handler.removeCallbacks(retry);
            setMidiStatus("MIDI output off");
            return;
        }
        if (!automatic && RoutMidiInput.matches(outputs, midiOutChoice) > 1) {
            if (midiPort != null || midiOpeningPort != null) closeMidi();
            setMidiStatus("Multiple matching MIDI output ports");
            return;
        }
        if (midiPort != null || midiOpeningPort != null) return;
        handler.removeCallbacks(retry);
        List<RoutMidiInput.Endpoint> candidates = RoutMidiInput.outputCandidates(outputs, midiOutChoice);
        if (!candidates.isEmpty()) {
            openMidiOutput(connectionGeneration, candidates, 0);
            return;
        }
        setMidiStatus(!automatic ? "Waiting for selected port" : midiSwitchPending ? "Waiting for USB MIDI port"
                : thorBuild() ? "USB MIDI disconnected" : "Connect USB MIDI or enable MIDI USB mode");
        scheduleRetry();
    }

    private void refreshUsbMidiAvailability(MidiDeviceInfo[] devices, List<RoutMidiInput.Endpoint> outputs) {
        boolean peripheral = false;
        midiDeviceAvailable = false;
        for (MidiDeviceInfo device : devices) midiDeviceAvailable |= device.getType() == MidiDeviceInfo.TYPE_USB;
        for (RoutMidiInput.Endpoint port : outputs) peripheral |= port.peripheral();
        if (!peripheral) {
            for (RoutMidiInput.Endpoint port : RoutMidiInput.endpoints(devices, true)) peripheral |= port.peripheral();
        }
        midiDeviceAvailable |= peripheral;
        if (peripheral && midiSwitchPending) {
            midiSwitchPending = false;
            handler.removeCallbacks(midiSwitchExpired);
            if (usbMidiSwitch != null) usbMidiSwitch.close();
        }
        refreshUsbMidiButton();
    }

    private void openMidiOutput(int generation, List<RoutMidiInput.Endpoint> candidates, int index) {
        if (index >= candidates.size()) {
            midiOpeningPort = null;
            setMidiStatus("MIDI output port unavailable");
            scheduleRetry();
            return;
        }
        RoutMidiInput.Endpoint port = candidates.get(index);
        midiOpeningPort = port;
        setMidiStatus("Opening " + port.label + "…");
        try {
            midiManager.openDevice(port.device, device -> finishMidiOutput(generation, candidates, index, device), handler);
        } catch (IllegalArgumentException | IllegalStateException | SecurityException unavailable) {
            openMidiOutput(generation, candidates, index + 1);
        }
    }

    private void finishMidiOutput(int generation, List<RoutMidiInput.Endpoint> candidates, int index, MidiDevice device) {
        if (!started || generation != connectionGeneration) {
            closeQuietly(device);
            return;
        }
        RoutMidiInput.Endpoint port = candidates.get(index);
        MidiInputPort output = null;
        try {
            if (device != null) output = device.openInputPort(port.number);
        } catch (IllegalArgumentException | IllegalStateException | SecurityException unavailable) {
            Log.d(TAG, "MIDI output disappeared while opening", unavailable);
        }
        if (output == null) {
            closeQuietly(device);
            openMidiOutput(generation, candidates, index + 1);
            return;
        }
        midiOpeningPort = null;
        midiDevice = device;
        midiPort = output;
        midiEndpoint = port;
        final MidiInputPort destination = output;
        clockOut.output((message, time) -> {
            try {
                destination.send(message, 0, message.length, time);
                return true;
            } catch (IOException unavailable) {
                handler.post(() -> {
                    if (midiPort != destination) return;
                    closeMidi();
                    scheduleRetry();
                    setMidiStatus("Reconnecting MIDI output…");
                });
                return false;
            }
        });
        for (int bank = 0; bank < banks.length; bank++) {
            banks[bank].resetMidi();
            noteBanks[bank].clear((status, note, velocity) -> {});
        }
        showMidiConnection();
        refreshMidiIo();
        Log.i(TAG, "Opened MIDI output " + port.label);
        flushMidi(SystemClock.uptimeMillis());
    }

    private void refreshUsbMidiButton() {
        if (enableUsbMidiButton == null) return;
        enableUsbMidiButton.setVisibility(setupDesk == SetupDesk.HOME && started && !midiDeviceAvailable && midiPort == null
                ? View.VISIBLE : View.INVISIBLE);
        enableUsbMidiButton.setEnabled(!midiSwitchPending);
        setText(enableUsbMidiButton, midiSwitchPending ? "Wait…" : "USB MIDI");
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
            showShizukuHelp("Start Shizuku using Wireless debugging, then return to ROUT and tap USB MIDI.");
        } else if (result == RoutUsbMidi.Result.DENIED) {
            showShizukuHelp("Allow ROUT in Shizuku’s authorized applications, then try again.");
        } else if (result == RoutUsbMidi.Result.FAILED) {
            toast("Could not switch USB mode. Check Shizuku and try again.");
            scanMidi();
        }
    }

    private void showShizukuHelp(String message) {
        menu().setTitle("Enable USB MIDI")
                .setMessage(message).setNegativeButton("Close", null)
                .setPositiveButton("Open Shizuku", (ignored, button) -> {
                    Intent open = getPackageManager().getLaunchIntentForPackage(RoutUsbMidi.SHIZUKU_PACKAGE);
                    if (open == null) open = new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://shizuku.rikka.app/download/"));
                    try { startActivity(open); }
                    catch (ActivityNotFoundException unavailable) { toast("Open Shizuku to continue."); }
                }).show();
    }

    private void showThorPresentation() {
        if (thorDisplays == null || thorPresentation != null || thorControls == null) return;
        for (Display display : thorDisplays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) {
            if (display.getDisplayId() == Display.DEFAULT_DISPLAY || !display.isValid()) continue;
            RoutThorPresentation presentation =
                    new RoutThorPresentation(this, display, thorControls);
            presentation.setOnDismissListener(dialog -> {
                if (thorPresentation == presentation) {
                    touchScreens &= ~2;
                    thorPresentation = null;
                    if (recordingMode == RecordingMode.BOTH) stopRecording();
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
        touchScreens &= ~2;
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
        midiOpeningPort = null;
        MidiInputPort port = midiPort;
        clockOut.output(null);
        midiPort = null;
        midiEndpoint = null;
        midiLastTx = 0;
        if (port != null) {
            for (GestureEngine bank : banks) {
                int size = bank.silenceMidi(midiBytes);
                if (size == 0) continue;
                try {
                    port.send(midiBytes, 0, size, System.nanoTime());
                } catch (IOException ignored) {
                    break;
                }
            }
        }
        byte[] release = new byte[3];
        allMidiNotesOff(false, (status, number, value) -> {
            if (port == null) return;
            release[0] = (byte) status;
            release[1] = (byte) number;
            release[2] = (byte) value;
            try {
                port.send(release, 0, release.length, System.nanoTime());
            } catch (IOException ignored) {
                // A physically disconnected endpoint can no longer receive a release.
            }
        });
        closeQuietly(port);
        closeQuietly(midiDevice);
        midiDevice = null;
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
        if (thorBuild()) {
            modulationMixer.update(banks, learnedMappings, midiModulation, now);
            publishInserts(now);
            if (modPatch != null) modPatch.showActivity(modulationMixer);
            if (mixerNavigation != null && bankMeters == null) {
                mixerNavigation.showModulation(mixerBank, banks[mixerBank].synthMode(), modulationMixer);
            }
            if (drumEditor != null) drumEditor.showModulation(activeBank, modulationMixer);
        }
        for (int index = 0; index < banks.length; index++) {
            GestureEngine bank = banks[index];
            if (bank.synthMode()) updateSynthOutput(index);
            else if (midiPort != null && bank.modulation.output.usb()) sendMidi(bank.encodeMidi(midiBytes, now));
        }
    }

    private void updateSynthOutput(int index) {
        GestureEngine bank = banks[index];
        RoutSynth synth = bank.synth;
        percussionAudio.configureSynthEffects(index, synth.effects);
        long now = SystemClock.uptimeMillis();
        for (GestureEngine.Lane lane : bank.lanes) {
            int path = lane.index;
            int note = bank.synthNote(lane);
            int velocity = note < 0 ? 0 : bank.synthVelocity(lane);
            int articulation = lane.articulation();
            boolean rearticulate = synth.updateNote(path, note, articulation, now);
            RoutPercussion.Route route = modulationMixer.synthRoute(index, path, synth.routes[path]);
            boolean sample = synth.playSample(index, lane, note, velocity, route, now, bank.clips, sampleOutput);
            percussionAudio.synthPitch(index, path, synth.output.internal() && !sample ? note : RoutSynth.REST,
                    velocity, lane.current.z, route,
                    bank.clips.soundPatch(true, path, synth.patches[path], now), articulation);
            if (midiPort != null) {
                int outgoing = synth.output.midi() && synth.audible(path) ? note : RoutSynth.REST;
                if (rearticulate && outgoing != RoutSynth.REST) {
                    noteBanks[index].pitch(path, RoutSynth.REST, 0, noteWire);
                }
                noteBanks[index].pitch(path, outgoing, velocity, noteWire);
            }
        }
    }

    private void allMidiNotesOff(boolean everyChannel, RoutMidiNotes.Wire wire) {
        for (RoutMidiNotes bank : noteBanks) handler.removeCallbacksAndMessages(bank);
        noteGates.allNotesOff(noteBanks, everyChannel, wire);
    }

    private void releaseBankNotes(int bank) {
        RoutSynth synth = banks[bank].synth;
        if (synth != null && synth.sampleKit != null) synth.sampleKit.sampler.releaseCells();
        percussionAudio.configureSynthEffects(bank, RoutSynthBankFx.Settings.DEFAULT);
        RoutMidiNotes notes = noteBanks[bank];
        handler.removeCallbacksAndMessages(notes);
        notes.clear(noteWire);
        for (int lane = 0; lane < GestureEngine.LANES; lane++) {
            percussionAudio.synthPitch(bank, lane, RoutSynth.REST, 0, 0, null, null, 0);
        }
    }

    private void routePercussionHit(int bank, RoutPercussion.Hit hit) {
        GestureEngine engine = banks[bank];
        RoutPercussion kit = engine.percussion;
        if (engine.sampleMode()) {
            if (kit.audible(hit.pad) && !engine.bankMuted) {
                hit.mix.bank = bank;
                kit.sampler.strike(hit, engine.clips, tempoClock.bpm, percussionAudio::strike);
            }
            return;
        }
        if (kit.output.internal()) {
            hit.mix.bank = bank;
            percussionAudio.strike(hit.withPatch(engine.clips.soundPatch(false, hit.pad, hit.patch, hit.at)));
        }
        if (!kit.output.midi() || midiPort == null) return;
        RoutMidiNotes notes = noteBanks[bank];
        handler.postAtTime(() -> {
            if (midiPort == null || !hit.valid() || !kit.audible(hit.pad)) return;
            int pitch = kit.note(hit.pad);
            int velocity = Math.max(1, Math.round(127 * hit.velocity));
            int id = notes.hit(pitch, velocity, noteWire);
            if (midiPort != null) {
                handler.postAtTime(() -> notes.releaseHit(pitch, id, noteWire), notes,
                        SystemClock.uptimeMillis() + 45);
            }
        }, notes, (long) Math.ceil(hit.at));
    }

    private void sendNote(int status, int note, int velocity) {
        if (midiPort == null) return;
        midiBytes[0] = (byte) status;
        midiBytes[1] = (byte) note;
        midiBytes[2] = (byte) velocity;
        sendMidi(3);
    }

    private void updateMidiRouting(GestureMidiMap map, boolean spatial) {
        midiMap = map;
        analysisEnabled = spatial;
        for (GestureEngine bank : banks) {
            int cleared = bank.changeMidiMap(map, midiBytes);
            if (!bank.noteMode() && bank.modulation.output.usb()) sendMidi(cleared);
            bank.setAnalysisEnabled(spatial);
        }
        refreshCcPage();
    }

    private void setMidiStatus(String status) {
        midiStatus = status;
        showMidiConnection();
        refreshMidiIo();
    }

    private void showMidiConnection() {
        if (engine.sampleMode()) {
            setText(connection, "SAMPLE  /  " + tempoClock.bpm + " BPM  /  INTERNAL");
        } else if (engine.percussionMode()) {
            setText(connection, "PERC  /  " + tempoClock.bpm + " BPM" + noteConnection(engine.percussion.output));
        } else if (engine.synthMode()) {
            setText(connection, "SYNTH" + noteConnection(engine.synth.output));
        } else if (engine.modulation.output == RoutModulation.Output.INTERNAL) {
            setText(connection, "MIDI CC  /  INTERNAL");
        } else if (midiPort != null) {
            setText(connection, "MIDI  /  " + midiMap.formatLabel() + "  /  CH " + bankChannels.get(activeBank, RoutBankChannels.Role.PATH));
        } else {
            setText(connection, midiStatus);
        }
    }

    private String noteConnection(RoutMidiNotes.Output output) {
        if (!output.midi()) return "  /  INTERNAL";
        return "  /  " + output.label + "  /  " + (midiPort == null ? "MIDI NOT CONNECTED" : "CH " + bankChannels.get(activeBank, RoutBankChannels.Role.NOTES));
    }

    private void sendMidi(int length) {
        if (midiPort == null || length == 0) return;
        try {
            midiPort.send(midiBytes, 0, length, System.nanoTime());
            midiLastTx = SystemClock.uptimeMillis();
            midiTransmitted += length / 3;
            if (monitorOpen && !monitorPaused) recordMonitorMessages(length);
        } catch (IOException error) {
            Log.w(TAG, "MIDI send failed", error);
            closeMidi();
            scheduleRetry();
            setMidiStatus("Reconnecting MIDI output…");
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
        setText(monitorCount, "MIDI out · " + monitorSent + " messages");
        StringBuilder lines = new StringBuilder();
        for (int message : monitorMessages) {
            if (lines.length() != 0) lines.append('\n');
            int status = (message >> 16) & 0xf0;
            String type = status == 0x90 ? "ON" : status == 0x80 ? "OFF" : "CC";
            lines.append(String.format(Locale.US, "CH %02d   %3s %03d   %03d", ((message >> 16) & 15) + 1,
                    type, (message >> 8) & 127, message & 127));
        }
        setText(monitorReadout, lines.length() == 0 ? "Waiting for outgoing MIDI…" : lines.toString());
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
        Button notesOff = button("All Notes Off");
        notesOff.setOnClickListener(view -> {
            if (midiPort == null) { toast("No MIDI output connected"); return; }
            allMidiNotesOff(true, noteWire);
        });
        appendButton(actions, notesOff);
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
        if (thorBuild()) {
            activateThorPage(THOR_SETUP);
            toggleSetupDesk(SetupDesk.MONITOR);
            return;
        }
        monitorOpen = !monitorOpen;
        monitorPanel.setVisibility(monitorOpen ? View.VISIBLE : View.GONE);
        if (monitorOpen && midiIoPanel != null) {
            midiIoPanel.setVisibility(View.GONE);
            refreshMidiIo();
        }
        renderMidiMonitor();
    }

    private void toggleMidiIo() { toggleSetupDesk(SetupDesk.IO); }

    private void toggleSetupDesk(SetupDesk next) {
        if (editingOutput) closeUpperPanel();
        showSetupDesk(setupDesk == next ? SetupDesk.HOME : next);
    }

    private void showSetupDesk(SetupDesk next) {
        setupDesk = next;
        if (setupMidiDetail == null) return;
        boolean home = next == SetupDesk.HOME;
        boolean midi = next == SetupDesk.IO || next == SetupDesk.MONITOR;
        int primary = next == SetupDesk.FILES ? 0 : next == SetupDesk.RECORD ? 3 : -1;
        for (int i = 0; i < 4; i++) {
            setupPrimary.getChildAt(i).setVisibility(home || i == primary ? View.VISIBLE : View.INVISIBLE);
            setupMidi.getChildAt(i).setVisibility(home || next == SetupDesk.MONITOR && i == 3 ? View.VISIBLE : View.INVISIBLE);
        }
        setText((Button)setupPrimary.getChildAt(0), next == SetupDesk.FILES ? "Back" : "Files");
        setText((Button)setupPrimary.getChildAt(3), next == SetupDesk.RECORD ? "Back" : "Record");
        setText((Button)setupMidi.getChildAt(0), "MIDI I/O");
        setText((Button)setupMidi.getChildAt(3), next == SetupDesk.MONITOR ? "Back" : "MIDI Monitor");
        setupPrimary.setVisibility(next == SetupDesk.IO ? View.GONE : View.VISIBLE);
        setupMidi.setVisibility(home || next == SetupDesk.MONITOR ? View.VISIBLE : View.GONE);
        setupFileActions.setVisibility(next == SetupDesk.FILES ? View.VISIBLE : View.GONE);
        setupShareActions.setVisibility(next == SetupDesk.FILES ? View.VISIBLE : View.GONE);
        setupRecordActions.setVisibility(next == SetupDesk.RECORD ? View.VISIBLE : View.GONE);
        setupMidiDetail.setVisibility(midi ? View.VISIBLE : View.GONE);
        setupMidiDetail.scrollTo(0, 0);
        midiIoPanel.setVisibility(next == SetupDesk.IO ? View.VISIBLE : View.GONE);
        monitorOpen = next == SetupDesk.MONITOR;
        monitorPanel.setVisibility(monitorOpen ? View.VISIBLE : View.GONE);
        if (monitorOpen) renderMidiMonitor();
        refreshUsbMidiButton();
        refreshMidiIo();
    }

    private void buildMidiIo(LinearLayout setup) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        addMidiIoRow(panel, true);
        // Back shares the original MIDI I/O slot. The preset and its readout stay alongside it.
        LinearLayout surfaceRow = controlPanel(LinearLayout.HORIZONTAL);
        surfaceRow.setGravity(Gravity.CENTER_VERTICAL);
        action(surfaceRow, "Back", this::toggleMidiIo);
        action(surfaceRow, "Channels", this::showBankChannels);
        djButton = action(surfaceRow, "DJ44", this::chooseDj44);
        djInputReadout = label("", 12, MUTED);
        djInputReadout.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams readout = new LinearLayout.LayoutParams(0, -2, 2);
        readout.leftMargin = dp(10);
        surfaceRow.addView(djInputReadout, readout);
        addPanelBelow(panel, surfaceRow, -1);
        addMidiIoRow(panel, false);
        setup.addView(panel, new LinearLayout.LayoutParams(-1, -2));
        panel.setVisibility(View.GONE);
        midiIoPanel = panel;
    }

    private void addMidiIoRow(LinearLayout panel, boolean input) {
        LinearLayout row = controlPanel(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView direction = label(input ? "IN" : "OUT", 13, INK);
        row.addView(direction, new LinearLayout.LayoutParams(dp(37), -2));
        Button choice = action(row, "", () -> chooseMidiIo(input));
        choice.setSingleLine();
        choice.setEllipsize(android.text.TextUtils.TruncateAt.END);
        ((LinearLayout.LayoutParams) choice.getLayoutParams()).weight = 2;
        TextView status = label("", 12, MUTED);
        status.setSingleLine();
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams statusLayout = new LinearLayout.LayoutParams(0, -2, 2);
        statusLayout.leftMargin = dp(8);
        row.addView(status, statusLayout);
        if (!input) {
            clockOutButton = action(row, "Clock Off", this::chooseClockOutput);
            clockOutButton.setSingleLine();
            clockOutButton.setContentDescription("MIDI clock output mode");
        }
        TextView activity = label("", 13, MUTED);
        activity.setGravity(Gravity.END);
        activity.setSingleLine();
        row.addView(activity, new LinearLayout.LayoutParams(dp(100), -2));
        addPanelBelow(panel, row, -1);
        if (input) {
            midiInButton = choice;
            midiInStatus = status;
            midiRxActivity = activity;
        } else {
            midiOutButton = choice;
            midiOutStatus = status;
            midiTxActivity = activity;
        }
    }

    private void chooseClockOutput() {
        RoutMidiClock.Mode[] modes = RoutMidiClock.Mode.values();
        String[] labels = {"Off", "Clock only", "Clock + Run"};
        menu().setTitle("MIDI CLOCK OUT").setSingleChoiceItems(labels, clockOut.mode().ordinal(), (dialog, which) -> {
            if (modes[which] == RoutMidiClock.Mode.RUN && (GestureEngine.anyPathPlaying(banks)
                    || chainCursor != null && !chainCursor.paused())) clockOut.play(false);
            clockOut.mode(modes[which]);
            getPreferences(MODE_PRIVATE).edit().putString("midiClockOut", modes[which].name()).apply();
            dialog.dismiss();
            refreshMidiIo();
        }).setNegativeButton("Cancel", null).show();
    }

    private void refreshMidiIo() {
        handler.removeCallbacks(midiIoTick);
        if (!started || midiIoPanel == null || activeThorPage != THOR_SETUP || bankPickerVisible
                || midiIoPanel.getVisibility() != View.VISIBLE) return;
        setText(djButton, RoutMidiInput.OFF.equals(djPort) ? "DJ44 · Off"
                : midiInput != null && midiInput.feedbackReady() ? "DJ44 · Connected"
                : midiInput != null && midiInput.surfaceReceived() ? "DJ44 · Input only" : "DJ44 · Waiting");
        boolean useDj44 = dj44 != null && !RoutMidiInput.OFF.equals(djPort);
        setText(djInputReadout, useDj44 ? dj44.inputReadout() : "Select the DJ44 port");
        setText(midiInButton, midiChoiceName(true, midiInChoice, midiInLabel));
        setText(midiOutButton, midiChoiceName(false, midiOutChoice, midiOutLabel));
        setText(midiInStatus, midiInput == null ? "Android MIDI unavailable" : midiInput.status());
        RoutMidiClock.Mode clockMode = clockOut.mode();
        setText(clockOutButton, clockMode == RoutMidiClock.Mode.OFF ? "Clock Off" : clockMode.label);
        setText(midiOutStatus, midiEndpoint == null ? midiStatus
                : clockMode != RoutMidiClock.Mode.OFF ? tempoClock.bpm + " BPM · " + clockOut.pulses() + " ticks"
                : midiOutChoice.isEmpty() ? midiEndpoint.label : "Connected");
        long now = SystemClock.uptimeMillis();
        showMidiActivity(midiRxActivity, "RX", midiReceived, midiLastRx, now);
        showMidiActivity(midiTxActivity, "TX", midiTransmitted, midiLastTx, now);
        handler.postDelayed(midiIoTick, 200);
    }

    private static String midiChoiceName(boolean input, String key, String label) {
        if (key.isEmpty()) return input ? "All inputs" : "Auto (USB)";
        if (key.equals(RoutMidiInput.OFF)) return "Off";
        return label.isEmpty() ? "Saved port" : label;
    }

    private static void showMidiActivity(TextView view, String prefix, long count, long last, long now) {
        setText(view, prefix + "  " + count);
        int color = last > 0 && now - last < 450 ? PanelStyle.ACCENT : MUTED;
        if (view.getCurrentTextColor() != color) view.setTextColor(color);
    }

    private void chooseDj44() {
        List<RoutMidiInput.Endpoint> ports = RoutMidiInput.endpoints(midiDevices(), true);
        ArrayList<String> keys = new ArrayList<>(), labels = new ArrayList<>();
        keys.add(RoutMidiInput.OFF);
        labels.add("Off");
        for (RoutMidiInput.Endpoint port : ports) {
            if (port.number >= port.device.getInputPortCount() || RoutMidiInput.matches(ports, port.key) != 1) continue;
            keys.add(port.key);
            labels.add(port.label);
        }
        menu().setTitle("DJ44 · controller and feedback port")
                .setSingleChoiceItems(labels.toArray(new String[0]), keys.indexOf(djPort), (dialog, index) -> {
                    dialog.dismiss();
                    String next = keys.get(index);
                    if (djPort.equals(next)) return;
                    if (midiEndpoint != null && midiEndpoint.key.equals(next) || midiOpeningPort != null) closeMidi();
                    dj44.disconnect(SystemClock.uptimeMillis());
                    djPort = next;
                    getPreferences(MODE_PRIVATE).edit().putString("dj44Port", next).apply();
                    if (midiInput != null) midiInput.surface(next);
                    scanMidi();
                    refreshDj44();
                    refreshMidiIo();
                }).setNeutralButton("LCD scale", (dialog, which) -> chooseDjDisplayScale())
                .setPositiveButton("Follow on Thor · " + (dj44.followOnThor ? "On" : "Off"), (dialog, which) ->
                        menu().setTitle("Follow on Thor").setSingleChoiceItems(new String[]{"Off", "On"},
                                dj44.followOnThor ? 1 : 0, (choice, index) -> {
                                    dj44.followOnThor = index == 1;
                                    getPreferences(MODE_PRIVATE).edit().putBoolean("dj44Follow", dj44.followOnThor).apply();
                                }).setNegativeButton("Cancel", null).show())
                .setNegativeButton("Cancel", null).show();
    }

    private void chooseDjDisplayScale() {
        String[] layers = {"Playheads  ·  " + scaleName(dj44.percentDisplay()),
                "Banks (Shift)  ·  " + scaleName(dj44.bankPercentDisplay()), "Test displays + bars"};
        menu().setTitle("DJ44 LCD scale").setItems(layers, (dialog, layer) -> {
            if (layer == 2) {
                if (midiInput == null || !midiInput.feedbackReady()) {
                    toast("DJ44 feedback unavailable · check the DJ44 port");
                    return;
                }
                dj44.testDisplays(SystemClock.uptimeMillis());
                toast("02 / 06 · left bar low, right high. Hold Shift to swap bars.");
                return;
            }
            boolean bank = layer == 1;
            boolean selected = bank ? dj44.bankPercentDisplay() : dj44.percentDisplay();
            String[] scales = {scaleName(true), scaleName(false)};
            menu().setTitle(bank ? "Banks · match hardware Shift scale" : "Playheads · match hardware scale")
                    .setSingleChoiceItems(scales, selected ? 0 : 1, (choice, index) -> {
                        choice.dismiss();
                        boolean pathPercent = bank ? dj44.percentDisplay() : index == 0;
                        boolean bankPercent = bank ? index == 0 : dj44.bankPercentDisplay();
                        dj44.setDisplayScales(pathPercent, bankPercent);
                        getPreferences(MODE_PRIVATE).edit().putBoolean("dj44PercentDisplay", pathPercent)
                                .putBoolean("dj44BankPercent", bankPercent).apply();
                        refreshDj44();
                    }).setNegativeButton("Cancel", null).show();
        }).setNegativeButton("Cancel", null).show();
    }

    private static String scaleName(boolean percent) {
        return percent ? "1 · Percent" : "9 · Direct";
    }

    private void refreshDj44() {
        handler.removeCallbacks(djTick);
        boolean enabled = started && dj44 != null && midiInput != null && !RoutMidiInput.OFF.equals(djPort);
        boolean connected = enabled && midiInput.surfaceReceived();
        if (djFocusReadout != null && connected != (djFocusReadout.getVisibility() == View.VISIBLE)) {
            djFocusReadout.setVisibility(connected ? View.VISIBLE : View.GONE);
            deckFocusChanged();
        }
        if (!enabled) return;
        long now = SystemClock.uptimeMillis();
        dj44.tick(now);
        if (midiInput.feedbackReady()) dj44.refresh();
        handler.postDelayed(djTick, 80);
    }

    @Override public RoutDj44.FollowPage openStripPage() {
        if (mixerPage == PercPage.EQ) return RoutDj44.FollowPage.EQ;
        if (mixerPage == PercPage.MIX) return RoutDj44.FollowPage.MIX;
        if (mixerPage == PercPage.SENDS) return RoutDj44.FollowPage.SENDS;
        return null;
    }

    private boolean canFollowDj(RoutDj44.FollowPage page) {
        return resumed && touchScreens == 0 && openDialogs == 0
                && !sceneWorkPending && upperSurfaces != null && (dj44.followOnThor || page == openStripPage());
    }

    @Override public void follow(RoutDj44.FollowPage page, int bank, int strip, String control, int pickup) {
        if (!canFollowDj(page)) return;
        if (pendingFollowPage == null) upperSurfaces.postOnAnimation(showPendingFollow);
        pendingFollowPage = page;
        pendingFollowBank = bank;
        pendingFollowStrip = strip;
        pendingFollowControl = control;
        pendingPickup = pickup;
    }

    private void cancelDjFollow() {
        if (pendingFollowPage != null) upperSurfaces.removeCallbacks(showPendingFollow);
        pendingFollowPage = null;
    }

    private void showDjFollow() {
        RoutDj44.FollowPage target = pendingFollowPage;
        pendingFollowPage = null;
        if (target == null || !canFollowDj(target)) return;
        int bank = pendingFollowBank;
        if (target == RoutDj44.FollowPage.BANKS || target == RoutDj44.FollowPage.GROUPS) {
            boolean groups = target == RoutDj44.FollowPage.GROUPS;
            if (bankMeters == null || groupMixPage != groups) showBankMixer(groups, true);
        } else {
            PercPage page = target == RoutDj44.FollowPage.EQ ? PercPage.EQ
                    : target == RoutDj44.FollowPage.SENDS ? PercPage.SENDS : PercPage.MIX;
            if (mixerBank != bank || mixerPage != page) showStripMixer(bank, page, true);
        }
        if (mixerNavigation != null) mixerNavigation.indicate(pendingFollowStrip, pendingFollowControl, pendingPickup);
    }

    void dialogShowing(boolean showing) {
        openDialogs += showing ? 1 : -1;
        if (showing) cancelDjFollow();
    }

    @Override public void deckFocusChanged() {
        if (djFocusReadout == null) return;
        if (djFocusReadout.getVisibility() == View.VISIBLE) {
            setText(djFocusReadout, "L " + dj44.focusLabel(0) + "   R " + dj44.focusLabel(1));
        }
        for (int strip = 0; strip < mixerStripTitles.length; strip++) {
            if (mixerStripTitles[strip] != null) setMixerStripTitle(mixerStripTitles[strip], strip);
        }
        refreshLanes();
    }

    private String djDeckMark(int lane) {
        return djFocusReadout != null && djFocusReadout.getVisibility() == View.VISIBLE
                ? dj44.deckMark(activeBank, lane) : "";
    }

    @Override public int mainLevel() { return masterLevel; }

    @Override public void setMainLevel(int percent) {
        if (masterLevel == percent) return;
        masterLevel = percent;
        percussionAudio.setMaster(percent);
        if (outputMainSlider != null) {
            outputMainSlider.setProgress(percent);
            setText(outputMainValue, percent + "%");
        }
        getPreferences(MODE_PRIVATE).edit().putInt("percMaster", percent).apply();
        scheduleWorkingSession();
    }

    @Override public RoutBankGroups groups() { return percussionAudio.bankGroups; }
    @Override public void mix(int target, int percent) { changeMixTarget(target, percent); }
    @Override public boolean feedback(int deck, int cc, int value) { return midiInput.feedback(deck, cc, value); }
    @Override public void pathsChanged() {
        if (ringsMode) refreshGroupLoops();
        djPathsDirty = true;
        scheduleWorkingSession();
        nextFrame();
    }

    @Override public void toggleStripMute(int bank, int strip) {
        GestureEngine target = banks[bank];
        if (!target.noteMode()) return;
        rememberUndo();
        target.toggleStripMute(strip);
        if (bank == mixerBank && mixerNavigation != null && bankMeters == null)
            mixerNavigation.showStripMute(strip, target.stripMuted(strip), RECORD);
        if (target.synthMode()) updateSynthOutput(bank);
        scheduleWorkingSession();
        nextFrame();
    }

    @Override public void stripChanged(int bank, int strip, String control, int value) {
        if (banks[bank].synthMode()) updateSynthOutput(bank);
        if (bank == mixerBank && mixerNavigation != null && bankMeters == null)
            mixerNavigation.readValue(strip, control, value);
        scheduleWorkingSession();
        nextFrame();
    }

    @Override public void scenes(int direction) {
        if (sceneWorkPending) return;
        if (direction == 0) {
            if (djScene != null) recallScene(djScene);
            return;
        }
        if (sceneEntries.isEmpty()) {
            runSceneWork("Could not browse scenes", scenes::list, entries -> {
                sceneEntries = entries;
                if (entries.isEmpty()) toast("Save a scene first");
                else highlightDjScene(direction);
            });
        } else highlightDjScene(direction);
    }

    private void highlightDjScene(int direction) {
        RoutSceneLibrary.Entry from = djScene == null ? currentScene : djScene;
        int index = direction > 0 ? -1 : 0;
        for (int i = 0; from != null && i < sceneEntries.size(); i++) {
            if (from.file.equals(sceneEntries.get(i).file)) { index = i; break; }
        }
        index = Math.floorMod(index + direction, sceneEntries.size());
        djScene = sceneEntries.get(index);
        scenePageIndex = index / SCENES_PER_PAGE;
        refreshScenePage(false);
        setText(touchReadout, "Browse · " + djScene.name);
        if (djToast != null) djToast.cancel();
        djToast = Toast.makeText(this, "Browse · " + djScene.name, Toast.LENGTH_SHORT);
        djToast.show();
    }

    private void chooseMidiIo(boolean input) {
        List<RoutMidiInput.Endpoint> ports = RoutMidiInput.endpoints(midiDevices(), input);
        ports.sort((a, b) -> a.label.compareToIgnoreCase(b.label));
        String selected = input ? midiInChoice : midiOutChoice;
        ArrayList<String> keys = new ArrayList<>(), labels = new ArrayList<>();
        keys.add(RoutMidiInput.AUTOMATIC);
        labels.add(midiChoiceName(input, RoutMidiInput.AUTOMATIC, ""));
        keys.add(RoutMidiInput.OFF);
        labels.add("Off");
        for (RoutMidiInput.Endpoint port : ports) {
            if (keys.contains(port.key)) continue;
            keys.add(port.key);
            labels.add(port.label + (RoutMidiInput.matches(ports, port.key) > 1 ? " · multiple matches" : ""));
        }
        int checked = keys.indexOf(selected);
        menu().setTitle(input ? "MIDI input · Learn" : "MIDI output")
                .setSingleChoiceItems(labels.toArray(new String[0]), checked, (dialog, index) -> {
                    String key = keys.get(index);
                    if (RoutMidiInput.matches(ports, key) > 1) {
                        toast("Connect one matching device to select this port.");
                        return;
                    }
                    dialog.dismiss();
                    selectMidiIo(input, key, labels.get(index));
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void selectMidiIo(boolean input, String key, String label) {
        if (input) {
            if (midiInChoice.equals(key)) return;
            midiInChoice = key;
            midiInLabel = label;
            midiLearn = null;
            midiLastRx = 0;
            midiReceived = 0;
            if (midiInput != null) midiInput.select(key);
            getPreferences(MODE_PRIVATE).edit().putString("midiInPort", key).putString("midiInLabel", label).apply();
        } else {
            if (midiOutChoice.equals(key)) return;
            closeMidi();
            midiTransmitted = 0;
            midiOutChoice = key;
            midiOutLabel = label;
            getPreferences(MODE_PRIVATE).edit().putString("midiOutPort", key).putString("midiOutLabel", label).apply();
            scanMidi();
        }
        refreshMidiIo();
    }

    private void onFrame(long frameTimeNanos) {
        framePending = false;
        long now = SystemClock.uptimeMillis();
        if (djPathsDirty) {
            djPathsDirty = false;
            refreshLanes();
            refreshEditor();
        }
        boolean sticksMoving = tickController(now);
        advanceChain(now);
        boolean active = chainCursor != null && !chainCursor.paused() || engine.capturingSynthKeys();
        active |= engine.linkedCapture();
        if (phraseWaiting && !engine.waitingForPhrase(now)) refreshCapture();
        if (engine.linkedCaptureDone(now) || engine.keyCaptureLimitReached(now)) {
            if (finishKeyCapture(now, true)) scheduleWorkingSession();
            refreshLanes();
            refreshEditor();
        }
        for (int index = 0; index < banks.length; index++) {
            GestureEngine bank = banks[index];
            active |= bank.tick(now) || bank.clips.running();
        }
        if (engine.percussionMode()) {
            for (double flash : engine.percussion.flash) active |= flash > 0 && now - flash < 230;
        }
        flushMidi(now);
        for (int index = 0; index < banks.length; index++) banks[index].playPercussion(now, strikeSinks[index]);
        invalidateSurface();
        if (drumEditor != null) drumEditor.refreshClip(now);
        refreshAutomation();
        refreshParameterClipButtons();
        if (controlClipTimeline != null) controlClipTimeline.advance(now);
        if (sampleNodePanel != null) sampleNodePanel.refresh();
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
        controllerTouch(event, false);
        return super.dispatchTouchEvent(event);
    }

    @Override public void onBackPressed() {
        if (percLinkBack != null) percLinkBack.run();
        else if (chainBack != null) chainBack.run();
        else if (thorBuild() && activeThorPage == THOR_SETUP && setupDesk != SetupDesk.HOME)
            showSetupDesk(SetupDesk.HOME);
        else super.onBackPressed();
    }

    boolean handleControllerKey(KeyEvent event) { return controller != null && controller.key(event); }
    boolean handleControllerMotion(MotionEvent event) { return controller != null && controller.motion(event); }

    void controllerTouch(MotionEvent event, boolean lower) {
        int bit = lower ? 2 : 1;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touchScreens |= bit;
                cancelDjFollow();
                if (mixerNavigation != null) mixerNavigation.clearIndicator();
                break;
            case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                touchScreens &= ~bit;
                break;
        }
        if (controller != null && event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            controller.clearFocus();
            if (scrubLane != null) controllerSticks(0, rightStickX, rightStickY);
        }
    }

    ViewGroup chainNavigationPanel() { return chainOverlay || editingOutput ? (ViewGroup) upperPanel : null; }

    void invalidateUpperFocus() {
        if (upperSurfaces != null) upperSurfaces.invalidate();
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
                if (press && bankPickerVisible) setBankPickerVisible(false);
                else if (press && percLinkBack != null) percLinkBack.run();
                else if (press && chainBack != null) chainBack.run();
                else if (press && controlClipTimeline != null) closeControlClip();
                else if (press && bankMeters != null) closeBankMixer();
                else if (press && (modPatch != null || sampleNodePanel != null
                        || sampleSoundPanel != null || sliceEditor != null || fxEditor != null)) closeUpperPanel();
                else if (press && mixerPanelOpen()) closeStripMixer();
                else if (press && selection >= 0 && fieldMode() && !grouping
                        && !creatingPath() && activeThorPage != THOR_CREATE) armTakeover(selection);
                return true;
            case KeyEvent.KEYCODE_BUTTON_X:
                if (press) setSurfaceMode(fieldMode() ? 1 : ringsMode ? 2 : 0);
                return true;
            case KeyEvent.KEYCODE_BUTTON_Y:
                if (press && activeThorPage == THOR_LANES) activateThorEditPage((activeThorEditPage + 1) % 3);
                else if (press && activeThorPage == THOR_GROUPS) groupBlendToggle.performClick();
                else if (press && !bankPickerVisible && (activeThorPage == THOR_PERC || activeThorPage == THOR_SYNTH)) {
                    PercPage current = currentNotePage();
                    selectNotePage(current != previousNotePage ? previousNotePage
                            : current == PercPage.SOUND ? PercPage.MIX : PercPage.SOUND);
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_L1:
            case KeyEvent.KEYCODE_BUTTON_R1:
                if (press) {
                    int step = code == KeyEvent.KEYCODE_BUTTON_L1 ? -1 : 1;
                    if (chainOverlay) return true;
                    if (activeThorPage == THOR_SCENES && !bankPickerVisible) stepScene(step);
                    else if (mixerPanelOpen() && !bankPickerVisible) mixerNavigation.stepStrip(step);
                    else if (activeThorPage == THOR_PERC && percPage == PercPage.SOUND
                            && (upperPanel == null || sampleNodePanel != null || sampleSoundPanel != null)
                            && !bankPickerVisible) {
                        mixerNodes[Math.floorMod(mixerPad() + step, RoutPercussion.PADS)].performClick();
                    } else stepControllerLane(step);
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

    void stepBank(int direction, boolean skipEmpty) {
        switchBank(GestureEngine.adjacentBank(banks, activeBank, direction, skipEmpty));
    }

    private void stepControllerLane(int step) {
        long now = SystemClock.uptimeMillis();
        finishControllerScrub(now);
        selection = selection == -1 ? (step > 0 ? 0 : engine.lanes.length - 1)
                : Math.floorMod(selection + step, engine.lanes.length);
        takeoverLane = -1;
        if (engine.synthMode() && activeThorPage == THOR_SYNTH && synthPage == PercPage.SOUND) {
            engine.synth.nextKeyPath = -1;
            refreshSynthPage();
        }
        updateAfterLoopEdit(now);
    }

    void toggleControllerTransport() {
        if (chainCursor != null) {
            if (chainCursor.paused()) resumeChain();
            else pauseChain();
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (finishKeyCapture(now, true)) {
            clockOut.play(false);
            updateAfterLoopEdit(now);
            return;
        }
        // With external transport enabled, Play/Pause also works with no recorded paths.
        boolean externalRunning = clockOut.mode() == RoutMidiClock.Mode.RUN && clockOut.running();
        pathTransportPaused = GestureEngine.togglePathTransport(banks, pathTransportPaused, now, externalRunning);
        if (pathTransportPaused) {
            clockOut.stop(false);
            allMidiNotesOff(false, noteWire);
        } else clockOut.play(false);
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
        boolean scrubbing = scrubStick != 0 && lane != null && !creatingPath();
        if (scrubLane != null && (!scrubbing || scrubLane != lane)) finishControllerScrub(now);
        if (scrubbing) {
            if (scrubLane == null && engine.beginScrub(lane, STICK_SCRUB_POINTER, now)) scrubLane = lane;
            if (scrubLane == lane && lane.scrubPointer == STICK_SCRUB_POINTER && seconds > 0) {
                float delta = Math.copySign(scrubStick * scrubStick, scrubStick) * seconds;
                engine.scrubTo(lane, engine.playhead(lane) + delta, now, true);
            } else if (lane.scrubPointer != STICK_SCRUB_POINTER) scrubLane = null;
        }
        boolean movingPath = activeThorPage == THOR_LANES && !bankPickerVisible && !creatingPath()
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
        else if (ringsMode) { rings.invalidate(); refreshGroupLoops(); }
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
                    if (controller != null) controller.drawFocus(canvas, this);
                }
            };
            controls.setOrientation(LinearLayout.VERTICAL);
            controls.setMotionEventSplittingEnabled(true);
            controls.setPadding(dp(18), dp(6), dp(18), dp(4));
            controls.setBackgroundColor(PanelStyle.BACK);
        }

        header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        connection = label(midiStatus, 11, MUTED);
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
        fixButtonWidth(captureModeButton, "Path", "Notes", "Controls");
        captureModeButton.setContentDescription("Capture mode: Path");
        captureModeButton.setOnClickListener(view -> setCaptureTarget(!captureControls));
        if (!thor) appendButton(captureActions, captureModeButton);
        captureButton = button("Capture off");
        fixButtonWidth(captureButton, "Capture off", "● Capture on", "Wait phrase");
        captureButton.setOnClickListener(view -> {
            long now = SystemClock.uptimeMillis();
            if (padControls()) surface.cancelTouches(now);
            if (finishKeyCapture(now, true)) updateAfterLoopEdit(now);
            else {
                capture = !capture;
                if (capture && !captureControls) {
                    if (engine.armPercCapture(selection, now)) nextFrame();
                    else if (engine.percLinkPeriodMs(selection) > RoutPercLink.MAX_CAPTURE_MS) {
                        capture = false;
                        toast("Linked capture exceeds 4 minutes. Shorten CYCLES or the drum path.");
                    }
                }
                refreshCapture();
            }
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
        rings = new GestureRingsView(this, engine, laneColors, this::ringChanged);
        ringsPanel = new FrameLayout(this);
        ringsPanel.addView(rings, new FrameLayout.LayoutParams(-1, -1));
        if (thorBuild()) {
            addGroupLoopColumn(0);
            addGroupLoopColumn(1);
        }
        ringsPanel.setVisibility(View.GONE);
        space = new GestureSpaceView(this, engine, laneColors);
        space.setVisibility(View.GONE);
        FrameLayout surfaces = new FrameLayout(this) {
            @Override protected void dispatchDraw(Canvas canvas) {
                super.dispatchDraw(canvas);
                if (controller != null && (chainOverlay || editingOutput)) controller.drawFocus(canvas, this);
            }
        };
        upperSurfaces = surfaces;
        surfaces.addView(surface, new FrameLayout.LayoutParams(-1, -1));
        surfaces.addView(ringsPanel, new FrameLayout.LayoutParams(-1, -1));
        surfaces.addView(space, new FrameLayout.LayoutParams(-1, -1));
        if (thor) {
            buildModReminder(surfaces);
            buildSynthSpaceModes(surfaces);
        }
        LinearLayout.LayoutParams fieldLayout = new LinearLayout.LayoutParams(-1, 0, 1);
        if (!thor) fieldLayout.topMargin = dp(CONTROL_PANEL_GAP_DP);
        root.addView(surfaces, fieldLayout);
        LinearLayout createPage = thor ? thorPages[THOR_CREATE] : controls;
        LinearLayout lanesPage = thor ? thorPages[THOR_LANES] : controls;
        buildPathBuilder(createPage);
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
                if (!grouping && fieldMode() && (!thorBuild() || activeThorPage != THOR_CREATE)) {
                    armTakeover(laneIndex);
                }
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
        touchReadout = label("Tap a path to edit  ·  hold to take over", 12, MUTED);
        applyHelperVisibility();
        if (!thor) touchReadout.setTypeface(Typeface.MONOSPACE);
        Button settings = button("Settings");
        settings.setOnClickListener(view -> tuneSettings());
        Button midiButton = button("MIDI");
        midiButton.setContentDescription("MIDI monitor");
        midiButton.setOnClickListener(view -> toggleMidiMonitor());
        clearAllButton = button(thor ? "Clear Bank" : "Clear All");
        clearAllButton.setTextColor(RECORD);
        clearAllButton.setContentDescription(thor ? "Clear recorded loops in this bank" : "Clear all recorded loops");
        clearAllButton.setOnClickListener(view -> {
            if (engine.hasRecordedPaths()) rememberUndo();
            engine.clearRecordedLoops(SystemClock.uptimeMillis());
            selection = -1;
            setGrouping(false);
            closePathBuilder();
            takeoverLane = -1;
            updateAfterLoopEdit(SystemClock.uptimeMillis());
        });
        if (thor) {
            LinearLayout setup = thorPages[THOR_SETUP];
            setupPrimary = controlPanel(LinearLayout.HORIZONTAL);
            action(setupPrimary, "Files", () -> toggleSetupDesk(SetupDesk.FILES));
            appendButton(setupPrimary, settings);
            setupOutput = action(setupPrimary, "Output", () -> {
                if (editingOutput) closeUpperPanel(); else showAudioOutput();
                setText(setupOutput, editingOutput ? "Back" : "Output");
            });
            action(setupPrimary, "Record", () -> toggleSetupDesk(SetupDesk.RECORD));
            addPanelBelow(setup, setupPrimary, -1);

            setupMidi = controlPanel(LinearLayout.HORIZONTAL);
            action(setupMidi, "MIDI I/O", this::toggleMidiIo);
            action(setupMidi, "MIDI Learn", () -> new RoutModEditor(this, this).show());
            enableUsbMidiButton = action(setupMidi, "USB MIDI", this::enableUsbMidi);
            enableUsbMidiButton.setContentDescription("Enable USB MIDI");
            midiButton.setText("MIDI Monitor");
            appendButton(setupMidi, midiButton);
            addPanelBelow(setup, setupMidi, -1);

            setupFileActions = controlPanel(LinearLayout.HORIZONTAL);
            action(setupFileActions, "Load project", this::chooseProject);
            action(setupFileActions, "Save project", this::backupProject);
            action(setupFileActions, "App folder", this::chooseBackupFolder);
            addPanelBelow(setup, setupFileActions, -1);
            setupShareActions = controlPanel(LinearLayout.HORIZONTAL);
            action(setupShareActions, "Scene packs", this::showPackOptions);
            action(setupShareActions, "Wi-Fi share", this::showWebOptions);
            action(setupShareActions, "USB Finder", this::showUsbShare);
            addPanelBelow(setup, setupShareActions, -1);
            setupRecordActions = controlPanel(LinearLayout.HORIZONTAL);
            captureTakeButton = action(setupRecordActions, "Capture", this::chooseCapture);
            resampleButton = action(setupRecordActions, "Resample", () -> {
                if (resampling) stopRecording(); else startWaveRecording(true);
            });
            addPanelBelow(setup, setupRecordActions, -1);

            setupMidiDetail = new android.widget.ScrollView(this);
            LinearLayout details = new LinearLayout(this);
            details.setOrientation(LinearLayout.VERTICAL);
            buildMidiIo(details);
            buildMidiMonitor(details);
            setupMidiDetail.addView(details);
            setup.addView(setupMidiDetail, new LinearLayout.LayoutParams(-1, 0, 1));
            showSetupDesk(SetupDesk.HOME);
            refreshVideoButtons();

            LinearLayout status = new LinearLayout(this);
            status.setGravity(Gravity.CENTER_VERTICAL);
            status.addView(connection, new LinearLayout.LayoutParams(0, -1, 1));
            djFocusReadout = label("", 12, INK);
            djFocusReadout.setSingleLine();
            djFocusReadout.setGravity(Gravity.CENTER);
            djFocusReadout.setPadding(dp(5), 0, dp(5), 0);
            djFocusReadout.setVisibility(View.GONE);
            status.addView(djFocusReadout, new LinearLayout.LayoutParams(-2, -1));
            touchReadout.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            touchReadout.setSingleLine();
            touchReadout.setEllipsize(android.text.TextUtils.TruncateAt.END);
            status.addView(touchReadout, new LinearLayout.LayoutParams(0, -1, 2));
            LinearLayout.LayoutParams statusLayout = new LinearLayout.LayoutParams(-1, dp(25));
            statusLayout.topMargin = dp(3);
            controls.addView(status, statusLayout);
            addPanelRule(controls);
            LinearLayout.LayoutParams captureSize = new LinearLayout.LayoutParams(0, -2, 2.4f);
            captureRow.addView(captureActions, captureSize);
            ((LinearLayout.LayoutParams) captureButton.getLayoutParams()).weight = 1.6f;
            undoButton = button("Undo");
            undoButton.setEnabled(false);
            undoButton.setOnClickListener(view -> stepHistory(false));
            appendButton(captureRow, undoButton);
            redoButton = action(captureRow, "Redo", () -> stepHistory(true));
            redoButton.setEnabled(false);
            Button clipboardButton = action(captureRow, "Clipboard", this::showClipboard);
            clipboardButton.setOnLongClickListener(view -> {
                if (!engine.noteMode()) return false;
                copyAssignedSound(soundSlot());
                return true;
            });
            appendButton(captureRow, clearAllButton);
            ((LinearLayout.LayoutParams) undoButton.getLayoutParams()).weight = .675f;
            ((LinearLayout.LayoutParams) redoButton.getLayoutParams()).weight = .675f;
            ((LinearLayout.LayoutParams) clipboardButton.getLayoutParams()).weight = 1.15f;
            ((LinearLayout.LayoutParams) clearAllButton.getLayoutParams()).weight = 1.15f;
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
            action(utilities, "Scenes", this::showScenes);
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

    // Content top to first button: page inset, row margin, panel padding,
    // and button margin. Round each dp term just as Android lays out Setup.
    private int firstButtonInset() { return dp(4) + dp(4) + dp(3) + dp(2); }

    private void buildThorPages(LinearLayout controls) {
        LinearLayout tabs = new LinearLayout(this);
        String[] labels = {"Lanes", "Groups", "Create", "Scenes", "Setup", "Perc", "Synth", "MIDI CC"};
        for (int i = 0; i < labels.length; i++) {
            int page = i;
            Button tab = button(labels[i]);
            tab.setOnClickListener(view -> activateThorPage(page));
            appendButton(tabs, tab);
            thorPageButtons[i] = tab;
        }
        thorPageButtons[THOR_PERC].setVisibility(View.GONE);
        thorPageButtons[THOR_SYNTH].setVisibility(View.GONE);
        bankButton = button("Bank A");
        bankButton.setOnClickListener(view -> { if (!bankPickerVisible) setBankPickerVisible(true); });
        appendButton(tabs, bankButton);
        controls.addView(tabs, 0, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout content = new FrameLayout(this);
        for (int i = 0; i < thorPages.length; i++) {
            LinearLayout page = new LinearLayout(this);
            page.setOrientation(LinearLayout.VERTICAL);
            int top = dp(4);
            if (i == THOR_GROUPS) top = firstButtonInset(); // edge-to-edge lane cells
            if (i == THOR_LANES) top = firstButtonInset() - dp(2); // tab button margin
            page.setPadding(0, top, 0, 0);
            thorPages[i] = page;
            content.addView(page, new FrameLayout.LayoutParams(-1, -1));
        }
        buildScenePage(thorPages[THOR_SCENES]);
        buildPercussionPage(thorPages[THOR_PERC]);
        buildSynthPage(thorPages[THOR_SYNTH]);
        buildCcPage(thorPages[THOR_MIDI_CC]);
        buildBankPicker(content);
        LinearLayout.LayoutParams contentLayout = new LinearLayout.LayoutParams(-1, 0, 1);
        controls.addView(content, contentLayout);
    }

    private void buildCcPage(LinearLayout page) {
        ccChannels = label("", 13, INK);
        ccChannels.setGravity(Gravity.CENTER_VERTICAL);
        ccChannels.setPadding(dp(6), 0, 0, 0);
        LinearLayout controls = controlPanel(LinearLayout.HORIZONTAL);
        ccFormat = action(controls, "14-bit CC", () -> applyCcSettings(
                new GestureMidiMap(!midiMap.paired, midiMap.standardCopy()), analysisEnabled));
        ccSpatial = action(controls, "Spatial CC", () -> applyCcSettings(midiMap, !analysisEnabled));
        action(controls, "CC assignments", () -> {
            boolean paired = midiMap.paired;
            int[] assigned = midiMap.standardCopy();
            new CcEditor(paired, assigned, () -> applyCcSettings(new GestureMidiMap(paired, assigned),
                    analysisEnabled)).show();
        });
        action(controls, "MIDI monitor", () -> {
            if (monitorOpen) activateThorPage(THOR_SETUP);
            else toggleMidiMonitor();
        });
        addPanelBelow(page, controls, -1);
        page.addView(ccChannels, new LinearLayout.LayoutParams(-1, dp(42)));
        LinearLayout routing = controlPanel(LinearLayout.HORIZONTAL);
        ccOutput = action(routing, "CC OUTPUT", this::chooseCcOutput);
        PanelStyle.choice(ccFormat);
        PanelStyle.choice(ccOutput);
        action(routing, "MOD MAP", () -> showModMap(null));
        action(routing, "Channels", this::showBankChannels);
        addPanelBelow(page, routing, -1);
        refreshCcPage();
    }

    private void showModMap(RoutModPatchView previous) {
        LinearLayout panel = makeUpperPanel("MOD MAP", this::closeUpperPanel);
        modPatch = new RoutModPatchView(this, this, activeBank);
        panel.addView(modPatch, new LinearLayout.LayoutParams(-1, 0, 1));
        if (previous != null) modPatch.restoreView(previous);
        modPatch.showActivity(modulationMixer);
    }

    @Override public void goToModTarget(int target) {
        int bank = RoutModulation.targetBank(target);
        boolean synth = RoutModulation.targetSynth(target);
        if (synth ? !banks[bank].synthMode() : !banks[bank].percussionMode()) return;
        int strip = RoutModulation.targetStrip(target);
        RoutModulation.Parameter parameter = RoutModulation.targetParameter(target);
        closeUpperPanel();
        switchBank(bank);
        activateThorPage(synth ? THOR_SYNTH : THOR_PERC);
        if (parameter == RoutModulation.Parameter.CUTOFF) {
            selectNotePage(PercPage.SOUND);
            selection = bankSelections[bank] = strip;
            refreshSynthPage();
            showSynthEditor();
            drumEditor.focusCutoff();
        } else {
            selectNotePage(parameter == RoutModulation.Parameter.LEVEL || parameter == RoutModulation.Parameter.PAN
                    ? PercPage.MIX : PercPage.SENDS);
            mixerNavigation.restore(new RoutMixerNavigation.Position(strip, parameter.name()), strip);
        }
        flushMidi(SystemClock.uptimeMillis());
    }

    private void buildModReminder(FrameLayout surfaces) {
        modReminder = controlPanel(LinearLayout.VERTICAL);
        modReminder.setGravity(Gravity.END);
        modReminderButton = button("MAPPED");
        modReminderButton.setOnClickListener(view -> {
            if (modReminderList.getVisibility() == View.VISIBLE) modReminderList.setVisibility(View.GONE);
            else modReminderList.setVisibility(View.VISIBLE);
        });
        modReminder.addView(modReminderButton, new LinearLayout.LayoutParams(dp(108), dp(38)));
        modReminderList = new ScrollView(this);
        modReminderList.setBackgroundColor(PanelStyle.BACK);
        modReminderList.setVisibility(View.GONE);
        modReminder.addView(modReminderList, new LinearLayout.LayoutParams(dp(316), dp(136)));
        FrameLayout.LayoutParams position = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT);
        position.topMargin = dp(12);
        position.rightMargin = dp(14);
        surfaces.addView(modReminder, position);
        refreshModReminder();
    }

    private void refreshModReminder() {
        if (modReminder == null) return;
        List<RoutModulation.Mapping> routes = engine.modulation.mappings;
        if (engine.noteMode() || !fieldMode() || upperPanel != null || routes.isEmpty()) {
            modReminder.setVisibility(View.GONE);
            modReminderList.setVisibility(View.GONE);
            return;
        }
        modReminder.setVisibility(View.VISIBLE);
        if (reminderRoutes == routes && reminderBank == activeBank) return;
        if (reminderBank != activeBank) modReminderList.setVisibility(View.GONE);
        reminderBank = activeBank;
        reminderRoutes = routes;
        int bank = activeBank;
        modReminderList.removeAllViews();
        LinearLayout rows = controlPanel(LinearLayout.VERTICAL);
        for (RoutModulation.Mapping mapping : routes) {
            TextView row = new TextView(this);
            PanelStyle.menuRow(row, true);
            row.setText(mapping.sourceLabel() + "  →  " + RoutModulation.targetLabel(mapping.target));
            row.setOnClickListener(v -> {
                showModMap(null);
                modPatch.reveal(bank, mapping);
            });
            rows.addView(row, new LinearLayout.LayoutParams(-1, dp(44)));
        }
        modReminderList.addView(rows);
        modReminderList.getLayoutParams().height = dp(44 * Math.min(3, routes.size()));
        setText(modReminderButton, "MAPPED " + routes.size());
    }

    private void chooseCcOutput() {
        int bank = activeBank;
        RoutModulation.Output[] outputs = RoutModulation.Output.values();
        String[] labels = new String[outputs.length];
        for (int i = 0; i < outputs.length; i++) labels[i] = outputs[i].label;
        menu().setTitle("BANK " + RoutPercussion.bankName(activeBank) + "  /  CC OUTPUT")
                .setSingleChoiceItems(labels, engine.modulation.output.ordinal(),
                        (dialog, which) -> setCcOutput(bank, outputs[which]))
                .setNegativeButton("Cancel", null).show();
    }

    @Override public void setCcOutput(int index, RoutModulation.Output output) {
        GestureEngine bank = banks[index];
        if (bank.noteMode() || bank.modulation.output == output) return;
        rememberUndo();
        setModulation(bank, new RoutModulation.Config(output, bank.modulation.mappings));
        refreshCcPage();
        showMidiConnection();
        flushMidi(SystemClock.uptimeMillis());
    }

    private void setModulation(GestureEngine bank, RoutModulation.Config configuration) {
        if (bank.modulation.output.usb() && !configuration.output.usb() && !bank.noteMode()) {
            sendMidi(bank.silenceMidi(midiBytes));
        } else if (!bank.modulation.output.usb() && configuration.output.usb()) {
            bank.resetMidi();
        }
        bank.modulation = configuration;
    }

    @Override public GestureEngine[] banks() { return banks; }
    @Override public int midiPorts() { return midiInput == null ? 0 : midiInput.connectedPorts(); }
    @Override public void learn(RoutModEditor.Learn callback) { midiLearn = callback; }

    @Override public List<RoutModulation.Mapping> mappings(int bank) {
        return bank < 0 ? learnedMappings : banks[bank].modulation.mappings;
    }

    @Override public void save(int bank, List<RoutModulation.Mapping> mappings) {
        if (mappings.equals(mappings(bank))) return;
        if (bank < 0) persistLearnedMappings(mappings);
        else {
            rememberUndo();
            GestureEngine source = banks[bank];
            setModulation(source, new RoutModulation.Config(source.modulation.output, mappings));
            refreshModReminder();
        }
        flushMidi(SystemClock.uptimeMillis());
    }

    @Override public void cc(String port, int source, int value) {
        midiLastRx = SystemClock.uptimeMillis();
        midiReceived++;
        if (port.equals(djPort) && dj44 != null) {
            dj44.cc(source, value, midiLastRx);
            return;
        }
        int[] values = midiModulation.get(port);
        if (values == null) {
            values = new int[2048];
            Arrays.fill(values, -1);
            midiModulation.put(port, values);
        }
        values[source] = value;
        RoutModEditor.Learn armed = midiLearn;
        if (armed != null) {
            midiLearn = null;
            armed.gotCc(port, source);
        }
        if (armed == null) {
            for (RoutModulation.Mapping mapping : learnedMappings) {
                if (RoutModulation.mixTarget(mapping.target) && mapping.source == source && port.equals(mapping.port)) {
                    int percent = Math.round(mapping.low + (mapping.high - mapping.low) * value / 127f);
                    changeMixTarget(mapping.target, percent);
                }
            }
        }
        if (!learnedMappings.isEmpty()) nextFrame();
    }

    @Override public void feedbackOpened() {
        if (dj44 != null) dj44.invalidateFeedback();
    }

    @Override public void disconnected(String port) {
        if (port.equals(djPort) && dj44 != null) {
            cancelDjFollow();
            dj44.disconnect(SystemClock.uptimeMillis());
            if (started) nextFrame();
        }
        if (midiModulation.remove(port) != null && started) nextFrame();
    }

    private void readLearnedMappings() {
        String saved = getPreferences(MODE_PRIVATE).getString("midiLearn", "");
        if (saved.isEmpty()) return;
        try {
            byte[] data = android.util.Base64.decode(saved, android.util.Base64.DEFAULT);
            java.io.DataInputStream in = new java.io.DataInputStream(new java.io.ByteArrayInputStream(data));
            learnedMappings = RoutModulation.readMappings(in, true);
        } catch (IllegalArgumentException | IOException error) {
            Log.w(TAG, "Reading MIDI Learn assignments", error);
        }
    }

    private void persistLearnedMappings(List<RoutModulation.Mapping> mappings) {
        try {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            RoutModulation.writeMappings(new java.io.DataOutputStream(bytes), mappings, true);
            String encoded = android.util.Base64.encodeToString(bytes.toByteArray(), android.util.Base64.NO_WRAP);
            getPreferences(MODE_PRIVATE).edit().putString("midiLearn", encoded).apply();
            learnedMappings = java.util.Collections.unmodifiableList(new ArrayList<>(mappings));
        } catch (IOException error) {
            Log.w(TAG, "Saving MIDI Learn assignments", error);
            toast("Could not save MIDI Learn assignments");
        }
    }

    private void showBankChannels() {
        LinearLayout table = controlPanel(LinearLayout.VERTICAL);
        LinearLayout header = controlPanel(LinearLayout.HORIZONTAL);
        for (String name : new String[]{"BANK", "NOTES", "PATH CC", "SPATIAL CC"}) {
            TextView title = label(name, 12, MUTED);
            title.setGravity(Gravity.CENTER);
            header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        }
        table.addView(header);
        for (int bank = 0; bank < banks.length; bank++) {
            LinearLayout row = controlPanel(LinearLayout.HORIZONTAL);
            TextView name = label(RoutPercussion.bankName(bank), 15, INK);
            name.setGravity(Gravity.CENTER);
            row.addView(name, new LinearLayout.LayoutParams(0, -1, 1));
            for (RoutBankChannels.Role role : RoutBankChannels.Role.values()) addBankChannelButton(row, bank, role, "");
            table.addView(row);
        }
        menu().setTitle("BANK MIDI CHANNELS").setView(scrollSettings(table)).setNegativeButton("Done", null).show();
    }

    private void addBankChannelButton(LinearLayout row, int bank, RoutBankChannels.Role role, String prefix) {
        Button choice = button(prefix + bankChannels.get(bank, role));
        PanelStyle.choice(choice);
        String title = "BANK " + RoutPercussion.bankName(bank) + "  /  " + role.label + " CHANNEL";
        choice.setContentDescription(title + " " + bankChannels.get(bank, role));
        choice.setOnClickListener(view -> {
            String[] labels = new String[16];
            for (int i = 0; i < labels.length; i++) labels[i] = "CH " + (i + 1);
            menu().setTitle(title).setSingleChoiceItems(labels, bankChannels.get(bank, role) - 1, (dialog, item) -> {
                dialog.dismiss();
                int channel = item + 1;
                setBankChannels(bankChannels.with(bank, role, channel));
                choice.setText(prefix + channel);
                choice.setContentDescription(title + " " + channel);
                flushMidi(SystemClock.uptimeMillis());
            }).setNegativeButton("Cancel", null).show();
        });
        appendButton(row, choice);
    }

    private void setBankChannels(RoutBankChannels next) {
        if (bankChannels == next) return;
        for (int bank = 0; bank < banks.length; bank++) {
            int noteChannel = next.get(bank, RoutBankChannels.Role.NOTES);
            if (noteChannel != bankChannels.get(bank, RoutBankChannels.Role.NOTES)) {
                handler.removeCallbacksAndMessages(noteBanks[bank]);
                noteBanks[bank].setChannel(noteChannel, noteWire);
            }
            GestureEngine target = banks[bank];
            int cleared = target.changeMidiChannels(next.get(bank, RoutBankChannels.Role.PATH),
                    next.get(bank, RoutBankChannels.Role.SPATIAL), midiBytes);
            if (!target.noteMode() && target.modulation.output.usb()) sendMidi(cleared);
        }
        bankChannels = next;
        getPreferences(MODE_PRIVATE).edit().putString("bankMidiChannels", next.preference()).apply();
        refreshCcPage();
        if (bankPicker != null) refreshBankPicker();
        showMidiConnection();
    }

    private void refreshCcPage() {
        if (ccChannels == null) return;
        setText(ccChannels, "PATH CH " + bankChannels.get(activeBank, RoutBankChannels.Role.PATH)
                + "   /   SPATIAL CH " + bankChannels.get(activeBank, RoutBankChannels.Role.SPATIAL));
        setText(ccOutput, "CC OUTPUT  /  " + engine.modulation.output.label);
        setText(ccFormat, midiMap.formatLabel());
        setText(ccSpatial, analysisEnabled ? "Spatial on" : "Spatial off");
        PanelStyle.toggle(ccSpatial, analysisEnabled, PanelStyle.ACCENT);
        refreshModReminder();
    }

    private void applyCcSettings(GestureMidiMap map, boolean spatial) {
        updateMidiRouting(map, spatial);
        getPreferences(MODE_PRIVATE).edit().putBoolean("spatialMidi", spatial)
                .putBoolean("midiPaired", map.paired).putString("midiCc7", map.preference()).apply();
        showMidiConnection();
        flushMidi(SystemClock.uptimeMillis());
    }

    private int instrumentPage() {
        return engine.percussionMode() ? THOR_PERC : engine.synthMode() ? THOR_SYNTH : THOR_MIDI_CC;
    }

    private void refreshInstrumentTab(boolean keepUpperPage) {
        int page = instrumentPage();
        setText(thorPageButtons[THOR_PERC], engine.sampleMode() ? "Sample" : "Perc");
        for (int i = THOR_PERC; i <= THOR_MIDI_CC; i++) {
            thorPageButtons[i].setVisibility(i == page ? View.VISIBLE : View.GONE);
        }
        if (activeThorPage >= THOR_PERC && activeThorPage != page) showThorPage(page, keepUpperPage);
    }

    private void buildBankPicker(FrameLayout content) {
        LinearLayout picker = controlPanel(LinearLayout.VERTICAL);
        picker.setPadding(0, firstButtonInset() - dp(3) - dp(2), 0, picker.getPaddingBottom());
        for (int first = 0; first < banks.length; first += 4) {
            LinearLayout row = controlPanel(LinearLayout.HORIZONTAL);
            for (int i = first; i < first + 4; i++) {
                int bank = i;
                Button choice = button(RoutPercussion.bankName(i));
                choice.setOnClickListener(view -> switchBank(bank));
                bankOptions[i] = choice;
                appendButton(row, choice);
            }
            picker.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        LinearLayout modes = controlPanel(LinearLayout.HORIZONTAL);
        midiBankMode = button("MIDI CC");
        midiBankMode.setContentDescription("Use MIDI CC for the selected bank");
        midiBankMode.setOnClickListener(view -> setBankInstrument(BankInstrument.MIDI_CC));
        appendButton(modes, midiBankMode);
        percBankMode = button("PERC");
        percBankMode.setContentDescription("Use onboard percussion for the selected bank");
        percBankMode.setOnClickListener(view -> setBankInstrument(BankInstrument.PERC));
        appendButton(modes, percBankMode);
        synthBankMode = button("SYNTH");
        synthBankMode.setContentDescription("Use the pitch field for the selected bank");
        synthBankMode.setOnClickListener(view -> setBankInstrument(BankInstrument.SYNTH));
        appendButton(modes, synthBankMode);
        sampleBankMode = action(modes, "SAMPLE", () -> setBankInstrument(BankInstrument.SAMPLE));
        action(modes, "MIX ALL", this::showBankMixer);
        addPanelBelow(picker, modes, -1);
        picker.setVisibility(View.GONE);
        bankPicker = picker;
        content.addView(picker, new FrameLayout.LayoutParams(-1, -1));
    }

    private void setBankPickerVisible(boolean visible) {
        if (bankPickerVisible != visible && controller != null) controller.clearFocus();
        if (visible && (currentBankView() == null || soundPanelOpen())) closeUpperPanel();
        bankPickerVisible = visible;
        refreshThorNavigation();
        refreshBankPicker();
        refreshMidiIo();
        nextFrame();
    }

    private void refreshThorNavigation() {
        bankPicker.setVisibility(bankPickerVisible ? View.VISIBLE : View.GONE);
        PanelStyle.tab(bankButton, bankPickerVisible, PanelStyle.ACCENT);
        for (int i = 0; i < thorPages.length; i++) {
            boolean visible = !bankPickerVisible && i == activeThorPage;
            thorPages[i].setVisibility(visible ? View.VISIBLE : View.GONE);
            PanelStyle.tab(thorPageButtons[i], visible, PanelStyle.ACCENT);
        }
    }

    private void refreshBankPicker() {
        for (int i = 0; i < banks.length; i++) {
            GestureEngine bank = banks[i];
            String mode = bank.noteMode() ? instrumentName(bank) : "CH " + bankChannels.get(i, RoutBankChannels.Role.PATH)
                    + "/" + bankChannels.get(i, RoutBankChannels.Role.SPATIAL);
            setText(bankOptions[i], RoutPercussion.bankName(i) + "  " + mode);
            bankOptions[i].setContentDescription("Bank " + RoutPercussion.bankName(i) + ", " + mode);
            PanelStyle.tab(bankOptions[i], i == activeBank, PanelStyle.ACCENT);
        }
        PanelStyle.tab(midiBankMode, !engine.noteMode(), PanelStyle.ACCENT);
        PanelStyle.tab(percBankMode, engine.percussionMode() && !engine.sampleMode(), PanelStyle.ACCENT);
        PanelStyle.tab(sampleBankMode, engine.sampleMode(), PanelStyle.ACCENT);
        PanelStyle.tab(synthBankMode, engine.synthMode(), PanelStyle.ACCENT);
    }

    private void setBankInstrument(BankInstrument instrument) {
        long now = SystemClock.uptimeMillis();
        boolean sample = instrument == BankInstrument.SAMPLE;
        boolean percussion = instrument == BankInstrument.PERC || sample;
        boolean synth = instrument == BankInstrument.SYNTH;
        if (percussion != engine.percussionMode() || synth != engine.synthMode() || sample != engine.sampleMode()) {
            finishKeyCapture(now, false);
            cancelBankTouch(now);
            closePathBuilder();
            if (!engine.noteMode()) sendMidi(engine.silenceMidi(midiBytes));
            releaseBankNotes(activeBank);
            rememberUndo();
            if (engine.percussion != null || percussion) {
                engine.setPercussion(percussion, now);
                if (percussion) engine.percussion.sampler.enabled = sample;
                engine.percussion.kitGeneration.cancel();
            }
            if (engine.synth != null || synth) engine.setSynth(synth, now);
            syncPercussionAudio();
            bankSelections[activeBank] = selection;
            showBank(activeBank);
            updateAfterLoopEdit(now);
        }
        activateThorPage(instrumentPage());
    }

    private static String instrumentName(GestureEngine bank) {
        if (bank.sampleMode()) return "SAMPLE";
        if (bank.percussionMode()) return "PERC";
        return bank.synthMode() ? "SYNTH" : "MIDI CC";
    }

    private static boolean internalSound(GestureEngine bank) {
        return bank.sampleMode() || bank.percussionMode() && bank.percussion.output.internal()
                || bank.synthMode() && bank.synth.output.internal();
    }

    private void buildSynthPage(LinearLayout page) {
        LinearLayout tabs = controlPanel(LinearLayout.HORIZONTAL);
        for (PercPage category : PercPage.values()) {
            synthTabs[category.ordinal()] = action(tabs, category.tabLabel(), () -> selectNotePage(category));
        }
        synthTempo = action(tabs, "BPM", this::showNoteTempo);
        addPanelBelow(page, tabs, -1);

        LinearLayout pitch = synthPitchControls = controlPanel(LinearLayout.HORIZONTAL);
        synthRoot = action(pitch, "Root", () -> chooseSynthSetting("Root", RoutSynth.ROOTS, engine.synth.root,
                value -> engine.synth.root = value));
        synthOctave = action(pitch, "Octave", () -> chooseSynthOctave());
        synthRange = action(pitch, "Range", () -> chooseSynthSetting("Octave range",
                new String[] {"2 OCTAVES", "3 OCTAVES", "4 OCTAVES"},
                engine.synth.octaves - RoutSynth.MIN_OCTAVES, value -> {
                    engine.synth.octaves = value + RoutSynth.MIN_OCTAVES;
                    engine.synth.octave = Math.min(engine.synth.octave, engine.synth.maxOctave());
                }));
        synthScale = action(pitch, "Scale", () -> chooseSynthSetting("Scale", RoutSynth.SCALES, engine.synth.scale,
                value -> engine.synth.scale = value));
        ((LinearLayout.LayoutParams) synthScale.getLayoutParams()).weight = 1.8f;
        for (Button value : new Button[]{synthRoot, synthOctave, synthRange, synthScale}) PanelStyle.choice(value);
        synthInput = action(pitch, "Draw", this::toggleSynthKeyboard);
        addPanelBelow(page, pitch, -1);

        synthCellControls = controlPanel(LinearLayout.HORIZONTAL);
        synthCellControls.setGravity(Gravity.CENTER_VERTICAL);
        synthSizeLabel = label("", 13, INK);
        synthCellControls.addView(synthSizeLabel, new LinearLayout.LayoutParams(dp(104), -2));
        synthSize = slider(200, progress -> changeSynthCellSize(progress - 100), this::rememberUndo, null);
        synthSize.setContentDescription("Cell size");
        synthCellControls.addView(synthSize, new LinearLayout.LayoutParams(0, dp(42), 2));
        action(synthCellControls, "Reset", () -> {
            rememberUndo();
            engine.synth.resetCell(selectedSynthCell);
            refreshSynthCellControls();
            invalidateSurface();
            nextFrame();
        });
        synthCellControls.setVisibility(View.GONE);
        addPanelBelow(page, synthCellControls, -1);

        LinearLayout actions = synthSoundControls = controlPanel(LinearLayout.HORIZONTAL);
        synthEdit = action(actions, "Edit P1", this::showSynthEditor);
        synthCellEdit = action(actions, "Move cells", this::toggleSynthCellEdit);
        synthBrowse = action(actions, "Browse sounds", () -> openSoundPresets(true, null));
        synthClips = action(actions, "Clips", this::showParameterClips);
        addPanelBelow(page, actions, -1);

        synthEffectsControls = controlPanel(LinearLayout.VERTICAL);
        LinearLayout effects = controlPanel(LinearLayout.HORIZONTAL);
        synthDrive = action(effects, "Drive", () -> showSynthEffect(SynthEffect.DRIVE));
        synthEnsemble = action(effects, "Ensemble", () -> showSynthEffect(SynthEffect.ENSEMBLE));
        synthDelay = action(effects, "Delay", () -> showPercussionEffect(RoutPercussionMix.Bus.DELAY));
        synthReverb = action(effects, "Reverb", () -> showPercussionEffect(RoutPercussionMix.Bus.REVERB));
        synthDuck = action(effects, "Duck", () -> showPercussionEffect(RoutPercussionMix.Bus.DUCK));
        synthHighPass = action(effects, "High Pass", this::showHighPass);
        synthEffectsControls.addView(effects);
        synthOutput = addOutputButton(synthEffectsControls, this::showSynthOutput);
        addPanelBelow(page, synthEffectsControls, -1);
    }

    private PercPage currentNotePage() { return engine.synthMode() ? synthPage : percPage; }

    private void selectNotePage(PercPage next) {
        PercPage current = currentNotePage();
        if (next != current) previousNotePage = current;
        showNotePage(next);
    }

    private void showNotePage(PercPage page) {
        surface.cancelTouches(SystemClock.uptimeMillis());
        closeUpperPanel();
        boolean melodic = engine.synthMode();
        if (melodic) {
            synthPage = page;
            movingSynthCells = false;
            refreshSynthPage();
        } else {
            percPage = page;
            movingPercussionNodes = false;
            refreshPercussionPanel();
        }
        if (page == PercPage.INSERTS || page == PercPage.EQ || page == PercPage.MIX || page == PercPage.SENDS)
            showStripMixer(activeBank, page, false);
    }

    private void showStripMixer(int bank, PercPage page, boolean follow) {
        LinearLayout strips = openMixer(bank, page, follow);
        if (!banks[bank].noteMode()) {
            TextView message = label("MIDI CC bank  ·  No audio strips", 16, MUTED);
            message.setGravity(Gravity.CENTER);
            strips.addView(message, new LinearLayout.LayoutParams(-1, -1));
            return;
        }
        mixerNavigation = new RoutMixerNavigation(GestureEngine.LANES + (page == PercPage.MIX ? 1 : 0));
        boolean sends = page == PercPage.SENDS;
        if (page == PercPage.INSERTS) showMixerInserts(bank, strips);
        else if (page == PercPage.EQ) showMixerEq(bank, strips);
        else if (banks[bank].synthMode()) showSynthMixer(bank, strips, sends);
        else showPercussionMixer(bank, strips, sends);
        restoreMixerFocus();
    }

    private void toggleSynthKeyboard() {
        long now = SystemClock.uptimeMillis();
        closeUpperPanel();
        finishKeyCapture(now, false);
        surface.cancelTouches(now);
        rememberUndo();
        engine.synth.keyboard = !engine.synth.keyboard;
        engine.synth.nextKeyPath = -1;
        takeoverLane = -1;
        if (engine.synth.keyboard) {
            setCaptureTarget(false);
            setSurfaceMode(0);
        }
        refreshCapture();
        refreshSynthPage();
        updateAfterLoopEdit(now);
    }

    private void toggleSynthCellEdit() {
        if (!engine.synthMode()) return;
        closeUpperPanel();
        surface.cancelTouches(SystemClock.uptimeMillis());
        movingSynthCells = !movingSynthCells;
        if (movingSynthCells) setSurfaceMode(0);
        if (showHelpers) touchReadout.setText(movingSynthCells
                ? "Drag a cell to move it" : "Tap a path to edit  ·  hold to take over");
        refreshSynthPage();
        invalidateSurface();
    }

    private boolean editingSynthCells() {
        return engine.synthMode() && activeThorPage == THOR_SYNTH && movingSynthCells && fieldMode();
    }

    private void refreshSynthCellControls() {
        RoutSynth synth = engine.synth;
        synth.geometry.update(synth);
        if (!synth.geometry.contains(selectedSynthCell)) selectedSynthCell = synth.geometry.cells[0];
        int weight = synth.cellSize[selectedSynthCell];
        setText(synthSizeLabel, String.format(Locale.US, "%s  SIZE %+d",
                synth.cellLabel(selectedSynthCell), weight));
        synthSize.setProgress(weight + 100);
    }

    private void changeSynthCellSize(int weight) {
        if (!editingSynthCells()) return;
        engine.synth.resizeCell(selectedSynthCell, weight);
        refreshSynthCellControls();
        invalidateSurface();
        nextFrame();
    }

    private void showSynthMixer(int bank, LinearLayout strips, boolean sends) {
        RoutSynth synth = banks[bank].synth;
        for (int path = 0; path < GestureEngine.LANES; path++) {
            int lane = path;
            String address = stripAddress(bank, path);
            int[] values = synth.mix[path];
            LinearLayout strip = mixerStrip(strips, path, address, synth.soundName(path), false);
            if (sends) {
                for (RoutSynth.Mix bus : new RoutSynth.Mix[] {RoutSynth.Mix.DELAY, RoutSynth.Mix.REVERB}) {
                    RoutMixerControl knob = mixerControl(bus.name(), address + " " + bus.name(),
                            false, false, 100, values[bus.ordinal()], 0, value -> value + "%", value -> {
                                recordClipMix(bank, true, lane, bus == RoutSynth.Mix.DELAY
                                        ? RoutParameterClips.DELAY : RoutParameterClips.REVERB, values[bus.ordinal()], value);
                                synth.setMix(lane, bus, value);
                                updateSynthOutput(bank);
                            });
                    mixerNavigation.add(lane, bus.name(), knob);
                    strip.addView(knob, new LinearLayout.LayoutParams(-1, 0, 1));
                }
                RoutMixerControl ensemble = mixerControl("ENSEMBLE", address + " ensemble send",
                        false, false, 100, synth.ensembleSends[path], 0, value -> value + "%", value -> {
                            synth.setEnsembleSend(lane, value);
                            flushMidi(SystemClock.uptimeMillis());
                        });
                mixerNavigation.add(lane, "ENSEMBLE", ensemble);
                strip.addView(ensemble, new LinearLayout.LayoutParams(-1, 0, 1));
                RoutMixerControl key = mixerControl("DUCK KEY", address + " duck key", false, false,
                        100, synth.duckKeys[path], 0, value -> value + "%", value -> {
                            synth.setDuckKey(lane, value);
                            updateSynthOutput(bank);
                        });
                mixerNavigation.add(lane, "DUCK", key);
                strip.addView(key, new LinearLayout.LayoutParams(-1, 0, 1));
            } else {
                addMixerLevelPan(strip, lane, address, values[RoutSynth.Mix.LEVEL.ordinal()],
                        values[RoutSynth.Mix.PAN.ordinal()], value -> {
                            recordClipMix(bank, true, lane, RoutParameterClips.LEVEL, values[0], value);
                            synth.setMix(lane, RoutSynth.Mix.LEVEL, value);
                            updateSynthOutput(bank);
                        }, value -> {
                            recordClipMix(bank, true, lane, RoutParameterClips.PAN, values[1], value);
                            synth.setMix(lane, RoutSynth.Mix.PAN, value);
                            updateSynthOutput(bank);
                        });
                addMixerMuteSolo(strip, address, bank, path, null, synth);
            }
        }
        if (!sends) addBankMixerStrip(strips, bank, synth.bankLevel);
    }

    private RoutInsert[] stripInserts(int bank) {
        return banks[bank].synthMode() ? banks[bank].synth.inserts : banks[bank].percussion.inserts;
    }

    private void publishInserts(long now) {
        for (int b = 0; b < banks.length; b++) {
            GestureEngine bank = banks[b];
            boolean melodic = bank.synthMode();
            RoutInsert[] slots = bank.noteMode() ? stripInserts(b) : null;
            for (int strip = 0; strip < GestureEngine.LANES; strip++) {
                RoutInsert s = slots == null ? RoutInsert.OFF : slots[strip];
                int primary = 0, secondary = 0;
                RoutPercussion.Route route = null;
                if (s.type != RoutInsert.Type.OFF) {
                    primary = insertValue(b, strip, s, RoutInsert.PRIMARY, now);
                    secondary = insertValue(b, strip, s, RoutInsert.SECONDARY, now);
                    route = melodic ? modulationMixer.synthRoute(b, strip, bank.synth.routes[strip])
                            : bank.percussion.mix[strip].currentRoute();
                }
                percussionAudio.insertControls.set(b, strip, melodic, s, route, primary, secondary);
            }
        }
        refreshInsertEditor(now);
    }

    private void refreshInsertEditor(long now) {
        if (insertStrip < 0 || fxEditor == null) return;
        if (!banks[mixerBank].noteMode()) {
            showStripMixer(mixerBank, PercPage.INSERTS, false);
            return;
        }
        RoutInsert[] slots = stripInserts(mixerBank);
        RoutInsert current = slots[insertStrip];
        // A paste or scene recall can replace the strip while its controls are on screen.
        if (slots != editorInserts || current.type != displayedInsert.type) {
            showInsertEditor(mixerBank, insertStrip);
            return;
        }
        int primary = insertValue(mixerBank, insertStrip, current, RoutInsert.PRIMARY, now);
        int secondary = insertValue(mixerBank, insertStrip, current, RoutInsert.SECONDARY, now);
        if (current == displayedInsert && primary == displayedPrimary && secondary == displayedSecondary) return;
        displayedInsert = current;
        displayedPrimary = primary;
        displayedSecondary = secondary;
        fxEditor.refresh();
    }

    private int insertValue(int bank, int strip, RoutInsert s, int field, long now) {
        if (field > RoutInsert.SECONDARY) return s.value(field);
        int id = RoutParameterClips.insert(banks[bank].synthMode(), strip, s.type, field);
        return banks[bank].clips.value(id, now, s.value(field));
    }

    private void showMixerInserts(int bank, LinearLayout strips) {
        for (int i = 0; i < GestureEngine.LANES; i++) {
            int channel = i;
            RoutInsert s = stripInserts(bank)[i];
            String sound = banks[bank].synthMode() ? banks[bank].synth.soundName(i) : banks[bank].percussion.nodeSound(i);
            LinearLayout strip = mixerStrip(strips, i, stripAddress(bank, i), sound, false);
            Button select = button(s.type.label());
            PanelStyle.menuButton(select, thorBuild(), true);
            select.setOnClickListener(v -> {
                if (stripInserts(bank)[channel].type == RoutInsert.Type.OFF) chooseInsert(bank, channel);
                else showInsertEditor(bank, channel);
            });
            strip.addView(select, new LinearLayout.LayoutParams(-1, dp(42)));
            mixerNavigation.add(i, "INSERT", select);
            if (s.bypass) {
                TextView state = label("BYPASS", 11, MUTED);
                state.setGravity(Gravity.CENTER);
                strip.addView(state);
            }
        }
    }

    private void chooseInsert(int bank, int strip) {
        RoutInsert[] slots = stripInserts(bank);
        String[] labels = new String[RoutInsert.TYPES.length];
        for (int i = 0; i < labels.length; i++) labels[i] = RoutInsert.TYPES[i].label();
        menu().setTitle(stripAddress(bank, strip) + "  /  INSERT").setSingleChoiceItems(labels,
                slots[strip].type.ordinal(), (dialog, which) -> {
            dialog.dismiss();
            if (!banks[bank].noteMode() || stripInserts(bank) != slots) return;
            RoutInsert.Type type = RoutInsert.TYPES[which];
            if (slots[strip].type != type) {
                rememberUndo();
                closeUpperPanel();
                slots[strip] = RoutInsert.select(type);
                scheduleWorkingSession();
                publishInserts(SystemClock.uptimeMillis());
            }
            if (type == RoutInsert.Type.OFF) showStripMixer(bank, PercPage.INSERTS, false);
            else showInsertEditor(bank, strip);
        }).setNegativeButton("Cancel", null).show();
    }

    void backFromFxEditor() {
        if (insertStrip >= 0) showStripMixer(mixerBank, PercPage.INSERTS, false);
        else closeUpperPanel();
    }

    private void showInsertEditor(int bank, int strip) {
        RoutInsert[] slots = stripInserts(bank);
        RoutInsert.Type type = slots[strip].type;
        if (type == RoutInsert.Type.OFF) { showStripMixer(bank, PercPage.INSERTS, false); return; }
        LinearLayout panel = makeUpperPanel(stripAddress(bank, strip) + "  /  " + type.label(),
                "Back", this::backFromFxEditor, true);
        mixerBank = bank;
        mixerPage = PercPage.INSERTS;
        insertStrip = strip;
        editorInserts = slots;
        displayedInsert = slots[strip];
        long opened = SystemClock.uptimeMillis();
        displayedPrimary = insertValue(bank, strip, displayedInsert, RoutInsert.PRIMARY, opened);
        displayedSecondary = insertValue(bank, strip, displayedInsert, RoutInsert.SECONDARY, opened);
        LinearLayout actions = controlPanel(LinearLayout.HORIZONTAL);
        action(actions, "Type", () -> chooseInsert(bank, strip));
        Button bypass = action(actions, "Bypass", () -> {
            rememberUndo();
            slots[strip] = slots[strip].bypassed(!slots[strip].bypass);
            scheduleWorkingSession();
            publishInserts(SystemClock.uptimeMillis());
            showInsertEditor(bank, strip);
        });
        PanelStyle.toggle(bypass, slots[strip].bypass, PanelStyle.ACCENT);
        addPanelBelow(panel, actions, -1);
        java.util.ArrayList<RoutFxEditor.Control> controls = new java.util.ArrayList<>();
        for (int i = 0; i < type.fields.length; i++) {
            final int field = i;
            controls.add(new RoutFxEditor.Control(type.fields[i],
                    () -> insertValue(bank, strip, slots[strip], field, SystemClock.uptimeMillis()), value -> {
                long now = SystemClock.uptimeMillis();
                RoutInsert s = slots[strip];
                if (field <= RoutInsert.SECONDARY) {
                    int id = RoutParameterClips.insert(banks[bank].synthMode(), strip, type, field);
                    banks[bank].clips.record(id, now, insertValue(bank, strip, s, field, now), value);
                }
                slots[strip] = s.edit(field, value);
                publishInserts(now);
            }, value -> RoutInsert.format(type, field, value), () -> true, null));
        }
        addFxEditor(panel, type.label(), type.fields[0].label + " and " + type.fields[1].label
                + " can be recorded into this bank’s Control Clip.", controls);
    }

    private void showMixerEq(int bank, LinearLayout strips) {
        RoutSynth synth = banks[bank].synth;
        RoutPercussion kit = banks[bank].percussion;
        boolean melodic = banks[bank].synthMode();
        RoutMixerEq.Settings[] equalizers = melodic ? synth.equalizers : kit.equalizers;
        int max = RoutMixerEq.MAX_GAIN;
        for (int i = 0; i < equalizers.length; i++) {
            int channel = i;
            String address = stripAddress(bank, channel);
            String sound = melodic ? synth.soundName(channel) : kit.nodeSound(channel);
            LinearLayout strip = mixerStrip(strips, channel, address, sound, false);
            java.util.function.Consumer<RoutMixerEq.Settings> change = eq -> {
                if (melodic) {
                    synth.setEq(channel, eq);
                    updateSynthOutput(bank);
                } else {
                    kit.setEq(channel, eq);
                }
            };
            for (RoutMixerEq.Band band : RoutMixerEq.PANEL_ORDER) {
                RoutMixerControl knob = mixerControl(band.label, address + " " + band.label + " EQ",
                        false, true, 2 * max, max + equalizers[channel].gain(band), max,
                        value -> (value > max ? "+" : "") + (value - max) + " dB",
                        value -> change.accept(equalizers[channel].edit(band, value - max)));
                mixerNavigation.add(channel, band.name(), knob);
                strip.addView(knob, new LinearLayout.LayoutParams(-1, 0, 1));
                if (band == RoutMixerEq.Band.MID) {
                    int min = RoutMixerEq.MIN_MID_STEP;
                    RoutMixerControl frequency = mixerControl("MID FREQ", address + " mid frequency",
                            false, false, RoutMixerEq.MID_STEPS - 1, equalizers[channel].midStep - min, RoutMixerEq.Settings.FLAT.midStep - min,
                            value -> RoutMixerEq.midFrequency(value + min) + " Hz",
                            value -> change.accept(equalizers[channel].withMidStep(value + min)));
                    mixerNavigation.add(channel, "MID FREQ", frequency);
                    strip.addView(frequency, new LinearLayout.LayoutParams(-1, 0, 1));
                }
            }
        }
    }

    private static String panLabel(int value) {
        return value == 100 ? "C" : (value < 100 ? "L " : "R ") + Math.abs(100 - value);
    }

    private void chooseSynthOctave() {
        String[] choices = new String[engine.synth.maxOctave() + 1];
        for (int i = 0; i < choices.length; i++) {
            int low = (i + 1) * 12 + engine.synth.root;
            int high = low + 12 * (engine.synth.octaves - 1);
            choices[i] = RoutSynth.name(low) + "  /  " + RoutSynth.name(high);
        }
        chooseSynthSetting("Pitch range", choices, engine.synth.octave, value -> engine.synth.octave = value);
    }

    private void chooseSynthSetting(String title, String[] choices, int current, SliderChange update) {
        menu().setTitle(title).setSingleChoiceItems(choices, current, (dialog, value) -> {
            if (value == current) return;
            rememberUndo();
            update.update(value);
            scheduleWorkingSession();
            syncPercussionAudio();
            refreshSynthPage();
            showMidiConnection();
            flushMidi(SystemClock.uptimeMillis());
            nextFrame();
        }).setNegativeButton("Cancel", null).show();
    }

    private void refreshSynthPage() {
        if (!engine.synthMode()) return;
        refreshParameterClipButtons();
        setText(synthRoot, "ROOT  " + RoutSynth.ROOTS[engine.synth.root]);
        setText(synthOctave, "LOW OCT  " + engine.synth.octave);
        setText(synthRange, engine.synth.octaves + " OCTAVES");
        setText(synthScale, RoutSynth.SCALES[engine.synth.scale]);
        setText(synthOutput, "OUTPUT " + engine.synth.bankLevel + "%");
        setText(synthInput, engine.synth.keyboard ? "Keys" : "Draw");
        synthInput.setContentDescription("SYNTH input mode " + (engine.synth.keyboard ? "Keys" : "Draw"));
        PanelStyle.toggle(synthInput, engine.synth.keyboard, PanelStyle.ACCENT);
        for (PercPage category : PercPage.values()) {
            PanelStyle.tab(synthTabs[category.ordinal()], category == synthPage, PanelStyle.ACCENT);
        }
        boolean sound = synthPage == PercPage.SOUND;
        synthPitchControls.setVisibility(sound && !movingSynthCells ? View.VISIBLE : View.GONE);
        synthSoundControls.setVisibility(sound ? View.VISIBLE : View.GONE);
        synthEffectsControls.setVisibility(synthPage == PercPage.FX ? View.VISIBLE : View.GONE);
        setText(synthEdit, "Edit " + RoutPercussion.pathName(Math.max(0, selection)));
        refreshCellActions(synthCellEdit, synthEdit, synthBrowse, movingSynthCells);
        synthCellControls.setVisibility(sound && movingSynthCells ? View.VISIBLE : View.GONE);
        if (movingSynthCells) refreshSynthCellControls();
        refreshTempoTabs();
    }

    private void syncPercussionAudio() {
        if (started) {
            if (wave != null || chainCursor != null && chainHasInternalSound) {
                percussionAudio.open(getSystemService(AudioManager.class));
                return;
            }
            for (GestureEngine bank : banks) {
                if (internalSound(bank)) {
                    percussionAudio.open(getSystemService(AudioManager.class));
                    return;
                }
            }
        }
        percussionAudio.close();
    }

    private void buildPercussionPage(LinearLayout page) {
        LinearLayout tabs = controlPanel(LinearLayout.HORIZONTAL);
        for (PercPage category : PercPage.values()) {
            percTabs[category.ordinal()] = action(tabs, category.tabLabel(), () -> selectNotePage(category));
        }
        percTempo = action(tabs, "BPM", this::showNoteTempo);
        addPanelBelow(page, tabs, -1);

        percNodes = controlPanel(LinearLayout.HORIZONTAL);
        for (int i = 0; i < mixerNodes.length; i++) {
            int pad = i;
            mixerNodes[i] = action(percNodes, RoutPercussion.nodeName(pad), () -> {
                surface.cancelTouches(SystemClock.uptimeMillis());
                selectedPad = pad;
                if (sampleNodePanel != null) showSampleNode(samplePage);
                else if (sampleSoundPanel != null) showSampleSounds();
                else if (drumEditor != null) showDrumEditor();
                else if (soundBrowser != null) openDrumPresets();
                refreshPercussionPanel();
                invalidateSurface();
            });
        }
        addPanelBelow(page, percNodes, -1);

        percSoundControls = controlPanel(LinearLayout.HORIZONTAL);
        percEdit = action(percSoundControls, "Edit N1", this::showDrumEditor);
        movePercussionNodes = action(percSoundControls, "Move cells", this::togglePercussionNodePlacement);
        percBrowse = action(percSoundControls, "Browse sounds", this::openDrumPresets);
        percClips = action(percSoundControls, "Clips", this::showParameterClips);
        addPanelBelow(page, percSoundControls, -1);

        percEffectControls = controlPanel(LinearLayout.VERTICAL);
        LinearLayout effects = controlPanel(LinearLayout.HORIZONTAL);
        addPercussionEffectButton(effects, RoutPercussionMix.Bus.DUCK);
        addPercussionEffectButton(effects, RoutPercussionMix.Bus.DRUM);
        addPercussionEffectButton(effects, RoutPercussionMix.Bus.DELAY);
        addPercussionEffectButton(effects, RoutPercussionMix.Bus.REVERB);
        percHighPass = action(effects, "High Pass", this::showHighPass);
        percEffectControls.addView(effects);
        percOutput = addOutputButton(percEffectControls, this::showPercussionOutput);
        addPanelBelow(page, percEffectControls, -1);
    }

    private Button addOutputButton(LinearLayout page, Runnable open) {
        LinearLayout row = controlPanel(LinearLayout.HORIZONTAL);
        Button output = action(row, "Output", open);
        row.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 4));
        addPanelBelow(page, row, -1);
        return output;
    }

    private void addPercussionEffectButton(LinearLayout row, RoutPercussionMix.Bus bus) {
        String title = bus == RoutPercussionMix.Bus.DUCK ? "Duck" : bus.label;
        effectTabs[bus.ordinal()] = action(row, title, () -> showPercussionEffect(bus));
    }

    private Button action(LinearLayout row, String text, Runnable callback) {
        Button button = button(text);
        button.setOnClickListener(view -> callback.run());
        appendButton(row, button);
        return button;
    }

    private void togglePercussionNodePlacement() {
        closeUpperPanel();
        surface.cancelTouches(SystemClock.uptimeMillis());
        movingPercussionNodes = !movingPercussionNodes;
        if (movingPercussionNodes) setSurfaceMode(0);
        if (showHelpers) touchReadout.setText(movingPercussionNodes
                ? "Drag a cell to move it" : "Tap a path to edit  ·  hold to take over");
        refreshPercussionPanel();
        invalidateSurface();
    }

    private int mixerPad() { return Math.max(0, selectedPad); }

    private RoutPercussion currentSampleKit() {
        if (engine.synthMode() && engine.synth.sampleVoice(soundSlot())) return engine.synth.sampleKit;
        return engine.sampleMode() ? engine.percussion : null;
    }

    private String sampleAddress(int slot) { return engine.synthMode() ? pathAddress(slot) : nodeAddress(slot); }

    private void showPercussionMixer(int bank, LinearLayout strips, boolean sends) {
        RoutPercussion kit = banks[bank].percussion;
        for (int i = 0; i < RoutPercussion.PADS; i++) {
            int node = i;
            String address = stripAddress(bank, node);
            LinearLayout strip = mixerStrip(strips, i, address, kit.nodeSound(node), false);
            if (sends) {
                for (RoutPercussionMix.Bus bus : new RoutPercussionMix.Bus[] {
                        RoutPercussionMix.Bus.DELAY, RoutPercussionMix.Bus.REVERB,
                        RoutPercussionMix.Bus.DRUM, RoutPercussionMix.Bus.DUCK}) {
                    int field = bus.ordinal();
                    RoutMixerControl knob = mixerControl(bus.shortLabel, address + " " + bus.label,
                            false, false, 100, kit.sends[node][field], 0, value -> value + "%", value -> {
                                if (bus == RoutPercussionMix.Bus.DELAY || bus == RoutPercussionMix.Bus.REVERB) {
                                    recordClipMix(bank, false, node, bus == RoutPercussionMix.Bus.DELAY
                                            ? RoutParameterClips.DELAY : RoutParameterClips.REVERB, kit.sends[node][field], value);
                                }
                                kit.sends[node][field] = value;
                                kit.updateMix(node);
                            });
                    mixerNavigation.add(node, bus.name(), knob);
                    strip.addView(knob, new LinearLayout.LayoutParams(-1, 0, 1));
                }
            } else {
                addMixerLevelPan(strip, node, address, kit.levels[node], kit.pans[node], value -> {
                    recordClipMix(bank, false, node, RoutParameterClips.LEVEL, kit.levels[node], value);
                    kit.levels[node] = value;
                    kit.updateMix(node);
                }, value -> {
                    recordClipMix(bank, false, node, RoutParameterClips.PAN, kit.pans[node], value);
                    kit.pans[node] = value;
                    kit.updateMix(node);
                });
                addMixerMuteSolo(strip, address, bank, node, kit, null);
            }
        }
        if (!sends) addBankMixerStrip(strips, bank, kit.bankLevel);
        refreshPercTabs();
    }

    private void addBankMixerStrip(LinearLayout strips, int bankIndex, int level) {
        int index = GestureEngine.LANES;
        String bank = "BANK " + RoutPercussion.bankName(bankIndex);
        LinearLayout strip = mixerStrip(strips, index, bank, "OUTPUT", true);
        ((LinearLayout.LayoutParams) strip.getLayoutParams()).weight = .85f;
        RoutMixerControl fader = activeBankFader = mixerControl("LEVEL", bank + " output level", true, false, 100, level, 100,
                value -> value + "%", value -> changeBankLevel(bankIndex, value));
        mixerNavigation.add(index, "LEVEL", fader);
        strip.addView(fader, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void showBankMixer() { showBankMixer(groupMixPage, false); }

    private void showBankMixer(boolean groups, boolean follow) {
        if (!follow) setBankPickerVisible(false);
        LinearLayout panel = makeUpperPanel("BANK MIX", "Back", this::closeBankMixer, false, !follow);
        followedMixer = follow;
        if (groupMixPage != groups) {
            groupMixPage = groups;
            getPreferences(MODE_PRIVATE).edit().putBoolean("bankMixGroupsTab", groups).apply();
        }
        LinearLayout tabs = controlPanel(LinearLayout.HORIZONTAL);
        panel.addView(tabs);
        Button banksTab = action(tabs, "BANKS", () -> { if (groupMixPage) showBankMixer(false, followedMixer); });
        Button groupsTab = action(tabs, "SUBMIXES", () -> { if (!groupMixPage) showBankMixer(true, followedMixer); });
        PanelStyle.tab(banksTab, !groups, PanelStyle.ACCENT);
        PanelStyle.tab(groupsTab, groups, PanelStyle.ACCENT);
        LinearLayout strips = new LinearLayout(this);
        panel.addView(strips, new LinearLayout.LayoutParams(-1, 0, 1));
        bankMeters = new BankMeter[banks.length + 2];
        mixerNavigation = new RoutMixerNavigation(banks.length);
        mixerPage = null;
        if (groups) buildGroupMix(panel, tabs, strips);
        else buildBankStrips(strips);
        mixerNavigation.add(0, "BANKS", banksTab);
        mixerNavigation.add(1, "SUBMIXES", groupsTab);
        mixerNavigation.restore(null, activeBank);
        percussionAudio.enableBankMeters(true);
        refreshBankMeters();
    }

    private void buildBankStrips(LinearLayout strips) {
        for (int i = 0; i < banks.length; i++) {
            int index = i;
            GestureEngine bank = banks[index];
            String address = "BANK " + RoutPercussion.bankName(index);
            String mode = instrumentName(bank);
            int group = percussionAudio.bankGroups.group(index);
            if (group != 0) address += " · M" + group;
            LinearLayout strip = mixerStrip(strips, index, address, mode, activeBank == index);
            if (!bank.noteMode()) {
                TextView cc = label("CC", 14, MUTED);
                cc.setGravity(Gravity.CENTER);
                strip.addView(cc, new LinearLayout.LayoutParams(-1, 0, 1));
                mixerNavigation.add(index, "CC", cc);
                continue;
            }
            int level = bank.synthMode() ? bank.synth.bankLevel : bank.percussion.bankLevel;
            RoutMixerControl fader = mixerControl("LEVEL", address + " output level", true, false, 100, level, 100,
                    value -> value + "%", value -> changeBankLevel(index, value));
            LinearLayout pair = controlPanel(LinearLayout.HORIZONTAL);
            pair.addView(fader, new LinearLayout.LayoutParams(0, -1, 1));
            bankMixFaders[index] = fader;
            BankMeter meter = new BankMeter(index);
            bankMeters[index] = meter;
            pair.addView(meter, new LinearLayout.LayoutParams(dp(17), -1));
            strip.addView(pair, new LinearLayout.LayoutParams(-1, 0, 1));
            mixerNavigation.add(index, "LEVEL", fader);
            Button mute = bankMuteButtons[index] = button("MUTE");
            mute.setContentDescription(address + " internal audio mute");
            mute.setOnClickListener(view -> {
                rememberUndo();
                bank.setBankMuted(!bank.bankMuted);
                PanelStyle.mixerSwitch(mute, "MUTE", bank.bankMuted, RECORD);
                flushMidi(SystemClock.uptimeMillis());
            });
            PanelStyle.mixerSwitch(mute, "MUTE", bank.bankMuted, RECORD);
            strip.addView(mute, new LinearLayout.LayoutParams(-1, dp(41)));
            mixerNavigation.add(index, "MUTE", mute);
        }
    }

    private void setBankAssignments(RoutBankGroups groups, long now) {
        percussionAudio.bankGroups = groups;
        refreshRingsCrossfade();
        if (dj44 != null) dj44.groupAssignmentsChanged(groups, now);
    }

    private void buildGroupMix(LinearLayout panel, LinearLayout tabs, LinearLayout strips) {
        RoutBankGroups state = percussionAudio.bankGroups;
        Button split = action(tabs, "SPLIT 4+4", () -> {
            rememberUndo();
            setBankAssignments(percussionAudio.bankGroups.split(), SystemClock.uptimeMillis());
            scheduleWorkingSession();
            showBankMixer(true, followedMixer);
        });
        crossEnable = action(tabs, "XFADE", () -> {
            rememberUndo();
            changeMixTarget(RoutModulation.CROSS_ENABLE, percussionAudio.bankGroups.enabled ? 0 : 100);
        });
        refreshCrossEnable();
        LinearLayout assignments = controlPanel(LinearLayout.HORIZONTAL);
        groupAssignments = assignments;
        panel.addView(assignments, panel.indexOfChild(strips));
        for (int i = 0; i < banks.length; i++) {
            int index = i;
            Button choice = action(assignments, groupLabel(index), () -> {
                rememberUndo();
                RoutBankGroups current = percussionAudio.bankGroups;
                setBankAssignments(current.assign(index, (current.group(index) + 1) % 3), SystemClock.uptimeMillis());
                setText((Button) assignments.getChildAt(index), groupLabel(index));
                scheduleWorkingSession();
            });
            choice.setMaxLines(1);
            choice.setAutoSizeTextTypeUniformWithConfiguration(9, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            mixerNavigation.add(i, "ASSIGN", choice);
        }
        for (int g = 1; g <= 2; g++) {
            int slot = g == 1 ? 0 : 4;
            int target = RoutModulation.GROUP_1 + g - 1;
            LinearLayout strip = mixerStrip(strips, slot, "MIX " + g, "", false);
            LinearLayout pair = controlPanel(LinearLayout.HORIZONTAL);
            strip.addView(pair, new LinearLayout.LayoutParams(-1, 0, 1));
            RoutMixerControl fader = mixerControl("LEVEL", "Mix " + g + " level", true, false, 100,
                    g == 1 ? state.one : state.two, 100, v -> v + "%", v -> changeMixTarget(target, v));
            bankMixFaders[target - RoutModulation.MIX_BASE] = fader;
            pair.addView(fader, new LinearLayout.LayoutParams(0, -1, 1));
            int meterIndex = banks.length + g - 1;
            bankMeters[meterIndex] = new BankMeter(meterIndex);
            pair.addView(bankMeters[meterIndex], new LinearLayout.LayoutParams(dp(20), -1));
            final int group = g;
            Button mute = groupMuteButtons[g - 1] = button("MUTE");
            mute.setContentDescription("Mute Mix " + group);
            mute.setOnClickListener(view -> {
                rememberUndo();
                changeMixTarget(RoutModulation.GROUP_MUTE_1 + group - 1,
                        percussionAudio.bankGroups.muted(group) ? 0 : 100);
            });
            PanelStyle.mixerSwitch(mute, "MUTE", state.muted(group), RECORD);
            strip.addView(mute, new LinearLayout.LayoutParams(-1, dp(41)));
            mixerNavigation.add(slot, "LEVEL", fader);
            mixerNavigation.add(slot, "MUTE", mute);
        }
        RoutMixerControl cross = mixerControl("MIX 1    /    CROSSFADE    /    MIX 2", "Submix crossfader", true, false,
                100, state.cross, 50, v -> (100 - v) + " : " + v, v -> changeMixTarget(RoutModulation.CROSSFADE, v));
        cross.horizontal();
        bankMixFaders[RoutModulation.CROSSFADE - RoutModulation.MIX_BASE] = cross;
        panel.addView(cross, new LinearLayout.LayoutParams(-1, dp(84)));
        mixerNavigation.add(0, "CROSSFADE", cross);
        mixerNavigation.add(6, "SPLIT", split);
        mixerNavigation.add(7, "ENABLE", crossEnable);
    }

    private void refreshSceneGroupMix() {
        RoutBankGroups groups = percussionAudio.bankGroups;
        for (int i = 0; i < banks.length; i++)
            setText((Button) groupAssignments.getChildAt(i), groupLabel(i));
        for (int i = 0; i < groupMuteButtons.length; i++) {
            bankMixFaders[RoutModulation.GROUP_1 + i - RoutModulation.MIX_BASE].readValue(i == 0 ? groups.one : groups.two);
            PanelStyle.mixerSwitch(groupMuteButtons[i], "MUTE", groups.muted(i + 1), RECORD);
        }
        bankMixFaders[RoutModulation.CROSSFADE - RoutModulation.MIX_BASE].readValue(groups.cross);
        refreshCrossEnable();
    }

    private String groupLabel(int bank) {
        int group = percussionAudio.bankGroups.group(bank);
        return RoutPercussion.bankName(bank) + " · " + (group == 0 ? "DIRECT" : "MIX " + group);
    }

    private void refreshCrossEnable() {
        if (crossEnable == null) return;
        boolean on = percussionAudio.bankGroups.enabled;
        setText(crossEnable, on ? "XFADE ON" : "XFADE OFF");
        PanelStyle.toggle(crossEnable, on, PanelStyle.ACCENT);
    }

    private void changeMixTarget(int target, int value) {
        RoutBankGroups current = percussionAudio.bankGroups;
        if (target < RoutModulation.GROUP_1) {
            int index = target - RoutModulation.MIX_BASE;
            GestureEngine bank = banks[index];
            if (!bank.noteMode() || value == (bank.synthMode() ? bank.synth.bankLevel : bank.percussion.bankLevel)) return;
            changeBankLevel(index, value);
            if (index == mixerBank && activeBankFader != null) activeBankFader.readValue(value);
            if (index == activeBank) {
                if (outputBankSlider != null) {
                    outputBankSlider.setProgress(value);
                    setText(outputBankValue, value + "%");
                }
            }
        } else if (target == RoutModulation.GROUP_1 || target == RoutModulation.GROUP_2) {
            int group = target - RoutModulation.GROUP_1 + 1;
            if (value == (group == 1 ? current.one : current.two)) return;
            percussionAudio.bankGroups = current.level(group, value);
        } else if (target == RoutModulation.CROSSFADE) {
            if (value == current.cross) return;
            percussionAudio.bankGroups = current.fade(current.enabled, value);
            refreshRingsCrossfade();
        } else if (target == RoutModulation.CROSS_ENABLE) {
            if (current.enabled == (value >= 50)) return;
            percussionAudio.bankGroups = current.fade(value >= 50, current.cross);
            refreshRingsCrossfade();
            refreshCrossEnable();
        } else if (target >= RoutModulation.GROUP_MUTE_1) {
            int slot = target - RoutModulation.GROUP_MUTE_1;
            boolean muted = value >= 50;
            if (current.muted(slot + 1) == muted) return;
            percussionAudio.bankGroups = current.mute(slot + 1, muted);
            if (groupMuteButtons[slot] != null) PanelStyle.mixerSwitch(groupMuteButtons[slot], "MUTE", muted, RECORD);
        } else {
            int index = target - RoutModulation.BANK_MUTE;
            GestureEngine bank = banks[index];
            if (!bank.noteMode() || bank.bankMuted == (value >= 50)) return;
            bank.setBankMuted(value >= 50);
            if (bankMuteButtons[index] != null) PanelStyle.mixerSwitch(bankMuteButtons[index], "MUTE", bank.bankMuted, RECORD);
            flushMidi(SystemClock.uptimeMillis());
        }
        if (target <= RoutModulation.CROSSFADE) {
            RoutMixerControl fader = bankMixFaders[target - RoutModulation.MIX_BASE];
            if (fader != null) fader.readValue(value);
        }
        scheduleWorkingSession();
    }

    private void closeBankMixer() {
        boolean returnToBanks = !followedMixer && activeThorPage != THOR_SCENES;
        closeUpperPanel();
        if (returnToBanks) setBankPickerVisible(true);
    }

    private void refreshBankMeters() {
        if (bankMeters == null) return;
        for (BankMeter meter : bankMeters) if (meter != null) meter.invalidate();
        handler.postDelayed(meterUpdate, 33);
    }

    private final class BankMeter extends View {
        private final int bank;
        private final Paint paint = new Paint();

        BankMeter(int bank) {
            super(GestureActivity.this);
            this.bank = bank;
            String source = bank < banks.length ? "Bank " + RoutPercussion.bankName(bank) : "Mix " + (bank - banks.length + 1);
            setContentDescription(source + " stereo peak level");
        }

        @Override protected void onDraw(Canvas canvas) {
            float bottom = getHeight() - dp(23);
            float height = Math.max(0, bottom - dp(12));
            float slot = getWidth() * .5f;
            float width = Math.min(slot, dp(2));
            for (int channel = 0; channel < 2; channel++) {
                float left = slot * (channel + .5f) - width * .5f;
                paint.setColor(PanelStyle.LINE);
                canvas.drawRect(left, bottom - height, left + width, bottom, paint);
                float db = (float) (20 * Math.log10(Math.max(.001f, percussionAudio.peak(bank, channel))));
                float amount = GestureEngine.clamp(1f + db / 60f);
                drawBand(canvas, left, width, bottom, height, amount, 0, .8f, 0xff52bb78);
                drawBand(canvas, left, width, bottom, height, amount, .8f, .95f, 0xffd0b750);
                drawBand(canvas, left, width, bottom, height, amount, .95f, 1, 0xffda6557);
            }
        }

        private void drawBand(Canvas canvas, float left, float width, float bottom, float height,
                              float amount, float from, float to, int color) {
            if (amount <= from) return;
            paint.setColor(color);
            canvas.drawRect(left, bottom - height * Math.min(to, amount), left + width,
                    bottom - height * from, paint);
        }
    }

    private LinearLayout openMixer(int bank, PercPage page, boolean follow) {
        boolean automation = page == PercPage.INSERTS || page == PercPage.MIX || page == PercPage.SENDS;
        LinearLayout panel = makeUpperPanel(page.name() + "  /  BANK " + RoutPercussion.bankName(bank),
                "Back", this::closeStripMixer, automation && !follow, !follow);
        mixerBank = bank;
        followedMixer = follow;
        mixerPage = page;
        LinearLayout strips = new LinearLayout(this);
        panel.addView(strips, new LinearLayout.LayoutParams(-1, 0, 1));
        return strips;
    }

    private void closeStripMixer() {
        if (followedMixer || activeThorPage == THOR_SCENES) closeUpperPanel();
        else selectNotePage(PercPage.SOUND);
    }

    private void restoreMixerFocus() {
        mixerNavigation.restore(mixerFocus.get(mixerPage), followedMixer ? 0 : engine.percussionMode() ? mixerPad() : selection);
        mixerNavigation.showModulation(mixerBank, banks[mixerBank].synthMode(), modulationMixer);
    }

    boolean mixerPanelOpen() { return mixerNavigation != null && !bankPickerVisible; }
    void moveMixerFocus(int horizontal, int vertical) { mixerNavigation.move(horizontal, vertical); }
    void activateMixerFocus() { mixerNavigation.activate(); }

    private LinearLayout mixerStrip(LinearLayout strips, int index, String address, String sound, boolean emphasized) {
        LinearLayout strip = controlPanel(LinearLayout.VERTICAL);
        strip.setBackground(PanelStyle.mixerStripFace(this, emphasized));
        strip.setPadding(dp(6), dp(8), dp(6), dp(8));
        LinearLayout.LayoutParams column = new LinearLayout.LayoutParams(0, -1, 1);
        if (index > 0) column.leftMargin = dp(5);
        strips.addView(strip, column);
        TextView title = label(address, 15, INK);
        if (bankMeters != null) {
            title.setMaxLines(1);
            title.setAutoSizeTextTypeUniformWithConfiguration(9, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        } else if (index < mixerStripTitles.length) {
            mixerStripTitles[index] = title;
            setMixerStripTitle(title, index);
        }
        title.setGravity(Gravity.CENTER);
        strip.addView(title, new LinearLayout.LayoutParams(-1, dp(25)));
        TextView description = label(sound.toUpperCase(Locale.ROOT), 11, MUTED);
        description.setGravity(Gravity.CENTER);
        description.setMaxLines(1);
        description.setEllipsize(android.text.TextUtils.TruncateAt.END);
        strip.addView(description, new LinearLayout.LayoutParams(-1, dp(22)));
        addPanelRule(strip);
        return strip;
    }

    private String stripAddress(int bank, int strip) {
        return RoutPercussion.bankName(bank) + ":" + (banks[bank].synthMode()
                ? RoutPercussion.pathName(strip) : RoutPercussion.nodeName(strip));
    }

    private void setMixerStripTitle(TextView title, int index) {
        String address = stripAddress(mixerBank, index);
        String deck = djFocusReadout != null && djFocusReadout.getVisibility() == View.VISIBLE
                ? dj44.stripMark(mixerBank, index) : "";
        setText(title, deck.isEmpty() ? address : address + "  " + deck);
    }

    private void addMixerLevelPan(LinearLayout strip, int index, String address, int level, int pan,
                                  java.util.function.IntConsumer volume, java.util.function.IntConsumer position) {
        RoutMixerControl panKnob = mixerControl("PAN", address + " pan", false, true, 200, pan + 100, 100,
                GestureActivity::panLabel, value -> position.accept(value - 100));
        RoutMixerControl fader = mixerControl("LEVEL", address + " level", true, false, 100, level, 100,
                value -> value + "%", volume);
        mixerNavigation.add(index, "PAN", panKnob);
        mixerNavigation.add(index, "LEVEL", fader);
        strip.addView(panKnob, new LinearLayout.LayoutParams(-1, dp(91)));
        strip.addView(fader, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private RoutMixerControl mixerControl(String label, String description, boolean fader, boolean bipolar,
                                           int max, int value, int defaultValue, java.util.function.IntFunction<String> format,
                                           java.util.function.IntConsumer change) {
        return new RoutMixerControl(this, label, description, fader, bipolar, max, value, defaultValue,
                format, this::rememberUndo, valueNow -> {
                    change.accept(valueNow);
                    scheduleWorkingSession();
                });
    }

    private void addMixerMuteSolo(LinearLayout strip, String address, int bank, int path,
                                  RoutPercussion kit, RoutSynth synth) {
        int bit = 1 << path;
        LinearLayout buttons = controlPanel(LinearLayout.HORIZONTAL);
        for (boolean solo : new boolean[] {false, true}) {
            Button button = button(solo ? "S" : "M");
            button.setContentDescription(address + (solo ? " solo" : " mute"));
            java.util.function.IntSupplier mask = () -> kit != null ? (solo ? kit.soloMask : kit.muteMask)
                    : (solo ? synth.soloMask : synth.muteMask);
            int color = solo ? PanelStyle.ACCENT : RECORD;
            button.setOnClickListener(view -> {
                if (!solo) {
                    toggleStripMute(bank, path);
                    return;
                }
                rememberUndo();
                int next = mask.getAsInt() ^ bit;
                if (kit != null) {
                    kit.soloMask = next;
                    kit.updateMix();
                } else {
                    synth.soloMask = next;
                    synth.updateMix();
                    updateSynthOutput(bank);
                }
                PanelStyle.mixerSwitch(button, "S", (next & bit) != 0, color);
            });
            PanelStyle.mixerSwitch(button, solo ? "S" : "M", (mask.getAsInt() & bit) != 0, color);
            mixerNavigation.add(path, solo ? "SOLO" : "MUTE", button);
            appendButton(buttons, button);
        }
        strip.addView(buttons, new LinearLayout.LayoutParams(-1, -2));
    }

    private void showSynthEffect(SynthEffect effect) {
        if (!engine.synthMode()) return;
        RoutSynth synth = engine.synth;
        LinearLayout panel = makeUpperPanel(effect.name() + "  /  BANK " + RoutPercussion.bankName(activeBank),
                this::closeUpperPanel);
        editingSynthEffect = effect;
        String hint = effect == SynthEffect.ENSEMBLE
                ? "Set each path’s ENSEMBLE send in SYNTH → SENDS."
                : "Shapes the whole bank before feeding the sends.";
        java.util.ArrayList<RoutFxEditor.Control> controls = new java.util.ArrayList<>();
        for (RoutSynthBankFx.Control control : RoutSynthBankFx.Control.values()) {
            if (!control.name().startsWith(effect.name())) continue;
            RoutPercussionMix.Parameter parameter = control == RoutSynthBankFx.Control.DRIVE_CURVE
                    ? new RoutPercussionMix.Parameter(control.label, control.initial, "SOFT CLIP", "FOLD")
                    : new RoutPercussionMix.Parameter(control.label, control.min, control.max, control.initial);
            controls.add(new RoutFxEditor.Control(parameter, () -> synth.effects.value(control),
                    value -> changeSynthEffect(synth, control, value), value -> formatSynthEffect(control, value),
                    () -> true, null));
        }
        addFxEditor(panel, effect.name(), hint, controls);
        refreshPercTabs();
    }

    private String formatSynthEffect(RoutSynthBankFx.Control control, int value) {
        switch (control) {
            case ENSEMBLE_RATE: return String.format(Locale.US, "%.2f Hz", value * .01);
            case DRIVE_GAIN:
            case DRIVE_TRIM: return value + " dB";
            default: return value + "%";
        }
    }

    private void changeSynthEffect(RoutSynth synth, RoutSynthBankFx.Control control, int value) {
        synth.effects = synth.effects.edit(control, value);
        percussionAudio.configureSynthEffects(activeBank, synth.effects);
    }

    private void showPercussionEffect(RoutPercussionMix.Bus bus) {
        boolean melodic = engine.synthMode();
        LinearLayout panel = makeUpperPanel(bus == RoutPercussionMix.Bus.DUCK ? "DUCK" : bus.label,
                this::closeUpperPanel);
        editingBus = bus;
        String hint = bus == RoutPercussionMix.Bus.DUCK
                ? "MIX keys all banks. SUBMIX keys within Mix 1, Mix 2 or Direct."
                : bus == RoutPercussionMix.Bus.DRUM ? "MIX shares one Drum Bus. SUBMIX processes Mix 1, Mix 2 and Direct separately."
                : melodic ? "Set each path’s send in SYNTH → SENDS."
                : "Raise this effect’s send for a node in PERC → SENDS.";
        java.util.ArrayList<RoutFxEditor.Control> controls = new java.util.ArrayList<>();
        for (int field : effectParameterOrder(bus)) {
            RoutPercussionMix.Parameter parameter = bus.parameters[field];
            int[] order = bus == RoutPercussionMix.Bus.DELAY && parameter.choices != null
                    ? new int[] {5, 0, 1, 2, 3, 4, 6} : null;
            controls.add(new RoutFxEditor.Control(parameter, () -> percEffects.value(bus, field),
                    value -> changePercussionEffect(bus, field, value), value -> formatEffect(parameter, value),
                    () -> bus != RoutPercussionMix.Bus.DRUM || field != 5 || percEffects.value(bus, 4) != 0, order));
        }
        addFxEditor(panel, bus.label, hint, controls);
        refreshPercTabs();
    }

    private void showHighPass() {
        LinearLayout panel = makeUpperPanel("HIGH PASS", this::closeUpperPanel);
        RoutOutputTrim output = percussionAudio.outputTrim;
        highPassProfile = label("", 13, MUTED);
        panel.addView(highPassProfile, new LinearLayout.LayoutParams(-1, dp(24)));
        highPassPlot = new RoutHighPassPlot(this);
        panel.addView(highPassPlot, new LinearLayout.LayoutParams(-1, 0, 1));

        RoutPercussionMix.Parameter cutoff = new RoutPercussionMix.Parameter("CUTOFF", 0, RoutHighPass.STEPS, 0);
        RoutFxEditor.Control control = new RoutFxEditor.Control(cutoff,
                () -> RoutHighPass.controlValue(output.highPass(output.profile())),
                value -> {
                    RoutOutputTrim.Profile profile = output.profile();
                    int hz = RoutHighPass.cutoffHz(value);
                    output.setHighPass(profile, hz);
                    getPreferences(MODE_PRIVATE).edit().putInt("outputHighPass." + profile.name(), hz).apply();
                    refreshHighPass();
                },
                value -> value == 0 ? "OFF" : RoutHighPass.cutoffHz(value) + " Hz",
                () -> true, null, RoutHighPass::sliderPosition, RoutHighPass::sliderValue, false);
        addFxEditor(panel, "HIGH PASS", "Filters the final stereo mix, including the effects returns.",
                java.util.Collections.singletonList(control));
        refreshHighPass();
        refreshPercTabs();
    }

    private void refreshHighPass() {
        if (highPassPlot == null) return;
        RoutOutputTrim output = percussionAudio.outputTrim;
        RoutOutputTrim.Profile profile = output.profile();
        setText(highPassProfile, profile.label.toUpperCase(Locale.ROOT) + "  ·  12 dB/oct");
        highPassPlot.show(output.highPass(profile));
        if (fxEditor != null) fxEditor.refresh();
    }

    private void addFxEditor(LinearLayout panel, String title, String description,
                             java.util.List<RoutFxEditor.Control> controls) {
        if (controller != null) controller.clearFocus();
        if (showHelpers) {
            panel.addView(label(description, 12, MUTED), new LinearLayout.LayoutParams(-1, dp(22)));
        }
        fxEditor = new RoutFxEditor(this, panel, title, controls);
        if (highPassPlot == null) panel.addView(new View(this), new LinearLayout.LayoutParams(-1, 0, 1));
        if (showHelpers) {
            panel.addView(label("D-pad selects  ·  SELECT adjusts  ·  Y resets", 12, MUTED),
                    new LinearLayout.LayoutParams(-1, dp(22)));
        }
        LinearLayout actions = controlPanel(LinearLayout.HORIZONTAL);
        action(actions, "Play / Pause", this::toggleControllerTransport);
        action(actions, "Reset", fxEditor::reset);
        addPanelBelow(panel, actions, -1);
    }

    private static String formatEffect(RoutPercussionMix.Parameter parameter, int value) {
        if (parameter.label.endsWith(" MS")) return value + " ms";
        if (parameter.label.endsWith(" DB")) return value + " dB";
        if (parameter.label.endsWith(" HZ")) return value + " Hz";
        return value + "%";
    }

    private static int[] effectParameterOrder(RoutPercussionMix.Bus bus) {
        switch (bus) {
            case DRUM: return new int[] {RoutPercussionMix.SCOPE, 4, 1, 5, 2, 6, 7, 3, 0};
            case DUCK: return new int[] {RoutPercussionMix.SCOPE, 7, 0, 1, 2, 3, 4, 5, 6};
            case DELAY: return new int[] {1, 2, 3, 4, 0};
            default: return new int[] {4, 1, 5, 2, 3, 0};
        }
    }

    private void changePercussionEffect(RoutPercussionMix.Bus bus, int field, int value) {
        percEffects = percEffects.edit(bus, field, value);
        updatePercussionEffects();
    }

    private void updatePercussionEffects() {
        percussionAudio.configureEffects(percEffects, tempoClock.bpm);
    }

    private String outputTitle() { return "OUTPUT  /  BANK " + RoutPercussion.bankName(activeBank); }

    private void showAudioOutput() {
        if (engine.synthMode()) showSynthOutput();
        else if (engine.percussionMode()) showPercussionOutput();
        else {
            LinearLayout panel = makeUpperPanel(outputTitle(), this::closeUpperPanel);
            editingOutput = true;
            addOutputLevels(panel, -1);
        }
    }

    private void showPercussionOutput() {
        RoutPercussion kit = engine.percussion;
        LinearLayout panel = makeUpperPanel(outputTitle(), this::closeUpperPanel);
        editingOutput = true;
        LinearLayout routes = addOutputLevels(panel, kit.bankLevel);
        if (engine.sampleMode()) return;
        addOutputModes(routes, kit.output, output -> {
            if (kit.output.midi() && !output.midi()) releaseBankNotes(activeBank);
            if (kit.output.internal() && !output.internal()) kit.kitGeneration.cancel();
            kit.output = output;
        });
    }

    private void showSynthOutput() {
        RoutSynth synth = engine.synth;
        LinearLayout panel = makeUpperPanel(outputTitle(), this::closeUpperPanel);
        editingOutput = true;
        LinearLayout routes = addOutputLevels(panel, synth.bankLevel);
        addOutputModes(routes, synth.output, output -> {
            synth.output = output;
            updateSynthOutput(activeBank);
        });
    }

    private void addOutputModes(LinearLayout panel, RoutMidiNotes.Output selected,
                                java.util.function.Consumer<RoutMidiNotes.Output> change) {
        LinearLayout row = controlPanel(LinearLayout.HORIZONTAL);
        RoutMidiNotes.Output[] outputs = RoutMidiNotes.Output.values();
        Button[] options = new Button[outputs.length];
        for (RoutMidiNotes.Output output : outputs) {
            Button button = action(row, output.label, () -> {
                if (options[output.ordinal()].isSelected()) return;
                rememberUndo();
                change.accept(output);
                for (RoutMidiNotes.Output choice : outputs) {
                    PanelStyle.tab(options[choice.ordinal()], output == choice, PanelStyle.ACCENT);
                }
                syncPercussionAudio();
                showMidiConnection();
            });
            options[output.ordinal()] = button;
            PanelStyle.tab(button, selected == output, PanelStyle.ACCENT);
        }
        addBankChannelButton(row, activeBank, RoutBankChannels.Role.NOTES, "CH ");
        addPanelBelow(panel, row, -1);
    }

    private void changeBankLevel(int level) { changeBankLevel(activeBank, level); }

    private void changeBankLevel(int index, int level) {
        GestureEngine bank = banks[index];
        if (bank.synthMode()) {
            bank.synth.setBankLevel(level);
            if (index == activeBank) setText(synthOutput, "OUTPUT " + level + "%");
        } else if (bank.percussionMode()) {
            bank.percussion.bankLevel = level;
            bank.percussion.updateMix();
            if (index == activeBank) setText(percOutput, "OUTPUT " + level + "%");
        }
        flushMidi(SystemClock.uptimeMillis());
    }

    private LinearLayout addOutputLevels(LinearLayout panel, int bankLevel) {
        LinearLayout tabs = controlPanel(LinearLayout.HORIZONTAL);
        ThorOutputLayout audio = new ThorOutputLayout(this, 790);
        LinearLayout routing = controlPanel(LinearLayout.VERTICAL);
        Button audioTab = action(tabs, "Audio", () -> {});
        PanelStyle.tab(audioTab, true, PanelStyle.ACCENT);
        if (engine.synthMode() || engine.percussionMode() && !engine.sampleMode()) {
            Button routeTab = action(tabs, "Bank routing", () -> {});
            PanelStyle.tab(routeTab, false, PanelStyle.ACCENT);
            View.OnClickListener select = view -> {
                boolean routes = view == routeTab;
                audio.setVisibility(routes ? View.GONE : View.VISIBLE);
                routing.setVisibility(routes ? View.VISIBLE : View.GONE);
                PanelStyle.tab(audioTab, !routes, PanelStyle.ACCENT);
                PanelStyle.tab(routeTab, routes, PanelStyle.ACCENT);
            };
            audioTab.setOnClickListener(select);
            routeTab.setOnClickListener(select);
        }
        routing.setVisibility(View.GONE);
        // Preserve the standard header inset; the Output grid has its own card margins.
        for (int i = 0; i < panel.getChildCount(); ++i) {
            LinearLayout.LayoutParams child = (LinearLayout.LayoutParams) panel.getChildAt(i).getLayoutParams();
            child.leftMargin = panel.getPaddingLeft();
            child.rightMargin = panel.getPaddingRight();
        }
        panel.setPadding(0, panel.getPaddingTop(), 0, panel.getPaddingBottom());
        ThorOutputLayout body = new ThorOutputLayout(this, 890);
        panel.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        tabs.setPadding(0, 0, 0, 0);
        body.place(tabs, 30, 2, 1804, 96);
        body.place(audio, 0, 100, 1884, 790);
        body.place(routing, 42, 100, 1800, 790);
        audioStatus = label("", 15, INK);
        audioStatus.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        audio.place(audioStatus, 30, 6, 1804, 66);

        LinearLayout first = controlPanel(LinearLayout.HORIZONTAL);
        LinearLayout second = controlPanel(LinearLayout.HORIZONTAL);
        LinearLayout bank = outputCard(first);
        if (bankLevel >= 0) outputFader(bank, "BANK LEVEL", bankLevel, this::changeBankLevel);
        else bank.setVisibility(View.INVISIBLE);
        outputFader(outputCard(first), MAIN_LEVEL_LABEL, masterLevel, this::setMainLevel);
        RoutOutputTrim trim = percussionAudio.outputTrim;
        outputJack = outputChoice(first, "JACK MODE", () -> {
            RoutOutputTrim.Preset[] choices = RoutOutputTrim.Preset.values();
            String[] names = new String[choices.length];
            for (int i = 0; i < names.length; i++) names[i] = choices[i].label + "  " + trimDb(trim.db(choices[i]));
            menu().setTitle("Jack mode").setSingleChoiceItems(names, trim.preset().ordinal(), (dialog, i) -> {
                trim.select(choices[i]);
                refreshAudioOutput();
            }).show();
        });
        outputBuffer = outputChoice(second, "BUFFER", () -> {
            RoutOutputBuffer[] choices = RoutOutputBuffer.values();
            String[] names = new String[choices.length];
            for (int i = 0; i < names.length; i++) names[i] = choices[i].name();
            menu().setTitle("Audio buffer").setSingleChoiceItems(names, percussionAudio.buffer().ordinal(), (dialog, i) -> {
                percussionAudio.setBuffer(choices[i]);
                getPreferences(MODE_PRIVATE).edit().putString(OUTPUT_BUFFER, names[i]).apply();
                refreshAudioOutput();
            }).show();
        });
        audioRestart = outputChoice(second, "AUDIO STREAM", () -> {
            if (wave != null) stopRecording();
            percussionAudio.restart();
        });
        audioRestart.setText("Restart audio");
        LinearLayout device = outputCard(second);
        device.addView(label("DEVICE TRIM", 12, MUTED));
        outputTrimValue = label("", 17, INK);
        device.addView(outputTrimValue);
        SliderChange trimChange = progress -> {
            if (!trim.available()) return;
            int db = RoutOutputTrim.MIN_DB + progress;
            trim.setDb(trim.preset(), db);
            getPreferences(MODE_PRIVATE).edit().putInt("outputTrim." + trim.preset().name(), db).apply();
            setText(outputTrimValue, trimDb(db));
        };
        outputTrimSlider = slider(RoutOutputTrim.MAX_DB - RoutOutputTrim.MIN_DB, trimChange, null, null);
        Runnable resetTrim = () -> {
            if (!trim.available()) return;
            int progress = trim.preset().defaultDb - RoutOutputTrim.MIN_DB;
            trimChange.update(progress);
            outputTrimSlider.setProgress(progress);
        };
        BoxTouch.bind(device, resetTrim, outputTrimSlider);
        outputTrimSlider.setContentDescription("Device trim");
        device.addView(outputTrimSlider, new LinearLayout.LayoutParams(-1, 0, 1));
        first.setPadding(0, 0, 0, 0);
        second.setPadding(0, 0, 0, 0);
        audio.place(first, 30, 178, 1804, 156);
        audio.place(second, 30, 380, 1804, 156);
        refreshAudioOutput();
        return routing;
    }

    private LinearLayout outputCard(LinearLayout row) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.TOP);
        card.setBackground(PanelStyle.menuSurface(this, PanelStyle.PANEL, PanelStyle.LINE));
        card.setPadding(dp(8), dp(5), dp(8), dp(5));
        LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, dp(82), 1);
        if (row.getChildCount() > 0) cell.leftMargin = dp(6);
        row.addView(card, cell);
        return card;
    }

    private Button outputChoice(LinearLayout row, String name, Runnable action) {
        LinearLayout card = outputCard(row);
        card.addView(label(name, 12, MUTED));
        Button choice = button("");
        choice.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        choice.setOnClickListener(view -> action.run());
        card.setOnClickListener(view -> { if (choice.isEnabled()) choice.performClick(); });
        card.setFocusable(false);
        card.addView(choice, new LinearLayout.LayoutParams(-1, 0, 1));
        return choice;
    }

    private void outputFader(LinearLayout card, String name, int initial, SliderChange change) {
        card.addView(label(name, 12, MUTED));
        TextView value = label(initial + "%", 17, INK);
        card.addView(value);
        SliderChange apply = n -> {
            change.update(n);
            setText(value, n + "%");
            scheduleWorkingSession();
        };
        SeekBar level = slider(100, apply, this::rememberUndo, null);
        Runnable reset = () -> {
            if (level.getProgress() == 100) return;
            rememberUndo();
            apply.update(100);
            level.setProgress(100);
        };
        BoxTouch.bind(card, reset, level);
        if (name.equals("BANK LEVEL")) {
            outputBankSlider = level;
            outputBankValue = value;
        } else if (MAIN_LEVEL_LABEL.equals(name)) {
            outputMainSlider = level;
            outputMainValue = value;
        }
        level.setContentDescription(name);
        level.setProgress(initial);
        card.addView(level, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private static String trimDb(int db) { return (db > 0 ? "+" : "") + db + " dB"; }

    private void refreshAudioOutput() {
        refreshHighPass();
        if (audioStatus == null || outputTrimSlider == null) return;
        String pending = percussionAudio.bufferChangePending() ? "  ·  RESTART TO APPLY" : "";
        setText(audioStatus, percussionAudio.status() + pending);
        audioRestart.setEnabled(percussionAudio.canRestart());
        setText(outputBuffer, percussionAudio.buffer().name());
        RoutOutputTrim trim = percussionAudio.outputTrim;
        outputJack.setEnabled(trim.selectable());
        setText(outputJack, trim.available() ? trim.preset().label : "Inactive");
        outputTrimSlider.setEnabled(trim.available());
        outputTrimSlider.setProgress(trim.effectiveDb() - RoutOutputTrim.MIN_DB);
        setText(outputTrimValue, trimDb(trim.effectiveDb()));
    }

    private String nodeAddress(int pad) {
        return RoutPercussion.bankName(activeBank) + ":" + RoutPercussion.nodeName(pad);
    }

    private String pathAddress(int lane) {
        return RoutPercussion.bankName(activeBank) + ":" + RoutPercussion.pathName(lane);
    }

    private LinearLayout makeUpperPanel(String title, Runnable back) {
        return makeUpperPanel(title, "Back", back);
    }

    private LinearLayout makeUpperPanel(String title, String backLabel, Runnable back) {
        return makeUpperPanel(title, backLabel, back, false);
    }

    private LinearLayout makeUpperPanel(String title, String backLabel, Runnable back, boolean clipsInHeader) {
        return makeUpperPanel(title, backLabel, back, clipsInHeader, true);
    }

    private LinearLayout makeUpperPanel(String title, String backLabel, Runnable back,
                                        boolean clipsInHeader, boolean releaseSurface) {
        closeUpperPanel();
        if (releaseSurface) surface.cancelTouches(SystemClock.uptimeMillis());
        LinearLayout panel = controlPanel(LinearLayout.VERTICAL);
        panel.setPadding(dp(18), dp(8), dp(18), dp(8));
        panel.setBackgroundColor(PanelStyle.BACK);
        panel.setClickable(true);
        addEditorHeader(panel, title, backLabel, back, clipsInHeader);
        upperPanel = panel;
        upperSurfaces.addView(panel, new FrameLayout.LayoutParams(-1, -1));
        refreshModReminder();
        return panel;
    }

    void addEditorHeader(LinearLayout panel, String title, Runnable back) {
        addEditorHeader(panel, title, "Back", back, false);
    }

    void addClipEditorHeader(LinearLayout panel, String title, Runnable back) {
        addEditorHeader(panel, title, "Back", back, true);
    }

    private void addEditorHeader(LinearLayout panel, String title, String backLabel, Runnable back, boolean clipsInHeader) {
        LinearLayout header = PanelStyle.editorHeader(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = label(title, 17, INK);
        name.setSingleLine();
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(name, new LinearLayout.LayoutParams(0, -2, 4));
        if (clipsInHeader) {
            clipStopButton = action(header, "Stop Clip Rec", this::finishParameterRecording);
            clipBackButton = action(header, "Control Clip", this::showParameterClips);
            PanelStyle.menuButton(clipStopButton, thorBuild(), true);
            PanelStyle.menuButton(clipBackButton, thorBuild(), false);
            refreshParameterClipButtons();
        }
        Button close = action(header, backLabel, back);
        PanelStyle.menuButton(close, thorBuild(), false);
        panel.addView(header, new LinearLayout.LayoutParams(-1, -2));
        addPanelRule(panel);
    }

    void closeUpperPanel() {
        cancelDjFollow();
        if (upperPanel == null) return;
        modPatch = null;
        if (sliceEditor != null) {
            sliceEditor.stopPreview();
            sliceEditor = null;
        }
        clipBackButton = clipStopButton = clipRewindButton = null;
        controlClipTimeline = null;
        sampleNodePanel = null;
        sampleSoundPanel = null;
        activeBankFader = null;
        outputMainSlider = null;
        outputMainValue = null;
        outputBankSlider = null;
        outputBankValue = null;
        if (bankMeters != null) {
            Arrays.fill(bankMixFaders, null);
            Arrays.fill(bankMuteButtons, null);
            Arrays.fill(groupMuteButtons, null);
            crossEnable = null;
            bankMeters = null;
            groupAssignments = null;
            handler.removeCallbacks(meterUpdate);
            percussionAudio.enableBankMeters(false);
        }
        if (mixerNavigation != null) {
            if (mixerPage != null) mixerFocus.put(mixerPage, mixerNavigation.position());
            Arrays.fill(mixerStripTitles, null);
            mixerNavigation.clearIndicator();
            mixerNavigation.clear();
            mixerNavigation = null;
        }
        mixerPage = null;
        insertStrip = -1;
        editorInserts = null;
        displayedInsert = null;
        mixerBank = -1;
        followedMixer = false;
        if (soundPanelOpen()) stopSoundPreview();
        if (drumEditor != null) {
            if (drumEditor.melodic()) {
                synthEditPage = drumEditor.page();
                synthTonePage = drumEditor.tonePage();
            } else {
                drumEditPage = drumEditor.page();
                drumTonePage = drumEditor.tonePage();
            }
        }
        soundBrowser = null;
        drumEditor = null;
        upperSurfaces.removeView(upperPanel);
        upperPanel = null;
        editingBus = null;
        editingSynthEffect = null;
        fxEditor = null;
        highPassPlot = null;
        highPassProfile = null;
        if (editingOutput && controller != null) controller.clearFocus();
        editingTempo = editingOutput = false;
        percLinkBack = null;
        if (setupOutput != null) setText(setupOutput, "Output");
        outputTrimSlider = null;
        outputTrimValue = null;
        audioStatus = null;
        audioRestart = null;
        outputJack = outputBuffer = null;
        refreshPercTabs();
        if (chainOverlay && controller != null) controller.clearFocus();
        chainOverlay = false;
        chainEditorVisible = false;
        chainBack = null;
        chainLibraryButtons.clear();
        chainStatus = null;
        chainPlay = chainPause = chainStop = chainLoop = chainRewind = chainStopAndExit = null;
        refreshHistoryButtons();
        refreshModReminder();
        invalidateSurface();
    }

    void refreshSoundModulation(RoutDrumEditor editor) {
        editor.showModulation(activeBank, modulationMixer);
    }

    private void showDrumEditor() {
        if (engine.sampleMode()) showSampleNode(samplePage);
        else showSoundEditor(false);
    }

    private void showSynthEditor() { showSoundEditor(true); }

    private void showSoundEditor(boolean melodic) {
        if (melodic && engine.synth.sampleVoice(soundSlot())) {
            showSampleNode(samplePage);
            return;
        }
        closeUpperPanel();
        surface.cancelTouches(SystemClock.uptimeMillis());
        controllerSticks(0, 0, 0);
        if (controller != null) controller.clearFocus();
        int slot = melodic ? Math.max(0, selection) : mixerPad();
        String address = melodic ? pathAddress(slot) : nodeAddress(slot);
        drumEditor = new RoutDrumEditor(this, melodic ? null : engine.percussion, melodic ? engine.synth : null,
                slot, address, melodic ? synthEditPage : drumEditPage, melodic ? synthTonePage : drumTonePage);
        upperPanel = drumEditor;
        upperSurfaces.addView(drumEditor, new FrameLayout.LayoutParams(-1, -1));
        drumEditor.requestFocus();
        drumEditor.refreshClip(SystemClock.uptimeMillis());
    }

    private RoutDrumPatch patchAt(int pad) { return engine.percussion.patches[pad]; }

    void chooseDrumField(String address, RoutDrumPatch.Parameter parameter, int value, SliderChange selected) {
        chooseParameter(address, parameter.label, parameter.choices, value, selected);
    }

    void chooseParameter(String address, String title, String[] choices, int value, SliderChange selected) {
        View editor = upperPanel;
        menu().setTitle(address + "  /  " + title)
                .setSingleChoiceItems(choices, value, (dialog, choice) -> {
                    if (upperPanel == editor) selected.update(choice);
                }).setNegativeButton("Cancel", null).show();
    }

    private void addUpperSlider(LinearLayout panel, String name, int min, int max, int initial, int defaultValue,
                                java.util.function.IntFunction<String> format, SliderChange change) {
        addUpperSlider(panel, name, min, max, initial, defaultValue, format, change, true);
    }

    private void addUpperSlider(LinearLayout panel, String name, int min, int max, int initial, int defaultValue,
                                java.util.function.IntFunction<String> format, SliderChange change, boolean sessionEdit) {
        LinearLayout row = controlPanel(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(PanelStyle.menuSurface(this, PanelStyle.PANEL, PanelStyle.LINE));
        java.util.function.IntFunction<String> caption = value -> name + "  " + format.apply(value).replace(' ', '\u00a0');
        TextView label = label(caption.apply(initial), 13, INK);
        label.setPaddingRelative(dp(8), 0, dp(8), 0);
        row.addView(label, new LinearLayout.LayoutParams(dp(140), -2));
        SliderChange apply = progress -> {
            int value = min + progress;
            change.update(value);
            if (sessionEdit) scheduleWorkingSession();
            setText(label, caption.apply(value));
        };
        SeekBar slider = slider(max - min, apply, sessionEdit ? this::rememberUndo : null, null);
        BoxTouch.bind(row, () -> {
            int next = Math.min(max, Math.max(min, defaultValue)) - min;
            if (slider.getProgress() == next) return;
            if (sessionEdit) rememberUndo();
            apply.update(next);
            slider.setProgress(next);
        }, slider);
        slider.setProgress(initial - min);
        slider.setContentDescription(name);
        row.addView(slider, new LinearLayout.LayoutParams(0, dp(44), 1));
        addPanelBelow(panel, row, -1);
    }

    private void openDrumPresets() {
        if (engine.sampleMode()) showSampleSounds();
        else openSoundPresets(false, null);
    }

    private void openSoundPresets(boolean melodic, RoutDrumPresets.Preset saved) {
        closeUpperPanel();
        surface.cancelTouches(SystemClock.uptimeMillis());
        controllerSticks(0, 0, 0);
        if (controller != null) controller.clearFocus();

        int slot = melodic ? Math.max(0, selection) : mixerPad();
        String address = melodic ? pathAddress(slot) : nodeAddress(slot);
        RoutDrumPatch patch = melodic ? engine.synth.patches[slot] : patchAt(slot);
        boolean auto = getPreferences(MODE_PRIVATE).getBoolean(soundBrowserPreference(melodic), false);
        soundBrowser = new RoutSoundBrowser(this, address, slot, patch, auto, melodic);
        upperPanel = soundBrowser;
        upperSurfaces.addView(soundBrowser, new FrameLayout.LayoutParams(-1, -1));
        soundBrowser.requestFocus();
        List<RoutDrumPresets.Preset> presets = melodic ? savedSynthPresets : savedDrumPresets;
        if (presets == null) {
            soundBrowser.setUserPresets(Collections.emptyList(), true);
            loadSoundLibrary(melodic);
        } else {
            soundBrowser.setUserPresets(presets, false);
        }
        if (saved != null) soundBrowser.selectSaved(saved);
        soundBrowser.startPreview();
    }

    private void loadSoundLibrary(boolean melodic) {
        if (melodic ? readingSynthPresets : readingDrumPresets) return;
        if (melodic) readingSynthPresets = true;
        else readingDrumPresets = true;
        SCENE_FILES.execute(() -> {
            List<RoutDrumPresets.Preset> presets = null;
            try {
                presets = readUserSoundPresets(melodic);
            } catch (IOException | RuntimeException error) {
                Log.w(TAG, "Could not read user sound presets", error);
            }
            List<RoutDrumPresets.Preset> loaded = presets;
            handler.post(() -> {
                if (melodic) readingSynthPresets = false;
                else readingDrumPresets = false;
                if (isDestroyed() || isFinishing()) return;
                if (melodic) savedSynthPresets = loaded;
                else savedDrumPresets = loaded;
                if (soundBrowser != null && soundBrowser.melodic() == melodic) {
                    soundBrowser.setUserPresets(loaded == null ? Collections.emptyList() : loaded, false);
                    if (loaded == null) toast("Could not read user sound presets");
                }
            });
        });
    }

    private boolean soundPanelOpen() { return soundBrowser != null || drumEditor != null; }

    boolean controllerEditorOpen() {
        return !bankPickerVisible && (soundPanelOpen() || sampleNodePanel != null || fxEditor != null);
    }
    boolean soundBrowserHelpers() { return showHelpers; }

    boolean soundPanelKey(KeyEvent event) {
        if (activeThorPage == THOR_SCENES && !bankPickerVisible
                && (event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_L1
                || event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_R1)) return false;
        if (bankPickerVisible) return false;
        if (soundBrowser != null) return soundBrowser.key(event);
        if (drumEditor != null) return drumEditor.key(event);
        if (sampleNodePanel != null) return sampleNodePanel.key(event);
        return fxEditor != null && fxEditor.key(event);
    }

    void moveSoundPanel(int dx, int dy) {
        if (soundBrowser != null) soundBrowser.move(dx, dy);
        else if (drumEditor != null) drumEditor.move(dx, dy);
        else if (sampleNodePanel != null) sampleNodePanel.move(dx, dy);
        else if (fxEditor != null) fxEditor.move(dx, dy);
    }

    private static String soundBrowserPreference(boolean melodic) {
        return melodic ? "synthBrowserAuto" : "drumBrowserAuto";
    }

    void setSoundBrowserAuto(boolean enabled, boolean melodic) {
        getPreferences(MODE_PRIVATE).edit().putBoolean(soundBrowserPreference(melodic), enabled).apply();
        if (!enabled) stopSoundPreview();
    }

    void previewDrumPatch(RoutDrumPatch patch) {
        percussionAudio.open(getSystemService(AudioManager.class));
        percussionAudio.preview(patch);
    }

    void previewSynthPatch(RoutDrumPatch patch, int category) {
        percussionAudio.open(getSystemService(AudioManager.class));
        handler.removeCallbacks(releaseSynthAudition);
        percussionAudio.previewSynth(patch, (category == 0 ? 36 : 60) + engine.synth.root);
        handler.postDelayed(releaseSynthAudition, RoutSynthPresets.AUDITION_MS);
    }

    void stopSoundPreview() {
        if (samplePreview != null) { samplePreview.released = true; samplePreview = null; }
        percussionAudio.preview(null);
        handler.removeCallbacks(releaseSynthAudition);
        releaseSynthAudition.run();
    }

    void loadDrumBrowser(int pad, RoutDrumPatch patch) {
        closeUpperPanel();
        if (patch == patchAt(pad)) return;
        rememberUndo();
        engine.percussion.patches[pad] = patch;
        refreshPercussionPanel();
    }

    void loadMediumBank(RoutDrumPatch patch) {
        closeUpperPanel();
        rememberUndo();
        Arrays.fill(engine.percussion.patches, patch);
        engine.percussion.mediumLinked = true;
        scheduleWorkingSession();
        refreshPercussionPanel();
    }

    RoutSampler.Engine assignedSampleVoice(int path) {
        return engine.synthMode() && engine.synth.sampleVoice(path) ? engine.synth.sampleKit.sampler.engine(path) : null;
    }

    String sampleSourceName(int path) {
        RoutSampler.Source source = engine.synth.sampleKit == null ? null : engine.synth.sampleKit.sampler.source(path);
        return source == null ? "Load a WAV after choosing the voice" : source.name;
    }

    private GestureEngine sampleCandidate(int path, RoutSampler.Engine family, RoutSampleStarts start) {
        GestureEngine preview = new GestureEngine(activeBank);
        preview.synth = engine.synth.copy();
        preview.synth.assignSample(path, family);
        if (start != null) start.apply(preview.synth.sampleKit.sampler, path, preview.clips, SystemClock.uptimeMillis());
        return preview;
    }

    void copySampleCandidate(int path, RoutSampler.Engine family, RoutSampleStarts start) {
        copySoundTo(new RoutClipboard.Sound(pathAddress(path), sampleCandidate(path, family, start), path));
    }

    void previewSampleCandidate(int path, RoutSampler.Engine family, RoutSampleStarts start) {
        stopSoundPreview();
        if (engine.synth.sampleKit == null || engine.synth.sampleKit.sampler.source(path) == null) return;
        GestureEngine preview = sampleCandidate(path, family, start);
        RoutPercussion kit = preview.synth.sampleKit;
        kit.mix[path].bank = -1;
        kit.mix[path].route = RoutPercussion.Route.PREVIEW;
        percussionAudio.open(getSystemService(AudioManager.class));
        auditionHeldSample(kit, path, preview.clips);
    }

    void loadSampleVoice(int path, RoutSampler.Engine family, RoutSampleStarts start) {
        rememberUndo();
        engine.synth.assignSample(path, family);
        long now = SystemClock.uptimeMillis();
        if (start != null) start.apply(engine.synth.sampleKit.sampler, path, engine.clips, now);
        updateAfterLoopEdit(now);
        showSampleSounds();
    }

    void loadSynthBrowser(int path, RoutDrumPresets.Preset preset) {
        closeUpperPanel();
        if (preset == null && !engine.synth.sampleVoice(path)) return;
        rememberUndo();
        engine.synth.clearSample(path);
        if (preset != null) {
            engine.synth.patches[path] = preset.patch;
            engine.synth.soundNames[path] = preset.name;
        }
        scheduleWorkingSession();
        refreshSynthPage();
        updateSynthOutput(activeBank);
        nextFrame();
    }

    private AtomicFile userSoundFile(boolean melodic) {
        return new AtomicFile(new File(getFilesDir(), melodic ? "synth-presets.bin" : "drum-presets.bin"));
    }

    private List<RoutDrumPresets.Preset> readUserSoundPresets(boolean melodic) throws IOException {
        AtomicFile file = userSoundFile(melodic);
        try (DataInputStream in = new DataInputStream(file.openRead())) {
            return RoutDrumPresets.read(in, melodic);
        } catch (FileNotFoundException error) {
            if (file.getBaseFile().exists()) throw error;
            return Collections.emptyList();
        }
    }

    void nameSoundPreset(RoutDrumPatch patch, boolean melodic) {
        View sourcePanel = upperPanel;
        String category = melodic ? RoutSynthPresets.CATEGORIES[patch.sound] : RoutPercussion.SOUNDS[patch.sound].label;
        String proposed = category + " " + patch.engine.label;
        nameItem(melodic ? "Save synth preset" : "Save drum preset", proposed,
                "Preset name", RoutDrumPresets.MAX_NAME, null, name -> {
            RoutDrumPresets.Preset preset = new RoutDrumPresets.Preset(name, patch);
            runSceneWork("Could not save sound preset", () -> {
                List<RoutDrumPresets.Preset> presets = new ArrayList<>(readUserSoundPresets(melodic));
                for (RoutDrumPresets.Preset entry : presets) {
                    if (entry.name.equalsIgnoreCase(name)) return null;
                }
                presets.add(preset);
                AtomicFile file = userSoundFile(melodic);
                FileOutputStream stream = file.startWrite();
                try {
                    RoutDrumPresets.write(new DataOutputStream(stream), presets, melodic);
                    file.finishWrite(stream);
                } catch (IOException | RuntimeException error) {
                    file.failWrite(stream);
                    throw error;
                }
                return presets;
            }, presets -> {
                if (presets == null) {
                    toast("A user preset already has that name");
                    return;
                }
                if (melodic) savedSynthPresets = presets;
                else savedDrumPresets = presets;
                if (drumEditor != null && upperPanel == sourcePanel) openSoundPresets(melodic, preset);
            });
        });
    }

    private String laneTimingLabel(GestureEngine.Lane lane) {
        return engine.laneUsesPercLink(lane) ? "PERC LINK" : RoutPercussion.GRIDS[engine.laneGrid(lane)];
    }

    private void showLaneTiming(GestureEngine.Lane lane) {
        closeUpperPanel();
        surface.cancelTouches(SystemClock.uptimeMillis());
        GestureEngine bank = engine;
        String[] choices = RoutPercussion.GRIDS;
        int checked = bank.laneGrid(lane);
        if (bank.synthMode()) {
            int linkOption = choices.length;
            choices = Arrays.copyOf(choices, linkOption + 1);
            choices[linkOption] = "PERC LINK";
            if (bank.laneUsesPercLink(lane)) {
                checked = linkOption;
                choices[linkOption] += "  ·  " + linkAddress(bank.synth.links[lane.index].source);
            }
        }
        menu().setTitle(pathAddress(lane.index) + (bank.synthMode() ? "  /  TIMING" : "  /  GRID"))
                .setSingleChoiceItems(choices, checked, (dialog, option) -> {
                    if (engine != bank) return;
                    if (option == RoutPercussion.GRIDS.length) showPercLink(lane.index, false);
                    else selectTimingGrid(lane, option);
                }).setNegativeButton("Cancel", null).show();
    }

    private void selectTimingGrid(GestureEngine.Lane lane, int option) {
        if (!engine.laneUsesPercLink(lane) && engine.laneGrid(lane) == option) return;
        rememberUndo();
        long now = SystemClock.uptimeMillis();
        engine.selectLaneGrid(lane, option, now);
        updateAfterLoopEdit(now);
    }

    private void showNoteTempo() {
        LinearLayout panel = makeUpperPanel("TEMPO  /  BANK " + RoutPercussion.bankName(activeBank),
                this::closeUpperPanel);
        editingTempo = true;
        addUpperSlider(panel, "GLOBAL BPM", RoutPercussion.MIN_BPM, RoutPercussion.MAX_BPM, tempoClock.bpm,
                RoutPercussion.DEFAULT_BPM, Integer::toString, this::changeGlobalTempo);
        LinearLayout rows = upperList(panel);
        for (GestureEngine.Lane lane : engine.lanes) {
            LinearLayout row = controlPanel(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            String address = pathAddress(lane.index);
            boolean linked = engine.laneUsesPercLink(lane);
            Button timing = engine.synthMode() ? button(address + " · " + (linked
                    ? linkAddress(engine.synth.links[lane.index].source) : "PERC LINK")) : null;
            if (timing != null) {
                timing.setContentDescription(address + " PERC LINK");
                PanelStyle.tab(timing, linked, PanelStyle.ACCENT);
                timing.setOnClickListener(view -> showPercLink(lane.index, true));
                row.addView(timing, new LinearLayout.LayoutParams(dp(115), dp(42)));
            } else row.addView(label(address, 13, INK), new LinearLayout.LayoutParams(dp(72), -2));
            LinearLayout grid = new LinearLayout(this);
            row.addView(grid, new LinearLayout.LayoutParams(0, -2, 3));
            TextView rate = label(tempoRateLabel(lane), 13, INK);
            LinearLayout.LayoutParams number = new LinearLayout.LayoutParams(dp(100), -2);
            number.leftMargin = dp(20);
            row.addView(rate, number);
            SliderChange setRate = progress -> {
                changeTransport(lane, RoutPercussion.RATES[progress], lane.direction, lane.retrigger);
                setText(rate, tempoRateLabel(lane));
            };
            SeekBar multiplier = slider(RoutPercussion.RATES.length - 1, setRate, this::rememberUndo, null);
            Runnable resetRate = () -> {
                if (!multiplier.isEnabled() || lane.speed == 1f) return;
                rememberUndo();
                int unity = RoutPercussion.rateIndex(1f);
                setRate.update(unity);
                multiplier.setProgress(unity);
            };
            BoxTouch.bind(rate, resetRate, multiplier);
            multiplier.setProgress(RoutPercussion.rateIndex(lane.speed));
            multiplier.setEnabled(!linked && lane.duration > 0);
            multiplier.setContentDescription(address + " playback rate");
            row.addView(multiplier, new LinearLayout.LayoutParams(0, dp(42), 1.2f));
            Button[] gridOptions = new Button[RoutPercussion.GRIDS.length];
            for (int i = 0; i < gridOptions.length; i++) {
                int option = i;
                Button button = action(grid, RoutPercussion.GRIDS[i], () -> {
                    selectTimingGrid(lane, option);
                    if (timing != null) {
                        setText(timing, address + " · PERC LINK");
                        PanelStyle.tab(timing, false, PanelStyle.ACCENT);
                    }
                    multiplier.setEnabled(lane.duration > 0);
                    setText(rate, tempoRateLabel(lane));
                    for (int g = 0; g < gridOptions.length; g++) {
                        PanelStyle.tab(gridOptions[g], g == option, PanelStyle.ACCENT);
                    }
                });
                button.setContentDescription(address + " grid " + RoutPercussion.GRIDS[i]);
                PanelStyle.tab(button, !linked && i == engine.laneGrid(lane), PanelStyle.ACCENT);
                gridOptions[i] = button;
            }
            rows.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        refreshPercTabs();
    }

    private static String linkAddress(int source) {
        return RoutPercussion.bankName(source / GestureEngine.LANES) + ":P" + (source % GestureEngine.LANES + 1);
    }

    private void showPercLink(int path, boolean fromTempo) {
        selection = path;
        GestureEngine bank = engine;
        RoutSynth synth = bank.synth;
        RoutPercLink link = synth.links[path];
        Runnable back = fromTempo ? this::showNoteTempo : this::closeUpperPanel;
        LinearLayout panel = makeUpperPanel("PERC LINK  /  " + pathAddress(path), back);
        percLinkBack = back;
        editingTempo = fromTempo;
        refreshEditor();
        java.util.function.Consumer<RoutPercLink> apply = value -> {
            if (!synth.links[path].same(value)) {
                rememberUndo();
                synth.links[path] = value;
                long now = SystemClock.uptimeMillis();
                bank.updatePlayback(bank.lanes[path], now);
                updateAfterLoopEdit(now);
            }
            showPercLink(path, fromTempo);
        };
        LinearLayout sourceRow = controlPanel(LinearLayout.HORIZONTAL);
        panel.addView(sourceRow);
        action(sourceRow, "SOURCE   " + (link.source < 0 ? "OFF" : linkAddress(link.source)), () -> {
            ArrayList<String> labels = new ArrayList<>();
            ArrayList<Integer> sources = new ArrayList<>();
            labels.add("OFF · Use path timing");
            sources.add(-1);
            for (int b = 0; b < banks.length; b++) {
                GestureEngine other = banks[b];
                if (other == bank || !other.percussionMode() || other.sampleMode() || other.synthMode()) continue;
                for (GestureEngine.Lane ref : other.lanes) {
                    if (ref.duration <= 0) continue;
                    int id = b * GestureEngine.LANES + ref.index;
                    sources.add(id);
                    labels.add(linkAddress(id) + (ref.playing ? "" : "   · paused"));
                }
            }
            if (sources.size() == 1 && link.source < 0) {
                menu().setTitle("PERC LINK source").setMessage("Record a path in a PERC bank first.")
                        .setPositiveButton("OK", null).show();
                return;
            }
            chooseParameter(pathAddress(path), "PERC source", labels.toArray(new String[0]),
                    sources.indexOf(link.source), i -> apply.accept(sources.get(i) < 0 ? RoutPercLink.OFF
                            : new RoutPercLink(sources.get(i), link.cycles, link.node, synth.links[path].pull)));
        });
        if (link.source >= 0) {
            LinearLayout options = controlPanel(LinearLayout.HORIZONTAL);
            panel.addView(options);
            action(options, "CYCLES   " + link.cycles, () -> choosePercCycles(path, link.cycles,
                    cycles -> apply.accept(new RoutPercLink(link.source, cycles, link.node, synth.links[path].pull))));
            String[] nodes = {"Path strikes", "Node 1", "Node 2", "Node 3", "Node 4", "Node 5", "Node 6"};
            action(options, "STRIKES   " + nodes[link.node + 1], () -> chooseParameter(pathAddress(path), "Pull toward",
                    nodes, link.node + 1, i -> apply.accept(new RoutPercLink(link.source, link.cycles, i - 1, synth.links[path].pull))));
            addUpperSlider(panel, "PULL", 0, 100, link.pull, 50, value -> value + "%", value -> {
                RoutPercLink current = synth.links[path];
                if (current.pull != value) synth.links[path] = new RoutPercLink(current.source, current.cycles, current.node, value);
                nextFrame();
            });
            panel.addView(label("0% follows phrase length alone. Raise Pull to follow nearby drum hits.", 14, MUTED));
        } else panel.addView(label("Choose a recorded PERC path to follow its phrase.", 14, MUTED));
        refreshPercTabs();
    }

    private void choosePercCycles(int path, int current, SliderChange select) {
        View editor = upperPanel;
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        RoutDialog dialog = menu().setTitle(pathAddress(path) + "  /  REFERENCE CYCLES")
                .setView(grid).setNegativeButton("Cancel", null).create();
        Button selected = null;
        for (int first = 1; first <= RoutPercLink.MAX_CYCLES; first += 8) {
            LinearLayout row = new LinearLayout(this);
            grid.addView(row);
            for (int n = first; n < first + 8 && n <= RoutPercLink.MAX_CYCLES; n++) {
                int cycles = n;
                Button choice = button(Integer.toString(cycles));
                PanelStyle.tab(choice, cycles == current, PanelStyle.ACCENT);
                choice.setOnClickListener(view -> {
                    dialog.dismiss();
                    if (upperPanel == editor && cycles != current) select.update(cycles);
                });
                appendButton(row, choice);
                if (cycles == current) selected = choice;
            }
        }
        dialog.show();
        if (selected != null && !grid.isInTouchMode()) selected.requestFocus();
    }

    private String tempoRateLabel(GestureEngine.Lane lane) {
        if (engine.laneUsesPercLink(lane)) return "PERC ×" + engine.synth.links[lane.index].cycles;
        int rate = RoutPercussion.rateIndex(lane.speed);
        String displayed = lane.speed == RoutPercussion.RATES[rate]
                ? RoutPercussion.RATE_LABELS[rate] : String.format(Locale.US, "%.2f", lane.speed);
        return "RATE " + displayed + "×";
    }

    private void changeGlobalTempo(int bpm) {
        if (bpm == tempoClock.bpm) return;
        setGlobalTempoClock(bpm, SystemClock.uptimeMillis());
        updatePercussionEffects();
        getPreferences(MODE_PRIVATE).edit().putInt("globalBpm", bpm).apply();
        refreshTempoTabs();
        refreshPercussionPanel();
        refreshEditor();
        nextFrame();
    }

    private void setGlobalTempoClock(int bpm, long now) {
        for (int i = 0; i < banks.length; i++) {
            if (banks[i].noteMode()) banks[i].prepareTempoChange(now, strikeSinks[i]);
        }
        tempoClock.setTempo(bpm, now);
        updateMidiClockGrid();
        for (GestureEngine bank : banks) if (bank.noteMode()) bank.updateAfterTempoChange(now);
    }

    private void updateMidiClockGrid() {
        // ROUT's bank clock is in uptime milliseconds; MIDI timestamps use monotonic nanoseconds.
        long now = SystemClock.uptimeMillis();
        long beatZero = System.nanoTime() + Math.round((tempoClock.time(0) - now) * 1_000_000d);
        clockOut.grid(tempoClock.bpm, beatZero);
    }

    private boolean padControls() {
        return engine.percussionMode() && activeThorPage == THOR_PERC && fieldMode() && movingPercussionNodes;
    }

    private void refreshPercussionPanel() {
        if (percTempo == null) return;
        refreshBankPicker();
        showMidiConnection();
        refreshUsbMidiButton();
        if (!engine.percussionMode()) return;
        RoutPercussion kit = engine.percussion;
        refreshPercTabs();
        setText(percOutput, "OUTPUT " + kit.bankLevel + "%");
        percNodes.setVisibility(percPage == PercPage.SOUND ? View.VISIBLE : View.GONE);
        percSoundControls.setVisibility(percPage == PercPage.SOUND ? View.VISIBLE : View.GONE);
        percEffectControls.setVisibility(percPage == PercPage.FX ? View.VISIBLE : View.GONE);
        setText(percEdit, "Edit " + RoutPercussion.nodeName(mixerPad()));
        refreshParameterClipButtons();
        refreshCellActions(movePercussionNodes, percEdit, percBrowse, movingPercussionNodes);
        for (int i = 0; i < mixerNodes.length; i++) {
            setText(mixerNodes[i], RoutPercussion.nodeName(i));
            mixerNodes[i].setContentDescription(nodeAddress(i) + " " + kit.nodeSound(i));
            PanelStyle.tab(mixerNodes[i], mixerPad() == i, PanelStyle.ACCENT);
        }
    }

    private void showSampleSounds() {
        RoutPercussion kit = currentSampleKit();
        if (kit == null) return;
        RoutSampler sampler = kit.sampler;
        int node = soundSlot();
        LinearLayout panel = makeUpperPanel(instrumentName(engine) + "  /  " + (engine.synthMode() ? sampler.engine(node).label : "BROWSE SOUNDS") + "  /  " + sampleAddress(node), this::closeUpperPanel);
        sampleSoundPanel = panel;
        LinearLayout engines = controlPanel(LinearLayout.HORIZONTAL);
        if (engine.synthMode()) {
            action(engines, "Browse sounds", () -> openSoundPresets(true, null));
        } else for (RoutSampler.Engine type : RoutSampler.Engine.values()) {
            if (type.strikeEngine() && type != sampler.engine(node)) continue;
            Button button = action(engines, type.label, () -> {
                if (sampler.engine(node) == type) return;
                rememberUndo();
                sampler.setEngine(node, type);
                updateAfterLoopEdit(SystemClock.uptimeMillis());
                showSampleSounds();
            });
            PanelStyle.tab(button, sampler.engine(node) == type, PanelStyle.ACCENT);
        }
        addPanelBelow(panel, engines, -1);
        RoutSampler.Source source = sampler.source(node);
        TextView file = label(source == null ? "No WAV loaded" : (sampler.hasNodeSource(node) ? (sampler.cells ? "Path WAV  ·  " : "Node WAV  ·  ") : "Bank WAV  ·  ")
                + source.name, 13, INK);
        file.setSingleLine();
        file.setEllipsize(android.text.TextUtils.TruncateAt.END);
        addPanelBelow(panel, file, -1);
        LinearLayout files = controlPanel(LinearLayout.HORIZONTAL);
        action(files, sampler.cells ? "Load Path WAV" : "Load Node WAV", () -> chooseSampleWav(node));
        action(files, "Load Bank WAV", () -> chooseSampleWav(RoutSampler.BANK_SOURCE));
        action(files, "Use Bank WAV", () -> {
            rememberUndo();
            sampler.setSource(node, null);
            updateAfterLoopEdit(SystemClock.uptimeMillis());
            showSampleSounds();
        }).setEnabled(sampler.hasNodeSource(node));
        addPanelBelow(panel, files, -1);
        LinearLayout actions = controlPanel(LinearLayout.HORIZONTAL);
        action(actions, "Audition", () -> auditionSampleNode(kit, node)).setEnabled(source != null);
        action(actions, "Copy to…", () -> copyAssignedSound(node));
        if (sampler.engine(node).strikeEngine()) {
            action(actions, "Factory Sounds", () -> {
                RoutSampleStarts[] sounds = RoutSampleStarts.forEngine(sampler.engine(node));
                String[] names = new String[sounds.length];
                for (int i = 0; i < names.length; i++) names[i] = sounds[i].name;
                menu().setTitle(sampler.engine(node).label + "  /  " + sampleAddress(node)).setItems(names, (d, i) -> {
                    if (upperPanel != panel || currentSampleKit() != kit) return;
                    rememberUndo();
                    long now = SystemClock.uptimeMillis();
                    sounds[i].apply(sampler, node, engine.clips, now);
                    updateAfterLoopEdit(now);
                    showSampleNode(SamplePage.PROCESS);
                }).setNegativeButton("Cancel", null).show();
            });
        }
        action(actions, "User Presets", () -> browseSamplePresets(kit, node, panel));
        action(actions, "Edit " + (sampler.cells ? RoutPercussion.pathName(node) : RoutPercussion.nodeName(node)), () -> showSampleNode(samplePage));
        addPanelBelow(panel, actions, -1);
    }

    private void saveSamplePreset(RoutSampler sampler, int node) {
        RoutSampler.Preset preset = sampler.preset(node);
        nameItem("Save sample preset", sampleAddress(node) + " " + preset.engine.label,
                "Preset name", RoutDrumPresets.MAX_NAME, null,
                name -> runSceneWork("Could not save sample preset", () -> scenes.saveSamplePreset(name, preset),
                        entry -> toast("Saved preset " + entry.name)));
    }

    private void browseSamplePresets(RoutPercussion kit, int node, View panel) {
        runSceneWork("Could not read sample presets", scenes::listSamplePresets, presets -> {
            if (upperPanel != panel) return;
            if (presets.isEmpty()) {
                toast("No saved sample presets");
                return;
            }
            String[] names = new String[presets.size()];
            for (int i = 0; i < names.length; i++) names[i] = presets.get(i).name;
            menu().setTitle("Sample presets  /  " + sampleAddress(node))
                    .setItems(names, (dialog, choice) -> {
                        RoutSceneLibrary.Entry entry = presets.get(choice);
                        runSceneWork("Could not load sample preset", () -> scenes.readSamplePreset(entry), preset -> {
                            if (upperPanel != panel || currentSampleKit() != kit) return;
                            if (kit.sampler.synthParameters && preset.engine == RoutSampler.Engine.GRAINS
                                    && kit.sampler.engine(node) != RoutSampler.Engine.GRAINS) {
                                toast("Grains presets belong to legacy Grains paths");
                                return;
                            }
                            if (kit.sampler.synthParameters && !preset.engine.strikeEngine()) {
                                toast("Use a SAMPLE bank for this preset");
                                return;
                            }
                            if (!kit.sampler.synthParameters && preset.engine.strikeEngine()) {
                                toast("Choose a SYNTH path for this preset");
                                return;
                            }
                            rememberUndo();
                            kit.sampler.loadPreset(node, preset);
                            updateAfterLoopEdit(SystemClock.uptimeMillis());
                            showSampleNode(samplePage);
                        });
                    }).setNegativeButton("Cancel", null).show();
        });
    }

    private void chooseSampleWav(int zone) {
        RoutPercussion kit = currentSampleKit();
        if (kit == null) return;
        SampleImport target = new SampleImport(kit, zone);
        RoutDialog.Builder chooser = menu().setTitle(zone == RoutSampler.BANK_SOURCE ? "Load bank WAV" : engine.synthMode() ? "Load path WAV" : "Load node WAV")
                .setPositiveButton("Choose file", (view, which) -> openSampleFile(target, false))
                .setNegativeButton("Choose folder", (view, which) -> openSampleFile(target, true));
        String tree = linkedTree();
        if (tree != null) chooser.setNeutralButton("Samples", (view, which) -> openSharedSampleFolder(target, tree));
        chooser.show();
    }

    private void openSampleFile(SampleImport target, boolean folder) {
        sampleImportTarget = target;
        Intent pick = folder ? new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                : new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
        pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        openFiles(pick, RoutDocuments.DOCUMENTS, folder ? OPEN_SAMPLE_FOLDER : OPEN_SAMPLE_WAV);
    }

    private void openSharedSampleFolder(SampleImport target, String tree) {
        runSceneWork("Could not open the Samples folder", () ->
                RoutDocuments.open(getContentResolver(), Uri.parse(tree)).samples(), folder -> {
            if (folder == null) toast("Send WAVs with Web Transfer to start the Samples library");
            else showSampleFolder(target, folder, "Samples", null);
        });
    }

    private void showSampleFolder(SampleImport target, RoutDocuments folder, String label, Runnable back) {
        runSceneWork("Could not read the sample folder", folder::browseSamples, entries -> {
            if (currentSampleKit() != target.kit) return;
            RoutDialog.Builder browser = menu().setTitle(label).setPositiveButton("Close", null);
            if (back != null) browser.setNegativeButton("Up", (view, which) -> back.run());
            if (entries.isEmpty()) browser.setMessage("No WAV files or subfolders");
            else {
                String[] names = new String[entries.size()];
                for (int i = 0; i < names.length; i++) {
                    RoutDocuments.Entry entry = entries.get(i);
                    names[i] = entry.directory ? entry.name + "/" : entry.name;
                }
                browser.setItems(names, (view, selected) -> {
                    RoutDocuments.Entry entry = entries.get(selected);
                    if (entry.directory) showSampleFolder(target, folder.browse(entry), entry.name,
                            () -> showSampleFolder(target, folder, label, back));
                    else importSampleWav(target, entry.uri, entry.name);
                });
            }
            browser.show();
        });
    }

    private void importSampleWav(SampleImport target, Uri uri, String knownName) {
        if (target == null) return;
        runSceneWork("Could not load WAV. Choose a mono or stereo WAV up to 30 seconds.", () -> {
            String name = knownName;
            if (name == null) {
                name = "Sample";
                try (android.database.Cursor rows = getContentResolver().query(uri,
                        new String[] {android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                    if (rows != null && rows.moveToFirst() && !rows.isNull(0)) name = rows.getString(0);
                }
            }
            RoutSliceSample sample = scenes.sliceSamples.load(getContentResolver().openInputStream(uri));
            return new java.util.AbstractMap.SimpleImmutableEntry<>(name, sample);
        }, loaded -> {
            if (currentSampleKit() == target.kit) {
                applySampleWav(target, loaded.getKey(), loaded.getValue());
            }
        });
    }

    private String applySampleWav(SampleImport target, String sourceName, RoutSliceSample sample) {
        String name = sourceName.substring(0, Math.min(sourceName.length(), 128));
        rememberUndo();
        target.kit.sampler.load(target.zone, sample, name);
        if (sampleNodePanel != null) showSampleNode(samplePage);
        else if (sampleSoundPanel != null) showSampleSounds();
        updateAfterLoopEdit(SystemClock.uptimeMillis());
        String bank = RoutPercussion.bankName(activeBank);
        String status = name + " · Bank " + bank + (target.zone == RoutSampler.BANK_SOURCE
                ? " shared WAV" : " · " + (engine.synthMode() ? RoutPercussion.pathName(target.zone) : RoutPercussion.nodeName(target.zone)));
        toast(status);
        return status;
    }

    private String loadSharedSlice(RoutWebShare.Entry entry, int request) throws IOException {
        RoutPercussion kit = transferControl(() -> {
            if (request != webRequest || !started || currentSampleKit() == null) {
                throw new IOException("Select SAMPLE or a FORMANT or WAVESETS synth path on Thor before loading a WAV.");
            }
            if (sceneWorkPending) throw new IOException("ROUT is loading a scene or sample. Try again shortly.");
            return currentSampleKit();
        });
        RoutSliceSample sample = scenes.sliceSamples.load(entry.source.open().source);
        return transferControl(() -> {
            if (request != webRequest || !started || currentSampleKit() != kit
                    || sceneWorkPending) {
                throw new IOException("The selected bank changed while loading. Choose the Sample bank and try again.");
            }
            return applySampleWav(new SampleImport(kit, RoutSampler.BANK_SOURCE), RoutWebShare.leafName(entry.name), sample);
        });
    }

    private <T> T transferControl(Callable<T> action) throws IOException {
        FutureTask<T> task = new FutureTask<>(action);
        if (!handler.post(task)) throw new IOException("Keep ROUT open on the Thor.");
        try {
            return task.get(3, TimeUnit.SECONDS);
        } catch (ExecutionException failure) {
            if (failure.getCause() instanceof IOException) throw (IOException) failure.getCause();
            throw new IOException("Could not update the Slicer bank", failure.getCause());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("ROUT Web Transfer stopped", interrupted);
        } catch (TimeoutException timeout) {
            throw new IOException("ROUT is busy. Try again shortly.", timeout);
        } finally {
            task.cancel(false);
        }
    }

    private void auditionHeldSample(RoutPercussion kit, int zone, RoutParameterClips clips) {
        if (samplePreview != null) samplePreview.released = true;
        RoutSampler.CellGate gate = kit.sampler.auditionCell(kit, zone, SystemClock.uptimeMillis(), clips, percussionAudio::strike);
        samplePreview = gate;
        if (gate != null) handler.postDelayed(() -> gate.released = true, 600);
    }

    private void auditionSampleNode(RoutPercussion kit, int zone) {
        long now = SystemClock.uptimeMillis();
        boolean synth = engine.synthMode();
        if (engine.bankMuted || !(synth ? engine.synth.audible(zone) && engine.synth.output.internal() : kit.audible(zone))) return;
        percussionAudio.open(getSystemService(AudioManager.class));
        kit.mix[zone].bank = activeBank;
        if (synth) {
            kit.mix[zone].route = modulationMixer.synthRoute(activeBank, zone, engine.synth.routes[zone]);
            auditionHeldSample(kit, zone, engine.clips);
        } else {
            RoutPercussion.Hit hit = kit.hit(zone, now, now, 1, .6f, new RoutPercussion.Generation());
            kit.sampler.audition(hit, engine.clips, tempoClock.bpm, percussionAudio::strike);
        }
        nextFrame();
    }

    private void showSampleNode(SamplePage page) {
        RoutPercussion kit = currentSampleKit();
        if (kit == null) return;
        int path = soundSlot();
        RoutSampler.Engine sampleEngine = kit.sampler.engine(path);
        if (page == SamplePage.REPEAT_FX && sampleEngine != RoutSampler.Engine.SLICER) page = SamplePage.BRUSH;
        if (!Arrays.asList(SamplePage.forEngine(sampleEngine, engine.synthMode())).contains(page)) page = SamplePage.ENGINE;
        LinearLayout panel = makeUpperPanel(instrumentName(engine) + "  ·  " + sampleAddress(path) + "  ·  " + sampleEngine.label,
                "Back", this::closeUpperPanel, true);
        controllerSticks(0, 0, 0);
        if (controller != null) controller.clearFocus();
        samplePage = page;
        sampleNodePanel = new SampleNodeEditor(panel, page, kit, path);
        sampleNodePanel.refresh();
        nextFrame();
    }

    private final class SampleNodeEditor {
        private static final int TRAVEL = 2048;
        private final SamplePage page;
        private final SamplePage[] pages;
        private final RoutPercussion kit;
        private final RoutSampler sampler;
        private final int zone, columns;
        private final String address;
        private final SampleField[] fields;
        private final SampleRangeView waveform;
        private final SampleContourView contour;
        private final TextView hint, repeatHint;
        private final Button reset;
        private int focus;
        private boolean adjusting, adjusted;

        SampleNodeEditor(LinearLayout panel, SamplePage page, RoutPercussion kit, int zone) {
            this.page = page;
            this.kit = kit;
            this.zone = zone;
            address = sampleAddress(zone);
            sampler = kit.sampler;
            RoutSampler.Source source = sampler.source(zone);
            boolean sliced = sampler.engine(zone) == RoutSampler.Engine.SLICER;
            boolean enginePage = page == SamplePage.ENGINE;
            boolean envelopePage = page == SamplePage.AMP || page == SamplePage.FILTER;
            boolean hasWaveform = source != null && (page == SamplePage.REGION || enginePage && !sampler.engine(zone).strikeEngine());
            boolean trimWaveform = hasWaveform && !sliced;
            boolean wide = getResources().getConfiguration().screenWidthDp >= 720;
            columns = wide && (page == SamplePage.AMP || trimWaveform) ? 6
                    : envelopePage || page == SamplePage.BRUSH ? 5 : 4;
            pages = SamplePage.forEngine(sampler.engine(zone), sampler.cells);

            LinearLayout tabs = controlPanel(LinearLayout.HORIZONTAL);
            for (SamplePage tab : pages) {
                PanelStyle.tab(action(tabs, tab.label, () -> showSampleNode(tab)), tab == page, PanelStyle.ACCENT);
            }
            addPanelBelow(panel, tabs, -1);

            LinearLayout body = panel;
            if (envelopePage || hasWaveform) {
                ScrollView scroll = new ScrollView(GestureActivity.this);
                scroll.setFillViewport(true);
                scroll.setVerticalScrollBarEnabled(false);
                body = new LinearLayout(GestureActivity.this);
                body.setOrientation(LinearLayout.VERTICAL);
                scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
                LinearLayout.LayoutParams area = new LinearLayout.LayoutParams(-1, 0, 1);
                area.topMargin = dp(6);
                panel.addView(scroll, area);
            }

            waveform = hasWaveform ? new SampleRangeView(sampler, zone, source) : null;
            if (waveform != null) {
                if (trimWaveform) {
                    addSampleWaveformBar(body, source.name, () -> waveform.zoom(false), waveform::fit,
                            () -> waveform.zoom(true), waveform);
                } else {
                    body.addView(sampleFileLabel(source.name), new LinearLayout.LayoutParams(-1, dp(20)));
                }
                body.addView(waveform, new LinearLayout.LayoutParams(-1, dp(108), 1));
            }
            contour = envelopePage ? new SampleContourView(kit, zone, page == SamplePage.FILTER) : null;
            if (contour != null) {
                body.addView(contour, new LinearLayout.LayoutParams(-1, dp(page == SamplePage.AMP ? 140 : 108), 1));
            }

            RoutSampler.Control[] controls = controls(sliced);
            fields = new SampleField[controls.length];
            for (int i = 0; i < fields.length; i++) {
                RoutSampler.Control control = controls[i];
                int max = control == RoutSampler.Control.SLICE ? source == null ? 1 : source.count() : control.max;
                fields[i] = new SampleField(i, control, max);
            }
            if (page == SamplePage.REPEAT_FX) {
                addBrushRow(panel, 0, "Slice Walk", 2, "Accent");
                repeatHint = addBrushRow(panel, 4, "Flip", 2, "");
            } else {
                repeatHint = null;
                if (page == SamplePage.BRUSH) {
                    addBrushRow(panel, 0, "All brush effects", 1, "Burst");
                    addBrushRow(panel, 5, "Per-hit effects", columns, "");
                } else {
                    RoutParameterField.addGrid(body, fields, columns, envelopePage || waveform != null ? 68 : 94);
                }
            }
            if (!envelopePage && waveform == null) {
                panel.addView(new View(GestureActivity.this), new LinearLayout.LayoutParams(-1, 0, 1));
            }

            hint = label("", 12, MUTED);
            hint.setSingleLine();
            if (showHelpers) panel.addView(hint, new LinearLayout.LayoutParams(-1, dp(22)));
            LinearLayout actions = controlPanel(LinearLayout.HORIZONTAL);
            action(actions, "Play / Pause", GestureActivity.this::toggleControllerTransport);
            action(actions, "Audition", this::audition).setEnabled(source != null);
            reset = action(actions, "Reset", () -> fields[focus].restoreDefault());
            action(actions, "Random", this::randomizePage);
            action(actions, sampler.synthParameters ? "WAV / Presets" : "Browse", GestureActivity.this::showSampleSounds);
            action(actions, "Copy to…", () -> copyAssignedSound(zone));
            if (sliced && enginePage) {
                action(actions, "Slice Edit", GestureActivity.this::showSliceEditor).setEnabled(source != null);
            }
            Button save = action(actions, "Save", () -> saveSamplePreset(sampler, zone));
            PanelStyle.menuButton(save, thorBuild(), false);
            addPanelBelow(panel, actions, -1);
            updateHint();
        }

        private TextView addBrushRow(LinearLayout panel, int first, String left, int split, String right) {
            LinearLayout headings = controlPanel(LinearLayout.HORIZONTAL);
            TextView leftTitle = label(left, 12, MUTED);
            leftTitle.setSingleLine();
            headings.addView(leftTitle, new LinearLayout.LayoutParams(0, -2, split));
            TextView rightTitle = null;
            if (split < columns) {
                rightTitle = label(right, 12, MUTED);
                rightTitle.setSingleLine();
                headings.addView(rightTitle, new LinearLayout.LayoutParams(0, -2, columns - split));
            }
            panel.addView(headings, new LinearLayout.LayoutParams(-1, -2));
            RoutParameterField.addGrid(panel, Arrays.copyOfRange(fields, first, Math.min(first + columns, fields.length)),
                    columns, 72);
            return rightTitle;
        }

        private RoutSampler.Control[] controls(boolean sliced) {
            RoutSampler.Engine type = sampler.engine(zone);
            if (sampler.cells) {
                if (page == SamplePage.AMP) return new RoutSampler.Control[] {
                    RoutSampler.Control.AMP_ATTACK, RoutSampler.Control.AMP_CURVE, RoutSampler.Control.AMP_DECAY,
                    RoutSampler.Control.AMP_SUSTAIN, RoutSampler.Control.AMP_RELEASE};
                if (page == SamplePage.PLAYBACK) return type == RoutSampler.Engine.WAVESETS
                        ? new RoutSampler.Control[]{RoutSampler.Control.PATH_DEPTH, RoutSampler.Control.SEED, RoutSampler.Control.WANDER}
                        : new RoutSampler.Control[]{RoutSampler.Control.PATH_DEPTH, RoutSampler.Control.SEED};
                if (page == SamplePage.ENGINE && type == RoutSampler.Engine.GRAINS) return new RoutSampler.Control[] {
                    RoutSampler.Control.ATTACK_MIX, RoutSampler.Control.GRAIN_SIZE, RoutSampler.Control.DENSITY,
                    RoutSampler.Control.BODY_POS, RoutSampler.Control.SPEED, RoutSampler.Control.PITCH_SPREAD, RoutSampler.Control.WINDOW};
            }
            if (type == RoutSampler.Engine.FORMANT) {
                if (page == SamplePage.ENGINE) return new RoutSampler.Control[] {
                    RoutSampler.Control.BODY_POS, RoutSampler.Control.TRAVEL, RoutSampler.Control.FORM_TUNE,
                    RoutSampler.Control.FORM_SHIFT, RoutSampler.Control.FORM_SMOOTH, RoutSampler.Control.FORM_GLIDE};
                if (page == SamplePage.PROCESS) return new RoutSampler.Control[] {
                    RoutSampler.Control.WINDOW, RoutSampler.Control.FORM_OVERLAP,
                    RoutSampler.Control.FORM_ROUGH, RoutSampler.Control.FORM_SUB, RoutSampler.Control.FORM_TRACE};
            }
            if (type.strikeEngine()) {
                if (page == SamplePage.CLOUD) return new RoutSampler.Control[] {
                    RoutSampler.Control.SCATTER, RoutSampler.Control.SPRAY_BIAS, RoutSampler.Control.REVERSE_CHANCE,
                    RoutSampler.Control.STEREO, RoutSampler.Control.SIZE_VAR, RoutSampler.Control.LEVEL_VAR,
                    RoutSampler.Control.TIME_SCATTER, RoutSampler.Control.WINDOW_SKEW
                };
                if (page == SamplePage.PROCESS) {
                    if (type == RoutSampler.Engine.GRAINS) return new RoutSampler.Control[] {
                        RoutSampler.Control.ORIGIN, RoutSampler.Control.TRAVEL, RoutSampler.Control.FIELD, RoutSampler.Control.STEP_ORIGIN,
                        RoutSampler.Control.GRAIN_PROCESS, RoutSampler.Control.PROCESS_AMT, RoutSampler.Control.REGIONS,
                        RoutSampler.Control.QUALITY
                    };
                    return new RoutSampler.Control[] {RoutSampler.Control.CYCLE_PROCESS, RoutSampler.Control.CYCLE_DEPTH,
                        RoutSampler.Control.CYCLE_ORDER, RoutSampler.Control.CYCLE_ADVANCE, RoutSampler.Control.DETAIL};
                }
                if (page == SamplePage.REGION) return new RoutSampler.Control[] {
                    RoutSampler.Control.START, RoutSampler.Control.LENGTH, RoutSampler.Control.SPEED
                };
                if (page == SamplePage.PLAYBACK) {
                    if (type == RoutSampler.Engine.WAVESETS) return new RoutSampler.Control[] {
                        RoutSampler.Control.RETRIGGER, RoutSampler.Control.CHOKE, RoutSampler.Control.PATH_DEPTH,
                        RoutSampler.Control.SEED, RoutSampler.Control.WANDER
                    };
                    return new RoutSampler.Control[] {RoutSampler.Control.RETRIGGER, RoutSampler.Control.CHOKE,
                        RoutSampler.Control.PATH_DEPTH, RoutSampler.Control.SEED};
                }
                if (page == SamplePage.ENGINE) {
                    if (type == RoutSampler.Engine.GRAINS) return new RoutSampler.Control[] {
                        RoutSampler.Control.ATTACK_MIX, RoutSampler.Control.GRAIN_SIZE, RoutSampler.Control.DENSITY,
                        RoutSampler.Control.HIT_TAIL, RoutSampler.Control.BODY_POS, RoutSampler.Control.SPEED,
                        RoutSampler.Control.PITCH_SPREAD, RoutSampler.Control.WINDOW
                    };
                    return new RoutSampler.Control[] {RoutSampler.Control.BODY_POS, RoutSampler.Control.CYCLES,
                        RoutSampler.Control.REPEATS, RoutSampler.Control.STRIDE, RoutSampler.Control.DIRECTION,
                        RoutSampler.Control.PITCH_DROP, RoutSampler.Control.HIT_TAIL, RoutSampler.Control.CYCLE_JOIN};
                }
            }
            switch (page) {
                case AMP:
                    return new RoutSampler.Control[] {
                        RoutSampler.Control.AMP_ATTACK, RoutSampler.Control.AMP_CURVE, RoutSampler.Control.AMP_DECAY,
                        RoutSampler.Control.AMP_SUSTAIN, RoutSampler.Control.AMP_RELEASE, RoutSampler.Control.GATE
                    };
                case FILTER:
                    return new RoutSampler.Control[] {
                        RoutSampler.Control.FILTER_ATTACK, RoutSampler.Control.FILTER_CURVE, RoutSampler.Control.FILTER_DECAY,
                        RoutSampler.Control.FILTER_SUSTAIN, RoutSampler.Control.FILTER_RELEASE, RoutSampler.Control.CUTOFF,
                        RoutSampler.Control.RESONANCE, RoutSampler.Control.PEAK_CUTOFF, RoutSampler.Control.FILTER_AMOUNT
                    };
                case BRUSH:
                    return new RoutSampler.Control[] {
                        RoutSampler.Control.FX_CHANCE, RoutSampler.Control.HITS, RoutSampler.Control.SPACING,
                        RoutSampler.Control.SPACING_DIVISION, RoutSampler.Control.BURST_WEIGHT,
                        RoutSampler.Control.STUTTER, RoutSampler.Control.STUTTER_WEIGHT,
                        RoutSampler.Control.RANDOM, RoutSampler.Control.JITTER_WEIGHT
                    };
                case PLAYBACK:
                    return sliced ? new RoutSampler.Control[] {
                        RoutSampler.Control.RETRIGGER, RoutSampler.Control.CHOKE, RoutSampler.Control.JOIN,
                        RoutSampler.Control.PRE_ROLL, RoutSampler.Control.ADVANCE, RoutSampler.Control.ADVANCE_SPAN
                    } : new RoutSampler.Control[] {
                        RoutSampler.Control.RETRIGGER, RoutSampler.Control.CHOKE, RoutSampler.Control.JOIN
                    };
                case REPEAT_FX:
                    return new RoutSampler.Control[] {
                        RoutSampler.Control.SLICE_WALK, RoutSampler.Control.WALK_WEIGHT,
                        RoutSampler.Control.ACCENT, RoutSampler.Control.ACCENT_WEIGHT,
                        RoutSampler.Control.FLIP, RoutSampler.Control.FLIP_WEIGHT
                    };
                default:
                    return sliced ? new RoutSampler.Control[] {
                        RoutSampler.Control.MODE, RoutSampler.Control.SLICE, RoutSampler.Control.SPEED, RoutSampler.Control.LOOP_TIME
                    } : new RoutSampler.Control[] {
                        RoutSampler.Control.MODE, RoutSampler.Control.START, RoutSampler.Control.LENGTH,
                        RoutSampler.Control.SPEED, RoutSampler.Control.LOOP_FROM, RoutSampler.Control.LOOP_TIME
                    };
            }
        }

        void refresh() {
            long now = SystemClock.uptimeMillis();
            RoutParameterClips clips = engine.clips;
            boolean looping = sampler.value(zone, RoutSampler.Control.MODE, clips, now) == RoutSampler.Mode.LOOP.ordinal();
            boolean peak = sampler.value(zone, RoutSampler.Control.PEAK_CUTOFF, clips, now) != 0;
            boolean beatSpacing = sampler.value(zone, RoutSampler.Control.SPACING_DIVISION, clips, now) != 0;
            if (repeatHint != null) {
                boolean singleHit = sampler.value(zone, RoutSampler.Control.HITS, clips, now) == 1;
                setText(repeatHint, singleHit ? "Requires HITS 2+" : "");
            }
            for (SampleField field : fields) {
                RoutSampler.Control control = field.control;
                boolean loopControl = control == RoutSampler.Control.LOOP_TIME || control == RoutSampler.Control.LOOP_FROM
                        || control == RoutSampler.Control.JOIN;
                boolean relevant = (control != RoutSampler.Control.PROCESS_AMT
                        || sampler.value(zone, RoutSampler.Control.GRAIN_PROCESS, clips, now) != 0)
                        && (control != RoutSampler.Control.CYCLE_DEPTH
                        || sampler.value(zone, RoutSampler.Control.CYCLE_PROCESS, clips, now) != 0);
                boolean available = relevant && field.max > control.min && (!loopControl || looping)
                        && (control != RoutSampler.Control.SPACING || !beatSpacing)
                        && (control != RoutSampler.Control.FILTER_AMOUNT || !peak);
                field.showFocus(field.index == focus, field.index == focus && adjusting && available, available);
                if (!field.isTouchEditing()) {
                    RoutSampler.Control exact = trimOverride(control);
                    boolean automated = clips.has(field.id);
                    if (exact != null) automated |= clips.has(sampler.parameter(zone, exact));
                    field.display(editorValue(control, clips, now), automated);
                }
            }
            if (reset.isEnabled() != fields[focus].available()) reset.setEnabled(fields[focus].available());
            if (waveform != null) waveform.update(clips, now);
            if (contour != null) contour.update(clips, now);
        }

        private int editorValue(RoutSampler.Control control, RoutParameterClips clips, long now) {
            RoutSampler.Control exact = trimOverride(control);
            if (waveform == null || exact == null || sampler.value(zone, exact, clips, now) < 0) {
                return sampler.value(zone, control, clips, now);
            }
            RoutSampler.Source source = waveform.source;
            int start = sampler.rangeStart(zone, source, clips, now);
            int end = sampler.rangeEnd(zone, source, clips, now, start);
            if (control == RoutSampler.Control.START) return Math.round(1000f * start / source.sample.frames());
            if (control == RoutSampler.Control.LENGTH) return Math.round(1000f * (end - start) / source.sample.frames());
            return Math.round(1000f * (sampler.rangeLoop(zone, clips, now, start, end) - start) / (end - start));
        }

        private RoutSampler.Control trimOverride(RoutSampler.Control control) {
            switch (control) {
                case START: return RoutSampler.Control.TRIM_START;
                case LENGTH: return RoutSampler.Control.TRIM_END;
                case LOOP_FROM: return RoutSampler.Control.TRIM_LOOP;
                default: return null;
            }
        }

        private void editTrim(RoutSampler.Control control, int frame, boolean firstEdit, SampleRangeView view) {
            if (sampleNodePanel != this || sampler.source(zone) != view.source) return;
            long now = SystemClock.uptimeMillis();
            if (firstEdit) {
                rememberUndo();
                if (control == RoutSampler.Control.TRIM_START) setTrim(RoutSampler.Control.TRIM_END, view.end, now);
                if (control != RoutSampler.Control.TRIM_LOOP && view.loop >= 0) {
                    setTrim(RoutSampler.Control.TRIM_LOOP, view.loop, now);
                }
            }
            setTrim(control, frame, now);
            refresh();
            scheduleWorkingSession();
            nextFrame();
        }

        private void setTrim(RoutSampler.Control control, int frame, long now) {
            int id = sampler.parameter(zone, control);
            int stored = sampler.get(zone, control);
            engine.clips.record(id, now, engine.clips.value(id, now, stored), frame);
            sampler.set(zone, control, frame);
        }

        private boolean change(SampleField field, int value, boolean undo) {
            if (sampleNodePanel != this || !field.available()) return false;
            RoutParameterClips clips = engine.clips;
            long now = SystemClock.uptimeMillis();
            int stored = sampler.get(zone, field.control);
            int previous = clips.recording ? clips.value(field.id, now, stored) : stored;
            RoutSampler.Control trim = trimOverride(field.control);
            boolean clearTrim = trim != null && (sampler.get(zone, trim) >= 0 || sampler.value(zone, trim, clips, now) >= 0);
            if (stored == value && previous == value && !clearTrim) return false;
            if (undo) rememberUndo();
            if (clearTrim) setTrim(trim, -1, now);
            clips.record(field.id, now, previous, value);
            sampler.set(zone, field.control, value);
            field.display(value, clips.has(field.id));
            refresh();
            scheduleWorkingSession();
            invalidateSurface();
            nextFrame();
            return true;
        }

        private void audition() {
            if (sampler.source(zone) != null) auditionSampleNode(kit, zone);
        }

        private void randomizePage() {
            java.util.concurrent.ThreadLocalRandom random = java.util.concurrent.ThreadLocalRandom.current();
            int[] values = new int[fields.length];
            boolean[] enabled = new boolean[fields.length];
            for (SampleField field : fields) {
                if (!field.available()) continue;
                enabled[field.index] = true;
                double fraction = random.nextDouble();
                if (field.curved) fraction *= fraction;
                values[field.index] = field.control.min
                        + (int) Math.round((field.max - field.control.min) * fraction);
            }
            boolean changed = false;
            for (SampleField field : fields) {
                if (enabled[field.index] && change(field, values[field.index], !changed)) changed = true;
            }
        }

        private void select(int index) {
            focus = index;
            adjusting = adjusted = false;
            updateHint();
            refresh();
            if (waveform != null || contour != null) {
                SampleField field = fields[index];
                field.requestRectangleOnScreen(new Rect(0, 0, field.getWidth(), field.getHeight()));
            }
        }

        private void updateHint() {
            setText(hint, adjusting ? "D-pad adjusts  ·  SELECT done"
                    : "D-pad selects  ·  SELECT adjusts  ·  X auditions  ·  Y resets");
        }

        void move(int dx, int dy) {
            if (adjusting) {
                SampleField field = fields[focus];
                int step = dx != 0 ? dx : -dy * 10;
                int effective = editorValue(field.control, engine.clips, SystemClock.uptimeMillis());
                if (change(field, field.bound(effective + step), !adjusted)) adjusted = true;
                return;
            }
            int next = RoutParameterField.neighbor(fields, columns, focus, dx, dy);
            if (next != focus) select(next);
        }

        boolean key(KeyEvent event) {
            boolean press = event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0;
            switch (event.getKeyCode()) {
                case KeyEvent.KEYCODE_BUTTON_SELECT:
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                    if (press && fields[focus].available()) {
                        if (fields[focus].control.hasChoices()) fields[focus].choose();
                        else {
                            adjusting = !adjusting;
                            adjusted = false;
                            refresh();
                            updateHint();
                        }
                    }
                    return true;
                case KeyEvent.KEYCODE_BUTTON_L1:
                case KeyEvent.KEYCODE_BUTTON_R1:
                    if (press) {
                        int step = event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_L1 ? -1 : 1;
                        showSampleNode(pages[Math.floorMod(Arrays.asList(pages).indexOf(page) + step, pages.length)]);
                    }
                    return true;
                case KeyEvent.KEYCODE_BUTTON_X:
                    if (press) audition();
                    return true;
                case KeyEvent.KEYCODE_BUTTON_Y:
                    if (press) fields[focus].restoreDefault();
                    return true;
                case KeyEvent.KEYCODE_BUTTON_B:
                case KeyEvent.KEYCODE_BACK:
                    if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) closeUpperPanel();
                    return true;
                default:
                    return false;
            }
        }

        private final class SampleField extends RoutParameterField {
            final int index, max, id;
            final RoutSampler.Control control;
            final boolean curved;

            SampleField(int index, RoutSampler.Control control, int max) {
                super(GestureActivity.this, sampler.cells && control == RoutSampler.Control.HIT_TAIL ? "BEND TIME" : control.label, control.hasChoices() ? 0 : TRAVEL);
                this.index = index;
                this.control = control;
                this.max = max;
                id = sampler.parameter(zone, control);
                curved = control.curvedSlider();
            }

            int bound(int value) { return Math.max(control.min, Math.min(max, value)); }
            @Override void focusField() { select(index); }
            @Override boolean adjustPosition(int position, boolean undo) {
                double fraction = position / (double) TRAVEL;
                int value = control.min + (int) Math.round((max - control.min) * (curved ? fraction * fraction : fraction));
                return change(this, value, undo);
            }
            @Override void finishChange() { refresh(); }
            @Override void restoreDefault() {
                clearTap();
                adjusted = false;
                change(this, bound(RoutSampler.initial(zone, control)), true);
            }
            @Override void choose() {
                select(index);
                String[] names = new String[max - control.min + 1];
                for (int i = 0; i < names.length; i++) names[i] = control.format(i + control.min);
                long now = SystemClock.uptimeMillis();
                chooseParameter(address, control.label, names, sampler.value(zone, control, engine.clips, now) - control.min,
                        value -> change(this, value + control.min, true));
            }

            void display(int value, boolean automated) {
                value = bound(value);
                double fraction = (value - control.min) / (double) Math.max(1, max - control.min);
                int position = (int) Math.round(TRAVEL * (curved ? Math.sqrt(fraction) : fraction));
                String text = control == RoutSampler.Control.SPACING && !available() ? "SYNCED" : control.format(value);
                showValue(text, position, automated, Float.NaN);
            }
        }
    }

    private final class SampleContourView extends View {
        private final RoutPercussion kit;
        private final int zone;
        private final boolean filter;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path curve = new android.graphics.Path();
        private final int[] values, previous;
        private RoutSampler.Contour contour;
        private int duration, drawnWidth, drawnHeight;
        private boolean redraw;
        private double strike;

        SampleContourView(RoutPercussion kit, int zone, boolean filter) {
            super(GestureActivity.this);
            this.kit = kit;
            this.zone = zone;
            this.filter = filter;
            values = kit.sampler.contourBuffer();
            previous = kit.sampler.contourBuffer();
            paint.setTypeface(PanelStyle.regular(GestureActivity.this));
            setContentDescription(filter ? "Filter cutoff envelope" : "Amplitude envelope");
        }

        void update(RoutParameterClips clips, long now) {
            int available = kit.sampler.previewDuration(zone, clips, now);
            kit.sampler.readContour(zone, clips, now, values);
            if (kit.sampler.cells) {
                RoutSampler.Control a = filter ? RoutSampler.Control.FILTER_ATTACK : RoutSampler.Control.AMP_ATTACK;
                RoutSampler.Control d = filter ? RoutSampler.Control.FILTER_DECAY : RoutSampler.Control.AMP_DECAY;
                RoutSampler.Control r = filter ? RoutSampler.Control.FILTER_RELEASE : RoutSampler.Control.AMP_RELEASE;
                int held = kit.sampler.value(zone, a, clips, now) + kit.sampler.value(zone, d, clips, now) + 250;
                available = held + kit.sampler.value(zone, r, clips, now);
                values[RoutSampler.Control.GATE.ordinal() - RoutSampler.Control.AMP_ATTACK.ordinal()] = held;
            }
            if (contour == null || available != duration || !Arrays.equals(values, previous)) {
                System.arraycopy(values, 0, previous, 0, values.length);
                contour = new RoutSampler.Contour(values, available);
                duration = available;
                redraw = true;
                invalidate();
            }
            if (strike != kit.flash[zone]) {
                strike = kit.flash[zone];
                invalidate();
            }
        }

        private float level(float ms) {
            if (ms >= duration && !filter) return 0;
            if (filter) return RoutModulation.cutoffPosition(contour.cutoffAt(ms));
            return contour.ampEnabled ? contour.amp.level(ms) : 1;
        }

        @Override protected void onDraw(Canvas canvas) {
            if (contour == null) return;
            float left = dp(11), right = getWidth() - dp(11), top = dp(25), bottom = getHeight() - dp(18);
            if (right <= left || bottom <= top) return;
            canvas.drawColor(PanelStyle.PANEL);
            paint.setColor(PanelStyle.LINE);
            for (int line = 0; line < 5; line++) {
                float y = top + (bottom - top) * line / 4;
                canvas.drawLine(left, y, right, y, paint);
            }
            RoutDrumPatch.Envelope shape = filter ? contour.filter : contour.amp;
            float end = Math.max(1, Math.min(duration, filter || contour.ampEnabled ? shape.end() : duration));
            float gate = left + (right - left) * (float) Math.sqrt(Math.min(end, shape.gate) / end);
            canvas.drawLine(gate, top, gate, bottom, paint);
            if (redraw || drawnWidth != getWidth() || drawnHeight != getHeight()) {
                curve.reset();
                for (int i = 0; i <= 160; i++) {
                    float x = i / 160f;
                    float y = bottom - (bottom - top) * level(x * x * end);
                    if (i == 0) curve.moveTo(left, y);
                    else curve.lineTo(left + (right - left) * x, y);
                }
                redraw = false;
                drawnWidth = getWidth();
                drawnHeight = getHeight();
            }
            paint.setColor(PanelStyle.ACCENT);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            canvas.drawPath(curve, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(MUTED);
            paint.setTextSize(dp(12));
            canvas.drawText(filter ? "FILTER CUTOFF" : "AMPLITUDE", left, dp(17), paint);
            String time = kit.sampler.cells ? "CELL HOLDS SUSTAIN" : Math.round(end) + " ms";
            canvas.drawText(time, right - paint.measureText(time), getHeight() - dp(4), paint);
            float age = (float) (SystemClock.uptimeMillis() - strike);
            if (!kit.sampler.cells && strike > 0 && age >= 0 && age < end) {
                float x = left + (right - left) * (float) Math.sqrt(age / end);
                canvas.drawLine(x, top, x, bottom, paint);
                canvas.drawCircle(x, bottom - (bottom - top) * level(age), dp(3), paint);
                postInvalidateOnAnimation();
            }
        }
    }

    private final class SampleRangeView extends View {
        private final RoutSampler sampler;
        private final int node;
        private final RoutSampler.Source source;
        private final Paint paint = new Paint();
        private final boolean editable;
        private final short[] viewLow = new short[768], viewHigh = new short[768];
        private int first = -1, end, loop, viewStart, span, downStart;
        private int drawnStart = -1, drawnSpan, drawnPoints;
        private float downX;
        private RoutSampler.Control handle;
        private boolean snap, moved;

        SampleRangeView(RoutSampler sampler, int node, RoutSampler.Source source) {
            super(GestureActivity.this);
            this.sampler = sampler;
            this.node = node;
            this.source = source;
            editable = sampler.engine(node) != RoutSampler.Engine.SLICER;
            span = source.sample.frames();
            setContentDescription(editable ? "Drag Start and End to trim. Drag the waveform to pan."
                    : "Sample playback region");
        }

        void update(RoutParameterClips clips, long now) {
            int start = sampler.rangeStart(node, source, clips, now);
            int stop = sampler.rangeEnd(node, source, clips, now, start);
            int wrap = sampler.engine(node) == RoutSampler.Engine.ONESHOT && sampler.value(node, RoutSampler.Control.MODE, clips, now) == RoutSampler.Mode.LOOP.ordinal()
                    ? sampler.rangeLoop(node, clips, now, start, stop) : -1;
            if (start == first && stop == end && wrap == loop) return;
            first = start;
            end = stop;
            loop = wrap;
            invalidate();
        }

        void fit() {
            span = source.sample.frames();
            pan(0);
        }

        void zoom(boolean in) {
            int center = span == source.sample.frames() && first >= 0 ? (first + end) / 2 : viewStart + span / 2;
            span = Math.min(source.sample.frames(), Math.max(32, in ? span / 2 : span * 2));
            pan(center - span / 2);
        }

        private void pan(int at) {
            viewStart = Math.max(0, Math.min(source.sample.frames() - span, at));
            invalidate();
        }

        private float xAt(int frame) { return (frame - viewStart) * (float) getWidth() / span; }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (!editable || first < 0 || sampleNodePanel == null || event.getPointerCount() > 1) return false;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getX();
                    downStart = viewStart;
                    handle = null;
                    moved = false;
                    float startDistance = Math.abs(downX - xAt(first));
                    float endDistance = Math.abs(downX - xAt(end));
                    if (event.getY() >= getHeight() - dp(24) && loop >= 0 && Math.abs(downX - xAt(loop)) <= dp(24)) {
                        handle = RoutSampler.Control.TRIM_LOOP;
                    } else if (Math.min(startDistance, endDistance) <= dp(24)) {
                        handle = startDistance < endDistance ? RoutSampler.Control.TRIM_START : RoutSampler.Control.TRIM_END;
                    }
                    if (handle != null) getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (moved || Math.abs(event.getX() - downX) > dp(2)) {
                        float width = Math.max(1, getWidth());
                        if (handle == null) {
                            pan(downStart - Math.round(span * (event.getX() - downX) / width));
                        } else {
                            int lo = handle == RoutSampler.Control.TRIM_START ? 0 : first + (handle == RoutSampler.Control.TRIM_END ? 1 : 0);
                            int hi = handle == RoutSampler.Control.TRIM_END ? source.sample.frames() : end - 1;
                            int frame = Math.max(lo, Math.min(hi, viewStart + Math.round(span * event.getX() / width)));
                            if (snap && frame > 0 && frame < source.sample.frames()) {
                                int radius = Math.min(source.sample.rate / 200, Math.min(frame - lo, hi - frame));
                                frame = source.sample.nearZero(frame, radius);
                            }
                            int previous = handle == RoutSampler.Control.TRIM_START ? first
                                    : handle == RoutSampler.Control.TRIM_END ? end : loop;
                            if (frame != previous) {
                                sampleNodePanel.editTrim(handle, frame, !moved, this);
                                moved = true;
                            }
                            return true;
                        }
                        moved = true;
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    handle = null;
                    getParent().requestDisallowInterceptTouchEvent(false);
                    return true;
                default:
                    return super.onTouchEvent(event);
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            float width = getWidth(), height = getHeight(), mid = height * .5f;
            paint.setColor(PanelStyle.PANEL);
            canvas.drawRect(0, 0, width, height, paint);
            if (first < 0) return;
            paint.setColor(0xff304137);
            canvas.drawRect(xAt(first), 0, xAt(end), height, paint);
            paint.setColor(PanelStyle.DIM);
            int points = Math.min(viewLow.length, Math.max(1, getWidth()));
            if (drawnStart != viewStart || drawnSpan != span || drawnPoints != points) cacheWaveform(points);
            for (int i = 0; i < points; i++) {
                float x = width * i / points;
                canvas.drawLine(x, mid - mid * viewHigh[i] / 32768f, x, mid - mid * viewLow[i] / 32768f, paint);
            }
            if (editable) {
                drawHandle(canvas, first, "START", false);
                drawHandle(canvas, end, "END", false);
                if (loop >= 0) drawHandle(canvas, loop, "LOOP", true);
            }
        }

        private void cacheWaveform(int points) {
            drawnStart = viewStart;
            drawnSpan = span;
            drawnPoints = points;
            RoutSliceSample sample = source.sample;
            for (int i = 0; i < points; i++) {
                int frame = viewStart + (int) ((long) i * span / points);
                int limit = Math.min(sample.frames(), Math.max(frame + 1, viewStart + (int) ((long) (i + 1) * span / points)));
                int low = 0, high = 0;
                while (frame < limit) {
                    if (frame % RoutSliceSample.PEAK_BIN == 0 && frame + RoutSliceSample.PEAK_BIN <= limit) {
                        int bin = frame / RoutSliceSample.PEAK_BIN;
                        low = Math.min(low, sample.low[bin]);
                        high = Math.max(high, sample.high[bin]);
                        frame += RoutSliceSample.PEAK_BIN;
                    } else {
                        low = Math.min(low, Math.min(sample.pcm[frame * 2], sample.pcm[frame * 2 + 1]));
                        high = Math.max(high, Math.max(sample.pcm[frame * 2], sample.pcm[frame * 2 + 1]));
                        frame++;
                    }
                }
                viewLow[i] = (short) low;
                viewHigh[i] = (short) high;
            }
        }

        private void drawHandle(Canvas canvas, int frame, String name, boolean bottom) {
            float x = xAt(frame);
            if (x < 0 || x > getWidth()) return;
            paint.setColor(bottom ? 0xffffc96c : PanelStyle.ACCENT);
            canvas.drawLine(x, 0, x, getHeight(), paint);
            paint.setTextSize(dp(11));
            float textX = x + dp(4);
            if (textX + paint.measureText(name) > getWidth()) textX = x - paint.measureText(name) - dp(4);
            canvas.drawText(name, textX, bottom ? getHeight() - dp(4) : dp(13), paint);
        }
    }

    private TextView sampleFileLabel(String name) {
        TextView file = label(name, 12, MUTED);
        file.setSingleLine();
        file.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return file;
    }

    private void addSampleWaveformBar(LinearLayout parent, String name, Runnable zoomOut, Runnable fit,
                                      Runnable zoomIn, SampleRangeView trim) {
        boolean wide = getResources().getConfiguration().screenWidthDp >= 720;
        TextView file = sampleFileLabel(name);
        LinearLayout leading = new LinearLayout(this);
        leading.setGravity(Gravity.CENTER_VERTICAL);
        if (wide) leading.addView(file, new LinearLayout.LayoutParams(0, -2, 2));
        else parent.addView(file, new LinearLayout.LayoutParams(-1, dp(20)));

        if (trim != null) {
            Button snap = button("Snap Off");
            snap.setContentDescription("Snap trims to nearby zero crossings");
            snap.setOnClickListener(view -> {
                trim.snap = !trim.snap;
                setText(snap, trim.snap ? "Snap On" : "Snap Off");
            });
            appendButton(leading, snap);
        }

        addSampleZoomBar(parent, leading, zoomOut, fit, zoomIn, wide);
    }

    private void addSampleZoomBar(LinearLayout parent, LinearLayout leading, Runnable zoomOut, Runnable fit,
                                  Runnable zoomIn, boolean wide) {
        LinearLayout zoom = new LinearLayout(this);
        action(zoom, "Zoom −", zoomOut);
        action(zoom, "Fit", fit);
        action(zoom, "Zoom +", zoomIn);
        parent.addView(sampleWaveformToolRow(leading, zoom, wide), new LinearLayout.LayoutParams(-1, -2));
    }

    private LinearLayout sampleWaveformToolRow(LinearLayout leading, LinearLayout trailing, boolean wide) {
        LinearLayout row = controlPanel(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);
        row.addView(leading, new LinearLayout.LayoutParams(0, -2, wide ? 3.5f : 1.3f));
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, -2, 3);
        right.leftMargin = dp(5);
        row.addView(trailing, right);
        return row;
    }

    private void showSliceEditor() {
        if (!engine.sampleMode()) return;
        RoutPercussion kit = engine.percussion;
        RoutSampler sampler = kit.sampler;
        int zone = mixerPad();
        RoutSampler.Source source = sampler.source(zone);
        if (source == null || sampler.engine(zone) != RoutSampler.Engine.SLICER) return;
        int target = sampler.hasNodeSource(zone) ? zone : RoutSampler.BANK_SOURCE;
        RoutSampler.Source[] currentSource = {source};
        RoutSliceSample sample = source.sample;
        boolean previousEdit = sampleNodePanel != null;
        LinearLayout panel = makeUpperPanel("SLICE EDIT  ·  " + nodeAddress(zone) + "  ·  " + source.name,
                previousEdit ? () -> showSampleNode(samplePage) : this::closeUpperPanel);

        SliceEditControls controls = new SliceEditControls();
        RoutPercussion.Channel auditionChannel = new RoutPercussion.Channel();
        auditionChannel.route = RoutPercussion.Route.PREVIEW;
        RoutPercussion.Generation preview = new RoutPercussion.Generation();
        int initial = Math.min(source.count(), sampler.get(zone, RoutSampler.Control.SLICE)) - 1;
        RoutSliceEditor editor = new RoutSliceEditor(this, sample, source.markers(), initial,
                new RoutSliceEditor.Preview() {
                    @Override public void start(int first, int end) {
                        preview.cancel();
                        double now = SystemClock.uptimeMillis();
                        RoutPercussion.Hit hit = new RoutPercussion.Hit(0, null, .85f, 0,
                                auditionChannel, now, preview, preview);
                        percussionAudio.strike(hit.withSlice(now,
                                new RoutSampler.Trigger(sample, first, end, RoutSampler.Mode.SHOT, 1, 0)));
                    }
                    @Override public void stop() { preview.cancel(); }
                }, () -> sampler.preRollFrames(zone, sample, engine.clips, SystemClock.uptimeMillis()),
                controls::refresh);
        sliceEditor = editor;

        boolean wide = getResources().getConfiguration().screenWidthDp >= 720;
        LinearLayout setup = new LinearLayout(this);
        action(setup, "Map", () -> chooseSliceMap(editor, source));
        Button preRoll = button(slicePreRollLabel(sampler, zone));
        preRoll.setOnClickListener(view -> editSlicePreRoll(editor, sampler, zone, preRoll));
        appendButton(setup, preRoll);
        if (!wide) {
            panel.addView(setup, new LinearLayout.LayoutParams(-1, -2));
            setup = new LinearLayout(this);
        }
        addSampleZoomBar(panel, setup, () -> editor.zoom(false), editor::fit, () -> editor.zoom(true), wide);
        panel.addView(editor, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout positioning = controlPanel(LinearLayout.HORIZONTAL);
        controls.previous = action(positioning, "‹", () -> editor.select(editor.selected() - 1));
        controls.previous.setContentDescription("Previous slice");
        controls.selection = action(positioning, editor.selectionLabel(), () -> chooseSlice(editor));
        controls.next = action(positioning, "›", () -> editor.select(editor.selected() + 1));
        controls.next.setContentDescription("Next slice");
        controls.earlier = action(positioning, "−1 Frame", () -> editor.nudge(-1));
        controls.later = action(positioning, "+1 Frame", () -> editor.nudge(1));
        action(positioning, "Marker", () -> editSliceMarker(editor));
        if (thorBuild()) {
            ((LinearLayout.LayoutParams) controls.previous.getLayoutParams()).weight = .55f;
            ((LinearLayout.LayoutParams) controls.next.getLayoutParams()).weight = .55f;
            ((LinearLayout.LayoutParams) controls.selection.getLayoutParams()).weight = 1.3f;
        }
        addPanelBelow(panel, positioning, -1);

        LinearLayout timing = new LinearLayout(this);
        timing.setGravity(Gravity.CENTER_VERTICAL);
        controls.status = label("", 13, INK);
        controls.status.setSingleLine();
        controls.status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        controls.status.setGravity(Gravity.CENTER_VERTICAL);
        timing.addView(controls.status, new LinearLayout.LayoutParams(0, -1, 1));
        controls.cursor = label("", 12, 0xffffc96c);
        controls.cursor.setSingleLine();
        controls.cursor.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        timing.addView(controls.cursor, new LinearLayout.LayoutParams(-2, -1));
        panel.addView(timing, new LinearLayout.LayoutParams(-1, dp(25)));
        addPanelRule(panel);

        LinearLayout footer = controlPanel(LinearLayout.HORIZONTAL);
        controls.audition = action(footer, "Audition", editor::toggleAudition);
        controls.cut = action(footer, "+ Cut", editor::cut);
        controls.delete = action(footer, "Delete", editor::deleteCut);
        controls.undo = action(footer, "Undo", editor::undo);
        action(footer, "Assign", () -> chooseSliceAssignment(editor, kit, zone, target, currentSource));
        action(footer, "Save WAV Copy", () -> exportSliceWav(sample, source.name, editor.markers()));
        Button apply = action(footer, "Apply", () -> {
            if (engine.percussion != kit || sampler.source(zone) != currentSource[0]) {
                toast("The WAV changed. Open Slice Edit again to edit the new source.");
                return;
            }
            rememberUndo();
            sampler.setSource(target, currentSource[0].withMarkers(editor.markers()));
            if (previousEdit) showSampleNode(samplePage);
            else closeUpperPanel();
            updateAfterLoopEdit(SystemClock.uptimeMillis());
        });
        PanelStyle.menuButton(apply, thorBuild(), true);
        addPanelBelow(panel, footer, -1);
        controls.refresh(editor);
    }

    private static final class SliceEditControls {
        Button previous, selection, next, earlier, later, audition, cut, delete, undo;
        TextView status, cursor;

        void refresh(RoutSliceEditor editor) {
            setText(selection, editor.selectionLabel());
            selection.setContentDescription("Select slice. Current " + editor.selectionLabel());
            previous.setEnabled(editor.selected() > 0);
            next.setEnabled(editor.selected() + 1 < editor.count());
            earlier.setEnabled(editor.canNudge(-1));
            later.setEnabled(editor.canNudge(1));
            setText(status, editor.status());
            setText(cursor, editor.cursorStatus());
            setText(audition, editor.auditioning() ? "Stop" : "Audition");
            cut.setEnabled(editor.canCut());
            delete.setEnabled(editor.canMoveMarker());
            undo.setEnabled(editor.canUndo());
        }
    }

    private void chooseSliceMap(RoutSliceEditor editor, RoutSampler.Source source) {
        String[] choices = source.sample.markers.isEmpty()
                ? new String[]{"Detect Transients", "Equal Slices"}
                : new String[]{"Detect Transients", "Equal Slices", "WAV Cues"};
        menu().setTitle("Slice map").setItems(choices, (dialog, index) -> {
            if (sliceEditor != editor) return;
            if (index == 0) chooseSliceDetection(editor, source.sample);
            else if (index == 1) chooseGrid(editor, source);
            else editor.setMap(source.sample.markers);
        }).setNegativeButton("Cancel", null).show();
    }

    private String slicePreRollLabel(RoutSampler sampler, int zone) {
        int value = sampler.value(zone, RoutSampler.Control.PRE_ROLL, engine.clips, SystemClock.uptimeMillis());
        return "Pre-roll " + value + " ms";
    }

    private void editSlicePreRoll(RoutSliceEditor editor, RoutSampler sampler, int zone, Button button) {
        RoutSampler.Control control = RoutSampler.Control.PRE_ROLL;
        int initial = sampler.value(zone, control, engine.clips, SystemClock.uptimeMillis());
        editor.stopPreview();
        LinearLayout body = controlPanel(LinearLayout.VERTICAL);
        addUpperSlider(body, "Lead-in", control.min, control.max, initial, RoutSampler.initial(zone, control), value -> value + " ms", value -> {
            if (sliceEditor != editor) return;
            long now = SystemClock.uptimeMillis();
            int previous = sampler.value(zone, control, engine.clips, now);
            engine.clips.record(RoutParameterClips.brush(zone, control), now, previous, value);
            sampler.set(zone, control, value);
            setText(button, slicePreRollLabel(sampler, zone));
            editor.invalidate();
            nextFrame();
        });
        menu().setTitle("Pre-roll").setView(body).setPositiveButton("Done", null).show();
    }

    private void chooseSlice(RoutSliceEditor editor) {
        String[] choices = new String[editor.count()];
        Arrays.setAll(choices, editor::choiceLabel);
        menu().setTitle("Select slice").setSingleChoiceItems(choices, editor.selected(), (dialog, index) -> {
            if (sliceEditor == editor) editor.select(index);
        }).setNegativeButton("Cancel", null).show();
    }

    private void chooseSliceAssignment(RoutSliceEditor editor, RoutPercussion kit, int zone, int target,
                                       RoutSampler.Source[] currentSource) {
        menu().setTitle("Assign slices").setItems(new String[]{"Assign to Node", "Map Next Six"}, (dialog, which) -> {
            if (sliceEditor != editor) return;
            if (which == 0) {
                String[] nodes = new String[RoutPercussion.PADS];
                Arrays.setAll(nodes, RoutPercussion::nodeName);
                menu().setTitle("Assign " + editor.selectionLabel()).setItems(nodes, (choice, node) ->
                        assignSliceDraft(editor, kit, zone, target, currentSource, node, 1))
                        .setNegativeButton("Cancel", null).show();
            } else {
                int count = Math.min(RoutPercussion.PADS, editor.count() - editor.selected());
                menu().setTitle(count == 1 ? "Map slice to N1" : "Map slices to N1–N" + count)
                        .setMessage("Assign from the selected slice. Node brush and mixer settings are kept.")
                        .setPositiveButton("Map", (choice, button) ->
                                assignSliceDraft(editor, kit, zone, target, currentSource, 0, count))
                        .setNegativeButton("Cancel", null).show();
            }
        }).setNegativeButton("Cancel", null).show();
    }

    private void assignSliceDraft(RoutSliceEditor editor, RoutPercussion kit, int zone, int target,
                                  RoutSampler.Source[] currentSource, int firstNode, int count) {
        RoutSampler sampler = kit.sampler;
        if (sliceEditor != editor || engine.percussion != kit || sampler.source(zone) != currentSource[0]) {
            toast("The WAV changed. Open Slice Edit again to assign slices.");
            return;
        }
        editor.stopPreview();
        rememberUndo();
        List<RoutWavCues.Cue> markers = editor.markers();
        RoutSampler.Source draft = currentSource[0].markers().equals(markers)
                ? currentSource[0] : currentSource[0].withMarkers(markers);
        long now = SystemClock.uptimeMillis();
        int[] previous = new int[count];
        for (int i = 0; i < count; i++) {
            previous[i] = sampler.value(firstNode + i, RoutSampler.Control.SLICE, engine.clips, now);
        }
        int assigned = sampler.assignSlices(draft, target == RoutSampler.BANK_SOURCE, editor.selected(), firstNode, count);
        currentSource[0] = sampler.source(zone);
        for (int i = 0; i < assigned; i++) {
            int node = firstNode + i;
            engine.clips.record(RoutParameterClips.brush(node, RoutSampler.Control.SLICE), now, previous[i],
                    sampler.get(node, RoutSampler.Control.SLICE));
        }
        toast(assigned == 1 ? "Slice assigned to " + RoutPercussion.nodeName(firstNode)
                : "Slices assigned to N1–N" + assigned);
        updateAfterLoopEdit(now);
    }

    private void chooseSliceDetection(RoutSliceEditor editor, RoutSliceSample sample) {
        String[] labels = {"Low", "Normal", "High"};
        for (int i = 0; i < labels.length; i++) labels[i] += "  ·  " + sample.detected(i).length + " slices";
        menu().setTitle("Transient sensitivity").setItems(labels, (dialog, index) -> {
            if (sliceEditor == editor) editor.setMap(RoutSampler.markersAt(sample.detected(index)));
        }).setNegativeButton("Cancel", null).show();
    }

    private void chooseGrid(RoutSliceEditor editor, RoutSampler.Source source) {
        int[] sizes = {4, 8, 16, 32, 64};
        String[] labels = {"4", "8", "16", "32", "64"};
        menu().setTitle("Equal slices").setItems(labels, (dialog, index) -> {
            if (sliceEditor == editor) editor.setMap(source.grid(sizes[index]));
        }).setNegativeButton("Cancel", null).show();
    }

    private void editSliceMarker(RoutSliceEditor editor) {
        String[] options = editor.canMoveMarker() ? new String[]{"Name", "Set Position"} : new String[]{"Name"};
        menu().setTitle("Marker " + editor.selectionLabel()).setItems(options, (dialog, which) -> {
            if (sliceEditor != editor) return;
            if (which == 0) nameSlice(editor);
            else enterSliceMarkerPosition(editor);
        }).setNegativeButton("Cancel", null).show();
    }

    private void enterSliceMarkerPosition(RoutSliceEditor editor) {
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setText(editor.markerPosition());
        PanelStyle.menuInput(input, thorBuild());
        RoutDialog dialog = menu().setTitle("Marker position in milliseconds").setView(input)
                .setPositiveButton("Set", null).setNegativeButton("Cancel", null).create();
        Button apply = dialog.getButton(RoutDialog.BUTTON_POSITIVE);
        apply.setOnClickListener(view -> {
            if (sliceEditor != editor) {
                dialog.dismiss();
                return;
            }
            try {
                double milliseconds = Double.parseDouble(input.getText().toString().trim().replace(',', '.'));
                if (editor.setMarkerPosition(milliseconds)) {
                    dialog.dismiss();
                    return;
                }
            } catch (NumberFormatException ignored) {
                // Empty or invalid input stays open for correction.
            }
            input.setError("Enter a time between the neighboring markers.");
        });
        showNumberDialog(dialog, input, apply, true);
    }

    private void nameSlice(RoutSliceEditor editor) {
        android.widget.EditText name = new android.widget.EditText(this);
        name.setSingleLine();
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(23)});
        name.setText(editor.markerName());
        name.selectAll();
        menu().setTitle("Slice name").setView(name).setPositiveButton("Save", (dialog, which) ->
                editor.rename(name.getText().toString())).setNegativeButton("Cancel", null).show();
    }

    private static final class SliceExport {
        final RoutSliceSample sample;
        final List<RoutWavCues.Cue> markers;

        SliceExport(RoutSliceSample sample, List<RoutWavCues.Cue> markers) {
            this.sample = sample;
            this.markers = markers;
        }
    }

    private void exportSliceWav(RoutSliceSample sample, String name, List<RoutWavCues.Cue> markers) {
        if (sliceEditor != null) sliceEditor.stopPreview();
        pendingSliceExport = new SliceExport(sample, markers);
        String stem = RoutWebShare.isWav(name) ? name.substring(0, name.length() - 4) : name;
        Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("audio/wav").putExtra(Intent.EXTRA_TITLE, stem + " - slices.wav");
        openFiles(save, RoutDocuments.DOCUMENTS, SAVE_SLICE_WAV);
    }

    private void saveSliceWav(Uri uri) {
        SliceExport export = pendingSliceExport;
        pendingSliceExport = null;
        if (export == null) return;
        runSceneWork("Could not save the WAV copy", () -> {
            try (java.io.OutputStream out = getContentResolver().openOutputStream(uri, "w")) {
                scenes.sliceSamples.writeMarkedWav(export.sample, out, export.markers);
            }
            return export.markers.size();
        }, count -> toast("Saved WAV copy · " + count + " slices"));
    }

    private void recordClipMix(int bank, boolean synth, int strip, int control, int previous, int value) {
        banks[bank].clips.record(RoutParameterClips.mix(synth, strip, control), SystemClock.uptimeMillis(), previous, value);
        nextFrame();
    }

    RoutParameterClips parameterClips() { return engine.clips; }

    void refreshEngineClip() { nextFrame(); }

    private void refreshParameterClipButtons() {
        if (engine == null) return;
        RoutParameterClips clips = engine.clips;
        String text = clips.recording ? "CLIP REC" : clips.playing ? "CLIP " + (clips.selected + 1) : "Clips";
        if (sceneClips != null) setText(sceneClips, text);
        if (percClips != null) setText(percClips, text);
        if (synthClips != null) setText(synthClips, text);
        if (clipRewindButton != null) clipRewindButton.setEnabled(clips.running() && !clips.recording);
        if (clipBackButton != null) {
            setText(clipBackButton, clips.recording ? "Back to Clip" : "Control Clip");
            clipStopButton.setVisibility(clips.recording ? View.VISIBLE : View.GONE);
        }
    }

    private void finishParameterRecording() {
        long now = SystemClock.uptimeMillis();
        engine.clips.finishRecording(now);
        refreshParameterClipButtons();
        updateAfterLoopEdit(now);
    }

    private void showParameterClips() {
        BankView view = currentBankView();
        boolean editing = view != null && (view.overlay == BankOverlay.SAMPLE_EDITOR || view.overlay == BankOverlay.EDITOR
                || view.overlay == BankOverlay.MIXER && (view.page == PercPage.INSERTS || view.page == PercPage.MIX || view.page == PercPage.SENDS));
        BankView editor = null;
        if (editing) {
            editor = view;
        } else if (engine.sampleMode()) {
            editor = new BankView(PercPage.SOUND, BankOverlay.SAMPLE_EDITOR, null, null, samplePage);
        } else if (engine.noteMode()) {
            if (engine.synthMode()) synthEditPage = RoutDrumEditor.Page.HIT;
            else drumEditPage = RoutDrumEditor.Page.HIT;
            editor = new BankView(PercPage.SOUND, BankOverlay.EDITOR, null, null, samplePage);
        }
        showControlClipPanel(editor);
    }

    private void closeControlClip() {
        PercPage page = currentNotePage();
        if ((activeThorPage == THOR_PERC || activeThorPage == THOR_SYNTH)
                && (page == PercPage.INSERTS || page == PercPage.MIX || page == PercPage.EQ || page == PercPage.SENDS)) {
            selectNotePage(PercPage.SOUND);
        } else {
            closeUpperPanel();
        }
    }

    private void showControlClipPanel(BankView editor) {
        RoutParameterClips clips = engine.clips;
        LinearLayout panel = makeUpperPanel("CONTROL CLIP  /  BANK " + RoutPercussion.bankName(activeBank),
                this::closeControlClip);
        LinearLayout slots = controlPanel(LinearLayout.HORIZONTAL);
        for (int i = 0; i < RoutParameterClips.SLOTS; i++) {
            int slot = i;
            String text = "CLIP " + (i + 1) + (clips.points(i) > 0 ? "  •" : "");
            Button button = action(slots, text, () -> {
                if (slot == clips.selected) return;
                rememberUndo();
                long now = SystemClock.uptimeMillis();
                clips.select(slot, now);
                updateAfterLoopEdit(now);
                showControlClipPanel(editor);
            });
            PanelStyle.tab(button, clips.selected == slot, PanelStyle.ACCENT);
        }
        addPanelBelow(panel, slots, -1);
        addUpperSlider(panel, "LENGTH", 1, 120, clips.length() / 250, RoutParameterClips.DEFAULT_LENGTH / 250,
                steps -> String.format(Locale.US, "%.2f s", steps / 4f),
                steps -> clips.setLength(steps * 250, SystemClock.uptimeMillis()));
        LinearLayout transport = controlPanel(LinearLayout.HORIZONTAL);
        Button record = action(transport, clips.recording ? "Stop Rec" : "Record", () -> {
            if (clips.recording) {
                finishParameterRecording();
                if (editor != null) reopenBankView(editor);
                else showControlClipPanel(editor);
            } else if (editor != null) {
                rememberUndo();
                long now = SystemClock.uptimeMillis();
                clips.startRecording(now);
                reopenBankView(editor);
                updateAfterLoopEdit(now);
            }
        });
        record.setEnabled(clips.recording || editor != null);
        PanelStyle.toggle(record, clips.recording, RECORD);
        action(transport, "Edit Controls", () -> reopenBankView(editor)).setEnabled(editor != null);
        Button play = action(transport, clips.playing ? "Play On" : "Play Off", () -> {
            rememberUndo();
            long now = SystemClock.uptimeMillis();
            if (clips.playing) clips.stop(); else clips.play(now);
            updateAfterLoopEdit(now);
            showControlClipPanel(editor);
        });
        PanelStyle.toggle(play, clips.playing, PanelStyle.ACCENT);
        clipRewindButton = action(transport, "Rewind", () -> {
            if (!clips.running() || clips.recording) return;
            long now = SystemClock.uptimeMillis();
            clips.restart(now);
            controlClipTimeline.advance(now);
            updateAfterLoopEdit(now);
        });
        clipRewindButton.setEnabled(clips.running() && !clips.recording);
        action(transport, "Clear", () -> menu().setTitle("Clear clip " + (clips.selected + 1) + "?")
                .setPositiveButton("Clear", (view, which) -> {
                    rememberUndo();
                    long now = SystemClock.uptimeMillis();
                    clips.finishRecording(now);
                    clips.clear();
                    updateAfterLoopEdit(now);
                    showControlClipPanel(editor);
                }).setNegativeButton("Cancel", null).show()).setEnabled(clips.points(clips.selected) > 0);
        addPanelBelow(panel, transport, -1);
        controlClipTimeline = new RoutClipTimeline(this, clips, laneColors);
        LinearLayout.LayoutParams timeline = new LinearLayout.LayoutParams(-1, 0, 1);
        timeline.topMargin = dp(10);
        panel.addView(controlClipTimeline, timeline);
        controlClipTimeline.advance(SystemClock.uptimeMillis());
        nextFrame();
    }

    private void refreshCellActions(Button move, Button edit, Button browse, boolean moving) {
        setText(move, moving ? "Done" : "Move cells");
        PanelStyle.toggle(move, moving, PanelStyle.ACCENT);
        edit.setEnabled(!moving);
        browse.setEnabled(!moving);
    }

    private void refreshPercTabs() {
        if (percTempo == null) return;
        refreshTempoTabs();
        for (PercPage page : PercPage.values()) {
            PanelStyle.tab(percTabs[page.ordinal()], page == percPage, PanelStyle.ACCENT);
        }
        for (RoutPercussionMix.Bus bus : RoutPercussionMix.BUSES) {
            PanelStyle.tab(effectTabs[bus.ordinal()], bus == editingBus, PanelStyle.ACCENT);
        }
        if (percHighPass != null) PanelStyle.tab(percHighPass, highPassPlot != null, PanelStyle.ACCENT);
        if (synthDelay != null) {
            PanelStyle.tab(synthHighPass, highPassPlot != null, PanelStyle.ACCENT);
            PanelStyle.tab(synthDuck, editingBus == RoutPercussionMix.Bus.DUCK, PanelStyle.ACCENT);
            PanelStyle.tab(synthDelay, editingBus == RoutPercussionMix.Bus.DELAY, PanelStyle.ACCENT);
            PanelStyle.tab(synthReverb, editingBus == RoutPercussionMix.Bus.REVERB, PanelStyle.ACCENT);
            PanelStyle.tab(synthEnsemble, editingSynthEffect == SynthEffect.ENSEMBLE, PanelStyle.ACCENT);
            PanelStyle.tab(synthDrive, editingSynthEffect == SynthEffect.DRIVE, PanelStyle.ACCENT);
        }
    }

    private void refreshTempoTabs() {
        if (percTempo == null || synthTempo == null) return;
        String label = "BPM " + tempoClock.bpm;
        setText(percTempo, label);
        setText(synthTempo, label);
        PanelStyle.tab(percTempo, editingTempo, PanelStyle.ACCENT);
        PanelStyle.tab(synthTempo, editingTempo, PanelStyle.ACCENT);
    }

    void rememberUndo() {
        scheduleWorkingSession();
        edits.record(new EditState(snapshotScene(), currentScene));
        refreshHistoryButtons();
    }

    private void refreshHistoryButtons() {
        if (undoButton == null || redoButton == null) return;
        boolean chain = chainOverlay;
        undoButton.setEnabled(chain ? chainEditorVisible && chainEdits.available(false) : edits.available(false));
        redoButton.setEnabled(chain ? chainEditorVisible && chainEdits.available(true) : edits.available(true));
    }

    private void rememberChainEdit() {
        chainEdits.record(new RoutSceneChain(chainSteps, chainLoops));
        refreshHistoryButtons();
    }

    private void stepHistory(boolean forward) {
        if (chainOverlay) {
            if (!chainEditorVisible) return;
            RoutSceneChain chain = chainEdits.move(forward, new RoutSceneChain(chainSteps, chainLoops),
                    (a, b) -> a.loop == b.loop && a.steps.equals(b.steps));
            if (chain != null) {
                chainSteps.clear();
                chainSteps.addAll(chain.steps);
                setChainDraftLoop(chain.loop);
                showChainEditor();
            }
            refreshHistoryButtons();
            return;
        }
        long now = SystemClock.uptimeMillis();
        finishKeyCapture(now, false);
        EditState current = new EditState(snapshotScene(), currentScene);
        EditState saved = edits.move(forward, current, EditState::sameEdit);
        if (saved != null) {
            clearChain();
            BankView view = currentBankView();
            RoutModPatchView patch = modPatch;
            boolean groupsVisible = groupMixPage, wasFollowed = followedMixer;
            int shownBank = mixerBank;
            PercPage shownPage = mixerPage;
            RoutMixerNavigation.Position overview = bankMeters != null ? mixerNavigation.position() : null;
            rememberBankFocus();
            cancelBankTouch(now);
            applyHistory(current.scene, saved.scene, now);
            setCurrentScene(saved.entry);
            if (overview != null) {
                showBankMixer(groupsVisible, wasFollowed);
                mixerNavigation.restore(overview, activeBank);
            } else if (wasFollowed && shownBank >= 0 && shownPage != null) {
                showStripMixer(shownBank, shownPage, true);
            } else if (patch != null && activeThorPage == THOR_MIDI_CC) showModMap(patch);
            else reopenBankView(view);
            updateAfterLoopEdit(now);
        }
        refreshHistoryButtons();
    }

    private void applyHistory(GestureScenes.Scene current, GestureScenes.Scene saved, long now) {
        scenePhrase = saved.phrase;
        if (saved.bpm != tempoClock.bpm) setGlobalTempoClock(saved.bpm, now);
        masterLevel = saved.master;
        percussionAudio.setMaster(masterLevel);
        setBankAssignments(saved.groups, now);
        percEffects = saved.effects;
        zFullScale = saved.zRange;
        getPreferences(MODE_PRIVATE).edit().putInt("globalBpm", saved.bpm)
                .putInt("percMaster", masterLevel).putInt("zFullScalePx", zFullScale).apply();
        for (int i = 0; i < banks.length; i++) {
            GestureScenes.Scene next = saved.bank(i);
            if (!GestureScenes.Scene.sameBankEdit(current.bank(i), next)) {
                applyBankEdit(i, next, now, false);
            }
        }
        updatePercussionEffects();
        syncPercussionAudio();
        showBank(activeBank);
        refreshTempoTabs();
    }

    private void applyBankEdit(int index, GestureScenes.Scene saved, long now, boolean replaceBank) {
        boolean keepPaused = pathTransportPaused && !GestureEngine.anyPathPlaying(banks);
        GestureEngine bank = banks[index];
        RoutPercussion oldKit = bank.percussion;
        RoutSynth oldSynth = bank.synth;
        setModulation(bank, saved == null ? RoutModulation.Config.DEFAULT : saved.modulation);
        RoutPercussion kit = saved == null ? null : saved.percussion;
        RoutSynth synth = saved == null ? null : saved.synth;
        boolean modeChanged = bank.percussionMode() != (kit != null && kit.enabled)
                || bank.sampleMode() != (kit != null && kit.enabled && kit.sampler.enabled)
                || bank.synthMode() != (synth != null && synth.enabled);
        boolean percussionRoutingChanged = bank.percussionMode() && (modeChanged
                || oldKit.output != kit.output || !Arrays.equals(oldKit.midiNotes, kit.midiNotes));
        boolean retime = modeChanged || bank.percussionMode() && !Arrays.equals(oldKit.grids, kit.grids)
                || bank.synthMode() && !Arrays.equals(oldSynth.grids, synth.grids);
        if (retime) bank.capturePlaybackPhases(now);
        if (replaceBank) bank.pause(now);
        if (modeChanged || percussionRoutingChanged || replaceBank) {
            if (!bank.noteMode()) sendMidi(bank.silenceMidi(midiBytes));
            releaseBankNotes(index);
            if (oldKit != null) oldKit.kitGeneration.cancel();
        }
        if (kit == null || oldKit == null) bank.percussion = kit == null ? null : kit.copy();
        else if (!oldKit.sameSettings(kit)) oldKit.applySettings(kit);
        if (synth == null || oldSynth == null) bank.synth = synth == null ? null : synth.copy();
        else if (!oldSynth.sameSettings(synth)) oldSynth.applySettings(synth);
        bank.setBankMuted(saved != null && saved.muted);
        RoutParameterClips clips = saved == null ? new RoutParameterClips() : saved.clips;
        if (replaceBank || !bank.clips.same(clips)) {
            bank.clips = clips.copy();
            bank.clips.restart(now);
        }
        if (saved == null) bank.clearRecordedLoops(now);
        else if (replaceBank) bank.load(saved.takes, saved.groupMotions, saved.groupBlends, now);
        else {
            if (retime) bank.rebaseNoteClock(now);
            bank.applyEdits(saved.takes, saved.groupMotions, saved.groupBlends, now);
        }
        if (keepPaused) bank.pause(now);
    }

    private void replaceHistoryScene(RoutSceneLibrary.Entry old, RoutSceneLibrary.Entry replacement) {
        edits.forEach(edit -> {
            if (edit.entry != null && edit.entry.file.equals(old.file)) edit.entry = replacement;
        });
    }

    private int soundSlot() { return engine.synthMode() ? Math.max(0, selection) : mixerPad(); }

    void copyAssignedSound(int slot) {
        if (!engine.noteMode()) return;
        String source = engine.synthMode() ? pathAddress(slot) : nodeAddress(slot);
        copySoundTo(new RoutClipboard.Sound(source, engine, slot));
    }

    void copyBrowserSound(int slot, boolean melodic, RoutDrumPresets.Preset preset) {
        if (preset == null) copyAssignedSound(slot);
        else copySoundTo(new RoutClipboard.Sound(preset.name, melodic, preset.patch, preset.name));
    }

    private void copySoundTo(RoutClipboard.Sound sound) {
        if (!sound.canPaste(engine)) return;
        copyToClipboard(sound);
        showSoundDestinations(sound);
    }

    private void showSoundDestinations(RoutClipboard.Sound sound) {
        new SoundDestinations(sound).show();
    }

    private final class SoundDestinations {
        private final RoutClipboard.Sound sound;
        private final Button[] bankKeys = new Button[banks.length];
        private final Button[] include = new Button[3];
        private final Button[] exact = new Button[GestureEngine.LANES];
        private final Button[] variations = new Button[GestureEngine.LANES];
        private int target = activeBank;
        private int parts = RoutClipboard.SOUND;
        private TextView status;
        private View variationLabel, variationRow, rangeCard;

        SoundDestinations(RoutClipboard.Sound sound) { this.sound = sound; }

        void show() {
            LinearLayout body = controlPanel(LinearLayout.VERTICAL);
            ScrollView scroll = new ScrollView(GestureActivity.this);
            scroll.addView(body);
            RoutDialog.Builder builder = menu().upperEditor(GestureActivity.this)
                    .setTitle("Copy to…  /  " + sound.source).setView(scroll);
            if (!thorBuild()) builder.setNegativeButton("Done", null);
            RoutDialog dialog = builder.create();
            LinearLayout bankRow = controlPanel(LinearLayout.HORIZONTAL);
            for (int i = 0; i < bankKeys.length; i++) {
                int index = i;
                String letter = RoutPercussion.bankName(index);
                bankKeys[i] = action(bankRow, letter, () -> { target = index; refresh(); });
                bankKeys[i].setContentDescription("Destination bank " + letter);
            }
            addPanelBelow(body, bankRow, -1);
            LinearLayout scopeRow = controlPanel(LinearLayout.HORIZONTAL);
            String[] titles = {"Sound", "Mix", "Sends"};
            for (int i = 0; i < titles.length; i++) {
                int bit = 1 << i;
                include[i] = action(scopeRow, titles[i], () -> { parts ^= bit; refresh(); });
                include[i].setContentDescription("Include " + titles[i]);
            }
            addPanelBelow(body, scopeRow, -1);
            status = label("", 13, MUTED);
            body.addView(status);
            body.addView(label("PASTE", 13, INK));
            addPanelBelow(body, slots(exact, false), -1);
            variationLabel = label("PASTE WITH VARIATION", 13, INK);
            body.addView(variationLabel);
            variationRow = slots(variations, true);
            addPanelBelow(body, variationRow, -1);
            TextView readout = label(soundVariationPercent + "%", 16, INK);
            SeekBar range = slider(24, progress -> {
                soundVariationPercent = progress + 1;
                readout.setText(soundVariationPercent + "%");
            });
            range.setContentDescription("Variation range");
            range.setProgress(soundVariationPercent - 1);
            LinearLayout card = PopupInk.parameterBox(label("Variation range", 11, MUTED), readout, range);
            BoxTouch.bind(card, () -> range.setProgress(7), card.getChildAt(0), readout, range);
            rangeCard = card;
            addPanelBelow(body, card, -1);
            refresh();
            soundDestinationDialog = dialog;
            dialog.setOnDismissListener(ignored -> {
                if (soundDestinationDialog == dialog) soundDestinationDialog = null;
            });
            dialog.show();
        }

        private LinearLayout slots(Button[] buttons, boolean vary) {
            LinearLayout row = controlPanel(LinearLayout.HORIZONTAL);
            for (int i = 0; i < buttons.length; i++) {
                int slot = i;
                buttons[i] = action(row, "", () -> paste(slot, vary));
            }
            return row;
        }

        private void refresh() {
            for (int i = 0; i < bankKeys.length; i++) {
                boolean eligible = sound.canPaste(banks[i], parts);
                bankKeys[i].setEnabled(eligible);
                PanelStyle.tab(bankKeys[i], target == i && eligible, PanelStyle.ACCENT);
                bankKeys[i].setAlpha(eligible ? 1f : .35f);
            }
            for (int i = 0; i < include.length; i++) {
                boolean enabled = i == 0 || sound.hasStrip();
                include[i].setEnabled(enabled);
                PanelStyle.tab(include[i], (parts & (1 << i)) != 0, PanelStyle.ACCENT);
                include[i].setAlpha(enabled ? 1f : .35f);
            }
            boolean eligible = sound.canPaste(banks[target], parts);
            boolean vary = (parts & RoutClipboard.SOUND) != 0 && sound.hasVariation();
            for (int i = 0; i < exact.length; i++) {
                String address = stripAddress(target, i);
                String slot = banks[target].synthMode() ? RoutPercussion.pathName(i) : RoutPercussion.nodeName(i);
                int color = banks[target].synthMode() ? laneColors[i] : INK;
                setSlot(exact[i], slot, "Paste to " + address, color, eligible);
                setSlot(variations[i], slot, "Paste variation to " + address, color, eligible && vary);
            }
            int visibility = vary ? View.VISIBLE : View.GONE;
            variationLabel.setVisibility(visibility);
            variationRow.setVisibility(visibility);
            rangeCard.setVisibility(visibility);
            status.setText(parts == 0 ? "Choose what to paste" : !eligible ? "Choose a compatible bank"
                    : "Destination  ·  Bank " + RoutPercussion.bankName(target));
        }

        private void setSlot(Button key, String slot, String description, int color, boolean enabled) {
            key.setText(slot);
            key.setContentDescription(description);
            key.setEnabled(enabled);
            key.setTextColor(color);
            key.setAlpha(enabled ? 1f : .35f);
        }

        private void paste(int slot, boolean vary) {
            if (!sound.canPaste(banks[target], parts)) { refresh(); return; }
            RoutClipboard.Sound result = vary
                    ? sound.varied(java.util.concurrent.ThreadLocalRandom.current(), soundVariationPercent) : sound;
            String address = stripAddress(target, slot);
            boolean changed = pasteSound(result, target, slot, parts);
            refresh();
            status.setText(changed ? (vary ? "Variation pasted to " : "Pasted to ") + address
                    : address + " already matches");
        }
    }


    private void showClipboard() {
        GestureEngine bank = engine;
        int bankIndex = activeBank;
        GestureEngine.Lane lane = selection >= 0 ? bank.lanes[selection] : bank.freeLane();
        int soundSlot = soundSlot();
        String pathSlot = lane == null ? "" : pathAddress(lane.index);
        String soundSlotName = bank.synthMode() ? pathAddress(soundSlot) : nodeAddress(soundSlot);
        String bankName = RoutPercussion.bankName(bankIndex);
        LinearLayout rows = controlPanel(LinearLayout.VERTICAL);
        RoutDialog dialog = menu().setTitle(clipboard == null ? "Clipboard" : "Clipboard  /  " + clipboard.source)
                .setView(rows).setNegativeButton("Close", null).create();

        RoutClipboard.Path path = clipboard instanceof RoutClipboard.Path ? (RoutClipboard.Path) clipboard : null;
        addClipboardRow(rows, dialog, "Copy path " + pathSlot, lane != null && lane.duration > 0,
                () -> {
                    if (lane.duration > 0) copyToClipboard(new RoutClipboard.Path(pathSlot, bank, lane));
                },
                (lane != null && lane.duration > 0 ? "Paste over " : "Paste path ") + pathSlot,
                path != null && path.canPaste(bank, lane), () -> pastePath(path, bank, lane));
        RoutClipboard.Sound sound = clipboard instanceof RoutClipboard.Sound ? (RoutClipboard.Sound) clipboard : null;
        if (bank.noteMode()) {
            addClipboardRow(rows, dialog, "Copy sound " + soundSlotName, true,
                    () -> {
                        if (engine == bank && bank.noteMode()) copyAssignedSound(soundSlot);
                    },
                    "Paste sound " + soundSlotName, sound != null && sound.canPaste(bank),
                    () -> { if (engine == bank) pasteSound(sound, bankIndex, soundSlot, RoutClipboard.SOUND); });
        }
        if (sound != null) {
            LinearLayout targets = controlPanel(LinearLayout.HORIZONTAL);
            action(targets, "Paste sound to…", () -> { dialog.dismiss(); showSoundDestinations(sound); });
            addPanelBelow(rows, targets, -1);
        }
        RoutClipboard.Bank bankCopy = clipboard instanceof RoutClipboard.Bank ? (RoutClipboard.Bank) clipboard : null;
        addClipboardRow(rows, dialog, "Copy bank " + bankName, true,
                () -> copyToClipboard(new RoutClipboard.Bank(bankName, snapshotBank(bank))),
                "Paste over bank " + bankName, bankCopy != null, () -> pasteBank(bankCopy, bankIndex));
        dialog.show();
    }

    private void addClipboardRow(LinearLayout rows, RoutDialog dialog, String copyLabel, boolean copyEnabled,
                                 Runnable copy, String pasteLabel, boolean pasteEnabled, Runnable paste) {
        LinearLayout row = controlPanel(LinearLayout.HORIZONTAL);
        action(row, copyLabel, () -> { dialog.dismiss(); copy.run(); }).setEnabled(copyEnabled);
        action(row, pasteLabel, () -> { dialog.dismiss(); paste.run(); }).setEnabled(pasteEnabled);
        addPanelBelow(rows, row, -1);
    }

    private void copyToClipboard(RoutClipboard item) {
        clipboard = item;
        if (showHelpers) touchReadout.setText("Copied " + item.source);
    }

    private void pastePath(RoutClipboard.Path clip, GestureEngine bank, GestureEngine.Lane lane) {
        if (engine != bank || !clip.canPaste(bank, lane)) return;
        long now = SystemClock.uptimeMillis();
        rememberUndo();
        clip.paste(bank, lane, now);
        selection = lane.index;
        if (bank.synthMode()) refreshSynthPage();
        updateAfterLoopEdit(now);
    }

    private boolean pasteSound(RoutClipboard.Sound clip, int target, int slot, int parts) {
        GestureEngine bank = banks[target];
        if (!clip.changes(bank, slot, parts)) return false;
        rememberUndo();
        clip.paste(bank, slot, parts);
        if (bank == engine) {
            BankView view = currentBankView();
            if (bank.synthMode()) refreshSynthPage();
            else refreshPercussionPanel();
            if (slot == soundSlot()) {
                if (soundBrowser != null) {
                    if (bank.synthMode()) openSoundPresets(true, null);
                    else soundBrowser.assignedSound(bank.percussion.patches[slot]);
                } else if (view != null && view.overlay != BankOverlay.NONE) {
                    reopenBankView(view);
                }
            }
        }
        updateAfterLoopEdit(SystemClock.uptimeMillis());
        return true;
    }

    private void pasteBank(RoutClipboard.Bank clip, int index) {
        if (index != activeBank) return;
        long now = SystemClock.uptimeMillis();
        BankView view = currentBankView();
        finishKeyCapture(now, false);
        rememberUndo();
        rememberBankFocus();
        cancelBankTouch(now);
        applyBankEdit(index, clip.state, now, true);
        showBank(index);
        reopenBankView(view);
        syncPercussionAudio();
        updateAfterLoopEdit(now);
    }

    private BankView currentBankView() {
        if (controlClipTimeline != null) return null;
        if (activeThorPage != THOR_PERC && activeThorPage != THOR_SYNTH) return null;
        PercPage page = activeThorPage == THOR_PERC ? percPage : synthPage;
        BankOverlay overlay = BankOverlay.NONE;
        if (editingTempo) overlay = BankOverlay.TEMPO;
        else if (editingOutput) overlay = BankOverlay.OUTPUT;
        else if (highPassPlot != null) overlay = BankOverlay.HIGH_PASS;
        else if (editingBus != null) overlay = BankOverlay.EFFECT;
        else if (editingSynthEffect != null) overlay = BankOverlay.SYNTH_EFFECT;
        else if (sampleNodePanel != null) overlay = BankOverlay.SAMPLE_EDITOR;
        else if (drumEditor != null) overlay = BankOverlay.EDITOR;
        else if (soundBrowser != null || sampleSoundPanel != null) overlay = BankOverlay.BROWSER;
        else if (upperPanel != null && (page == PercPage.INSERTS || page == PercPage.MIX || page == PercPage.EQ || page == PercPage.SENDS)) {
            overlay = BankOverlay.MIXER;
        }
        BankView view = new BankView(page, overlay, editingBus, editingSynthEffect, samplePage);
        view.insertStrip = insertStrip;
        return view;
    }

    private void reopenBankView(BankView view) {
        if (view == null || !engine.noteMode()) return;
        boolean melodic = engine.synthMode();
        showThorPage(melodic ? THOR_SYNTH : THOR_PERC);
        if (view.overlay == BankOverlay.MIXER) {
            showNotePage(view.page);
            if (view.page == PercPage.INSERTS && view.insertStrip >= 0) showInsertEditor(activeBank, view.insertStrip);
            return;
        }
        if (melodic) {
            synthPage = view.page;
            refreshSynthPage();
        } else {
            percPage = view.page;
            refreshPercussionPanel();
        }
        switch (view.overlay) {
            case TEMPO: showNoteTempo(); break;
            case OUTPUT:
                showAudioOutput();
                break;
            case HIGH_PASS: showHighPass(); break;
            case EFFECT:
                if (!melodic || view.bus != RoutPercussionMix.Bus.DRUM) {
                    showPercussionEffect(view.bus);
                }
                break;
            case SYNTH_EFFECT:
                if (melodic) showSynthEffect(view.synthEffect);
                break;
            case EDITOR:
                if (currentSampleKit() != null) showSampleNode(samplePage); else showSoundEditor(melodic);
                break;
            case SAMPLE_EDITOR:
                if (currentSampleKit() != null) showSampleNode(view.samplePage); else showSoundEditor(melodic);
                break;
            case BROWSER:
                if (engine.sampleMode()) showSampleSounds(); else openSoundPresets(melodic, null);
                break;
            default: break;
        }
    }

    private void rememberBankFocus() {
        bankSelections[activeBank] = selection;
        bankPads[activeBank] = selectedPad;
        if (activeThorPage == THOR_LANES) laneEditorSelections[activeBank] = selection;
    }

    private void switchBank(int bank) {
        if (bank == activeBank) return;
        long now = SystemClock.uptimeMillis();
        BankView view = currentBankView();
        if (view == null) view = carriedBankView;
        engine.clips.finishRecording(now);
        finishKeyCapture(now, false);
        rememberBankFocus();
        cancelBankTouch(now);
        closePathBuilder();
        showBank(bank);
        reopenBankView(view);
        carriedBankView = engine.noteMode() ? null : view;
        updateAfterLoopEdit(now);
    }

    private void cancelBankTouch(long now) { cancelBankTouch(now, false); }

    private void cancelBankTouch(long now, boolean keepUpperPanel) {
        scrubStick = rightStickX = rightStickY = 0;
        routeLiveOffset(null, now);
        finishControllerScrub(now);
        rings.releaseAll(now);
        surface.cancelTouches(now);
        if (!keepUpperPanel) {
            closeUpperPanel();
            selectedPad = -1;
            selectedSynthCell = 0;
        }
        movingPercussionNodes = movingSynthCells = false;
        takeoverLane = -1;
    }

    private void showBank(int bank) { showBank(bank, false); }

    private void showBank(int bank, boolean keepUpperPage) {
        activeBank = bank;
        engine = banks[bank];
        selectedPad = bankPads[bank];
        int editorSelection = laneEditorSelections[bank];
        selection = activeThorPage == THOR_LANES && editorSelection >= 0 ? editorSelection : bankSelections[bank];
        int[] palette = engine.percussionMode() ? PERC_COLORS : COLORS;
        System.arraycopy(palette, 0, laneColors, 0, laneColors.length);
        if (engine.noteMode()) surface.updateInstrumentAspect();
        rings.showBank(engine);
        space.showBank(engine);
        refreshSynthSpaceMode();
        if (bankButton != null) {
            bankButton.setText("Bank " + RoutPercussion.bankName(bank));
            touchReadout.setText(grouping ? "Tap lane traces to assign" : "Tap a lane to edit");
            refreshInstrumentTab(keepUpperPage);
            refreshPercussionPanel();
            refreshSynthPage();
            refreshCcPage();
        }
        showMidiConnection();
        refreshCapture();
    }

    private void activateThorPage(int page) {
        if (!thorBuild()) return;
        if (bankPickerVisible) setBankPickerVisible(false);
        showThorPage(page);
    }

    private void showThorPage(int page) { showThorPage(page, page == THOR_SCENES); }

    private void showThorPage(int page, boolean keepUpperPage) {
        int previous = activeThorPage;
        if (previous == THOR_SETUP && page != previous) showSetupDesk(SetupDesk.HOME);
        carriedBankView = null;
        if (controller != null && previous != page && !bankPickerVisible) controller.clearFocus();
        if (page != previous) {
            if (previous == THOR_LANES) laneEditorSelections[activeBank] = selection;
            if (page == THOR_LANES && laneEditorSelections[activeBank] >= 0) {
                selection = laneEditorSelections[activeBank];
            }
            if (page == THOR_SYNTH) synthPage = PercPage.SOUND;
            if (page == THOR_PERC) percPage = PercPage.SOUND;
            if (previous == THOR_CREATE && creatingPath()) closePathBuilder();
            if (padControls() || editingSynthCells()) surface.cancelTouches(SystemClock.uptimeMillis());
            movingPercussionNodes = movingSynthCells = false;
            if (!keepUpperPage) closeUpperPanel();
        }
        activeThorPage = page;
        if (page == THOR_SCENES) refreshSceneLibrary(true);
        if (page == THOR_PERC) {
            if (!keepUpperPage) setSurfaceMode(0);
            refreshPercussionPanel();
        } else if (page == THOR_SYNTH) {
            if (!keepUpperPage) setSurfaceMode(0);
            refreshSynthPage();
        } else if (page == THOR_MIDI_CC) {
            refreshCcPage();
        }
        refreshThorNavigation();
        boolean wasGrouping = grouping;
        if (page == THOR_GROUPS && !wasGrouping) {
            takeoverLane = -1;
            if (creatingPath()) closePathBuilder();
        }
        setGrouping(page == THOR_GROUPS);
        clearAllButton.setVisibility(page == THOR_LANES ? View.VISIBLE : View.INVISIBLE);
        if (wasGrouping != grouping || page == THOR_LANES
                || page == THOR_CREATE || previous == THOR_CREATE) {
            touchReadout.setText(grouping ? "Tap lane traces to assign"
                    : page == THOR_CREATE ? "Select a path to generate"
                    : "Tap a lane to edit");
            refreshLanes();
            refreshEditor();
            invalidateSurface();
        }
        refreshLoopTimeline(selectedLoop());
        refreshMidiIo();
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

    private void buildSynthSpaceModes(FrameLayout surfaces) {
        synthSpacePitch = getPreferences(MODE_PRIVATE).getBoolean("synthSpacePitch", true);
        synthSpaceModes = controlPanel(LinearLayout.HORIZONTAL);
        pitchSpaceTab = button("PITCH");
        pressureSpaceTab = button("PRESSURE");
        pitchSpaceTab.setOnClickListener(view -> setSynthSpacePitch(true));
        pressureSpaceTab.setOnClickListener(view -> setSynthSpacePitch(false));
        synthSpaceModes.addView(pitchSpaceTab, new LinearLayout.LayoutParams(dp(86), -1));
        synthSpaceModes.addView(pressureSpaceTab, new LinearLayout.LayoutParams(dp(100), -1));
        FrameLayout.LayoutParams controls = new FrameLayout.LayoutParams(-2, dp(44), Gravity.TOP | Gravity.END);
        controls.topMargin = dp(8);
        controls.rightMargin = dp(12);
        surfaces.addView(synthSpaceModes, controls);
        refreshSynthSpaceMode();
    }

    private void setSynthSpacePitch(boolean pitch) {
        synthSpacePitch = pitch;
        getPreferences(MODE_PRIVATE).edit().putBoolean("synthSpacePitch", pitch).apply();
        refreshSynthSpaceMode();
    }

    private void refreshSynthSpaceMode() {
        if (synthSpaceModes == null) return;
        synthSpaceModes.setVisibility(spaceMode && engine.synthMode() ? View.VISIBLE : View.GONE);
        PanelStyle.tab(pitchSpaceTab, synthSpacePitch, PanelStyle.ACCENT);
        PanelStyle.tab(pressureSpaceTab, !synthSpacePitch, PanelStyle.ACCENT);
        space.setPitchView(synthSpacePitch);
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
        if (!fieldMode() && movingSynthCells) {
            movingSynthCells = false;
            refreshSynthPage();
        }
        if (!fieldMode() && movingPercussionNodes) {
            movingPercussionNodes = false;
            refreshPercussionPanel();
        }
        if (!fieldMode() && creatingPath()) closePathBuilder();
        if (!fieldMode() && selection >= 0 && engine.lanes[selection].duration == 0
                && (!thorBuild() || activeThorPage != THOR_CREATE)) {
            selection = -1;
        }
        refreshModReminder();
        surface.setVisibility(fieldMode() ? View.VISIBLE : View.GONE);
        refreshGroupLoops();
        refreshRingsCrossfade();
        ringsPanel.setVisibility(ringsMode ? View.VISIBLE : View.GONE);
        space.setVisibility(spaceMode ? View.VISIBLE : View.GONE);
        refreshSynthSpaceMode();
        layoutCaptureActions();
        refreshSurfaceTabs();
        takeoverLane = -1;
        touchReadout.setText(spaceMode ? "Orbit above  ·  select a lane to edit below"
                : ringsMode ? "Scrub above  ·  select a lane to edit below"
                : "Tap a lane to edit");
        updateAfterLoopEdit(now);
    }

    private enum LoopAction { IN, OUT, SHORTER, LONGER, RESTART, REWIND }

    private void addGroupLoopColumn(int group) {
        loopUiState[group] = -1;
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        int side = group == 0 ? Gravity.LEFT : Gravity.RIGHT;
        FrameLayout.LayoutParams position = new FrameLayout.LayoutParams(dp(84), -2, side | Gravity.CENTER_VERTICAL);
        position.leftMargin = position.rightMargin = dp(8);
        ringsPanel.addView(column, position);

        TextView status = loopStatus[group] = label("", 12, INK);
        status.setGravity(Gravity.CENTER);
        status.setMaxLines(3);
        status.setAutoSizeTextTypeUniformWithConfiguration(9, 12, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        column.addView(status, new LinearLayout.LayoutParams(-1, dp(40)));
        String[] labels = {"IN", "OUT", "½", "×2", "RESTART", "REWIND"};
        for (LoopAction command : LoopAction.values()) {
            Button control = button(labels[command.ordinal()]);
            // The face is compact, but the space around it also takes taps.
            control.setBackground(new InsetDrawable(control.getBackground(), dp(3), dp(6), dp(3), dp(6)));
            column.addView(control, new LinearLayout.LayoutParams(-1, dp(44), 1));
            control.setOnClickListener(view -> {
                GestureEngine.GroupLoop loop = groupLoops[group];
                long now = SystemClock.uptimeMillis();
                switch (command) {
                    case IN:
                        if (loop.markIn(percussionAudio.bankGroups, now) && dj44 != null) dj44.touchMarked(group);
                        break;
                    case OUT: loop.markOut(now); break;
                    case SHORTER: loop.resize(-1, now); break;
                    case LONGER: loop.resize(1, now); break;
                    case RESTART: loop.restart(now); break;
                    case REWIND: loop.rewindGroup(percussionAudio.bankGroups, now); break;
                }
                pathsChanged();
            });
            loopButtons[group][command.ordinal()] = control;
            control.setContentDescription("Mix " + (group + 1) + " loop " + command.name());
        }
        TextView readout = loopCrossfade[group] = label("XFADE OFF", 12, MUTED);
        readout.setGravity(Gravity.CENTER);
        readout.setSingleLine();
        readout.setAutoSizeTextTypeUniformWithConfiguration(9, 12, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        column.addView(readout, new LinearLayout.LayoutParams(-1, dp(22)));
    }

    private void refreshRingsCrossfade() {
        if (!ringsMode || loopCrossfade[1] == null) return;
        RoutBankGroups mix = percussionAudio.bankGroups;
        for (int i = 0; i < loopCrossfade.length; i++) {
            TextView readout = loopCrossfade[i];
            int position = i == 0 ? 100 - mix.cross : mix.cross;
            setText(readout, mix.enabled ? "XFADE " + position + "%" : "XFADE OFF");
            readout.setTextColor(mix.enabled ? PanelStyle.TEXT : PanelStyle.DIM);
        }
    }

    private void refreshGroupLoops() {
        for (int i = 0; i < loopStatus.length; i++) {
            if (loopStatus[i] == null) continue;
            GestureEngine.GroupLoop loop = groupLoops[i];
            GestureEngine.GroupLoop.Availability availability = loop.availability(percussionAudio.bankGroups);
            long state = (loop.size.length << 10) | (loop.size.divisions << 4) | (availability.ordinal() << 2)
                    | (loop.marked() ? 1 : 0) | (loop.active() ? 2 : 0);
            if (loopUiState[i] == state) continue;
            loopUiState[i] = state;
            boolean sized = loop.size.length > 0;
            String amount = loop.size.divisions == 0 ? "FULL" : "1/" + (1 << loop.size.divisions);
            String detail;
            if (sized) detail = loop.size.length + " ms";
            else if (loop.marked()) detail = "IN SET";
            else if (availability == GestureEngine.GroupLoop.Availability.UNASSIGNED) detail = "UNASSIGNED";
            else if (availability == GestureEngine.GroupLoop.Availability.IDLE) detail = "NO PLAYING PATHS";
            else detail = "READY";
            loopStatus[i].setText("M" + (i + 1) + (sized ? "  " + amount : "") + "\n" + detail);
            Button[] buttons = loopButtons[i];
            buttons[LoopAction.IN.ordinal()].setEnabled(availability == GestureEngine.GroupLoop.Availability.READY);
            buttons[LoopAction.REWIND.ordinal()].setEnabled(availability != GestureEngine.GroupLoop.Availability.UNASSIGNED);
            buttons[1].setText(loop.active() ? "EXIT" : "OUT");
            buttons[1].setEnabled(loop.active() || loop.marked() && !sized);
            buttons[2].setEnabled(loop.size.length > 20);
            buttons[3].setEnabled(sized && loop.size.divisions > 0);
            buttons[4].setEnabled(sized);
        }
    }

    private void ringChanged(int lane, long time) {
        if (lane >= 0) {
            selection = lane;
            rings.select(lane);
            if (thorBuild() && !grouping && activeThorPage != THOR_CREATE) openLaneEditor(lane);
        }
        if (selection >= 0) laneTiles[selection].invalidate();
        refreshEditor();
        flushMidi(time);
        nextFrame();
    }

    private void buildPathToolbar(LinearLayout createPage) {
        LinearLayout paths = controlPanel(LinearLayout.HORIZONTAL);
        pathActions = paths;
        if (thorBuild()) {
            for (PathShape shape : PathShape.values()) {
                action(paths, shape.label, () -> openPathBuilder(shape));
            }
            fillSelectedPath = action(paths, "Fill selected", this::fillSelectedPath);
            pathToolbar = paths;
            addPanelBelow(createPage, paths, -1);
            return;
        }
        action(paths, PathShape.RANDOM.label, () -> openPathBuilder(PathShape.RANDOM));
        action(paths, "Fill lanes", () -> {
            long now = SystemClock.uptimeMillis();
            if (engine.freeLane() != null) rememberUndo();
            int added = engine.fillRandomPaths(nextSeed(), pathWander, now);
            if (added == 0) {
                toast("All six lanes are in use");
                return;
            }
            touchReadout.setText(added + (added == 1 ? " path generated" : " paths generated"));
            closePathBuilder();
            updateAfterLoopEdit(now);
        });
        groupButton = button("Group");
        fixButtonWidth(groupButton, "Group", "Done");
        groupButton.setOnClickListener(view -> {
            setGrouping(!grouping);
            selection = -1;
            takeoverLane = -1;
            closePathBuilder();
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
                (float) Math.pow(2, (progress - 8) / 4f)), this::rememberUndo, null);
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
        blendBar = slider(100, progress -> setGroupBlend(progress / 100f, SystemClock.uptimeMillis()),
                this::rememberUndo, null);
        blendBar.setContentDescription("Path blend amount");
        fader.addView(blendBar, new LinearLayout.LayoutParams(0, dp(36), 1));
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
                labels.add(pathAddress(i));
            }
        }
        if (candidates.size() < 2) return;
        menu().setTitle(from ? "From lane" : "To lane")
                .setSingleChoiceItems(labels.toArray(new String[0]), candidates.indexOf(current), (choice, which) -> {
                    if (engine.activeGroup == group) {
                        long now = SystemClock.uptimeMillis();
                        rememberUndo();
                        engine.setBlendLane(from, candidates.get(which), now);
                        updateAfterLoopEdit(now);
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void refreshGroupBlendControls() {
        GestureEngine.GroupBlend blend = engine.activeGroupBlend();
        boolean ready = blend.to != GestureEngine.NO_LANE;
        setText(blendFromButton, blend.from == GestureEngine.NO_LANE ? "From —" : "From " + RoutPercussion.pathName(blend.from));
        setText(blendToButton, ready ? "To " + RoutPercussion.pathName(blend.to) : "To —");
        blendFromButton.setTextColor(ready ? laneColors[blend.from] : MUTED);
        blendToButton.setTextColor(ready ? laneColors[blend.to] : MUTED);
        blendFromButton.setEnabled(ready);
        blendToButton.setEnabled(ready);
        blendBar.setEnabled(ready);
        int percent = Math.round(blend.amount * 100f);
        blendBar.setProgress(percent);
        setText(blendLabel, "MIX " + percent + "%");
        setText(blendOutputLabel, ready ? "Follows " + pathAddress(blend.from) + " playhead"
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
        if (groupTouchInProgress() || engine.groupSize() == 0) return;
        rememberUndo();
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
        if (clear) {
            rememberUndo();
            motion.load(null, now);
        } else motion.toggle(now);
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
        rememberUndo();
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
        speedBar = slider(16, progress -> changeSpeed(engine.noteMode()
                ? RoutPercussion.RATES[progress] : (float) Math.pow(2, (progress - 8) / 4f)),
                this::rememberUndo, null);
        time.addView(speedBar, new LinearLayout.LayoutParams(0, thor ? -1 : dp(38), 1));
        directionButton = button("");
        fixButtonWidth(directionButton, "Forward", "Reverse", "Ping-pong");
        directionButton.setOnClickListener(view -> { if (selectedLoop() != null) rememberUndo(); cycleDirection(); });
        if (!thor) appendButton(time, directionButton);
        seamButton = button("");
        fixButtonWidth(seamButton, "Retrigger", "Continuous");
        seamButton.setOnClickListener(view -> {
            if (engine.noteMode() && selection >= 0) showLaneTiming(engine.lanes[selection]);
            else { if (selectedLoop() != null) rememberUndo(); toggleSeam(); }
        });
        if (!thor) appendButton(time, seamButton);

        LinearLayout controlsTiming = new LinearLayout(this);
        controlsTiming.setGravity(Gravity.CENTER_VERTICAL);
        controlsSpeedLabel = label("", 12, INK);
        controlsTiming.addView(controlsSpeedLabel, new LinearLayout.LayoutParams(dp(thor ? 90 : 145), -2));
        controlsSpeedBar = slider(16, progress -> changeAutomationSpeed(false,
                (float) Math.pow(2, (progress - 8) / 4f)), this::rememberUndo, null);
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
                (float) Math.pow(2, (progress - 8) / 4f)), this::rememberUndo, null);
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
        gainBar = slider(32, progress -> updateZGain(progress / 8f), this::rememberUndo, null);
        geometry.addView(gainBar, new LinearLayout.LayoutParams(0, thor ? -1 : dp(38), 1));
        normalizeZButton = button("Norm Z", thor);
        normalizeZButton.setOnClickListener(view -> normalizeZ());
        if (!thor) appendButton(geometry, normalizeZButton);
        Button resetPath = button("Reset", thor);
        resetPath.setContentDescription("Reset path, Z normalization, and Z gain");
        resetPath.setOnClickListener(view -> changePlacement(GestureEngine.Placement.IDENTITY, true));
        if (!thor) appendButton(geometry, resetPath);
        if (!thor) {
            takeoverButton = button("Takeover");
            fixButtonWidth(takeoverButton, "Takeover", "Armed");
            takeoverButton.setOnClickListener(view -> {
                if (selection >= 0) armTakeover(selection);
            });
            appendButton(geometry, takeoverButton);
        }

        LinearLayout transform = new LinearLayout(this);
        transform.setGravity(Gravity.CENTER_VERTICAL);
        scaleLabel = label("", 12, INK);
        scaleLabel.setAllCaps(thor);
        transform.addView(scaleLabel, new LinearLayout.LayoutParams(dp(thor ? 90 : 66), -2));
        scaleBar = slider(200, progress -> changeScaleOrAngle(progress, true),
                () -> beginLaneSlider(false, GestureAutomation.FIRST),
                keep -> finishLaneSlider(false, GestureAutomation.FIRST, keep));
        scaleBar.setContentDescription("Path scale");
        transform.addView(scaleBar, new LinearLayout.LayoutParams(0, dp(38), 1));
        LinearLayout angleField = thor ? new LinearLayout(this) : transform;
        angleField.setGravity(Gravity.CENTER_VERTICAL);
        angleLabel = label("", 12, INK);
        angleLabel.setAllCaps(thor);
        angleField.addView(angleLabel, new LinearLayout.LayoutParams(dp(thor ? 90 : 70), -2));
        angleBar = slider(360, progress -> changeScaleOrAngle(progress, false),
                () -> beginLaneSlider(false, GestureAutomation.SECOND),
                keep -> finishLaneSlider(false, GestureAutomation.SECOND, keep));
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
            LinearLayout pathPage = loopPage(EDIT_PATH, "Path", "POSITION", "", clearPathButton);
            appendLaneRow(pathPage, laneRow(time, 4, directionButton, seamButton));
            appendLaneRow(pathPage, laneRow(geometry, 4, normalizeZButton, resetPath));
            // Share any height shortfall across the rows and leave clearance above the footer.
            pathPage.setPadding(0, 0, 0, dp(THOR_LANE_GAP_DP));
            for (int i = 0; i < pathPage.getChildCount(); i++) {
                LinearLayout.LayoutParams row = (LinearLayout.LayoutParams) pathPage.getChildAt(i).getLayoutParams();
                if (i > 0) row.height = dp(38);
                row.weight = 1;
            }
            LinearLayout rotationPage = loopPage(EDIT_ROTATE, "Scale and rotation", "SCALE", "ANGLE",
                    controlsButton, clearControlsButton);
            appendLaneRow(rotationPage, laneRow(controlsTiming, 3, controlsDirectionButton));
            LinearLayout transforms = new LinearLayout(this);
            addLaneCell(transforms, transform, 3);
            addLaneCell(transforms, angleField, 3);
            appendLaneRow(rotationPage, transforms);
            LinearLayout xyPage = loopPage(EDIT_XY, "XY", "X", "Y", translationButton, clearTranslationButton);
            appendLaneRow(xyPage, laneRow(translationTiming, 3, translationDirectionButton));
            LinearLayout offsets = new LinearLayout(this);
            LinearLayout xField = new LinearLayout(this);
            pathXLabel = addPercentLabel(xField);
            pathXBar = addLaneOffsetSlider(xField, GestureAutomation.FIRST, "Path X offset");
            addLaneCell(offsets, xField, 3);
            LinearLayout yField = new LinearLayout(this);
            pathYLabel = addPercentLabel(yField);
            pathYBar = addLaneOffsetSlider(yField, GestureAutomation.SECOND, "Path Y offset");
            addLaneCell(offsets, yField, 3);
            appendLaneRow(xyPage, offsets, 36);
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

    private LinearLayout loopPage(int index, String name, String firstLabel, String secondLabel,
                                  Button... buttons) {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        RoutLoopTimeline timeline = new RoutLoopTimeline(this, name, firstLabel, secondLabel);
        loopTimelines[index] = timeline;
        appendLaneRow(page, laneRow(timeline, GestureEngine.LANES - buttons.length, buttons));
        return page;
    }

    private LinearLayout laneRow(View field, int columns, Button... buttons) {
        LinearLayout row = new LinearLayout(this);
        row.setBaselineAligned(false);
        addLaneCell(row, field, columns);
        for (Button button : buttons) addLaneCell(row, button, 1);
        int unused = GestureEngine.LANES - columns - buttons.length;
        if (unused > 0) addLaneCell(row, new android.widget.Space(this), unused);
        return row;
    }

    private void addLaneCell(LinearLayout row, View view, int columns) {
        int gap = dp(THOR_LANE_GAP_DP);
        if (view instanceof Button) {
            Button button = (Button)view;
            button.setHorizontallyScrolling(false);
            button.setGravity(Gravity.CENTER);
            button.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        }
        // A spanning cell includes the gaps that would separate its individual columns.
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams((columns - 1) * gap, -1, columns);
        if (row.getChildCount() > 0) params.leftMargin = gap;
        row.addView(view, params);
    }

    private void appendLaneRow(LinearLayout page, LinearLayout row) {
        appendLaneRow(page, row, THOR_BUTTON_HEIGHT_DP);
    }

    private void appendLaneRow(LinearLayout page, LinearLayout row, int height) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(height));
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
        boolean laneReady = selectedLoop() != null && !creatingPath() && !grouping;
        for (int i = 0; i < thorEditPages.length; i++) {
            boolean selected = i == activeThorEditPage;
            thorEditPages[i].setVisibility(selected && laneReady ? View.VISIBLE : View.GONE);
            thorEditButtons[i].setEnabled(laneReady);
            thorEditButtons[i].setAlpha(laneReady ? 1f : .45f);
            PanelStyle.tab(thorEditButtons[i], selected, PanelStyle.ACCENT);
        }
        boolean emptyNoteLane = engine.noteMode() && selection >= 0 && !laneReady;
        thorEditEmpty.setText(selection >= 0 && engine.lanes[selection].duration == 0
                ? pathAddress(selection) + (emptyNoteLane
                    ? (engine.synthMode() ? "  ·  TIMING " : "  ·  GRID ") + laneTimingLabel(engine.lanes[selection])
                    : " targeted for the next Path capture")
                : "Select a path on the Lanes page");
        thorEditEmpty.setOnClickListener(emptyNoteLane
                ? view -> showLaneTiming(engine.lanes[selection]) : null);
        thorEditEmpty.setClickable(emptyNoteLane);
        thorEditEmpty.setVisibility(laneReady ? View.GONE : View.VISIBLE);
        refreshLoopTimeline(selectedLoop());
    }

    private TextView addPercentLabel(LinearLayout row) {
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView view = label("", 12, INK);
        row.addView(view, new LinearLayout.LayoutParams(dp(78), -2));
        return view;
    }


    private void editTranslation(boolean clear) {
        GestureEngine.Lane lane = selectedLoop();
        if (lane == null) return;
        long now = SystemClock.uptimeMillis();
        if (clear) { rememberUndo(); lane.translation.clear(); }
        else lane.translation.toggle(now);
        engine.updateLaneTransform(lane, now);
        updateAutomationOutput(now);
    }

    private int nextSeed() {
        return 1 + seeds.nextInt(999999);
    }

    private void buildPathBuilder(LinearLayout root) {
        LinearLayout panel = controlPanel(LinearLayout.VERTICAL);
        boolean compact = thorBuild();
        LinearLayout fields = compact ? new LinearLayout(this) : panel;
        if (compact) panel.addView(fields, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout actions = controlPanel(LinearLayout.HORIZONTAL);
        LinearLayout settings = pathField(fields, compact);
        TextView depth = pathFieldLabel(settings, compact, 92);
        setText(depth, "NEXT Z " + pathZ + "%");
        SeekBar z = slider(100, progress -> {
            pathZ = progress;
            setText(depth, "NEXT Z " + progress + "%");
        });
        z.setContentDescription("Z of the next point");
        z.setProgress(pathZ);
        settings.addView(z, pathRailLayout(compact));

        LinearLayout duration = pathField(fields, compact);
        TextView durationValue = pathFieldLabel(duration, compact, 128);
        SliderChange updateDuration = progress -> {
            pathDuration = (progress + 1) * PATH_DURATION_STEP_MS;
            setText(durationValue, String.format(Locale.US, "DURATION %.1f s", pathDuration / 1000f));
        };
        int durationMax = GestureEngine.MAX_CAPTURE_MS / PATH_DURATION_STEP_MS - 1;
        SeekBar length = slider(durationMax, updateDuration);
        length.setContentDescription("Generated path duration");
        int durationProgress = pathDuration / PATH_DURATION_STEP_MS - 1;
        length.setProgress(durationProgress);
        updateDuration.update(durationProgress);
        duration.addView(length, pathRailLayout(compact));

        LinearLayout random = pathField(fields, compact);
        randomPathSettings = random;
        TextView wanderLabel = pathFieldLabel(random, compact, 78);
        int wanderPercent = Math.round(100 * pathWander);
        setText(wanderLabel, "WANDER " + wanderPercent + "%");
        SeekBar wander = slider(100, progress -> {
            pathWander = progress / 100f;
            setText(wanderLabel, "WANDER " + progress + "%");
        });
        wander.setContentDescription("Random path wander");
        wander.setProgress(wanderPercent);
        random.addView(wander, pathRailLayout(compact));
        pathSeedButton = action(compact ? actions : random, "Seed 1", () -> {
            pathSeed = nextSeed();
            setText(pathSeedButton, "Seed " + pathSeed);
        });
        fixButtonWidth(pathSeedButton, "Seed 000000");
        pathSeedButton.setContentDescription("New random path seed");
        undoPathPoint = action(actions, "Undo point", () -> {
            if (pathPoints.isEmpty()) return;
            pathPoints.remove(pathPoints.size() - 1);
            refreshPathBuilder();
            invalidateSurface();
        });
        makePathButton = action(actions, "Make loop", this::makePath);
        action(actions, "Cancel", this::closePathBuilder);
        panel.addView(actions);
        addPanelBelow(root, panel, -1);
        pathBuilder = panel;
        panel.setVisibility(View.GONE);
    }

    private LinearLayout pathField(LinearLayout parent, boolean compact) {
        LinearLayout field = controlPanel(compact ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        if (compact) {
            LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(0, -2, 1);
            if (parent.getChildCount() > 0) layout.leftMargin = dp(THOR_LANE_GAP_DP);
            parent.addView(field, layout);
        } else {
            field.setGravity(Gravity.CENTER_VERTICAL);
            parent.addView(field);
        }
        return field;
    }

    private TextView pathFieldLabel(LinearLayout field, boolean compact, int width) {
        TextView name = label("", 12, INK);
        if (compact) {
            name.setSingleLine();
            name.setPadding(dp(6), 0, dp(4), 0);
        }
        field.addView(name, new LinearLayout.LayoutParams(compact ? -1 : dp(width), -2));
        return name;
    }

    private LinearLayout.LayoutParams pathRailLayout(boolean compact) {
        return compact ? new LinearLayout.LayoutParams(-1, dp(36))
                : new LinearLayout.LayoutParams(0, dp(36), 1);
    }

    private boolean creatingPath() { return pathShape != null; }

    private GestureEngine.Lane createTarget() {
        if (thorBuild() && selection >= 0) return engine.lanes[selection];
        return engine.freeLane();
    }

    private void openPathBuilder(PathShape shape) {
        if (creatingPath()) return;
        GestureEngine.Lane target = createTarget();
        if (!engine.canGeneratePath(target)) {
            toast("Select an available path");
            return;
        }
        if (thorBuild()) activateThorPage(THOR_CREATE);
        setSurfaceMode(0);
        surface.cancelTouches(SystemClock.uptimeMillis());
        selection = target.index;
        pathShape = shape;
        pathPoints.clear();
        pathSeed = nextSeed();
        setText(pathSeedButton, "Seed " + pathSeed);
        int randomVisibility = shape == PathShape.RANDOM ? View.VISIBLE : View.GONE;
        randomPathSettings.setVisibility(randomVisibility);
        pathSeedButton.setVisibility(randomVisibility);
        takeoverLane = -1;
        setGrouping(false);
        if (showHelpers) touchReadout.setText(shape.hint);
        refreshLanes();
        refreshEditor();
        invalidateSurface();
    }

    private void closePathBuilder() {
        pathShape = null;
        pathPoints.clear();
        refreshEditor();
        invalidateSurface();
    }

    private void refreshPathBuilder() {
        if (fillSelectedPath != null) {
            GestureEngine.Lane lane = createTarget();
            String target = lane == null ? "selected" : RoutPercussion.pathName(lane.index);
            boolean replace = lane != null && lane.duration > 0;
            setText(fillSelectedPath, (replace ? "Replace " : "Fill ") + target);
            fillSelectedPath.setEnabled(engine.canGeneratePath(lane));
        }
        if (!creatingPath()) return;
        GestureEngine.Lane lane = createTarget();
        String target = !thorBuild() || lane == null ? "loop" : RoutPercussion.pathName(lane.index);
        boolean replace = lane != null && lane.duration > 0;
        setText(makePathButton, (replace ? "Replace " : "Make ") + target);
        makePathButton.setEnabled(pathPoints.size() >= pathShape.min && engine.canGeneratePath(lane));
        undoPathPoint.setEnabled(!pathPoints.isEmpty());
    }

    private void fillSelectedPath() {
        GestureEngine.Lane target = createTarget();
        if (!engine.canGeneratePath(target)) return;
        int seed = nextSeed();
        int duration = GestureGenerator.duration(seed);
        List<GestureEngine.Sample> points = GestureGenerator.anchors(seed, target.index);
        commitGeneratedPath(target, GestureGenerator.path(points, pathWander, seed, duration), duration);
    }

    private void makePath() {
        GestureEngine.Lane target = createTarget();
        if (!creatingPath() || pathPoints.size() < pathShape.min || !engine.canGeneratePath(target)) return;
        float aspect = surface.getWidth() / (float) Math.max(1, surface.getHeight());
        List<GestureEngine.Sample> samples = pathShape == PathShape.RANDOM
                ? GestureGenerator.path(pathPoints, pathWander, pathSeed, pathDuration)
                : GestureGenerator.polygon(pathPoints, pathDuration, aspect);
        commitGeneratedPath(target, samples, pathDuration);
    }

    private void commitGeneratedPath(GestureEngine.Lane lane, List<GestureEngine.Sample> samples, int duration) {
        long now = SystemClock.uptimeMillis();
        rememberUndo();
        if (engine.putGeneratedPath(lane, samples, duration, now, thorBuild()) == null) return;
        selection = lane.index;
        closePathBuilder();
        if (showHelpers) touchReadout.setText(pathAddress(lane.index) + " generated");
        updateAfterLoopEdit(now);
    }

    interface SliderChange { void update(int progress); }
    private interface SliderTouch { void update(boolean keep); }

    private SeekBar slider(int max, SliderChange change) {
        return slider(max, change, null, null);
    }

    private SeekBar slider(int max, SliderChange change, Runnable start, SliderTouch end) {
        SeekBar bar = new RoutSlider(this);
        bar.setMax(max);
        boolean[] canceled = { false }, tracking = { false };
        if (end != null) {
            bar.setOnTouchListener((view, event) -> {
                canceled[0] = event.getActionMasked() == MotionEvent.ACTION_CANCEL;
                return false;
            });
        }
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar slider, int progress, boolean user) {
                if (!user) return;
                if (!tracking[0] && end == null && start != null) start.run();
                change.update(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar slider) {
                tracking[0] = true;
                if (start != null) start.run();
            }
            @Override public void onStopTrackingTouch(SeekBar slider) {
                tracking[0] = false;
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
            rememberUndo();
            engine.assignGroup(lane, group, now);
            updateAfterLoopEdit(now);
            return;
        }
        if (thorBuild() && activeThorPage == THOR_CREATE) {
            selection = index;
            takeoverLane = -1;
            refreshLanes();
            refreshEditor();
            invalidateSurface();
            return;
        }
        if (engine.synthMode() && activeThorPage == THOR_SYNTH && synthPage == PercPage.SOUND) {
            engine.synth.nextKeyPath = -1;
            if (selection == index) return;
            selection = index;
            takeoverLane = -1;
            if (drumEditor != null || sampleNodePanel != null) showSynthEditor();
            else if (soundBrowser != null || sampleSoundPanel != null) openSoundPresets(true, null);
            refreshSynthPage();
            refreshLanes();
            refreshEditor();
            invalidateSurface();
            return;
        }
        if (lane.duration == 0 && !fieldMode()) return;
        boolean openEditor = thorBuild() && activeThorPage != THOR_LANES;
        selection = selection == index && !openEditor ? -1 : index;
        if (openEditor) openLaneEditor(index);
        takeoverLane = -1;
        if (selection == index && lane.duration == 0) {
            touchReadout.setText(pathAddress(index)
                    + " targeted  ·  choose Path + Capture on, then draw above");
        } else if (fieldMode()) {
            touchReadout.setText("Tap a lane to edit");
        }
        refreshLanes();
        refreshEditor();
        invalidateSurface();
    }

    private void openLaneEditor(int index) {
        laneEditorSelections[activeBank] = index;
        selection = index;
        activateThorPage(THOR_LANES);
    }

    private void armTakeover(int index) {
        if (!engine.lanes[index].playing || engine.lanes[index].pointer >= 0) return;
        selection = index;
        setGrouping(false);
        takeoverLane = takeoverLane == index ? -1 : index;
        touchReadout.setText(takeoverLane < 0 ? "Takeover canceled"
                : "Touch the field to take over " + pathAddress(index));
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
        rememberUndo();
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

    private void beginLaneSlider(boolean translation, int axis) {
        if (laneSliderAxes != 0 && laneSliderTranslation != translation) return;
        if (laneSliderAxes == 0) {
            sliderLane = selectedLoop();
            laneSliderCanceled = false;
            laneSliderTranslation = translation;
            if (sliderLane != null && surface.editCaptureLane == sliderLane) sliderLane = null;
            captureLaneSliders = capture && captureControls && fieldMode();
            if (sliderLane != null) {
                if (translation) rememberUndo();
                long now = SystemClock.uptimeMillis();
                GestureAutomation track = translation ? sliderLane.translation : sliderLane.controls;
                if (captureLaneSliders) track.begin(now, track.first, track.second);
                else if (track.playing) {
                    track.toggle(now);
                    engine.updateLaneTransform(sliderLane, now);
                }
            }
        }
        laneSliderAxes |= axis;
        nextFrame();
    }

    private void finishLaneSlider(boolean translation, int axis, boolean keep) {
        if (!trackingLaneSlider(translation, axis)) return;
        laneSliderCanceled |= !keep;
        laneSliderAxes &= ~axis;
        long now = SystemClock.uptimeMillis();
        if (sliderLane != null && captureLaneSliders) {
            GestureAutomation track = translation ? sliderLane.translation : sliderLane.controls;
            if (laneSliderAxes != 0) track.release(now, axis);
            else track.finish(now, !laneSliderCanceled);
            engine.updateLaneTransform(sliderLane, now);
        }
        if (laneSliderAxes == 0) {
            sliderLane = null;
            captureLaneSliders = false;
        }
        updateAutomationOutput(now);
    }

    private boolean trackingLaneSlider(boolean translation, int axis) {
        return laneSliderTranslation == translation && (laneSliderAxes & axis) != 0;
    }

    private GestureEngine.Lane laneSliderTarget(boolean translation, int axis) {
        if (laneSliderAxes == 0) return selectedLoop();
        if (!trackingLaneSlider(translation, axis) || sliderLane == null || sliderLane.duration == 0) return null;
        GestureAutomation track = translation ? sliderLane.translation : sliderLane.controls;
        return captureLaneSliders && !track.recording() ? null : sliderLane;
    }

    private void changeScaleOrAngle(int progress, boolean scale) {
        int axis = scale ? GestureAutomation.FIRST : GestureAutomation.SECOND;
        GestureEngine.Lane lane = laneSliderTarget(false, axis);
        if (lane == null) return;
        float nextScale = scale ? (float) Math.pow(2, (progress - 120) / 40f)
                : GestureEngine.controlScale(lane);
        float nextAngle = scale ? GestureEngine.controlAngle(lane)
                : (float) Math.toRadians(progress - 180);
        long now = SystemClock.uptimeMillis();
        engine.setControls(lane, nextScale, nextAngle, now, axis);
        updateAutomationOutput(now);
    }

    private SeekBar addLaneOffsetSlider(LinearLayout row, int axis, String description) {
        SeekBar bar = slider(400, progress -> changeLaneOffset(progress, axis),
                () -> beginLaneSlider(true, axis), keep -> finishLaneSlider(true, axis, keep));
        bar.setContentDescription(description);
        row.addView(bar, new LinearLayout.LayoutParams(0, -1, 1));
        return bar;
    }

    private void changeLaneOffset(int progress, int axis) {
        GestureEngine.Lane lane = laneSliderTarget(true, axis);
        if (lane == null) return;
        float value = (progress - 200) / 100f;
        long now = SystemClock.uptimeMillis();
        engine.setLaneOffset(lane, value, axis, now);
        updateAutomationOutput(now);
    }

    private void refreshTransform(GestureEngine.Lane lane) {
        float scale = GestureEngine.controlScale(lane);
        int scaleProgress = Math.round(120 + 40 * (float) (Math.log(scale) / Math.log(2)));
        if (!trackingLaneSlider(false, GestureAutomation.FIRST)) scaleBar.setProgress(scaleProgress);
        int degrees = (int) Math.round(Math.toDegrees(GestureEngine.controlAngle(lane)));
        if (!trackingLaneSlider(false, GestureAutomation.SECOND)) angleBar.setProgress(degrees + 180);
        setText(scaleLabel, String.format(Locale.US, "Scale %.2f×", scale));
        setText(angleLabel, "Angle " + degrees + "°");
        if (pathXBar != null) {
            refreshLaneOffset(pathXBar, pathXLabel, "X", lane.placement.dx + lane.translation.first,
                    GestureAutomation.FIRST);
            refreshLaneOffset(pathYBar, pathYLabel, "Y", lane.placement.dy + lane.translation.second,
                    GestureAutomation.SECOND);
        }
    }

    private void refreshLaneOffset(SeekBar bar, TextView label, String name, float offset, int axis) {
        int percent = Math.round(GestureEngine.bounded(offset, -2, 2) * 100f);
        if (!trackingLaneSlider(true, axis)) bar.setProgress(percent + 200);
        setText(label, name + " " + (percent > 0 ? "+" : "") + percent + "%");
    }

    private void setCaptureTarget(boolean controls) {
        if (controls == captureControls) return;
        long now = SystemClock.uptimeMillis();
        if (engine.percussionMode()) surface.cancelTouches(now);
        boolean finished = finishKeyCapture(now, false);
        captureControls = controls;
        refreshCapture();
        if (finished) updateAfterLoopEdit(now);
    }

    private boolean finishKeyCapture(long time, boolean play) {
        if (!engine.capturingSynthKeys() && !engine.linkedCapture()) return false;
        int paths = engine.linkedCapture() ? engine.finishPercCapture(time, play) : engine.finishSynthKeys(time, play);
        capture = false;
        if (!play && (pathTransportPaused || GestureEngine.anyPathHeld(banks))) {
            for (GestureEngine.Lane lane : engine.lanes) {
                if ((paths & (1 << lane.index)) != 0) lane.transportHeld = true;
            }
        }
        refreshCapture();
        return true;
    }

    private boolean phraseWaiting;

    private void refreshCapture() {
        String mode = captureControls ? "Controls" : engine.synthMode() && engine.synth.keyboard ? "Notes" : "Path";
        setText(captureModeButton, mode);
        captureModeButton.setContentDescription("Capture mode: " + mode);
        phraseWaiting = capture && engine.waitingForPhrase(SystemClock.uptimeMillis());
        captureButton.setText(phraseWaiting ? "Wait phrase" : capture ? "● Capture on" : "Capture off");
        captureButton.setTextColor(capture ? (thorBuild() ? PanelStyle.BACK : BACKGROUND) : INK);
        setButtonFill(captureButton, capture ? RECORD : SURFACE);
        if (showHelpers && (padControls() || editingSynthCells())) touchReadout.setText("Drag a cell to move it");
        invalidateSurface();
    }

    private boolean editingSelectedPath() {
        return fieldMode() && capture && captureControls && !grouping
                && !creatingPath() && selectedLoop() != null;
    }

    private void editControls(boolean clear) {
        GestureEngine.Lane lane = selectedLoop();
        if (lane == null) return;
        long now = SystemClock.uptimeMillis();
        if (clear) rememberUndo();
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
        int color = laneColors[selection];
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
                    && !creatingPath() && !grouping;
            inspector.setVisibility(editorAvailable ? View.VISIBLE : View.GONE);
            refreshThorEditPage();
        } else {
            inspector.setVisibility(lane == null || creatingPath() || grouping
                    ? View.GONE : View.VISIBLE);
        }
        boolean creating = creatingPath() && fieldMode();
        pathToolbar.setVisibility((thorBuild() ? !creating : fieldMode()) ? View.VISIBLE : View.GONE);
        refreshGroupControls();
        pathBuilder.setVisibility(creating ? View.VISIBLE : View.GONE);
        refreshPathBuilder();
        rings.select(selection);
        space.select(selection);
        refreshAutomation();
        if (lane != null) {
            if (engine.noteMode()) {
                int index = RoutPercussion.rateIndex(lane.speed);
                speedLabel.setText(tempoRateLabel(lane));
                speedBar.setMax(RoutPercussion.RATES.length - 1);
                speedBar.setProgress(index);
            } else {
                speedLabel.setText(String.format(Locale.US, thorBuild() ? "RATE %.2f×" : "%.2f×", lane.speed));
                speedBar.setMax(16);
                speedBar.setProgress(Math.round(8f + 4f * (float) (Math.log(lane.speed) / Math.log(2))));
            }
            speedBar.setEnabled(!engine.laneUsesPercLink(lane));
            speedBar.setContentDescription(engine.laneUsesPercLink(lane) ? "Rate follows PERC LINK" : "Playback speed");
            directionButton.setText(lane.direction.label);
            seamButton.setText(engine.noteMode() ? laneTimingLabel(lane)
                    : lane.retrigger ? "Retrigger" : "Continuous");
            seamButton.setContentDescription(engine.synthMode() ? "Path timing: " + laneTimingLabel(lane)
                    : engine.noteMode() ? "Grid" : "Loop seam");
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
            if (takeoverButton != null) {
                takeoverButton.setEnabled(fieldMode() && lane.playing && lane.pointer < 0);
                takeoverButton.setAlpha(fieldMode() ? 1 : .45f);
                takeoverButton.setText(takeoverLane == selection ? "Armed" : "Takeover");
            }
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

    private void buildScenePage(LinearLayout page) {
        LinearLayout grid = controlPanel(LinearLayout.HORIZONTAL);
        LinearLayout pads = controlPanel(LinearLayout.VERTICAL);
        pads.setPadding(0, 0, 0, 0);
        grid.addView(pads, new LinearLayout.LayoutParams(0, -2, 1));
        for (int first = 0; first < scenePads.length; first += 3) {
            LinearLayout row = controlPanel(LinearLayout.HORIZONTAL);
            row.setBaselineAligned(false);
            for (int i = first; i < first + 3; i++) {
                int slot = i;
                Button pad = action(row, "", () -> {
                    RoutSceneLibrary.Entry entry = entryAtPad(slot);
                    if (entry != null) recallScene(entry);
                });
                pad.setSingleLine(false);
                pad.setMaxLines(2);
                pad.setEllipsize(android.text.TextUtils.TruncateAt.END);
                pad.setOnLongClickListener(view -> {
                    RoutSceneLibrary.Entry entry = entryAtPad(slot);
                    if (entry == null) return false;
                    showSceneActions(entry, null);
                    return true;
                });
                scenePads[i] = pad;
            }
            if (first == 0) pads.addView(row, new LinearLayout.LayoutParams(-1, -2));
            else addPanelBelow(pads, row, -1);
        }
        LinearLayout pager = controlPanel(LinearLayout.VERTICAL);
        pager.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams pagerSize = new LinearLayout.LayoutParams(dp(51), -1);
        pagerSize.leftMargin = dp(5);
        grid.addView(pager, pagerSize);
        previousScenePage = scenePageArrow(pager, "‹", "Previous page of scenes", -1);
        scenePageNumber = label("", 10, MUTED);
        scenePageNumber.setGravity(Gravity.CENTER);
        pager.addView(scenePageNumber, new LinearLayout.LayoutParams(-1, dp(16)));
        nextScenePage = scenePageArrow(pager, "›", "Next page of scenes", 1);
        sceneGrid = grid;
        FrameLayout sceneSlots = new FrameLayout(this);
        sceneSlots.addView(grid, new FrameLayout.LayoutParams(-1, -2));

        sceneEmpty = label("No saved scenes", 13, MUTED);
        sceneEmpty.setGravity(Gravity.CENTER);
        sceneSlots.addView(sceneEmpty, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout actions = controlPanel(LinearLayout.HORIZONTAL);
        saveSceneButton = action(actions, "Save As", () -> nameNewScene(sceneEntries.size(), false));
        updateSceneButton = action(actions, "Update", () -> updateCurrentScene(false));
        action(actions, "Library", this::showScenes);
        duplicateSceneButton = action(actions, "Duplicate", () -> {
            if (currentScene != null) duplicateScene(currentScene, false);
        });
        chainsButton = action(actions, "Chains", this::showChainLibrary);
        sceneClips = action(actions, "Clips", this::showParameterClips);
        refreshParameterClipButtons();
        addPanelBelow(page, actions, -1);
        addPanelBelow(page, sceneSlots, -1);
        refreshScenePage(false);
    }

    private Button scenePageArrow(LinearLayout pager, String icon, String description, int delta) {
        Button arrow = button(icon);
        arrow.setContentDescription(description);
        arrow.setOnClickListener(view -> {
            scenePageIndex += delta;
            refreshScenePage(false);
        });
        pager.addView(arrow, new LinearLayout.LayoutParams(-1, 0, 1));
        return arrow;
    }

    private RoutSceneLibrary.Entry entryAtPad(int pad) {
        int index = scenePageIndex * SCENES_PER_PAGE + pad;
        return index < sceneEntries.size() ? sceneEntries.get(index) : null;
    }

    private boolean isCurrentScene(RoutSceneLibrary.Entry entry) {
        return entry != null && currentScene != null && currentScene.file.equals(entry.file);
    }

    private void refreshSceneLibrary(boolean revealCurrent) {
        if (!thorBuild() || sceneWorkPending) return;
        runSceneWork("Could not read the scene library", scenes::list, entries -> {
            sceneEntries = entries;
            refreshScenePage(revealCurrent);
        });
    }

    private void setCurrentScene(RoutSceneLibrary.Entry entry) {
        scheduleWorkingSession();
        currentScene = entry;
        if (entry != null) setText(touchReadout, entry.name);
        refreshScenePage(true);
    }

    private void refreshScenePage(boolean revealCurrent) {
        if (sceneGrid == null) return;
        boolean empty = sceneEntries.isEmpty();
        int pages = Math.max(1, (sceneEntries.size() + SCENES_PER_PAGE - 1) / SCENES_PER_PAGE);
        if (revealCurrent && currentScene != null) {
            for (int i = 0; i < sceneEntries.size(); i++) {
                if (!isCurrentScene(sceneEntries.get(i))) continue;
                scenePageIndex = i / SCENES_PER_PAGE;
                break;
            }
        }
        scenePageIndex = Math.max(0, Math.min(pages - 1, scenePageIndex));
        sceneGrid.setVisibility(empty ? View.INVISIBLE : View.VISIBLE);
        sceneEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        previousScenePage.setEnabled(scenePageIndex > 0);
        nextScenePage.setEnabled(scenePageIndex + 1 < pages);
        PanelStyle.action(previousScenePage, previousScenePage.isEnabled() ? SCENE_NAV : SCENE_INACTIVE, PanelStyle.TEXT);
        PanelStyle.action(nextScenePage, nextScenePage.isEnabled() ? SCENE_NAV : SCENE_INACTIVE, PanelStyle.TEXT);
        setText(scenePageNumber, (scenePageIndex + 1) + "/" + pages);
        for (int i = 0; i < scenePads.length; i++) {
            Button pad = scenePads[i];
            RoutSceneLibrary.Entry entry = entryAtPad(i);
            setText(pad, entry == null ? "—" : entry.name);
            pad.setEnabled(entry != null);
            pad.setContentDescription(entry == null ? null : "Recall " + entry.name);
            boolean selected = isCurrentScene(entry);
            pad.setSelected(selected);
            int fill = entry == null ? SCENE_INACTIVE : selected ? SCENE_CURRENT : SCENE_SLOT;
            PanelStyle.action(pad, fill, selected ? PanelStyle.ACCENT : PanelStyle.TEXT);
        }
        setText(saveSceneButton, "Save As");
        updateSceneButton.setEnabled(currentScene != null);
        updateSceneButton.setContentDescription(currentScene == null ? "Update scene" : "Update " + currentScene.name);
        duplicateSceneButton.setEnabled(currentScene != null);
    }

    private void nameNewScene(int count, boolean reopenLibrary) {
        String proposed = "Scene " + (count + 1);
        nameItem("Save scene", proposed, "Scene name", RoutSceneLibrary.MAX_NAME,
                reopenLibrary ? this::showScenes : null, name -> {
                    GestureScenes.Scene working = snapshotScene();
                    boolean manual = chainCursor == null;
                    runSceneWork("Could not save the scene", () -> scenes.save(name, working), entry -> {
                        if (manual) {
                            setCurrentScene(entry);
                            if (dj44 != null) dj44.resetSceneControls();
                        }
                        finishSceneWrite(entry, reopenLibrary);
                    });
                });
    }

    private void updateCurrentScene(boolean reopenLibrary) {
        RoutSceneLibrary.Entry entry = currentScene;
        if (entry == null) return;
        GestureScenes.Scene working = snapshotScene();
        runSceneWork("Could not update the scene", () -> {
            scenes.update(entry, working);
            return entry;
        }, saved -> {
            if (dj44 != null && isCurrentScene(saved)) dj44.resetSceneControls();
            finishSceneWrite(saved, reopenLibrary);
        });
    }

    private void duplicateScene(RoutSceneLibrary.Entry source, boolean reopenLibrary) {
        String suffix = " copy";
        String name = source.name.substring(0, Math.min(source.name.length(),
                RoutSceneLibrary.MAX_NAME - suffix.length())) + suffix;
        runSceneWork("Could not duplicate the scene", () -> scenes.save(name, scenes.read(source)),
                entry -> finishSceneWrite(entry, reopenLibrary));
    }

    private void finishSceneWrite(RoutSceneLibrary.Entry entry, boolean reopenLibrary) {
        toast("Saved " + entry.name);
        if (reopenLibrary) showScenes();
        else refreshSceneLibrary(true);
    }

    private void stepScene(int direction) {
        runSceneWork("Could not browse scenes", scenes::list, entries -> {
            if (entries.isEmpty()) {
                toast("Save a scene first");
                return;
            }
            int index = direction > 0 ? -1 : 0;
            for (int i = 0; i < entries.size(); i++) {
                if (currentScene != null && currentScene.file.equals(entries.get(i).file)) {
                    index = i;
                    break;
                }
            }
            recallScene(entries.get(Math.floorMod(index + direction, entries.size())));
        });
    }

    private void recallScene(RoutSceneLibrary.Entry entry) {
        runSceneWork("Could not recall the scene", () -> scenes.read(entry), scene -> {
            loadScene(scene);
            setCurrentScene(entry);
        });
    }

    private void showChainLibrary() {
        runSceneWork("Could not open chains", scenes::listChains, entries -> {
            LinearLayout panel = makeChainPanel("CHAINS", "Close View", this::closeUpperPanel, false);
            LinearLayout tools = controlPanel(LinearLayout.HORIZONTAL);
            action(tools, "New chain", () -> {
                editingChain = null;
                chainDraft++;
                chainEdits.clear();
                chainTitle = "Chain " + (entries.size() + 1);
                chainSteps.clear();
                chainLoops = true;
                showChainEditor();
            });
            addChainStopAndExit(tools);
            addPanelBelow(panel, tools, -1);
            addChainTransport(panel);
            LinearLayout list = upperList(panel);
            for (RoutSceneLibrary.Entry entry : entries) {
                LinearLayout row = controlPanel(LinearLayout.HORIZONTAL);
                Button select = action(row, entry.name, () -> selectLibraryChain(entry));
                select.setSingleLine(true);
                select.setEllipsize(android.text.TextUtils.TruncateAt.END);
                if (thorBuild()) ((LinearLayout.LayoutParams) select.getLayoutParams()).weight = 5;
                Button edit = action(row, "Edit", () -> openLibraryChain(entry));
                edit.setContentDescription("Edit " + entry.name);
                chainLibraryButtons.put(entry.file, select);
                addPanelBelow(list, row, -1);
            }
            refreshChainTransport(SystemClock.uptimeMillis());
        });
    }

    private LinearLayout makeChainPanel(String title, String backLabel, Runnable back, boolean editor) {
        LinearLayout panel = makeUpperPanel(title, backLabel, back);
        chainOverlay = true;
        chainBack = back;
        chainEditorVisible = editor;
        if (controller != null) controller.clearFocus();
        refreshHistoryButtons();
        return panel;
    }

    private void selectLibraryChain(RoutSceneLibrary.Entry entry) {
        if (chainCursor == null && !chainLoading) {
            openLibraryChain(entry);
        } else if (chainCursor != null && entry.file.equals(lastChain.file)) {
            cancelChainLoad();
            refreshChainTransport(SystemClock.uptimeMillis());
        } else {
            loadChainForPlayback(entry.name, entry.file, -1, () -> scenes.readChain(entry));
        }
    }

    private void openLibraryChain(RoutSceneLibrary.Entry entry) {
        runSceneWork("Could not open " + entry.name, () -> scenes.readChain(entry), chain -> {
            editingChain = entry;
            chainDraft++;
            chainEdits.clear();
            chainTitle = entry.name;
            chainSteps.clear();
            chainSteps.addAll(chain.steps);
            chainLoops = editingPlayingChain() ? chainCursor.looping() : chain.loop;
            showChainEditor();
        });
    }

    private LinearLayout upperList(LinearLayout panel) {
        ScrollView scroll = new ScrollView(this);
        LinearLayout rows = controlPanel(LinearLayout.VERTICAL);
        scroll.addView(rows, new ScrollView.LayoutParams(-1, -2));
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        return rows;
    }

    private void showChainEditor() {
        LinearLayout panel = makeChainPanel("SCENE CHAIN", "Close View", this::closeUpperPanel, true);
        LinearLayout header = controlPanel(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        EditText name = new EditText(this);
        name.setSingleLine();
        name.setTextColor(INK);
        name.setTypeface(PanelStyle.regular(this));
        name.setTextSize(13);
        name.setFilters(new InputFilter[] {new InputFilter.LengthFilter(RoutSceneLibrary.MAX_NAME)});
        name.setText(chainTitle);
        name.setContentDescription("Chain name");
        name.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                chainTitle = text.toString();
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        header.addView(name, new LinearLayout.LayoutParams(0, dp(44), 3));
        Button add = action(header, "Add scene", this::chooseChainScene);
        add.setEnabled(chainSteps.size() < RoutSceneChain.MAX_STEPS);
        Button rest = action(header, "Add rest", () -> {
            if (chainSteps.size() >= RoutSceneChain.MAX_STEPS) return;
            rememberChainEdit();
            chainSteps.add(RoutSceneChain.Step.rest());
            showChainEditor();
        });
        rest.setEnabled(chainSteps.size() < RoutSceneChain.MAX_STEPS);
        action(header, "Chain List", this::showChainLibrary);
        addPanelBelow(panel, header, -1);
        addChainTransport(panel);

        LinearLayout rows = upperList(panel);
        for (int i = 0; i < chainSteps.size(); i++) {
            int index = i;
            RoutSceneChain.Step step = chainSteps.get(i);
            LinearLayout row = controlPanel(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = label((i + 1) + "  " + step.label, 12, step.isRest() ? MUTED : INK);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(title, new LinearLayout.LayoutParams(0, -2, 4));
            Button fewerBeats = button("−");
            appendButton(row, fewerBeats);
            Button beats = button("");
            appendButton(row, beats);
            if (thorBuild()) ((LinearLayout.LayoutParams) beats.getLayoutParams()).weight = 2;
            else fixButtonWidth(beats, RoutSceneChain.beatText(RoutSceneChain.MAX_QUARTERS - 1) + " beats");
            Button moreBeats = button("+");
            appendButton(row, moreBeats);

            SceneResult<RoutSceneChain.Step> changeDuration = changed -> {
                RoutSceneChain.Step current = chainSteps.get(index);
                if (changed.quarters == current.quarters && changed.repeats == current.repeats) return;
                rememberChainEdit();
                chainSteps.set(index, changed);
                refreshChainDuration(index, changed, beats, fewerBeats, moreBeats);
            };
            fewerBeats.setOnClickListener(view -> changeDuration.accept(adjustChainStep(chainSteps.get(index), -1)));
            moreBeats.setOnClickListener(view -> changeDuration.accept(adjustChainStep(chainSteps.get(index), 1)));
            beats.setOnClickListener(view -> enterChainDuration(index, chainSteps.get(index), changeDuration));
            refreshChainDuration(index, step, beats, fewerBeats, moreBeats);
            Button cue = action(row, "Cue", () -> editChainCue(index, chainSteps.get(index), changed -> {
                rememberChainEdit();
                chainSteps.set(index, changed);
                refreshChainCue(index, changed, title);
            }));
            cue.setVisibility(step.isRest() ? View.INVISIBLE : View.VISIBLE);
            cue.setContentDescription("Edit mix and clip cue for step " + (index + 1));
            refreshChainCue(index, step, title);
            action(row, "↑", () -> moveChainStep(index, -1)).setEnabled(i > 0);
            action(row, "↓", () -> moveChainStep(index, 1)).setEnabled(i + 1 < chainSteps.size());
            action(row, "Remove", () -> {
                rememberChainEdit();
                chainSteps.remove(index);
                showChainEditor();
            });
            addPanelBelow(rows, row, -1);
        }

        LinearLayout footer = controlPanel(LinearLayout.HORIZONTAL);
        Button save = action(footer, "Save", this::saveChain);
        save.setEnabled(!chainSteps.isEmpty());
        if (editingChain != null) {
            RoutSceneLibrary.Entry entry = editingChain;
            action(footer, "Delete chain", () -> confirmSceneAction("Delete " + entry.name + "?", "Delete", () ->
                runSceneWork("Could not delete the chain", () -> { scenes.delete(entry); return entry; },
                        ignored -> showChainLibrary())));
        }
        addChainStopAndExit(footer);
        panel.addView(footer, new LinearLayout.LayoutParams(-1, -2));
    }

    private void addChainStopAndExit(LinearLayout row) {
        chainStopAndExit = action(row, "Stop & Exit", () -> {
            stopChain();
            closeUpperPanel();
        });
        chainStopAndExit.setVisibility(chainCursor != null || chainLoading ? View.VISIBLE : View.GONE);
    }

    private void addChainTransport(LinearLayout panel) {
        LinearLayout row = controlPanel(LinearLayout.HORIZONTAL);
        row.setBaselineAligned(false);
        chainPlay = chainTransportButton(row, "▶", "Play", 0xff9be875, () -> {
            if (chainCursor != null && chainCursor.paused()) resumeChain();
            else if (chainCursor == null && chainEditorVisible) startChain();
            else if (chainCursor == null && lastChain != null) {
                ChainLaunch previous = lastChain;
                loadChainForPlayback(previous.title, previous.file, previous.draft, () -> previous.chain);
            }
        });
        chainPause = chainTransportButton(row, "Ⅱ", "Pause", 0xffffcc70, this::pauseChain);
        chainStop = chainTransportButton(row, "■", "Stop", 0xffff8490, this::stopChain);
        chainRewind = chainTransportButton(row, "↤", "Rewind", 0xffd2a9ff, this::rewindChain);
        chainLoop = chainTransportButton(row, "↻", "Loop", 0xff81c5ff, () -> {
            if (chainEditorVisible) {
                rememberChainEdit();
                setChainDraftLoop(!chainLoops);
            } else if (lastChain != null) {
                setLastChainLoop(!(chainCursor == null ? lastChain.chain.loop : chainCursor.looping()));
            }
            refreshChainTransport(SystemClock.uptimeMillis());
        });
        addPanelBelow(panel, row, -1);

        chainStatus = label("", 12, MUTED);
        chainStatus.setSingleLine();
        chainStatus.setEllipsize(android.text.TextUtils.TruncateAt.END);
        panel.addView(chainStatus, new LinearLayout.LayoutParams(-1, dp(24)));
        refreshChainTransport(SystemClock.uptimeMillis());
    }

    private Button chainTransportButton(LinearLayout row, String icon, String name, int color, Runnable callback) {
        Button button = action(row, icon, callback);
        button.setContentDescription(name);
        button.getLayoutParams().height = dp(48);
        if (!thorBuild()) button.setMinWidth(dp(64));
        PanelStyle.transportButton(button, color);
        return button;
    }

    private void setChainDraftLoop(boolean enabled) {
        chainLoops = enabled;
        if (editingPlayingChain()) setLastChainLoop(enabled);
    }

    private void setLastChainLoop(boolean enabled) {
        if (chainCursor != null) chainCursor.setLoop(enabled, tempoClock.beat(SystemClock.uptimeMillis()));
        ChainLaunch previous = lastChain;
        lastChain = new ChainLaunch(previous.title, previous.file, previous.draft,
                new RoutSceneChain(previous.chain.steps, enabled));
    }

    private boolean editingPlayingChain() {
        return chainCursor != null && (chainDraft == lastChain.draft
                || editingChain != null && editingChain.file.equals(lastChain.file));
    }

    private void refreshChainTransport(long now) {
        RoutSceneChain.Cursor cursor = chainCursor;
        boolean paused = cursor != null && cursor.paused();
        if (chainsButton != null) setText(chainsButton, cursor == null ? "Chains" : paused ? "Chains Ⅱ" : "Chains ▶");
        if (chainStatus == null) return;
        boolean loop = chainEditorVisible ? chainLoops : lastChain != null && lastChain.chain.loop;
        chainLoop.setContentDescription(loop ? "Loop on" : "Loop off");
        chainLoop.setEnabled(chainEditorVisible || lastChain != null);
        chainLoop.setSelected(loop);
        boolean ready = chainEditorVisible ? !chainSteps.isEmpty() : lastChain != null;
        chainPlay.setEnabled(!chainLoading && (paused || cursor == null && ready));
        chainPause.setEnabled(cursor != null && !paused);
        chainStop.setEnabled(cursor != null || chainLoading);
        if (chainStopAndExit != null) chainStopAndExit.setVisibility(chainStop.isEnabled() ? View.VISIBLE : View.GONE);
        chainRewind.setEnabled(cursor != null && !paused && !chainLoading);
        chainPlay.setSelected(cursor != null && !paused);
        chainPause.setSelected(paused);
        for (Map.Entry<File, Button> row : chainLibraryButtons.entrySet()) {
            PanelStyle.tab(row.getValue(), lastChain != null && row.getKey().equals(lastChain.file), PanelStyle.ACCENT);
        }
        updateChainPosition(now);
    }

    private void updateChainPosition(long now) {
        if (chainStatus == null) return;
        RoutSceneChain.Cursor cursor = chainCursor;
        if (cursor == null || cursor.step < 0) {
            setText(chainStatus, chainLoading ? "Loading chain"
                    : lastChain == null ? "Stopped" : "Stopped  ·  " + lastChain.title);
            return;
        }
        chainStatusBeat = cursor.quartersIntoStep(tempoClock.beat(now));
        RoutSceneChain.Step current = cursor.chain.steps.get(cursor.step);
        String prefix = !chainEditorVisible || !editingPlayingChain() ? lastChain.title + "  ·  " : "";
        String progress = RoutSceneChain.beatText(chainStatusBeat) + "/"
                + (current.countsPhrases() ? RoutSceneChain.displayBeats(cursor.phraseLength())
                        : RoutSceneChain.beatText(current.quarters)) + " beats";
        if (current.countsPhrases()) progress = "Phrase " + (cursor.repeat + 1) + "/" + current.repeats + "  ·  " + progress;
        setText(chainStatus, prefix + (cursor.paused() ? "Paused" : "Playing")
                + "  ·  " + (cursor.step + 1) + "/" + cursor.chain.steps.size()
                + "  ·  " + current.label + "  ·  " + progress);
    }

    private static final String[] CHAIN_CLIPS = {"Scene", "Clip 1", "Clip 2", "Clip 3", "Clip 4", "Off"};

    private static String chainFadeText(int value) {
        if (value == RoutSceneChain.SCENE_FADE) return "Scene";
        if (value == 0) return "M1";
        if (value == 100) return "M2";
        return (100 - value) + ":" + value;
    }

    private void refreshChainCue(int index, RoutSceneChain.Step step, TextView title) {
        StringBuilder text = new StringBuilder().append(index + 1).append("  ").append(step.label);
        if (step.hasCue()) {
            text.append("\n");
            if (step.crossfade != RoutSceneChain.SCENE_FADE) text.append("XF ").append(chainFadeText(step.crossfade)).append("  ");
            for (int bank = 0; bank < banks.length; bank++) {
                int clip = step.clip(bank);
                if (clip != RoutSceneChain.SCENE_CLIP) {
                    text.append(RoutPercussion.bankName(bank)).append(clip == RoutSceneChain.CLIP_OFF ? " off" : ":" + clip).append("  ");
                }
            }
        }
        title.setText(text.toString().trim());
    }

    private void editChainCue(int index, RoutSceneChain.Step step, SceneResult<RoutSceneChain.Step> update) {
        RoutSceneChain.Step[] draft = {step};
        LinearLayout body = controlPanel(LinearLayout.VERTICAL);
        TextView readout = label("", 14, INK);
        body.addView(readout);
        SliderChange setFade = value -> {
            draft[0] = draft[0].withCrossfade(value);
            readout.setText("CROSSFADER   " + chainFadeText(value));
        };
        SeekBar fade = slider(100, setFade);
        fade.setContentDescription("Step crossfader, Mix 1 to Mix 2");
        body.addView(fade, new LinearLayout.LayoutParams(-1, dp(44)));
        LinearLayout positions = controlPanel(LinearLayout.HORIZONTAL);
        body.addView(positions);
        int[] values = {RoutSceneChain.SCENE_FADE, 0, 50, 100};
        String[] labels = {"Scene", "M1", "Center", "M2"};
        for (int i = 0; i < values.length; i++) {
            int value = values[i];
            action(positions, labels[i], () -> {
                fade.setProgress(value == RoutSceneChain.SCENE_FADE ? 50 : value);
                setFade.update(value);
            });
        }
        fade.setProgress(step.crossfade == RoutSceneChain.SCENE_FADE ? 50 : step.crossfade);
        setFade.update(step.crossfade);

        body.addView(label("CONTROL CLIPS  /  BANK", 13, INK));
        for (int first = 0; first < banks.length; first += 4) {
            LinearLayout row = controlPanel(LinearLayout.HORIZONTAL);
            body.addView(row);
            for (int bank = first; bank < first + 4; bank++) {
                int target = bank;
                String name = RoutPercussion.bankName(bank);
                Button choice = button(name + " · " + CHAIN_CLIPS[step.clip(bank)]);
                appendButton(row, choice);
                choice.setOnClickListener(view -> menu().setTitle("Bank " + name + "  /  Control clip")
                        .setSingleChoiceItems(CHAIN_CLIPS, draft[0].clip(target), (dialog, slot) -> {
                            draft[0] = draft[0].withClip(target, slot);
                            setText(choice, name + " · " + CHAIN_CLIPS[slot]);
                        }).setNegativeButton("Cancel", null).show());
            }
        }
        menu().setTitle("Step " + (index + 1) + "  /  Cue").setView(scrollSettings(body))
                .setNegativeButton("Cancel", null).setPositiveButton("Apply", (dialog, which) -> {
                    if (index < chainSteps.size() && chainSteps.get(index) == step && !step.sameCue(draft[0])) update.accept(draft[0]);
                }).show();
    }

    private static RoutSceneChain.Step adjustChainStep(RoutSceneChain.Step step, int delta) {
        if (step.countsPhrases()) {
            return step.withRepeats(Math.max(1, Math.min(RoutSceneChain.MAX_REPEATS, step.repeats + delta)));
        }
        return step.withQuarters(Math.max(1, Math.min(RoutSceneChain.MAX_QUARTERS, step.quarters + delta)));
    }

    private void refreshChainDuration(int index, RoutSceneChain.Step step, Button beats, Button fewer, Button more) {
        boolean phrases = step.countsPhrases();
        String text = phrases ? "Phrase ×" + step.repeats : RoutSceneChain.beatText(step.quarters)
                + (step.quarters == RoutSceneChain.QUARTERS_PER_BEAT ? " beat" : " beats");
        setText(beats, text);
        beats.setContentDescription("Step " + (index + 1) + ": " + text + ". Edit duration");
        String increment = phrases ? "one phrase" : "a quarter beat";
        fewer.setContentDescription("Subtract " + increment + " from step " + (index + 1));
        more.setContentDescription("Add " + increment + " to step " + (index + 1));
        fewer.setEnabled((phrases ? step.repeats : step.quarters) > 1);
        more.setEnabled(phrases ? step.repeats < RoutSceneChain.MAX_REPEATS : step.quarters < RoutSceneChain.MAX_QUARTERS);
    }

    private void enterChainDuration(int index, RoutSceneChain.Step step, SceneResult<RoutSceneChain.Step> update) {
        LinearLayout body = controlPanel(LinearLayout.VERTICAL);
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        PanelStyle.menuInput(input, thorBuild());
        boolean[] phrase = {step.countsPhrases()};
        String[] values = {RoutSceneChain.beatText(step.quarters), Integer.toString(Math.max(1, step.repeats))};
        TextView hint = label("", 13, MUTED);
        LinearLayout modes = controlPanel(LinearLayout.HORIZONTAL);
        Button beats = button("Beats");
        Button phrases = button("Phrase");
        appendButton(modes, beats);
        appendButton(modes, phrases);
        double[] preview = {-1};
        Runnable refreshHint = () -> {
            if (!phrase[0]) {
                hint.setText("0.25–128 beats");
            } else if (preview[0] < 0) {
                hint.setText("Reading the scene’s phrase length");
            } else if (preview[0] == 0) {
                hint.setText("Set a phrase length or reference path in the scene’s actions");
            } else {
                int repeats = parseRepeatCount(input.getText().toString());
                String length = RoutSceneChain.displayBeats(preview[0]) + " beats per phrase";
                hint.setText(repeats >= 1 && repeats <= RoutSceneChain.MAX_REPEATS
                        ? length + "  ·  " + RoutSceneChain.displayBeats(preview[0] * repeats) + " beats total"
                        : length);
            }
        };
        Runnable configure = () -> {
            PanelStyle.tab(beats, !phrase[0], PanelStyle.ACCENT);
            PanelStyle.tab(phrases, phrase[0], PanelStyle.ACCENT);
            input.setInputType(InputType.TYPE_CLASS_NUMBER | (phrase[0] ? 0 : InputType.TYPE_NUMBER_FLAG_DECIMAL));
            input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(phrase[0] ? 2 : 6)});
            input.setHint(phrase[0] ? "Repeats" : "Beats");
            input.setContentDescription(phrase[0] ? "Chain phrase repeat count" : "Chain step beat count");
            input.setText(values[phrase[0] ? 1 : 0]);
            input.setError(null);
            input.selectAll();
            refreshHint.run();
        };
        beats.setOnClickListener(view -> {
            if (!phrase[0]) return;
            values[1] = input.getText().toString();
            phrase[0] = false;
            configure.run();
        });
        phrases.setOnClickListener(view -> {
            if (phrase[0]) return;
            values[0] = input.getText().toString();
            phrase[0] = true;
            configure.run();
        });
        if (!step.isRest()) body.addView(modes);
        body.addView(input, new LinearLayout.LayoutParams(-1, -2));
        body.addView(hint);
        configure.run();
        RoutDialog dialog = menu().setTitle("Step " + (index + 1) + " duration").setView(body)
                .setPositiveButton("Apply", null).setNegativeButton("Cancel", null).create();
        Button apply = dialog.getButton(RoutDialog.BUTTON_POSITIVE);
        apply.setOnClickListener(view -> {
            int count = phrase[0] ? parseRepeatCount(input.getText().toString())
                    : RoutSceneChain.parseQuarters(input.getText().toString());
            int max = phrase[0] ? RoutSceneChain.MAX_REPEATS : RoutSceneChain.MAX_QUARTERS;
            if (count < 1 || count > max) {
                input.setError(phrase[0] ? "Enter 1–" + max + " repeats" : "Enter 0.25–128 beats in quarter-beat steps");
                return;
            }
            int quarters = RoutSceneChain.parseQuarters(values[0]);
            RoutSceneChain.Step changed = phrase[0]
                    ? step.withQuarters(quarters >= 1 && quarters <= RoutSceneChain.MAX_QUARTERS ? quarters : step.quarters)
                            .withRepeats(count)
                    : step.withQuarters(count).withRepeats(0);
            dialog.dismiss();
            update.accept(changed);
        });
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { refreshHint.run(); }
            @Override public void afterTextChanged(Editable text) {}
        });
        showNumberDialog(dialog, input, apply, step.isRest());
        if (!step.isRest()) {
            int bpm = tempoClock.bpm;
            SCENE_FILES.execute(() -> {
                double length = 0;
                try {
                    GestureScenes.Scene scene = scenes.read(scenes.findScene(step.scene));
                    length = scene.phrase.resolve(scene, bpm);
                } catch (IOException | RuntimeException error) {
                    Log.w(TAG, "Could not preview phrase for " + step.label, error);
                }
                double ready = length;
                handler.post(() -> {
                    if (!dialog.isShowing()) return;
                    preview[0] = ready;
                    refreshHint.run();
                });
            });
        }
    }

    private static int parseRepeatCount(String text) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException invalid) {
            return 0;
        }
    }

    private void showNumberDialog(RoutDialog dialog, EditText input, Button apply, boolean showKeyboard) {
        input.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            apply.performClick();
            return true;
        });
        input.setSelectAllOnFocus(true);
        input.requestFocus();
        dialog.getWindow().setSoftInputMode((showKeyboard ? WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                : WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN) | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.show();
    }

    private void chooseChainScene() {
        runSceneWork("Could not browse scenes", scenes::list, entries -> {
            LinearLayout panel = makeChainPanel("ADD SCENE", "Back to Editor", this::showChainEditor, false);
            LinearLayout rows = upperList(panel);
            if (entries.isEmpty()) rows.addView(label("Save a scene before adding a step", 13, MUTED));
            for (RoutSceneLibrary.Entry entry : entries) {
                LinearLayout row = controlPanel(LinearLayout.HORIZONTAL);
                action(row, entry.name, () -> {
                    if (chainSteps.size() < RoutSceneChain.MAX_STEPS) {
                        rememberChainEdit();
                        chainSteps.add(new RoutSceneChain.Step(entry.file.getName(), entry.name, 4));
                    }
                    showChainEditor();
                });
                addPanelBelow(rows, row, -1);
            }
        });
    }

    private void moveChainStep(int step, int delta) {
        rememberChainEdit();
        java.util.Collections.swap(chainSteps, step, step + delta);
        showChainEditor();
    }

    private void saveChain() {
        String name = chainTitle;
        RoutSceneLibrary.Entry old = editingChain;
        RoutSceneChain chain = new RoutSceneChain(chainSteps, chainLoops);
        runSceneWork("Could not save the chain", () -> scenes.saveChain(old, name, chain), entry -> {
            editingChain = entry;
            chainTitle = entry.name;
            toast("Saved " + entry.name);
            showChainEditor();
        });
    }

    private void startChain() {
        RoutSceneChain chain = new RoutSceneChain(chainSteps, chainLoops);
        if (chain.steps.isEmpty() || chainCursor != null) return;
        loadChainForPlayback(chainTitle, editingChain == null ? null : editingChain.file, chainDraft, () -> chain);
    }

    private void loadChainForPlayback(String title, File file, long draft, SceneWork<RoutSceneChain> source) {
        long request = ++chainLoadRequest;
        int bpm = tempoClock.bpm;
        chainLoading = true;
        refreshChainTransport(SystemClock.uptimeMillis());
        SCENE_FILES.execute(() -> {
            if (request != chainLoadRequest) return;
            try {
                RoutSceneChain chain = source.run();
                List<GestureScenes.Scene> loaded = scenes.prepareChain(chain);
                double[] resolved = RoutSceneChain.resolvePhrases(chain, loaded, bpm);
                handler.post(() -> {
                    if (request != chainLoadRequest || !started || isDestroyed() || isFinishing()) return;
                    chainLoading = false;
                    beginChain(new ChainLaunch(title, file, draft, chain), loaded, resolved);
                });
            } catch (IOException | RuntimeException error) {
                Log.w(TAG, "Could not play chain " + title, error);
                handler.post(() -> {
                    if (request != chainLoadRequest || !started || isDestroyed() || isFinishing()) return;
                    chainLoading = false;
                    refreshChainTransport(SystemClock.uptimeMillis());
                    toast(error.getMessage() == null ? "Could not play " + title : error.getMessage());
                });
            }
        });
    }

    private void beginChain(ChainLaunch launch, List<GestureScenes.Scene> loaded, double[] resolved) {
        rememberUndo();
        long now = SystemClock.uptimeMillis();
        pathTransportPaused = false;
        lastChain = launch;
        chainScenes = loaded;
        chainPausedLoops = null;
        chainHasInternalSound = false;
        for (GestureScenes.Scene scene : loaded) {
            if (scene == null) continue;
            for (int i = 0; i < banks.length; i++) {
                GestureScenes.Scene bank = scene.bank(i);
                chainHasInternalSound |= bank != null && (bank.percussion != null && bank.percussion.enabled
                        && bank.percussion.output.internal() || bank.synth != null && bank.synth.enabled
                        && bank.synth.output.internal());
            }
        }
        chainCursor = new RoutSceneChain.Cursor(launch.chain, tempoClock.beat(now), resolved);
        clockOut.play(true);
        setCurrentScene(null);
        advanceChain(now);
        refreshChainTransport(now);
        nextFrame();
    }

    private void advanceChain(long now) {
        RoutSceneChain.Cursor cursor = chainCursor;
        if (cursor == null || cursor.paused()) return;
        double beat = tempoClock.beat(now);
        if (cursor.advance(beat)) {
            long time = Math.round(tempoClock.time(cursor.phraseBeat));
            if (!cursor.stepChanged) {
                for (GestureEngine bank : banks) bank.restartPhrase(time);
            } else {
                GestureScenes.Scene scene = chainScenes.get(cursor.step);
                if (scene == null) {
                    silenceChainOutput(now);
                    syncPercussionAudio();
                    updateAfterLoopEdit(now);
                } else {
                    restoreScene(scene, time, true, true, cursor.chain.steps.get(cursor.step));
                }
            }
            updateChainPosition(now);
        } else if (cursor.finished) {
            finishChain();
        } else if (chainStatus != null && cursor.quartersIntoStep(beat) != chainStatusBeat) {
            updateChainPosition(now);
        }
    }

    private void rewindChain() {
        if (chainCursor == null || chainCursor.paused() || chainLoading) return;
        long now = SystemClock.uptimeMillis();
        chainCursor.rewind(tempoClock.beat(now));
        advanceChain(now);
        nextFrame();
    }

    private void pauseChain() {
        if (chainCursor == null || chainCursor.paused()) return;
        long now = SystemClock.uptimeMillis();
        advanceChain(now);
        if (chainCursor == null) return;
        cancelBankTouch(now, true);
        chainCursor.pause(tempoClock.beat(now));
        clockOut.stop(false);
        chainPausedLoops = new GestureEngine.PausedLoops[banks.length];
        for (int i = 0; i < banks.length; i++) {
            chainPausedLoops[i] = banks[i].pauseForChain(now);
            releaseBankNotes(i);
        }
        allMidiNotesOff(false, noteWire);
        refreshChainTransport(now);
        updateAfterLoopEdit(now);
    }

    private void resumeChain() {
        if (chainCursor == null || !chainCursor.paused()) return;
        long now = SystemClock.uptimeMillis();
        chainCursor.resume(tempoClock.beat(now));
        clockOut.play(false);
        for (int i = 0; i < banks.length; i++) banks[i].resumeForChain(chainPausedLoops[i], now);
        chainPausedLoops = null;
        refreshChainTransport(now);
        updateAfterLoopEdit(now);
    }

    private void silenceChainOutput(long now) {
        cancelBankTouch(now, true);
        for (int i = 0; i < banks.length; i++) {
            banks[i].pause(now);
            banks[i].clips.stop();
            releaseBankNotes(i);
        }
    }

    private void stopChain() {
        cancelChainLoad();
        finishChain();
    }

    private void finishChain() {
        if (chainCursor != null) {
            long now = SystemClock.uptimeMillis();
            clockOut.stop(true);
            silenceChainOutput(now);
            allMidiNotesOff(false, noteWire);
            pathTransportPaused = true;
            clearChainPlayback();
            syncPercussionAudio();
            updateAfterLoopEdit(now);
        } else {
            refreshChainTransport(SystemClock.uptimeMillis());
        }
    }

    private void cancelChainLoad() {
        chainLoadRequest++;
        chainLoading = false;
    }

    private void clearChain() {
        cancelChainLoad();
        clearChainPlayback();
    }

    private void clearChainPlayback() {
        if (chainPausedLoops != null) {
            for (GestureEngine bank : banks) bank.clips.stop();
        }
        chainCursor = null;
        chainScenes = null;
        chainPausedLoops = null;
        chainHasInternalSound = false;
        refreshChainTransport(SystemClock.uptimeMillis());
    }

    private void showScenes() {
        runSceneWork("Could not open the scene library", scenes::list, this::showSceneLibrary);
    }

    private void showSceneLibrary(List<RoutSceneLibrary.Entry> entries) {
        sceneEntries = entries;
        refreshScenePage(false);
        LinearLayout body = controlPanel(LinearLayout.VERTICAL);
        body.setPadding(0, dp(8), 0, 0);
        Map<File, RoutSceneLibrary.Entry> checked = new LinkedHashMap<>();
        RoutDialog.Builder builder = menu().setTitle("Scenes").setView(body).setNegativeButton("Close", null);
        if (!entries.isEmpty()) builder.setPositiveButton("Delete", null);
        RoutSceneLibrary.Entry current = currentScene;
        if (current != null) builder.setNeutralButton("Manage", (view, which) ->
                showSceneActions(current, this::showScenes));
        RoutDialog dialog = builder.create();

        LinearLayout actions = new LinearLayout(this);
        Button create = action(actions, current == null ? "Save" : "Save as", () -> {
            dialog.dismiss();
            nameNewScene(entries.size(), true);
        });
        PanelStyle.menuButton(create, thorBuild(), false);
        Button update = action(actions, "Update", () -> {
            dialog.dismiss();
            updateCurrentScene(true);
        });
        PanelStyle.menuButton(update, thorBuild(), false);
        update.setEnabled(current != null);
        Button project = action(actions, "Project", () -> {
            dialog.dismiss();
            showProjectOptions();
        });
        PanelStyle.menuButton(project, thorBuild(), false);
        body.addView(actions, new LinearLayout.LayoutParams(-1, -2));

        if (entries.isEmpty()) {
            TextView empty = label("No saved scenes", 14, MUTED);
            empty.setGravity(Gravity.CENTER);
            body.addView(empty, new LinearLayout.LayoutParams(-1, dp(60)));
        } else {
            Button delete = dialog.getButton(RoutDialog.BUTTON_POSITIVE);
            delete.setEnabled(false);
            delete.setOnClickListener(view -> {
                List<RoutSceneLibrary.Entry> selection = new ArrayList<>(checked.values());
                confirmSceneDeletion(selection, dialog::dismiss, true);
            });
            ListView list = new ListView(this);
            PanelStyle.menuList(list);
            ArrayAdapter<RoutSceneLibrary.Entry> adapter = new ArrayAdapter<RoutSceneLibrary.Entry>(
                    this, android.R.layout.simple_list_item_1, entries) {
                @Override public View getView(int position, View recycled, ViewGroup parent) {
                    LinearLayout row = (LinearLayout) recycled;
                    if (row == null) {
                        row = new LinearLayout(GestureActivity.this);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        CheckBox box = new CheckBox(GestureActivity.this);
                        PanelStyle.menuToggle(box, thorBuild());
                        box.setFocusable(false);
                        row.addView(box, new LinearLayout.LayoutParams(dp(48), dp(46)));
                        TextView title = new TextView(GestureActivity.this);
                        PanelStyle.menuRow(title, thorBuild());
                        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
                    }
                    RoutSceneLibrary.Entry entry = getItem(position);
                    CheckBox box = (CheckBox) row.getChildAt(0);
                    box.setOnCheckedChangeListener(null);
                    box.setChecked(checked.containsKey(entry.file));
                    box.setContentDescription("Select " + entry.name + " for deletion");
                    box.setOnCheckedChangeListener((view, selected) -> {
                        if (selected) checked.put(entry.file, entry);
                        else checked.remove(entry.file);
                        delete.setEnabled(!checked.isEmpty());
                        setText(delete, checked.isEmpty() ? "Delete" : "Delete " + checked.size());
                    });
                    TextView title = (TextView) row.getChildAt(1);
                    title.setText(entry.name);
                    boolean recalled = isCurrentScene(entry);
                    title.setActivated(recalled);
                    title.setTextColor(recalled ? PanelStyle.ACCENT : PanelStyle.TEXT);
                    return row;
                }
            };
            list.setAdapter(adapter);
            list.setOnItemClickListener((parent, row, position, id) -> {
                RoutSceneLibrary.Entry entry = adapter.getItem(position);
                dialog.dismiss();
                recallScene(entry);
            });
            list.setOnItemLongClickListener((parent, row, position, id) -> {
                RoutSceneLibrary.Entry entry = adapter.getItem(position);
                dialog.dismiss();
                showSceneActions(entry, this::showScenes);
                return true;
            });
            if (entries.size() > SCENES_PER_PAGE) {
                EditText search = new EditText(this);
                search.setSingleLine();
                search.setHint("Find a scene");
                search.setInputType(InputType.TYPE_CLASS_TEXT);
                PanelStyle.menuInput(search, thorBuild());
                search.addTextChangedListener(new TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
                    @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                        adapter.getFilter().filter(text);
                    }
                    @Override public void afterTextChanged(Editable text) { }
                });
                addPanelBelow(body, search, -1);
                body.setFocusableInTouchMode(true);
                body.requestFocus();
            }
            int maxHeight = Math.min(dp(235), getResources().getDisplayMetrics().heightPixels / 2);
            LinearLayout.LayoutParams rows = new LinearLayout.LayoutParams(-1,
                    Math.min(maxHeight, entries.size() * dp(47)), 1);
            rows.topMargin = dp(5);
            body.addView(list, rows);
            // Keep the recalled scene visible when reopening a long list.
            for (int i = 0; i < entries.size(); i++) {
                if (isCurrentScene(entries.get(i))) {
                    list.setSelection(i);
                    break;
                }
            }
        }
        dialog.show();
    }

    private void showSceneActions(RoutSceneLibrary.Entry entry, Runnable back) {
        boolean fromLibrary = back != null;
        String[] labels = {"Duplicate", "Rename", "Delete", "Phrase Length"};
        menu().setTitle(entry.name)
                .setItems(labels, (dialog, which) -> {
                    switch (which) {
                        case 0:
                            duplicateScene(entry, fromLibrary);
                            break;
                        case 1:
                            nameItem("Rename scene", entry.name, "Scene name", RoutSceneLibrary.MAX_NAME, back, name ->
                                    runSceneWork("Could not rename the scene", () -> scenes.rename(entry, name), renamed -> {
                                        if (isCurrentScene(renamed)) setCurrentScene(renamed);
                                        replaceHistoryScene(entry, renamed);
                                        if (fromLibrary) showScenes();
                                        else refreshSceneLibrary(true);
                                    }));
                            break;
                        case 2:
                            confirmSceneDeletion(Collections.singletonList(entry), null, fromLibrary);
                            break;
                        case 3:
                            runSceneWork("Could not open " + entry.name, () -> scenes.read(entry),
                                    scene -> chooseScenePhrase(entry, scene,
                                            () -> showSceneActions(entry, back), back));
                            break;
                    }
                })
                .setNegativeButton("Back", (dialog, which) -> {
                    if (back != null) back.run();
                }).show();
    }

    private void chooseScenePhrase(RoutSceneLibrary.Entry entry, GestureScenes.Scene scene,
                                   Runnable back, Runnable done) {
        ArrayList<RoutSceneChain.Phrase> options = new ArrayList<>();
        ArrayList<String> labels = new ArrayList<>();
        options.add(RoutSceneChain.Phrase.AUTO);
        double auto = RoutSceneChain.Phrase.AUTO.resolve(scene, tempoClock.bpm);
        labels.add(auto > 0 ? "Auto  ·  " + RoutSceneChain.displayBeats(auto) + " beats" : "Auto  ·  no playing paths");
        for (int bank = 0; bank < GestureEngine.MIDI_BANKS; bank++) {
            GestureScenes.Scene item = scene.bank(bank);
            if (item == null) continue;
            for (int path = 0; path < item.takes.length; path++) {
                if (item.takes[path] == null) continue;
                RoutSceneChain.Phrase reference = RoutSceneChain.Phrase.reference(bank, path);
                options.add(reference);
                labels.add(RoutPercussion.bankName(bank) + ":" + RoutPercussion.pathName(path)
                        + "  ·  " + RoutSceneChain.displayBeats(reference.resolve(scene, tempoClock.bpm)) + " beats");
            }
        }
        int selected = scene.phrase.setting() > 0 ? labels.size() : -1;
        for (int i = 0; i < options.size(); i++) if (options.get(i).setting() == scene.phrase.setting()) selected = i;
        labels.add(scene.phrase.setting() > 0 ? "Set Beats  ·  " + RoutSceneChain.beatText(scene.phrase.setting())
                : "Set Beats");
        menu().setTitle("Phrase Length  /  " + entry.name)
                .setSingleChoiceItems(labels.toArray(new String[0]), selected, (dialog, index) -> {
                    if (index < options.size()) {
                        saveScenePhrase(entry, options.get(index), done);
                    } else {
                        enterScenePhraseBeats(entry, scene, done, () -> chooseScenePhrase(entry, scene, back, done));
                    }
                }).setNegativeButton("Back", (dialog, which) -> back.run()).show();
    }

    private void enterScenePhraseBeats(RoutSceneLibrary.Entry entry, GestureScenes.Scene scene, Runnable done, Runnable back) {
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        PanelStyle.menuInput(input, thorBuild());
        input.setContentDescription("Scene phrase beats");
        input.setHint("0.25–128 beats");
        if (scene.phrase.setting() > 0) input.setText(RoutSceneChain.beatText(scene.phrase.setting()));
        RoutDialog dialog = menu().setTitle("Phrase Beats  /  " + entry.name).setView(input)
                .setPositiveButton("Save", null).setNegativeButton("Back", (view, which) -> back.run()).create();
        Button apply = dialog.getButton(RoutDialog.BUTTON_POSITIVE);
        apply.setOnClickListener(view -> {
            int quarters = RoutSceneChain.parseQuarters(input.getText().toString());
            if (quarters < 1 || quarters > RoutSceneChain.MAX_QUARTERS) {
                input.setError("Enter 0.25–128 beats in quarter-beat steps");
                return;
            }
            dialog.dismiss();
            saveScenePhrase(entry, RoutSceneChain.Phrase.fixed(quarters), done);
        });
        showNumberDialog(dialog, input, apply, true);
    }

    private void saveScenePhrase(RoutSceneLibrary.Entry entry, RoutSceneChain.Phrase setting, Runnable done) {
        runSceneWork("Could not save the scene phrase", () -> {
            scenes.update(entry, scenes.read(entry).withPhrase(setting));
            return entry;
        }, saved -> {
            if (isCurrentScene(saved)) {
                scenePhrase = setting;
                scheduleWorkingSession();
            }
            toast("Saved phrase length for " + saved.name);
            if (done != null) done.run();
        });
    }

    private void confirmSceneDeletion(List<RoutSceneLibrary.Entry> selected, Runnable closeLibrary,
                                      boolean reopenLibrary) {
        if (selected.isEmpty()) return;
        String title = selected.size() == 1 ? "Delete " + selected.get(0).name + "?"
                : "Delete " + selected.size() + " selected scenes?";
        menu().setTitle(title)
                .setMessage("If a chain uses any of these scenes, edit its steps before playing it again.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (dialog, which) -> {
                    if (closeLibrary != null) closeLibrary.run();
                    deleteScenes(selected, reopenLibrary);
                }).show();
    }

    private void deleteScenes(List<RoutSceneLibrary.Entry> selected, boolean reopenLibrary) {
        runSceneWork("Could not delete the selected scenes", () -> {
            List<RoutSceneLibrary.Entry> deleted = new ArrayList<>();
            for (RoutSceneLibrary.Entry entry : selected) {
                try {
                    scenes.delete(entry);
                    deleted.add(entry);
                } catch (IOException error) {
                    Log.w(TAG, "Could not delete " + entry.name, error);
                }
            }
            return deleted;
        }, deleted -> {
            for (RoutSceneLibrary.Entry entry : deleted) {
                if (isCurrentScene(entry)) setCurrentScene(null);
                replaceHistoryScene(entry, null);
            }
            int failed = selected.size() - deleted.size();
            if (failed != 0) {
                toast("Deleted " + deleted.size() + " of " + selected.size() + " selected scenes");
            }
            if (reopenLibrary) showScenes();
            else refreshSceneLibrary(false);
        });
    }

    private void nameItem(String title, String proposed, String field, int length, Runnable cancel,
                          SceneResult<String> accept) {
        nameItem(title, proposed, field, length, cancel, null, accept, null);
    }

    private void nameItem(String title, String proposed, String field, int length, Runnable cancel,
                          java.util.function.Function<String, String> validate, SceneResult<String> accept,
                          SceneResult<String> copy) {
        LinearLayout body = new LinearLayout(this);
        body.setPadding(0, dp(8), 0, 0);
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        PanelStyle.menuInput(input, thorBuild());
        input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(length)});
        input.setText(proposed);
        input.setSelectAllOnFocus(true);
        input.setHint(field);
        body.addView(input, new LinearLayout.LayoutParams(-1, -2));
        RoutDialog.Builder builder = menu().setTitle(title).setView(body)
                .setPositiveButton(copy == null ? "Save" : "Save / Update", null)
                .setNegativeButton("Cancel", (view, which) -> {
                    if (cancel != null) cancel.run();
                });
        if (copy != null) builder.setNeutralButton("Save a copy", null);
        RoutDialog dialog = builder.create();

        dialog.getButton(RoutDialog.BUTTON_POSITIVE).setOnClickListener(view ->
                submitName(dialog, input, validate, accept));
        if (copy != null) {
            dialog.getButton(RoutDialog.BUTTON_NEUTRAL).setOnClickListener(view ->
                    submitName(dialog, input, validate, copy));
        }
        input.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            dialog.getButton(RoutDialog.BUTTON_POSITIVE).performClick();
            return true;
        });
        input.requestFocus();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.show();
    }

    private void submitName(RoutDialog dialog, EditText input,
                            java.util.function.Function<String, String> validate, SceneResult<String> action) {
        String name = input.getText().toString().trim();
        if (name.isEmpty()) {
            input.setError("Enter a name");
            return;
        }
        if (validate != null) {
            String error = validate.apply(name);
            if (error != null) {
                input.setError(error);
                return;
            }
        }
        dialog.dismiss();
        action.accept(name);
    }

    private void confirmSceneAction(String title, String action, Runnable confirmed) {
        menu().setTitle(title)
                .setPositiveButton(action, (view, which) -> confirmed.run())
                .setNegativeButton("Cancel", null).show();
    }

    private File pendingRecordings() { return new File(getFilesDir(), "recordings"); }

    private void chooseCapture() {
        if (recordingFinishing || resampling) return;
        if (video != null || wave != null) { stopRecording(); return; }
        menu().setTitle("Capture").setItems(new String[]{"Upper screen · MP4", "Both screens · MP4", "Stereo audio · WAV"},
                (dialog, which) -> {
                    recordingMode = RecordingMode.values()[which];
                    if (recordingMode == RecordingMode.WAVE) startWaveRecording(false);
                    else startVideo();
                }).setNegativeButton("Cancel", null).show();
    }

    private void refreshVideoButtons() {
        if (captureTakeButton == null) return;
        boolean active = video != null || wave != null;
        captureTakeButton.setEnabled(!recordingFinishing && !resampling);
        resampleButton.setEnabled(!recordingFinishing && (!active || resampling));
        setText(captureTakeButton, recordingFinishing && !resampling ? "Saving…" : active && !resampling ? "Stop take" : "Capture");
        setText(resampleButton, recordingFinishing && resampling ? "Saving…" : resampling ? "Stop resample" : "Resample");
    }

    private File recordingFile(String extension) {
        String timestamp = new SimpleDateFormat("yyyy-MM-dd_HHmmss-SSS", Locale.US).format(new Date());
        return new File(pendingRecordings(), "ROUT-" + timestamp + "." + extension);
    }

    private void startWaveRecording(boolean sample) {
        if (wave != null || video != null || recordingFinishing) return;
        boolean percussion = chainCursor != null && chainHasInternalSound;
        for (GestureEngine bank : banks) percussion |= internalSound(bank);
        if (!percussion) {
            toast("Enable an internal instrument to record ROUT audio");
            return;
        }
        percussionAudio.open(getSystemService(AudioManager.class));
        String tree = linkedTree();
        if (sample && tree == null) {
            chooseBackupFolder();
            return;
        }
        wave = percussionAudio.record(recordingFile("wav"), (file, error) -> finishRecording(file, error, tree, true, sample));
        resampling = sample && wave != null;
        if (wave != null) recordingMode = RecordingMode.WAVE;
        if (wave == null) toast("ROUT audio is unavailable");
        refreshVideoButtons();
    }

    private void startVideo() {
        if (video != null || wave != null || recordingFinishing) return;
        boolean both = recordingMode == RecordingMode.BOTH;
        Window upper = getWindow();
        Window lower = both && thorPresentation != null ? thorPresentation.getWindow() : null;
        if (both && lower == null) {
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
        String tree = linkedTree();
        video = new RoutVideo(source, recordingFile("mp4"), (file, error) -> finishRecording(file, error, tree, false, false));
        refreshVideoButtons();
    }

    private static Rect videoBounds(Window window) {
        View decor = window.getDecorView();
        return new Rect(0, 0, decor.getWidth(), decor.getHeight());
    }

    private void stopRecording() {
        if (video == null && wave == null) return;
        recordingFinishing = true;
        if (video != null) video.stop();
        else wave.stop();
        refreshVideoButtons();
    }

    private void finishRecording(File file, Exception error, String tree, boolean audio, boolean sample) {
        String type = audio ? "WAV" : "Video";
        String message;
        if (error != null) Log.w(TAG, type + " recording stopped", error);
        if (file == null) message = error == null ? "No " + (audio ? "audio" : "video") + " frames recorded"
                : "Could not save the " + type;
        else if (tree == null) message = type + " ready in Web transfer";
        else {
            try (InputStream input = new FileInputStream(file)) {
                RoutDocuments folder = RoutDocuments.open(getContentResolver(), Uri.parse(tree));
                String name = sample ? folder.receiveSample("Resamples/" + file.getName(), file.length(), input)
                        : folder.receive(file.getName(), file.length(), input, true);
                if (!file.delete()) Log.w(TAG, "Could not clear the saved take from pending recordings");
                message = "Saved " + name;
            } catch (IOException | RuntimeException failure) {
                Log.w(TAG, "Could not copy the recording to Documents", failure);
                message = type + " ready in Web transfer. Check the ROUT folder to save future takes.";
            }
        }
        String result = error != null && file != null ? "Recording stopped early. " + message : message;
        handler.post(() -> {
            video = null;
            percussionAudio.releaseRecording(wave);
            wave = null;
            resampling = false;
            recordingFinishing = false;
            if (isDestroyed() || isFinishing()) return;
            if (audio && started) syncPercussionAudio();
            refreshVideoButtons();
            if (started) toast(result);
        });
    }

    private String linkedTree() { return getPreferences(MODE_PRIVATE).getString(PROJECT_TREE, null); }

    private com.s3g.finder.UsbShare usbShare;
    private boolean linkForUsb;

    private void stopUsbShare() {
        if (usbShare != null) { usbShare.close(); usbShare = null; }
    }

    private void showUsbShare() {
        String root = getPreferences(MODE_PRIVATE).getString(PROJECT_FOLDER, null);
        if (root == null) { chooseBackupFolderForUsb(); return; }
        try {
            if (usbShare == null) usbShare = new com.s3g.finder.UsbShare(this, Uri.parse(root), "ROUT");
        } catch (IOException problem) { toast("USB share: " + problem.getMessage()); return; }
        menu().setTitle("USB Finder")
                .setMessage("On your Mac, open Mount ROUT.command. Eject s3g ROUT in Finder when finished.")
                .setPositiveButton("Done", null)
                .setNegativeButton("Stop sharing", (d, w) -> stopUsbShare()).show();
    }

    private void chooseBackupFolderForUsb() {
        chooseBackupFolder();
        linkForUsb = true;
    }

    private void showWebOptions() {
        if (webShare != null) { showWebAddress(); return; }
        if (!webStarting) startWebShare();
    }

    private void startWebShare() {
        String tree = linkedTree();
        int request = ++webRequest;
        webStarting = true;
        SCENE_FILES.execute(() -> {
            RoutWebShare opened = null;
            String error = null;
            try {
                InetAddress address = wifiAddress();
                RoutDocuments folder = tree == null ? null : RoutDocuments.open(getContentResolver(), Uri.parse(tree));
                opened = new RoutWebShare(getAssets()::open, address, RoutWebShare.PORT,
                        new RoutTransferLibrary(getContentResolver(), folder, pendingRecordings(),
                                entry -> loadSharedSlice(entry, request)));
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
        webDialog = menu().setTitle("Wi-Fi file sharing")
                .setView(PopupInk.sharingDetails(this, thorBuild() ? PanelStyle.regular(this) : android.graphics.Typeface.MONOSPACE,
                        webShare.url(), webShare.code))
                .setPositiveButton("Done", null)
                .setNegativeButton("Stop sharing", (view, which) -> stopWebShare()).show();
        webDialog.setOnDismissListener(view -> webDialog = null);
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

    private static final int OPEN_SCENE_PACK = 460, SAVE_SCENE_PACK = 461;
    private File preparedPack;

    private void showPackOptions() {
        menu().setTitle("Scene packs").setItems(new String[]{"Import pack", "Export pack"}, (dialog, item) -> {
            if (item == 0) choosePackSource();
            else runPackWork(() -> {
                List<List<RoutSceneLibrary.Entry>> entries = new ArrayList<>();
                entries.add(scenes.list());
                entries.add(scenes.listChains());
                return entries;
            }, this::selectPackContents);
        }).setNegativeButton("Back", null).show();
    }

    private void choosePackSource() {
        Runnable files = () -> openFiles(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                .addCategory(Intent.CATEGORY_OPENABLE), RoutDocuments.DOCUMENTS, OPEN_SCENE_PACK);
        String tree = linkedTree();
        if (tree == null) { files.run(); return; }
        runPackWork(() -> {
            List<RoutDocuments.Entry> entries = RoutDocuments.open(getContentResolver(), Uri.parse(tree)).list(false);
            entries.removeIf(entry -> !RoutWebShare.isPack(entry.name));
            return entries;
        }, entries -> {
            String[] names = new String[entries.size() + 1];
            for (int i = 0; i < entries.size(); i++) names[i] = entries.get(i).name;
            names[entries.size()] = "Browse Android Files…";
            menu().setTitle("Import from app folder").setItems(names, (d, i) -> {
                if (i == entries.size()) files.run(); else previewPack(entries.get(i).uri);
            }).setNegativeButton("Back", null).show();
        });
    }

    private void selectPackContents(List<List<RoutSceneLibrary.Entry>> entries) {
        if (entries.get(0).isEmpty() && entries.get(1).isEmpty()) { toast("Save a scene or chain first"); return; }
        ArrayList<String> labels = new ArrayList<>();
        for (RoutSceneLibrary.Entry entry : entries.get(0)) labels.add("Scene   " + entry.name);
        for (RoutSceneLibrary.Entry entry : entries.get(1)) labels.add("Chain   " + entry.name);
        android.widget.ListView list = new android.widget.ListView(this);
        PanelStyle.menuList(list);
        list.setDividerHeight(PopupInk.hairline(this));
        list.setChoiceMode(android.widget.ListView.CHOICE_MODE_MULTIPLE);
        list.setAdapter(new android.widget.ArrayAdapter<String>(this, android.R.layout.simple_list_item_multiple_choice, labels) {
            @Override public View getView(int position, View old, android.view.ViewGroup parent) {
                android.widget.CheckedTextView row = (android.widget.CheckedTextView)super.getView(position, old, parent);
                PanelStyle.menuRow(row, thorBuild());
                row.setCheckMarkDrawable(PanelStyle.menuCheck(GestureActivity.this));
                return row;
            }
        });
        menu().upperEditor(this).setTitle("Select scenes and chains").setView(list)
                .setNegativeButton("Cancel", null).setPositiveButton("Next", (d, n) -> {
                    List<RoutSceneLibrary.Entry> sounds = new ArrayList<>(), chains = new ArrayList<>();
                    int i = 0;
                    for (RoutSceneLibrary.Entry entry : entries.get(0)) if (list.isItemChecked(i++)) sounds.add(entry);
                    for (RoutSceneLibrary.Entry entry : entries.get(1)) if (list.isItemChecked(i++)) chains.add(entry);
                    if (sounds.isEmpty() && chains.isEmpty()) { toast("Choose a scene or chain"); return; }
                    EditText name = new EditText(this);
                    name.setSingleLine(true);
                    name.setText(chains.isEmpty() ? sounds.get(0).name : chains.get(0).name);
                    name.selectAll();
                    menu().setTitle("Name scene pack").setView(name).setNegativeButton("Cancel", null)
                            .setPositiveButton("Prepare", (v, k) -> preparePack(name.getText().toString(), sounds, chains)).show();
                }).show();
    }

    private void preparePack(String title, List<RoutSceneLibrary.Entry> sounds, List<RoutSceneLibrary.Entry> chains) {
        runPackWork(() -> {
            File file = File.createTempFile("scene-pack-", ".tmp", getCacheDir());
            try {
                ScenePack pack = scenes.exportPack(file, title, sounds, chains);
                return new java.util.AbstractMap.SimpleEntry<>(file, pack);
            } catch (IOException | RuntimeException error) { file.delete(); throw error; }
        }, result -> {
            File file = result.getKey();
            ScenePack pack = result.getValue();
            Runnable saveAs = () -> {
                preparedPack = file;
                openFiles(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream")
                        .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, pack.filename()),
                        RoutDocuments.DOCUMENTS, SAVE_SCENE_PACK);
            };
            String tree = linkedTree();
            RoutDialog.Builder options = menu().setTitle(pack.name)
                    .setMessage(pack.summary() + "\nReferenced scenes and audio are included.")
                    .setNegativeButton("Cancel", (v, k) -> file.delete());
            if (tree == null) options.setPositiveButton("Save as", (v, k) -> saveAs.run());
            else options.setNeutralButton("Save as", (v, k) -> saveAs.run())
                    .setPositiveButton("App folder", (v, k) -> runPackWork(() -> {
                        try (java.io.FileInputStream in = new java.io.FileInputStream(file)) {
                            return RoutDocuments.open(getContentResolver(), Uri.parse(tree))
                                    .receive(pack.filename(), file.length(), in, false);
                        } finally { file.delete(); }
                    }, saved -> toast("Saved " + saved)));
            RoutDialog dialog = options.show();
            dialog.setOnCancelListener(d -> file.delete());
        });
    }

    private void previewPack(Uri uri) {
        runPackWork(() -> {
            File file = File.createTempFile("scene-pack-", ".tmp", getCacheDir());
            try {
                try (InputStream in = getContentResolver().openInputStream(uri);
                     FileOutputStream out = new FileOutputStream(file)) {
                    if (in == null) throw new IOException("Cannot open scene pack");
                    ScenePack.copy(in, out, ScenePack.MAX_BYTES + (16L << 20));
                }
                ScenePack pack = ScenePack.inspect(file, RoutSceneLibrary.PACK_APP);
                String info = pack.summary() + "\n\n" + android.text.TextUtils.join("\n", pack.scenes.values());
                if (!pack.chains.isEmpty()) info += "\n\nChains\n" + android.text.TextUtils.join("\n", pack.chains);
                if (scenes.importedPack(pack)) info = "Already imported. Import again to add separate copies.\n\n" + info;
                return new java.util.AbstractMap.SimpleEntry<>(file, pack.name + "\n" + info);
            } catch (IOException | RuntimeException error) { file.delete(); throw error; }
        }, result -> {
            File file = result.getKey();
            RoutDialog dialog = menu().setTitle("Import scene pack").setMessage(result.getValue())
                    .setNegativeButton("Cancel", (v, k) -> file.delete()).setPositiveButton("Import", (v, k) ->
                            runPackWork(() -> {
                                try { return scenes.importPack(file); } finally { file.delete(); }
                            }, pack -> { refreshSceneLibrary(false); toast("Added " + pack.name); })).show();
            dialog.setOnCancelListener(d -> file.delete());
        });
    }

    private void savePreparedPack(Uri uri) {
        File file = preparedPack;
        preparedPack = null;
        if (file == null || !file.isFile()) { toast("Prepare the pack again"); return; }
        runPackWork(() -> {
            try (java.io.OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                if (out == null) throw new IOException("Cannot write pack");
                java.nio.file.Files.copy(file.toPath(), out);
            } finally { file.delete(); }
            return "Scene pack saved";
        }, this::toast);
    }

    private <T> void runPackWork(SceneWork<T> work, SceneResult<T> finished) {
        SCENE_FILES.execute(() -> {
            try {
                T result = work.run();
                handler.post(() -> { if (!isDestroyed() && !isFinishing()) finished.accept(result); });
            } catch (IOException | RuntimeException error) {
                Log.w(TAG, "Scene pack", error);
                handler.post(() -> {
                    if (!isDestroyed() && !isFinishing()) toast("Scene pack: " + error.getMessage());
                });
            }
        });
    }

    private void showProjectOptions() {
        boolean linked = getPreferences(MODE_PRIVATE).contains(PROJECT_TREE);
        String[] options = {"Back up project", "Restore project", linked ? "Change backup folder" : "Choose backup folder"};
        menu().setTitle("ROUT project")
                .setItems(options, (view, which) -> {
                    if (which == 0) backupProject();
                    else if (which == 1) chooseProject();
                    else chooseBackupFolder();
                })
                .setNegativeButton("Back", (view, which) -> showScenes()).show();
    }

    private void chooseBackupFolder() {
        chooseBackupFolder(CHOOSE_ROUT_FOLDER);
    }

    private void chooseBackupFolder(int request) {
        linkForUsb = false;
        menu().setTitle("ROUT folder")
                .setMessage("Choose Documents in Android Files. ROUT creates s3g ROUT inside it for project backups, recordings and browser transfer.")
                .setPositiveButton("Choose folder", (view, which) -> openFiles(
                        new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                                .addFlags(FOLDER_ACCESS | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                                        | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION),
                        RoutDocuments.DOCUMENTS, request))
                .setNegativeButton("Cancel", null).show();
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
        if (request == SAVE_SCENE_PACK || request == OPEN_SCENE_PACK) {
            Uri selected = result == RESULT_OK && data != null ? data.getData() : null;
            if (request == SAVE_SCENE_PACK) {
                if (selected != null) savePreparedPack(selected);
                else if (preparedPack != null) { preparedPack.delete(); preparedPack = null; }
            } else if (selected != null) previewPack(selected);
            return;
        }
        if (result != RESULT_OK || data == null || data.getData() == null) {
            if (request == OPEN_SAMPLE_WAV || request == OPEN_SAMPLE_FOLDER) sampleImportTarget = null;
            if (request == SAVE_SLICE_WAV) pendingSliceExport = null;
            return;
        }
        Uri uri = data.getData();
        if (request == CHOOSE_ROUT_FOLDER || request == CHOOSE_PROJECT_SAVE_FOLDER) {
            boolean forUsb = linkForUsb;
            linkForUsb = false;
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
                stopUsbShare();
                stopWebShare();
                toast("ROUT backup folder ready");
                if (request == CHOOSE_PROJECT_SAVE_FOLDER) backupProject();
                else if (forUsb) showUsbShare();
                else showProjectOptions();
            });
        } else if (request == OPEN_SAMPLE_WAV || request == OPEN_SAMPLE_FOLDER) {
            SampleImport target = sampleImportTarget;
            sampleImportTarget = null;
            if (target != null && request == OPEN_SAMPLE_FOLDER) {
                try {
                    showSampleFolder(target, RoutDocuments.viewTree(getContentResolver(), uri), "Sample folder", null);
                } catch (IllegalArgumentException unavailable) {
                    toast("Choose a readable sample folder");
                }
            } else importSampleWav(target, uri, null);
        } else if (request == SAVE_SLICE_WAV) {
            saveSliceWav(uri);
        } else if (request == OPEN_ROUT_PROJECT) {
            menu().setTitle("Restore ROUT project?")
                    .setMessage("Restoring adds the saved scenes to your library and opens the backup’s working lanes and MIDI settings.")
                    .setPositiveButton("Restore", (view, which) -> restoreProject(uri))
                    .setNegativeButton("Cancel", null).show();

        }
    }

    private void backupProject() {
        String tree = getPreferences(MODE_PRIVATE).getString(PROJECT_TREE, null);
        if (tree == null) {
            chooseBackupFolder(CHOOSE_PROJECT_SAVE_FOLDER);
            return;
        }
        String proposed = getPreferences(MODE_PRIVATE).getString(LAST_PROJECT_NAME, null);
        if (proposed == null) {
            proposed = "ROUT-" + new SimpleDateFormat("yyyy-MM-dd_HHmmss-SSS", Locale.US).format(new Date());
        }
        nameItem("Save project", proposed, "Project name",
                ProjectFilename.MAX_STEM + RoutSceneLibrary.PROJECT_EXTENSION.length(), null,
                ProjectFilename::error, entered -> saveProject(tree, ProjectFilename.stem(entered), false),
                entered -> saveProject(tree, ProjectFilename.stem(entered), true));
    }

    private void saveProject(String tree, String stem, boolean makeCopy) {
        GestureScenes.Scene working = snapshotScene();
        GestureMidiMap routing = midiMap;
        RoutBankChannels channels = bankChannels;
        boolean spatial = analysisEnabled;
        List<RoutModulation.Mapping> midiLearn = learnedMappings;
        runSceneWork("Backup failed. Check the folder in Android Files and try again.", () -> {
            File staged = File.createTempFile("rout-project-", ".tmp", getCacheDir());
            try {
                scenes.exportProject(staged, working, routing, spatial, midiLearn, channels);
                return RoutDocuments.open(getContentResolver(), Uri.parse(tree)).writeBackup(staged, stem, makeCopy);
            } finally {
                staged.delete();
            }
        }, saved -> {
            if (!makeCopy || !getPreferences(MODE_PRIVATE).contains(LAST_PROJECT_NAME)) {
                getPreferences(MODE_PRIVATE).edit().putString(LAST_PROJECT_NAME, ProjectFilename.stem(saved)).apply();
            }
            toast("Saved " + saved);
        });
    }

    private void restoreProject(Uri uri) {
        runSceneWork("Could not restore this ROUT project", () -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IOException("Cannot read this backup");
                RoutSceneLibrary.Project imported = scenes.importProject(in);
                String name = RoutDocuments.projectName(getContentResolver(), uri);
                getPreferences(MODE_PRIVATE).edit().putString(LAST_PROJECT_NAME, name).apply();
                return imported;
            }
        }, project -> {
            setBankChannels(project.channels);
            updateMidiRouting(project.midi, project.spatialMidi);
            persistLearnedMappings(project.midiLearn);
            getPreferences(MODE_PRIVATE).edit().putInt("zFullScalePx", project.working.zRange)
                    .putBoolean("spatialMidi", analysisEnabled).putBoolean("midiPaired", midiMap.paired)
                    .putString("midiCc7", midiMap.preference()).apply();
            clearChain();
            rememberUndo();
            restoreScene(project.working, SystemClock.uptimeMillis(), false);
            setCurrentScene(null);
            refreshSceneLibrary(false);
            toast("Restored " + project.scenes + " scenes and " + project.chains + " chains");
        });
    }

    void scheduleWorkingSession() {
        if (!thorBuild() || !started || chainCursor != null) return;
        handler.removeCallbacks(workingCheckpoint);
        handler.postDelayed(workingCheckpoint, 850);
    }

    private void saveWorkingSession() {
        handler.removeCallbacks(workingCheckpoint);
        if (!thorBuild() || !started) return;
        RoutSceneLibrary.Working working = new RoutSceneLibrary.Working(
                snapshotScene(), currentScene, selection, selectedPad);
        pendingWorking = working;
        SCENE_FILES.execute(() -> {
            try {
                scenes.writeWorking(working);
                handler.post(() -> {
                    if (pendingWorking == working) pendingWorking = null;
                });
            } catch (IOException | RuntimeException error) {
                Log.e(TAG, "Could not save the working session", error);
            }
        });
    }

    private void recoverWorkingSession() {
        try {
            RoutSceneLibrary.Working working = pendingWorking == null ? scenes.readWorking() : pendingWorking;
            if (working == null) return;
            restoreScene(working.scene, SystemClock.uptimeMillis(), false, false);
            selection = bankSelections[activeBank] = working.path;
            selectedPad = bankPads[activeBank] = working.node;
            setCurrentScene(working.entry);
            updateAfterLoopEdit(SystemClock.uptimeMillis());
        } catch (IOException error) {
            Log.w(TAG, "Could not recover the working session", error);
        }
    }

    private GestureScenes.Scene snapshotBank(GestureEngine bank) {
        return new GestureScenes.Scene(bank.snapshot(), zFullScale,
                bank.snapshotGroupMotions(), bank.snapshotGroupBlends(), bank.percussion, bank.synth,
                bank.modulation, bank.bankMuted, bank.clips);
    }

    private GestureScenes.Scene snapshotScene() {
        GestureScenes.Scene[] saved = new GestureScenes.Scene[banks.length];
        for (int i = 0; i < banks.length; i++) saved[i] = snapshotBank(banks[i]);
        return GestureScenes.Scene.withBanks(saved, activeBank, tempoClock.bpm, masterLevel, percEffects)
                .withPhrase(scenePhrase).withGroups(percussionAudio.bankGroups);
    }

    private void loadScene(GestureScenes.Scene scene) {
        clearChain();
        rememberUndo();
        boolean play = !pathTransportPaused || GestureEngine.anyPathPlaying(banks);
        restoreScene(scene, SystemClock.uptimeMillis(), true, play);
    }

    private Runnable scenePanelToReopen() {
        boolean follow = followedMixer;
        if (bankMeters != null) {
            RoutMixerNavigation.Position focus = mixerNavigation.position();
            return () -> {
                showBankMixer(false, follow);
                mixerNavigation.restore(focus, activeBank);
            };
        }
        if (mixerPage != null) {
            PercPage page = mixerPage;
            int bank = mixerBank;
            int strip = insertStrip;
            return () -> {
                if (strip >= 0 && banks[activeBank].noteMode()) { showInsertEditor(activeBank, strip); return; }
                if (!follow && (activeThorPage == THOR_PERC || activeThorPage == THOR_SYNTH)) showNotePage(page);
                else showStripMixer(follow ? bank : activeBank, page, follow);
            };
        }
        if (editingOutput) return this::showAudioOutput;
        if (editingTempo) return this::showNoteTempo;
        if (editingBus != null) {
            RoutPercussionMix.Bus bus = editingBus;
            return () -> showPercussionEffect(bus);
        }
        if (editingSynthEffect != null) {
            SynthEffect effect = editingSynthEffect;
            return () -> showSynthEffect(effect);
        }
        if (modPatch != null) {
            RoutModPatchView previous = modPatch;
            return () -> showModMap(previous);
        }
        if (highPassPlot != null) return this::showHighPass;
        if (sliceEditor != null) return this::showSliceEditor;
        if (sampleNodePanel != null || drumEditor != null) return () -> {
            if (engine.synthMode()) showSynthEditor();
            else if (engine.percussionMode()) showDrumEditor();
        };
        if (sampleSoundPanel != null || soundBrowser != null) return () -> {
            if (engine.sampleMode()) showSampleSounds();
            else if (engine.noteMode()) openSoundPresets(engine.synthMode(), null);
        };
        if (controlClipTimeline != null) return this::showParameterClips;
        return null;
    }

    private void restoreScene(GestureScenes.Scene scene, long now, boolean keepClock) {
        restoreScene(scene, now, keepClock, true);
    }

    private void restoreScene(GestureScenes.Scene scene, long now, boolean keepClock, boolean play) {
        restoreScene(scene, now, keepClock, play, null);
    }

    private void restoreScene(GestureScenes.Scene scene, long now, boolean keepClock, boolean play, RoutSceneChain.Step cue) {
        if (soundDestinationDialog != null) soundDestinationDialog.dismiss();
        if (dj44 != null) {
            dj44.endScrubs(now);
            dj44.resetSceneControls();
        }
        djScene = null;
        scenePhrase = scene.phrase;
        if (engine.capturingSynthKeys() || engine.linkedCapture()) capture = false;
        // Groups reads the current mix on every gesture. Other editors bind to bank objects
        // that are replaced below, so rebuild them against the incoming scene.
        boolean keepGroups = keepClock && groupAssignments != null;
        boolean keepPanel = keepClock && (keepGroups || chainOverlay);
        Runnable reopen = keepClock && !keepPanel && upperPanel != null ? scenePanelToReopen() : null;
        int path = selection, pad = selectedPad;
        cancelBankTouch(now, keepPanel);
        for (int index = 0; index < banks.length; index++) {
            banks[index].pause(now);
            releaseBankNotes(index);
        }
        flushMidi(now);
        if (!keepClock) {
            tempoClock.reset(now, scene.bpm);
            updateMidiClockGrid();
            if (play) clockOut.play(true);
            else clockOut.stop(true);
            masterLevel = scene.master;
            percussionAudio.setMaster(masterLevel);
            getPreferences(MODE_PRIVATE).edit().putInt("globalBpm", tempoClock.bpm)
                    .putInt("percMaster", masterLevel).apply();
        }
        setBankAssignments(cue == null ? scene.groups : cue.recallMix(scene.groups), now);
        percEffects = scene.effects;
        updatePercussionEffects();
        for (int i = 0; i < banks.length; i++) {
            GestureScenes.Scene saved = scene.bank(i);
            GestureEngine bank = banks[i];
            if (bank.percussion != null) bank.percussion.kitGeneration.cancel();
            bank.percussion = thorBuild() && saved != null && saved.percussion != null
                    ? saved.percussion.copy() : null;
            bank.synth = thorBuild() && saved != null && saved.synth != null ? saved.synth.copy() : null;
            setModulation(bank, thorBuild() && saved != null ? saved.modulation : RoutModulation.Config.DEFAULT);
            bank.setBankMuted(saved != null && saved.muted);
            bank.clips = thorBuild() && saved != null ? saved.clips.copy() : new RoutParameterClips();
            bank.clips.restart(now);
            if (cue != null) cue.recallClip(i, bank, now);
            if (saved == null) bank.clearRecordedLoops(now);
            else bank.load(saved.takes, saved.groupMotions, saved.groupBlends, now);
            if (!play) bank.pause(now);
        }
        syncPercussionAudio();
        surface.updateInstrumentAspect();
        pathTransportPaused = !play;
        zFullScale = scene.zRange;
        Arrays.fill(bankSelections, -1);
        Arrays.fill(laneEditorSelections, -1);
        Arrays.fill(bankPads, -1);
        if (thorBuild()) setBankPickerVisible(false);
        else setGrouping(false);
        int bank = thorBuild() ? scene.activeBank : 0;
        if (reopen != null) {
            bankSelections[bank] = path;
            bankPads[bank] = pad;
        }
        showBank(bank, keepClock);
        closePathBuilder();
        if (keepGroups) refreshSceneGroupMix();
        if (reopen != null) reopen.run();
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
            rememberUndo();
            engine.clear(lane, now);
            if (lane.duration == 0) {
                selection = index;
                touchReadout.setText(pathAddress(index)
                        + " deleted  ·  ready as a Path capture target");
            }
        } else {
            engine.toggle(lane, now);
        }
        updateAfterLoopEdit(now);
    }

    private void updateAfterLoopEdit(long now) {
        scheduleWorkingSession();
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
            if (lane.capturing || lane.recordedKeys != null && !lane.recordedKeys.isEmpty()) state = "●  Rec";
            else if (lane.pointer >= 0) state = "Live";
            else if (lane.duration == 0) state = selection == i && fieldMode() ? "Target" : "Empty";
            else state = String.format(Locale.US, "%s  %.1fs",
                    lane.playing ? "Ⅱ" : lane.transportHeld ? "Held" : "▶", lane.duration * .001f);
            control.setText(state);
            control.setEnabled(lane.duration > 0);
            control.setTextColor(laneColors[i]);
            setButtonFill(control, lane.playing || lane.duration == 0 && selection == i && fieldMode()
                    ? TRANSPORT_ACTIVE : SURFACE);
            control.setContentDescription("Gesture " + (i + 1) + ", " + state
                    + (lane.duration > 0 ? ", tap to play or pause, hold to delete lane" : ""));
            String laneAction;
            if (thorBuild() && activeThorPage == THOR_CREATE) {
                laneAction = ", tap to target for generation";
            } else if (grouping && (thorBuild() || fieldMode())) {
                if (lane.duration == 0) laneAction = "";
                else if (lane.group == engine.activeGroup) laneAction = ", tap to unassign";
                else laneAction = ", tap to assign to " + groupName(engine.activeGroup);
            } else if (lane.duration == 0) {
                laneAction = fieldMode() ? ", tap to target for Path capture" : "";
            } else if (ringsMode) laneAction = ", tap to select and edit ring";
            else if (spaceMode) laneAction = ", tap to highlight and edit trajectory";
            else laneAction = ", tap to edit, hold for takeover";
            String deck = djDeckMark(i);
            laneTiles[i].setContentDescription("Lane " + (i + 1) + ", " + state
                    + (deck.isEmpty() ? "" : ", DJ44 " + deck)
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
        content.setPadding(0, dp(8), 0, 0);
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
        CheckBox helpers = new CheckBox(this);
        PanelStyle.menuToggle(helpers, thorBuild());
        helpers.setText("Helper text");
        helpers.setChecked(showHelpers);
        content.addView(helpers, new LinearLayout.LayoutParams(-1, dp(44)));
        CheckBox spatialMidi = new CheckBox(this);
        PanelStyle.menuToggle(spatialMidi, thorBuild());
        spatialMidi.setText("Spatial MIDI");
        spatialMidi.setChecked(analysisEnabled);
        content.addView(spatialMidi, new LinearLayout.LayoutParams(-1, dp(44)));
        CheckBox paired = new CheckBox(this);
        PanelStyle.menuToggle(paired, thorBuild());
        paired.setText("14-bit CC");
        paired.setChecked(midiMap.paired);
        content.addView(paired, new LinearLayout.LayoutParams(-1, dp(44)));
        int[] assignments = midiMap.standardCopy();
        TextView format = label("", 12, MUTED);
        format.setText(formatDescription(paired.isChecked()));
        paired.setOnCheckedChangeListener((button, checked) -> format.setText(formatDescription(checked)));
        content.addView(format);
        Button editCc = button("CC assignments");
        PanelStyle.menuButton(editCc, thorBuild(), false);
        PopupInk.action(editCc, false);
        editCc.setOnClickListener(view -> new CcEditor(paired.isChecked(), assignments).show());
        LinearLayout.LayoutParams ccLayout = new LinearLayout.LayoutParams(-1, dp(48));
        ccLayout.topMargin = dp(10);
        content.addView(editCc, ccLayout);
        if (engine.percussionMode() && !engine.sampleMode()) {
            Button percMidi = button("PERC MIDI NOTES");
            PanelStyle.menuButton(percMidi, thorBuild(), false);
            PopupInk.action(percMidi, false);
            percMidi.setOnClickListener(view -> editPercMidi());
            content.addView(percMidi, new LinearLayout.LayoutParams(-1, dp(48)));
        }
        menu()
                .setTitle("Settings")
                .setView(scrollSettings(content))
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Apply", (confirmation, which) -> {
                    showHelpers = helpers.isChecked();
                    applyHelperVisibility();
                    zFullScale = scale.getProgress() + 8;
                    analysisEnabled = spatialMidi.isChecked();
                    GestureMidiMap updated = new GestureMidiMap(paired.isChecked(), assignments);
                    updateMidiRouting(updated, analysisEnabled);
                    getPreferences(MODE_PRIVATE).edit().putInt("zFullScalePx", zFullScale)
                            .putBoolean("showHelpers", showHelpers)
                            .putBoolean("spatialMidi", analysisEnabled)
                            .putBoolean("midiPaired", midiMap.paired)
                            .putString("midiCc7", midiMap.preference()).apply();
                    showMidiConnection();
                    flushMidi(SystemClock.uptimeMillis());
                })
                .show();
    }

    private void editPercMidi() {
        int bank = activeBank;
        RoutPercussion kit = engine.percussion;
        RoutPercussion draft = kit.copy();
        LinearLayout content = controlPanel(LinearLayout.VERTICAL);
        for (int pad = 0; pad < RoutPercussion.PADS; pad++) {
            int node = pad;
            Button assignment = button(percNoteLabel(draft, node));
            PanelStyle.menuButton(assignment, thorBuild(), false);
            PopupInk.action(assignment, false);
            assignment.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            assignment.setOnClickListener(view -> choosePercNote(draft, node, assignment));
            addPanelBelow(content, assignment, -1);
        }
        menu().setTitle("PERC MIDI NOTES  /  BANK " + RoutPercussion.bankName(bank) + "  /  CH " + bankChannels.get(bank, RoutBankChannels.Role.NOTES))
                .setView(scrollSettings(content)).setNegativeButton("Cancel", null)
                .setPositiveButton("Apply", (dialog, which) -> {
                    if (banks[bank].percussion != kit
                            || Arrays.equals(kit.midiNotes, draft.midiNotes)) return;
                    rememberUndo();
                    releaseBankNotes(bank);
                    kit.kitGeneration.cancel();
                    System.arraycopy(draft.midiNotes, 0, kit.midiNotes, 0, RoutPercussion.PADS);
                }).show();
    }

    private void choosePercNote(RoutPercussion draft, int node, Button assignment) {
        String[] choices = new String[129];
        RoutPercussion auto = draft.copy();
        auto.midiNotes[node] = RoutPercussion.AUTO_GM;
        choices[0] = "AUTO GM  /  " + RoutPercussion.gmName(auto.note(node));
        for (int note = 0; note < 128; note++) choices[note + 1] = RoutPercussion.gmName(note);
        menu().setTitle(nodeAddress(node) + "  /  MIDI NOTE")
                .setSingleChoiceItems(choices, draft.midiNotes[node] + 1, (dialog, value) -> {
                    draft.midiNotes[node] = value - 1;
                    setText(assignment, percNoteLabel(draft, node));
                }).setNegativeButton("Cancel", null).show();
    }

    private String percNoteLabel(RoutPercussion kit, int pad) {
        String setting = kit.midiNotes[pad] == RoutPercussion.AUTO_GM ? "AUTO  /  " : "";
        return nodeAddress(pad) + "  /  " + setting + RoutPercussion.gmName(kit.note(pad));
    }

    private void applyHelperVisibility() {
        if (touchReadout != null) touchReadout.setVisibility(showHelpers ? View.VISIBLE : View.INVISIBLE);
        if (rings != null) rings.setHelp(showHelpers);
        if (space != null) space.setHelp(showHelpers);
        if (surface != null) surface.invalidate();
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
        private final Runnable applied;
        private final TextView[] values = new TextView[GestureMidiMap.SIGNALS];
        private final Button[] laneSelectors = new Button[GestureEngine.LANES];
        private TextView help;
        private int lane;

        CcEditor(boolean paired, int[] settingsDraft) { this(paired, settingsDraft, null); }

        CcEditor(boolean paired, int[] settingsDraft, Runnable applied) {
            this.paired = paired;
            this.settingsDraft = settingsDraft;
            this.applied = applied;
            lane = applied == null ? 0 : Math.max(0, selection);
            editing = settingsDraft.clone();
            automatic = paired ? new GestureMidiMap(true, editing) : null;
        }

        void show() {
            boolean full = thorBuild();
            boolean wide = full && getResources().getConfiguration().screenWidthDp >= 600;
            LinearLayout content = new LinearLayout(GestureActivity.this);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPadding(0, dp(8), 0, 0);
            content.setFocusableInTouchMode(true);
            LinearLayout selectors = new LinearLayout(GestureActivity.this);
            for (int i = 0; i < laneSelectors.length; i++) {
                int index = i;
                Button selector = button(full ? "P" + (i + 1) : Integer.toString(i + 1));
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
            LinearLayout fields = controlPanel(LinearLayout.VERTICAL);
            LinearLayout row = null;
            for (int i = 0; i < values.length; i++) {
                if (i == 0 || (wide ? i == 3 : i % 2 == 0)) {
                    row = controlPanel(LinearLayout.HORIZONTAL);
                    row.setBaselineAligned(false);
                    fields.addView(row);
                }
                addField(row, i);
            }
            if (full) content.addView(scrollSettings(fields), new LinearLayout.LayoutParams(-1, 0, 1));
            else content.addView(fields);
            RoutDialog.Builder builder = menu().upperEditor(GestureActivity.this)
                    .setTitle(paired ? "AUTOMATIC 14-BIT CCs" : "EDIT 7-BIT CCs")
                    .setView(full ? content : scrollSettings(content)).setPositiveButton("Done", null);
            if (!paired) {
                if (!full) builder.setNegativeButton("Cancel", null);
                builder.setNeutralButton("Defaults", null);
            }
            RoutDialog dialog = builder.show();

            renderLane();
            content.requestFocus();
            Window window = dialog.getWindow();
            if (window != null) window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            if (!paired) {
                dialog.getButton(RoutDialog.BUTTON_NEUTRAL).setOnClickListener(view -> {
                    System.arraycopy(GestureMidiMap.defaults(), 0, editing, 0, editing.length);
                    renderLane();
                });
            }
            dialog.getButton(RoutDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                if (!readLane()) return;
                String problem = GestureMidiMap.validate(editing);
                if (problem != null) {
                    help.setText(problem);
                    help.setTextColor(RECORD);
                    return;
                }
                System.arraycopy(editing, 0, settingsDraft, 0, editing.length);
                dialog.dismiss();
                if (!paired && applied != null) applied.run();
            });
        }

        private void addField(LinearLayout row, int signal) {
            String name = GestureMidiMap.signalName(signal);
            LinearLayout group = new LinearLayout(GestureActivity.this);
            group.setOrientation(LinearLayout.VERTICAL);
            group.setPadding(dp(thorBuild() ? 9 : 4), dp(thorBuild() ? 7 : 3), dp(thorBuild() ? 9 : 4), 0);
            if (thorBuild()) {
                group.setAddStatesFromChildren(true);
                group.setBackground(PopupInk.parameterCard(GestureActivity.this));
            }
            group.addView(label(thorBuild() ? name.toUpperCase(Locale.ROOT) : name, 12, MUTED));
            if (paired) {
                TextView value = label("", 15, INK);
                PanelStyle.menuText(value, thorBuild(), false);
                if (thorBuild()) {
                    value.setGravity(Gravity.CENTER_VERTICAL);
                    value.setMinHeight(dp(44));
                }
                values[signal] = value;
            } else {
                EditText input = new EditText(GestureActivity.this);
                input.setSingleLine(true);
                input.setInputType(InputType.TYPE_CLASS_NUMBER);
                PanelStyle.menuInput(input, thorBuild());
                if (thorBuild()) {
                    input.setBackground(null);
                    input.setPadding(0, 0, 0, 0);
                }
                input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(3)});
                input.setHint("Off");
                values[signal] = input;
            }
            values[signal].setContentDescription(name + " CC");
            group.addView(values[signal], new LinearLayout.LayoutParams(-1, -2));
            LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(0, -2, 1);
            if (thorBuild()) {
                slot.topMargin = dp(5);
                if (row.getChildCount() > 0) slot.setMarginStart(dp(5));
            }
            row.addView(group, slot);
        }

        private void renderLane() {
            help.setTextColor(MUTED);
            help.setText(paired ? "MSB / LSB · Gate and Ready use one CC each"
                    : "CC 0–119 · Leave a field blank to turn it off");
            for (int i = 0; i < laneSelectors.length; i++) {
                if (thorBuild()) PanelStyle.tab(laneSelectors[i], i == lane, laneColors[i]);
                else setButtonFill(laneSelectors[i], i == lane ? TRANSPORT_ACTIVE : SURFACE);
                laneSelectors[i].setTextColor(i == lane ? laneColors[i] : INK);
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

    private RoutDialog.Builder menu() { return new RoutDialog.Builder(this, thorBuild()); }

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
        return button(text, false);
    }

    private Button button(String text, boolean centerCapitals) {
        Button view = centerCapitals ? new Button(this) {
            private final android.graphics.Rect cap = new android.graphics.Rect();

            @Override protected void onDraw(android.graphics.Canvas canvas) {
                // Center the visible capitals in the painted button, including after font autosizing.
                getPaint().getTextBounds("H", 0, 1, cap);
                int saved = canvas.save();
                canvas.translate(0, Math.round(getHeight() * .5f - getBaseline() - cap.exactCenterY()));
                super.onDraw(canvas);
                canvas.restoreToCount(saved);
            }
        } : new Button(this);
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
            int color = laneColors[index];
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
            String path = RoutPercussion.pathName(index);
            canvas.drawText(path, left, dp(16), paint);
            String deck = djDeckMark(index);
            if (!deck.isEmpty()) {
                float labelEnd = left + paint.measureText(path);
                paint.setColor(PanelStyle.TEXT);
                paint.setTextSize(dp(10));
                canvas.drawText(deck, labelEnd + dp(4), dp(16), paint);
            }
            if (takeoverLane == index || lane.overriding) {
                paint.setColor(RECORD);
                canvas.drawRect(right - dp(7), dp(7), right, dp(14), paint);
            } else if (thor && lane.group != GestureEngine.NO_GROUP) {
                String membership = groupName(lane.group);
                paint.setTextSize(dp(12));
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
        private final RoutPercussionField percussionField = new RoutPercussionField();
        private final RoutSynthField synthField = new RoutSynthField();
        private final SparseArray<RoutPercussion.Contact> drumTouches = new SparseArray<>();
        private int padPointer = -1, cellPointer = -1;
        private float padOffsetX, padOffsetY;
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

        private void releaseMissingSynthTouches(int presentIds, long time) {
            if (engine.releaseMissingSynthTouches(presentIds, time)) {
                updateSynthOutput(activeBank);
                refreshLanes();
                nextFrame();
            }
        }

        @Override protected void onDetachedFromWindow() {
            releaseMissingSynthTouches(0, SystemClock.uptimeMillis());
            super.onDetachedFromWindow();
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            super.onSizeChanged(width, height, oldWidth, oldHeight);
            updateInstrumentAspect();
        }

        void updateInstrumentAspect() {
            if (getWidth() == 0 || getHeight() == 0) return;
            float aspect = (float) getWidth() / getHeight();
            for (GestureEngine bank : banks) {
                if (bank.percussion != null) bank.percussion.aspect = aspect;
                if (bank.synth != null) bank.synth.aspect = aspect;
            }
        }

        void cancelTouches(long time) {
            drumTouches.clear();
            padPointer = cellPointer = -1;
            releaseMissingSynthTouches(0, time);
            for (GestureEngine.Lane lane : engine.lanes) {
                if (lane.pointer >= 0) engine.end(lane, time, lane.keyNote != RoutSynth.REST);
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
            long now = SystemClock.uptimeMillis();
            if (engine.percussionMode()) {
                percussionField.draw(canvas, engine.percussion, getWidth(), getHeight(),
                        getResources().getDisplayMetrics().density, padControls() ? selectedPad : -1, now);
            } else if (engine.synthMode()) {
                synthField.draw(canvas, engine, getWidth(), getHeight(),
                        getResources().getDisplayMetrics().density, PanelStyle.regular(getContext()),
                        editingSynthCells() ? selectedSynthCell : -1);
            } else {
                paint.setColor(0xff36474a);
                int step = dp(20);
                for (int x = step; x < getWidth(); x += step) {
                    for (int y = step; y < getHeight(); y += step) {
                        canvas.drawCircle(x, y, dp(1) * .55f, paint);
                    }
                }
            }
            boolean hasGesture = false;
            for (int i = 0; i < engine.lanes.length; i++) {
                GestureEngine.Lane lane = engine.lanes[i];
                hasGesture |= lane.gate || lane.duration > 0;
                drawPath(canvas, lane, laneColors[i], now,
                        editingSelectedPath() && i == selection);
                GestureEngine.Sample cursor = engine.visibleCursor(lane);
                if (cursor != null) drawContact(canvas, cursor, lane.gate, i);
            }
            if (creatingPath()) drawPathPoints(canvas);
            if (showHelpers && (creatingPath() || grouping || editingSelectedPath()
                    || !hasGesture && !engine.noteMode())) {
                paint.setTypeface(mono);
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setColor(MUTED);
                paint.setTextSize(dp(15));
                if (creatingPath()) {
                    canvas.drawText(pathShape.hint + "  ·  " + pathPoints.size() + "/" + pathShape.max,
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
                    ? laneColors[selection] : capture ? RECORD : SURFACE_EDGE);
            field.inset(dp(1) * .5f, dp(1) * .5f);
            canvas.drawRect(field, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        private void drawPathPoints(Canvas canvas) {
            int color = selection >= 0 ? laneColors[selection] : INK;
            paint.setColor(withAlpha(color, 165));
            paint.setStrokeWidth(dp(2));
            int count = pathPoints.size();
            int edges = count >= 3 ? count : count - 1;
            for (int i = 0; i < edges; i++) {
                GestureEngine.Sample from = pathPoints.get(i), to = pathPoints.get((i + 1) % count);
                canvas.drawLine(x(from), y(from), x(to), y(to), paint);
            }
            paint.setColor(color);
            for (GestureEngine.Sample point : pathPoints) {
                canvas.drawCircle(x(point), y(point), dp(3) + point.z * dp(6), paint);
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
            int color = laneColors[index];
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
            canvas.drawText(RoutPercussion.pathName(index), x, labelY, paint);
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
            if (engine.synthMode()) {
                // UP still includes the lifting finger. Let its normal handler finish the take.
                // A new DOWN starts a fresh stream, even when Android recycles its pointer ID.
                int presentIds = 0;
                if (action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_CANCEL
                        && !editingSynthCells() && !creatingPath() && !transforming) {
                    for (int i = 0; i < event.getPointerCount(); i++) {
                        if (action != MotionEvent.ACTION_POINTER_DOWN || i != index) {
                            presentIds |= 1 << event.getPointerId(i);
                        }
                    }
                }
                releaseMissingSynthTouches(presentIds, event.getEventTime());
            }
            if (padControls()) return movePercussionPad(event);
            if (editingSynthCells()) return moveSynthCell(event);
            if (creatingPath()) {
                if (action == MotionEvent.ACTION_DOWN && pathPoints.size() < pathShape.max) {
                    pathPoints.add(new GestureEngine.Sample(0, normalizedX(event.getX(index)),
                            normalizedY(event.getY(index)), pathZ / 100f, 0, 0));
                    refreshPathBuilder();
                    invalidate();
                }
                return true;
            }
            boolean keyboard = engine.synthMode() && engine.synth.keyboard;
            if (action == MotionEvent.ACTION_DOWN) {
                transformingGroup = grouping;
                transforming = transformingGroup || editingSelectedPath();
                if (transforming || !keyboard && capture && !captureControls
                        && engine.freeLane() != null && takeoverLane < 0) {
                    rememberUndo();
                }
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
                    if (internalSound(engine)) percussionAudio.open(getSystemService(AudioManager.class));
                    if (engine.percussionMode()) {
                        RoutPercussion.Contact strike = new RoutPercussion.Contact();
                        drumTouches.put(pointer, strike);
                        strike.follow(engine.percussion, event.getEventTime(), x, y, contact,
                                -1, null, 0, true, strikeSinks[activeBank]);
                    }
                    GestureEngine.Lane added;
                    if (keyboard) {
                        takeoverLane = -1;
                        if (engine.synth.noteAt(x, y) == RoutSynth.REST) break;
                        boolean recording = capture && !captureControls;
                        if (recording && engine.freeLane() != null && !engine.capturingSynthKeys()) rememberUndo();
                        added = engine.beginSynthKey(selection, pointer, recording, event.getEventTime(), x, y, contact);
                        if (added == null && showHelpers) touchReadout.setText(recording
                                ? "Free a path to record notes" : "No key voice available");
                        else if (recording && added != null) {
                            selection = added.index;
                            if (thorBuild()) refreshSynthPage();
                        }
                    } else if (takeoverLane >= 0) {
                        int armed = takeoverLane;
                        takeoverLane = -1;
                        added = engine.beginTakeover(engine.lanes[armed], pointer,
                                event.getEventTime(), x, y, contact);
                    } else {
                        boolean recordingPath = capture && !captureControls;
                        GestureEngine.Lane target = (recordingPath || engine.synthMode()) && selection >= 0
                                && engine.lanes[selection].duration == 0
                                && engine.lanes[selection].pointer < 0
                                ? engine.lanes[selection] : null;
                        added = target == null
                                ? engine.begin(pointer, recordingPath,
                                    event.getEventTime(), x, y, contact)
                                : engine.begin(target, pointer, recordingPath,
                                    event.getEventTime(), x, y, contact);
                        if (added != null && recordingPath) {
                            for (int laneIndex = 0; laneIndex < engine.lanes.length; laneIndex++) {
                                if (engine.lanes[laneIndex] == added) {
                                    selection = laneIndex;
                                    if (engine.synthMode() && thorBuild()) refreshSynthPage();
                                    break;
                                }
                            }
                        }
                    }
                    if (added != null) readTouch(event, index, major, minor, true);
                    else if (!keyboard && (!engine.percussionMode() || capture)) {
                        touchReadout.setText("All six lanes in use  ·  hold a loop to clear");
                    }
                    refreshLanes();
                    refreshEditor();
                    flushMidi(now);
                    break;
                case MotionEvent.ACTION_MOVE:
                    for (int history = 0; history < event.getHistorySize(); history++) {
                        updateTouches(event, history);
                    }
                    updateTouches(event, -1);
                    if (engine.synthMode()) updateSynthOutput(activeBank);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_POINTER_UP:
                    int liftedPointer = event.getPointerId(index);
                    RoutPercussion.Contact lifted = drumTouches.get(liftedPointer);
                    if (lifted != null) {
                        lifted.follow(engine.percussion, event.getEventTime(), normalizedX(event.getX(index)),
                                normalizedY(event.getY(index)), z(event.getTouchMajor(index), event.getTouchMinor(index)),
                                -1, null, 0, true, strikeSinks[activeBank]);
                        drumTouches.remove(liftedPointer);
                    }
                    GestureEngine.Lane lane = engine.laneForPointer(liftedPointer);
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
                    drumTouches.clear();
                    for (GestureEngine.Lane active : engine.lanes) {
                        if (active.pointer >= 0) engine.end(active, now, active.keyNote != RoutSynth.REST);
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

        private boolean moveSynthCell(MotionEvent event) {
            RoutSynth synth = engine.synth;
            RoutSynthGeometry geometry = synth.geometry;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                geometry.update(synth);
                float x = normalizedX(event.getX()), y = normalizedY(event.getY());
                int selected = geometry.cellAt(x, y);
                if (selected == RoutSynth.REST) return true;
                selectedSynthCell = selected;
                cellPointer = event.getPointerId(0);
                padOffsetX = geometry.siteX[selected] - x;
                padOffsetY = geometry.siteY[selected] - y;
                rememberUndo();
                refreshSynthCellControls();
                invalidate();
            } else if (action == MotionEvent.ACTION_MOVE && cellPointer >= 0) {
                int index = event.findPointerIndex(cellPointer);
                if (index < 0) return true;
                float x = normalizedX(event.getX(index)) + padOffsetX;
                float y = normalizedY(event.getY(index)) + padOffsetY;
                geometry.move(synth, selectedSynthCell, x, y);
                invalidate();
                nextFrame();
            } else if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_POINTER_UP && event.getPointerId(event.getActionIndex()) == cellPointer) {
                cellPointer = -1;
            }
            return true;
        }

        private boolean movePercussionPad(MotionEvent event) {
            int action = event.getActionMasked();
            RoutPercussion kit = engine.percussion;
            if (action == MotionEvent.ACTION_DOWN) {
                float x = normalizedX(event.getX()), y = normalizedY(event.getY());
                selectedPad = kit.nearest(x, y);
                rememberUndo();
                padPointer = event.getPointerId(0);
                padOffsetX = kit.x[selectedPad] - x;
                padOffsetY = kit.y[selectedPad] - y;
                refreshPercussionPanel();
                invalidate();
                nextFrame();
            } else if (action == MotionEvent.ACTION_MOVE && padPointer >= 0) {
                int index = event.findPointerIndex(padPointer);
                if (index < 0) return true;
                float x = GestureEngine.bounded(normalizedX(event.getX(index)) + padOffsetX, .05f, .95f);
                float y = GestureEngine.bounded(normalizedY(event.getY(index)) + padOffsetY, .07f, .93f);
                for (int pad = 0; pad < RoutPercussion.PADS; pad++) {
                    if (pad != selectedPad && kit.distanceSquared(pad, x, y) < .0016f) return true;
                }
                kit.x[selectedPad] = x;
                kit.y[selectedPad] = y;
                invalidate();
                nextFrame();
            } else if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_POINTER_UP && event.getPointerId(event.getActionIndex()) == padPointer) {
                padPointer = -1;
                refreshPercussionPanel();
                nextFrame();
            }
            return true;
        }

        private void updateTouches(MotionEvent event, int history) {
            boolean live = history < 0;
            long time = live ? event.getEventTime() : event.getHistoricalEventTime(history);
            for (int index = 0; index < event.getPointerCount(); index++) {
                int pointer = event.getPointerId(index);
                GestureEngine.Lane lane = engine.laneForPointer(pointer);
                RoutPercussion.Contact strike = drumTouches.get(pointer);
                if (lane == null && strike == null) continue;
                float x = live ? event.getX(index) : event.getHistoricalX(index, history);
                float y = live ? event.getY(index) : event.getHistoricalY(index, history);
                float major = live ? event.getTouchMajor(index)
                        : event.getHistoricalTouchMajor(index, history);
                float minor = live ? event.getTouchMinor(index)
                        : event.getHistoricalTouchMinor(index, history);
                float px = normalizedX(x), py = normalizedY(y), size = z(major, minor);
                if (strike != null) strike.follow(engine.percussion, time, px, py, size,
                        -1, null, 0, true, strikeSinks[activeBank]);
                if (lane != null) {
                    engine.move(lane, time, px, py, size);
                    if (live) readTouch(event, index, major, minor, false);
                }
            }
        }
    }
}
