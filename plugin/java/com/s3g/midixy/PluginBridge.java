package com.s3g.midixy;

import java.nio.file.*;
import org.graalvm.nativeimage.IsolateThread;
import org.graalvm.nativeimage.c.function.CEntryPoint;
import org.graalvm.nativeimage.c.type.*;

public final class PluginBridge {
  private static PluginSession s;
  private static String lastError = "";
  private static int failed(Throwable t) {
    lastError = t.toString();
    return -1;
  }

  @CEntryPoint(name = "rout_init")
  public static int init(IsolateThread thread, int rate, CCharPointer drums,
                         CCharPointer root) {
    try {
      System.setProperty("s3g.rout.drums", CTypeConversion.toJavaString(drums));
      s = new PluginSession(rate, Path.of(CTypeConversion.toJavaString(root)));
      return 0;
    } catch (Throwable e) {
      return failed(e);
    }
  }
  @CEntryPoint(name = "rout_close")
  public static void close(IsolateThread thread) {
    if (s != null) {
      s.closeArchive();
      s.pool.close();
    }
    s = null;
  }
  @CEntryPoint(name = "rout_render")
  public static int render(IsolateThread thread, int frames,
                           CFloatPointer out) {
    if (frames < 0 || frames > 256)
      return -1;
    try {
      s.render(frames);
      for (int i = 0; i < frames * 2; i++)
        out.write(i, s.stereo[i]);
      return 0;
    } catch (Throwable e) {
      return failed(e);
    }
  }
  // One DSP pass, interleaved Main L/R and eight stereo pairs, in bank
  // order. Always clear unused pairs, including on a mode change.
  @CEntryPoint(name = "rout_render_buses")
  public static int renderBuses(IsolateThread thread, int frames,
                                CFloatPointer out) {
    if (frames < 0 || frames > 256)
      return -1;
    return renderMix(thread, frames, out, org.graalvm.word.WordFactory.nullPointer(), 0);
  }
  @CEntryPoint(name = "rout_render_mix")
  public static int renderMix(IsolateThread thread, int frames, CFloatPointer out,
                              CIntPointer mix, int events) {
    return renderOutputsImpl(frames, out, mix, events, false);
  }
  @CEntryPoint(name = "rout_render_outputs")
  public static int renderOutputs(IsolateThread thread, int frames, CFloatPointer out,
                                  CIntPointer mix, int events) {
    return renderOutputsImpl(frames, out, mix, events, true);
  }
  private static int renderOutputsImpl(int frames, CFloatPointer out,
                                       CIntPointer mix, int events, boolean fx) {
    if (frames < 0 || frames > 256 || events < 0 || events > 256) return -1;
    try {
      s.render(frames, mix, events);
      int idx = 0;
      for (int frame = 0; frame < frames; frame++) {
        out.write(idx++, s.stereo[2 * frame]);
        out.write(idx++, s.stereo[2 * frame + 1]);
        for (int bank = 0; bank < GestureEngine.MIDI_BANKS; bank++) {
          float[] pair = s.bankAudio.bankAudio(bank);
          out.write(idx++, s.bankOutputs == 0 ? 0 : pair[2 * frame]);
          out.write(idx++, s.bankOutputs == 0 ? 0 : pair[2 * frame + 1]);
        }
        if (fx) for (int ch = 0; ch < 6; ch++)
          out.write(idx++, s.options[4] == 0 ? 0 : s.returns[6 * frame + ch]);
      }
      return 0;
    } catch (Throwable e) {
      return failed(e);
    }
  }
  @CEntryPoint(name = "rout_command")
  public static int command(IsolateThread thread, int op, int value, float x,
                            float y) {
    try {
      s.command(op, value, x, y);
      return 0;
    } catch (Throwable e) {
      return failed(e);
    }
  }
  // Timestamp comes from the editor event, never from the time a worker
  // happens to remove it from its queue. Negative pressure means mouse.
  @CEntryPoint(name = "rout_gesture")
  public static int gesture(IsolateThread thread, int op, int value, float x,
                            float y, long stamp, float pressure) {
    s.touch.stamp = stamp;
    s.touch.pressure = pressure;
    try {
      return command(thread, op, value, x, y);
    } finally {
      s.touch.stamp = -1;
      s.touch.pressure = -1;
    }
  }
  @CEntryPoint(name = "rout_project")
  public static int project(IsolateThread thread, int save, CCharPointer path) {
    try {
      String text = CTypeConversion.toJavaString(path);
      if (save > 10) {
        s.desk.named(save - 10, text);
        return 0;
      }
      Path p = Path.of(text);
      if (save == 7) return s.pollSave(false);
      if (save == 5 || save == 6) s.startSave(p, save == 6);
      else if (save == 8) s.restore(p);
      else if (save == 1 || save == 4)
        s.save(p, save == 4);
      else if (save == 2 || save == 3)
        s.wav(p, save == 3);
      else
        s.load(p);
      return 0;
    } catch (Throwable e) {
      return failed(e);
    }
  }
  @CEntryPoint(name = "rout_midi")
  public static int midi(IsolateThread thread, CIntPointer out, int cap) {
    int n = Math.min(cap, s.midiCount);
    for (int i = 0; i < n; i++)
      out.write(i, s.midiOut[i]);
    s.midiCount = 0;
    return n;
  }
  // Dedicated control port. This never shares note, Learn or path-CC streams.
  @CEntryPoint(name = "rout_dj44")
  public static int dj44(IsolateThread thread, int flags, int count, CIntPointer packet) {
    if (count < 0 || count > 128) return -1;
    try { return s.dj.exchange(flags, count, packet); }
    catch (Throwable e) { return failed(e); }
  }
  @CEntryPoint(name = "rout_error")
  public static int error(IsolateThread thread, CCharPointer out, int size) {
    int n = Math.min(size - 1, lastError.length());
    for (int i = 0; i < n; i++)
      out.write(i, (byte)lastError.charAt(i));
    out.write(n, (byte)0);
    return n;
  }
  // Fixed capacity wire layout. Each path carries its current position and up
  // to 96 drawing vertices.
  @CEntryPoint(name = "rout_view")
  public static int view(IsolateThread thread, CFloatPointer out,
                         int capacity) {
    // With the editor closed only the host's parameter readbacks are used.
    if (capacity == 4 || capacity == 12) {
      out.write(0, s.master);
      out.write(1, s.audio.bankGroups.one);
      out.write(2, s.audio.bankGroups.two);
      out.write(3, s.audio.bankGroups.cross);
      if (capacity == 12) for (int i = 0; i < 8; i++) out.write(4 + i, s.options[13 + i]);
      return capacity;
    }
    if (capacity < 8192)
      return -1;
    try {
      GestureEngine b = s.banks[s.bank];
      out.write(0, s.bank);
      out.write(1, s.lane);
      out.write(2, b.synthMode()
                       ? 2
                       : b.sampleMode() ? 1 : b.percussionMode() ? 0 : 3);
      out.write(3, GestureEngine.anyPathPlaying(s.banks) ? 1 : 0);
      out.write(4, s.clock.tempo);
      out.write(5, s.master);
      out.write(7, s.scenes.size());
      if (capacity >= 49152) out.write(8248, s.hostPlaying ? 1 : 0);
      out.write(8, s.sceneIndex);
      for (int i = 0; i < 6; i++)
        out.write(9 + i, b.synthMode()
                             ? b.synth.mix[i][0]
                             : b.percussionMode() ? b.percussion.levels[i] : 0);
      String label = b.synthMode()
                         ? b.synth.soundName(s.lane)
                         : b.sampleMode()
                               ? b.percussion.nodeSound(s.lane)
                               : b.percussionMode()
                                     ? b.percussion.patches[s.lane].engine.label
                                     : "";
      if (b.percussionMode() && !b.sampleMode() &&
          s.presetIndex[s.bank][s.lane] >= 0 &&
          s.presetIndex[s.bank][s.lane] < RoutDrumPresets.FACTORY.size())
        label = RoutDrumPresets.FACTORY.get(s.presetIndex[s.bank][s.lane]).name;
      writeLabel(out, 7900, label);
      writeLabel(out, 7980,
                 s.sceneIndex >= 0 ? s.scenes.get(s.sceneIndex).name
                                   : "Working scene");
      out.write(8100, s.master);
      out.write(8101, s.audio.bankGroups.one);
      out.write(8102, s.audio.bankGroups.two);
      out.write(8103, s.audio.bankGroups.cross);
      for (int i = 0; i < s.banks.length; i++)
        out.write(8110 + i, s.audio.bankGroups.group(i));
      out.write(8118, s.audio.bankGroups.enabled ? 1 : 0);
      out.write(8119,
                b.synthMode()
                    ? b.synth.output.ordinal()
                    : b.percussionMode() ? b.percussion.output.ordinal() : 0);
      for (int i = 0; i < 6; i++) {
        GestureEngine.Lane l = b.lanes[i];
        out.write(8120 + i, l.duration > 0
                                ? b.playhead(l)
                                : 0);
      }
      int p = 16;
      for (GestureEngine.Lane l : b.lanes) {
        int n = Math.min(l.path.size(), 96);
        out.write(p, l.current.x);
        out.write(p + 1, l.current.y);
        out.write(p + 2, l.gate ? 1 : 0);
        out.write(p + 3, l.playing ? 1 : 0);
        out.write(p + 4, n);
        for (int j = 0; j < n; j++) {
          GestureEngine.Sample pt =
              l.path.get(j * (l.path.size() - 1) / Math.max(1, n - 1));
          out.write(p + 5 + 2 * j, pt.x);
          out.write(p + 6 + 2 * j, pt.y);
        }
        p += 200;
      }
      p = 1216;
      if (b.synthMode()) {
        RoutSynthGeometry g = b.synth.geometry;
        g.update(b.synth);
        out.write(6, g.size);
        for (int i = 0; i < g.size; i++)
          p = polygon(out, p, g.siteX[i], g.siteY[i], g.count[i], g.x[i],
                      g.y[i]);
      } else if (b.percussionMode()) {
        RoutPercussion k = b.percussion;
        k.geometry.update(k);
        out.write(6, 6);
        for (int i = 0; i < 6; i++)
          p = polygon(out, p, k.x[i], k.y[i], k.geometry.count[i],
                      k.geometry.x[i], k.geometry.y[i]);
      } else
        out.write(6, 0);
      if (capacity >= 49152)
        s.desk.describe(out);
      if (capacity >= 131072)
        s.desk.paint(out, 131072);
      if (capacity >= 132096) s.dj.describe(out);
      if (capacity >= 132128) {
        for (int i = 0; i < s.options.length; i++) out.write(132096 + i, s.options[i]);
        out.write(132117, s.pendingScene + 1);
        out.write(132118, s.pendingClip[s.bank] + 1);
        out.write(132119, s.hostClock ? 1 : 0);
      }
      return p;
    } catch (Throwable e) {
      return failed(e);
    }
  }
  static void writeLabel(CFloatPointer p, int at, String label) {
    int n = Math.min(72, label.length());
    for (int i = 0; i < n; i++)
      p.write(at + i, label.charAt(i));
    p.write(at + n, 0);
  }
  private static int polygon(CFloatPointer out, int p, float x, float y, int n,
                             float[] vx, float[] vy) {
    if (p + 3 + 2 * n > 7900)
      throw new IllegalStateException("Field exceeds display capacity");
    out.write(p++, x);
    out.write(p++, y);
    out.write(p++, n);
    for (int j = 0; j < n; j++) {
      out.write(p++, vx[j]);
      out.write(p++, vy[j]);
    }
    return p;
  }
}
