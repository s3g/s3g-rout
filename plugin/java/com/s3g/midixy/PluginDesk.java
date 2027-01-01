package com.s3g.midixy;

import com.s3g.midixy.ThorCanvas.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import org.graalvm.nativeimage.c.type.CFloatPointer;

/**
 * Editor state is instance local. The banks, scenes and edit operations are
 * Thor's.
 */
final class PluginDesk {
  final PluginSession s;
  boolean capture, controls, grouping, moveCells, help = true;
  int surface, node, editTab, tonePage, engine, category, preset, scenePage, fx;
  int moveNode = -1, previewPress, detailPage;
  final PluginSample samplePanel = new PluginSample(this);
  boolean isSample() {
    return b().sampleMode() ||
        b().synthMode() && b().synth.sampleVoice(strip());
  }
  PluginSlice slice;
  int highPassHz;
  final RoutHighPassPlot highPassPlot = new RoutHighPassPlot(new Context());
  void highPass(int hz) {
    highPassHz = RoutHighPass.clamp(hz);
    s.audio.setHighPass(highPassHz);
  }
  GestureEngine captureBank;
  GestureEngine.Lane captureLane;
  GestureAutomation captureTrack;
  void endControl(boolean keep) {
    if (captureTrack != null) {
      long now = s.now(), end = s.touch.control.at(now, s.touch.stamp);
      captureTrack.finish(end, keep);
      if (end > now) captureTrack.setSpeed(captureTrack.speed, now);
      captureBank.updateLaneTransform(captureLane, s.now());
      captureTrack = null;
    }
  }
  int pathShape;
  float pathDepth;
  final ArrayList<GestureEngine.Sample> anchors = new ArrayList<>();
  final ArrayList<RoutDrumPresets.Preset> savedDrums = new ArrayList<>(),
                                          savedSynths = new ArrayList<>();
  RoutClipboard clipboard;
  RoutClipboard.Sound copy;
  String notice = "";
  List<RoutSceneLibrary.Entry> samplePresets = Collections.emptyList();
  int samplePresetPage, choiceField = -1;
  void refreshSamples() {
    try {
      samplePresets = s.library.listSamplePresets();
      samplePresetPage = 0;
    } catch (IOException e) {
      samplePresets = Collections.emptyList();
      notice = e.getMessage();
    }
  }
  final PluginChains chains = new PluginChains(this);
  boolean renderingClip;
  final Random random = new Random();
  final int[] percussionColors = {0xffff866f, 0xffc896ff, 0xffffd55e,
                                  0xff75efd9, 0xff8ea8ff, 0xffffa65d};
  final int[] pathColors = {0xff8ee6ce, 0xffffa89b, 0xffbec5ff,
                            0xffeac582, 0xffb9dc8a, 0xff9ad6ff};
  final PluginField field = new PluginField();
  GestureRingsView rings;
  GestureSpaceView space;
  GestureEngine drawnBank;
  final GestureEngine.GroupLoop[] loops;
  final PluginGroups groups = new PluginGroups(this);
  // A group gesture can edit placement, motion and blend in the same bank.
  record Edits(GestureEngine.Take[] lanes, GestureGroupMotion.State[] motions,
               GestureEngine.GroupBlend[] blends) {
    Edits(GestureEngine b) {
      this(b.snapshot(), b.snapshotGroupMotions(), b.snapshotGroupBlends());
    }
    void apply(GestureEngine b, long now) {
      b.applyEdits(lanes, motions, blends, now);
    }
  }
  final ArrayDeque<Edits> undo = new ArrayDeque<>(),
                          redo = new ArrayDeque<>();
  final TonePages.Selection tone = new TonePages.Selection();
  final int[] fields = new int[64];
  int count;
  PluginDesk(PluginSession s) {
    this.s = s;
    loops = new GestureEngine.GroupLoop[] {
      new GestureEngine.GroupLoop(s.banks, 1), new GestureEngine.GroupLoop(s.banks, 2)};
  }
  GestureEngine b() { return s.banks[s.bank]; }
  int strip() { return b().synthMode() ? s.lane : node; }
  int[] colors() {
    return b().percussionMode() ? percussionColors : pathColors;
  }
  void reset() {
    groups.finish(false);
    endControl(false);
    if (slice != null) {
      slice.editor.stopPreview();
      slice = null;
    }
    drawnBank = null;
    s.dj.resetScene();
    for (var loop : loops) loop.clear(s.now());
    moveCells = false;
    moveNode = -1;
    capture = false;
    undo.clear();
    redo.clear();
  }
  void remember() { remember(new Edits(b())); }
  void remember(Edits state) {
    if (undo.size() == 12)
      undo.removeLast();
    undo.push(state);
    redo.clear();
  }
  void history(boolean forward) {
    ArrayDeque<Edits> source = forward ? redo : undo,
                                     target = forward ? undo : redo;
    if (source.isEmpty())
      return;
    target.push(new Edits(b()));
    source.pop().apply(b(), s.now());
  }
  void updateLoopMembers(long now) {
    if (loops != null)
      for (GestureEngine.GroupLoop loop : loops)
        loop.releaseUnassigned(s.audio.bankGroups, now);
  }
  void bind() {
    if (drawnBank == b() && rings != null && lastPerc == b().percussionMode())
      return;
    drawnBank = b();
    lastPerc = b().percussionMode();
    rings = new GestureRingsView(new Context(), b(), colors(),
                                 (lane, time) -> { if (lane >= 0) s.lane = lane; });
    space = new GestureSpaceView(new Context(), b(), colors());
    field.size(784, 434);
    rings.size(784, 434);
    space.size(784, 434);
    if (b().percussion != null)
      b().percussion.aspect = 784f / 434;
    if (b().synth != null)
      b().synth.aspect = 784f / 434;
  }
  boolean lastPerc;
  RoutDrumPatch patch() {
    return b().synthMode() ? b().synth.editPatch(strip())
                           : b().percussion.patches[node];
  }
  RoutDrumPatch.Engine[] engines() {
    return b().synthMode() ? RoutSynthPresets.ENGINES : RoutDrumPatch.ENGINES;
  }
  List<RoutDrumPresets.Preset> presets() {
    return b().synthMode() ? RoutSynthPresets.FACTORY : RoutDrumPresets.FACTORY;
  }
  List<RoutDrumPresets.Preset> matches() {
    ArrayList<RoutDrumPresets.Preset> list = new ArrayList<>();
    if (engine >= engines().length)
      return list;
    ArrayList<RoutDrumPresets.Preset> all = new ArrayList<>(presets());
    all.addAll(b().synthMode() ? savedSynths : savedDrums);
    for (RoutDrumPresets.Preset p : all)
      if (p.patch.engine == engines()[engine] && p.patch.sound == category)
        list.add(p);
    return list;
  }
  private final int[] browserCategories = new int[Math.max(
      RoutDrumPatch.ENGINES.length, RoutSynthPresets.ENGINES.length)];
  boolean canKeep() {
    return engine < engines().length && !isSample() &&
        patch().engine == engines()[engine] && patch().sound == category;
  }
  void browser() {
    if (!b().noteMode() || b().sampleMode())
      return;
    try {
      readPresets(b().synthMode());
    } catch (IOException e) {
      notice = e.getMessage();
    }
    RoutDrumPatch p = patch();
    engine = Math.max(0, Arrays.asList(engines()).indexOf(p.engine));
    if (b().synthMode() && b().synth.sampleVoice(strip()))
      engine = engines().length + (b().synth.sampleKit.sampler.engine(
                                       strip()) == RoutSampler.Engine.WAVESETS
                                       ? 1
                                       : 0);
    for (int i = 0; i < engines().length; i++) {
      var type = engines()[i];
      browserCategories[i] = type == RoutDrumPatch.Engine.MEMBRANE_KICK
                                 ? RoutPercussion.Sound.KICK.ordinal()
                                 : type == RoutDrumPatch.Engine.MEDIUM
                                       ? RoutPercussion.Sound.TOM.ordinal()
                                       : p.sound;
    }
    category = engine < engines().length ? browserCategories[engine] : 0;
    preset = canKeep() ? -1 : 0;
    tonePage = 0;
  }
  void loadSound() {
    if (b().synthMode() && engine >= engines().length) {
      b().synth.assignSample(strip(), engine == engines().length
                                          ? RoutSampler.Engine.FORMANT
                                          : RoutSampler.Engine.WAVESETS);
      editTab = 0;
      s.configure();
      return;
    }
    List<RoutDrumPresets.Preset> list = matches();
    if (preset < 0 || preset >= list.size())
      return;
    RoutDrumPresets.Preset p = list.get(preset);
    if (b().synthMode()) {
      b().synth.clearSample(strip());
      b().synth.patches[strip()] = p.patch;
      b().synth.soundNames[strip()] = p.name;
    } else {
      b().percussion.patches[node] = p.patch;
      s.presetIndex[s.bank][node] = presets().indexOf(p);
    }
    tonePage = 0;
  }
  void editPatch(RoutDrumPatch next, int id) {
    if (b().synthMode()) {
      patch().recordChanges(b().clips, true, strip(), next, s.now(), id);
      b().synth.patches[strip()] = next;
    } else
      b().percussion.editNodeSound(node, next, b().clips, s.now(), id);
  }
  static final int[][] SHAPE = {
      {}, {0, 14, 1, 2, 3, 4, 5}, {6, 15, 7, 8, 9, 10, 11, 12, 13}};
  static final int[][] SAMPLE = {{1, 2, 9, 10, 11, 0, 4, 5},
                                 {12, 13, 14, 15, 16, 17},
                                 {18, 19, 20, 21, 22, 23, 24, 25, 26}};
  void fillFields() {
    count = 0;
    if (!b().noteMode())
      return;
    if (isSample()) {
      samplePanel.select(editTab);
      samplePanel.fields();
      editTab = samplePanel.code(samplePanel.page);
      return;
    }
    if (editTab > 2 || patch().engine == RoutDrumPatch.Engine.MEDIUM)
      editTab = 0;
    if (editTab != 0) {
      int[] src = SHAPE[editTab];
      for (int i : src)
        if (!(b().synthMode() && editTab == 1 && i == 4))
          fields[count++] = i;
      return;
    }
    RoutDrumPatch p = patch();
    TonePages pages = p.engine.pages;
    if (pages == null) {
      for (int i = 0; i < p.engine.parameters.length; i++)
        fields[count++] = i;
      return;
    }
    tone.update(pages, i -> p.tone(i - pages.first));
    tonePage = tone.page(tonePage);
    for (int i : tone.fields(tonePage))
      fields[count++] = i - pages.first;
  }
  void edit(int index, float x) {
    fillFields();
    if (index < 0 || index >= count)
      return;
    int i = fields[index], strip = strip();
    long t = s.now();
    if (isSample()) {
      RoutSampler k = samplePanel.sampler();
      RoutSampler.Control p = RoutSampler.CONTROLS[i];
      int max = p == RoutSampler.Control.SLICE
                    ? (k.source(strip) == null ? 1 : k.source(strip).count())
                    : p.max;
      int value =
          Math.round(p.min + (p.curvedSlider() ? x * x : x) * (max - p.min));
      var trim = p == RoutSampler.Control.START
                     ? RoutSampler.Control.TRIM_START
                     : p == RoutSampler.Control.LENGTH
                           ? RoutSampler.Control.TRIM_END
                           : p == RoutSampler.Control.LOOP_FROM
                                 ? RoutSampler.Control.TRIM_LOOP
                                 : null;
      if (trim != null && k.value(strip, trim, b().clips, t) >= 0)
        samplePanel.setTrim(trim, -1);
      b().clips.record(k.parameter(strip, p), t, k.get(strip, p), value);
      k.set(strip, p, value);
    } else {
      RoutDrumPatch p = patch();
      boolean isTone = editTab == 0;
      RoutDrumPatch.Parameter param =
          isTone ? p.engine.parameters[i] : RoutDrumPatch.SHAPE[i];
      int v = param.sliderValue(x);
      if (!isTone && i == RoutDrumPatch.PEAK && v < 40)
        v = 0;
      editPatch(isTone ? p.editTone(i, v) : p.editShape(i, v),
                RoutParameterClips.sound(b().synthMode(), strip, p.engine,
                                         isTone, i));
    }
  }
  int mix(int n, int k) {
    if (b().synthMode()) {
      RoutSynth a = b().synth;
      if (k < 4)
        return a.mix[n][k];
      return k == 4 ? a.ensembleSends[n] : a.duckKeys[n];
    }
    RoutPercussion a = b().percussion;
    return k == 0 ? a.levels[n]
                  : k == 1 ? a.pans[n] : a.sends[n][k < 4 ? k : k - 4];
  }
  void setMix(int n, int k, int val) {
    if (k < 4)
      b().clips.record(RoutParameterClips.mix(b().synthMode(), n, k), s.now(),
                       mix(n, k), val);
    if (b().synthMode()) {
      RoutSynth a = b().synth;
      if (k < 4)
        a.setMix(n, RoutSynth.MIX[k], val);
      else if (k == 4)
        a.setEnsembleSend(n, val);
      else
        a.setDuckKey(n, val);
    } else {
      RoutPercussion a = b().percussion;
      if (k == 0)
        a.levels[n] = val;
      else if (k == 1)
        a.pans[n] = val;
      else
        a.sends[n][k < 4 ? k : k - 4] = val;
      a.updateMix(n);
    }
  }
  void command(int op, int value, float x, float y) {
    GestureEngine b = b();
    long t = s.now();
    GestureEngine.Lane l = b.lanes[s.lane];
    int n = strip();
    if (op >= 170 && op <= 175) {
      groups.command(op, value, x, y, t);
      return;
    }
    if (op == 127) {
      samplePanel.event(value, x, y);
      return;
    }
    if (op == 123 && b.synthMode()) {
      RoutPercLink old = b.synth.links[s.lane];
      int k = Math.round(x);
      if (value == 0) {
        if (k < -1 || k >= 48)
          return;
        if (k >= 0) {
          GestureEngine ref = s.banks[k / 6];
          if (!ref.percussionMode() || ref.sampleMode() ||
              ref.lanes[k % 6].duration <= 0)
            return;
        }
        b.synth.links[s.lane] =
            k < 0 ? RoutPercLink.OFF
                  : new RoutPercLink(k, old.cycles, old.node, old.pull);
      } else if (value == 1)
        b.synth.links[s.lane] = new RoutPercLink(
            old.source, Math.max(1, Math.min(32, k)), old.node, old.pull);
      else if (value == 2)
        b.synth.links[s.lane] = new RoutPercLink(
            old.source, old.cycles, Math.max(-1, Math.min(5, k)), old.pull);
      else if (value == 3)
        b.synth.links[s.lane] = new RoutPercLink(
            old.source, old.cycles, old.node, Math.max(0, Math.min(100, k)));
      b.updatePlayback(l, t);
      return;
    }
    if (op == 124) {
      endControl(true);
      if (l.duration > 0) {
        GestureAutomation a = value == 0 ? l.controls : l.translation;
        if (capture && controls) {
          captureLane = l;
          captureBank = b;
          captureTrack = a;
          s.touch.control.begin(t, s.touch.stamp);
          a.begin(t, a.first, a.second);
        } else if (a.playing) {
          a.toggle(t);
          b.updateLaneTransform(l, t);
        }
      }
      return;
    }
    if (op == 125) {
      endControl(value == 0);
      return;
    }
    if (op == 121) {
      if (slice != null)
        slice.editor.stopPreview();
      slice = null;
      if (b.sampleMode() && b.percussion.sampler.source(n) != null &&
          b.percussion.sampler.engine(n) == RoutSampler.Engine.SLICER)
        slice = new PluginSlice(this);
      return;
    }
    if (op == 122) {
      if (slice != null)
        slice.command(value, x, y);
      return;
    }
    if ((op >= 110 && op < 120) || (op >= 140 && op <= 146)) {
      chains.command(op, value, x);
      return;
    }
    x = Math.max(0, Math.min(1, x));
    switch (op) {
    case 40:
      s.lift();
      if (s.touch.finishTake(true)) break;
      capture = !capture;
      if (capture && !controls) s.touch.arm(t);
      break;
    case 41:
      node = Math.max(0, Math.min(5, value));
      if (b.synthMode())
        s.lane = node;
      tonePage = 0;
      break;
    case 42:
      if (surface == 1 && value != 1 && rings != null) rings.releaseAll(t);
      surface = value;
      break;
    case 43:
      s.lift();
      s.touch.finishTake(false);
      controls = !controls;
      if (capture && !controls) s.touch.arm(t);
      break;
    case 44:
      bind();
      if (surface == 1 && (value & 255) == MotionEvent.ACTION_CANCEL) {
        for (GestureEngine.Lane ring : b.lanes)
          if (ring.scrubPointer == value >>> 8) b.endScrub(ring, t);
        break;
      }
      (surface == 1 ? (View)rings : space)
          .onTouchEvent(new MotionEvent(value, x * 784, (1 - y) * 434, t));
      break;
    case 45:
      bind();
      {
        GestureEngine.GroupLoop loop = loops[value / 6];
        switch (value % 6) {
        case 0:
          if (loop.markIn(s.audio.bankGroups, t)) s.dj.deck.touchMarked(value / 6);
          break;
        case 1:
          loop.markOut(t);
          break;
        case 2:
          loop.resize(-1, t);
          break;
        case 3:
          loop.resize(1, t);
          break;
        case 4:
          loop.restart(t);
          break;
        case 5:
          loop.rewindGroup(s.audio.bankGroups, t);
          break;
        }
      }
      break;
    case 46:
      groups.finish(true);
      grouping = value != 0;
      break;
    case 47:
      if (value < 0 || value >= b.lanes.length || b.lanes[value].duration == 0)
        break;
      groups.finish(true);
      remember();
      b.assignGroup(b.lanes[value],
                    b.lanes[value].group == b.activeGroup
                        ? GestureEngine.NO_GROUP
                        : b.activeGroup,
                    t);
      break;
    case 48:
      groups.finish(true);
      b.activeGroup = Math.floorMod(value, GestureEngine.GROUPS);
      break;
    case 49:
      browser();
      break;
    case 50:
      engine = Math.floorMod(value, engines().length + (b.synthMode() ? 2 : 0));
      category = engine < engines().length ? browserCategories[engine] : 0;
      preset = canKeep() ? -1 : 0;
      break;
    case 51:
      if (engine >= engines().length ||
          engines()[engine] == RoutDrumPatch.Engine.MEMBRANE_KICK ||
          engines()[engine] == RoutDrumPatch.Engine.MEDIUM || category == value)
        break;
      browserCategories[engine] = category = value;
      preset = canKeep() ? -1 : 0;
      break;
    case 52:
      preset = value;
      break;
    case 53:
      loadSound();
      break;
    case 54:
      editTab = value;
      tonePage = 0;
      break;
    case 55:
      fillFields();
      if (!b.sampleMode() && patch().engine.pages != null)
        tonePage = tone.advance(tonePage, value);
      break;
    case 56:
      edit(value, x);
      break;
    case 57:
      fillFields();
      if (!isSample())
        editPatch(patch().randomizePage(
                      editTab == 0, Arrays.copyOf(fields, count),
                      java.util.concurrent.ThreadLocalRandom.current()),
                  -1);
      else
        for (int k = 0; k < count; k++)
          edit(k, random.nextFloat());
      break;
    case 58:
      setMix(value / 6, value % 6,
             Math.round(value % 6 == 1 ? 200 * x - 100 : 100 * x));
      break;
    case 59: {
      int mask = 1 << (value % 6);
      boolean solo = value >= 6;
      if (b.synthMode()) {
        if (solo)
          b.synth.soloMask ^= mask;
        else
          b.synth.muteMask ^= mask;
        b.synth.updateMix();
      } else {
        if (solo)
          b.percussion.soloMask ^= mask;
        else
          b.percussion.muteMask ^= mask;
        b.percussion.updateMix();
      }
      break;
    }
    case 60:
      if (b.synthMode())
        b.synth.setBankLevel(Math.round(100 * x));
      else {
        b.percussion.bankLevel = Math.round(100 * x);
        b.percussion.updateMix();
      }
      break;
    case 61:
      b.clips.select(value, t);
      break;
    case 62:
      if (b.clips.playing)
        b.clips.stop();
      else
        b.clips.play(t);
      break;
    case 63:
      if (b.clips.recording)
        b.clips.finishRecording(t);
      else
        b.clips.startRecording(t);
      break;
    case 64:
      b.clips.setLength(Math.max(250, Math.min(30000, value)), t);
      break;
    case 65:
      b.clips.clear();
      break;
    case 66:
      history(value != 0);
      break;
    case 67:
      remember();
      if (value == 0)
        b.clear(l, t);
      else
        for (GestureEngine.Lane p : b.lanes)
          b.clear(p, t);
      break;
    case 68:
      remember();
      b.fillRandomPaths(random.nextInt(), x, t);
      break;
    case 69:
      b.setTransport(l, (float)Math.pow(2, x * 4 - 2), l.direction, l.retrigger,
                     t);
      break;
    case 70:
      b.setTransport(
          l, l.speed,
          GestureEngine.Direction.values()[(l.direction.ordinal() + 1) % 3],
          l.retrigger, t);
      break;
    case 71:
      b.selectLaneGrid(l, value, t);
      break;
    case 72:
      b.normalizeZ(l, t);
      break;
    case 73:
      b.setPlacement(l, GestureEngine.Placement.IDENTITY, t);
      break;
    case 74:
      if (captureTrack != null) t = s.touch.control.at(t, s.touch.stamp);
      b.setControls(
          l,
          value == 0 ? (float)Math.pow(2, 5 * x - 3)
                     : (float)(l.placement.scale * Math.exp(l.controls.first)),
          value == 1 ? (x * 2 - 1) * (float)Math.PI
                     : l.placement.angle + l.controls.second,
          t, value == 0 ? GestureAutomation.FIRST : GestureAutomation.SECOND);
      break;
    case 75:
      if (captureTrack != null) t = s.touch.control.at(t, s.touch.stamp);
      b.setLaneOffset(
          l, 4 * x - 2,
          value == 0 ? GestureAutomation.FIRST : GestureAutomation.SECOND, t);
      break;
    case 76:
      if (b.synthMode()) {
        s.lift();
        s.touch.finishTake(true);
        b.synth.keyboard = !b.synth.keyboard;
      }
      break;
    case 77:
      moveCells = !moveCells;
      moveNode = -1;
      break;
    case 78:
      if (b.synthMode()) {
        if (value == 0) {
          b.synth.geometry.update(b.synth);
          moveNode = b.synth.geometry.cellAt(x, y);
        }
        if (moveNode >= 0) {
          b.synth.cellX[moveNode] = x;
          b.synth.cellY[moveNode] = y;
          b.synth.geometryRevision++;
        }
        if (value == 1)
          moveNode = -1;
        break;
      }
      if (b.percussionMode()) {
        if (value == 0)
          moveNode = node = b.percussion.nearest(x, y);
        if (moveNode >= 0) {
          b.percussion.x[moveNode] = x;
          b.percussion.y[moveNode] = y;
        }
        if (value == 1)
          moveNode = -1;
      }
      break;
    case 79:
      help = !help;
      break;
    case 80:
      if (b.sampleMode())
        b.percussion.sampler.setEngine(n, RoutSampler.Engine.values()[value]);
      break;
    case 81:
      scenePage = Math.max(0, value);
      break;
    case 82:
      if (value >= 0 && value < s.scenes.size())
        s.command(19, value - s.sceneIndex, 0, 0);
      break;
    case 83: {
      int strip = value / 4, k = value % 4;
      RoutMixerEq.Settings eq = b.synthMode() ? b.synth.equalizers[strip]
                                              : b.percussion.equalizers[strip];
      eq = k == 2 ? eq.withMidStep(Math.round(-32 + x * 68))
                  : eq.edit(RoutMixerEq.PANEL_ORDER[k == 3 ? 2 : k],
                            Math.round(x * 24) - 12);
      if (b.synthMode())
        b.synth.setEq(strip, eq);
      else
        b.percussion.setEq(strip, eq);
      break;
    }
    case 165:
      if (!b.synthMode() && b.noteMode() && !isSample() &&
          patch().engine == RoutDrumPatch.Engine.MEDIUM)
        b.percussion.mediumLinked = !b.percussion.mediumLinked;
      break;
    case 166:
      if (!b.synthMode() && b.noteMode() && !isSample() &&
          engine < engines().length &&
          engines()[engine] == RoutDrumPatch.Engine.MEDIUM) {
        remember();
        loadSound();
        if (patch().engine == RoutDrumPatch.Engine.MEDIUM) {
          Arrays.fill(b.percussion.patches, patch());
          Arrays.fill(s.presetIndex[s.bank], s.presetIndex[s.bank][node]);
          b.percussion.mediumLinked = true;
          s.configure();
        }
      }
      break;
    case 164:
      highPass(RoutHighPass.cutoffHz(RoutHighPass.sliderValue(x)));
      break;
    case 163:
      choiceField = value;
      break;
    case 157:
      if (isSample())
        samplePanel.sampler().setSource(n, null);
      break;
    case 158:
      if (b.noteMode()) {
        var slots = b.synthMode() ? b.synth.inserts : b.percussion.inserts;
        if (slots[n].type != RoutInsert.Type.OFF)
          slots[n] = slots[n].bypassed(!slots[n].bypass);
        s.configure();
      }
      break;
    case 159:
      refreshSamples();
      break;
    case 160:
      samplePresetPage = Math.min(Math.max(0, value),
                                  Math.max(0, (samplePresets.size() - 1) / 6));
      break;
    case 161:
      if (isSample() && value >= 0 && value < samplePresets.size()) {
        try {
          var p = s.library.readSamplePreset(samplePresets.get(value));
          if (p.engine.strikeEngine() == b.synthMode()) {
            samplePanel.sampler().loadPreset(n, p);
            notice = "Loaded " + samplePresets.get(value).name;
          } else
            notice = "Choose a preset for this bank mode";
        } catch (IOException e) {
          notice = e.getMessage();
        }
      }
      break;
    case 162:
      if (b.synthMode() && value >= 0 && value < 2) {
        var sampler = b.synth.sampleKit.sampler;
        var starts = RoutSampleStarts.forEngine(sampler.engine(n));
        int index = Math.round(x * 100);
        if (starts != null && index >= 0 && index < starts.length)
          starts[index].apply(sampler, n, b.clips, t);
      }
      break;
    case 84:
      if (value < 0 || value > 5 || (value >= 4 && !b.synthMode()))
        break;
      fx = value;
      break;
    case 85: {
      if (fx >= 4) {
        if (!b.synthMode() || value < 0 || value >= 4)
          break;
        var p = RoutSynthBankFx.Control.values()[(fx - 4) * 4 + value];
        int amount = Math.round(p.min + x * (p.max - p.min));
        b.synth.effects = b.synth.effects.edit(p, amount);
        s.synthFx.set(s.bank, b.synth.effects);
        break;
      }
      RoutPercussionMix.Bus bus = RoutPercussionMix.BUSES[fx];
      if (value < 0 || value >= bus.parameters.length)
        break;
      RoutPercussionMix.Parameter p = bus.parameters[value];
      s.effects =
          s.effects.edit(bus, value, Math.round(p.min + x * (p.max - p.min)));
      s.configure();
      break;
    }
    case 86: {
      RoutInsert[] slots =
          b.synthMode() ? b.synth.inserts : b.percussion.inserts;
      if (value < 0 || value >= RoutInsert.TYPES.length ||
          slots[n].type == RoutInsert.TYPES[value])
        break;
      slots[n] = RoutInsert.select(RoutInsert.TYPES[value]);
      s.configure();
      break;
    }
    case 87: {
      RoutInsert[] slots =
          b.synthMode() ? b.synth.inserts : b.percussion.inserts;
      RoutInsert a = slots[n];
      if (value < 0 || value >= a.type.fields.length)
        break;
      var p = a.type.fields[value];
      int v = Math.round(p.min + x * (p.max - p.min));
      if (value < 2)
        b.clips.record(
            RoutParameterClips.insert(b.synthMode(), n, a.type, value), t,
            a.value(value), v);
      slots[n] = a.edit(value, v);
      s.configure();
      break;
    }
    case 88:
      audition(null);
      break;
    case 90:
      fillFields();
      if (value >= 0 && value < count) {
        int i = fields[value];
        if (isSample()) {
          RoutSampler.Control a = RoutSampler.CONTROLS[i];
          int max = a == RoutSampler.Control.SLICE
                        ? (samplePanel.sampler().source(n) == null
                               ? 1
                               : samplePanel.sampler().source(n).count())
                        : a.max;
          float fraction = (float)(RoutSampler.initial(n, a) - a.min) /
                           Math.max(1, max - a.min);
          edit(value, a.curvedSlider() ? (float)Math.sqrt(fraction) : fraction);
        } else {
          RoutDrumPatch p = patch(),
                        def = b.synthMode()
                                  ? RoutSynthPresets.defaults(p.engine, p.sound)
                                  : RoutDrumPatch.preset(p.sound, p.engine);
          RoutDrumPatch.Parameter a =
              editTab == 0 ? p.engine.parameters[i] : RoutDrumPatch.SHAPE[i];
          edit(value, (float)a.sliderPosition(editTab == 0 ? def.tone(i)
                                                           : def.shape(i)));
        }
      }
      break;
    case 91:
      if (b.clips.playing && !b.clips.recording)
        b.clips.restart(t);
      break;
    case 92:
      if (b.synthMode()) {
        int k = value / 16, v = value % 16;
        if (k == 0)
          b.synth.root = v;
        else if (k == 1)
          b.synth.octave = v;
        else if (k == 2) {
          b.synth.octaves = v + 2;
          b.synth.octave = Math.min(b.synth.maxOctave(), b.synth.octave);
        } else
          b.synth.scale = v;
        b.synth.geometryRevision++;
      }
      break;
    case 93:
      if (b.noteMode()) {
        copy = new RoutClipboard.Sound(
            (char)('A' + s.bank) + ":" + (b.synthMode() ? "P" : "N") + (n + 1),
            b, n);
        if (value == 1 && !b.sampleMode()) {
          List<RoutDrumPresets.Preset> m = matches();
          if (preset >= 0 && preset < m.size()) {
            RoutDrumPresets.Preset a = m.get(preset);
            copy =
                new RoutClipboard.Sound(a.name, b.synthMode(), a.patch, a.name);
          }
        }
        clipboard = copy;
        notice = copy.source;
      }
      break;
    case 94: {
      List<RoutDrumPresets.Preset> m = matches();
      audition(preset >= 0 && preset < m.size() ? m.get(preset).patch : null);
      break;
    }
    case 95:
      if (copy != null) {
        int bank = value / 6, slot = value % 6, parts = Math.round(7 * x);
        GestureEngine dest = s.banks[bank];
        RoutClipboard.Sound sound = y > 0 ? copy.varied(random, 20) : copy;
        if (!sound.hasStrip())
          parts &= 1;
        if (parts != 0 && sound.canPaste(dest, parts)) {
          sound.paste(dest, slot, parts);
          s.configure();
          notice = "Pasted to " + (char)('A' + bank) + ":" +
                   (dest.synthMode() ? "P" : "N") + (slot + 1);
        } else
          notice = "Choose a compatible bank";
      }
      break;
    case 128: {
      String bankName = String.valueOf((char)('A' + s.bank));
      if (value == 0 && l.duration > 0)
        clipboard =
            new RoutClipboard.Path(bankName + ":P" + (s.lane + 1), b, l);
      else if (value == 1 && clipboard instanceof RoutClipboard.Path path &&
               path.canPaste(b, l)) {
        remember();
        path.paste(b, l, t);
      } else if (value == 2)
        command(93, 0, 0, 0);
      else if (value == 3 && clipboard instanceof RoutClipboard.Sound sound &&
               sound.canPaste(b)) {
        sound.paste(b, n, RoutClipboard.SOUND);
        s.configure();
      } else if (value == 4)
        clipboard = new RoutClipboard.Bank(bankName, s.snapshotBank(s.bank));
      else if (value == 5 && clipboard instanceof RoutClipboard.Bank bankCopy)
        s.pasteBank(bankCopy.state);
      if (clipboard != null)
        notice = clipboard.source;
      break;
    }
    case 129:
      if (value >= 0 && value < s.scenes.size()) {
        var selected = s.scenes.get(value);
        var previous = s.sceneIndex < 0 ? null : s.scenes.get(s.sceneIndex);
        try {
          s.library.delete(selected);
          s.scenes = s.library.list();
          s.sceneIndex = -1;
          if (previous != null)
            for (int j = 0; j < s.scenes.size(); j++)
              if (s.scenes.get(j).file.equals(previous.file))
                s.sceneIndex = j;
          scenePage =
              Math.min(scenePage, Math.max(0, (s.scenes.size() - 1) / 6));
        } catch (IOException e) {
          throw new java.io.UncheckedIOException(e);
        }
      }
      break;
    case 126:
      if (value < 8) {
        GestureEngine other = s.banks[value];
        other.setBankMuted(!other.bankMuted);
      } else {
        int mix = value - 7;
        s.audio.bankGroups =
            s.audio.bankGroups.mute(mix, !s.audio.bankGroups.muted(mix));
      }
      break;
    case 97:
      for (int i = 0; i < 8; i++)
        s.audio.bankGroups = s.audio.bankGroups.assign(i, i < 4 ? 1 : 2);
      updateLoopMembers(t);
      break;
    case 98: {
      GestureEngine bank = s.banks[value];
      int level = Math.round(x * 100);
      if (bank.synthMode())
        bank.synth.setBankLevel(level);
      else if (bank.percussionMode()) {
        bank.percussion.bankLevel = level;
        bank.percussion.updateMix();
      }
      break;
    }
    case 101:
      pathShape = value;
      pathDepth = x;
      anchors.clear();
      break;
    case 102:
      if (anchors.size() < 32)
        anchors.add(new GestureEngine.Sample(0, x, y, pathDepth, 0, 0));
      break;
    case 103:
      if (anchors.size() >= (pathShape == 2 ? 3 : 2)) {
        remember();
        List<GestureEngine.Sample> points =
            pathShape == 0
                ? GestureGenerator.path(anchors, .45f, random.nextInt(), value)
                : GestureGenerator.polygon(anchors, value, 784f / 434);
        b.putGeneratedPath(l, points, value, t, true);
      }
      break;
    case 120:
      if (detailPage == 16 && value != 16 && slice != null) {
        slice.editor.stopPreview();
        slice = null;
      }
      detailPage = value;
      break;
    }
  }
  void audition(RoutDrumPatch candidate) {
    GestureEngine b = b();
    if (b.sampleMode()) {
      int n = strip();
      s.sinks[s.bank].accept(b.percussion.hit(n, s.now(), s.now(), .85f, .65f,
                                              b.percussion.kitGeneration));
      return;
    }
    if (!b.noteMode())
      return;
    if (candidate == null && b.synthMode() && b.synth.sampleVoice(strip())) {
      b.synth.sampleKit.sampler.auditionCell(b.synth.sampleKit, strip(),
                                             s.now(), b.clips, s.queue);
      return;
    }
    RoutDrumPatch p = candidate != null ? candidate : patch();
    if (!b.synthMode()) {
      s.audio.preview(p);
      return;
    }
    int slot = RoutSynthVoices.PREVIEW;
    s.patches.set(slot, p);
    s.routes.set(slot, null);
    s.targets.set(
        slot, RoutSynthVoices.target(s.targets.get(slot),
                                     (p.sound == 0 ? 36 : 60) + b.synth.root,
                                     104, .56f, ++previewPress));
    auditionEnd = s.now() + RoutSynthPresets.AUDITION_MS;
  }
  long auditionEnd;
  void tick(long t) {
    chains.advance(t);
    if (auditionEnd != 0 && t >= auditionEnd) {
      s.targets.set(RoutSynthVoices.PREVIEW, 0);
      auditionEnd = 0;
    }
  }
  void named(int action, String text) throws IOException {
    if (action == 6) {
      if (slice == null)
        throw new IOException("Open Slice Edit first");
      slice.save(java.nio.file.Path.of(text));
      return;
    }
    String name = RoutSceneLibrary.validateName(text);
    if (action == 7) {
      if (slice != null && slice.current())
        slice.editor.rename(name);
      return;
    }
    if (action == 5) {
      chains.save(name);
      return;
    }
    if (action == 4) {
      if (isSample()) {
        s.library.saveSamplePreset(name, samplePanel.sampler().preset(strip()));
        return;
      }
      boolean synth = b().synthMode();
      ArrayList<RoutDrumPresets.Preset> copy =
          new ArrayList<>(synth ? savedSynths : savedDrums);
      for (var p : copy)
        if (p.name.equalsIgnoreCase(name))
          throw new IOException("A preset already has that name");
      copy.add(new RoutDrumPresets.Preset(name, "User preset", patch()));
      writePresets(copy, synth);
      return;
    }
    RoutSceneLibrary.Entry entry;
    if (action == 3 && s.sceneIndex >= 0)
      entry = s.library.rename(s.scenes.get(s.sceneIndex), name);
    else
      entry =
          s.library.save(name, action == 2 && s.sceneIndex >= 0
                                   ? s.library.read(s.scenes.get(s.sceneIndex))
                                   : s.snapshot());
    s.scenes = s.library.list();
    for (int i = 0; i < s.scenes.size(); i++)
      if (s.scenes.get(i).file.equals(entry.file)) {
        s.sceneIndex = i;
        scenePage = i / 6;
        break;
      }
  }
  java.nio.file.Path presetPath(boolean synth) {
    return java.nio.file.Path.of(
        System.getProperty("user.home"), "s3g ROUT", "Presets",
        synth ? "synth-presets.bin" : "drum-presets.bin");
  }
  void readPresets(boolean synth) throws IOException {
    var list = synth ? savedSynths : savedDrums;
    var file = presetPath(synth);
    list.clear();
    if (Files.isRegularFile(file))
      try (var in = new DataInputStream(Files.newInputStream(file))) {
        list.addAll(RoutDrumPresets.read(in, synth));
      }
  }
  void writePresets(List<RoutDrumPresets.Preset> list, boolean synth)
      throws IOException {
    var file = presetPath(synth);
    Files.createDirectories(file.getParent());
    var temp = Files.createTempFile(file.getParent(), "preset-", ".tmp");
    try {
      try (var out = new DataOutputStream(Files.newOutputStream(temp))) {
        RoutDrumPresets.write(out, list, synth);
      }
      Files.move(temp, file, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                 java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(temp);
    }
    readPresets(synth);
  }
  void fxOptions(CFloatPointer o, int i, String[] options) {
    o.write(44040 + i, options.length);
    if (choiceField == 100 + i) {
      o.write(47100, choiceField);
      for (int k = 0; k < options.length; k++)
        PluginBridge.writeLabel(o, 47101 + 74 * k, options[k]);
    }
  }
  void describe(CFloatPointer o) {
    o.write(44029, s.rate);
    o.write(44030, highPassHz);
    o.write(44031, (float)RoutHighPass.sliderPosition(
                       RoutHighPass.controlValue(highPassHz)));
    s.io.describe(o);
    s.mappings.describe(o);
    bind();
    GestureEngine b = b();
    int n = strip();
    boolean synth = b.synthMode();
    o.write(8192, capture ? 1 : 0);
    o.write(8193, controls ? 1 : 0);
    o.write(8194, n);
    o.write(8195, surface);
    o.write(8196, undo.size());
    o.write(8197, redo.size());
    o.write(8198, moveCells ? 1 : 0);
    o.write(8199, help ? 1 : 0);
    o.write(8200, b.clips.selected);
    o.write(8201, b.clips.recording ? 1 : 0);
    o.write(8202, b.clips.playing ? 1 : 0);
    o.write(8203, b.clips.length());
    for (int i = 0; i < 4; i++)
      o.write(8204 + i, b.clips.points(i));
    o.write(8208, synth && b.synth.keyboard ? 1 : 0);
    o.write(8209, b.activeGroup);
    o.write(8210, s.paused ? 1 : 0);
    for (int i = 0; i < 2; i++) {
      o.write(8211 + i, loops[i].active() ? 2 : loops[i].marked() ? 1 : 0);
      o.write(8213 + i, loops[i].availability(s.audio.bankGroups).ordinal());
      o.write(8218 + i, loops[i].size.length);
      o.write(8220 + i, loops[i].size.divisions);
    }
    o.write(8222, s.followHost ? 1 : 0);
    o.write(8223, s.hostBpm);
    groups.describe(o);
    o.write(8234, s.bankOutputs);
    s.touch.describe(o);
    for (int i = 0; i < s.banks.length; i++) {
      GestureEngine bank = s.banks[i];
      o.write(18100 + i,
              bank.synthMode()
                  ? 2
                  : bank.sampleMode() ? 1 : bank.percussionMode() ? 0 : 3);
    }
    for (int i = 0; i < 6; i++) {
      GestureEngine.Lane l = b.lanes[i];
      int at = 8256 + i * 160;
      String label = synth
                         ? b.synth.soundName(i)
                         : b.percussionMode() ? b.percussion.nodeSound(i) : "";
      PluginBridge.writeLabel(o, at, label);
      o.write(at + 74, l.duration);
      o.write(at + 75, l.speed);
      o.write(at + 76, l.direction.ordinal());
      o.write(at + 77, b.laneGrid(l));
      o.write(at + 78, l.group);
      o.write(at + 79, l.placement.dx + l.translation.first);
      o.write(at + 80, l.placement.dy + l.translation.second);
      o.write(at + 81, l.placement.angle + l.controls.second);
      o.write(at + 82, (float)(l.placement.scale * Math.exp(l.controls.first)));
      for (int j = 0; j <= 32; j++)
        o.write(at + 83 + j, l.duration > 0
                                 ? b.loopSample(l, j / 32f * l.duration, 1).z
                                 : 0);
      if (b.noteMode()) {
        for (int k = 0; k < 6; k++) {
          int base = mix(i, k);
          o.write(at + 116 + k,
                  k < 4 ? b.clips.value(RoutParameterClips.mix(synth, i, k),
                                        s.now(), base)
                        : base);
        }
        o.write(at + 122,
                ((synth ? b.synth.muteMask : b.percussion.muteMask) >> i) & 1);
        o.write(at + 123,
                ((synth ? b.synth.soloMask : b.percussion.soloMask) >> i) & 1);
        RoutMixerEq.Settings eq =
            synth ? b.synth.equalizers[i] : b.percussion.equalizers[i];
        o.write(at + 124, eq.gain(RoutMixerEq.Band.HIGH));
        o.write(at + 125, eq.gain(RoutMixerEq.Band.MID));
        o.write(at + 126, eq.midStep);
        o.write(at + 127, eq.gain(RoutMixerEq.Band.LOW));
      }
    }
    for (int i = 0; i < 48; i++) {
      GestureEngine other = s.banks[i / 6];
      o.write(40600 + i, other.percussionMode() && !other.sampleMode() &&
                                 other.lanes[i % 6].duration > 0
                             ? 1
                             : 0);
    }
    if (synth)
      for (int i = 0; i < 6; i++) {
        RoutPercLink link = b.synth.links[i];
        int a = 40700 + i * 4;
        o.write(a, link.source);
        o.write(a + 1, link.cycles);
        o.write(a + 2, link.node);
        o.write(a + 3, link.pull);
      }
    for (int i = 0; i < 8; i++)
      o.write(40800 + i, s.banks[i].bankMuted ? 1 : 0);
    o.write(40808, s.audio.bankGroups.muted(1) ? 1 : 0);
    o.write(40809, s.audio.bankGroups.muted(2) ? 1 : 0);
    o.write(8215, b.noteMode()
                      ? (synth ? b.synth.bankLevel : b.percussion.bankLevel)
                      : 0);
    int first = scenePage * 6;
    for (int i = 0; i < 6; i++)
      PluginBridge.writeLabel(
          o, 9300 + i * 74,
          first + i < s.scenes.size() ? s.scenes.get(first + i).name : "");
    chains.describe(o);
    o.write(40307,
            b.sampleMode() && b.percussion.sampler.source(n) != null &&
                    b.percussion.sampler.engine(n) == RoutSampler.Engine.SLICER
                ? 1
                : 0);
    o.write(40308, slice != null && slice.current() ? 1 : 0);
    if (slice != null && slice.current())
      slice.describe(o);
    PluginBridge.writeLabel(o, 18205, notice);
    o.write(40900, clipboard instanceof RoutClipboard.Path
                       ? 1
                       : clipboard instanceof RoutClipboard.Sound
                             ? 2
                             : clipboard instanceof RoutClipboard.Bank ? 3 : 0);
    o.write(40901, clipboard instanceof RoutClipboard.Path path &&
                           path.canPaste(b, b.lanes[s.lane])
                       ? 1
                       : 0);
    o.write(40902,
            clipboard instanceof RoutClipboard.Sound sound && sound.canPaste(b)
                ? 1
                : 0);
    PluginBridge.writeLabel(o, 40904,
                            clipboard == null ? "" : clipboard.source);
    for (int i = 0; i < 8; i++) {
      GestureEngine bank = s.banks[i];
      o.write(18140 + i,
              bank.synthMode()
                  ? bank.synth.bankLevel
                  : bank.percussionMode() ? bank.percussion.bankLevel : 0);
    }
    if (b.synthMode()) {
      o.write(18000, b.synth.root);
      o.write(18001, b.synth.octave);
      o.write(18002, b.synth.octaves);
      o.write(18003, b.synth.scale);
      for (int i = 0; i < RoutSynth.ROOTS.length; i++)
        PluginBridge.writeLabel(o, 14100 + i * 74, RoutSynth.ROOTS[i]);
      for (int i = 0; i < RoutSynth.SCALES.length; i++)
        PluginBridge.writeLabel(o, 15200 + i * 74, RoutSynth.SCALES[i]);
    }
    o.write(38100, 0);
    if (detailPage == 10) {
      var curves = b.clips.curveSnapshot();
      o.write(38100, curves.size());
      o.write(38101, (float)b.clips.phase(s.now()) / RoutParameterClips.TICKS);
      int row = 0;
      for (var curve : curves.entrySet()) {
        if (row == 4)
          break;
        int at = 38104 + 300 * row++, id = curve.getKey();
        PluginBridge.writeLabel(o, at, RoutParameterClips.targetLabel(id));
        int current = b.clips.value(
            id, s.now(), curve.getValue().get(curve.getValue().firstKey()));
        PluginBridge.writeLabel(o, at + 74,
                                RoutParameterClips.targetValue(id, current));
        o.write(at + 298, RoutParameterClips.targetChannel(id));
        var points = new TreeMap<>(curve.getValue());
        int lo = Collections.min(points.values()),
            hi = Collections.max(points.values());
        for (int j = 0; j <= 64; j++) {
          int tick = j * (RoutParameterClips.TICKS - 1) / 64;
          var left = points.floorEntry(tick);
          var right = points.ceilingEntry(tick);
          if (left == null)
            left = points.firstEntry();
          if (right == null)
            right = points.lastEntry();
          float amount = (float)(tick - left.getKey()) /
                         Math.max(1, right.getKey() - left.getKey());
          float raw = left.getValue() +
                      (RoutParameterClips.discrete(id)
                           ? 0
                           : Math.max(0, Math.min(1, amount)) *
                                 (right.getValue() - left.getValue()));
          o.write(at + 150 + j, hi == lo ? .5f : (raw - lo) / (hi - lo));
        }
      }
    }
    if (b.noteMode()) {
      fillFields();
      o.write(9900, count);
      o.write(9901, editTab);
      boolean sample = isSample();
      o.write(41077, sample ? 1 : 0);
      o.write(41000, 0);
      if (sample)
        samplePanel.describe(o);
      RoutDrumPatch raw = patch(),
                    p = b.clips.soundPatch(synth, n, raw, s.now());
      o.write(44034, !sample && p.engine.pages != null ? 1 : 0);
      o.write(44035,
              !sample && p.engine == RoutDrumPatch.Engine.MEDIUM ? 1 : 0);
      o.write(44036, !synth && b.percussion.mediumLinked ? 1 : 0);
      o.write(44033,
              synth && !sample ? s.mixer.cutoffStatus(s.bank, n).ordinal() : 0);
      if (editTab == 1 || editTab == 2) {
        boolean filter = editTab == 2;
        if (filter && synth && !sample) {
          float live = s.mixer.effective(
              s.bank, true, n, RoutModulation.Parameter.CUTOFF,
              RoutModulation.cutoffPosition(p.cutoff));
          o.write(44032, Float.isFinite(live) ? live : -1);
        }
        var env = filter ? p.filter : p.amp;
        float end = Math.max(
            1, filter || p.ampAdsr ? env.end() : p.decay * 1.55f + p.attack);
        int[] shape = null;
        RoutSampler.Contour contour = null;
        int duration = 0;
        if (sample) {
          var sampler = samplePanel.sampler();
          shape = sampler.contourBuffer();
          sampler.readContour(n, b.clips, s.now(), shape);
          duration = sampler.previewDuration(n, b.clips, s.now());
          contour = new RoutSampler.Contour(shape, duration);
          env = filter ? contour.filter : contour.amp;
          end = Math.max(1, Math.min(duration, filter || contour.ampEnabled
                                                   ? env.end()
                                                   : duration));
        }
        o.write(17962, Math.round(end));
        o.write(17963, (float)Math.sqrt(env.gate / end));
        double struck = b.percussionMode() ? b.percussion.flash[n] : 0;
        float age = (float)(s.now() - struck);
        o.write(17964, struck > 0 && age >= 0 && age < end
                           ? (float)Math.sqrt(age / end)
                           : -1);
        for (int i = 0; i <= 160; i++) {
          float t = i / 160f, ms = t * t * end;
          float value =
              filter ? (float)(Math.log(p.sweptCutoff(ms) / 40) / Math.log(500))
                     : p.ampAdsr ? p.amp.level(ms)
                                 : (float)(p.amp.attackLevel(
                                               ms / Math.max(1, p.attack)) *
                                           Math.exp(-4.60517 * ms /
                                                    Math.max(1, p.decay)));
          if (sample)
            value = filter
                        ? RoutModulation.cutoffPosition(contour.cutoffAt(ms))
                        : ms >= duration
                              ? 0
                              : contour.ampEnabled ? contour.amp.level(ms) : 1;
          o.write(17800 + i, value);
        }
      }
      PluginBridge.writeLabel(o, 9905,
                              sample ? samplePanel.sampler().engine(n).label
                                     : p.engine.label);
      PluginBridge.writeLabel(o, 9980,
                              !sample && p.engine.pages != null && editTab == 0
                                  ? tone.name(tonePage) + "   " +
                                        (tone.position(tonePage) + 1) + "/" +
                                        tone.count()
                                  : "");
      o.write(47100, -1);
      for (int j = 0; j < count; j++) {
        int i = fields[j], at = 10100 + j * 150;
        int id =
            sample
                ? samplePanel.sampler().parameter(n, RoutSampler.CONTROLS[i])
                : RoutParameterClips.sound(synth, n, p.engine, editTab == 0, i);
        if (j < 40)
          o.write(44050 + j, b.clips.has(id) ? 1 : 0);
        if (sample) {
          RoutSampler.Control a = RoutSampler.CONTROLS[i];
          int v = samplePanel.sampler().value(n, a, b.clips, s.now());
          PluginBridge.writeLabel(o, at, a.label);
          PluginBridge.writeLabel(o, at + 74, a.format(v));
          int max = a == RoutSampler.Control.SLICE
                        ? (samplePanel.sampler().source(n) == null
                               ? 1
                               : samplePanel.sampler().source(n).count())
                        : a.max;
          int options = a.hasChoices() ? max - a.min + 1 : 0;
          o.write(at + 149, options);
          if (choiceField == j && options > 0) {
            o.write(47100, j);
            for (int k = 0; k < Math.min(27, options); k++)
              PluginBridge.writeLabel(o, 47101 + 74 * k, a.format(k + a.min));
          }
          float fraction = (float)(v - a.min) / Math.max(1, max - a.min);
          o.write(at + 148,
                  a.curvedSlider() ? (float)Math.sqrt(fraction) : fraction);
        } else {
          RoutDrumPatch.Parameter a =
              editTab == 0 ? p.engine.parameters[i] : RoutDrumPatch.SHAPE[i];
          int v = editTab == 0 ? p.tone(i) : p.shape(i);
          PluginBridge.writeLabel(o, at, a.label);
          String display = a.value(v);
          if (editTab == 0 && p.engine == RoutDrumPatch.Engine.FM_FULL)
            display = FullFmPatch.display(p.engine.pages.first + i, v)
                          .toUpperCase(Locale.ROOT);
          if (editTab == 2 && i == RoutDrumPatch.PEAK && v == 0)
            display = "OFF";
          if (editTab != 0 && (i == RoutDrumPatch.AMP_ATTACK_CURVE ||
                               i == RoutDrumPatch.FILTER_ATTACK_CURVE))
            display = v == 0 ? "LINEAR"
                             : (v > 0 ? "FAST " : "SLOW ") + Math.abs(v) + "%";
          PluginBridge.writeLabel(o, at + 74, display);
          o.write(at + 148, (float)a.sliderPosition(v));
          o.write(at + 149, a.choices == null ? 0 : a.choices.length);
          if (choiceField == j && a.choices != null) {
            o.write(47100, j);
            for (int k = 0; k < Math.min(27, a.choices.length); k++)
              PluginBridge.writeLabel(o, 47101 + k * 74, a.choices[k]);
          }
        }
      }
      if (!b.sampleMode()) {
        int factory = engines().length;
        int extra = synth ? 2 : 0;
        engine = Math.min(engine, factory + extra - 1);
        o.write(20000, engine);
        o.write(20001, category);
        o.write(20002, preset);
        o.write(20003, factory + extra);
        o.write(20005, factory);
        o.write(20006, canKeep() ? 1 : 0);
        o.write(20007, engine >= factory
                           ? 0
                           : engines()[engine] == RoutDrumPatch.Engine.MEDIUM
                                 ? 2
                                 : engines()[engine] ==
                                           RoutDrumPatch.Engine.MEMBRANE_KICK
                                       ? 1
                                       : 0);
        if (synth) {
          PluginBridge.writeLabel(o, 20100 + factory * 74, "FORMANT");
          PluginBridge.writeLabel(o, 20100 + (factory + 1) * 74, "WAVESETS");
        }
        for (int i = 0; i < engines().length; i++)
          PluginBridge.writeLabel(o, 20100 + i * 74, engines()[i].label);
        List<RoutDrumPresets.Preset> items = matches();
        o.write(20004, Math.min(64, items.size()));
        for (int i = 0; i < Math.min(64, items.size()); i++) {
          PluginBridge.writeLabel(o, 22000 + i * 148, items.get(i).name);
          PluginBridge.writeLabel(o, 22074 + i * 148, items.get(i).detail);
        }
      }
      if (isSample()) {
        var sampler = samplePanel.sampler();
        var source = sampler.source(n);
        o.write(44100, sampler.hasNodeSource(n) ? 1 : 0);
        o.write(44101, source == null ? 0 : 1);
        PluginBridge.writeLabel(o, 44110,
                                source == null ? "No WAV loaded" : source.name);
        o.write(44102, samplePresets.size());
        o.write(44103, samplePresetPage);
        for (int i = 0;
             i < 6 && i + 6 * samplePresetPage < samplePresets.size(); i++)
          PluginBridge.writeLabel(
              o, 44200 + i * 74,
              samplePresets.get(i + 6 * samplePresetPage).name);
        var starts =
            synth ? RoutSampleStarts.forEngine(sampler.engine(n)) : null;
        int length = starts == null ? 0 : Math.min(32, starts.length);
        o.write(44104, length);
        for (int i = 0; i < length; i++)
          PluginBridge.writeLabel(o, 44700 + i * 74, starts[i].name);
      }
      for (int i = 0; i < 6; i++) {
        var a = synth ? b.synth.inserts[i] : b.percussion.inserts[i];
        o.write(18122 + i, a.type.ordinal());
        o.write(18128 + i, a.bypass ? 1 : 0);
      }
      RoutInsert insert = synth ? b.synth.inserts[n] : b.percussion.inserts[n];
      o.write(18120, insert.type.ordinal());
      o.write(18121, insert.type.fields.length);
      for (int i = 0; i < insert.type.fields.length; i++) {
        var a = insert.type.fields[i];
        if (i < 2)
          o.write(44090 + i, b.clips.has(RoutParameterClips.insert(
                                 synth, n, insert.type, i))
                                 ? 1
                                 : 0);
        int value = PluginSession.insertValue(b, n, insert, i, s.now());
        field(o, 18300 + 150 * i, a.label,
              RoutInsert.format(insert.type, i, value),
              (float)(value - a.min) / (a.max - a.min));
        o.write(18300 + 150 * i + 149,
                (float)(a.initial - a.min) / (a.max - a.min));
      }
      if (fx >= 4 && !synth)
        fx = 0;
      o.write(8216, fx);
      for (int i = 0; i < 9; i++)
        o.write(44040 + i, 0);
      if (fx >= 4) {
        o.write(8217, 4);
        for (int i = 0; i < 4; i++) {
          var a = RoutSynthBankFx.Control.values()[(fx - 4) * 4 + i];
          int v = b.synth.effects.value(a);
          String display = v + "%";
          if (a == RoutSynthBankFx.Control.DRIVE_CURVE) {
            display = v == 0 ? "SOFT CLIP" : "FOLD";
            fxOptions(o, i, new String[] {"SOFT CLIP", "FOLD"});
          } else if (a == RoutSynthBankFx.Control.DRIVE_TRIM ||
                     a == RoutSynthBankFx.Control.DRIVE_GAIN)
            display = v + " dB";
          else if (a == RoutSynthBankFx.Control.ENSEMBLE_RATE)
            display = String.format(Locale.ROOT, "%.2f Hz", v * .01);
          field(o, 36000 + i * 150, a.label, display,
                (float)(v - a.min) / (a.max - a.min));
          o.write(36149 + i * 150,
                  (float)(a.initial - a.min) / (a.max - a.min));
        }
        return;
      }
      RoutPercussionMix.Bus bus = RoutPercussionMix.BUSES[fx];
      o.write(8217, bus.parameters.length);
      for (int i = 0; i < bus.parameters.length; i++) {
        RoutPercussionMix.Parameter a = bus.parameters[i];
        int v = s.effects.value(bus, i);
        o.write(36149 + i * 150, (float)(a.initial - a.min) / (a.max - a.min));
        if (a.choices != null)
          fxOptions(o, i, a.choices);
        String unit = a.label.endsWith(" MS")
                          ? " ms"
                          : a.label.endsWith(" HZ")
                                ? " Hz"
                                : a.label.endsWith(" DB") ? " dB" : "%";
        field(
            o, 36000 + i * 150,
            a.label.substring(0, a.label.length() - (unit.equals("%") ? 0 : 3)),
            a.choices == null ? v + unit : a.choices[v],
            (float)(v - a.min) / (a.max - a.min));
      }
    }
  }
  static void field(CFloatPointer o, int at, String name, String value,
                    float unit) {
    PluginBridge.writeLabel(o, at, name);
    PluginBridge.writeLabel(o, at + 74, value);
    o.write(at + 148, unit);
  }
  void paint(CFloatPointer o, int cap) {
    bind();
    Canvas c = new Canvas(o, cap);
    if (detailPage == 28) {
      highPassPlot.size(750, 175);
      highPassPlot.show(highPassHz);
      highPassPlot.onDraw(c);
    } else if (detailPage == 16) {
      if (slice != null && slice.current())
        slice.editor.onDraw(c);
    } else if (detailPage == 9 && isSample() && samplePanel.range != null) {
      samplePanel.range.onDraw(c);
    } else if (detailPage != 0) {
    } else if (surface == 0)
      field.render(c, this);
    else if (surface == 1) {
      rings.select(s.lane);
      rings.setHelp(help);
      rings.drawTime = s.now();
      rings.onDraw(c);
    } else if (surface == 2) {
      space.select(s.lane);
      space.setHelp(help);
      space.drawTime = s.now();
      space.onDraw(c);
    }
    c.finish();
  }
}
