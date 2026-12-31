package com.s3g.midixy;

import java.util.Arrays;
import org.graalvm.nativeimage.c.type.CFloatPointer;

/**
 * DAW MIDI routing shares the channel, format and assignment models used by
 * Thor.
 */
final class PluginMidi {
  final PluginSession s;
  RoutBankChannels channels = RoutBankChannels.DEFAULT;
  GestureMidiMap map = new GestureMidiMap(true, GestureMidiMap.defaults());
  boolean spatial, monitorPaused;
  int[] draft;
  String error = "";
  final int[] sent = new int[7];
  int last;
  PluginMidi(PluginSession s) { this.s = s; }
  void sent(int packet) {
    if (monitorPaused)
      return;
    sent[last++ % sent.length] = packet;
    if (last >= sent.length * 2)
      last -= sent.length;
  }
  void drain(int count) {
    for (int k = 0; k + 2 < count; k += 3)
      s.emit(s.midiBytes[k] & 255, s.midiBytes[k + 1] & 127,
             s.midiBytes[k + 2] & 127);
  }
  void apply(GestureEngine b, int i) {
    int n = b.changeMidiMap(map, s.midiBytes);
    if (!b.noteMode() && b.modulation.output.usb())
      drain(n);
    n = b.changeMidiChannels(channels.get(i, RoutBankChannels.Role.PATH),
                             channels.get(i, RoutBankChannels.Role.SPATIAL),
                             s.midiBytes);
    if (!b.noteMode() && b.modulation.output.usb())
      drain(n);
    b.setAnalysisEnabled(spatial);
    int channel = channels.get(i, RoutBankChannels.Role.NOTES);
    s.notes[i].setChannel(channel, s.wire);
  }
  void command(int type, int id, float value) {
    GestureEngine b = s.banks[s.bank];
    int val = Math.round(value);
    switch (type) {
    case 131:
      if (b.noteMode() || id < 0 || id >= 3)
        return;
      var output = RoutModulation.Output.values()[id];
      if (b.modulation.output.usb() && !output.usb())
        drain(b.silenceMidi(s.midiBytes));
      else if (!b.modulation.output.usb() && output.usb())
        b.resetMidi();
      b.modulation = new RoutModulation.Config(output, b.modulation.mappings);
      return;
    case 132:
      map = new GestureMidiMap(!map.paired, map.standardCopy());
      break;
    case 133:
      spatial = !spatial;
      break;
    case 134:
      if (id < 0 || id >= 24 || val < 1 || val > 16)
        return;
      if (id % 3 == 0 &&
          channels.get(id / 3, RoutBankChannels.Role.NOTES) != val)
        s.noteQueue.removeIf(gate -> gate.bank == id / 3);
      channels =
          channels.with(id / 3, RoutBankChannels.Role.values()[id % 3], val);
      break;
    case 135:
      draft = map.standardCopy();
      error = "";
      return;
    case 136:
      if (!map.paired && draft != null && id >= 0 && id < draft.length)
        draft[id] = Math.max(-1, Math.min(119, val));
      error = "";
      return;
    case 137:
      if (draft == null || map.paired)
        return;
      String problem = GestureMidiMap.validate(draft);
      error = problem == null ? "" : problem;
      if (problem != null)
        return;
      map = new GestureMidiMap(false, draft);
      break;
    case 138:
      draft = GestureMidiMap.defaults();
      error = "";
      return;
    case 139:
      if (id == 0)
        monitorPaused = !monitorPaused;
      else {
        Arrays.fill(sent, 0);
        last = 0;
      }
      return;
    default:
      return;
    }
    for (int i = 0; i < s.banks.length; i++)
      apply(s.banks[i], i);
  }
  void describe(CFloatPointer o) {
    o.write(42000, map.paired ? 1 : 0);
    o.write(42001, spatial ? 1 : 0);
    o.write(42002, s.banks[s.bank].modulation.output.ordinal());
    for (int i = 0; i < 24; i++)
      o.write(42010 + i,
              channels.get(i / 3, RoutBankChannels.Role.values()[i % 3]));
    for (int i = 0; i < 42; i++)
      o.write(42040 + i,
              map.paired || draft == null ? map.cc(i / 7, i % 7) : draft[i]);
    PluginBridge.writeLabel(o, 42090, error);
    o.write(42170, monitorPaused ? 1 : 0);
    for (int i = 0; i < 7; i++)
      o.write(42171 + i, i >= last ? 0 : sent[(last - 1 - i) % 7]);
  }
}
