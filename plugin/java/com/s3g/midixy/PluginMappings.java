package com.s3g.midixy;

import static com.s3g.midixy.RoutModulation.*;

import java.util.*;
import org.graalvm.nativeimage.c.type.CFloatPointer;

/**
 * Per-instance editing state. Internal routes belong to a scene, learned CCs
 * belong to the project. The host provides one routed input port.
 */
final class PluginMappings {
  private static final Parameter[] fields = Parameter.values();
  final PluginSession session;
  List<Mapping> learned = Collections.emptyList();
  private final int[] values = new int[2048];
  final Map<String, int[]> ports = new HashMap<>();
  private int owner = -1, edit = -1, source = -1, target = -1, low, high, depth;
  private Mode mode = Mode.RANGE;
  private boolean armed;
  private Mapping original;
  private String port, message = "";
  PluginMappings(PluginSession s) {
    session = s;
    Arrays.fill(values, -1);
  }
  void load(List<Mapping> maps) {
    Arrays.fill(values, -1);
    replace(maps);
    owner = -1;
    draft(-1);
  }
  private void replace(List<Mapping> maps) {
    learned = List.copyOf(maps);
    ports.clear();
    for (Mapping m : learned)
      ports.put(m.port, values);
  }
  private List<Mapping> current() {
    return owner < 0 ? learned : session.banks[owner].modulation.mappings;
  }
  private void draft(int index) {
    armed = false;
    message = "";
    List<Mapping> list = current();
    edit = index >= 0 && index < list.size() ? index : -1;
    Mapping m = original = edit < 0 ? null : list.get(edit);
    port = m == null ? null : m.port;
    source = m == null ? -1 : m.source;
    target = m == null ? -1 : m.target;
    low = m == null ? 0 : m.low;
    high = m == null ? 100 : m.high;
    depth = m == null ? 50 : m.depth;
    mode = m == null ? (owner < 0 ? Mode.RANGE : Mode.OFFSET) : m.mode;
  }
  private void receive(int address, int data) {
    if (address < 0 || address >= 2048 || data < 0 || data > 127)
      return;
    if (armed && owner == -1) {
      source = address;
      port = "DAW MIDI";
      armed = false;
      return;
    }
    values[address] = data;
    for (Mapping m : learned) {
      if (m.source != address || !mixTarget(m.target))
        continue;
      int v = Math.round(m.low + (m.high - m.low) * data / 127f);
      mix(m.target, v);
    }
  }
  void mix(int t, int v) {
    RoutBankGroups g = session.audio.bankGroups;
    if (t < GROUP_1)
      session.desk.command(98, t - MIX_BASE, v * .01f, 0);
    else if (t <= CROSSFADE)
      session.command(22, t - GROUP_1 + 1, v, 0);
    else if (t < CROSS_ENABLE) {
      if (session.banks[t - BANK_MUTE].noteMode())
        session.banks[t - BANK_MUTE].setBankMuted(v >= 50);
    } else if (t == CROSS_ENABLE)
      session.audio.bankGroups = g.fade(v >= 50, g.cross);
    else
      session.audio.bankGroups = g.mute(t - GROUP_MUTE_1 + 1, v >= 50);
  }
  private void commit(boolean remove) {
    List<Mapping> list = current();
    if (owner >= 0 && session.banks[owner].noteMode()) {
      message = "Select a MIDI CC bank";
      return;
    }
    if (edit >= 0 &&
        (edit >= list.size() || !list.get(edit).equals(original))) {
      message = "Route changed. Select it again.";
      return;
    }
    ArrayList<Mapping> next = new ArrayList<>(list);
    if (remove) {
      if (edit < 0)
        return;
      next.remove(edit);
    } else {
      if (source < 0 || target < 0 || (owner < 0 && port == null) ||
          (owner >= 0 && mixTarget(target)) ||
          (!mixTarget(target) && !targetSynth(target) &&
           targetParameter(target) == Parameter.CUTOFF)) {
        message = "Choose a source and a valid target";
        return;
      }
      Mapping m =
          new Mapping(port, source, target,
                      mixTarget(target) ? Mode.RANGE : mode, low, high, depth);
      if (edit < 0 && next.size() >= MAX_MAPPINGS) {
        message = "Mapping limit reached";
        return;
      }
      if (edit < 0)
        next.add(m);
      else
        next.set(edit, m);
    }
    if (owner < 0)
      replace(next);
    else {
      GestureEngine b = session.banks[owner];
      b.modulation = new Config(b.modulation.output, next);
    }
    draft(remove ? -1 : (edit < 0 ? next.size() - 1 : edit));
    message = remove ? "Removed" : "Saved";
  }
  void command(int op, int id, float x) {
    int n = Math.round(x);
    switch (op) {
    case 150:
      receive(id, n);
      break;
    case 151:
      if (id >= -1 && id < session.banks.length) {
        owner = id;
        draft(-1);
      }
      break;
    case 152:
      armed = owner < 0 && id != 0;
      message = "";
      break;
    case 153:
      draft(id);
      break;
    case 154:
      message = "";
      if (id == 0 && owner >= 0 && n >= 0 && n < SOURCES)
        source = n;
      if (id == 1 && n >= 0 && n <= (owner < 0 ? GROUP_MUTE_2 : MIX_BASE - 1))
        target = n;
      if (id == 2)
        mode = n == 0 ? Mode.RANGE : Mode.OFFSET;
      if (id == 3)
        low = Math.min(100, Math.max(0, n));
      if (id == 4)
        high = Math.min(100, Math.max(0, n));
      if (id == 5)
        depth = Math.min(100, Math.max(-100, n));
      break;
    case 155:
      commit(false);
      break;
    case 156:
      commit(true);
      break;
    }
  }
  // 42200..43835, followed by live strip values at 44000.
  void describe(CFloatPointer o) {
    List<Mapping> list = current();
    o.write(42200, owner);
    o.write(42201, armed ? 1 : 0);
    o.write(42202, edit);
    o.write(42203, source);
    o.write(42204, target);
    o.write(42205, mode.ordinal());
    o.write(42206, low);
    o.write(42207, high);
    o.write(42208, depth);
    o.write(42209, list.size());
    for (int i = 0; i < SOURCES; i++) {
      float x = owner < 0 ? Float.NaN : session.mixer.source(owner, i);
      o.write(43900 + i, Float.isFinite(x) ? x : -1);
    }
    PluginBridge.writeLabel(o, 42210, message);
    int at = 42300;
    for (Mapping m : list) {
      o.write(at++, m.source);
      o.write(at++, m.target);
      o.write(at++, m.mode.ordinal());
      o.write(at++, m.low);
      o.write(at++, m.high);
      o.write(at++, m.depth);
    }
    GestureEngine b = session.banks[session.bank];
    if (!b.noteMode())
      return;
    for (int i = 0; i < 6; i++)
      for (int k = 0; k < 4; k++) {
        float base = session.desk.mix(i, k);
        float live =
            session.mixer.effective(session.bank, b.synthMode(), i, fields[k],
                                    k == 1 ? (base + 100) / 200 : base / 100);
        o.write(44000 + 4 * i + k, Float.isFinite(live) ? live : -1f);
      }
  }
}
