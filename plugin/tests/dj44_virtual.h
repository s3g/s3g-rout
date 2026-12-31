#pragma once
// Opt-in macOS host test. Create temporary CoreMIDI ports in the
// test process, then drive the plugin editor as a performer would.
#include "../dj44.h"
#include "editor_checks.h"
#include <CoreMIDI/CoreMIDI.h>
#include <array>
#include <atomic>
#include <memory>
inline void testDeck(NSView *panel) {
  MIDIClientRef client = 0;
  MIDIEndpointRef source = 0, dest = 0;
  assert(!MIDIClientCreate(CFSTR("ROUT surface smoke"), nullptr, nullptr,
                           &client));
  auto lamps = std::make_shared<std::array<std::atomic<int>, 256>>();
  auto create = [&] {
    for (auto &a : *lamps)
      a = -1;
    assert(!MIDISourceCreate(client, CFSTR("Virtual DJ44 keys"), &source));
    assert(!MIDIDestinationCreateWithBlock(
        client, CFSTR("Virtual DJ44 lamps"), &dest,
        ^(const MIDIPacketList *list, void *) {
          auto p = &list->packet[0];
          for (UInt32 j = 0; j < list->numPackets; j++) {
            for (int k = 0; k + 2 < p->length; k += 3) {
              auto bytes = p->data + k;
              if ((bytes[0] & 254) == 176 && bytes[1] < 128)
                (*lamps)[128 * (bytes[0] & 1) + bytes[1]] = bytes[2];
            }
            p = MIDIPacketNext(p);
          }
        }));
  };
  auto remove = [&] {
    MIDIEndpointDispose(source);
    MIDIEndpointDispose(dest);
  };
  auto transmit = [&](int deck, int cc, int value) {
    MIDIPacketList list{};
    Byte message[] = {Byte(176 + deck), Byte(cc), Byte(value)};
    assert(MIDIPacketListAdd(&list, sizeof list, MIDIPacketListInit(&list), 0,
                             3, message));
    assert(!MIDIReceived(source, &list));
  };
  auto wait = [&](int address, int value) {
    for (int i = 0; i < 18 && (*lamps)[address] != value; i++)
      settle(panel);
    if ((*lamps)[address] != value)
      fprintf(stderr, "CC %d: expected %d, got %d\n", address, value,
              (int)(*lamps)[address]);
    assert((*lamps)[address] == value);
  };
  create();
  settle(panel);
  tapPanel(panel, 1130, 26);
  tapPanel(panel, 1105, 283);
  tapPanel(panel, 102, 98);
  tapPanel(panel, 381, 98);
  capturePanel(panel, "deck-connected");
  wait(26, 2);
  // Attempt a second, independent port owner in the same host process.
  {
    desktop::Dj44Port other;
    other.toggle(desktop::Dj44Port::On);
    for (int i = 0; i < 12 && (other.options & desktop::Dj44Port::On); ++i)
      settle(panel);
    assert(!other.current() &&
           other.status().find("busy") != std::string::npos);
  }
  transmit(0, 80, 127);
  transmit(0, 80, 0);
  wait(26, 3);
  transmit(0, 22, 127);
  transmit(0, 22, 0);
  transmit(0, 22, 64);
  wait(88, 64);
  wait(22, 64);
  transmit(1, 52, 127);
  transmit(1, 52, 0);
  wait(128 + 52, 127);
  tapPanel(panel, 645, 222);
  wait(26, 3);
  wait(128 + 26, 8);
  wait(27, 4);
  wait(128 + 27, 11);
  tapPanel(panel, 385, 222);
  wait(27, 3);
  wait(128 + 27, 8);
  capturePanel(panel, "deck-test");
  tapPanel(panel, 385, 222);
  tapPanel(panel, 702, 98); // Feedback off, controls remain active.
  transmit(1, 52, 127);
  transmit(1, 52, 0);
  settle(panel);
  assert((*lamps)[128 + 52] == 127);
  tapPanel(panel, 702, 98);
  wait(128 + 52, 0);
  tapPanel(panel, 722, 38);
  transmit(1, 92, 0);
  transmit(1, 92, 127);
  settle(panel);
  capturePanel(panel, "deck-submix");
  transmit(0, 12, 0);
  transmit(0, 12, 127);
  settle(panel);
  capturePanel(panel, "deck-eq");
  transmit(0, 50, 127);
  transmit(0, 50, 0);
  wait(50, 127);
  transmit(0, 12, 0);
  transmit(0, 12, 127);
  settle(panel);
  capturePanel(panel, "deck-sends");
  remove();
  for (int j = 0; j < 7; ++j)
    settle(panel);
  create();
  wait(50, 127);
  tapPanel(panel, 1130, 26);
  tapPanel(panel, 1105, 283);
  capturePanel(panel, "deck-reconnected");
  // VST3 exercises explicit release. CLAP closes with DJ44 still enabled.
  if (!getenv("ROUT_DJ44_CLOSE_ACTIVE"))
    tapPanel(panel, 101, 98);
  remove();
  MIDIClientDispose(client);
  puts("Virtual DJ44 pickup, feedback, LCD scales, ownership and reconnect "
       "passed.");
}
