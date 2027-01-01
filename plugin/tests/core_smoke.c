#ifdef _WIN32
#include "routcore.h"
#else
#include "libroutcore.h"
#endif
#include <assert.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
static void ok(graal_isolatethread_t *t, int r) {
  if (r < 0) {
    char e[512];
    rout_error(t, e, sizeof(e));
    fprintf(stderr, "ROUT: %s\n", e);
    exit(1);
  }
}
int main(int argc, char **argv) {
  assert(argc == 5);
  graal_isolatethread_t *t = NULL;
  graal_isolate_t *isolate = NULL;
  assert(graal_create_isolate(NULL, &isolate, &t) == 0);
  ok(t, rout_init(t, 48000, argv[1], argv[2]));
  static float view[132128];
  float out[256];
  ok(t, rout_view(t, view, 131072));
  assert(view[6] == 6 && view[49152] > 49153 && view[8192] == 0);
  ok(t, rout_command(t, 49, 0, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[20003] > 3 && view[20004] >= 3 && view[20100] == 'F');
  ok(t, rout_command(t, 52, 1, 0, 0));
  ok(t, rout_command(t, 53, 0, 0, 0));
  ok(t, rout_command(t, 3, 0, .18f, .74f));
  for (int i = 0; i < 60; i++)
    ok(t, rout_render(t, 128, out));
  ok(t, rout_command(t, 5, 0, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[8256 + 74] == 0 && view[19] == 0);
  ok(t, rout_command(t, 40, 0, 0, 0));
  ok(t, rout_command(t, 3, 0, .18f, .74f));
  double energy = 0;
  for (int i = 0; i < 160; i++) {
    if (i == 64)
      ok(t, rout_command(t, 4, 0, .82f, .76f));
    if (i == 120)
      ok(t, rout_command(t, 5, 0, 0, 0));
    ok(t, rout_render(t, 128, out));
    for (int j = 0; j < 256; j++) {
      assert(isfinite(out[j]));
      energy += out[j] * out[j];
    }
  }
  ok(t, rout_view(t, view, 131072));
  assert(energy > .001 && view[20] >= 2);
  // Direct surface traffic is separate from DAW notes / learned CCs.
  enum { DJ = 131072, CONNECTED = 1, FOLLOW = 2, FEEDBACK = 4 };
  int packet[261] = {0};
  const int flags = CONNECTED | FOLLOW | FEEDBACK;
  int bytes = rout_dj44(t, flags, 0, packet);
  assert(bytes >= 28 && bytes <= 256);
  assert(rout_dj44(t, flags, 0, packet) == 0);
  // Cross the current value to pick up the physical fader.
  packet[0] = (128 + 92) * 128;
  packet[1] = packet[0] + 127;
  bytes = rout_dj44(t, flags, 2, packet);
  assert(bytes >= 0 && (packet[0] & 8) && packet[4] == 100);
  ok(t, rout_view(t, view, 132096));
  assert(view[DJ] && view[DJ+2] == 5 && view[8103] == 100);
  assert(view[DJ+410] == 'L' && view[DJ+460] == 'L');
  packet[0] = 80*128+127;
  packet[1] = 80*128;
  packet[2] = 25*128+1;
  ok(t, rout_dj44(t, flags, 3, packet));
  ok(t, rout_view(t, view, 132096));
  assert(view[DJ+418]=='L' && view[DJ+468]=='L' && view[DJ+2]==1);
  packet[0] = 12*128;
  packet[1] = 12*128+127;
  ok(t, rout_dj44(t, flags, 2, packet));
  ok(t, rout_view(t, view, 132096));
  assert(view[DJ+2]==2 && view[8256+160+124]==12);
  packet[0] = 50*128+127;
  packet[1] = 50*128;
  packet[2] = 12*128;
  packet[3] = 12*128+127;
  ok(t, rout_dj44(t, flags, 4, packet));
  ok(t, rout_view(t, view, 132096));
  assert(view[DJ+2]==3 && view[8256+160+118]==100);
  packet[0] = 52*128+127;
  packet[1] = 52*128;
  assert(rout_dj44(t,CONNECTED,2,packet)==0);
  ok(t, rout_view(t, view, 132096));
  assert(view[40808]);
  packet[0] = 52*128+127;
  packet[1] = 52*128;
  assert(rout_dj44(t,flags,2,packet)>=28);
  ok(t,rout_dj44(t,0,0,packet));
  ok(t,rout_view(t,view,132096));
  assert(!view[DJ] && !view[40808]);
  puts("DJ44 focus, pickup, EQ, sends, submix mutes and feedback refresh passed.");
  // Record a live group loop. EXIT keeps its size, RESTART reactivates
  // it, and moving its only bank away detaches the captured paths.
  assert(!view[8118] && !view[8213] && !view[8214]);
  ok(t, rout_command(t, 23, 0, 0, 0));
  ok(t, rout_command(t, 24, 0, 0, 0));
  ok(t, rout_command(t, 22, 3, 25, 0));
  ok(t, rout_command(t, 45, 0, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[8213] == 2 && view[8211] == 1 && !view[8218]);
  assert(view[8118] && view[8103] == 25);
  for (int i = 0; i < 75; i++)
    ok(t, rout_render(t, 128, out));
  // A loop started in Rings can be closed from the hardware.
  packet[0] = 46*128+127;
  packet[1] = 46*128;
  ok(t, rout_dj44(t, flags, 2, packet));
  ok(t, rout_dj44(t, 0, 0, packet));
  ok(t, rout_view(t, view, 131072));
  assert(view[8211] == 2 && view[8218] == 200 && !view[8220]);
  ok(t, rout_command(t, 45, 2, 0, 0));
  ok(t, rout_command(t, 45, 1, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[8211] == 1 && view[8218] == 100 && view[8220] == 1);
  ok(t, rout_command(t, 45, 3, 0, 0));
  ok(t, rout_command(t, 45, 4, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[8211] == 2 && view[8218] == 200 && !view[8220]);
  ok(t, rout_command(t, 23, 0, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(!view[8211] && !view[8218] && !view[8213] && view[8214] == 2);
  ok(t, rout_command(t, 23, 0, 0, 0));
  ok(t, rout_command(t, 24, 0, 0, 0));
  ok(t, rout_command(t, 22, 3, 50, 0));
  puts("Rings capture, subdivision, exit, restart and reassignment passed.");
  ok(t, rout_command(t, 128, 0, 0, 0));
  ok(t, rout_command(t, 2, 1, 0, 0));
  ok(t, rout_command(t, 128, 1, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[40900] == 1 && view[220] >= 2);
  ok(t, rout_command(t, 2, 0, 0, 0));
  ok(t, rout_command(t, 128, 4, 0, 0));
  ok(t, rout_command(t, 1, 3, 0, 0));
  ok(t, rout_command(t, 128, 5, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[40900] == 3 && view[2] == 0 && view[220] >= 2);
  // Click two recorded traces. A normal drag changes the permanent pose,
  // then a second shape/translation gesture goes into the shared automation.
  ok(t, rout_command(t, 1, 0, 0, 0));
  ok(t, rout_command(t, 46, 1, 0, 0));
  ok(t, rout_command(t, 47, 0, 0, 0));
  ok(t, rout_command(t, 47, 1, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[8224] == 2 && view[8231] == 0 && view[8232] == 1);
  ok(t, rout_command(t, 170, 0, .2, .2));
  ok(t, rout_command(t, 170, 2, .3, .3));
  ok(t, rout_command(t, 170, 4, .35, .35));
  ok(t, rout_command(t, 170, 1, .35, .35));
  ok(t, rout_command(t, 175, 0, .6, 0));
  ok(t, rout_command(t, 43, 0, 0, 0)); // PATH -> CONTROLS keeps Capture armed
  ok(t, rout_view(t, view, 131072));
  assert(view[8192] && view[8193]);
  ok(t, rout_command(t, 170, 0, .5, .5));
  for (int i = 0; i < 75; ++i) {
    ok(t, rout_render(t, 128, out));
    ok(t, rout_command(t, 170, i < 40 ? 2 : 4, .5 + i*.002, .5 - i*.001));
  }
  ok(t, rout_command(t, 170, 1, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[8225] == 200 && view[8228] && !view[8227]);
  assert(view[19798] < 0 && view[19847] < 0 && view[19896] > 0 && view[19945] < 0);
  assert(fabsf(view[8233] - .6f) < .001);
  ok(t, rout_command(t, 172, 1, 0, 0)); // clear, undo and redo motion
  ok(t, rout_view(t, view, 131072));
  assert(!view[8225]);
  ok(t, rout_command(t, 66, 0, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[8225] == 200);
  ok(t, rout_command(t, 66, 1, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(!view[8225]);
  ok(t, rout_command(t, 66, 0, 0, 0));
  ok(t, rout_command(t, 173, 0, .75, 0));
  ok(t, rout_command(t, 172, 2, 0, 0));
  ok(t, rout_command(t, 40, 0, 0, 0));
  ok(t, rout_command(t, 43, 0, 0, 0));
  ok(t, rout_command(t, 46, 0, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[8229] == 2 && view[8230] == 1);
  puts("Group XY, scale, angle, blend, capture, undo and transport passed.");
  // Edit the independent CC routing on bank H and round-trip it with the scene.
  ok(t, rout_command(t, 1, 7, 0, 0));
  ok(t, rout_command(t, 131, 2, 0, 0));
  ok(t, rout_command(t, 132, 0, 0, 0));
  ok(t, rout_command(t, 133, 0, 0, 0));
  ok(t, rout_command(t, 134, 22, 3, 0));
  ok(t, rout_command(t, 135, 0, 0, 0));
  ok(t, rout_command(t, 136, 0, 0, 0));
  ok(t, rout_command(t, 137, 0, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[42002] == 2 && view[42000] == 0 && view[42001] == 1 &&
         view[42032] == 3 && view[42040] == 0);

  // An internal X -> bank A level route and an independent learned CC.
  ok(t, rout_command(t, 151, 7, 0, 0));
  ok(t, rout_command(t, 154, 0, 0, 0));
  ok(t, rout_command(t, 154, 1, 0, 0));
  ok(t, rout_command(t, 155, 0, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[42209] == 1 && view[42302] == 1 && view[42305] == 50);
  ok(t, rout_command(t, 151, -1, 0, 0));
  ok(t, rout_command(t, 152, 1, 0, 0));
  ok(t, rout_command(t, 150, 128 + 92, 44, 0));
  ok(t, rout_command(t, 154, 1, 490, 0)); // crossfade
  ok(t, rout_command(t, 155, 0, 0, 0));
  ok(t, rout_command(t, 150, 128 + 92, 127, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[42201] == 0 && view[42209] == 1 && view[42300] == 220 &&
         view[8103] == 100);
  ok(t, rout_command(t, 1, 0, 0, 0));
  ok(t, rout_command(t, 153, -1, 0, 0));
  ok(t, rout_command(t, 152, 1, 0, 0));
  ok(t, rout_command(t, 150, 13, 20, 0));
  ok(t, rout_command(t, 154, 1, 1, 0)); // N1 pan
  ok(t, rout_command(t, 155, 0, 0, 0));
  ok(t, rout_command(t, 150, 13, 100, 0));
  ok(t, rout_render(t, 128, out));
  ok(t, rout_view(t, view, 131072));
  assert(view[42209] == 2 && fabsf(view[44001] - 100.f / 127) < .001);
  ok(t, rout_project(t, 1, argv[3]));
  ok(t, rout_command(t, 8, 0, 0, 0));
  ok(t, rout_project(t, 0, argv[3]));
  ok(t, rout_view(t, view, 131072));
  assert(view[20] >= 2 && view[220] >= 2);
  assert(view[8225] == 200 && view[8229] == 2 && view[8230] == 1 &&
         fabsf(view[8233] - .6f) < .001);
  ok(t, rout_command(t, 171, 0, 0, 0));
  assert(view[42209] == 2 && view[42300] == 220 && view[42306] == 13);
  ok(t, rout_command(t, 150, 220, 0, 0));
  ok(t, rout_command(t, 151, 7, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[8103] == 0 && view[42209] == 1 && view[42305] == 50);
  ok(t, rout_command(t, 153, 0, 0, 0));
  ok(t, rout_command(t, 156, 0, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[42209] == 0);
  puts("MIDI Learn and internal route editing, control response and restore "
       "passed.");
  assert(view[42000] == 0 && view[42001] == 1 && view[42032] == 3 &&
         view[42040] == 0);
  ok(t, rout_command(t, 1, 3, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[2] == 0 && view[220] >= 2);
  ok(t, rout_command(t, 1, 0, 0, 0));
  ok(t, rout_view(t, view, 131072));
  printf("Thor path, audio and project restore passed. Energy %.3f, path "
         "vertices %.0f\n",
         energy, view[20]);
  // Round-trip an independently assigned sample and a saved scene alongside the
  // path.
  ok(t, rout_command(t, 1, 1, 0, 0));
  ok(t, rout_command(t, 9, 1, 0, 0));
  ok(t, rout_project(t, 3, argv[4]));
  ok(t, rout_view(t, view, 131072));
  assert(view[44100] == 0 && view[44101] == 1);
  ok(t, rout_project(t, 2, argv[4]));
  ok(t, rout_view(t, view, 131072));
  assert(view[44100] == 1);
  ok(t, rout_command(t, 157, 0, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[44100] == 0 && view[44101] == 1);
  ok(t, rout_project(t, 14, "Test preset"));
  ok(t, rout_command(t, 159, 0, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[44102] > 0);
  ok(t, rout_command(t, 161, 0, 0, 0));
  ok(t, rout_command(t, 120, 9, 0, 0));
  ok(t, rout_command(t, 54, 0, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[41000] == 1 && view[41100] >= 5);
  ok(t, rout_command(t, 80, 1, 0, 0));
  ok(t, rout_command(t, 121, 0, 0, 0));
  ok(t, rout_command(t, 120, 16, 0, 0));
  ok(t, rout_command(t, 122, 18, 8, 0));
  ok(t, rout_command(t, 122, 8, 0, 0));
  ok(t, rout_command(t, 122, 6, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[40308] == 1 && view[40300] == 1 && view[40301] == 8 &&
         view[49152] > 55000);
  ok(t, rout_command(t, 122, 15, 0, 0));
  ok(t, rout_command(t, 120, 9, 0, 0));
  ok(t, rout_command(t, 54, 4, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[9900] >= 5 && view[9901] == 4);
  ok(t, rout_command(t, 54, 0, 0, 0));
  ok(t, rout_command(t, 20, 0, 0, 0));
  ok(t, rout_project(t, 1, argv[3]));
  ok(t, rout_project(t, 0, argv[3]));
  ok(t, rout_view(t, view, 131072));
  assert(view[0] == 1 && view[2] == 1 && view[7] == 1);
  ok(t, rout_command(t, 121, 0, 0, 0));
  ok(t, rout_command(t, 120, 16, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[40301] == 8);
  ok(t, rout_command(t, 120, 9, 0, 0));
  ok(t, rout_command(t, 15, 36, .8f, 0));
  double sample = 0;
  for (int i = 0; i < 60; i++) {
    ok(t, rout_render(t, 128, out));
    for (int k = 0; k < 256; k++)
      sample += out[k] * out[k];
  }
  assert(sample > .001);
  ok(t, rout_command(t, 82, 0, 0, 0));
  ok(t, rout_project(t, 13, "Renamed scene"));
  ok(t, rout_project(t, 12, "Duplicated scene"));
  ok(t, rout_view(t, view, 131072));
  assert(view[7] == 2);
  ok(t, rout_command(t, 112, 0, 0, 0));
  ok(t, rout_command(t, 113, 0, 0, 0));
  ok(t, rout_command(t, 114, 0, 0, 0));
  ok(t, rout_command(t, 141, 0, 3, 0));
  ok(t, rout_command(t, 142, 0, 33, 0));
  ok(t, rout_command(t, 143, 1, 2, 0));
  ok(t, rout_command(t, 140, 0, 1, 0));
  ok(t, rout_project(t, 15, "Chain test"));
  ok(t, rout_command(t, 111, 0, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[32200] == 1 && view[32201] == 2 && view[32202] == 0);
  assert(view[32360 + 80 + 76] == 3 && view[32360 + 80 + 77] == 33 &&
         view[32800 + 8 + 1] == 2);

  ok(t, rout_command(t, 129, (int)view[8], 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[7] == 1 && view[8] < 0);
  ok(t, rout_command(t, 1, 2, 0, 0));
  ok(t, rout_command(t, 9, 2, 0, 0));
  ok(t, rout_command(t, 17, 1, 0, 0));
  ok(t, rout_command(t, 25, 0, 0, 0));
  ok(t, rout_command(t, 25, 0, 0, 0)); // BOTH
  ok(t, rout_command(t, 15, 48, .9f, 0));
  double synth = 0;
  int msg[1024], on = 0, off = 0;
  for (int i = 0; i < 140; i++) {
    if (i == 75)
      ok(t, rout_command(t, 16, 48, 0, 0));
    ok(t, rout_render(t, 128, out));
    for (int k = 0; k < 256; k++) {
      assert(isfinite(out[k]));
      synth += out[k] * out[k];
    }
    int n = rout_midi(t, msg, 1024);
    for (int k = 0; k < n; k++)
      if (((msg[k] >> 8) & 127) == 48) {
        on |= (msg[k] & 255) == 0x94;
        off |= (msg[k] & 255) == 0x84;
      }
  }
  assert(synth > .001 && on && off);
  printf("Embedded WAV, named scene, SYNTH bank and MIDI Note On/Off on "
         "channel 5 passed.\n");
  ok(t, rout_command(t, 84, 4, 0, 0));
  ok(t, rout_command(t, 85, 0, .7, 0));
  ok(t, rout_command(t, 86, 2, 0, 0));
  ok(t, rout_command(t, 158, 0, 0, 0));
  ok(t, rout_command(t, 164, 0, .7, 0));
  ok(t, rout_command(t, 120, 28, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[18120] == 2 && view[18128] == 1 && view[8216] == 4 &&
         fabsf(view[36148] - .7f) < .001f);
  assert(view[44030] > 20 && view[49152] > 49200);
  char statefile[4096];
  snprintf(statefile, sizeof statefile, "%s/test-daw-state.zip", argv[2]);
  assert(!view[8222] && !view[8223]);
  ok(t, rout_command(t, 10, 114, 0, 0));
  ok(t, rout_command(t, 29, 1, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[4] == 114 && view[8222] && !view[8223]); // waiting
  ok(t, rout_command(t, 13, 137625, 0, 0));
  ok(t, rout_command(t, 10, 177, 0, 0)); // locked
  ok(t, rout_view(t, view, 131072));
  assert(view[4] == 137.625 && view[8223] == 137.625);
  ok(t, rout_project(t, 4, statefile));
  ok(t, rout_command(t, 29, 0, 0, 0));
  ok(t, rout_command(t, 13, 98750, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[4] == 114 && !view[8222] && view[8223] == 98.75);
  ok(t, rout_command(t, 10, 166, 0, 0));
  ok(t, rout_command(t, 164, 0, 0, 0));
  ok(t, rout_project(t, 0, statefile));
  ok(t, rout_view(t, view, 131072));
  assert(view[44030] > 20 && view[18128] == 1);
  assert(view[8222] && view[4] == 98.75); // fresh host, saved source
  ok(t, rout_project(t, 1, statefile));
  ok(t, rout_command(t, 29, 0, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[4] == 114);
  ok(t, rout_command(t, 10, 177, 0, 0));
  ok(t, rout_project(t, 0, statefile));
  ok(t, rout_view(t, view, 131072));
  assert(!view[8222] && view[4] == 114);
  ok(t, rout_command(t, 29, 1, 0, 0));
  ok(t, rout_command(t, 19, 1, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[8222] && view[4] == 98.75);
  ok(t, rout_command(t, 29, 0, 0, 0));
  puts("Tempo source, manual fallback, scene recall and portable BPM passed.");
  puts("Node and bank WAV, presets, insert bypass, Ensemble, high pass and "
       "host preferences passed.");
  // Exercise the UI model for every non-WAV family, including engines
  // with one fixed category and multiple pages of conditional controls.
  ok(t, rout_command(t, 1, 5, 0, 0));
  for (int pass = 0; pass < 2; pass++) {
    ok(t, rout_command(t, 9, pass ? 2 : 0, 0, 0));
    ok(t, rout_command(t, 49, 0, 0, 0));
    ok(t, rout_view(t, view, 131072));
    int families = (int)view[20005], loaded = 0;
    for (int f = 0; f < families; f++) {
      ok(t, rout_command(t, 50, f, 0, 0));
      ok(t, rout_view(t, view, 131072));
      for (int category = 0; view[20004] < 1 && category < (pass ? 3 : 7);
           category++) {
        ok(t, rout_command(t, 51, category, 0, 0));
        ok(t, rout_view(t, view, 131072));
      }
      assert(view[20004] > 0);
      int medium = view[20007] == 2;
      if (!view[20006])
        assert(view[20002] == 0);
      ok(t, rout_command(t, medium ? 166 : 53, 0, 0, 0));
      ok(t, rout_view(t, view, 131072));
      assert(view[20006] == 1);
      if (medium) {
        assert(view[44035] && view[44036]);
        ok(t, rout_command(t, 165, 0, 0, 0));
        ok(t, rout_view(t, view, 131072));
        assert(!view[44036]);
      }
      for (int tab = 0; tab < (medium ? 1 : 3); tab++) {
        ok(t, rout_command(t, 54, tab, 0, 0));
        ok(t, rout_view(t, view, 131072));
        assert(view[9900] > 0 && view[9901] == tab);
        if (tab == 0 && view[44034])
          for (int j = 0; j < 8; j++) {
            ok(t, rout_command(t, 55, 1, 0, 0));
            ok(t, rout_view(t, view, 131072));
            assert(view[9900] > 0 && view[9980]);
          }
      }
      loaded++;
    }
    printf(
        "%d %s engine families with presets, tabs and paged controls passed.\n",
        loaded, pass ? "synth" : "percussion");
  }
  ok(t, rout_command(t, 54, 1, 0, 0));
  ok(t, rout_command(t, 86, 2, 0, 0));
  ok(t, rout_command(t, 63, 0, 0, 0));
  ok(t, rout_command(t, 56, 0, .62f, 0));
  ok(t, rout_command(t, 87, 0, .72f, 0));
  for (int i = 0; i < 32; i++)
    ok(t, rout_render(t, 128, out));
  ok(t, rout_command(t, 63, 0, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[44050] && view[44090] && view[8202]);
  ok(t, rout_command(t, 62, 0, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(!view[44050] && !view[44090]);
  puts("Playing and stopping a Control Clip updated both automation "
       "indicators.");
  rout_close(t);
  ok(t, rout_init(t, 48000, argv[1], argv[2]));
  float buses[256 * 18];
  ok(t, rout_command(t, 15, 36, .9f, 0));
  ok(t, rout_render_buses(t, 256, buses));
  for (int i = 0; i < 256; i++)
    for (int ch = 2; ch < 18; ch++)
      assert(buses[18 * i + ch] == 0);
  ok(t, rout_command(t, 1, 1, 0, 0));
  ok(t, rout_command(t, 9, 2, 0, 0));
  ok(t, rout_command(t, 15, 60, .9f, 0));
  ok(t, rout_command(t, 1, 7, 0, 0));
  ok(t, rout_command(t, 9, 0, 0, 0));
  ok(t, rout_command(t, 15, 39, .9f, 0));
  ok(t, rout_command(t, 97, 0, 0, 0));
  ok(t, rout_command(t, 24, 0, 0, 0));
  ok(t, rout_command(t, 22, 3, 50, 0));
  ok(t, rout_command(t, 30, 1, 0, 0));
  double power[9] = {0};
  for (int j = 0; j < 24; j++) {
    ok(t, rout_render_buses(t, 256, buses));
    for (int k = 0; k < 256 * 18; k++) {
      assert(isfinite(buses[k]));
      power[(k % 18) / 2] += buses[k] * buses[k];
    }
  }
  assert(power[0] > .001 && power[1] > .001 && power[2] > .001 && power[8] > .001);
  for (int bus = 3; bus < 8; bus++) assert(power[bus] == 0);
  ok(t, rout_command(t, 1, 0, 0, 0));
  ok(t, rout_command(t, 15, 36, 1, 0));
  ok(t, rout_command(t, 22, 3, 100, 0)); // Fade out M1 (A–D).
  ok(t, rout_render_buses(t, 256, buses)); // 5 ms gain ramp at 48 kHz
  for (int j = 0; j < 12; j++) {
    ok(t, rout_render_buses(t, 256, buses));
    for (int i = 0; i < 256; i++)
      for (int ch = 2; ch < 6; ch++)
        assert(fabs(buses[18 * i + ch]) < .000001);
  }
  ok(t, rout_command(t, 22, 3, 50, 0));
  ok(t, rout_command(t, 126, 9, 0, 0)); // Mute M2 (E–H) independently.
  ok(t, rout_render_buses(t, 256, buses));
  ok(t, rout_command(t, 15, 36, 1, 0));
  ok(t, rout_command(t, 1, 7, 0, 0));
  ok(t, rout_command(t, 15, 39, 1, 0));
  double aPower = 0, hPower = 0;
  for (int j = 0; j < 16; j++) {
    ok(t, rout_render_buses(t, 256, buses));
    for (int i = 0; i < 256; i++) {
      aPower += fabs(buses[18 * i + 2]) + fabs(buses[18 * i + 3]);
      assert(buses[18 * i + 16] == 0 && buses[18 * i + 17] == 0);
    }
  }
  assert(aPower > .001);
  ok(t, rout_command(t, 126, 9, 0, 0)); // The same bank returns when unmuted.
  ok(t, rout_command(t, 15, 39, 1, 0));
  for (int j = 0; j < 16; j++) {
    ok(t, rout_render_buses(t, 256, buses));
    for (int i = 0; i < 256; i++)
      hPower += fabs(buses[18 * i + 16]) + fabs(buses[18 * i + 17]);
  }
  assert(hPower > .001);
  ok(t, rout_project(t, 4, statefile));
  ok(t, rout_command(t, 30, 0, 0, 0));
  ok(t, rout_project(t, 0, statefile));
  ok(t, rout_view(t, view, 131072));
  assert(view[8234] == 1);
  // Main trim must never turn down the bank tracks.
  ok(t, rout_command(t, 11, 0, 0, 0));
  for (int j = 0; j < 32; j++) ok(t, rout_render_buses(t, 256, buses));
  ok(t, rout_command(t, 1, 0, 0, 0));
  ok(t, rout_command(t, 15, 36, 1, 0));
  aPower = 0;
  for (int j = 0; j < 16; j++) {
    ok(t, rout_render_buses(t, 256, buses));
    for (int i = 0; i < 256; i++) {
      assert(fabs(buses[18 * i]) + fabs(buses[18 * i + 1]) < .000001);
      aPower += fabs(buses[18 * i + 2]) + fabs(buses[18 * i + 3]);
    }
  }
  assert(aPower > .001);
  puts("Main, A PERC, B SYNTH, H PERC, inactive banks, crossfade, mute, recall and Main trim passed.");
  rout_close(t);
  // No render calls while recording. DAWs can suspend the whole processor
  // while stopped, or reset it in the middle of a mouse gesture.
  ok(t, rout_init(t, 48000, argv[1], argv[2]));
  ok(t, rout_command(t, 40, 0, 0, 0));
  ok(t, rout_gesture(t, 3, 0, .18f, .74f, 1000, -1));
  ok(t, rout_gesture(t, 4, 0, .19f, .73f, 1100, -1));
  ok(t, rout_view(t, view, 131072));
  assert(view[8192] && view[8240] == 2 && view[8236] > .8f);
  ok(t, rout_gesture(t, 4, 0, .5f, .75f, 1150, -1));
  ok(t, rout_view(t, view, 131072));
  assert(view[8236] < .6f);
  ok(t, rout_gesture(t, 5, 0, .86f, .72f, 1600, -1));
  ok(t, rout_view(t, view, 131072));
  assert(view[8256 + 74] == 600 && view[19] && view[20] >= 3);
  assert(fabs(view[21] - .18) < .001 && fabs(view[21 + 2 * ((int)view[20] - 1)] - .86) < .001);
  ok(t, rout_command(t, 12, 0, 0, 0));
  ok(t, rout_gesture(t, 3, 0, .18f, .74f, 2000, .25f));
  ok(t, rout_command(t, 14, 0, 0, 0));
  ok(t, rout_command(t, 12, 0, 0, 0));
  ok(t, rout_gesture(t, 4, 0, .5f, .74f, 2200, .91f));
  ok(t, rout_gesture(t, 5, 0, .86f, .74f, 2400, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[8240] == 3 && !view[19] && view[219] && view[8256 + 160 + 74] == 400);
  assert(fabs(view[8236] - .91f) < .001);
  ok(t, rout_command(t, 14, 0, 0, 0));
  energy = 0;
  for (int j = 0; j < 480; j++) {
    ok(t, rout_render(t, 128, out));
    if (j > 300)
      for (int i = 0; i < 256; ++i) energy += fabs(out[i]);
  }
  assert(energy > .001);
  ok(t, rout_command(t, 12, 1, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[19] && view[219]);
  ok(t, rout_command(t, 32, 1, 0, 0));
  ok(t, rout_gesture(t, 3, 0, .4f, .6f, 3000, .05f));
  ok(t, rout_gesture(t, 5, 0, .8f, .5f, 3079, -1));
  ok(t, rout_view(t, view, 131072));
  assert(view[8239] == 2 && view[8256 + 320 + 74] == 0 && view[8236] == .65f);
  ok(t, rout_gesture(t, 3, 0, .4f, .6f, 3200, -1));
  ok(t, rout_gesture(t, 31, 0, .5f, .6f, 3450, -1));
  ok(t, rout_command(t, 2, 0, 0, 0));
  ok(t, rout_command(t, 43, 0, 0, 0));
  for (int turn = 0; turn < 2; ++turn) {
    ok(t, rout_gesture(t, 3, turn, .4f, .6f, 4000+500*turn, -1));
    ok(t, rout_gesture(t, 4, 0, .52f, .48f, 4200+500*turn, -1));
    ok(t, rout_view(t, view, 131072));
    assert(view[8192] && view[8193] && view[8246] && view[8240] == 2);
    ok(t, rout_gesture(t, 5, 0, .49f, .58f, 4300+500*turn, -1));
  }
  ok(t, rout_view(t, view, 131072));
  assert(view[8256 + 74] == 600 && !view[419]);
  puts("Parked input clock, last point, pen, motion, cancel, short take, controls and host Stop/Start passed.");
  rout_close(t);
  ok(t, rout_init(t, 48000, argv[1], argv[2]));
  ok(t, rout_command(t, 9, 2, 0, 0));
  ok(t, rout_command(t, 76, 0, 0, 0));
  ok(t, rout_command(t, 40, 0, 0, 0));
  ok(t, rout_gesture(t, 3, 0, .28f, .6f, 5000, -1));
  ok(t, rout_gesture(t, 5, 0, .28f, .6f, 5190, -1));
  ok(t, rout_gesture(t, 3, 0, .7f, .3f, 5310, -1));
  ok(t, rout_gesture(t, 5, 0, .7f, .3f, 5440, -1));
  ok(t, rout_gesture(t, 40, 0, 0, 0, 5600, -1));
  ok(t, rout_view(t, view, 131072));
  assert(!view[8192] && view[8256 + 74] == 600 && view[19]);
  puts("SYNTH KEYS capture with host suspended passed.");
  // Snapshot must retain the playing path even when the performer pauses
  // immediately afterwards. DAW restore should hold it until Run or Play.
  ok(t, rout_project(t, 6, statefile));
  ok(t, rout_command(t, 6, 0, 0, 0));
  int wait;
  for (wait = 0; wait < 50000; ++wait) {
    int pending = rout_project(t, 7, "");
    ok(t, pending);
    if (!pending) break;
    ok(t, rout_render(t, 128, out));
  }
  assert(wait < 50000);
  ok(t, rout_project(t, 8, statefile));
  ok(t, rout_view(t, view, 131072));
  assert(!view[3] && !view[19] && !view[8248]);
  ok(t, rout_command(t, 6, 0, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[3] && view[19] && !view[8248]);
  ok(t, rout_command(t, 12, 1, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[3] && view[19] && view[8248]);
  ok(t, rout_command(t, 12, 0, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(!view[3] && !view[19] && !view[8248]);
  puts("Background snapshot, parked restore, local Run and host transport passed.");

  rout_close(t);
  ok(t, rout_init(t, 48000, argv[1], argv[2]));
  ok(t, rout_command(t, 20, 0, 0, 0));
  ok(t, rout_command(t, 20, 0, 0, 0));
  ok(t, rout_command(t, 180, 0, 1, 0)); // Program change
  ok(t, rout_command(t, 180, 1, 2, 0)); // Next bar
  ok(t, rout_command(t, 180, 2, 1, 0));
  ok(t, rout_command(t, 180, 3, 1, 0)); // One beat
  ok(t, rout_command(t, 180, 4, 1, 0)); // Return stems
  ok(t, rout_command(t, 180, 5, 11, 0)); // Macro 1 -> Delay return
  ok(t, rout_command(t, 13, 120000, 0, 0));
  ok(t, rout_command(t, 12, 1, 0, 0));
  ok(t, rout_command(t, 182, 1, 0, 0));
  ok(t, rout_command(t, 181, 0, 0, 0));
  ok(t, rout_command(t, 183, 1, 0, 0));
  ok(t, rout_view(t, view, 132128));
  assert(view[132117] == 1);
  ok(t, rout_command(t, 183, 3, 0, 0));
  ok(t, rout_view(t, view, 132128));
  assert(view[132117] == 0 && view[8] == 0);
  ok(t, rout_command(t, 61, 2, 0, 0));
  ok(t, rout_command(t, 62, 0, 0, 0));
  ok(t, rout_view(t, view, 132128));
  assert(view[132118] == 3 && !view[8202]);
  ok(t, rout_command(t, 183, 2, 0, 0));
  ok(t, rout_command(t, 120, 10, 0, 0));
  for(int i=0;i<45;i++) ok(t,rout_render(t,128,out));
  ok(t, rout_view(t, view, 132128));
  assert(!view[132118] && view[8202] && view[8200]==2 && fabs(view[38101]-.24)<.005);
  ok(t, rout_command(t, 184, 0, 83, 0));
  ok(t, rout_command(t, 84, 2, 0, 0));
  ok(t, rout_view(t, view, 132128));
  assert(view[132109]==83 && fabs(view[36148]-.83)<.005);
  char session[4096];
  snprintf(session, sizeof session,"%s/host-macros.zip", argv[2]);
  ok(t, rout_project(t,4,session));
  ok(t, rout_command(t,180,5,0,0));
  ok(t, rout_project(t,8,session));
  ok(t, rout_view(t, view,132128));
  assert(view[132101]==11 && view[132109]==83 && view[132100]);
  for (int k=2;k<=4;k++) ok(t,rout_command(t,58,k,1,0));
  ok(t,rout_command(t,15,36,1,0));
  double returns[3]={0};
  float wide[24*128];
  for(int n=0;n<500;n++) {
    ok(t,rout_render_outputs(t,128,wide,0,0));
    for(int i=0;i<128;i++)
      for(int c=0;c<6;c++) returns[c/2]+=fabs(wide[24*i+18+c]);
  }
  printf("Drum, delay and reverb energy %f %f %f\n",returns[0],returns[1],returns[2]);
  fflush(stdout);
  assert(returns[0]>0 && returns[1]>0 && returns[2]>0);
  ok(t, rout_command(t,180,4,0,0));
  ok(t,rout_render_outputs(t,128,wide,0,0));
  for(int i=0;i<128;i++)
    for(int c=0;c<6;c++) assert(wide[24*i+18+c]==0);
  puts("DAW bar queue, beat clock, macro, FX routing and state passed.");
  rout_close(t);
  // Two independent inputs, opposite directions and different contact lengths.
  ok(t, rout_init(t, 48000, argv[1], argv[2]));
  ok(t, rout_command(t, 40, 0, 0, 0));
  enum { A = 10 << 8, B = 3 << 8, C = 1 << 8 };
  ok(t, rout_gesture(t, 3, A, .1f, .7f, 100, .2f));
  ok(t, rout_gesture(t, 3, B, .9f, .7f, 125, .8f));
  ok(t, rout_gesture(t, 3, C, .5f, .8f, 150, .5f));
  ok(t, rout_gesture(t, 4, A, .51f, .7f, 270, .2f));
  ok(t, rout_gesture(t, 4, B, .49f, .7f, 270, .8f));
  ok(t, rout_gesture(t, 31, C, .4f, .7f, 300, -1));
  ok(t, rout_gesture(t, 5, A, .9f, .7f, 410, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[8235] && view[8241] == 2 && !view[8242]);
  assert(fabs(view[8236] - .8f) < .001);
  ok(t, rout_gesture(t, 5, B, .1f, .7f, 595, 0));
  ok(t, rout_view(t, view, 131072));
  assert(!view[8235] && view[8330] == 310 && view[8490] == 470 && !view[8650]);
  assert(fabs(view[8339] - .2f) < .001 && fabs(view[8499] - .8f) < .001);
  ok(t, rout_command(t, 66, 0, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(!view[8330] && !view[8490]);
  ok(t, rout_command(t, 66, 1, 0, 0));
  ok(t, rout_command(t, 42, 1, 0, 0));
  ok(t, rout_view(t, view, 131072));
  assert(view[8330] == 310 && view[8490] == 470);
  ok(t, rout_command(t, 44, A, .5f, 1.f - 39.f/434));
  ok(t, rout_command(t, 44, B, .5f, 1.f - 66.f/434));
  ok(t, rout_command(t, 44, A | 2, .74f, .486f));
  ok(t, rout_command(t, 44, B | 2, .30f, .486f));
  ok(t, rout_view(t, view, 131072));
  assert(fabs(view[8120] - .25f) < .02 && fabs(view[8121] - .75f) < .02);
  ok(t, rout_command(t, 44, A | 3, .74f, .486f));
  ok(t, rout_command(t, 44, B | 2, .5f, .12f));
  ok(t, rout_command(t, 44, B | 1, .5f, .12f));
  ok(t, rout_view(t, view, 131072));
  assert(fabs(view[8121] - .5f) < .02);
  ok(t, rout_command(t, 42, 0, 0, 0));
  ok(t, rout_command(t, 46, 1, 0, 0));
  ok(t, rout_command(t, 47, 0, 0, 0));
  ok(t, rout_command(t, 47, 1, 0, 0));
  ok(t, rout_command(t, 43, 0, 0, 0));
  ok(t, rout_gesture(t, 170, 0, 0, 0, 1200, -1));
  ok(t, rout_gesture(t, 170, 5, -.05f, .1f, 1300, -1));
  ok(t, rout_gesture(t, 170, 6, 1.4f, -.2f, 1300, -1));
  ok(t, rout_gesture(t, 170, 7, 0, 0, 1400, -1));
  ok(t, rout_gesture(t, 170, 5, -.02f, .02f, 1450, -1));
  ok(t, rout_gesture(t, 170, 1, 0, 0, 1500, -1));
  ok(t, rout_view(t, view, 131072));
  assert(view[8225] == 300 && view[19798] > .3f && view[19847] < -.19f);
  assert(view[19896] < -.04f && view[19945] > .09f);
  rout_close(t);
  puts("Concurrent paths, pressure, cancellation, undo, independent rings and group capture passed.");
  return graal_tear_down_isolate(t);
}
