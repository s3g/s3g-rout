package com.s3g.midixy;
import java.io.*;
import java.util.*;
import org.graalvm.nativeimage.c.type.CFloatPointer;

/** Use the Thor chain cursor, phrase resolution and per-step recall. */
final class PluginChains {
  final PluginDesk desk;
  List<RoutSceneLibrary.Entry> entries = Collections.emptyList();
  List<GestureScenes.Scene> loaded = Collections.emptyList();
  final List<RoutSceneChain.Step> steps = new ArrayList<>();
  RoutSceneLibrary.Entry editing;
  RoutSceneChain.Cursor cursor;
  boolean loop;
  int first, listFirst;
  PluginChains(PluginDesk desk) { this.desk = desk; }
  PluginSession s() { return desk.s; }
  void clear() {
    cursor = null;
    editing = null;
    steps.clear();
    loaded = Collections.emptyList();
    entries = Collections.emptyList();
    first = 0;
    loop = false;
  }
  void refresh() throws IOException { entries = s().library.listChains(); }
  void save(String name) throws IOException {
    if (steps.isEmpty())
      throw new IOException("Add a scene or rest first");
    editing =
        s().library.saveChain(editing, name, new RoutSceneChain(steps, loop));
    refresh();
  }
  void command(int op, int value, float x) {
    PluginSession s = s();
    long now = s.now();
    double beat = s.clock.beat(now);
    try {
      switch (op) {
      case 110:
        refresh();
        break;
      case 111:
        if (value >= 0 && value < entries.size()) {
          RoutSceneLibrary.Entry entry = entries.get(value);
          var chain = s.library.readChain(entry);
          if (x > 0 && cursor != null)
            stop();
          editing = entry;
          steps.clear();
          steps.addAll(chain.steps);
          loop = chain.loop;
          first = 0;
        }
        break;
      case 112:
        steps.clear();
        editing = null;
        first = 0;
        loop = true;
        refresh();
        break;
      case 113:
        if (steps.size() < RoutSceneChain.MAX_STEPS && value >= 0 &&
            value < s.scenes.size()) {
          var entry = s.scenes.get(value);
          steps.add(
              new RoutSceneChain.Step(entry.file.getName(), entry.name, 4));
        }
        break;
      case 114:
        if (steps.size() < RoutSceneChain.MAX_STEPS)
          steps.add(RoutSceneChain.Step.rest());
        break;
      case 115:
        if (value >= 0 && value < steps.size()) {
          var step = steps.get(value);
          int increment = x > 0 ? 1 : -1;
          steps.set(value,
                    step.countsPhrases()
                        ? step.withRepeats(Math.max(
                              1, Math.min(64, step.repeats + increment)))
                        : step.withQuarters(Math.max(
                              1, Math.min(512, step.quarters + increment))));
        }
        break;
      case 116:
        if (value >= 0 && value < steps.size())
          steps.remove(value);
        first = Math.min(first, Math.max(0, steps.size() - 4));
        break;
      case 117:
        if (value == 0 && cursor != null)
          cursor.rewind(beat);
        if (value == 1) {
          if (cursor != null && cursor.paused()) {
            cursor.resume(beat);
            if (s.paused)
              s.command(6, 0, 0, 0);
          } else if (cursor == null && !steps.isEmpty()) {
            var chain = new RoutSceneChain(steps, loop);
            var prepared = s.library.prepareChain(chain);
            var next = new RoutSceneChain.Cursor(
                chain, beat,
                RoutSceneChain.resolvePhrases(chain, prepared, s.clock.bpm));
            loaded = prepared;
            cursor = next;
            advance(now);
          }
        }
        if (value == 2 && cursor != null && !cursor.paused()) {
          cursor.pause(beat);
          if (!s.paused)
            s.command(6, 0, 0, 0);
        }
        if (value == 3) {
          stop();
        }
        if (value == 4) {
          loop = !loop;
          if (cursor != null)
            cursor.setLoop(loop, beat);
        }
        break;
      case 140:
        if (value >= 0 && value < steps.size()) {
          int target = value + (x > 0 ? 1 : -1);
          if (target >= 0 && target < steps.size())
            Collections.swap(steps, value, target);
        }
        break;
      case 141:
        if (value >= 0 && value < steps.size()) {
          var step = steps.get(value);
          int repeats = Math.round(x);
          if (!step.isRest())
            steps.set(value,
                      step.withRepeats(Math.max(0, Math.min(64, repeats))));
        }
        break;
      case 142:
        if (value >= 0 && value < steps.size() && !steps.get(value).isRest())
          steps.set(value, steps.get(value).withCrossfade(
                               Math.max(-1, Math.min(100, Math.round(x)))));
        break;
      case 143: {
        int slot = value % 8, index = value / 8;
        if (index >= 0 && index < steps.size() && !steps.get(index).isRest())
          steps.set(index, steps.get(index).withClip(
                               slot, Math.max(0, Math.min(5, Math.round(x)))));
        break;
      }
      case 144:
        if (editing != null) {
          s.library.delete(editing);
          stop();
          clear();
          refresh();
        }
        break;
      case 145:
        listFirst =
            Math.max(0, Math.min(value, Math.max(0, entries.size() - 4)));
        break;
      case 146:
        if (value >= 0 && value < steps.size())
          steps.set(value, steps.get(value).withQuarters(
                               Math.max(1, Math.min(512, Math.round(x)))));
        break;
      case 119:
        first = Math.min(value, Math.max(0, steps.size() - 4));
        break;
      }
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }
  void stop() {
    cursor = null;
    for (GestureEngine b : s().banks) {
      b.pause(s().now());
      b.clips.suspend(s().now());
    }
    s().hits.clear();
    s().silenceNotes();
    s().paused = true;
  }
  void advance(long now) {
    if (cursor == null || cursor.paused())
      return;
    PluginSession s = s();
    if (!cursor.advance(s.clock.beat(now))) {
      if (cursor.finished)
        stop();
      return;
    }
    if (!cursor.stepChanged) {
      for (GestureEngine b : s.banks)
        b.restartPhrase(now);
      return;
    }
    GestureScenes.Scene scene = loaded.get(cursor.step);
    if (scene == null) {
      for (GestureEngine b : s.banks) {
        b.pause(now);
        b.clips.suspend(now);
      }
      s.hits.clear();
      s.silenceNotes();
      return;
    }
    RoutSceneChain.Step step = cursor.chain.steps.get(cursor.step);
    s.apply(scene, true);
    s.audio.bankGroups = step.recallMix(s.audio.bankGroups);
    s.sceneIndex = -1;
    for (int i = 0; i < s.scenes.size(); i++)
      if (s.scenes.get(i).file.getName().equals(step.scene)) {
        s.sceneIndex = i;
        break;
      }
    for (int i = 0; i < s.banks.length; i++)
      step.recallClip(i, s.banks[i], now);
  }
  void describe(CFloatPointer out) {
    out.write(32200, entries.size());
    out.write(32201, steps.size());
    int active = -1;
    for (int i = 0; editing != null && i < entries.size(); i++)
      if (entries.get(i).file.equals(editing.file))
        active = i;
    out.write(32202, active);
    out.write(32206, cursor == null ? -1 : cursor.step);
    out.write(32207, listFirst);
    PluginBridge.writeLabel(out, 32700,
                            editing != null ? editing.name
                                            : "Chain " + (entries.size() + 1));
    out.write(32203, cursor != null && !cursor.paused() ? 1 : 0);
    out.write(32204, loop ? 1 : 0);
    out.write(32205, first);
    for (int i = listFirst; i < Math.min(entries.size(), listFirst + 4); i++)
      PluginBridge.writeLabel(out, 31800 + (i - listFirst) * 74,
                              entries.get(i).name);
    for (int i = first; i < Math.min(first + 4, steps.size()); i++) {
      int at = 32360 + (i % 4) * 80;
      PluginBridge.writeLabel(out, at, steps.get(i).label);
      var step = steps.get(i);
      out.write(at + 75, step.quarters);
      out.write(at + 76, step.repeats);
      out.write(at + 77, step.crossfade);
      out.write(at + 78, step.isRest() ? 1 : 0);
      for (int k = 0; k < 8; k++)
        out.write(32800 + (i % 4) * 8 + k, step.clip(k));
    }
  }
}
