package com.s3g.midixy;

import org.graalvm.nativeimage.c.type.CFloatPointer;
import org.graalvm.nativeimage.c.type.CIntPointer;

import static com.s3g.midixy.RoutModulation.*;

// The plugin worker owns Thor's controller and both Rings loops. Only packed
// CCs cross the native boundary. Controller feedback never goes to DAW MIDI.
final class PluginDj44 implements RoutDj44.Host {
  private final PluginSession s;
  final RoutDj44 deck;
  private int flags, pending, edited, cursor = -1, followSerial;
  private int page, bank = -1, strip, pickup = -1;
  private String control = "";
  private final int[] output = new int[256];
  private boolean dirty;
  static final int CONNECTED = 1, FOLLOW = 2, FEEDBACK = 4, DIRECT_PATH = 8,
                   DIRECT_BANK = 16, TEST = 32, RESYNC = 64;

  PluginDj44(PluginSession s) {
    this.s = s;
    deck = new RoutDj44(s.banks, this, s.desk.loops);
  }
  void resetScene() {
    deck.endScrubs(s.now());
    deck.resetSceneControls();
    cursor = -1;
    page = 0;
  }
  @Override public long uiMillis(long transport) { return System.nanoTime() / 1000000L; }
  @Override public RoutBankGroups groups() { return s.audio.bankGroups; }
  @Override public int mainLevel() { return s.master; }
  @Override public void setMainLevel(int value) {
    s.command(11, value, 0, 0);
    edited |= 1;
  }
  @Override public void mix(int target, int percent) {
    s.mappings.mix(target, percent);
    if (target >= GROUP_1 && target <= CROSSFADE)
      edited |= 2 << (target - GROUP_1);
    dirty = true;
  }
  @Override public void pathsChanged() { dirty = true; }
  @Override public void deckFocusChanged() {}
  @Override public void toggleStripMute(int b, int n) {
    if (s.banks[b].noteMode()) {
      s.banks[b].toggleStripMute(n);
      dirty = true;
    }
  }
  @Override public void stripChanged(int b, int n, String control, int value) {
    // PluginSession reads the live synth mix and routes every render block.
    dirty = true;
  }
  @Override public RoutDj44.FollowPage openStripPage() {
    return switch (s.desk.detailPage) {
      case 1 -> RoutDj44.FollowPage.MIX;
      case 2 -> RoutDj44.FollowPage.EQ;
      case 4 -> RoutDj44.FollowPage.SENDS;
      default -> null;
    };
  }
  @Override public void follow(RoutDj44.FollowPage target, int b, int n,
                               String name, int pick) {
    if (b >= 0 && !s.banks[b].noteMode()) return;
    page = target.ordinal() + 1;
    bank = b;
    strip = n;
    pickup = pick;
    control = name;
    followSerial = followSerial % 1000000 + 1;
  }
  @Override public boolean queueClip(int bank, int clip) {
    if (!s.waitingForGrid()) return false;
    s.pendingClip[bank] = clip;
    return true;
  }
  @Override public void scenes(int direction) {
    int total = s.scenes.size();
    if (total == 0) { cursor = -1; return; }
    if (direction != 0) {
      if (cursor < 0 || cursor >= total)
        cursor = s.sceneIndex >= 0 ? s.sceneIndex : (direction < 0 ? 0 : -1);
      cursor = Math.floorMod(cursor + direction, total);
    } else if (cursor >= 0 && cursor < total && !s.touch.active()) {
      s.desk.command(82, cursor, 0, 0);
      dirty = true;
    }
  }
  @Override public boolean feedback(int side, int cc, int value) {
    if ((flags & FEEDBACK) == 0 || pending == output.length) return false;
    output[pending++] = (side << 14) | (cc << 7) | value;
    return true;
  }
  int exchange(int mode, int count, CIntPointer packet) {
    long now = s.now();
    pending = edited = 0;
    dirty = false;
    if ((mode & CONNECTED) == 0) {
      if ((flags & CONNECTED) != 0) deck.disconnect(now);
      flags = page = 0;
      cursor = -1;
      return 0;
    }
    if ((mode & RESYNC) != 0 || ((flags ^ mode) & (FEEDBACK | CONNECTED)) != 0)
      deck.invalidateFeedback();
    flags = mode;
    deck.followOnThor = (mode & FOLLOW) != 0;
    boolean pathPercent = (mode & DIRECT_PATH) == 0, bankPercent = (mode & DIRECT_BANK) == 0;
    if (deck.percentDisplay() != pathPercent || deck.bankPercentDisplay() != bankPercent)
      deck.setDisplayScales(pathPercent, bankPercent);
    for (int i = 0; i < count; ++i) {
      int event = packet.read(i);
      if (event >= 0 && event < 16 * 16384) deck.cc(event >> 7, event & 127, now);
    }
    deck.tick(now);
    if ((mode & FEEDBACK) != 0) {
      if ((mode & TEST) != 0) deck.testDisplays(now);
      deck.refresh();
    }
    packet.write(0, edited | (dirty ? 16 : 0));
    packet.write(1, s.master);
    packet.write(2, groups().one);
    packet.write(3, groups().two);
    packet.write(4, groups().cross);
    for (int i = 0; i < pending; ++i) packet.write(5 + i, output[i]);
    return pending;
  }
  void describe(CFloatPointer out) {
    final int base = 131072;
    out.write(base, flags & CONNECTED);
    if ((flags & CONNECTED) == 0) return;
    out.write(base+1, followSerial);
    out.write(base+2, page);
    out.write(base+3, bank);
    out.write(base+4, strip);
    out.write(base+5, pickup);
    PluginBridge.writeLabel(out, base+10, control);
    PluginBridge.writeLabel(out, base+90, deck.focusLabel(0));
    PluginBridge.writeLabel(out, base+170, deck.focusLabel(1));
    PluginBridge.writeLabel(out, base+250, deck.inputReadout());
    PluginBridge.writeLabel(out, base+330, cursor >= 0 && cursor < s.scenes.size()
        ? s.scenes.get(cursor).name : "");
    for (int i=0; i<6; ++i) {
      PluginBridge.writeLabel(out, base+410+i*8, deck.deckMark(s.bank, i));
      PluginBridge.writeLabel(out, base+460+i*8, deck.stripMark(s.bank, i));
    }
  }
}
