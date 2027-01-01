package com.s3g.midixy;

import org.graalvm.nativeimage.c.type.CFloatPointer;

/** Mouse and direct-touch adapter for Thor's group gestures and shared motion clock. */
final class PluginGroups {
  private final PluginDesk desk;
  private GestureEngine owner;
  private final PluginTouch.Clock clock = new PluginTouch.Clock();
  private float lastX, lastY, centerX, centerY;
  private boolean recording, changed;
  private PluginDesk.Edits before;

  PluginGroups(PluginDesk desk) { this.desk = desk; }

  void finish(boolean keep) {
    if (owner == null)
      return;
    long now = desk.s.now();
    if (recording) {
      long end = clock.at(now, desk.s.touch.stamp);
      GestureGroupMotion motion = owner.activeGroupMotion();
      motion.finish(end, keep);
      if (end > now) motion.setSpeed(motion.translation().speed, now);
      owner.updateGroupPlayback(now);
    }
    if (changed) {
      if (!keep && !recording)
        before.apply(owner, now);
      if (keep)
        desk.remember(before);
    }
    owner = null;
    before = null;
  }

  private void drag(int action, float x, float y, long t) {
    if (action == 0) {
      finish(false);
      if (!desk.grouping || desk.b().groupSize() == 0)
        return;
      owner = desk.b();
      before = new PluginDesk.Edits(owner);
      changed = false;
      lastX = x;
      lastY = y;
      float[] center = owner.groupCenter();
      centerX = center[0];
      centerY = center[1];
      recording = desk.capture && desk.controls;
      clock.begin(t, desk.s.touch.stamp);
      if (recording)
        owner.activeGroupMotion().begin(centerX, centerY, t);
      return;
    }
    if (action == 1 || action == 3) {
      finish(action == 1);
      return;
    }
    if (owner == null || owner != desk.b())
      return;
    // A two-finger gesture sends incremental centroid and shape changes.
    // They share the same capture clock and undo snapshot as single-finger moves.
    if (action == 7) {
      // The remaining finger can keep moving the group independently.
      if (recording) owner.activeGroupMotion().releaseShape(clock.at(t, desk.s.touch.stamp));
      return;
    }
    if (action == 5 || action == 6) {
      if (action == 5) transform(x, y, 1, 0, t);
      else transform(0, 0, x, y, t);
      return;
    }
    float dx = x - lastX, dy = y - lastY;
    lastX = x;
    lastY = y;
    if (dx == 0 && dy == 0)
      return;
    float ratio = 1, turn = 0;
    if (action == 4) {
      turn = (float)(-2 * Math.PI * dx);
      ratio = (float)Math.pow(2, 4 * dy);
      dx = dy = 0;
    }
    transform(dx, dy, ratio, turn, t);
  }

  private void transform(float dx, float dy, float ratio, float turn, long t) {
    if (dx == 0 && dy == 0 && ratio == 1 && turn == 0) return;
    changed = true;
    if (recording) {
      owner.activeGroupMotion().move(dx, dy, ratio, turn, clock.at(t, desk.s.touch.stamp));
      owner.updateGroupPlayback(t);
    } else {
      owner.transformGroup(centerX, centerY, dx, dy, ratio, turn, t);
      centerX += dx;
      centerY += dy;
    }
  }

  void command(int op, int value, float x, float y, long t) {
    if (op == 170) {
      drag(value, x, y, t);
      return;
    }
    if (owner != null)
      return;
    GestureEngine bank = desk.b();
    GestureGroupMotion motion = bank.activeGroupMotion();
    switch (op) {
    case 171:
      if (bank.groupSize() > 0) {
        desk.remember();
        for (GestureEngine.Lane lane : bank.lanes)
          if (lane.group == bank.activeGroup)
            bank.assignGroup(lane, GestureEngine.NO_GROUP, t);
      }
      break;
    case 172:
      if (!motion.hasTake())
        return;
      if (value == 0)
        motion.toggle(t);
      else {
        desk.remember();
        if (value == 1)
          motion.load(null, t);
        else {
          GestureEngine.Direction[] order = GestureEngine.Direction.values();
          motion.setDirection(order[(motion.translation().direction.ordinal() + 1)
                                    % order.length], t);
        }
      }
      break;
    case 173:
      if (value == 0)
        desk.remember();
      motion.setSpeed((float)Math.pow(2, (Math.round(x * 16) - 8) / 4.), t);
      break;
    case 174:
      if (bank.groupSize() < 2)
        return;
      desk.remember();
      GestureEngine.GroupBlend blend = bank.activeGroupBlend();
      int n = value == 0 ? blend.from : blend.to;
      for (int i = 0; i < bank.lanes.length; i++) {
        n = (n + 1) % bank.lanes.length;
        if (bank.lanes[n].group == bank.activeGroup) {
          bank.setBlendLane(value == 0, n, t);
          break;
        }
      }
      break;
    case 175:
      if (value == 0)
        desk.remember();
      bank.setGroupBlend(x, t);
      break;
    }
    bank.updateGroupPlayback(t);
  }

  void describe(CFloatPointer out) {
    GestureEngine bank = desk.b();
    GestureGroupMotion motion = bank.activeGroupMotion();
    GestureAutomation xy = motion.translation();
    GestureEngine.GroupBlend blend = bank.activeGroupBlend();
    out.write(8224, bank.groupSize());
    out.write(8225, motion.duration());
    out.write(8226, xy.phase);
    out.write(8227, motion.recording() ? 1 : 0);
    out.write(8228, motion.playing() ? 1 : 0);
    out.write(8229, xy.speed);
    out.write(8230, xy.direction.ordinal());
    out.write(8231, blend.from);
    out.write(8232, blend.to);
    out.write(8233, blend.amount);
    if (desk.grouping && motion.hasTake()) {
      curves(out, 19750, motion.shape());
      curves(out, 19848, xy);
    }
  }

  // RoutLoopTimeline uses 48 intervals with independent normalization per curve.
  private static void curves(CFloatPointer out, int at, GestureAutomation track) {
    for (int i = 0; i <= 48; i++) {
      var pt = track.take.at(track.take.duration * i / 48, track.angular);
      out.write(at + i, pt.first);
      out.write(at + 49 + i, pt.second);
    }
  }
}
