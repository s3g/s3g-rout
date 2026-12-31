package com.s3g.midixy;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;

// One instance lives on one plugin worker. No Android audio device or system
// MIDI ports are opened.
final class PluginSession {
  final int rate;
  final Path root;
  final RoutPercussion.Clock clock = new RoutPercussion.Clock();
  final GestureEngine[] banks = new GestureEngine[GestureEngine.MIDI_BANKS];
  final PluginTouch touch = new PluginTouch(this);
  final PriorityQueue<RoutPercussion.Hit> hits =
      new PriorityQueue<>(Comparator.comparingDouble(hit -> hit.at));
  final AtomicIntegerArray targets =
      new AtomicIntegerArray(RoutSynthVoices.SLOTS);
  final AtomicReferenceArray<RoutPercussion.Route> routes =
      new AtomicReferenceArray<>(RoutSynthVoices.SLOTS);
  final AtomicReferenceArray<RoutDrumPatch> patches =
      new AtomicReferenceArray<>(RoutSynthVoices.SLOTS);
  final AtomicReferenceArray<RoutSynthBankFx.Settings> synthFx =
      new AtomicReferenceArray<>(GestureEngine.MIDI_BANKS);
  final RoutNativeDrums pool;
  final RoutDrumSynth audio;
  final RoutPercussion.HitSink[] sinks =
      new RoutPercussion.HitSink[banks.length];
  final float[] stereo = new float[512];
  final RoutDrumSynth.BankPeaks bankAudio;
  int bankOutputs; // 0 Main only, 1 Main and bank pairs after submix
  private void setBankOutputs(int mode) {
    bankOutputs = mode > 0 ? 1 : 0;
    audio.meter(bankOutputs == 0 ? null : bankAudio);
  }
  final int[] zones = new int[banks.length];
  final RoutModulationMixer mixer = new RoutModulationMixer();
  final RoutPercussion.HitSink queue = hits::add;
  RoutSceneLibrary library;
  final PluginMappings mappings = new PluginMappings(this);
  RoutPercussionMix.Settings effects = RoutPercussionMix.Settings.DEFAULT;
  RoutSceneChain.Phrase phrase = RoutSceneChain.Phrase.AUTO;
  final int[][] keys = new int[banks.length][6];
  final int[][] velocities = new int[banks.length][6];
  final int[][] presetIndex = new int[banks.length][6];
  int bank, lane, master = 100;
  int internalBpm = RoutPercussion.DEFAULT_BPM;
  float hostBpm;
  boolean followHost;
  final PluginMidi io = new PluginMidi(this);
  final PluginDesk desk = new PluginDesk(this);
  final PluginDj44 dj = new PluginDj44(this);
  boolean paused;
  final byte[] midiBytes = new byte[GestureEngine.MIDI_BUFFER_BYTES];
  final int[] midiOut = new int[1024];
  final RoutMidiNotes.Gates gates = new RoutMidiNotes.Gates();
  final RoutMidiNotes[] notes = new RoutMidiNotes[banks.length];
  final RoutMidiNotes.Wire wire = (status, n, v) -> emit(status, n, v);
  static final class Gate {
    double at;
    int pitch, bank, id, velocity;
    RoutPercussion.Hit source;
  }
  final PriorityQueue<Gate> noteQueue =
      new PriorityQueue<>(Comparator.comparingDouble(e -> e.at));
  int midiCount;
  void emit(int status, int note, int velocity) {
    if (midiCount < midiOut.length) {
      int packet = status | (note << 8) | (velocity << 16);
      midiOut[midiCount++] = packet;
      io.sent(packet);
    }
  }
  void silenceNotes() {
    noteQueue.clear();
    gates.allNotesOff(notes, false, wire);
  }
  void sendDueNotes(long time) {
    while (!noteQueue.isEmpty() && noteQueue.peek().at <= time) {
      Gate g = noteQueue.remove();
      if (g.id != 0) {
        notes[g.bank].releaseHit(g.pitch, g.id, wire);
        continue;
      }
      if (!g.source.valid())
        continue;
      g.id = notes[g.bank].hit(g.pitch, g.velocity, wire);
      g.at += 45;
      noteQueue.add(g);
    }
  }
  long frames, nextMidi;
  void midi(long time) {
    if (time < nextMidi)
      return;
    nextMidi = time + 8;
    for (GestureEngine b : banks) {
      if (b.noteMode() || !b.modulation.output.usb())
        continue;
      boolean active = false;
      for (GestureEngine.Lane path : b.lanes)
        if (path.gate || !path.path.isEmpty()) {
          active = true;
          break;
        }
      if (!active)
        continue;
      int n = b.encodeMidi(midiBytes, time);
      for (int i = 0; i + 2 < n && midiCount < midiOut.length; i += 3)
        emit(midiBytes[i] & 255, midiBytes[i + 1] & 127,
             midiBytes[i + 2] & 127);
    }
  }
  List<RoutSceneLibrary.Entry> scenes = Collections.emptyList();
  int sceneIndex = -1;

  PluginSession(int rate, Path root) throws IOException {
    this.rate = rate;
    this.root = root;
    library = new RoutSceneLibrary(
        Files.createTempDirectory(root, "project-").toFile());
    pool = new RoutNativeDrums(rate, RoutDrumSynth.VOICES +
                                         RoutSynthVoices.NATIVE_SLOTS);
    audio = new RoutDrumSynth(
        rate, pool,
        new RoutSynthVoices(rate, targets, routes, patches, pool, synthFx));
    bankAudio = new RoutDrumSynth.BankPeaks(rate, stereo.length / 2);
    clock.reset(now(), RoutPercussion.DEFAULT_BPM);
    for (int i = 0; i < banks.length; i++) {
      final int b = i;
      banks[i] = new GestureEngine(i, clock);
      notes[i] = new RoutMidiNotes(
          RoutBankChannels.DEFAULT.get(i, RoutBankChannels.Role.NOTES), gates);
      zones[i] = 100;
      Arrays.fill(keys[i], -1);
      Arrays.fill(presetIndex[i], -1);
      sinks[i] = hit -> {
        GestureEngine engine = banks[b];
        RoutPercussion kit = engine.percussion;
        hit.mix.bank = b;
        if (engine.bankMuted || !kit.audible(hit.pad))
          return;
        if (kit.output.midi() && !engine.sampleMode()) {
          Gate g = new Gate();
          g.at = hit.at;
          g.bank = b;
          g.pitch = kit.note(hit.pad);
          g.velocity = Math.max(1, Math.round(hit.velocity * 127));
          g.source = hit;
          noteQueue.add(g);
        }
        if (engine.sampleMode())
          kit.sampler.strike(hit, engine.clips, clock.tempo, queue);
        else if (kit.output.internal())
          queue.accept(hit.withPatch(
              engine.clips.soundPatch(false, hit.pad, hit.patch, hit.at)));
      };
    }
    banks[0].setPercussion(true, now());
    configure();
  }

  long now() { return 1000 + frames * 1000 / rate; }

  private float effectiveTempo() {
    return followHost && hostBpm > 0 ? hostBpm : internalBpm;
  }

  private void updateTempo(long t) {
    float bpm = effectiveTempo();
    if (bpm == clock.tempo)
      return;
    for (int i = 0; i < banks.length; i++)
      banks[i].prepareTempoChange(t, sinks[i]);
    clock.setTempo(bpm, t);
    for (GestureEngine e : banks)
      e.updateAfterTempoChange(t);
    // Tempo ramps must not reconfigure all 48 insert slots.
    audio.configureEffects(effects, bpm);
  }

  void configure() {
    audio.setMaster(master * .01f);
    audio.configureEffects(effects, clock.tempo);
    for (int i = 0; i < banks.length; i++) {
      GestureEngine b = banks[i];
      b.timingBanks = banks;
      if (b.percussion != null) b.percussion.aspect = 784f / 434;
      if (b.synth != null) b.synth.aspect = 784f / 434;
      boolean melodic = b.synthMode();
      synthFx.set(i,
                  melodic ? b.synth.effects : RoutSynthBankFx.Settings.DEFAULT);
      for (int n = 0; n < GestureEngine.LANES; n++) {
        RoutInsert slot = !b.noteMode() ? RoutInsert.OFF
                                        : melodic ? b.synth.inserts[n]
                                                  : b.percussion.inserts[n];
        if (b.percussion != null)
          b.percussion.mix[n].bank = i;
        RoutPercussion.Route route =
            !b.noteMode()
                ? null
                : melodic ? b.synth.routes[n] : b.percussion.mix[n].route;
        audio.inserts.controls.set(i, n, melodic, slot, route,
                                   slot == RoutInsert.OFF ? 0 : slot.value(0),
                                   slot == RoutInsert.OFF ? 0 : slot.value(1));
      }
    }
  }

  static int insertValue(GestureEngine b, int n, RoutInsert slot, int field,
                         long time) {
    if (field > 1)
      return slot.value(field);
    int id = RoutParameterClips.insert(b.synthMode(), n, slot.type, field);
    return b.clips.value(id, time, slot.value(field));
  }

  void render(int count) { render(count, org.graalvm.word.WordFactory.nullPointer(), 0); }

  // Host gain and crossfade events split only the mix. Keep path timing,
  // note ownership and clip evaluation on the renderer's usual block clock.
  void render(int count, org.graalvm.nativeimage.c.type.CIntPointer mix, int events) {
    if (bankOutputs != 0)
      bankAudio.begin();
    long time = now();
    desk.tick(time);
    audio.captureReturns(options[4] == 0 ? null : returns);
    if (options[4] != 0) Arrays.fill(returns, 0, 6 * count, 0f);
    double period = options[3] == 0 || hostBpm <= 0 ? 0 :
        60000.0 * (1 << (options[3] - 1)) / hostBpm;
    for (GestureEngine pathBank : banks) pathBank.clips.tempoPeriod(period, time);
    touch.checkTake(time);
    touch.flush(time);
    mixer.update(banks, mappings.learned, mappings.ports, time);
    for (int i = 0; i < banks.length; i++) {
      GestureEngine b = banks[i];
      if (!b.noteMode())
        continue;
      boolean melodic = b.synthMode();
      for (int n = 0; n < 6; n++) {
        RoutInsert slot =
            melodic ? b.synth.inserts[n] : b.percussion.inserts[n];
        if (slot.type == RoutInsert.Type.OFF)
          continue;
        var route = melodic ? mixer.synthRoute(i, n, b.synth.routes[n])
                            : b.percussion.mix[n].currentRoute();
        audio.inserts.controls.set(i, n, melodic, slot, route,
                                   insertValue(b, n, slot, 0, time),
                                   insertValue(b, n, slot, 1, time));
      }
    }
    for (int i = 0; i < banks.length; i++) {
      GestureEngine b = banks[i];
      b.tick(time);
      if (b.percussionMode())
        b.playPercussion(time, sinks[i]);
      for (GestureEngine.Lane path : b.lanes) {
        int slot = i * GestureEngine.LANES + path.index;
        if (!b.synthMode()) {
          targets.set(slot, 0);
          continue;
        }
        RoutSynth s = b.synth;
        int pitch = b.synthNote(path);
        int velocity = pitch < 0 ? 0 : b.synthVelocity(path);
        int art = path.articulation();
        if (keys[i][path.index] >= 0) {
          pitch = keys[i][path.index];
          velocity = velocities[i][path.index];
          art = 1;
        }
        boolean rearticulate = s.updateNote(path.index, pitch, art, time);
        if (rearticulate)
          notes[i].pitch(path.index, RoutSynth.REST, 0, wire);
        notes[i].pitch(path.index,
                       s.output.midi() && !b.bankMuted && s.audible(path.index)
                           ? pitch
                           : RoutSynth.REST,
                       velocity, wire);
        RoutPercussion.Route route =
            mixer.synthRoute(i, path.index, s.routes[path.index]);
        boolean sample =
            s.playSample(i, path, pitch, velocity, route, time, b.clips, queue);
        routes.set(slot, route);
        patches.set(slot, b.clips.soundPatch(true, path.index,
                                             s.patches[path.index], time));
        targets.set(slot, RoutSynthVoices.target(
                              targets.get(slot),
                              !sample && !b.bankMuted && s.output.internal() &&
                                      s.audible(path.index)
                                  ? pitch
                                  : RoutSynth.REST,
                              velocity, path.current.z, art));
      }
    }
    sendDueNotes(time);
    midi(time);
    int pos = 0, e = 0;
    while (e < events || !hits.isEmpty()) {
      int at = e < events ? mix.read(3 * e) : count;
      if (at < count && (hits.isEmpty() ||
          (hits.peek().at - 1000) * rate / 1000.0 - frames >= at)) {
        if (at > pos) audio.render(stereo, pos, at);
        pos = at;
        command(22, mix.read(3 * e + 1), mix.read(3 * e + 2), 0);
        ++e;
        continue;
      }
      if (hits.isEmpty()) break;
      RoutPercussion.Hit hit = hits.peek();
      int offset =
          (int)Math.max(0, Math.ceil((hit.at - 1000) * rate / 1000.0 - frames));
      if (offset >= count)
        break;
      if (offset > pos) {
        audio.render(stereo, pos, offset);
        pos = offset;
      }
      hits.remove();
      if (hit.valid())
        audio.strike(hit);
    }
    if (pos < count)
      audio.render(stereo, pos, count);
    frames += count;
  }

  void lift() { touch.finish(true); }

  // The host can reset or switch its transport mid-stroke. Hold the paths
  // that were playing, without synthesizing a mouse-up on the live lane.
  boolean hostPlaying, hostClock;
  final float[] returns = new float[6 * 256];
  // Program, quantization, restart, clip beats, FX, destinations and values.
  final int[] options = new int[21];
  int pendingScene = -1;
  final int[] pendingClip = {-1,-1,-1,-1,-1,-1,-1,-1};
  boolean waitingForGrid() { return options[1] > 0 && hostPlaying && hostClock; }

  private void cancelLaunches() {
    pendingScene = -1;
    Arrays.fill(pendingClip, -1);
  }
  private void launch() {
    int scene = pendingScene;
    pendingScene = -1;
    if (scene >= 0) recall(scene);
    for (int i = 0; i < banks.length; i++) {
      int slot = pendingClip[i];
      pendingClip[i] = -1;
      if (slot < 0) continue;
      var c = banks[i].clips;
      c.select(slot, now());
      c.play(now());
      c.resume(now());
      c.restart(now());
    }
  }
  private void recall(int index) {
    if (index < 0 || index >= scenes.size()) return;
    try {
      var scene = library.read(scenes.get(index));
      apply(scene);
      sceneIndex = index;
    } catch (IOException e) { throw new UncheckedIOException(e); }
  }
  private static int bound(int i) {
    return i == 1 ? 2 : i == 3 ? 5 : i < 5 ? 1 : i < 13 ? 12 : 100;
  }
  private void macro(int id, int v) {
    if (id < 0 || id >= 8) return;
    options[13 + id] = v;
    int dest = options[5 + id];
    if (dest == 0) return;
    if (dest <= 8) {
      GestureEngine target = banks[dest - 1];
      if (target.synthMode()) target.synth.setBankLevel(v);
      else if (target.percussionMode()) {
        target.percussion.bankLevel = v;
        target.percussion.updateMix();
      }
    } else {
      effects = effects.edit(RoutPercussionMix.BUSES[dest - 9], 0, v);
      configure();
    }
  }
  private String dawPreferences() {
    boolean used = false;
    StringBuilder s = new StringBuilder();
    for (int v : options) {
      used |= v != 0;
      s.append(':').append(v);
    }
    return used ? s.toString() : "";
  }
  void restore(Path file) throws IOException {
    load(file);
    // Keep saved lane enables distinct from local transport. No autoplay
    // when the host restores a session without a playing transport.
    if (!hostPlaying && GestureEngine.anyPathPlaying(banks)) {
      paused = GestureEngine.togglePathTransport(banks, false, now());
      silence();
    }
  }
  private void transport(boolean play, long t) {
    hostPlaying = play;
    if (!touch.active() && (!play || !GestureEngine.anyPathPlaying(banks))) {
      if (play || GestureEngine.anyPathPlaying(banks)) command(6, 0, 0, 0);
      return;
    }
    if (play) {
      boolean startAll = !paused && !GestureEngine.anyPathPlaying(banks) &&
                         !GestureEngine.anyPathHeld(banks);
      for (GestureEngine b : banks) {
        if (startAll && b.sampleMode()) b.percussion.sampler.resetAdvance();
        for (GestureEngine.Lane l : b.lanes)
          if (!l.playing && (startAll || l.transportHeld)) b.toggle(l, t);
      }
      paused = false;
    } else {
      for (GestureEngine b : banks)
        for (GestureEngine.Lane l : b.lanes)
          if (l.playing && l.pointer < 0) {
            b.toggle(l, t);
            l.transportHeld = true;
            paused = true;
          }
      silence();
    }
  }

  private void silence() {
    touch.clearPreview();
    silenceAudio();
  }

  private void silenceAudio() {
    hits.clear();
    silenceNotes();
    for (int[] row : keys) Arrays.fill(row, -1);
  }

  void command(int op, int value, float x, float y) {
    GestureEngine b = banks[bank];
    long t = now();
    switch (op) {
    case 180: // instance options
      if (value >= 0 && value < 13) {
        options[value] = Math.max(0, Math.min(bound(value), Math.round(x)));
        if (value == 1 && options[1] == 0) launch();
      }
      return;
    case 181: // program number on channel 1
      if (options[0] != 0 && value >= 0 && value < scenes.size())
        command(19, value - sceneIndex, 0, 0);
      return;
    case 182:
      hostClock = value > 0;
      if (!hostClock) cancelLaunches();
      return;
    case 183: // 1 beat, 2 bar
      if (waitingForGrid() && (value & options[1]) != 0) launch();
      return;
    case 184:
      macro(value, Math.max(0, Math.min(100, Math.round(x))));
      return;
    case 61:
      if (value < 0 || value >= 4) return;
      if (waitingForGrid() && b.clips.playing && !b.clips.recording) {
        pendingClip[bank] = value;
        return;
      }
      pendingClip[bank] = -1;
      break;
    case 62:
      pendingClip[bank] = -1;
      if (waitingForGrid() && !b.clips.playing) {
        pendingClip[bank] = b.clips.selected;
        return;
      }
      break;
    case 63: case 65: pendingClip[bank] = -1; break;
    }
    if (op >= 150 && op <= 156) {
      mappings.command(op, value, x);
      return;
    }
    if (op >= 131 && op <= 139) {
      io.command(op, value, x);
      return;
    }
    if (op >= 40) {
      desk.command(op, value, x, y);
      return;
    }
    switch (op) {
    case 1:
      lift();
      touch.finishTake(true);
      desk.groups.finish(true);
      desk.undo.clear();
      desk.redo.clear();
      desk.moveCells = false;
      bank = Math.max(0, Math.min(banks.length - 1, value));
      desk.browser();
      break;
    case 2:
      lift();
      lane = Math.max(0, Math.min(5, value));
      break;
    case 3:
      touch.start(x, y, value != 0);
      break;
    case 4:
      touch.move(x, y, false);
      break;
    case 5:
      if (touch.stamp >= 0) touch.move(x, y, true);
      lift();
      break;
    case 31:
      touch.finish(false);
      break;
    case 32:
      touch.fixed = value != 0;
      break;
    case 6:
      desk.groups.finish(true);
      lift();
      paused = GestureEngine.togglePathTransport(banks, paused, t);
      if (paused) silence();
      break;
    case 7:
      lift();
      b.toggle(b.lanes[lane], t);
      break;
    case 8:
      lift();
      b.clear(b.lanes[lane], t);
      break;
    case 9:
      lift();
      touch.finishTake(true);
      touch.clearPreview();
      Arrays.fill(presetIndex[bank], -1);
      notes[bank].clear(wire);
      if (b.synthMode())
        b.setSynth(false, t);
      if (b.percussionMode())
        b.setPercussion(false, t);
      if (value == 2)
        b.setSynth(true, t);
      if (value == 0 || value == 1) {
        b.setPercussion(true, t);
        b.percussion.sampler.enabled = value == 1;
      }
      configure();
      break;
    case 10:
      if (!followHost) {
        internalBpm = Math.min(RoutPercussion.MAX_BPM,
                               Math.max(RoutPercussion.MIN_BPM, value));
        updateTempo(t);
      }
      break;
    case 30:
      setBankOutputs(value);
      break;
    case 29:
      followHost = value != 0;
      updateTempo(t);
      break;
    case 12:
      boolean restarting = !hostPlaying && value != 0 && options[2] != 0;
      if (value == 0) cancelLaunches();
      transport(value != 0, t);
      if (restarting) {
        clock.reset(t, effectiveTempo());
        for (GestureEngine target : banks) target.restartPhrase(t);
      }
      break;
    case 13: // Host BPM in thousandths. Zero clears stale data on activation.
      hostBpm = value <= 0 ? 0 : Math.min(RoutPercussion.MAX_BPM,
          Math.max(RoutPercussion.MIN_BPM, value / 1000f));
      updateTempo(t);
      break;
    case 14:
      // A host reset can be the wake-up requested by this very press.
      // Keep its short-lived preview until the first render block.
      silenceAudio();
      break;
    case 15:
      if (b.synthMode()) {
        int path = 0;
        while (path < 5 && keys[bank][path] >= 0 && keys[bank][path] != value)
          path++;
        keys[bank][path] = value;
        velocities[bank][path] = Math.round(x * 127);
      }
      if (value >= 36 && value < 42 && b.percussionMode()) {
        RoutPercussion k = b.percussion;
        sinks[bank].accept(k.hit(value - 36, t, t, x, .65f, k.kitGeneration));
      }
      break;
    case 16:
      for (int[] row : keys)
        for (int i = 0; i < 6; i++)
          if (row[i] == value || value < 0)
            row[i] = -1;
      break;
    case 17:
      if (b.sampleMode()) {
        RoutSampler k = b.percussion.sampler;
        k.setEngine(lane, k.engine(lane) == RoutSampler.Engine.ONESHOT
                              ? RoutSampler.Engine.SLICER
                              : RoutSampler.Engine.ONESHOT);
        break;
      }
      if (!b.noteMode())
        break;
      List<RoutDrumPresets.Preset> presets =
          b.synthMode() ? RoutSynthPresets.FACTORY : RoutDrumPresets.FACTORY;
      int n = Math.floorMod(presetIndex[bank][lane] + value, presets.size());
      presetIndex[bank][lane] = n;
      RoutDrumPresets.Preset preset = presets.get(n);
      if (b.synthMode()) {
        b.synth.clearSample(lane);
        b.synth.patches[lane] = preset.patch;
        b.synth.soundNames[lane] = preset.name;
      } else
        b.percussion.patches[lane] = preset.patch;
      break;
    case 18:
      int level = Math.max(0, Math.min(100, Math.round(x * 100)));
      if (b.synthMode()) {
        b.synth.mix[value][0] = level;
        b.synth.updateMix(value);
      } else if (b.percussionMode()) {
        b.percussion.levels[value] = level;
        b.percussion.updateMix(value);
      }
      break;
    case 19:
      if (!scenes.isEmpty()) {
        int next = Math.floorMod(sceneIndex + value, scenes.size());
        if (waitingForGrid()) pendingScene = next;
        else recall(next);
      }
      break;
    case 20:
      try {
        RoutSceneLibrary.Entry entry =
            library.save("Scene " + (scenes.size() + 1), snapshot());
        scenes = library.list();
        for (int i = 0; i < scenes.size(); i++)
          if (scenes.get(i).file.equals(entry.file))
            sceneIndex = i;
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      break;
    case 21:
      if (sceneIndex >= 0)
        try {
          library.update(scenes.get(sceneIndex), snapshot());
        } catch (IOException e) {
          throw new UncheckedIOException(e);
        }
      break;
    case 22:
      if (value == 0) {
        command(11, Math.round(x), 0, 0);
        break;
      }
      int volume = Math.max(0, Math.min(100, Math.round(x)));
      if (value == 1 || value == 2)
        audio.bankGroups = audio.bankGroups.level(value, volume);
      if (value == 3)
        audio.bankGroups =
            audio.bankGroups.fade(audio.bankGroups.enabled, volume);
      break;
    case 23:
      audio.bankGroups = audio.bankGroups.assign(
          value, (audio.bankGroups.group(value) + 1) % 3);
      desk.updateLoopMembers(t);
      break;
    case 24:
      audio.bankGroups = audio.bankGroups.fade(!audio.bankGroups.enabled,
                                               audio.bankGroups.cross);
      break;
    case 25: {
      if (!b.synthMode() && (!b.percussionMode() || b.sampleMode()))
        break;
      var old = b.synthMode() ? b.synth.output : b.percussion.output;
      var next =
          RoutMidiNotes.Output
              .values()[value >= 1 && value <= 3 ? value - 1
                                                 : (old.ordinal() + 1) % 3];
      if (old == next)
        break;
      if (old.midi() && !next.midi())
        notes[bank].clear(wire);
      if (b.synthMode())
        b.synth.output = next;
      else {
        if (old.internal() && !next.internal())
          b.percussion.kitGeneration.cancel();
        b.percussion.output = next;
      }
      break;
    }
    case 26:
      if (value >= 0 && value < 6)
        b.beginScrub(b.lanes[value], 123, t);
      break;
    case 27:
      if (value >= 0 && value < 6)
        b.scrubTo(b.lanes[value], x, t, true);
      break;
    case 28:
      if (value >= 0 && value < 6)
        b.endScrub(b.lanes[value], t);
      break;
    case 11:
      master = Math.min(100, Math.max(0, value));
      audio.setMaster(master * .01f);
      break;
    }
  }
  GestureScenes.Scene snapshotBank(int i) {
    GestureEngine b = banks[i];
    return new GestureScenes.Scene(b.snapshot(), zones[i],
                                   b.snapshotGroupMotions(),
                                   b.snapshotGroupBlends(), b.percussion,
                                   b.synth, b.modulation, b.bankMuted, b.clips);
  }
  void pasteBank(GestureScenes.Scene saved) {
    lift();
    desk.endControl(false);
    long t = now();
    GestureEngine b = banks[bank];
    b.pause(t);
    notes[bank].clear(wire);
    noteQueue.removeIf(note -> note.bank == bank);
    if (!b.noteMode()) {
      int length = b.silenceMidi(midiBytes);
      for (int i = 0; i + 2 < length; i += 3)
        emit(midiBytes[i] & 255, midiBytes[i + 1] & 127,
             midiBytes[i + 2] & 127);
    }
    if (b.percussion != null)
      b.percussion.kitGeneration.cancel();
    Arrays.fill(keys[bank], -1);
    Arrays.fill(presetIndex[bank], -1);
    zones[bank] = saved.zRange;
    b.percussion = saved.percussion == null ? null : saved.percussion.copy();
    b.synth = saved.synth == null ? null : saved.synth.copy();
    b.modulation = saved.modulation;
    b.setBankMuted(saved.muted);
    b.clips = saved.clips.copy();
    b.clips.restart(t);
    b.load(saved.takes, saved.groupMotions, saved.groupBlends, t);
    if (paused)
      b.pause(t);
    configure();
  }
  GestureScenes.Scene snapshot() {
    GestureScenes.Scene[] copy = new GestureScenes.Scene[banks.length];
    for (int i = 0; i < banks.length; i++)
      copy[i] = snapshotBank(i);
    return GestureScenes.Scene.withBanks(copy, bank, internalBpm, master, effects)
        .withGroups(audio.bankGroups)
        .withPhrase(phrase);
  }
  void apply(GestureScenes.Scene scene) { apply(scene, false); }
  void apply(GestureScenes.Scene scene, boolean keepClock) {
    lift();
    touch.clearPreview();
    desk.reset();
    hits.clear();
    silenceNotes();
    long t = now();
    bank = scene.activeBank;
    lane = 0;
    master = scene.master;
    effects = scene.effects;
    phrase = scene.phrase;
    audio.bankGroups = scene.groups;
    if (!keepClock) {
      internalBpm = scene.bpm;
      clock.reset(t, effectiveTempo());
    }
    paused = false;
    for (int i = 0; i < banks.length; i++) {
      GestureEngine b = banks[i] = new GestureEngine(i, clock);
      Arrays.fill(keys[i], -1);
      Arrays.fill(presetIndex[i], -1);
      io.apply(b, i);
      GestureScenes.Scene saved = scene.bank(i);
      if (saved == null)
        continue;
      zones[i] = saved.zRange;
      b.percussion = saved.percussion == null ? null : saved.percussion.copy();
      b.synth = saved.synth == null ? null : saved.synth.copy();
      b.modulation = saved.modulation;
      b.setBankMuted(saved.muted);
      b.clips = saved.clips.copy();
      b.clips.restart(t);
      b.load(saved.takes, saved.groupMotions, saved.groupBlends, t);
    }
    configure();
  }
  void wav(Path file, boolean shared) throws IOException {
    GestureEngine b = banks[bank];
    if (!desk.isSample())
      throw new IOException("Select a sample voice first");
    try (InputStream in = Files.newInputStream(file)) {
      RoutSliceSample wave = library.sliceSamples.load(in);
      desk.samplePanel.sampler().load(shared ? RoutSampler.BANK_SOURCE
                                             : desk.strip(),
                                      wave, file.getFileName().toString());
    }
  }
  void load(Path file) throws IOException {
    String prefs;
    try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file.toFile())) {
      prefs = zip.getComment();
      long total = 0;
      if (zip.size() > 8195)
        throw new IOException("Too many project entries");
      for (var entries = zip.entries(); entries.hasMoreElements();) {
        long size = entries.nextElement().getSize();
        if (size < 0 || size > 512L * 1024 * 1024 - total)
          throw new IOException("Project exceeds plugin memory limit");
        total += size;
      }
    }
    Path fresh = Files.createTempDirectory(root, "project-");
    RoutSceneLibrary next = new RoutSceneLibrary(fresh.toFile());
    try (InputStream in = Files.newInputStream(file)) {
      RoutSceneLibrary.Project loaded = next.importProject(in);
      List<RoutSceneLibrary.Entry> entries = next.list();
      io.map = loaded.midi;
      io.channels = loaded.channels;
      io.spatial = loaded.spatialMidi;
      io.draft = null;
      // Plain Thor projects leave the instance's source alone. Older
      // plugin snapshots only stored the high pass and help preferences.
      boolean hostState = prefs != null &&
          prefs.matches("ROUT1:[0-9]{1,3}:[01](:[01](:[012](:[01](:[0-9]{1,3}){0,21})?)?)?");
      String[] fields = hostState ? prefs.split(":") : null;
      if (hostState) {
        Arrays.fill(options, 0);
        if (fields.length == 6 + options.length)
          for (int i = 0; i < options.length; i++)
            options[i] = Math.min(bound(i), Integer.parseInt(fields[6 + i]));
        followHost = fields.length >= 4 && fields[3].equals("1");
        touch.fixed = fields.length >= 6 && fields[5].equals("1");
        setBankOutputs(fields.length >= 5 ? Integer.parseInt(fields[4]) : 0);
      }
      cancelLaunches();
      apply(loaded.working);
      desk.chains.clear();
      library = next;
      mappings.load(loaded.midiLearn);
      if (hostState) {
        desk.highPass(Integer.parseInt(fields[1]));
        desk.help = fields[2].equals("1");
      }
      scenes = entries;
      sceneIndex = -1;
    }
  }
  // Freeze only the live state here. Scene and sample files stay stable
  // until the host's save call completes. No live objects or edits are read
  // by the archive writer after the snapshot is handed over.
  private final java.util.concurrent.ExecutorService writer =
      java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "ROUT archive");
        thread.setDaemon(true);
        return thread;
      });
  void closeArchive() {
    try { pollSave(true); } catch (Exception ignored) {}
    writer.shutdown();
  }
  private java.util.concurrent.FutureTask<Void> archive;
  void startSave(Path file, boolean host) {
    if (archive != null) throw new IllegalStateException("Already saving");
    var bankState = snapshot();
    var savedLibrary = library;
    var map = io.map;
    var channels = io.channels;
    var spatial = io.spatial;
    var learned = List.copyOf(mappings.learned);
    var comment = host ? preferences() : null;
    var task = new java.util.concurrent.FutureTask<Void>(() -> {
      // Independent library handle owns its own ZIP comment and file readers.
      var reader = savedLibrary.archiveReader();
      reader.pluginComment = comment;
      reader.exportProject(file.toFile(), bankState, map, spatial, learned, channels);
      return null;
    });
    writer.execute(task);
    archive = task;
  }
  int pollSave(boolean wait) throws Exception {
    if (archive == null) return 0;
    if (!wait && !archive.isDone()) return 1;
    try { archive.get(); }
    finally { archive = null; }
    return 0;
  }
  private String preferences() {
    return "ROUT1:" + desk.highPassHz + ":" + (desk.help ? 1 : 0)
            + ":" + (followHost ? 1 : 0) + ":" + bankOutputs + ":" + (touch.fixed ? 1 : 0) + dawPreferences();
  }
  void save(Path file, boolean host) throws IOException {
    library.pluginComment = host ? preferences() : null;
    try {
      library.exportProject(file.toFile(), snapshot(), io.map, io.spatial,
                            mappings.learned, io.channels);
    } finally {
      library.pluginComment = null;
    }
  }
}
