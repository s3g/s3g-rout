package com.s3g.midixy;

import java.util.ArrayDeque;
import org.graalvm.nativeimage.c.type.CFloatPointer;

/** Each pointer owns one independent Thor contact. The host may stop rendering between
 * any two pointer events. Measure the stroke in input time, then start its
 * playback on the current audio frame, without advancing other paths. */
final class PluginTouch {
  static final class Clock {
    private long origin, first, last;
    void begin(long audio, long stamp) {
      origin = last = audio;
      first = stamp;
    }
    long at(long audio, long stamp) {
      long time = first < 0 || stamp < 0 ? audio : origin + Math.max(0, stamp - first);
      return last = Math.max(last, time);
    }
  }

  final PluginSession s;
  final Clock control = new Clock(), notes = new Clock();
  boolean fixed;
  long stamp = -1;
  float pressure = -1;
  private long noticeUntil;
  private int notice;
  private final long[][] released = new long[GestureEngine.MIDI_BANKS][6];
  // Slot zero is the ordinary mouse. The editor assigns stable slots 1..10.
  private final Stroke[] strokes = new Stroke[11];
  private Stroke latest;
  private PluginDesk.Edits before;
  private boolean changed;

  PluginTouch(PluginSession session) {
    s = session;
    for (int i = 0; i < strokes.length; ++i) strokes[i] = new Stroke(i);
    latest = strokes[0];
  }

  private void message(int id) {
    notice = id;
    noticeUntil = System.nanoTime() + 1800000000L;
  }

  // A suspended host cannot audition the pointer. Never dump a backlog of
  // old crossings into the first audio block when its processor wakes.
  private record Preview(int bank, RoutPercussion.Hit hit, long until) {}
  private final ArrayDeque<Preview> pending = new ArrayDeque<>();
  private final long[][] litAt = new long[GestureEngine.MIDI_BANKS][RoutPercussion.PADS];
  private final double[][] lastFlash = new double[GestureEngine.MIDI_BANKS][RoutPercussion.PADS];

  // The Thor painters expect millisecond ages. Count time spent waiting for
  // a stopped host too, without advancing the sequencer or its playheads.
  private void fadeFlashes(RoutPercussion kit) {
    long wall = System.nanoTime(), audio = s.now();
    for (int i = 0; i < kit.flash.length; ++i) {
      if (kit.flash[i] <= 0) continue;
      if (kit.flash[i] != lastFlash[s.bank][i]) litAt[s.bank][i] = wall;
      double age = Math.max(audio - kit.flash[i], (wall - litAt[s.bank][i]) * 1e-6);
      lastFlash[s.bank][i] = kit.flash[i] = age >= 230 ? 0 : audio - age;
    }
  }
  private void preview(RoutPercussion.Hit hit) {
    litAt[s.bank][hit.pad] = System.nanoTime();
    lastFlash[s.bank][hit.pad] = s.banks[s.bank].percussion.flash[hit.pad] = s.now();
    if (pending.size() == 32) pending.removeFirst();
    pending.addLast(new Preview(s.bank, hit, System.nanoTime() + 100000000L));
  }
  void clearPreview() { pending.clear(); }
  void flush(long audio) {
    if (pending.isEmpty()) return;
    long wall = System.nanoTime();
    while (!pending.isEmpty()) {
      Preview p = pending.removeFirst();
      if (p.until >= wall && p.hit.valid() && s.banks[p.bank].percussionMode())
        s.sinks[p.bank].accept(p.hit.withSlice(audio, p.hit.slice));
    }
  }

  boolean active() {
    for (Stroke p : strokes) if (p.down) return true;
    return false;
  }

  void finish(boolean keep) {
    for (Stroke p : strokes) p.finish(keep);
  }

  // The low byte preserves the legacy Shift flag. A lift only ends its own stroke.
  void event(int op, int value, float x, float y) {
    int id = value >>> 8;
    if (id >= strokes.length) return;
    Stroke p = strokes[id];
    if (op == 3) {
      p.finish(false);
      if (editMode() && active()) return;
      p.start(x, y, (value & 1) != 0);
    } else if (p.down) {
      if (op == 4 || op == 5 && stamp >= 0) p.move(x, y, op == 5);
      if (op != 4) p.finish(op == 5);
    }
    if (p.down) latest = p;
  }

  boolean editMode() {
    PluginDesk d = s.desk;
    return d.surface == 0 && !d.grouping && !d.moveCells && d.capture && d.controls &&
           d.b().lanes[s.lane].duration > 0;
  }

  private final class Stroke {
    final int id;
    final Clock stroke = new Clock();
    final RoutPercussion.Contact finger = new RoutPercussion.Contact();
    GestureEngine.Lane lane;
    boolean down, editing, rotate;
    float px, py, z;
    long last;
    Stroke(int id) { this.id = id; }

    void start(float x, float y, boolean shift) {
      PluginDesk d = s.desk;
      GestureEngine b = d.b();
      long audio = s.now();
      notice = 0;
      px = x;
      py = y;
      down = true;
      stroke.begin(audio, stamp);
      last = audio;
      boolean record = d.capture && !d.controls;
      boolean keyboard = b.synthMode() && b.synth.keyboard;
      GestureEngine.Lane selected = b.lanes[s.lane];
      if (editMode()) {
        editing = true;
        rotate = shift;
        lane = selected;
        before = new PluginDesk.Edits(b);
        d.command(124, shift ? 0 : 1, 0, 0);
        return;
      }
      if (d.capture && d.controls) message(3);
      if (keyboard && b.synth.noteAt(x, y) == RoutSynth.REST) {
        down = false;
        return;
      }
      if (before == null && record && b.freeLane() != null && (!keyboard || !b.capturingSynthKeys()))
        before = new PluginDesk.Edits(b);
      z = pressure >= 0 && !fixed ? GestureEngine.clamp(pressure) : .65f;
      if (keyboard) {
        if (record && !b.capturingSynthKeys()) notes.begin(audio, stamp);
        if (record && !b.linkedCapture()) last = notes.at(audio, stamp);
        lane = b.beginSynthKey(s.lane, id, record, last, x, y, z);
      } else {
        boolean target = (record || b.synthMode()) && selected.duration == 0 &&
                         selected.pointer < 0 && selected.scrubPointer < 0;
        lane = target ? b.begin(selected, id, record, audio, x, y, z)
                      : b.begin(id, record, audio, x, y, z);
      }
      if (record && lane != null) s.lane = lane.index;
      if (lane == null && (record || !b.percussionMode())) message(1);
      if (lane != null) released[s.bank][lane.index] = 0;
      if (b.percussionMode())
        finger.follow(b.percussion, audio, x, y, z, -1, null, 0, true, PluginTouch.this::preview);
    }

    void move(float x, float y, boolean up) {
      if (!down) return;
      PluginDesk d = s.desk;
      GestureEngine b = d.b();
      long audio = s.now();
      if (editing) {
        if (x != px || y != py) {
          GestureAutomation track = d.captureTrack;
          if (track != null) {
            long t = control.at(audio, stamp);
            if (rotate) {
              float scale = GestureEngine.controlScale(lane) * (float)Math.pow(2, 4 * (y - py));
              float angle = GestureEngine.controlAngle(lane) - (float)(2 * Math.PI * (x - px));
              track.record(t, (float)Math.log(Math.max(.125f, Math.min(4, scale)) / lane.placement.scale),
                           angle - lane.placement.angle, GestureAutomation.BOTH);
            } else {
              float[] a = b.localPoint(lane, px, py), c = b.localPoint(lane, x, y);
              track.record(t, Math.max(-2, Math.min(2, track.first + c[0] - a[0])),
                           Math.max(-2, Math.min(2, track.second + c[1] - a[1])), GestureAutomation.BOTH);
            }
            b.updateLaneTransform(lane, audio);
          }
        }
        px = x;
        py = y;
        return;
      }
      long t = b.linkedCapture() ? audio : b.capturingSynthKeys() ? notes.at(audio, stamp)
                                                                 : stroke.at(audio, stamp);
      if (up && t <= last && (px != x || py != y)) t = last + 1;
      if (t <= last) return;
      if (!up && !fixed) {
        if (pressure >= 0) {
          z = GestureEngine.clamp(pressure);
        } else {
          // Slow mouse movement lays down a broader stroke. Use physical
          // field distance and elapsed time, independent of zoom and event rate.
          double dt = t - last;
          double speed = Math.hypot((x - px) * 784, (y - py) * 434) / dt;
          double target = .18 + .72 / (1 + speed * speed);
          z += (float)((target - z) * (1 - Math.exp(-dt / 38)));
        }
      }
      px = x;
      py = y;
      last = t;
      if (b.percussionMode())
        finger.follow(b.percussion, t, x, y, z, -1, null, 0, true, PluginTouch.this::preview);
      if (lane != null && lane.pointer == id)
        b.move(lane, t, x, y, z);
    }

    void finish(boolean keep) {
      if (!down) return;
      PluginDesk d = s.desk;
      GestureEngine b = d.b();
      long audio = s.now();
      if (editing) {
        boolean recorded = d.captureTrack != null && d.captureTrack.hasRecordingChanges();
        d.endControl(keep);
        changed |= keep && recorded;
      } else if (lane != null && lane.pointer == id) {
        boolean recording = lane.capturing;
        boolean key = lane.keyNote != RoutSynth.REST;
        long end = b.linkedCapture() || lane.overriding ? audio :
            Math.max(last, (key && recording ? notes : stroke).at(audio, stamp));
        b.end(lane, end, keep);
        lane.lastContact = audio;
        if (recording && keep && !key && !b.linkedCapture()) {
          if (lane.duration > 0) lane.playStart = audio;
          else message(2);
        }
        if (lane.duration == 0) released[s.bank][lane.index] = System.nanoTime();
        if (keep && before != null && (lane.duration > 0 || lane.recordedKeys != null))
          changed = true;
      }
      if (keep) finger.lift();
      else finger.cancel();
      down = editing = false;
      lane = null;
      if (latest == this)
        for (Stroke other : strokes) if (other.down) latest = other;
      // Overlapping recordings are one undo operation. Never snapshot a half-drawn path.
      if (!active()) {
        if (changed && before != null) d.remember(before);
        before = null;
        changed = false;
      }
    }
  }

  long displayTime(GestureEngine.Lane l, long audio) {
    long lift = released[s.bank][l.index];
    return lift != 0 && l.duration == 0 && !l.gate ?
        l.lastContact + (System.nanoTime() - lift) / 1000000L : audio;
  }

  void checkTake(long audio) {
    GestureEngine b = s.desk.b();
    if (b.linkedCaptureDone(audio) || b.keyCaptureLimitReached(audio))
      finishTake(true);
  }
  boolean finishTake(boolean play) {
    GestureEngine b = s.desk.b();
    if (!b.linkedCapture() && !b.capturingSynthKeys()) return false;
    long audio = s.now();
    int paths = b.linkedCapture() ? b.finishPercCapture(audio, play)
        : b.finishSynthKeys(notes.at(audio, stamp), play);
    for (GestureEngine.Lane l : b.lanes)
      if ((paths & (1 << l.index)) != 0) {
        l.playStart = audio;
        if (!play && s.paused) l.transportHeld = true;
      }
    s.desk.capture = false;
    return true;
  }
  void arm(long audio) {
    PluginDesk d = s.desk;
    GestureEngine b = d.b();
    if (!b.armPercCapture(s.lane, audio) &&
        b.percLinkPeriodMs(s.lane) > RoutPercLink.MAX_CAPTURE_MS) {
      d.capture = false;
      message(4);
    }
  }

  void describe(CFloatPointer out) {
    GestureEngine b = s.desk.b();
    if (b.percussionMode()) fadeFlashes(b.percussion);
    out.write(8235, active() ? 1 : 0);
    out.write(8236, latest.z);
    out.write(8237, fixed ? 1 : 0);
    out.write(8238, b.waitingForPhrase(s.now()) ? 1 : 0);
    out.write(8239, System.nanoTime() < noticeUntil ? notice : 0);
    for (GestureEngine.Lane l : b.lanes) {
      boolean rec = l.capturing || l.recordedKeys != null && !l.recordedKeys.isEmpty()
                    || l.controls.recording() || l.translation.recording();
      out.write(8240 + l.index, rec ? 2 : l.pointer >= 0 ? 1 : l.transportHeld ? 3 : 0);
    }
    out.write(8246, editMode() ? 1 : 0);
  }
}
