package com.s3g.midixy;

import com.s3g.midixy.ThorCanvas.Context;
import com.s3g.midixy.ThorCanvas.MotionEvent;
import java.io.IOException;
import java.nio.file.*;
import java.util.List;
import org.graalvm.nativeimage.c.type.CFloatPointer;

/**
 * Keeps the Thor editor's draft and preview bound to the original bank, node
 * and sample.
 */
final class PluginSlice {
  final PluginDesk desk;
  final GestureEngine bank;
  final int node, target;
  final RoutSampler sampler;
  RoutSampler.Source source;
  final RoutSliceEditor editor;
  final RoutPercussion.Generation preview = new RoutPercussion.Generation();

  PluginSlice(PluginDesk desk) {
    this.desk = desk;
    bank = desk.b();
    node = desk.strip();
    sampler = bank.percussion.sampler;
    source = sampler.source(node);
    target = sampler.hasNodeSource(node) ? node : RoutSampler.BANK_SOURCE;
    int selected =
        Math.min(source.count(), sampler.get(node, RoutSampler.Control.SLICE)) -
        1;
    editor = new RoutSliceEditor(
        new Context(), source.sample, source.markers(), selected,
        new RoutSliceEditor.Preview() {
          public void start(int first, int end) {
            preview.cancel();
            var channel = new RoutPercussion.Channel();
            channel.route = RoutPercussion.Route.PREVIEW;
            long t = desk.s.now();
            var h = new RoutPercussion.Hit(0, null, .85f, 0, channel, t,
                                           preview, preview);
            desk.s.hits.add(h.withSlice(
                t, new RoutSampler.Trigger(source.sample, first, end,
                                           RoutSampler.Mode.SHOT, 1, 0)));
          }
          public void stop() { preview.cancel(); }
        },
        ()
            -> sampler.preRollFrames(node, source.sample, bank.clips,
                                     desk.s.now()),
        unused -> {});
    editor.size(750, 188);
  }
  boolean current() {
    return desk.b() == bank && desk.strip() == node &&
        sampler.source(node) == source;
  }
  void describe(CFloatPointer o) {
    editor.advanceFrame(desk.s.now());
    PluginBridge.writeLabel(o, 40000, source.name);
    PluginBridge.writeLabel(o, 40074, editor.selectionLabel());
    PluginBridge.writeLabel(o, 40148, editor.status());
    PluginBridge.writeLabel(o, 40222, editor.cursorStatus());
    o.write(40300, editor.selected());
    o.write(40301, editor.count());
    o.write(40302, editor.auditioning() ? 1 : 0);
    o.write(40303, editor.canCut() ? 1 : 0);
    o.write(40304, editor.canUndo() ? 1 : 0);
    o.write(40305, sampler.get(node, RoutSampler.Control.PRE_ROLL));
    o.write(40306, source.sample.markers.isEmpty() ? 0 : 1);
  }
  void command(int action, float x, float y) {
    if (!current())
      return;
    editor.advanceFrame(desk.s.now());
    switch (action) {
    case 0:
    case 1:
    case 2:
    case 3:
      editor.onTouchEvent(
          new MotionEvent(action, x * 750, y * 188, desk.s.now()));
      break;
    case 4:
      editor.zoom(false);
      break;
    case 5:
      editor.fit();
      break;
    case 6:
      editor.zoom(true);
      break;
    case 7:
      editor.select(editor.selected() - 1);
      break;
    case 8:
      editor.select(editor.selected() + 1);
      break;
    case 9:
      editor.nudge(-1);
      break;
    case 10:
      editor.nudge(1);
      break;
    case 11:
      editor.toggleAudition();
      break;
    case 12:
      editor.cut();
      break;
    case 13:
      editor.deleteCut();
      break;
    case 14:
      editor.undo();
      break;
    case 15:
      sampler.setSource(target, source.withMarkers(editor.markers()));
      editor.stopPreview();
      break;
    case 16:
      editor.select(Math.round(x));
      break;
    case 17:
      if (!source.sample.markers.isEmpty())
        editor.setMap(source.sample.markers);
      break;
    case 18:
      editor.setMap(source.grid(Math.round(x)));
      break;
    case 19:
      editor.setMap(
          RoutSampler.markersAt(source.sample.detected(Math.round(x))));
      break;
    case 20:
      sampler.set(node, RoutSampler.Control.PRE_ROLL, Math.round(x));
      break;
    case 21: {
      int first = Math.round(x), count = Math.round(y);
      var draft = source.withMarkers(editor.markers());
      editor.stopPreview();
      int[] before = new int[count];
      for (int i = 0; i < count; i++)
        before[i] = sampler.value(first + i, RoutSampler.Control.SLICE,
                                  bank.clips, desk.s.now());
      int assigned =
          sampler.assignSlices(draft, target == RoutSampler.BANK_SOURCE,
                               editor.selected(), first, count);
      for (int i = 0; i < assigned; i++)
        bank.clips.record(
            RoutParameterClips.brush(first + i, RoutSampler.Control.SLICE),
            desk.s.now(), before[i],
            sampler.get(first + i, RoutSampler.Control.SLICE));
      source = sampler.source(node);
      break;
    }
    }
  }
  void save(Path path) throws IOException {
    if (!current())
      throw new IOException("The selected WAV changed");
    Path tmp = Files.createTempFile(path.toAbsolutePath().getParent(),
                                    "rout-slice-", ".wav");
    try {
      try (var file = Files.newOutputStream(tmp)) {
        desk.s.library.sliceSamples.writeMarkedWav(source.sample, file,
                                                   editor.markers());
      }
      Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE,
                 StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(tmp);
    }
  }
}
