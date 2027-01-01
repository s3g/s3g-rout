#pragma once
#import <Cocoa/Cocoa.h>
#import <QuartzCore/QuartzCore.h>
#include "direct_touch.h"
#include <cassert>
#include <cstdlib>
#include <functional>
#include <string>

inline void settle(NSView *panel) {
  [NSRunLoop.currentRunLoop
      runUntilDate:[NSDate dateWithTimeIntervalSinceNow:0.12]];
  [panel.subviews.lastObject setNeedsDisplay:YES];
  [panel.window displayIfNeeded];
  [panel.subviews.lastObject displayIfNeeded];
}
inline void pointerPanel(NSView *panel, double x, double y, NSEventType type, NSEventModifierFlags flags = 0, double at = -1) {
  NSView *view = panel.subviews.lastObject;
  assert(view);
  auto b = view.bounds.size;
  NSPoint local = NSMakePoint(
      x * b.width / 1317., (view.isFlipped ? y : 450. - y) * b.height / 450.);
  {
    auto event =
        [NSEvent mouseEventWithType:type
                           location:[view convertPoint:local toView:nil]
                      modifierFlags:flags
                          timestamp:(at < 0 ? NSProcessInfo.processInfo.systemUptime : at)
                       windowNumber:panel.window.windowNumber
                            context:nil
                        eventNumber:1
                         clickCount:1
                           pressure:1];
    if (type == NSEventTypeLeftMouseDown)
      [view mouseDown:event];
    else if (type == NSEventTypeLeftMouseDragged)
      [view mouseDragged:event];
    else
      [view mouseUp:event];
  }
}
inline void tapPanel(NSView *panel, double x, double y) {
  pointerPanel(panel, x, y, NSEventTypeLeftMouseDown);
  pointerPanel(panel, x, y, NSEventTypeLeftMouseUp);
  settle(panel);
}
inline NSData *capturePanel(NSView *panel, const char *name) {
  settle(panel);
  auto view = panel.subviews.lastObject;
  // Ask the attached VSTGUI layer to paint into a fresh bitmap. macOS may
  // reuse earlier window-server surfaces when the test host is occluded.
  CALayer *canvas = nil;
  for (CALayer *layer in view.layer.sublayers)
    if (layer.delegate == (id)view &&
        [layer.delegate respondsToSelector:@selector(drawLayer:inContext:)]) {
      canvas = layer;
      break;
    }
  assert(canvas);
  auto size = view.bounds.size;
  auto scale = canvas.contentsScale;
  auto color = CGColorSpaceCreateWithName(kCGColorSpaceSRGB);
  auto ctx = CGBitmapContextCreate(nullptr, lround(size.width * scale),
                                   lround(size.height * scale), 8, 0, color,
                                   kCGImageAlphaPremultipliedLast);
  assert(ctx);
  CGContextTranslateCTM(ctx, 0, size.height * scale);
  CGContextScaleCTM(ctx, scale, -scale);
  [view setNeedsDisplayInRect:view.bounds];
  [canvas.delegate drawLayer:canvas inContext:ctx];
  auto raster = CGBitmapContextCreateImage(ctx);
  auto rep = [[NSBitmapImageRep alloc] initWithCGImage:raster];
  CGImageRelease(raster);
  CGContextRelease(ctx);
  CGColorSpaceRelease(color);
  auto image = [rep representationUsingType:NSBitmapImageFileTypePNG
                                 properties:@{}];
  assert(image.length > 5000);
  if (auto dir = std::getenv("ROUT_EDITOR_CAPTURES")) {
    auto path = std::string(dir) + "/" + name + ".png";
    assert([image writeToFile:[NSString stringWithUTF8String:path.c_str()]
                   atomically:YES]);
  }
  return image;
}
inline void checkDirectTouch(NSView *panel) {
  settle(panel);
  directTouch(panel, 207, NSTouchPhaseBegan, 110, 200, 450);
  directTouch(panel, 39, NSTouchPhaseBegan, 710, 200, 450);
  directTouch(panel, 207, NSTouchPhaseMoved, 510, 200, 450);
  directTouch(panel, 39, NSTouchPhaseMoved, 310, 200, 450);
  auto *g = directTouch(panel, 207, NSTouchPhaseEnded, 625, 200, 450);
  assert(g.state == NSGestureRecognizerStateChanged);
  directTouch(panel, 39, NSTouchPhaseCancelled, 310, 200, 450);
  assert(g.state != NSGestureRecognizerStateChanged);
  settle(panel);
}
// Draw in the actual editor with no calls to process(), as a suspended DAW
// does. Undo the take before the remainder of the host test.
inline void checkParkedDrawing(NSView *panel) {
  [panel.window orderFront:nil];
  settle(panel);
  pointerPanel(panel, 113, 240, NSEventTypeLeftMouseDown, 0, 1.);
  pointerPanel(panel, 350, 300, NSEventTypeLeftMouseDragged, 0, 1.23);
  capturePanel(panel, "draw-live");
  pointerPanel(panel, 352, 308, NSEventTypeLeftMouseUp, 0, 1.25);
  tapPanel(panel, 861, 424);
  capturePanel(panel, "draw-armed");
  for (int i = 0; i < 110; ++i) {
    double u = i / 110.;
    pointerPanel(panel, 95 + 606 * u, 224 + 130 * sin(12 * u),
                 i ? NSEventTypeLeftMouseDragged : NSEventTypeLeftMouseDown,
                 0, 2. + u * 1.82);
  }
  capturePanel(panel, "draw-recording");
  pointerPanel(panel, 722, 171, NSEventTypeLeftMouseUp, 0, 3.82);
  settle(panel);
  capturePanel(panel, "draw-loop");
  tapPanel(panel, 1262, 72);
  settle(panel);
  capturePanel(panel, "transport-paused");
  tapPanel(panel, 1262, 72);
  settle(panel);
  tapPanel(panel, 861, 424);
  tapPanel(panel, 1028, 424);
  settle(panel);
}
inline void exerciseEditor(NSView *panel,
                           const std::function<void(double)> &hostTempo,
                           const std::function<void()> &testOutputs,
                           const std::function<void()> &runLoop = {}) {
  [panel.window orderFront:nil];
  settle(panel);
  auto field = capturePanel(panel, "field");
  auto show = [&](const char *key, int x, int y) {
    tapPanel(panel, x, y);
    capturePanel(panel, key);
  };
  show("lanes", 848, 26);
  show("lanes-xy", 1218, 225);
  show("groups", 923, 26);
  if (runLoop) {
    for (int i = 0; i < 3; ++i)
      tapPanel(panel, 847 + 81 * i, 127);
    auto gesture = [&](int x, int y, int dx, int dy, bool twist) {
      auto flags = twist ? NSEventModifierFlagShift : NSEventModifierFlags(0);
      pointerPanel(panel, x, y, NSEventTypeLeftMouseDown, flags, 50.);
      runLoop();
      pointerPanel(panel, x + dx, y + dy, NSEventTypeLeftMouseDragged, flags, 50.10);
      runLoop();
      pointerPanel(panel, x, y, NSEventTypeLeftMouseDragged, flags, 50.20);
      runLoop();
      pointerPanel(panel, x, y, NSEventTypeLeftMouseUp, flags, 50.30);
      settle(panel);
    };
    tapPanel(panel, 966, 420); // PATH -> CONTROLS
    tapPanel(panel, 860, 420); // CAPTURE
    gesture(360, 210, 40, 80, false);
    gesture(360, 210, 80, 30, true);
    tapPanel(panel, 860, 420);
    tapPanel(panel, 966, 420);
    capturePanel(panel, "groups-motion");
    show("groups-blend", 1180, 229);
    tapPanel(panel, 1140, 318);
    tapPanel(panel, 1180, 229);
    tapPanel(panel, 1256, 229); // unassign
  }
  show("create", 982, 26);
  show("scenes", 1056, 26);
  show("setup", 1130, 26);
  show("files", 850, 224);
  tapPanel(panel, 850, 224);
  show("dj44", 1105, 283);
  show("dj44-scales", 399, 222);
  tapPanel(panel, 399, 222);
  tapPanel(panel, 710, 38);
  show("settings", 975, 224);
  show("daw", 625, 106);
  tapPanel(panel, 63, 110);
  tapPanel(panel, 232, 110);
  tapPanel(panel, 67, 372);
  show("daw-macro", 67, 258);
  tapPanel(panel, 63, 110);
  tapPanel(panel, 232, 110);
  tapPanel(panel, 232, 110);
  auto pressKey = [&](NSString *key, unsigned short code, const char *shot) {
        NSView *child = panel.subviews.lastObject;
        // Model the editor becoming key inside a host without foregrounding this test window.
        [child.window makeFirstResponder:child];
        [[NSNotificationCenter defaultCenter] postNotificationName:NSWindowDidBecomeKeyNotification
                                                            object:child.window];
        NSEvent *event = [NSEvent keyEventWithType:NSEventTypeKeyDown location:NSZeroPoint
            modifierFlags:0 timestamp:0 windowNumber:panel.window.windowNumber context:nil
            characters:key charactersIgnoringModifiers:key isARepeat:NO keyCode:code];
        [child keyDown:event];
        capturePanel(panel, shot);
    };
  pressKey(@"k",40,"keyboard");
  pressKey(@"g",5,"key-submix");
  pressKey(@"a",0,"key-banks"); // Return Mix All to Banks for the pointer test.
  pressKey(@"t",17,"key-tempo");
  pressKey(@"j",38,"key-dj44");
  pressKey(@"s",1,"key-sends");
  pressKey(@"u",32,"key-setup");
  show("output", 1110, 224);
  show("outputs-banks", 605, 288);
  testOutputs();
  tapPanel(panel, 117, 288);
  show("output-routing", 550, 88);
  show("output-channel", 696, 135);
  tapPanel(panel, 624, 404);
  tapPanel(panel, 190, 88);
  show("midi-learn", 979, 283);
  show("midi-add", 95, 88);
  show("midi-target", 401, 178);
  show("midi-target-mix", 744, 91);
  show("midi-learn-fader", 490, 241);
  tapPanel(panel, 187, 303);
  show("bank", 1260, 25);
  tapPanel(panel, 1205, 25);
  tapPanel(panel, 1060, 75);
  auto rings = capturePanel(panel, "rings");
  assert(![rings isEqual:field]);
  if (runLoop) {
    tapPanel(panel, 1260, 27);
    tapPanel(panel, 1240, 332);
    tapPanel(panel, 595, 85);
    tapPanel(panel, 480, 88);  // SPLIT 4+4
    tapPanel(panel, 660, 88);  // XFADE ON
    tapPanel(panel, 217, 410); // 25%
    tapPanel(panel, 136, 85);  // restore BANKS tab
    tapPanel(panel, 1202, 26);
    tapPanel(panel, 1060, 75);
    show("rings-marked", 57, 124);
    runLoop();
    settle(panel); // let the offline worker finish the queued audio
    show("rings-loop", 57, 168);
    show("rings-half", 57, 212);
    show("rings-exit", 57, 168);
    tapPanel(panel, 57, 299); // RESTART
    tapPanel(panel, 57, 168); // EXIT
  }
  tapPanel(panel, 1220, 75);
  auto space = capturePanel(panel, "space");
  assert(![space isEqual:rings]);
  tapPanel(panel, 860, 75);
  tapPanel(panel, 919, 226);
  auto mix = capturePanel(panel, "mix");
  assert(![mix isEqual:field]);
  show("eq", 985, 226);
  show("inserts", 1057, 226);
  show("insert-types", 70, 135);
  show("insert-phaser", 248, 203);
  show("insert-bypass", 530, 85);
  tapPanel(panel, 530, 85);
  tapPanel(panel, 704, 38);
  show("fx", 1199, 226);
  show("duck", 865, 281);
  show("drum", 963, 281);
  show("delay", 1058, 281);
  show("delay-division", 90, 144);
  tapPanel(panel, 51, 121);
  show("reverb", 1151, 281);
  show("high-pass", 1256, 281);
  show("high-pass-active", 133, 343);
  tapPanel(panel, 595, 413);
  show("tempo", 1262, 226);
  show("tempo-wait", 570, 36);
  hostTempo(132.5);
  capturePanel(panel, "tempo-daw");
  tapPanel(panel, 710, 91); // locked rail
  hostTempo(97.125);
  capturePanel(panel, "tempo-change");
  tapPanel(panel, 439, 36); // restore internal before proceeding
  tapPanel(panel, 1132, 226);
  auto sends = capturePanel(panel, "sends");
  assert(![sends isEqual:mix]);
  tapPanel(panel, 850, 226);
  tapPanel(panel, 880, 335);
  auto engine = capturePanel(panel, "engine");
  tapPanel(panel, 120, 80);
  auto envelope = capturePanel(panel, "amp");
  assert(![envelope isEqual:engine]);
  tapPanel(panel, 395, 80);
  auto filter = capturePanel(panel, "filter");
  assert(![filter isEqual:envelope]);
  tapPanel(panel, 1120, 336);
  auto browser = capturePanel(panel, "browser");
  assert(![browser isEqual:envelope]);
  show("engines", 318, 87);
  show("medium-browser", 596, 319);
  tapPanel(panel, 691, 412);
  show("medium-linked", 879, 337);
  show("medium-independent", 571, 86);
  tapPanel(panel, 1118, 337);
  tapPanel(panel, 322, 88);
  tapPanel(panel, 152, 155);
  tapPanel(panel, 350, 299);
  tapPanel(panel, 492, 416);
  tapPanel(panel, 1240, 336);
  capturePanel(panel, "clips");
  tapPanel(panel, 1260, 27);
  tapPanel(panel, 1070, 332);
  tapPanel(panel, 1200, 28);
  tapPanel(panel, 856, 72);
  capturePanel(panel, "synth");
  show("synth-sound", 855, 226);
  show("synth-engine", 846, 338);
  show("synth-amp", 155, 89);
  show("synth-filter", 394, 86);
  show("synth-browser", 1118, 340);
  show("synth-mix", 917, 223);
  show("synth-eq", 985, 226);
  show("synth-sends", 1130, 226);
  show("synth-fx", 1200, 226);
  show("synth-drive", 850, 286);
  show("synth-ensemble", 930, 286);
  show("synth-tempo", 1274, 228);
  tapPanel(panel, 66, 144);
  capturePanel(panel, "perc-link");
  tapPanel(panel, 1260, 27);
  tapPanel(panel, 1240, 332);
  capturePanel(panel, "banks");
  tapPanel(panel, 595, 85);
  capturePanel(panel, "submixes");
  tapPanel(panel, 1054, 27);
  tapPanel(panel, 1250, 338);
  capturePanel(panel, "chains");
  tapPanel(panel, 176, 94);
  tapPanel(panel, 577, 92);
  capturePanel(panel, "chain-editor");
  tapPanel(panel, 364, 230);
  capturePanel(panel, "chain-duration");
  tapPanel(panel, 704, 41);
  tapPanel(panel, 1170, 426);
  auto clipboard = capturePanel(panel, "clipboard");
  assert(![clipboard isEqual:field]);
  tapPanel(panel, 1260, 27);
  tapPanel(panel, 1270, 276);
  tapPanel(panel, 880, 332);
  tapPanel(panel, 1200, 28);
  auto cc = capturePanel(panel, "midi-cc");
  show("mod-map", 1050, 334);
  tapPanel(panel, 91, 191);
  show("mod-wire", 553, 221);
  show("mod-edit", 96, 417);
  tapPanel(panel, 177, 307);
  show("mod-routes", 278, 90);
  tapPanel(panel, 1218, 334);
  auto channels = capturePanel(panel, "midi-channels");
  assert(![channels isEqual:cc]);
  tapPanel(panel, 713, 41);
  tapPanel(panel, 850, 231);
  tapPanel(panel, 1113, 231);
  auto assignments = capturePanel(panel, "midi-assignments");
  assert(![assignments isEqual:channels]);
}
