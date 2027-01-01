#include "surface.h"
#include "instrument.h"
#include "thor_drawing.h"
#include "vstgui/lib/cfileselector.h"
#include "vstgui/lib/cframe.h"
#include "vstgui/lib/events.h"
#include "vstgui/lib/cvstguitimer.h"
#include <cctype>
#include <array>
#include <cstdio>
#include <map>
#include <memory>
#include <set>
#include <string>
#include <vector>

namespace desktop {
using namespace VSTGUI;
#ifdef __APPLE__
float penPressure(uint64_t stamp);
#else
static float penPressure(uint64_t) { return -1; }
#endif
namespace {
CColor rgb(unsigned c) {
  return {uint8_t(c >> 16), uint8_t(c >> 8), uint8_t(c), 255};
}
const auto back = rgb(0x131614), panel = rgb(0x1d231e), strip = rgb(0x181c19),
           line = rgb(0x3a453b), ink = rgb(0xeaf0e5), dim = rgb(0xa4b1a5),
           accent = rgb(0xd8f1a6), active = rgb(0x2f3d2f),
           record = rgb(0xffa89b);
const unsigned perc[] = {0xff866f, 0xc896ff, 0xffd55e,
                         0x75efd9, 0x8ea8ff, 0xffa65d};
const unsigned normal[] = {0x8ee6ce, 0xffa89b, 0xbec5ff,
                           0xeac582, 0xb9dc8a, 0x9ad6ff};
const char *modes[] = {"PERC", "SAMPLE", "SYNTH", "MIDI CC"};
const char *grid[] = {"AS DRAWN", "1/4", "1/8", "1/16", "1/32"};
const char *directions[] = {"FORWARD", "REVERSE", "PING-PONG"};
std::string upper(std::string s) {
  for (auto &ch : s)
    if (ch >= 'a' && ch <= 'z')
      ch = char(ch - 32);
  return s;
}
std::string fixed(double x, int decimals) {
  char buf[64];
  std::snprintf(buf, sizeof(buf), "%.*f", decimals, x);
  return buf;
}
using Fn = std::function<void()>;
using Drag = std::function<void(CPoint)>;
enum Page {
  Performance,
  Mix,
  Eq,
  Insert,
  Sends,
  Fx,
  Tempo,
  BankMix,
  Browser,
  Engine,
  Clips,
  Settings,
  Confirm,
  Clipboard,
  Pitch,
  Library,
  Slice,
  PercLink,
  Output,
  SystemClipboard,
  ManageScene,
  LibraryProject,
  CcOutput,
  CcChannels,
  CcMap,
  MidiMonitor,
  ModMap,
  MidiLearn,
  HighPass,
  Presets,
  Dj44,
  Daw,
  Shortcuts
};
class Panel final : public Surface {
  Instrument &f;
  Instrument::View v{};
  CDrawContext *c = nullptr;
  enum FileAction { Open, Save, Wave, Marked, BankWave };
  SharedPointer<CNewFileSelector> picker;
  std::shared_ptr<int> life = std::make_shared<int>();
  ThorFonts fonts;
  std::set<std::string> auditSeen;
  bool audit = std::getenv("ROUT_EDITOR_AUDIT") != nullptr;
  struct Hit {
    CRect bounds;
    Fn click;
    Drag drag;
    Fn release;
    Fn reset;
    Fn cancel;
    bool exclusive = false;
  };
  std::vector<Hit> hits;
  struct Pointer {
    int field = -1;
    bool shift = false, pressed = false, exclusive = false;
    Page page = Performance;
    CPoint last{};
    CRect bounds{};
    Drag drag;
    Fn release, cancel;
    bool busy() const { return field >= 0 || pressed || drag; }
  };
  std::array<Pointer, TouchInput::limit + 1> pointers{};
  bool busy() const {
    for (auto &p : pointers) if (p.busy()) return true;
    return false;
  }
  int &lower, &surf, &noteTab, &laneTab, &setup, &busTab;
  Page page = Performance, previous = Performance;
  int scenePage = 0, browserTop = 0, parameterOffset = 0,
      focus = 0, stripFocus = 0, selectedInsert = 0;
  bool engineList = false;
  std::string feedback;
  int bank() const { return std::clamp(int(v[0]), 0, 7); }
  int mode() const { return std::clamp(int(v[2]), 0, 3); }
  int lane() const { return std::clamp(int(v[1]), 0, 5); }
  int node() const { return std::clamp(int(v[8194]), 0, 5); }
  std::string bankLabel(int n) const { return std::string(1, char('A' + n)); }
  std::string addr(int n) const {
    return bankLabel(bank()) + ":" + (mode() == 2 ? "P" : "N") +
           std::to_string(n + 1);
  }
  int data(int n) const { return 8256 + n * 160; }
  CColor pathColor(int n) const {
    return rgb((mode() < 2 ? perc : normal)[std::clamp(n, 0, 5)]);
  }
  std::string label(int at) const {
    std::string s;
    for (int i = 0; i < 72 && v[at + i]; i++) {
      int x = int(v[at + i]);
      if (x < 128)
        s += char(x);
      else if (x < 2048) {
        s += char(192 | (x >> 6));
        s += char(128 | (x & 63));
      } else {
        s += char(224 | (x >> 12));
        s += char(128 | ((x >> 6) & 63));
        s += char(128 | (x & 63));
      }
    }
    return s;
  }
  int64_t eventTime = -1;
  void cmd(int op, int val = 0, float x = 0, float y = 0) {
    bool gesture = (op >= 3 && op <= 5) || op == 31 || op == 40 || op == 43 ||
                   op == 74 || op == 75 || op == 124 || op == 125 || op == 170;
    f.command(op, val, x, y, gesture ? eventTime : -1,
              (op == 3 || op == 4) ? penPressure(eventTime) : -1);
    feedback.clear();
  }
  void fill(CRect r, CColor col) {
    c->setFillColor(col);
    c->drawRect(r, kDrawFilled);
  }
  void stroke(CPoint a, CPoint b, CColor col, double w = 1) {
    c->setFrameColor(col);
    c->setLineWidth(w);
    c->drawLine(a, b);
  }
  void box(CRect r, CColor col) {
    c->setFrameColor(col);
    c->setLineWidth(1);
    r.inset(.5, .5);
    c->drawRect(r, kDrawStroked);
  }
  void txt(CRect r, std::string s, CColor col = ink, int size = 13,
           CHoriTxtAlign align = kCenterText, bool medium = false) {
    if (s.empty() || r.getWidth() < 1 || r.getHeight() < 1)
      return;
    int preferred = size;
    auto width = r.getWidth() - 4;
    c->setFont(fonts.get(size, medium));
    while (size > 10 &&
           (c->getStringWidth(s.c_str()) > width || size > r.getHeight() - 1))
      c->setFont(fonts.get(--size, medium));
    if (audit) {
      auto key = std::to_string(int(page)) + "/" + std::to_string(lower) + "/" +
                 std::to_string(int(r.left)) + "/" +
                 std::to_string(int(r.top)) + "/" + s;
      if (auditSeen.insert(key).second)
        std::fprintf(
            stderr,
            "ROUT_LABEL %d %d %d %.1f %.1f %.1f %.1f %.1f %d %d %s %s\n",
            int(page), lower, mode(), r.left, r.top, r.getWidth(),
            r.getHeight(), c->getStringWidth(s.c_str()), preferred, size,
            medium ? "Medium" : "Regular", s.c_str());
    }
    if (c->getStringWidth(s.c_str()) > width) {
      // Ellipsize by UTF-8 code point, including filenames and preset names.
      do {
        auto pos = s.size() - 1;
        while (pos && (s[pos] & 0xc0) == 0x80)
          --pos;
        s.resize(pos);
      } while (!s.empty() && c->getStringWidth((s + "…").c_str()) > width);
      s += "…";
    }
    ConcatClip clip(*c, r);
    c->setFontColor(col);
    c->drawString(s.c_str(), r, align);
  }
  CRect cell(double x, double y, double w, double h, int n, int i,
             double gap = 4) const {
    double step = (w + gap) / n;
    return {x + i * step, y, x + (i + 1) * step - gap, y + h};
  }
  void act(CRect r, std::string name, Fn fn, bool on = false, CColor col = ink,
           bool toggle = false) {
    fill(r, on ? active : toggle ? back : panel);
    txt(r, name, on && col == ink ? accent : !on && toggle ? dim : col, 14,
        kCenterText, true);
    if (fn)
      hits.push_back({r, fn, {}, {}});
  }
  void tab(CRect r, std::string name, Fn fn, bool on = false,
           CColor col = accent) {
    txt(r, name, on ? col : dim, 14, kCenterText, true);
    fill({r.left, r.bottom - (on ? 2 : 1), r.right, r.bottom}, on ? col : line);
    if (fn)
      hits.push_back({r, fn, {}, {}});
  }
  void touch(CRect r, Drag fn, Fn end = {}) {
    hits.push_back({r, {}, fn, end});
  }
  void slider(CRect r, std::string title, std::string value, double norm,
              std::function<void(float)> apply, bool selected = false,
              bool automated = false, float modulation = -1) {
    fill(r, panel);
    box(r, selected ? accent : line);
    double top = r.top + std::max(0., (r.getHeight() - 60) / 2);
    txt({r.left + 9, top, r.right - 8, top + 14}, title, dim, 11, kLeftText);
    txt({r.left + 9, top + 14, r.right - 8, std::min(r.bottom - 19, top + 34)},
        value, automated ? rgb(0x8ee6ce) : ink, 16, kLeftText);
    double x = r.left + 12, y = r.bottom - 14, w = r.getWidth() - 24;
    norm = std::clamp(norm, 0., 1.);
    stroke({x, y}, {x + w, y}, line, 2);
    stroke({x, y}, {x + norm * w, y}, accent, 2);
    stroke({x + norm * w, y - 9.5}, {x + norm * w, y + 9.5}, accent, 4);
    if (modulation >= 0)
      stroke({x + modulation * w, y - 8}, {x + modulation * w, y + 8},
             rgb(0x8ee6ce), 2);
    touch(r,
          [=](CPoint p) { apply(float(std::clamp((p.x - x) / w, 0., 1.))); });
  }
  void dial(CRect r, const std::string &name, std::string value, float amount,
            std::function<void(float)> apply, float live = -1) {
    auto center = r.getCenter();
    double radius =
        std::max(6., std::min(r.getWidth() * .30, (r.getHeight() - 44.) * .44));
    auto cy = center.y + 1.5;
    CRect circle{center.x - radius, cy - radius, center.x + radius,
                 cy + radius};
    txt({r.left, r.top, r.right, r.top + 19}, name, dim, 11);
    c->setFrameColor(line);
    c->setLineWidth(.85);
    c->drawArc(circle, 140, 400, kDrawStroked);
    const double valueAngle = 140. + 260. * std::clamp(amount, 0.f, 1.f);
    const bool bipolar = name == "PAN" || (page == Eq && name != "MID FREQ");
    const double zeroAngle = bipolar ? 270. : 140.;
    if (valueAngle != zeroAngle) {
      c->setFrameColor(accent);
      c->setLineWidth(1.25);
      c->drawArc(circle, std::min(zeroAngle, valueAngle),
                 std::max(zeroAngle, valueAngle), kDrawStroked);
    }
    if (live >= 0) {
      double angle = (140 + 260 * live) * 3.14159265 / 180.;
      stroke({center.x + std::cos(angle) * (radius + 2),
              cy + std::sin(angle) * (radius + 2)},
             {center.x + std::cos(angle) * (radius + 5),
              cy + std::sin(angle) * (radius + 5)},
             rgb(0x8ee6ce), 2);
    }
    double theta = valueAngle * 3.14159265 / 180.;
    stroke({center.x + std::cos(theta) * radius * .36,
            cy + std::sin(theta) * radius * .36},
           {center.x + std::cos(theta) * radius * .85,
            cy + std::sin(theta) * radius * .85},
           ink, 1.35);
    txt({r.left, r.bottom - 18, r.right, r.bottom}, value, ink, 11);
    auto anchor = std::make_shared<CPoint>(NAN, NAN);
    touch(r, [anchor, amount, apply](CPoint p) {
      if (std::isnan(anchor->x)) {
        *anchor = p;
        return;
      }
      auto travel = anchor->y - p.y + .5 * (p.x - anchor->x);
      apply(std::clamp(float(amount + travel / 160.), 0.f, 1.f));
    });
  }
  void vertical(CRect r, const std::string &name, int value,
                std::function<void(float)> apply, int hostParam = -1,
                float live = -1) {
    txt({r.left, r.top, r.right, r.top + 20}, name, dim, 11);
    auto x = r.getCenter().x, top = r.top + 28, bottom = r.bottom - 32;
    double t = std::clamp(value / 100., 0., 1.);
    for (int tick = 0; tick <= 10; tick++) {
      double reach = tick % 5 == 0 ? 11. : 5.5;
      double mark = top + (bottom - top) * tick / 10.;
      stroke({x - reach, mark}, {x + reach, mark}, line, .7);
    }
    fill({x - .55, top, x + .55, bottom}, line);
    auto y = bottom - (bottom - top) * t;
    fill({x - .7, y, x + .7, bottom}, accent);
    fill({x - 11, y - 1.25, x + 11, y + 1.25}, ink);
    if (live >= 0) {
      double yy = bottom - (bottom - top) * live;
      fill({x + 13, yy - 1, x + 22, yy + 1}, rgb(0x8ee6ce));
    }
    txt({r.left, r.bottom - 22, r.right, r.bottom}, std::to_string(value) + "%",
        ink, 11);
    auto began = std::make_shared<bool>(false);
    touch(
        r,
        [=](CPoint p) {
          if (hostParam >= 0 && !*began) {
            f.gesture(hostParam, 1);
            *began = true;
          }
          apply(float(std::clamp((bottom - p.y) / (bottom - top), 0., 1.)));
        },
        [=] {
          if (hostParam >= 0)
            f.gesture(hostParam, 4);
        });
  }
  int choice = -1, choiceStart = 0;
  bool routeTab = false;
  void resetMenus() {
    if (page == MidiLearn)
      cmd(152, 0);
    choice = -1;
    selectedInsert = 0;
  }
  void close() {
    resetMenus();
    chains = false;
    page = Performance;
    engineList = false;
  }
  void open(Page p) {
    resetMenus();
    stripFocus = 0;
    chains = false;
    page = p;
    routeTab = false;
    parameterOffset = focus = 0;
    engineList = false;
    feedback.clear();
    if (p == Browser) {
      browserTop = 0;
      cmd(49);
    }
  }
  void showClips() {
    previous = page;
    page = Clips;
  }
  void header(std::string title, bool hasClip = false) {
    txt({25, 17, hasClip ? 510. : 644., 61}, title, ink, 16, kLeftText);
    stroke({25, 63}, {775, 63}, line);
    if (hasClip)
      act(
          {520, 17, 645, 61}, v[8201] ? "STOP REC" : "CONTROL CLIP",
          [this] {
            if (v[8201])
              cmd(63);
            else
              showClips();
          },
          bool(v[8201]), v[8201] ? record : ink);
    act({650, 17, 775, 61}, "BACK", [this] {
      if (page == CcChannels && routeTab) {
        channelSlot = -1;
        page = Output;
      } else if (page == Presets)
        page = Browser;
      else if (page == Insert && selectedInsert)
        selectedInsert = 0;
      else if (page == Clips)
        page = previous;
      else if (page == Slice) {
        if (sliceMenu)
          sliceMenu = 0;
        else
          open(Engine);
      } else
        close();
    });
    stroke({25, 63}, {775, 63}, line);
  }
  void field() {
    ThorDrawing(fonts, *c, v.data(), int(v.size())).draw();
    if (surf != 1) {
      if (surf == 0 && lower == 1 && v[8199]) {
        auto help = !v[8224] ? "Click path traces to group paths"
                            : "Drag to move  ·  Shift-drag X rotate, Y scale";
        fill({192, 11, 608, 36}, back);
        txt({192, 11, 608, 36}, help, dim, 12);
      } else if (!surf && v[8199] && v[8246] && !(lower == 2 && shape >= 0)) {
        txt({150, 11, 650, 36}, "Drag to record XY  ·  Shift-drag for scale and angle", dim, 13);
      } else if (!surf && mode() == 3 && v[8199] && lower != 2) {
        bool empty = true;
        for (int i = 0; i < 6; ++i)
          if (v[data(i) + 74] || v[8240 + i]) empty = false;
        if (empty)
          txt({180, 209, 620, 241}, v[8192] ? "Draw a gesture. Lift to loop it."
                                           : "Touch anywhere to play", dim, 15);
      }
      return;
    }
    // Same 84 × 326 columns and availability rules as Thor's
    // addGroupLoopColumn / refreshGroupLoops. EXIT retains the loop size.
    for (int g = 0; g < 2; g++) {
      double x = g ? 700 : 16;
      int state = int(v[8211 + g]), available = int(v[8213 + g]);
      int64_t length = int64_t(v[8218 + g]);
      int divisions = std::clamp(int(v[8220 + g]), 0, 30);
      bool sized = length > 0, running = state == 2;
      std::string title = "M" + std::to_string(g + 1);
      if (sized)
        title += divisions ? "  1/" + std::to_string(1 << divisions) : "  FULL";
      bool idle = !sized && !state && available == 1;
      double y = idle ? 62 : 68;
      txt({x, y, x + 84, y + 14}, title, ink, 11);
      if (idle) {
        txt({x, 76, x + 84, 89}, "NO PLAYING", ink, 10);
        txt({x, 89, x + 84, 102}, "PATHS", ink, 10);
      } else {
        std::string detail = sized ? std::to_string(length) + " ms"
                             : state ? "IN SET"
                             : available ? "READY" : "UNASSIGNED";
        txt({x, 82, x + 84, 98}, detail, ink, 11);
      }
      const char *names[] = {"IN", running ? "EXIT" : "OUT", "½", "×2",
                             "RESTART", "REWIND"};
      const bool enabled[] = {available == 2, running || (state == 1 && !sized),
                              length > 20, sized && divisions > 0, sized,
                              available != 0};
      for (int i = 0; i < 6; i++) {
        double top = 102 + i * 44;
        act({x + 3, top + 6, x + 81, top + 38}, names[i], {}, false,
            enabled[i] ? ink : dim);
        if (enabled[i])
          hits.push_back({{x, top, x + 84, top + 44},
                          [=] { cmd(45, g * 6 + i); }, {}, {}});
      }
      int share = g ? int(v[8103]) : 100 - int(v[8103]);
      txt({x, 366, x + 84, 388},
          v[8118] ? "XFADE " + std::to_string(share) + "%" : "XFADE OFF",
          v[8118] ? ink : dim, 12);
    }
  }
  static const char *insertName(int i) {
    static const char *names[] = {"OFF",    "ROTARY", "PHASER",
                                  "CHORUS", "COMB",   "ENV FILTER"};
    return names[std::clamp(i, 0, 5)];
  }
  void fxFooter() {
    act({25, 393, 394, 435}, "PLAY / PAUSE", [this] { cmd(6); });
    act({400, 393, 775, 435}, "RESET", [this] {
      if (page == HighPass)
        cmd(164);
      else {
        int at = (page == Fx ? 36000 : 18300) + 150 * focus;
        cmd(page == Fx ? 85 : 87, focus, v[at + 149]);
      }
    });
  }
  void strips() {
    if (page == Insert && selectedInsert) {
      if (selectedInsert == 1) {
        header(addr(node()) + "  /  INSERT");
        for (int i = 0; i < 6; i++) {
          auto r = CRect(120, 78 + i * 51, 680, 126 + i * 51);
          bool on = int(v[18120]) == i;
          txt({135, r.top, 655, r.bottom},
              (on ? std::string("✓ ") : "") + insertName(i), on ? accent : ink,
              14, kLeftText, true);
          stroke(r.getBottomLeft(), r.getBottomRight(), line);
          hits.push_back({r,
                          [=] {
                            cmd(86, i);
                            selectedInsert = i ? 2 : 0;
                            focus = 0;
                          },
                          {},
                          {}});
        }
      } else {
        header(addr(node()) + "  /  " + insertName(int(v[18120])), true);
        act({25, 69, 397, 111}, "TYPE", [this] { selectedInsert = 1; });
        act(
            {402, 69, 775, 111}, "BYPASS", [this] { cmd(158); },
            v[18128 + node()]);
        for (int i = 0; i < int(v[18121]); i++)
          paramCell(i, 18300, 87, 116);
        if (v[8199] && v[18121] >= 2)
          txt({25, 350, 775, 390},
              label(18300) + " and " + label(18450) +
                  " can be recorded into this bank’s Control Clip.",
              dim, 12, kLeftText);
        fxFooter();
      }
      return;
    }
    header(std::string(page == Mix ? "MIX"
                                   : page == Eq ? "EQ"
                                                : page == Insert ? "INSERTS"
                                                                 : "SENDS") +
               "  /  BANK " + bankLabel(bank()),
           page == Mix || page == Sends || page == Insert);
    bool mixing = page == Mix;
    for (int i = 0; i < (mixing ? 7 : 6); i++) {
      auto r = cell(25, 64, 750, 372, mixing ? 7 : 6, i, 5);
      fill(r, strip);
      txt({r.left, r.top + 3, r.right, r.top + 28},
          i == 6 ? "BANK " + bankLabel(bank()) : addr(i) + (v[DJ] ? " " + label(DJ+460+i*8) : ""), ink, 15);
      txt({r.left, r.top + 28, r.right, r.top + 49},
          i == 6 ? "OUTPUT" : upper(label(data(i))), dim, 11);
      stroke({r.left + 3, r.top + 49}, {r.right - 3, r.top + 49}, line);
      if (i == 6) {
        vertical({r.left, 117, r.right, 428}, "LEVEL", int(v[8215]),
                 [=](float x) { cmd(60, 0, x); });
        hits.back().reset = [=] { cmd(60, 0, 1.f); };
        continue;
      }
      int d = data(i);
      if (mixing) {
        int pan = int(v[d + 117]);
        if (stripFocus == i * 2)
          box({r.left + 2, 116, r.right - 2, 205}, accent);
        if (stripFocus == i * 2 + 1)
          box({r.left + 3, 210, r.right - 3, 377}, accent);
        dial(
            {r.left + 2, 116, r.right - 2, 205}, "PAN",
            pan ? (pan < 0 ? "L " : "R ") + std::to_string(std::abs(pan)) : "C",
            (pan + 100) / 200.f,
            [=](float x) {
              stripFocus = i * 2;
              cmd(58, 6 * i + 1, x);
            },
            v[44001 + 4 * i]);
        stroke({r.left + 3, 206}, {r.right - 3, 206}, line);
        hits.back().reset = [=] { cmd(58, 6 * i + 1, .5f); };
        vertical(
            {r.left + 3, 210, r.right - 3, 377}, "LEVEL", int(v[d + 116]),
            [=](float x) {
              stripFocus = i * 2 + 1;
              cmd(58, i * 6, x);
            },
            -1, v[44000 + 4 * i]);
        hits.back().reset = [=] { cmd(58, 6 * i, 1.f); };
        for (int k = 0; k < 2; k++)
          act(
              cell(r.left + 5, 383, r.getWidth() - 10, 39, 2, k, 3),
              std::string(k ? "S " : "M ") + (v[d + 122 + k] ? "ON" : "OFF"),
              [=] { cmd(59, i + 6 * k); }, v[d + 122 + k], k ? accent : record,
              true);
      } else if (page == Sends || page == Eq) {
        const char *names[] = {
            "DELAY",    "REVERB",       mode() == 2 ? "ENSEMBLE" : "DRUM",
            "DUCK KEY", "HIGH 4.5 kHz", "MID",
            "MID FREQ", "LOW 180 Hz"};
        for (int k = 0; k < 4; k++) {
          bool eq = page == Eq;
          if (stripFocus == 4 * i + k)
            box({r.left + 3, 115. + k * 79, r.right - 3, 191. + k * 79},
                accent);
          int val = int(v[d + (eq ? 124 : 118) + k]);
          float amount = !eq ? val / 100.f
                             : k == 2 ? (val + 32) / 68.f : (val + 12) / 24.f;
          auto str = eq ? (k == 2 ? std::to_string(int(std::round(
                                        1000 * std::pow(2, val / 12.)))) +
                                        " Hz"
                                  : std::to_string(val) + " dB")
                        : std::to_string(val) + "%";
          dial(
              {r.left + 3, 115. + k * 79, r.right - 3, 191. + k * 79},
              names[(eq ? 4 : 0) + k], str, amount,
              [=](float x) {
                stripFocus = 4 * i + k;
                cmd(eq ? 83 : 58, eq ? 4 * i + k : 6 * i + k + 2, x);
              },
              !eq && k < 2 ? v[44002 + i * 4 + k] : -1);
          hits.back().reset = [=] {
            cmd(eq ? 83 : 58, eq ? 4 * i + k : 6 * i + k + 2,
                eq ? (k == 2 ? 32.f / 68 : .5f) : 0.f);
          };
        }
      } else {
        auto face = CRect(r.left + 3, 116, r.right - 3, 158);
        fill(face, accent);
        txt(face, insertName(int(v[18122 + i])), back, 14, kCenterText, true);
        hits.push_back({face,
                        [=] {
                          cmd(41, i);
                          focus = 0;
                          selectedInsert = v[18122 + i] ? 2 : 1;
                        },
                        {},
                        {}});
        if (v[18128 + i])
          txt({r.left, 162, r.right, 184}, "BYPASS", dim, 11);
      }
    }
  }
  void paramCell(int i, int start, int op, int y, int pos = -1) {
    if (pos < 0)
      pos = i;
    int cols = op == 85 && v[8217] > 8 ? 5 : 4;
    auto r = cell(25, y + (pos / cols) * 90, 750, 85, cols, pos % cols, 5);
    int at = start + i * 150;
    if (op == 85 && v[44040 + i]) {
      fill(r, panel);
      box(r, focus == i ? accent : line);
      txt({r.left + 9, r.top + 16, r.right - 9, r.top + 30}, upper(label(at)),
          dim, 11, kLeftText);
      txt({r.left + 9, r.top + 30, r.right - 9, r.top + 50},
          label(at + 74) + "  ▾", ink, 16, kLeftText);
      hits.push_back({r,
                      [=] {
                        focus = choice = i;
                        choiceStart = 0;
                        cmd(163, 100 + i);
                      },
                      {},
                      {},
                      [=] { cmd(op, i, v[at + 149]); }});
      return;
    }
    bool disabled =
        op == 85 && v[8216] == 0 && i == 5 && v[36000 + 4 * 150 + 148] == 0;
    slider(
        r, upper(label(at)), label(at + 74), v[at + 148],
        [=](float x) {
          focus = i;
          cmd(op, i, x);
        },
        focus == i, op == 87 && i < 2 && v[44090 + i]);
    if (disabled) {
      hits.pop_back();
      fill(r, {15, 21, 18, 152});
    } else
      hits.back().reset = [=] { cmd(op, i, v[at + 149]); };
  }
  void engineCard(CRect r, int i) {
    int at = 10100 + i * 150;
    int options = int(v[at + 149]);
    bool automated = i < 40 && v[44050 + i];
    float live = -1;
    auto display = label(at + 74);
    if (v[9901] == 2 && v[44033] == 3 && v[44032] >= 0 &&
        upper(label(at)) == "CUTOFF") {
      auto hz = std::lround(
          40 * std::pow(500., std::clamp(double(v[44032]), 0., 1.)));
      display = std::to_string(hz) + " HZ";
      live = std::log1p((hz - 40) / 20.) / std::log1p((20000 - 40) / 20.);
      automated = true;
    }
    if (options > 0 && options <= 27) {
      fill(r, panel);
      box(r, focus == i ? accent : line);
      double mid = r.getCenter().y;
      txt({r.left + 9, mid - 17, r.right - 9, mid - 3}, upper(label(at)), dim,
          11, kLeftText);
      txt({r.left + 9, mid - 3, r.right - 9, mid + 17}, display + "  ▾",
          automated ? rgb(0x8ee6ce) : ink, 16, kLeftText);
      hits.push_back({r,
                      [=] {
                        focus = choice = i;
                        choiceStart = 0;
                        cmd(163, i);
                      },
                      {},
                      {}});
    } else
      slider(
          r, upper(label(at)), display, v[at + 148],
          [=](float x) {
            focus = i;
            cmd(56, i, x);
          },
          focus == i, automated, live);
    hits.back().reset = [=] { cmd(90, i); };
  }
  void choiceDialog() {
    bool effects = page == Fx;
    int at = (effects ? 36000 : 10100) + choice * 150;
    int n = int(v[effects ? 44040 + choice : at + 149]);
    if (choice >= int(v[effects ? 8217 : 9900]) || n <= 0 || n > 27) {
      choice = -1;
      return;
    }
    hits.clear();
    fill({0, 0, 800, 450}, {0, 0, 0, 92});
    hits.push_back({{0, 0, 800, 450}, [this] { choice = -1; }, {}, {}});
    double top = (450 - 108 - 42 * std::min(n, 7)) / 2.;
    auto r = CRect(120, top, 680, 450 - top);
    fill(r, back);
    box(r, line);
    txt({136, top + 8, 660, top + 39}, label(at), ink, 16, kLeftText, true);
    stroke({136, top + 43}, {664, top + 43}, line);
    if (int(v[47100]) == (effects ? 100 : 0) + choice)
      for (int i = 0; i < 7 && i + choiceStart < n; i++) {
        int id = choiceStart + i;
        auto t = label(47101 + id * 74);
        auto item = CRect(136, top + 47 + 42 * i, 664, top + 88 + 42 * i);
        bool current = t == label(at + 74);
        txt(item, (current ? "✓  " : "   ") + t, current ? accent : ink, 14,
            kLeftText);
        hits.push_back({item,
                        [=] {
                          cmd(effects ? 85 : 56, choice,
                              float(id) / std::max(n - 1, 1));
                          choice = -1;
                        },
                        {},
                        {}});
      }
    if (choiceStart)
      act({136, r.bottom - 50, 248, r.bottom - 8}, "PREVIOUS",
          [this] { choiceStart -= 7; });
    if (n > choiceStart + 7)
      act({253, r.bottom - 50, 365, r.bottom - 8}, "NEXT",
          [this] { choiceStart += 7; });
    act({535, r.bottom - 50, 664, r.bottom - 8}, "CANCEL",
        [this] { choice = -1; });
  }
  void engine() {
    if (v[41077])
      header(std::string(modes[mode()]) + "  ·  " + addr(node()) + "  ·  " +
                 label(9905),
             true);
    else
      header(addr(node()) + "   ·   " + upper(label(9905)) + "   ·   " +
                 upper(label(data(node()))),
             true);
    const int tabs[] = {1, 2, 0};
    const char *names[] = {"AMP ADSR", "FILTER ADSR",
                           mode() == 1 ? "ENGINE" : "HIT"};
    int tabCount = v[41077] ? std::clamp(int(v[41100]), 1, 8) : 3;
    if (v[44035]) {
      tab({25, 65, 397, 105}, upper(label(9905)), {}, true);
      tab(
          {402, 65, 775, 105}, v[44036] ? "LINK NODES ON" : "LINK NODES OFF",
          [this] { cmd(165); }, v[44036]);
      tabCount = 0;
    }
    for (int k = 0; k < tabCount; k++) {
      int id = v[41077] ? int(v[41184 + k * 76]) : tabs[k];
      tab(
          cell(25, 65, 750, 40, tabCount, k),
          v[41077] ? upper(label(41110 + k * 76))
                   : (id == 0 && v[44034] ? upper(label(9905)) : names[k]),
          [=] {
            cmd(54, id);
            focus = parameterOffset = 0;
          },
          int(v[9901]) == id);
    }
    int count = std::clamp(int(v[9900]), 0, 64);
    if (v[9901] == 1 || v[9901] == 2) {
      const bool filter = int(v[9901]) == 2;
      const double bottom = filter ? 223. : 286.;
      const double top = 138.;
      auto r = CRect(25, 112, 775, filter ? 241 : 306);
      fill(r, panel);
      for (int k = 0; k < 5; k++)
        stroke({35, top + (bottom - top) * k / 4},
               {765, top + (bottom - top) * k / 4}, line);
      txt({35, 114, 209, 137}, v[9901] == 1 ? "AMPLITUDE" : "FILTER CUTOFF",
          dim, 12, kLeftText);
      if (v[17963] <= 1)
        stroke({35 + 730 * v[17963], 138}, {35 + 730 * v[17963], bottom}, line);
      if (filter && v[44033]) {
        auto live = rgb(0x8ee6ce);
        auto msg = v[44033] == 1 ? std::string("MOD DAW ONLY")
                                 : std::string("MOD WAITING FOR SOURCE");
        if (v[44033] == 3 && v[44032] >= 0) {
          double level = std::clamp(double(v[44032]), 0., 1.);
          double y = bottom - (bottom - top) * level;
          stroke({35, y}, {765, y}, live);
          msg = "MOD CUTOFF  " +
                std::to_string(std::lround(40 * std::pow(500., level))) + " Hz";
        }
        txt({245, 114, 765, 137}, msg, live, 11, kRightText);
      }
      auto curve = owned(c->createGraphicsPath());
      if (curve) {
        curve->beginSubpath({35, bottom - (bottom - top) * v[17800]});
        for (int i = 1; i <= 160; i++)
          curve->addLine(
              {35 + 730. * i / 160., bottom - (bottom - top) * v[17800 + i]});
        c->setFrameColor(accent);
        c->setLineWidth(2);
        c->drawGraphicsPath(curve, CDrawContext::kPathStroked);
      }
      if (v[17964] >= 0) {
        auto t = v[17964];
        double x = 35 + 730 * t,
               y = bottom -
                   (bottom - top) * v[17800 + std::clamp(int(t * 160), 0, 160)];
        stroke({x, 138}, {x, bottom}, dim);
        c->setFillColor(accent);
        c->drawEllipse({x - 3., y - 3., x + 3., y + 3.}, kDrawFilled);
      }
      txt({608, bottom - 6, 762, r.bottom - 1},
          std::to_string(int(v[17962])) + " ms", dim, 11, kRightText);
      for (int i = 0; i < count; i++) {
        engineCard(cell(25, filter ? 246 + (i / 5) * 65 : 312, 750,
                        filter ? 61 : 60, filter ? 5 : count,
                        filter ? i % 5 : i, 5),
                   i);
      }
    } else {
      auto title = label(9980);
      int y = 117;
      if (!title.empty()) {
        act({25, 112, 118, 150}, "‹", [this] {
          cmd(55, -1);
          parameterOffset = 0;
        });
        txt({124, 112, 676, 150}, upper(title), ink, 14);
        act({682, 112, 775, 150}, "›", [this] {
          cmd(55, 1);
          parameterOffset = 0;
        });
        y = 154;
      }
      if (v[41077] && v[41000]) {
        bool sliced = v[40307];
        txt({25, sliced ? 111. : 124., sliced ? 775. : 288.,
             sliced ? 144. : 166.},
            label(41001), dim, 12, kLeftText);
        if (!sliced)
          for (int k = 0; k < 4; k++)
            act(cell(293, 127, 482, 40, 4, k, 5),
                k == 0 ? (v[41076] ? "SNAP ON" : "SNAP OFF")
                       : k == 1 ? "ZOOM −" : k == 2 ? "FIT" : "ZOOM +",
                [=] { cmd(127, k == 0 ? 7 : k + 3); });
        double top = sliced ? 148 : 172, height = 294 - top;
        {
          CDrawContext::Transform t(
              *c,
              CGraphicsTransform().scale(1., height / 104.).translate(25, top));
          ThorDrawing(fonts, *c, v.data(), int(v.size())).draw(0, 0, 750, 104);
        }
        auto down = std::make_shared<bool>(false);
        touch(
            {25, top, 775, 294},
            [=](CPoint p) {
              cmd(127, *down ? 2 : 0, (p.x - 25) / 750, (p.y - top) / height);
              *down = true;
            },
            [this] { cmd(127, 1); });
        y = 299;
      }
      bool brush = v[41077] && int(v[9901]) == 4;
      bool repeats = v[41077] && int(v[9901]) == 5;
      bool wave = v[41077] && v[41000];
      int cols = brush ? 5 : wave && !v[40307] ? 6 : 4;
      if (brush || repeats) {
        double split = 25 + 755. * (brush ? 1 : 2) / cols;
        for (int j = 0; j < 2; j++) {
          double row = 113 + j * 96;
          txt({25, row, split - 4, row + 20},
              brush ? (j ? "Per-hit effects" : "All brush effects")
                    : (j ? "Flip" : "Slice Walk"),
              dim, 12, kLeftText);
          if (!j)
            txt({split, row, 775, row + 20}, brush ? "Burst" : "Accent", dim,
                12, kLeftText);
        }
        y = 135;
      }
      int start = std::min(parameterOffset, std::max(0, count - 1));
      for (int j = 0; j < std::min(count - start, 12); j++) {
        int i = start + j;
        auto height =
            wave ? 61 : brush || repeats ? 66 : count - start > 8 ? 66 : 85;
        auto r = cell(25, y + (j / cols) * (brush || repeats ? 96 : height + 5),
                      750, height, cols, j % cols, 5);
        engineCard(r, i);
      }
      if (count > 12)
        act({616, 349, 776, 381}, start ? "PREVIOUS" : "MORE",
            [=] { parameterOffset = start ? 0 : 12; });
    }
    if (v[8199])
      txt({24, 374, 774, 397},
          "D-pad selects  ·  SELECT adjusts  ·  X auditions  ·  Y resets", dim,
          11, kLeftText);
    std::vector<std::string> actions = {"PLAY / PAUSE", "AUDITION", "RESET",
                                        "RANDOM"};
    if (v[41077])
      actions.push_back(mode() == 2 ? "WAV / PRESETS" : "BROWSE");
    actions.push_back("COPY TO…");
    if (v[41077] && mode() == 1 && v[40307] && v[9901] == 0)
      actions.push_back("SLICE EDIT");
    actions.push_back("SAVE");
    for (int k = 0; k < int(actions.size()); k++) {
      auto name = actions[k];
      bool disabled =
          v[41077] && !v[44101] && (name == "AUDITION" || name == "SLICE EDIT");
      act(
          cell(25, 393, 750, 41, int(actions.size()), k, 5), name,
          [=] {
            if (disabled)
              return;
            if (k == 0)
              cmd(6);
            else if (k == 1)
              cmd(88);
            else if (k == 2)
              cmd(90, focus);
            else if (k == 3)
              cmd(57);
            else if (name == "SLICE EDIT") {
              cmd(121);
              sliceMenu = 0;
              open(Slice);
            } else if (name == "COPY TO…")
              copy();
            else if (name == "SAVE")
              nameItem(4, label(9905));
            else
              open(Browser);
          },
          false, disabled ? dim : ink);
    }
  }
  int sliceMenu = 0;
  void slicePage() {
    header("SLICE EDIT   ·   " + addr(node()) + "   ·   " + label(40000));
    if (!v[40308])
      return;
    auto run = [this](int action, float x = 0, float y = 0) {
      cmd(122, action, x, y);
    };
    if (sliceMenu) {
      if (sliceMenu == 1) {
        const char *sets[] = {"WAV CUES", "4 EQUAL",  "8 EQUAL",
                              "16 EQUAL", "32 EQUAL", "64 EQUAL",
                              "SPARSE",   "MEDIUM",   "DENSE"};
        for (int i = 0; i < 9; i++)
          act(cell(25, 82 + i / 3 * 58, 750, 50, 3, i % 3), sets[i], [=] {
            if (i == 0) {
              if (!v[40306])
                return;
              run(17);
            } else if (i < 6)
              run(18, 1 << (i + 1));
            else
              run(19, i - 6);
            sliceMenu = 0;
          });
      } else if (sliceMenu == 2) {
        slider({25, 105, 775, 195}, "PRE-ROLL",
               std::to_string(int(v[40305])) + " MS", v[40305] / 30,
               [=](float x) { run(20, std::round(x * 30)); });
      } else if (sliceMenu == 3) {
        slider({25, 105, 775, 195}, "SELECT SLICE", label(40074),
               v[40300] / std::max(1.f, v[40301] - 1),
               [=](float x) { run(16, std::round(x * (v[40301] - 1))); });
      } else {
        for (int i = 0; i < 6; i++)
          act(cell(25, 106, 750, 52, 6, i), "N" + std::to_string(i + 1), [=] {
            run(21, i, 1);
            sliceMenu = 0;
          });
        act({25, 190, 775, 245}, "ASSIGN CONSECUTIVELY TO ALL SIX NODES", [=] {
          run(21, 0, 6);
          sliceMenu = 0;
        });
      }
      act({620, 389, 775, 430}, "DONE", [this] { sliceMenu = 0; });
      return;
    }
    const int top[] = {25, 228, 431, 547, 663, 780};
    const std::string labels[] = {
        "MAP", "PRE-ROLL " + std::to_string(int(v[40305])) + " MS", "ZOOM −",
        "FIT", "ZOOM +"};
    for (int i = 0; i < 5; i++)
      act({double(top[i]), 69, double(top[i + 1] - 5), 110}, labels[i], [=] {
        if (i < 2)
          sliceMenu = i + 1;
        else
          run(i + 2);
      });
    ThorDrawing(fonts, *c, v.data(), int(v.size())).draw(25, 114, 750, 188);
    CRect wave{25, 114, 775, 302};
    auto held = std::make_shared<bool>(false);
    auto last = std::make_shared<CPoint>();
    touch(
        wave,
        [=](CPoint p) {
          float x = std::clamp(float((p.x - 25) / 750), 0.f, 1.f),
                y = std::clamp(float((p.y - 114) / 188), 0.f, 1.f);
          *last = p;
          run(*held ? 2 : 0, x, y);
          *held = true;
        },
        [=] {
          run(1, std::clamp(float((last->x - 25) / 750), 0.f, 1.f),
              std::clamp(float((last->y - 114) / 188), 0.f, 1.f));
        });
    hits.back().exclusive = true;
    hits.back().cancel = [=] { run(3); };
    const int nav[] = {25, 104, 283, 362, 501, 641, 780};
    const std::string n[] = {"‹",        label(40074), "›",
                             "−1 FRAME", "+1 FRAME",   "MARKER"};
    for (int i = 0; i < 6; i++)
      act({double(nav[i]), 310, double(nav[i + 1] - 5), 351}, n[i], [=] {
        if (i == 1)
          sliceMenu = 3;
        else if (i == 5)
          nameItem(7, "Marker " + std::to_string(1 + int(v[40300])));
        else
          run(i == 0 ? 7 : i == 2 ? 8 : i == 3 ? 9 : 10);
      });
    txt({25, 354, 650, 381}, label(40148), ink, 12, kLeftText);
    txt({590, 354, 775, 381}, label(40222), dim, 12, kRightText);
    const std::string footer[] = {v[40302] ? "STOP" : "AUDITION",
                                  "+ CUT",
                                  "DELETE",
                                  "UNDO",
                                  "ASSIGN",
                                  "SAVE WAV COPY",
                                  "APPLY"};
    for (int i = 0; i < 7; i++) {
      auto r = cell(25, 389, 750, 41, 7, i);
      act(
          r, footer[i],
          [=] {
            if (i <= 3)
              run(i + 11);
            else if (i == 4)
              sliceMenu = 4;
            else if (i == 5)
              dialog(Marked);
            else {
              run(15);
              open(Engine);
            }
          },
          i == 6);
      if (i == 6) {
        fill(r, accent);
        txt(r, footer[i], back, 14, kCenterText, true);
      }
    }
  }

  bool factorySamples = false;
  int factoryStart = 0;
  void wavBrowser(bool pitched) {
    int n = node();
    header(std::string(pitched ? "SYNTH" : "SAMPLE") +
           "  /  BROWSE SOUNDS  /  " + addr(n));
    for (int i = 0; i < 2; i++) {
      std::string name =
          pitched ? (i ? "WAVESETS" : "FORMANT") : (i ? "SLICER" : "ONESHOT");
      tab(
          cell(25, 70, 750, 43, 2, i, 5), name,
          [=] {
            if (pitched) {
              cmd(50, int(v[20005]) + i);
              cmd(53);
            } else
              cmd(80, i);
          },
          upper(label(9905)) == name);
    }
    txt({25, 114, 775, 147},
        (v[44101] ? std::string(
                        v[44100] ? (pitched ? "Path WAV  ·  " : "Node WAV  ·  ")
                                 : "Bank WAV  ·  ")
                  : "") +
            label(44110),
        ink, 13, kLeftText);
    act(cell(25, 147, 750, 40, 3, 0, 5),
        pitched ? "LOAD PATH WAV" : "LOAD NODE WAV", [this] { dialog(Wave); });
    act(cell(25, 147, 750, 40, 3, 1, 5), "LOAD BANK WAV",
        [this] { dialog(BankWave); });
    act(
        cell(25, 147, 750, 40, 3, 2, 5), "USE BANK WAV",
        [this] {
          if (v[44100])
            cmd(157);
        },
        false, v[44100] ? ink : dim);
    auto button = [&](int i) {
      return cell(25, 201, 750, 40, pitched ? 5 : 4, i, 5);
    };
    act(
        button(0), "AUDITION",
        [this] {
          if (v[44101])
            cmd(88);
        },
        false, v[44101] ? ink : dim);
    act(button(1), "COPY TO…", [this] { copy(true); });
    if (pitched)
      act(button(2), "FACTORY SOUNDS", [this] {
        factorySamples = true;
        factoryStart = 0;
        open(Presets);
      });
    act(button(pitched ? 3 : 2), "USER PRESETS", [this] {
      factorySamples = false;
      cmd(159);
      open(Presets);
    });
    act(button(pitched ? 4 : 3),
        std::string("EDIT ") + (pitched ? "P" : "N") + std::to_string(n + 1),
        [this] {
          cmd(54, 0);
          open(Engine);
        });
  }
  void presets() {
    header(factorySamples ? "FACTORY SOUNDS" : "USER PRESETS");
    int total = int(v[factorySamples ? 44104 : 44102]);
    int start = factorySamples ? factoryStart : int(v[44103]) * 6;
    if (!total)
      txt({25, 100, 775, 144}, "No saved presets", dim);
    for (int i = 0; i < 6 && start + i < total; i++) {
      auto r = CRect(25, 76 + 50 * i, 775, 124 + 50 * i);
      txt({36, r.top, 765, r.bottom},
          label(factorySamples ? 44700 + 74 * (i + start) : 44200 + 74 * i),
          ink, 14, kLeftText);
      stroke(r.getBottomLeft(), r.getBottomRight(), line);
      hits.push_back({r,
                      [=] {
                        if (factorySamples)
                          cmd(162, 0, (i + start) * .01f);
                        else
                          cmd(161, i + start);
                        cmd(54, 0);
                        open(Engine);
                      },
                      {},
                      {}});
    }
    if (start > 0)
      act({25, 393, 244, 435}, "PREVIOUS", [=] {
        if (factorySamples)
          factoryStart -= 6;
        else
          cmd(160, start / 6 - 1);
      });
    if (start + 6 < total)
      act({555, 393, 775, 435}, "NEXT", [=] {
        if (factorySamples)
          factoryStart += 6;
        else
          cmd(160, start / 6 + 1);
      });
  }
  void browser() {
    if (mode() == 1 || (mode() == 2 && v[41077] && !engineList &&
                        int(v[20000]) >= int(v[20005]))) {
      wavBrowser(mode() == 2);
      if (mode() == 2)
        act({25, 256, 270, 298}, "CHANGE ENGINE",
            [this] { engineList = true; });
      return;
    }
    header("SOUND BROWSER   ·   " + addr(node()));
    int eng = int(v[20000]), n = int(v[20003]), sel = int(v[20002]),
        total = int(v[20004]);
    const CRect selector{25, 67, 775, 109};
    fill(selector, panel);
    box(selector, line);
    txt({37, 67, 765, 109},
        upper(label(20100 + 74 * eng)) + (engineList ? "  ▴" : "  ▾"), ink, 15,
        kLeftText);

    hits.push_back({selector, [this] { engineList = !engineList; }, {}, {}});
    if (engineList) {
      int rows = (n + 1) / 2;
      double pitch = std::min(42., 256. / std::max(1, rows));
      txt({25, 111, 775, 137}, "SYNTH", dim, 12, kLeftText);
      for (int i = 0; i < n; i++) {
        auto r =
            cell(25, 137 + (i % rows) * pitch, 750, pitch - 3, 2, i / rows, 5);
        if (i == eng)
          fill(r, active);
        txt({r.left + 11, r.top, r.right - 7, r.bottom},
            (i == eng ? "✓ " : "") + upper(label(20100 + 74 * i)),
            i == eng ? accent : ink, 14, kLeftText, true);
        hits.push_back({r,
                        [=] {
                          cmd(50, i);
                          browserTop = 0;
                          engineList = false;
                        },
                        {},
                        {}});
      }
      if (v[8199])
        txt({25, 398, 775, 433}, "Choose an engine  ·  Esc goes back", dim, 12,
            kLeftText);
      return;
    }
    if (mode() == 2 && eng >= int(v[20005])) {
      txt({25, 155, 774, 229}, label(20100 + eng * 74) + "   ·   WAV voice",
          ink, 16, kLeftText);
      act({25, 390, 269, 433}, "LOAD WAV", [this] {
        cmd(53);
        dialog(Wave);
      });
      act({275, 390, 521, 433}, "LOAD", [this] {
        cmd(53);
        close();
      });
      act({526, 390, 775, 433}, "EDIT", [this] {
        cmd(53);
        cmd(54, 0);
        open(Engine);
      });
      return;
    }
    const char *drums[] = {"KICK", "SNARE", "CLOSED HAT", "OPEN HAT",
                           "TOM",  "CLAP",  "METAL"};
    const char *synth[] = {"BASS", "PAD", "LEAD"};
    int cats = mode() == 2 ? 3 : 7;
    bool fixedCategory = v[20007] != 0;
    for (int i = 0; i < cats; i++)
      if (!fixedCategory || i == int(v[20001]))
        tab(
            cell(24, 114, 752, 42, fixedCategory ? 1 : cats,
                 fixedCategory ? 0 : i),
            mode() == 2 ? synth[i] : drums[i],
            [=] {
              cmd(51, i);
              browserTop = 0;
            },
            int(v[20001]) == i);
    int keep = int(v[20006]), rows = total + keep;
    int first = std::min(browserTop, std::max(0, rows - 4));
    txt({25, 155, 754, 173},
        rows == 0 ? "NO PRESETS"
                  : "PRESETS   " + std::to_string(first + 1) + "–" +
                        std::to_string(std::min(first + 4, rows)) + " / " +
                        std::to_string(rows),
        dim, 11, kLeftText);
    for (int j = 0; j < 4 && first + j < rows; j++) {
      int i = first + j - keep;
      CRect r{25, 173. + j * 50, 728, 220. + j * 50};
      fill(r, i == sel ? active : panel);
      box(r, i == sel ? accent : line);
      txt({r.left + 10, r.top + 2, r.right - 8, r.top + 24},
          i < 0 ? "KEEP SETTINGS"
                : (i == 0 && mode() == 0 &&
                   label(22000 + i * 148).find("Default") != std::string::npos)
                      ? "Default"
                      : label(22000 + i * 148),
          i == sel ? accent : ink, 15, kLeftText);
      auto detail =
          i < 0 ? (mode() == 2 ? "Stored path sound" : "Stored node parameters")
                : (i == 0 && mode() == 0 &&
                   label(22000).find("Default") != std::string::npos)
                      ? "Factory settings"
                      : label(22074 + i * 148);
      txt({r.left + 10, r.top + 23, r.right - 8, r.bottom},
          detail.empty() ? "Factory preset" : detail, dim, 11, kLeftText);
      hits.push_back({r,
                      [=] {
                        cmd(52, i);
                        if (autoAudition)
                          cmd(94);
                      },
                      {},
                      {}});
    }
    act({734, 173, 776, 269}, "↑",
        [=] { browserTop = std::max(0, browserTop - 4); });
    act({734, 274, 776, 370}, "↓",
        [=] { browserTop = std::min(std::max(rows - 4, 0), browserTop + 4); });
    txt({24, 373, 776, 393}, "X auditions  ·  Y toggles auto", dim, 11,
        kLeftText);
    const char *btns[] = {"AUDITION", autoAudition ? "AUTO ON" : "AUTO OFF",
                          "LOAD", "COPY TO…"};
    int buttons = v[20007] == 2 ? 5 : 4;
    for (int i = 0; i < buttons; i++)
      act(
          cell(25, 393, 750, 41, buttons, i), i == 4 ? "LOAD ALL 6" : btns[i],
          [=] {
            if (i == 0)
              cmd(94);
            if (i == 1)
              autoAudition = !autoAudition;
            if (i == 2) {
              cmd(53);
              close();
            }
            if (i == 3)
              copy(true);
            if (i == 4) {
              cmd(166);
              close();
            }
          },
          i == 1 && autoAudition, ink, i == 1);
  }
  bool autoAudition = false;

  static constexpr int DJ = 131072;
  int deckSerial = -1;
  std::string sceneCue;
  std::chrono::steady_clock::time_point cueUntil{}, pickupUntil{}, mixUntil{};
  std::string pickupHelp;
  int deckFader = -1;
  void followController() {
    using namespace std::chrono;
    const auto now = steady_clock::now();
    if (!v[DJ]) {
      deckSerial = 0;
      sceneCue.clear();
      pickupHelp.clear();
      return;
    }
    auto next = label(DJ + 330);
    if (next != sceneCue) {
      sceneCue = next;
      cueUntil = now + seconds(3);
    }
    auto readout = label(DJ + 250);
    auto hint = readout.find("Pick up at ");
    if (hint != std::string::npos &&
        (pickupHelp != readout.substr(hint) || deckSerial != int(v[DJ + 1]))) {
      pickupHelp = readout.substr(hint);
      pickupUntil = now + seconds(3);
    } else if (hint == std::string::npos)
      pickupHelp.clear();
    int serial = int(v[DJ + 1]);
    bool fresh = deckSerial >= 0 && deckSerial != serial;
    deckSerial = serial;
    // Never take a modal dialog, pen stroke, file chooser, clip recording,
    // controller setup or pressed control away from the performer.
    if (!fresh || busy() || naming || picker ||
        page == Daw || page == Shortcuts || page == Settings ||
        choice >= 0 || engineList || chains || v[8201] || v[8235] ||
        page == Confirm || page == Dj44 || page == MidiLearn ||
        page == ModMap || page == Slice)
      return;
    int kind = int(v[DJ + 2]), b = int(v[DJ + 3]), n = int(v[DJ + 4]);
    if (kind < 1 || kind > 5)
      return;
    Page target =
        kind == 1 ? Mix : kind == 2 ? Eq : kind == 3 ? Sends : BankMix;
    if (!(f.controller.options & Dj44Port::Follow) &&
        (page != target || target == BankMix))
      return;
    auto control = label(DJ + 10);
    if (target == BankMix) {
      if (lower == 1) cmd(46,0);
      lower = 6;
      if (page != BankMix)
        open(BankMix);
      busTab = kind == 5;
      deckFader = !busTab ? n : control == "CROSSFADE" ? 2 : n / 4;
      mixUntil = now + milliseconds(1500);
      return;
    }
    if (b < 0 || b >= 8 || n < 0 || n >= 6 || v[18100 + b] == 3)
      return;
    if (bank() != b)
      cmd(1, b);
    if (page != target)
      open(target);
    if (f.controller.options & Dj44Port::Follow) {
      if (lower == 1) cmd(46,0);
      lower = 5;
    }
    if (lower == 5)
      noteTab = kind == 3 ? 4 : kind;
    if (page == Mix)
      stripFocus = 2 * n + (control == "PAN" ? 0 : 1);
    else if (page == Eq)
      stripFocus =
          4 * n + (control == "HIGH"
                       ? 0
                       : control == "MID" ? 1 : control == "MID FREQ" ? 2 : 3);
    else
      stripFocus =
          4 * n + (control == "DELAY"
                       ? 0
                       : control == "REVERB" ? 1 : control == "DUCK" ? 3 : 2);
  }
  void dj44Panel() {
    header("MIDI I/O  /  FADERFOX DJ44");
    auto &surface = f.controller;
    unsigned flags = surface.options;
    auto device = surface.current();
    auto toggle = [&](int index, unsigned bit, std::string title) {
      bool enabled = flags & bit;
      act(
          cell(25, 75, 750, 47, 3, index, 6),
          title + (enabled ? " ON" : " OFF"),
          [this, bit] { f.controller.toggle(bit); }, enabled);
    };
    toggle(0, Dj44Port::On, "DJ44");
    toggle(1, Dj44Port::Follow, "FOLLOW EDITOR");
    toggle(2, Dj44Port::Feedback, "FEEDBACK");
    txt({25, 130, 775, 161}, surface.status(), device ? accent : dim, 14,
        kLeftText);
    txt({25, 169, 775, 196}, "LCD SCALE", ink, 13, kLeftText);
    for (int i = 0; i < 2; i++) {
      unsigned bit = i ? Dj44Port::DirectBank : Dj44Port::DirectPath;
      act(cell(25, 200, 750, 46, 3, i, 6),
          std::string(i ? "BANKS" : "PATHS") +
              ((flags & bit) ? "   9 DIRECT" : "   1 PERCENT"),
          [this, bit] { f.controller.toggle(bit); });
    }
    bool testable =
        device && device->feedbackReady && (flags & Dj44Port::Feedback);
    act(
        cell(25, 200, 750, 46, 3, 2, 6), "TEST LCD + BARS",
        [this, testable] {
          if (testable)
            f.controller.test = true;
        },
        false, testable ? ink : dim);
    if (device) {
      auto read = v[DJ] ? label(DJ + 250) : std::string("Waiting for input");
      auto split = read.find('\n');
      if (split != std::string::npos)
        read.replace(split, 1, "   /   ");
      txt({25, 262, 775, 293},
          f.offline ? "Offline render · live controller suspended" : read,
          accent, 14, kLeftText);
      txt({25, 297, 775, 326},
          "RX  " + std::to_string(device->received.load()) + "     TX  " +
              std::to_string(device->sent.load()) + "     DROPPED  " +
              std::to_string(device->dropped.load()),
          dim, 13, kLeftText);
      if (v[DJ])
        txt({25, 332, 775, 360},
            "L  " + label(DJ + 90) + "     R  " + label(DJ + 170), ink, 14,
            kLeftText);
    } else {
      txt({25, 262, 775, 293},
          "Connect the DJ44 via USB. Use setup 4, decks A/B and FX 1/2.", ink,
          14, kLeftText);
      txt({25, 297, 775, 326},
          "Enable DJ44 on one ROUT instance. Keep the DJ44 off the DAW track "
          "input.",
          dim, 13, kLeftText);
    }
    stroke({25, 370}, {775, 370}, line);
    txt({25, 378, 775, 404},
        "Follow Editor opens Mix, EQ, Sends, Banks or Submixes for the active control.", dim,
        13, kLeftText);
    txt({25, 405, 775, 431},
        "Match both LCD scales to the DJ44. Test shows 02 / 06, or 03 / 08 "
        "with Shift.",
        dim, 13, kLeftText);
  }
  void bankMixer() {
    header("BANK MIX");
    bool indicate = v[DJ] && std::chrono::steady_clock::now() < mixUntil;
    tab(
        {22, 65, busTab ? 205. : 396., 106}, "BANKS", [this] { busTab = 0; },
        !busTab);
    tab(
        {busTab ? 209. : 401., 65, busTab ? 392. : 778., 106}, "SUBMIXES",
        [this] { busTab = 1; }, busTab);
    if (busTab)
      act({396, 65, 582, 106}, "SPLIT 4+4", [this] { cmd(97); });
    if (busTab)
      act(
          {586, 65, 778, 106}, v[8118] ? "XFADE ON" : "XFADE OFF",
          [this] { cmd(24); }, v[8118]);
    if (busTab)
      for (int i = 0; i < 8; i++) {
        auto r = cell(22, 114, 756, 40, 8, i);
        std::string g =
            int(v[8110 + i]) ? std::to_string(int(v[8110 + i])) : "DIR";
        act(r, bankLabel(i) + " : " + g, [=] { cmd(23, i); });
      }
    if (busTab) {
      for (int i = 0; i < 2; i++) {
        auto r = cell(22, 161, 756, 190, 2, i);
        fill(r, strip);
        if(indicate && deckFader==i) box(r,accent);
        txt({r.left, 163, r.right, 195}, "MIX " + std::to_string(i + 1));
        vertical(
            {r.left + 6, 198, r.right - 6, 306}, "LEVEL", int(v[8101 + i]),
            [=](float x) { f.uiParam(i + 1, x * 100); }, i + 1);
        act(
            {r.left + 4, 310, r.right - 4, 347}, "MUTE",
            [=] { cmd(126, 8 + i); }, v[40808 + i]);
      }
      slider({22, 362, 778, 432}, "CROSSFADE",
             std::to_string(100 - int(v[8103])) + "  /  " +
                 std::to_string(int(v[8103])),
             v[8103] / 100, [this](float x) { f.uiParam(3, x * 100); });
      if(indicate && deckFader==2) box({22,362,778,432},accent);
      hits.back().release = [this] { f.gesture(3, 4); };
      auto update = hits.back().drag;
      auto begin = std::make_shared<bool>(false);
      hits.back().drag = [this, begin, update](CPoint p) {
        if (!*begin) {
          *begin = true;
          f.gesture(3, 1);
        }
        update(p);
      };
    } else
      for (int i = 0; i < 8; i++) {
        auto r = cell(22, 114, 756, 316, 8, i);
        fill(r, strip);
        if(indicate && deckFader==i) box(r,accent);
        txt({r.left, 118, r.right, 152}, "BANK " + bankLabel(i));
        if (v[18100 + i] == 3) {
          txt({r.left, 190, r.right, 265}, "CC", dim);
          continue;
        }
        act(
            {r.left + 2, 385, r.right - 2, 426}, "MUTE", [=] { cmd(126, i); },
            v[40800 + i]);
        vertical({r.left + 1, 162, r.right - 1, 376}, "LEVEL",
                 int(v[18140 + i]), [=](float x) { cmd(98, i, x); });
      }
  }
  int linkChoice = -1;
  Page linkBack = Tempo;
  void linkPage(int lane, Page returnPage) {
    cmd(2, lane);
    open(PercLink);
    linkChoice = -1;
    linkBack = returnPage;
  }
  void percLink() {
    header("PERC LINK  /  " + bankLabel(bank()) + ":P" +
           std::to_string(lane() + 1));
    hits.back().click = [this] {
      if (linkChoice >= 0)
        linkChoice = -1;
      else
        open(linkBack);
    };
    int a = 40700 + 4 * lane(), src = int(v[a]);
    auto address = [this](int i) {
      return i < 0 ? std::string("OFF")
                   : bankLabel(i / 6) + ":P" + std::to_string(i % 6 + 1);
    };
    if (linkChoice == 0) {
      int k = 0;
      for (int i = -1; i < 48; i++)
        if (i < 0 || v[40600 + i]) {
          act(
              cell(25, 70 + k / 8 * 49, 750, 43, 8, k % 8), address(i),
              [=] {
                cmd(123, 0, i);
                linkChoice = -1;
              },
              i == src);
          k++;
        }
      if (k == 1)
        txt({25, 145, 775, 195}, "Record a path in a PERC bank first.", dim, 14,
            kLeftText);
      return;
    }
    if (linkChoice >= 1) {
      int count = linkChoice == 1 ? 32 : 7;
      for (int i = 0; i < count; i++)
        act(cell(25, 78 + i / 8 * 56, 750, 48, 8, i % 8),
            linkChoice == 1 ? std::to_string(i + 1)
                            : i ? "N" + std::to_string(i) : "PATH",
            [=] {
              cmd(123, linkChoice, linkChoice == 1 ? i + 1 : i - 1);
              linkChoice = -1;
            });
      return;
    }
    act({25, 70, 775, 113}, "SOURCE   " + address(src),
        [this] { linkChoice = 0; });
    if (src >= 0) {
      act({25, 119, 398, 164}, "CYCLES   " + std::to_string(int(v[a + 1])),
          [this] { linkChoice = 1; });
      act({403, 119, 775, 164},
          int(v[a + 2]) < 0
              ? "STRIKES   PATH"
              : "STRIKES   NODE " + std::to_string(int(v[a + 2]) + 1),
          [this] { linkChoice = 2; });
      slider({25, 172, 775, 232}, "PULL", std::to_string(int(v[a + 3])) + "%",
             v[a + 3] / 100,
             [this](float x) { cmd(123, 3, std::round(x * 100)); });
    }
    txt({25, src >= 0 ? 240. : 120., 775, src >= 0 ? 290. : 170.},
        src >= 0 ? "0% follows phrase length alone. Raise Pull to follow "
                   "nearby drum hits."
                 : "Choose a recorded PERC path to follow its phrase.",
        dim, 14, kLeftText);
  }
  void rail(CRect r, std::string text, double inset, double val,
            std::function<void(float)> fn, bool enabled = true) {
    auto y = r.getCenter().y, x = r.left + inset, right = r.right - 15;
    txt({r.left + 6, r.top, x - 6, r.bottom}, text, ink, 13, kLeftText);
    auto mark = x + std::clamp(val, 0., 1.) * (right - x);
    auto color = enabled ? accent : dim;
    stroke({x, y}, {right, y}, line, 2);
    stroke({x, y}, {mark, y}, color, 2);
    stroke({mark, y - 9}, {mark, y + 9}, color, 4);
    if (enabled)
      touch(r, [=](CPoint p) {
        fn(float(std::clamp((p.x - x) / (right - x), 0., 1.)));
      });
  }
  void rateControl(CRect r, int i, bool linked, bool compact) {
    constexpr double rate[] = {.25, 1. / 3, .5, 1., 1.5, 2., 3., 4.};
    const char *names[] = {"1/4", "1/3", "1/2", "1", "3/2", "2", "3", "4"};
    double speed = v[data(i) + 75];
    int near = 0;
    for (int k = 1; k < 8; k++)
      if (std::abs(speed - rate[k]) < std::abs(speed - rate[near]))
        near = k;
    auto label = linked ? "PERC ×" + std::to_string(int(v[40701 + 4 * i]))
                        : "RATE " +
                              (std::abs(speed - rate[near]) < .00001
                                   ? std::string(names[near])
                                   : fixed(speed, 2)) +
                              "×";
    bool enabled = !linked && v[data(i) + 74] > 0;
    if (compact)
      fill(r, panel);
    rail(
        r, label, 112, near / 7.,
        [=](float x) {
          auto target = rate[std::clamp(int(std::round(x * 7)), 0, 7)];
          cmd(2, i);
          cmd(69, 0, float(.5 + .25 * std::log2(target)));
        },
        enabled);
    if (enabled)
      hits.back().reset = [=] {
        cmd(2, i);
        cmd(69, 0, .5f);
      };
  }
  std::string bpmText(int decimals = 3) const {
    auto bpm = fixed(v[4], decimals);
    while (bpm.back() == '0')
      bpm.pop_back();
    if (bpm.back() == '.' || bpm.back() == ',')
      bpm.pop_back();
    return bpm;
  }
  void tempo() {
    header("TEMPO  /  BANK " + bankLabel(bank()));
    bool daw = v[8222] != 0;
    tab({384, 17, 510, 61}, "INTERNAL", [this] { cmd(29, 0); }, !daw);
    tab({516, 17, 642, 61}, "DAW BPM", [this] { cmd(29, 1); }, daw);
    fill({25, 69, 775, 116}, panel);
    box({25, 69, 775, 116}, line);
    bool waiting = daw && !v[8223];
    rail({25, 69, 775, 116},
         (waiting ? "WAITING FOR DAW  /  " : "GLOBAL BPM  ") + bpmText(),
         waiting ? 240 : daw ? 176 : 150, (v[4] - 30) / 270.,
         [this](float x) { cmd(10, 30 + std::lround(x * 270)); }, !daw);
    if (!daw)
      hits.back().reset = [this] { cmd(10, 120); };
    for (int i = 0; i < 6; i++) {
      double y = 124 + i * 50;
      bool synth = mode() == 2;
      int source = int(v[40700 + i * 4]);
      bool linked = synth && source >= 0;
      auto name = bankLabel(bank()) + ":P" + std::to_string(i + 1);
      double start = synth ? 138 : 94;
      double end = synth ? 516 : 498;
      if (synth)
        tab(
            {25, y, start - 3, y + 40},
            name + " · " +
                (linked ? bankLabel(source / 6) + ":P" +
                              std::to_string(source % 6 + 1)
                        : std::string("PERC LINK")),
            [=] { linkPage(i, Tempo); }, linked);
      else
        txt({25, y, start - 3, y + 40}, name, ink, 13, kLeftText);
      for (int k = 0; k < 5; k++)
        tab(
            cell(start, y, end - start, 40, 5, k), grid[k],
            [=] {
              cmd(2, i);
              cmd(71, k);
            },
            !linked && int(v[data(i) + 77]) == k);
      rateControl({end + 12, y, 775, y + 40}, i, linked, false);
    }
  }
  void clips() {
    header("CONTROL CLIP  /  BANK " + bankLabel(bank()));
    for (int i = 0; i < 4; i++)
      tab(
          cell(24, 68, 752, 43, 4, i),
          "CLIP " + std::to_string(i + 1) + (v[132118]==i+1 ? "   NEXT" : v[8204 + i] ? "   •" : ""),
          [=] { cmd(61, i); }, int(v[8200]) == i);
    int beats = v[132099] && v[8223] ? 1 << (int(v[132099])-1) : 0;
    if (beats)
      tab({24,120,775,171},"DAW CLIP  /  "+std::to_string(beats)+(beats == 1 ? " BEAT" : " BEATS"),
          [this]{open(Daw);},true);
    else rail({19, 120, 775, 171}, "LENGTH  " + fixed(v[8203] * .001, 2) + " s", 156,
         (v[8203] - 250) / 29750,
         [this](float x) { cmd(64, (1 + int(std::round(119 * x))) * 250); });
    const char *names[] = {v[8201] ? "STOP REC" : "RECORD", "EDIT CONTROLS",
                           v[8202] ? "PLAY ON" : "PLAY OFF", "REWIND", "CLEAR"};
    for (int k = 0; k < 5; k++) {
      auto r = cell(25, 180, 750, 40, 5, k);
      auto action = [=] {
        if (k == 0) {
          cmd(63);
          page = previous;
        }
        if (k == 1)
          page = previous;
        if (k == 2)
          cmd(62);
        if (k == 3)
          cmd(91);
        if (k == 4)
          confirm(
              "Clear this Control Clip?", [this] { cmd(65); }, Clips);
      };
      if (k == 0 || k == 2)
        tab(r, names[k], action, k == 0 ? v[8201] : v[8202],
            k == 0 ? record : accent);
      else
        act(r, names[k], action);
    }
    if (v[38100] == 0) {
      txt({34, 239, 775, 295}, "Recorded control curves appear here.", dim, 13,
          kLeftText);
      return;
    }
    txt({32, 234, 195, 262}, "CONTROL", dim, 12, kLeftText);
    txt({690, 234, 766, 262}, "VALUE", dim, 12, kRightText);
    for (int q = 0; q <= 4; q++)
      txt({167. + q * 126, 231, 234. + q * 126, 263},
          fixed(beats ? beats * q * .25 : v[8203] * q * .00025, q ? 2 : 0), dim, 11);
    for (int i = 0; i < std::min(4, int(v[38100])); i++) {
      int a = 38104 + 300 * i;
      double y = 264 + 43 * i;
      fill({24, y, 776, y + 41}, panel);
      txt({31, y, 199, y + 41}, label(a), pathColor(int(v[a + 298]) % 6), 11,
          kLeftText);
      for (int j = 1; j < 65; j++)
        stroke({200 + (j - 1) * 7.8, y + 34 - 26 * v[a + 150 + j - 1]},
               {200 + j * 7.8, y + 34 - 26 * v[a + 150 + j]},
               pathColor(int(v[a + 298]) % 6));
      double head = 200 + 499.2 * v[38101];
      if (v[8202])
        stroke({head, y}, {head, y + 41}, accent);
      txt({706, y, 767, y + 41}, label(a + 74), dim, 11, kRightText);
    }
  }
  int pitchField = 0, copyBank = 0, copyParts = 1;
  bool vary = false;
  std::string question;
  Fn confirmAction;
  Page confirmReturn = Performance;
  void confirm(std::string q, Fn action, Page backPage) {
    question = q;
    confirmAction = action;
    confirmReturn = backPage;
    page = Confirm;
  }
  std::set<int> libraryChecks;
  int channelSlot = -1, ccLane = 0;

  const char *ccOutputLabel() const {
    const char *outputs[] = {"DAW MIDI", "INTERNAL", "BOTH"};
    return outputs[std::clamp(int(v[42002]), 0, 2)];
  }
  void midiPanel() {
    if (page == CcOutput) {
      header("BANK " + bankLabel(bank()) + "  /  CC OUTPUT");
      const char *labels[] = {"DAW MIDI", "INTERNAL", "BOTH"};
      for (int j = 0; j < 3; j++)
        act(
            {90, 93. + j * 64, 710, 147. + j * 64}, labels[j],
            [=] {
              cmd(131, j);
              close();
            },
            int(v[42002]) == j);
      return;
    }
    if (page == MidiMonitor) {
      header("MIDI MONITOR");
      for (int j = 0; j < 7; j++) {
        int packet = int(v[42171 + j]);
        if (!packet)
          continue;
        int status = packet & 240;
        std::string row =
            "CH " + std::to_string((packet & 15) + 1) + "   " +
            (status == 176 ? "CC" : status == 144 ? "NOTE ON" : "NOTE OFF") +
            " " + std::to_string((packet >> 8) & 127) + "   " +
            std::to_string((packet >> 16) & 127);
        txt({50, 75. + j * 40, 750, 111. + j * 40}, row, j == 0 ? ink : dim, 15,
            kLeftText);
      }
      if (!v[42171])
        txt({55, 80, 745, 190}, "Waiting for outgoing MIDI", dim);
      act(
          {25, 386, 395, 430}, v[42170] ? "RESUME" : "PAUSE",
          [this] { cmd(139, 0); }, v[42170]);
      act({400, 386, 775, 430}, "CLEAR", [this] { cmd(139, 1); });
      return;
    }
    if (page == CcChannels) {
      const char *roles[] = {"NOTES", "PATH CC", "SPATIAL CC"};
      if (channelSlot >= 0) {
        header("BANK " + bankLabel(channelSlot / 3) + "  /  " +
               roles[channelSlot % 3] + " CHANNEL");
        for (int k = 0; k < 16; k++)
          act(
              cell(25, 85 + k / 4 * 70, 750, 62, 4, k % 4),
              "CH " + std::to_string(k + 1),
              [=] {
                cmd(134, channelSlot, k + 1);
                channelSlot = -1;
                if (routeTab)
                  page = Output;
              },
              int(v[42010 + channelSlot]) == k + 1);
        act({565, 387, 775, 430}, "CANCEL", [this] {
          channelSlot = -1;
          if (routeTab)
            page = Output;
        });
        return;
      }
      header("BANK MIDI CHANNELS");
      for (int col = 0; col < 4; col++)
        txt(cell(25, 68, 750, 32, 4, col), col ? roles[col - 1] : "BANK", dim);
      for (int bank = 0; bank < 8; bank++) {
        txt(cell(25, 102 + 42 * bank, 750, 39, 4, 0), bankLabel(bank));
        for (int r = 0; r < 3; r++) {
          int slot = bank * 3 + r;
          act(cell(25, 102 + 42 * bank, 750, 39, 4, r + 1),
              std::to_string(int(v[42010 + slot])),
              [=] { channelSlot = slot; });
        }
      }
      return;
    }
    const bool paired = v[42000];
    header(paired ? "AUTOMATIC 14-BIT CCs" : "EDIT 7-BIT CCs");
    for (int l = 0; l < 6; l++)
      tab(
          cell(25, 66, 750, 41, 6, l), "P" + std::to_string(l + 1),
          [=] { ccLane = l; }, ccLane == l);
    auto error = label(42090);
    txt({25, 110, 775, 145},
        error.empty() ? (paired ? "Fixed high-resolution assignments"
                                : "Set a CC number for each signal, or OFF")
                      : error,
        error.empty() ? dim : record, 12, kLeftText);
    const char *names[] = {"X", "Y", "Z", "VX", "VY", "GATE", "READY"};
    for (int j = 0; j < 7; j++) {
      int id = ccLane * 7 + j, value = int(v[42040 + id]);
      auto r = cell(25, j < 3 ? 150 : 245, 750, 82, j < 3 ? 3 : 4,
                    j < 3 ? j : j - 3);
      if (paired) {
        fill(r, panel);
        box(r, line);
        txt({r.left + 10, r.top, r.right - 10, r.top + 25}, names[j], dim, 12,
            kLeftText);
        auto pair = std::to_string(value) +
                    (j < 5 ? " / " + std::to_string(value + 32) : "");
        txt({r.left + 10, r.top + 27, r.right - 5, r.bottom - 8}, pair, ink, 16,
            kLeftText);
      } else
        slider(r, names[j], value < 0 ? "OFF" : std::to_string(value),
               (value + 1) / 120.f,
               [=](float x) { cmd(136, id, std::round(x * 120) - 1); });
    }
    if (!paired)
      act({25, 386, 267, 430}, "DEFAULTS", [this] { cmd(138); });
    act({531, 386, 775, 430}, "DONE", [this, paired] {
      if (paired) {
        close();
        return;
      }
      bool taken[120] = {};
      bool duplicate = false;
      for (int i = 0; i < 42; i++) {
        int number = int(v[42040 + i]);
        if (number >= 0) {
          duplicate |= taken[number];
          taken[number] = true;
        }
      }
      cmd(137);
      if (!duplicate)
        close();
    });
  }
  void libraryPage() {
    header("SCENES");
    const int total = int(v[7]), current = int(v[8]);
    const int first =
        std::min(scenePage * 6, std::max(0, ((total - 1) / 6) * 6));
    act({25, 70, 271, 107}, current < 0 ? "SAVE" : "SAVE AS",
        [this] { nameItem(1, "Scene " + std::to_string(int(v[7]) + 1)); });
    act({277, 70, 521, 107}, "UPDATE",
        current < 0 ? Fn{} : Fn([this] { cmd(21); }));
    act({527, 70, 775, 107}, "PROJECT", [this] { open(LibraryProject); });
    if (!total)
      txt({25, 133, 775, 230}, "No saved scenes", dim);
    for (int row = 0; row < 6 && first + row < total; row++) {
      int id = first + row;
      double y = 116 + row * 42;
      CRect check{25, y, 68, y + 37}, name{72, y, 713, y + 37};
      act(
          check, libraryChecks.count(id) ? "☑" : "□",
          [=] {
            if (!libraryChecks.erase(id))
              libraryChecks.insert(id);
          },
          libraryChecks.count(id));
      fill(name, id == current ? active : panel);
      txt({name.left + 10, y, name.right - 6, y + 37}, label(9300 + row * 74),
          id == current ? accent : ink, 14, kLeftText);
      hits.push_back({name,
                      [=] {
                        cmd(82, id);
                        close();
                      },
                      {},
                      {}});
    }
    if (total > 6)
      for (int k = 0; k < 2; k++)
        act({722, 117. + k * 122, 775, 234. + k * 122}, k ? "›" : "‹", [=] {
          scenePage = std::clamp(first / 6 + (k ? 1 : -1), 0, (total - 1) / 6);
          cmd(81, scenePage);
        });
    act({25, 385, 270, 430}, "CLOSE", [this] { close(); });
    act({276, 385, 520, 430}, "MANAGE",
        current < 0 ? Fn{} : Fn([this] { open(ManageScene); }));
    act({526, 385, 775, 430},
        libraryChecks.empty()
            ? "DELETE"
            : "DELETE " + std::to_string(libraryChecks.size()),
        libraryChecks.empty() ? Fn{} : Fn([this] {
          confirm(
              "Delete the selected saved scenes?",
              [this] {
                for (auto i = libraryChecks.rbegin(); i != libraryChecks.rend();
                     ++i)
                  cmd(129, *i);
                libraryChecks.clear();
                scenePage = 0;
                cmd(81, 0);
              },
              Library);
        }));
  }
  void clipboardPage() {
    const int kind = int(v[40900]);
    header(kind ? "CLIPBOARD  /  " + label(40904) : "CLIPBOARD");
    std::string path = bankLabel(bank()) + ":P" + std::to_string(lane() + 1);
    std::string sound = addr(node()), bankName = bankLabel(bank());
    bool used = v[data(lane()) + 74] > 0;
    auto action = [this](CRect r, const std::string &name, int op,
                         bool enabled) {
      act(r, name,
          enabled ? Fn([=] {
            cmd(128, op);
            close();
            feedback = name;
          })
                  : Fn{},
          false, enabled ? ink : dim);
    };
    action({90, 94, 394, 142}, "COPY PATH " + path, 0, used);
    action({403, 94, 710, 142}, (used ? "PASTE OVER " : "PASTE PATH ") + path,
           1, v[40901]);
    if (mode() != 3) {
      action({90, 151, 394, 199}, "COPY SOUND " + sound, 2, true);
      action({403, 151, 710, 199}, "PASTE SOUND " + sound, 3, v[40902]);
    }
    if (kind == 2)
      act({90, 208, 710, 256}, "PASTE SOUND TO…", [this] {
        copyBank = bank();
        copyParts = 1;
        vary = false;
        open(Clipboard);
      });
    action({90, 265, 394, 313}, "COPY BANK " + bankName, 4, true);
    action({403, 265, 710, 313}, "PASTE OVER BANK " + bankName, 5, kind == 3);
    act({403, 333, 710, 380}, "CLOSE", [this] { close(); });
  }
#include "routing.inc"
  void misc() {
    if (page == ModMap || page == MidiLearn) {
      mapPanel();
      return;
    }
    if (page == Presets) {
      presets();
      return;
    }
    if (page == HighPass) {
      header("HIGH PASS");
      txt({25, 65, 775, 89}, "DAW OUTPUT  ·  12 dB/oct", dim, 13, kLeftText);
      ThorDrawing(fonts, *c, v.data(), int(v.size())).draw(25, 90, 750, 175);
      slider(
          {25, 271, 209, 360}, "CUTOFF",
          v[44030] ? std::to_string(int(v[44030])) + " Hz" : "OFF", v[44031],
          [this](float x) { cmd(164, 0, x); }, true);
      hits.back().reset = [this] { cmd(164); };
      if (v[8199])
        txt({25, 366, 775, 395},
            "Filters the final stereo mix, including the effects returns.", dim,
            12, kLeftText);
      fxFooter();
      return;
    }
    if (page == CcOutput || page == CcChannels || page == CcMap ||
        page == MidiMonitor) {
      midiPanel();
      return;
    }
    if (page == SystemClipboard) {
      clipboardPage();
      return;
    }
    if (page == ManageScene) {
      header(label(7980));
      act({90, 91, 710, 146}, "DUPLICATE",
          [this] { nameItem(2, label(7980) + " copy"); });
      act({90, 153, 710, 208}, "RENAME", [this] { nameItem(3, label(7980)); });
      act({90, 215, 710, 270}, "DELETE", [this] {
        const auto current = int(v[8]);
        confirm(
            "Delete this saved scene?",
            [=] {
              cmd(129, current);
              libraryChecks.clear();
              scenePage = 0;
              cmd(81, 0);
            },
            Library);
      });
      act({90, 285, 710, 334}, "BACK", [this] { open(Library); });
      return;
    }
    if (page == LibraryProject) {
      header("PROJECT");
      act({90, 117, 710, 177}, "LOAD PROJECT", [this] { dialog(Open); });
      act({90, 184, 710, 244}, "SAVE PROJECT", [this] { dialog(Save); });
      act({90, 264, 710, 316}, "BACK", [this] { open(Library); });
      return;
    }
    if (page == Tempo) {
      tempo();
      return;
    }
    if (page == Clips) {
      clips();
      return;
    }
    if (page == BankMix) {
      bankMixer();
      return;
    }
    if (page == Confirm) {
      header(question);
      act({24, 168, 385, 226}, "CANCEL", [this] { page = confirmReturn; });
      act({393, 168, 776, 226}, "CONFIRM", [this] {
        page = confirmReturn;
        if (confirmAction)
          confirmAction();
      });
      return;
    }
    if (page == Fx) {
      const char *names[] = {"DRUM BUS", "PRIORITY DUCK", "DELAY",
                             "REVERB",   "ENSEMBLE",      "DRIVE"};
      int fx = std::clamp(int(v[8216]), 0, 5);
      header(names[fx]);
      const int order[][9] = {{8, 4, 1, 5, 2, 6, 7, 3, 0},
                              {8, 7, 0, 1, 2, 3, 4, 5, 6},
                              {1, 2, 3, 4, 0},
                              {4, 1, 5, 2, 3, 0},
                              {0, 1, 2, 3},
                              {0, 1, 2, 3}};
      for (int i = 0; i < std::min(9, int(v[8217])); i++)
        paramCell(order[fx][i], 36000, 85, v[8199] ? 91 : 69, i);
      if (v[8199]) {
        const char *hints[] = {
            "MIX shares one Drum Bus. SUBMIX processes Mix 1, Mix 2 and Direct "
            "separately.",
            "Duck Key sends drive the detector.",
            "Set Delay in Sends.",
            "Set Reverb in Sends.",
            "Set each path’s ENSEMBLE send in SYNTH → SENDS.",
            "Shapes the whole bank before feeding the sends."};
        txt({25, 65, 775, 87}, hints[fx], dim, 12, kLeftText);
        txt({25, 369, 775, 391},
            "D-pad selects  ·  SELECT adjusts  ·  Y resets", dim, 12,
            kLeftText);
      }
      fxFooter();
      return;
    }
    if (page == Clipboard) {
      header("COPY TO…");
      for (int i = 0; i < 8; i++)
        tab(
            cell(22, 76, 756, 44, 8, i), bankLabel(i), [=] { copyBank = i; },
            copyBank == i);
      for (int i = 0; i < 3; i++)
        act(
            cell(22, 144, 570, 40, 3, i),
            i == 0 ? "SOUND" : i == 1 ? "MIX" : "SENDS",
            [=] { copyParts ^= 1 << i; }, copyParts & (1 << i));
      act(
          {600, 144, 778, 184}, vary ? "VARIATION ON" : "EXACT",
          [this] { vary = !vary; }, vary);
      for (int i = 0; i < 6; i++)
        act(cell(22, 209, 756, 49, 6, i),
            bankLabel(copyBank) + ":" +
                (int(v[18100 + copyBank]) == 2 ? "P" : "N") +
                std::to_string(i + 1),
            [=] {
              cmd(95, copyBank * 6 + i, float(copyParts) / 7, vary ? 1 : 0);
            });
      txt({23, 273, 778, 319}, label(18205), accent);
      return;
    }
    if (page == Shortcuts) {
      header("KEYBOARD");
      static const char *lines[][2] = {
        {"M   MIXER", "S   SENDS"}, {"I   INSERTS", "F   FX"},
        {"B   BROWSE SOUNDS", "E   EDIT SOUND"}, {"L   SCENES", "C   CONTROL CLIP"},
        {"U   SETUP", "D   DAW"}, {"1   FIELD", "2   RINGS"},
        {"3   SPACE", "A   MIX ALL / BANKS"}, {"Q   EQ", "T   TEMPO"},
        {"G   SUBMIXES / CROSSFADE", "J   DJ44"},
        {"K   KEYBOARD", "ESC   BACK"}};
      for (int i=0;i<10;++i) for (int col=0;col<2;++col)
        txt(cell(26,72.+36*i,748,34,2,col),lines[i][col],ink,14,kLeftText);
      return;
    }
    if (page == Daw) {
      header("DAW");
      static const char *labels[] = {"PROGRAM CH 1", "LAUNCH", "ON PLAY", "CLIP CLOCK", "FX OUTS"};
      static const char *clock[] = {"TIME","1 BEAT","2 BEATS","4 BEATS","8 BEATS","16 BEATS"};
      static const char *launchGrid[] = {"NOW","BEAT","BAR"};
      for (int i=0; i<5; ++i) {
        int n=int(v[132096+i]);
        double x=24+151*i;
        txt({x,68,x+146,90},labels[i],dim,11);
        tab({x,92,x+146,132},i==1 ? launchGrid[n] : i==2 ? (n?"RESET":"RESUME") :
            i==3 ? clock[n] : n ? "ON":"OFF",
            [=]{cmd(180,i,float((n+1)%(i==1 ? 3 : i==3 ? 6 : 2)));},n);
      }
      static const char *names[] = {"OFF","BANK A","BANK B","BANK C","BANK D",
        "BANK E","BANK F","BANK G","BANK H","DRUM RTN","DUCK","DLY RTN","REV RTN"};
      for (int i=0; i<8; ++i) {
        double x=24+94*i;
        int d=int(v[132101+i]);
        vertical({x,157,x+89,351},"MACRO "+std::to_string(i+1), int(v[132109+i]),
                 [=](float a){f.uiParam(i+4,100*a);}, i+4);
        tab({x,356,x+89,391},names[d],[=]{cmd(180,i+5,float((d+1)%13));},d);
      }
      std::string status=v[132119]?"DAW CLOCK":"FREE / STOPPED";
      if(v[132117]) status+="     NEXT SCENE "+std::to_string(int(v[132117]));
      if(v[132118]) status+="     NEXT CLIP "+std::to_string(int(v[132118]));
      txt({24,402,775,429},status,dim,12,kLeftText);
      return;
    }
    if (page == Settings) {
      act({439,84,775,128}, "DAW", [this] { open(Daw); });
      header("SETTINGS");
      act(
          {24, 84, 424, 128}, v[8199] ? "HELP TEXT ON" : "HELP TEXT OFF",
          [this] { cmd(79); }, v[8199]);
      txt({24, 148, 775, 177}, "DRAW PRESSURE  /  Z", ink, 13, kLeftText);
      tab({24, 182, 393, 224}, "MOTION / PEN", [this] { cmd(32, 0); }, !v[8237]);
      tab({398, 182, 775, 224}, "FIXED 65%", [this] { cmd(32, 1); }, v[8237]);
      txt({24, 235, 775, 266},
          v[8237] ? "New strokes keep a constant width and contact level."
                  : "Slow strokes are broader. Fast strokes are finer. A pen can supply pressure.",
          dim, 13, kLeftText);
      txt({24, 276, 775, 304}, "AUDIO  /  " + std::to_string(f.latency()) +
          " SAMPLES LATENCY", ink, 13, kLeftText);
      txt({24, 307, 775, 332}, "RENDER PEAK  " + std::to_string(f.peakUs.load()) +
          " us     LATE BLOCKS  " + std::to_string(f.late.load()), dim, 13, kLeftText);
      txt({24, 334, 775, 359}, "DROPPED BLOCKS  " + std::to_string(f.dropped.load()) +
          "     EVENT OVERFLOW  " + std::to_string(f.overflow.load()), dim, 13, kLeftText);
      act({438,374,775,419},"KEYBOARD",[this] { open(Shortcuts); });
      act({24, 374, 271, 419}, "RESET COUNTERS", [this] { f.clearReport(); });
      return;
    }
    if (page == Pitch) {
      const char *titles[] = {"ROOT", "LOW OCTAVE", "OCTAVE RANGE", "SCALE"};
      header(titles[pitchField]);
      int n = pitchField == 0 ? 12
                              : pitchField == 1 ? 9 - int(v[18002])
                                                : pitchField == 2 ? 3 : 14;
      for (int i = 0; i < n; i++) {
        auto str = pitchField == 3
                       ? label(15200 + 74 * i)
                       : pitchField == 0
                             ? label(14100 + 74 * i)
                             : std::to_string(i + (pitchField == 2 ? 2 : 0));
        act(
            cell(24, 78 + i / 4 * 52, 752, 46, 4, i % 4), str,
            [=] {
              cmd(92, pitchField * 16 + i);
              close();
            },
            i == int(v[18000 + pitchField]) - (pitchField == 2 ? 2 : 0));
      }
      return;
    }
    if (page == Library) {
      libraryPage();
      return;
    }
  }
  void copy(bool fromBrowser = false) {
    copyBank = bank();
    copyParts = 1;
    vary = false;
    cmd(93, fromBrowser ? 1 : 0);
    open(Clipboard);
  }
  void sceneButtons(bool compact) {
    int current = std::max(0, scenePage);
    double x = compact ? 817 : 22, y = compact ? 212 : 84,
           w = compact ? 416 : 660;
    for (int i = 0; i < 6; i++) {
      int id = current * 6 + i;
      if (id >= int(v[7]))
        continue;
      std::string idx = (id < 9 ? "0" : "") + std::to_string(id + 1);
      auto r = cell(x, y + (i / 3) * 52, w, 43, 3, i % 3);
      fill(r, id == int(v[8]) ? rgb(0x354955) : rgb(0x2a3641));
      txt(r, idx + " / " + upper(label(9300 + i * 74)),
          id == int(v[8]) ? accent : ink, 12);
      hits.push_back({r, [=] { cmd(82, id); }, {}, {}});
    }
    double side = x + w + 4;
    for (int k = 0; k < 2; k++)
      act({side, y + k * 52, side + (compact ? 61 : 88), y + 43 + k * 52},
          k ? "›" : "‹", [=] {
            scenePage = std::clamp(current + (k ? 1 : -1), 0,
                                   std::max(0, (int(v[7]) - 1) / 6));
            cmd(81, scenePage);
          });
    if (!compact)
      act({22, 211, 204, 253}, "UPDATE", [this] { cmd(21); });
  }
  bool groupBlend = false;
  bool timelineDrag = false;
  void groupTimeline(CRect r, bool isShape) {
    fill(r, panel);
    stroke(r.getTopLeft(), r.getTopRight(), line);
    double x = r.left + 7, y = r.top + 8, right = r.right - 7;
    txt({x, y - 7, x + 38, y + 7}, isShape ? "SCALE" : "X", accent, 10, kLeftText);
    double labelX = x + (isShape ? 40 : 16);
    txt({labelX, y - 7, labelX + 50, y + 7}, isShape ? "ANGLE" : "Y", dim, 10, kLeftText);
    double t = std::min(v[8226], v[8225]);
    std::string amount = v[8227] ? "REC" : !v[8225] ? "NO TAKE"
        : fixed(t * .001, 1) + " / " + fixed(v[8225] * .001, 1) + "s";
    txt({right - 146, y - 7, right, y + 7}, amount, v[8227] ? record : ink, 10, kRightText);
    double bottom = r.bottom - 5, top = r.top + 18;
    stroke({x, bottom}, {right, bottom}, line);
    if (v[8225] > 0) {
      for (int axis = 1; axis >= 0; axis--) {
        auto samples = &v[(isShape ? 19750 : 19848) + axis * 49];
        auto limits = std::minmax_element(samples, samples + 49);
        double low = *limits.first, range = *limits.second - low;
        auto point = [&](int i) {
          double a = range < .0001 ? .5 : (samples[i] - low) / range;
          return CPoint(x + i * (right - x) / 48, bottom - a * (bottom - top));
        };
        for (int i = 1; i <= 48; i++)
          stroke(point(i - 1), point(i), axis ? dim : accent);
      }
      double head = x + (right - x) * t / v[8225];
      stroke({head, top - 2}, {head, bottom}, accent, 2);
    }
    if (v[8224]) {
      touch(r, [this, isShape](CPoint p) {
        cmd(170, timelineDrag ? (isShape ? 4 : 2) : 0, p.x / 483, -p.y / 320);
        timelineDrag = true;
      });
      hits.back().exclusive = true;
    }
  }
  void groupPanel(double x, double w) {
    for (int j = 0; j < 4; j++)
      tab(cell(x, 209, w, 41, 6, j), "G" + std::to_string(j + 1),
          [=] { cmd(48, j); }, j == int(v[8209]));
    act(cell(x, 209, w, 41, 6, 4), groupBlend ? "MOTION" : "BLEND",
        [this] { groupBlend = !groupBlend; });
    act(cell(x, 209, w, 41, 6, 5), "UNASSIGN", [this] {
      if (v[8224]) cmd(171);
    }, false, v[8224] ? ink : dim);
    bool live = v[8225] && !v[8227];
    if (groupBlend) {
      bool valid = v[8224] >= 2;
      for (int i = 0; i < 2; i++) {
        int n = int(v[8231 + i]);
        std::string source = n < 0 ? "—" : "P" + std::to_string(n + 1);
        act(cell(x, 254, w, 40, 2, i), (i ? "TO " : "FROM ") + source,
            [=] { if (valid) cmd(174, i); }, false, valid ? pathColor(n) : dim);
      }
      auto first = std::make_shared<bool>(true);
      rail({x, 299, x + w, 339}, "MIX " + fixed(v[8233] * 100, 0) + "%", 96,
           v[8233], [=](float a) {
             cmd(175, *first ? 0 : 1, a);
             *first = false;
           }, valid);
      txt({x, 340, x + w, 366},
          valid ? "Follows " + bankLabel(bank()) + ":P" +
                      std::to_string(int(v[8231]) + 1) + " playhead"
                : "Assign two recorded paths to blend", dim, 11, kLeftText);
      return;
    }
    groupTimeline({x, 254, x + 320, 294}, true);
    groupTimeline({x, 298, x + 320, 338}, false);
    act(cell(x, 254, w, 40, 6, 4), v[8228] ? "PAUSE" : "PLAY",
        [=] { if (live) cmd(172); }, false, live ? ink : dim);
    act(cell(x, 254, w, 40, 6, 5), "CLEAR",
        [=] { if (live) cmd(172, 1); }, false, live ? ink : dim);
    auto first = std::make_shared<bool>(true);
    double speed = std::clamp(double(v[8229]), .25, 4.);
    rail({x, 342, x + 239, 376}, "RATE " + fixed(speed, 2) + "×", 101,
         (std::log2(speed) + 2) / 4, [=](float a) {
           cmd(173, *first ? 0 : 1, a);
           *first = false;
         }, live);
    act({x + 243, 342, x + 320, 376}, directions[std::clamp(int(v[8230]), 0, 2)],
        [=] { if (live) cmd(172, 2); }, false, live ? ink : dim);
  }
  void lowerPanel() {
    const double x = 817, w = 483;
    int b = bank(), l = lane(), m = mode();
    const std::string top[] = {"LANES",
                               "GROUPS",
                               "CREATE",
                               "SCENES",
                               "SETUP",
                               modes[m],
                               "BANK " + bankLabel(b)};
    for (int i = 0; i < 7; i++)
      tab(
          cell(x, 7, w, 42, 7, i, 4), top[i],
          [=] {
            lower = i;
            close();
            setup = 0;
            cmd(46, lower == 1);
          },
          lower == i);
    for (int i = 0; i < 3; i++)
      tab(
          cell(x, 52, w - 76, 41, 3, i, 5),
          i == 0 ? "FIELD" : i == 1 ? "RINGS" : "SPACE",
          [=] {
            surf = i;
            cmd(42, i);
            close();
          },
          surf == i);
    act({x + w - 71, 52, x + w, 93}, v[3] ? "PAUSE" : "RUN",
        [this] { cmd(6); }, v[3] != 0, accent);
    for (int i = 0; i < 6; i++) {
      auto r = cell(x, 102, w, 51, 6, i, 4);
      auto col = pathColor(i);
      fill(r, panel);
      int group = int(v[data(i) + 78]);
      bool member = group == int(v[8209]);
      bool selected = lower == 1 ? member : i == l;
      fill({r.left, r.top, r.right, r.top + (selected ? 2 : 1)},
           selected ? col : line);
      if (group >= 0 && v[data(i) + 74])
        txt({r.left + 36, r.top + 1, r.right - 4, r.top + 22},
            "G" + std::to_string(group + 1), lower == 1 && member ? accent : dim,
            12, kRightText);
      txt({r.left + 5, r.top + 1, r.right - 4, r.top + 22},
          "P" + std::to_string(i + 1), col, 12, kLeftText);
      if (v[DJ]) txt({r.left+20,r.top+1,r.right-20,r.top+22},
                     label(DJ+410+i*8),accent,11);
      double bottom = r.bottom - 6, left = r.left + 6, right = r.right - 6;
      stroke({left, bottom}, {right, bottom}, line);
      int d = data(i);
      if (v[d + 74]) {
        for (int j = 1; j <= 32; j++)
          stroke({left + (right - left) * (j - 1) / 32,
                  bottom - 22 * v[d + 82 + j]},
                 {left + (right - left) * j / 32, bottom - 22 * v[d + 83 + j]},
                 col);
        double pos = left + (right - left) * v[8120 + i];
        stroke({pos, r.top + 22}, {pos, bottom},
               v[16 + i * 200 + 3] ? ink : dim);
      }
      hits.push_back({r,
                      [=] {
                        cmd(2, i);
                        if (lower == 1)
                          cmd(47, i);
                      },
                      {},
                      {}});
      r.offset(0, 53);
      r.bottom = 195;
      bool playing = v[19 + i * 200];
      bool target = i == l && surf == 0 && !v[d + 74];
      int state = int(v[8240 + i]);
      fill(r, playing || target ? active : panel);
      std::string transport = state == 2 ? "● REC" : state == 1 ? "LIVE"
          : !v[d + 74] ? (target ? "TARGET" : "EMPTY")
          : (std::string(playing ? "Ⅱ " : state == 3 ? "HELD " : "▶ ") +
             fixed(v[d + 74] / 1000, 1) + "S");
      txt(r, transport, v[d + 74] || state || target ? col : dim, 13, kCenterText, true);
      hits.push_back({r,
                      [=] {
                        cmd(2, i);
                        cmd(7);
                      },
                      {},
                      {}});
    }
    if (lower == 6) {
      for (int i = 0; i < 8; i++)
        act(
            cell(x, 209 + i / 4 * 48, w, 40, 4, i % 4), bankLabel(i),
            [=] {
              cmd(1, i);
              close();
            },
            b == i);
      const int order[] = {3, 0, 2, 1};
      for (int j = 0; j < 5; j++)
        act(
            cell(x, 312, w, 40, 5, j), j == 4 ? "MIX ALL" : modes[order[j]],
            [=] {
              if (j == 4)
                open(BankMix);
              else {
                cmd(9, order[j]);
                close();
              }
            },
            j < 4 && m == order[j]);
    } else if (lower == 5 && m != 3) {
      const char *tabs[] = {"SOUND", "MIX", "EQ", "INS", "SENDS", "FX", "BPM"};
      Page pages[] = {Performance, Mix, Eq, Insert, Sends, Performance, Tempo};
      for (int j = 0; j < 7; j++)
        tab(
            cell(x, 208, w, 42, 7, j),
            j == 6 ? "BPM " + bpmText(1) : tabs[j],
            [=] {
              noteTab = j;
              selectedInsert = 0;
              open(pages[j]);
            },
            noteTab == j);
      if (noteTab == 5) {
        const int drum[] = {1, 0, 2, 3, 6}, synth[] = {5, 4, 2, 3, 1, 6};
        const char *labels[] = {"DRUM",     "DUCK KEY", "DELAY",    "REVERB",
                                "ENSEMBLE", "DRIVE",    "HIGH PASS"};
        int count = m == 2 ? 6 : 5;
        for (int j = 0; j < count; j++) {
          int id = (m == 2 ? synth : drum)[j];
          tab(
              cell(x, 264, w, 42, count, j, 5), labels[id],
              [=] {
                if (id == 6)
                  open(HighPass);
                else {
                  cmd(84, id);
                  open(Fx);
                  focus = id < 2 ? 8 : id == 2 ? 1 : id == 3 ? 4 : 0;
                }
              },
              id == 6 ? page == HighPass : page == Fx && int(v[8216]) == id);
        }
        act(cell(x, 320, w, 42, count, 0, 5),
            "OUTPUT " + std::to_string(int(v[5])) + "%",
            [this] { open(Output); });
      } else if (noteTab == 0) {
        if (m == 2) {
          std::string a[] = {"ROOT " + label(14100 + 74 * int(v[18000])),
                             "LOW OCT " + std::to_string(int(v[18001])),
                             std::to_string(int(v[18002])) + " OCTAVES",
                             label(15200 + 74 * int(v[18003])),
                             v[8208] ? "KEYS" : "DRAW"};
          const int edges[] = {0, 77, 157, 243, 414, 483};
          for (int j = 0; j < 5; j++)
            act({x + edges[j], 265, x + edges[j + 1] - 3, 305}, a[j], [=] {
              if (j == 4)
                cmd(76);
              else {
                pitchField = j;
                open(Pitch);
              }
            });
        } else
          for (int i = 0; i < 6; i++)
            tab(
                cell(x, 263, w, 42, 6, i), "N" + std::to_string(i + 1),
                [=] {
                  cmd(41, i);
                  if (page == Browser)
                    cmd(49);
                },
                i == node());
        const std::string labels[] = {
            "EDIT " + std::string(m == 2 ? "P" : "N") +
                std::to_string(node() + 1),
            v[8198] ? "DONE" : "MOVE CELLS", "BROWSE SOUNDS", "CLIPS"};
        for (int j = 0; j < 4; j++)
          act(
              cell(x, 318, w, 40, 4, j), labels[j],
              [=] {
                if (j == 0) {
                  open(Engine);
                  cmd(54, 0);
                }
                if (j == 1) {
                  cmd(77);
                  surf = 0;
                  cmd(42, 0);
                  close();
                }
                if (j == 2)
                  open(Browser);
                if (j == 3)
                  showClips();
              },
              j == 1 && v[8198], j == 1 ? accent : ink, j == 1);
      }
    } else if (lower == 5) {
      const std::string tools[] = {v[42000] ? "14-BIT CC" : "7-BIT CC",
                                   v[42001] ? "SPATIAL ON" : "SPATIAL OFF",
                                   "CC ASSIGNMENTS", "MIDI MONITOR"};
      for (int j = 0; j < 4; j++)
        act(
            cell(x, 210, w, 42, 4, j), tools[j],
            [=] {
              if (j == 0)
                cmd(132);
              else if (j == 1)
                cmd(133);
              else if (j == 2) {
                cmd(135);
                ccLane = lane();
                open(CcMap);
              } else
                open(MidiMonitor);
            },
            j == 1 && v[42001]);
      txt({x + 6, 257, x + w, 300},
          "PATH CH " + std::to_string(int(v[42011 + 3 * b])) +
              "   /   SPATIAL CH " + std::to_string(int(v[42012 + 3 * b])),
          ink, 13, kLeftText);
      act(cell(x, 312, w, 42, 3, 0), "CC OUTPUT", [this] { open(CcOutput); });
      act(cell(x, 312, w, 42, 3, 1), "MOD MAP", [this] { beginMap(false); });
      act(cell(x, 312, w, 42, 3, 2), "CHANNELS", [this] {
        channelSlot = -1;
        open(CcChannels);
      });
    } else if (lower == 0) {
      const char *labels[] = {"PATH", "SCALE / ROTATE", "XY"};
      for (int j = 0; j < 3; j++)
        tab(
            cell(x, 206, w, 42, 3, j), labels[j], [=] { laneTab = j; },
            laneTab == j);
      int d = data(l);
      if (laneTab == 0) {
        txt({x, 257, x + 330, 289},
            "POSITION    " + fixed(v[8120 + l] * v[d + 74] / 1000., 1) + " / " +
                fixed(v[d + 74] / 1000., 1) + "s",
            ink, 13, kLeftText);
        act({x + 348, 254, x + w, 291}, "DELETE LANE", [this] {
          confirm(
              "Delete selected lane?", [this] { cmd(67); }, Performance);
        });
        if (m == 3)
          slider({x, 298, x + 253, 352}, "RATE", fixed(v[d + 75], 2) + "×",
                 .5 + .25 * std::log2(std::max(.25f, v[d + 75])),
                 [this](float z) { cmd(69, 0, z); });
        else
          rateControl({x, 298, x + 253, 352}, l,
                      m == 2 && v[40700 + 4 * l] >= 0, true);
        act({x + 258, 299, x + 368, 345},
            directions[std::clamp(int(v[d + 76]), 0, 2)], [this] { cmd(70); });
        act({x + 373, 299, x + w, 345},
            m == 2 && v[40700 + 4 * l] >= 0
                ? "PERC LINK"
                : grid[std::clamp(int(v[d + 77]), 0, 4)],
            [=] {
              if (m == 2)
                linkPage(l, Performance);
              else
                cmd(71, (int(v[d + 77]) + 1) % 5);
            });
      } else {
        for (int k = 0; k < 2; k++) {
          double z = laneTab == 2
                         ? .5 + v[d + 79 + k] / 4
                         : k == 0
                               ? (std::log2(std::max(.125f, v[d + 82])) + 3) / 5
                               : .5 + v[d + 81] / 6.28318;
          slider(cell(x, 264, w, 64, 2, k),
                 laneTab == 2 ? (k ? "Y" : "X") : (k ? "ANGLE" : "SCALE"),
                 fixed(laneTab == 2 ? v[d + 79 + k]
                                    : k ? v[d + 81] * 57.2958 : v[d + 82],
                       2),
                 z, [=](float a) { cmd(laneTab == 2 ? 75 : 74, k, a); });
          auto apply = hits.back().drag;
          auto began = std::make_shared<bool>(false);
          hits.back().drag = [=](CPoint p) {
            if (!*began) {
              cmd(124, laneTab == 2);
              *began = true;
            }
            apply(p);
          };
          hits.back().release = [this] { cmd(125); };
          hits.back().cancel = [this] { cmd(125, 1); };
          hits.back().exclusive = true;
        }
        act(cell(x + 245, 334, 238, 34, 2, 0), "NORM Z", [this] { cmd(72); });
        act(cell(x + 245, 334, 238, 34, 2, 1), "RESET", [this] { cmd(73); });
      }
    } else if (lower == 1) {
      groupPanel(x, w);
    } else if (lower == 2) {
      const char *titles[] = {"RANDOM PATH", "LINE", "POLYGON", "FILL EMPTY"};
      for (int k = 0; k < 4; k++)
        act(cell(x, 213, w, 43, 4, k), titles[k], [=] {
          if (k == 3)
            cmd(68, 0, .45);
          else {
            shape = k;
            points.clear();
            close();
            surf = 0;
            cmd(42, 0);
          }
        });
      if (shape >= 0) {
        slider({x, 264, x + 231, 317}, "NEXT Z", fixed(zDepth * 100, 0) + "%",
               zDepth, [this](float z) { zDepth = z; });
        slider({x + 238, 264, x + w, 317}, "DURATION",
               fixed(duration / 1000., 1) + " s", (duration - 250) / 15750.,
               [this](float z) { duration = 250 + int(z * 63) * 250; });
        for (int k = 0; k < 3; k++)
          act(cell(x, 323, w, 38, 3, k),
              k == 0 ? "UNDO POINT" : k == 1 ? "MAKE LOOP" : "CANCEL", [=] {
                if (k == 0 && !points.empty())
                  points.pop_back();
                if (k == 1)
                  makePath();
                if (k == 2)
                  shape = -1;
              });
      }
    } else if (lower == 3) {
      sceneButtons(true);
      const char *titles[] = {"SAVE AS", "UPDATE", "DUPLICATE", "LIBRARY",
                              "CHAINS"};
      for (int k = 0; k < 5; k++)
        act(cell(x, 317, w, 40, 5, k), titles[k], [=] {
          if (k == 0)
            nameItem(1, "Scene " + std::to_string(int(v[7]) + 1));
          if (k == 1)
            cmd(21);
          if (k == 2)
            nameItem(2, label(7980) + " copy");
          if (k == 3) {
            libraryChecks.clear();
            open(Library);
          }
          if (k == 4)
            showChains();
        });
    } else if (lower == 4) {
      auto setupButton = [&](int row, int i, std::string name, Fn fn,
                             bool enabled = true) {
        act(cell(x, 209 + 54.2 * row, w, 41.5, 4, i, 5), name,
            enabled ? fn : Fn{}, false, enabled ? ink : dim);
      };
      setupButton(0, 0, setup == 1 ? "BACK" : "FILES", [this] {
        setup = setup == 1 ? 0 : 1;
        close();
      });
      setupButton(0, 1, "SETTINGS", [this] { open(Settings); });
      setupButton(0, 2, page == Output ? "BACK" : "OUTPUT", [this] {
        if (page == Output)
          close();
        else
          open(Output);
      });
      setupButton(0, 3, "RECORD",
                  [this] { feedback = "Record on the DAW track"; });
      if (setup == 1) {
        act(cell(x, 263, w, 42, 2, 0, 5), "LOAD PROJECT",
            [this] { dialog(Open); });
        act(cell(x, 263, w, 42, 2, 1, 5), "SAVE PROJECT",
            [this] { dialog(Save); });
      } else {
        setupButton(1, 0, setup == 2 ? "BACK" : "MIDI I/O", [this] {
          setup = setup == 2 ? 0 : 2;
          close();
        });
        setupButton(1, 1, "MIDI LEARN", [this] { beginMap(true); });
        setupButton(1, 2, "DJ44", [this] { open(Dj44); });
        setupButton(1, 3, "MIDI MONITOR", [this] { open(MidiMonitor); });
        if (setup == 2) {
          act(cell(x, 318, w, 42, 2, 0, 5),
              m == 3 ? ccOutputLabel()
                     : v[8119] == 0 ? "INTERNAL"
                                    : v[8119] == 1 ? "MIDI NOTE" : "BOTH",
              [=] {
                if (m == 3)
                  open(CcOutput);
                else
                  cmd(25);
              });
          act(cell(x, 318, w, 42, 2, 1, 5), "CHANNELS", [this] {
            channelSlot = -1;
            open(CcChannels);
          });
        }
      }
    }
    std::string status = modes[m];
    if (m == 3)
      status += std::string("  /  ") + ccOutputLabel();
    else {
      if (v[8222])
        status += (v[8223] ? "  /  DAW " : "  /  WAIT ") + bpmText() + " BPM";
      else if (m == 0)
        status += "  /  " + bpmText() + " BPM";
      status += v[8119] == 0 ? "  /  OUT INT"
                : v[8119] == 1 ? "  /  OUT MIDI" : "  /  OUT BOTH";
    }
    if (v[DJ]) {
      auto compact = [&](int at) {
        auto name = label(at);
        auto split = name.find(" · ");
        if (split != std::string::npos) name.replace(split, 4, "/");
        auto mute = name.find(" MUTE");
        if (mute != std::string::npos) name.replace(mute, 5, " M");
        return name;
      };
      status = "L " + compact(DJ+90) + "   R " + compact(DJ+170);
    }
    txt({x, lower == 1 ? 377. : 371., x + 250, 398}, status, dim, 10, kLeftText);
    std::string help =
        feedback.empty()
            ? (v[8199] ? (shape >= 0 && lower == 2 ? "Tap the vertices"
                                                   : "Tap a lane to edit")
                       : "")
            : feedback;
    if (lower == 1 && feedback.empty() && v[8199])
      help = "Click path traces to assign";
    if (v[8248] && v[3] && feedback.empty() && v[8199]) help = "Following DAW Play";
    if (v[8235] && !v[8246])
      help = "Z " + fixed(v[8236], 2) + (v[8237] ? "   FIXED" : "   CONTACT");
    else if (v[8238])
      help = "Waiting for PERC phrase";
    else if (v[8192] && v[8193] && lower != 1 && !v[8246] && !surf)
      help = "Select a recorded path";
    else if (v[8192] && !v[8193] && lower == 1)
      help = "Use Controls for group motion";
    else if (v[8192] && v[8198])
      help = "Exit Move Cells to draw";
    else if (v[8247] && (v[8192] || v[3]) && feedback.empty())
      help = "Waiting for DAW audio";
    else if (v[8192] && v[8246] && !v[8235] && v[8199])
      help = "Drag XY   ·   Shift-drag to turn";
    else if (v[8192] && !v[8193] && !surf && !(m == 2 && v[8208]) && feedback.empty()) {
      int next = l;
      if (v[data(l) + 74])
        for (next = 0; next < 6 && v[data(next) + 74]; ++next) {}
      if (next == 6)
        help = "All six paths in use";
      else if (v[8199])
        help = "Next path   ·   P" + std::to_string(next + 1);
    }
    auto clockNow=std::chrono::steady_clock::now();
    if (v[DJ] && clockNow < cueUntil && !sceneCue.empty())
      help = "LOAD  " + sceneCue;
    if (v[DJ] && clockNow < pickupUntil && !pickupHelp.empty()) help=pickupHelp;
    if (v[8239]) {
      const char *warning[] = {"", "All six paths in use", "Too short  ·  draw for 80 ms",
                               "Select a recorded path", "PERC Link exceeds 4 min"};
      help = warning[std::clamp(int(v[8239]), 0, 4)];
    }
    txt({x + 250, lower == 1 ? 377. : 372., x + w, 400}, help, v[8239] ? record : dim, 11, kRightText);
    stroke({x, 401}, {x + w, 401}, line);
    const int edges[] = {0, 115, 187, 244, 300, 394, 483};
    std::string foot[] = {v[8238] ? "WAIT PHRASE" : v[8192] ? "● CAPTURE ON" : "CAPTURE OFF",
                          v[8193] ? "CONTROLS"
                                  : m == 2 && v[8208] ? "NOTES" : "PATH",
                          "UNDO",
                          "REDO",
                          "CLIPBOARD",
                          "CLEAR BANK"};
    for (int j = 0; j < (lower == 0 ? 6 : 5); j++) {
      if (j == 0 && v[8192]) {
        CRect r{x, 404, x + edges[1] - 4, 445};
        fill(r, record);
        txt(r, foot[0], back, 14, kCenterText, true);
        hits.push_back({r, [this] { cmd(40); }, {}, {}});
        continue;
      }
      act(
          {x + edges[j], 404, x + edges[j + 1] - 4, 445}, foot[j],
          [=] {
            if (j == 0)
              cmd(40);
            if (j == 1)
              cmd(43);
            if (j == 2 || j == 3)
              cmd(66, j - 2);
            if (j == 4)
              open(SystemClipboard);
            if (j == 5)
              confirm(
                  "Clear this bank’s paths?", [this] { cmd(67, 1); },
                  Performance);
          },
          false, j == 5 ? record : ink);
    }
  }

  int shape = -1, duration = 4000, nameOp = 0, chainSelected = -1,
      chainOffset = 0, chainStep = 0;
  float zDepth = .65f;
  std::vector<CPoint> points;
  bool naming = false, chains = false;
  std::string inputName;
  void nameItem(int op, std::string initial) {
    nameOp = op;
    inputName = initial;
    naming = true;
    if (getFrame())
      getFrame()->setFocusView(this);
  }
  void saveName() {
    if (inputName.empty())
      return;
    if (nameOp == 8) {
      pendingChainName = inputName;
      naming = false;
      return;
    }
    bool ok = f.named(nameOp, inputName);
    if (ok) {
      naming = false;
      feedback = "Saved " + inputName;
    } else
      feedback = f.message();
  }
  enum class ChainPage { List, Edit, Add, Duration, Cue, Delete };
  ChainPage chainPage = ChainPage::List;
  std::string pendingChainName;
  void showChains() {
    close();
    chains = true;
    chainPage = ChainPage::List;
    cmd(110);
  }
  void chainPanel() {
    const bool list = chainPage == ChainPage::List;
    const int total = int(v[32200]), steps = int(v[32201]),
              activeChain = int(v[32202]);
    const int first = int(v[32205]), start = int(v[32207]);
    const std::string title =
        pendingChainName.empty() ? label(32700) : pendingChainName;
    txt({25, 16, 584, 62},
        list ? "CHAINS"
             : chainPage == ChainPage::Add
                   ? "ADD SCENE"
                   : chainPage == ChainPage::Duration
                         ? "STEP DURATION"
                         : chainPage == ChainPage::Cue ? "STEP CUE"
                                                       : "SCENE CHAIN",
        ink, 16, kLeftText);
    act({626, 18, 775, 61},
        list || chainPage == ChainPage::Edit ? "CLOSE VIEW" : "BACK", [=] {
          if (list || chainPage == ChainPage::Edit)
            close();
          else
            chainPage = ChainPage::Edit;
        });
    stroke({25, 63}, {775, 63}, line);
    if (chainPage == ChainPage::Delete) {
      txt({25, 120, 775, 176}, "Delete " + title + "?", ink, 16);
      act({25, 222, 395, 270}, "CANCEL",
          [this] { chainPage = ChainPage::Edit; });
      act({401, 222, 775, 270}, "DELETE", [this] {
        cmd(144);
        chainPage = ChainPage::List;
      });
      return;
    }
    if (chainPage == ChainPage::Add) {
      int scenes = int(v[7]);
      if (!scenes)
        txt({25, 114, 775, 204}, "Save a scene first", dim);
      for (int row = 0; row < 6 && scenePage * 6 + row < scenes; row++)
        act({25, 78. + row * 49, 681, 120. + row * 49}, label(9300 + 74 * row),
            [=] {
              cmd(113, scenePage * 6 + row);
              chainPage = ChainPage::Edit;
            });
      for (int k = 0; k < 2; k++)
        act({689, 78. + k * 141, 775, 213. + k * 141}, k ? "›" : "‹", [=] {
          scenePage = std::clamp(scenePage + (k ? 1 : -1), 0,
                                 std::max(0, (scenes - 1) / 6));
          cmd(81, scenePage);
        });
      return;
    }
    if (chainPage == ChainPage::Duration || chainPage == ChainPage::Cue) {
      int at = 32360 + (chainStep % 4) * 80;
      if (chainStep < first || chainStep >= std::min(first + 4, steps)) {
        chainPage = ChainPage::Edit;
        return;
      }
      txt({25, 75, 775, 116}, label(at), ink, 15, kLeftText);
      if (chainPage == ChainPage::Duration) {
        int repeats = int(v[at + 76]);
        act(
            {25, 125, 393, 171}, "BEATS", [=] { cmd(141, chainStep, 0); },
            !repeats);
        if (!v[at + 78])
          act(
              {400, 125, 775, 171}, "PHRASES",
              [=] { cmd(141, chainStep, std::max(1, repeats)); }, repeats > 0);
        slider({25, 200, 775, 290}, repeats ? "PHRASE REPEATS" : "BEATS",
               repeats ? std::to_string(repeats) : fixed(v[at + 75] / 4, 2),
               (repeats ? repeats - 1 : v[at + 75] - 1) /
                   (repeats ? 63.f : 511.f),
               [=](float value) {
                 cmd(repeats ? 141 : 146, chainStep,
                     1 + std::round(value * (repeats ? 63 : 511)));
               });
      } else {
        int fade = int(v[at + 77]);
        slider(
            {25, 125, 775, 202}, "CROSSFADER",
            fade < 0 ? "SCENE" : std::to_string(fade) + "%", (fade + 1) / 101.f,
            [=](float val) { cmd(142, chainStep, std::round(val * 101) - 1); });
        for (int bank = 0; bank < 8; bank++) {
          int clip = int(v[32800 + (chainStep % 4) * 8 + bank]);
          act(cell(25, 215 + 66 * (bank / 4), 750, 58, 4, bank % 4),
              bankLabel(bank) + "  /  " +
                  (clip == 0
                       ? "SCENE"
                       : clip == 5 ? "OFF" : "CLIP " + std::to_string(clip)),
              [=] { cmd(143, chainStep * 8 + bank, (clip + 1) % 6); });
        }
      }
      act({579, 387, 775, 432}, "DONE",
          [this] { chainPage = ChainPage::Edit; });
      return;
    }
    auto stopExit = [this] {
      cmd(117, 3);
      close();
    };
    if (list) {
      act({25, 74, v[32206] >= 0 ? 398. : 775., 115}, "NEW CHAIN", [this] {
        pendingChainName.clear();
        cmd(112);
        chainStep = chainOffset = 0;
        chainPage = ChainPage::Edit;
      });
      if (v[32206] >= 0)
        act({403, 74, 775, 115}, "STOP & EXIT", stopExit);
    } else {
      txt({25, 70, 391, 114}, title, ink, 14, kLeftText);
      stroke({25, 113}, {391, 113}, line);
      hits.push_back({{25, 70, 391, 114}, [=] { nameItem(8, title); }, {}, {}});
      act({398, 74, 518, 115}, "ADD SCENE", [this] {
        scenePage = 0;
        cmd(81, 0);
        chainPage = ChainPage::Add;
      });
      act({524, 74, 644, 115}, "ADD REST", [this] { cmd(114); });
      act({650, 74, 775, 115}, "CHAIN LIST", [this] {
        cmd(110);
        chainPage = ChainPage::List;
      });
    }
    const char *icons[] = {"▶", "Ⅱ", "■", "↤", "↻"};
    const unsigned colors[] = {0x9be875, 0xffcc70, 0xff8490, 0xd2a9ff,
                               0x81c5ff};
    const int ops[] = {1, 2, 3, 0, 4};
    for (int j = 0; j < 5; j++) {
      auto r = cell(25, 128, 750, 47, 5, j, 4);
      bool enabled = j == 0
                         ? steps > 0
                         : j == 4 ? (total > 0 || !list) : int(v[32206]) >= 0;
      auto color = rgb(colors[j]);
      bool lit = enabled && (j < 4 || v[32204]);
      fill(r, lit ? color : rgb((colors[j] >> 1) & 0x7f7f7f));
      txt(r, icons[j], lit ? back : ink, 24, kCenterText, true);
      if (enabled)
        hits.push_back({r, [=] { cmd(117, ops[j]); }, {}, {}});
    }
    int playing = int(v[32206]);
    txt({25, 177, 775, 201},
        playing >= 0
            ? (std::string(v[32203] ? "Playing" : "Paused") + "   ·   " +
               std::to_string(playing + 1) + " / " + std::to_string(steps))
            : steps ? "Stopped" : "",
        dim, 12, kLeftText);
    if (list) {
      for (int i = start; i < std::min(start + 4, total); i++) {
        int row = i - start;
        double y = 211 + row * 50;
        auto name = label(31800 + row * 74);
        tab(
            {25, y, 644, y + 45}, name,
            [=] {
              pendingChainName.clear();
              cmd(111, i, 1);
              cmd(117, 1);
            },
            i == activeChain);
        act({651, y, 775, y + 45}, "EDIT", [=] {
          pendingChainName.clear();
          cmd(111, i);
          chainStep = 0;
          chainPage = ChainPage::Edit;
        });
      }
      if (total > 4)
        for (int j = 0; j < 2; j++)
          act(cell(25, 408, 750, 31, 2, j), j ? "›" : "‹",
              [=] { cmd(145, start + (j ? 4 : -4)); });
      return;
    }
    for (int i = first; i < std::min(first + 4, steps); i++) {
      int row = i - first;
      double y = 210 + row * 44;
      int at = 32360 + (i % 4) * 80;
      int repeat = int(v[at + 76]);
      txt({25, y, 242, y + 39}, std::to_string(i + 1) + "  " + label(at), ink,
          12, kLeftText);
      act({246, y, 298, y + 39}, "−", [=] { cmd(115, i, 0); });
      act({303, y, 415, y + 39},
          repeat ? "PHRASE ×" + std::to_string(repeat)
                 : fixed(v[at + 75] / 4, 2) + " BEATS",
          [=] {
            chainStep = i;
            chainPage = ChainPage::Duration;
          });
      act({419, y, 471, y + 39}, "+", [=] { cmd(115, i, 1); });
      act({475, y, 542, y + 39}, "CUE", v[at + 78] ? Fn{} : Fn([=] {
            chainStep = i;
            chainPage = ChainPage::Cue;
          }));
      act({546, y, 594, y + 39}, "↑", [=] { cmd(140, i, -1); });
      act({599, y, 647, y + 39}, "↓", [=] { cmd(140, i, 1); });
      act({652, y, 775, y + 39}, "REMOVE", [=] { cmd(116, i); });
    }
    if (steps > 4)
      for (int j = 0; j < 2; j++)
        act(cell(25, 387, 750, 21, 2, j), j ? "↓" : "↑",
            [=] { cmd(119, std::max(0, first + (j ? 4 : -4))); });
    act({25, 412, 270, 445}, "SAVE", [=] { nameItem(5, title); });
    if (activeChain >= 0)
      act({277, 412, 522, 445}, "DELETE CHAIN",
          [this] { chainPage = ChainPage::Delete; });
    if (playing >= 0)
      act({529, 412, 775, 445}, "STOP & EXIT", stopExit);
  }
  void makePath() {
    if (shape < 0 || points.size() < size_t(shape == 2 ? 3 : 2))
      return;
    cmd(101, shape, zDepth);
    for (auto p : points)
      cmd(102, 0, p.x, p.y);
    cmd(103, duration);
    shape = -1;
    points.clear();
  }
  void dialog(FileAction act) {
    if (picker)
      return;
    bool save = act == Save || act == Marked;
    picker = owned(CNewFileSelector::create(
        getFrame(), save ? CNewFileSelector::kSelectSaveFile
                         : CNewFileSelector::kSelectFile));
    if (!picker)
      return;
    picker->setTitle(act == Marked ? "Save WAV copy"
                                   : save ? "Save ROUT project"
                                          : (act == Wave || act == BankWave)
                                                ? "Load WAV"
                                                : "Open ROUT project");
    picker->addFileExtension(
        (act == Wave || act == BankWave || act == Marked)
            ? CFileExtension("WAV audio", "wav")
            : CFileExtension("ROUT project", "routproject"));
    if (save)
      picker->setDefaultSaveName(act == Marked ? "Slices.wav"
                                               : "Untitled.routproject");
    auto weak = std::weak_ptr<int>(life);
    auto keep = picker;
    if (!picker->run([this, weak, act, save](CNewFileSelector *s) {
          if (weak.expired())
            return;
          if (auto file = s->getSelectedFile(0)) {
            auto path = std::filesystem::u8path(file);
            if (save && !path.has_extension())
              path += (act == Marked ? ".wav" : ".routproject");
            auto ok = act == Marked ? f.named(6, path.u8string())
                                    : (act == Wave || act == BankWave)
                                          ? f.wav(path, act == BankWave)
                                          : f.file(save, path);
            feedback = ok ? std::string(save ? "Saved " : "Loaded ") +
                                path.filename().u8string()
                          : f.message();
            if (ok && act == Open) {
              close();
              chains = false;
              shape = -1;
              scenePage = 0;
            }
          }
          picker = nullptr;
        }))
      picker = nullptr;
  }
  unsigned paintedRevision = 0;
  int lastDetail = -1;
  void draw(CDrawContext *ctx) override {
    if (lastDetail != int(page)) {
      lastDetail = int(page);
      cmd(120, lastDetail);
    }
    c = ctx;
    paintedRevision = f.revision.load(std::memory_order_acquire);
    f.view(v);
    followController();
    hits.clear();
    c->setDrawMode(kAntiAliasing);
    fill({0, 0, W, H}, back);
    if (chains)
      chainPanel();
    else if (page == Dj44)
      dj44Panel();
    else if (page == Performance) {
      fill({0, 0, 800, 450}, rgb(0x11171a));
      field();
      if (shape >= 0 && lower == 2) {
        for (size_t i = 0; i < points.size(); i++) {
          auto pt = CPoint(8 + points[i].x * 784, 8 + (1 - points[i].y) * 434);
          c->setFillColor(pathColor(lane()));
          c->drawEllipse({pt.x - 4, pt.y - 4, pt.x + 4, pt.y + 4}, kDrawFilled);
          if (i) {
            auto prior = points[i - 1];
            stroke({8 + prior.x * 784, 8 + (1 - prior.y) * 434}, pt,
                   pathColor(lane()));
          }
        }
      }
    } else if (page == Mix || page == Eq || page == Sends || page == Insert)
      strips();
    else if (page == Output) {
      header("OUTPUT  /  BANK " + bankLabel(bank()));
      const bool routed = mode() == 0 || mode() == 2;
      tab(
          {25, 66, routed ? 397. : 775., 106}, "AUDIO",
          [this] { routeTab = false; }, !routed || !routeTab);
      if (routed)
        tab(
            {402, 66, 775, 106}, "BANK ROUTING", [this] { routeTab = true; },
            routeTab);
      if (routed && routeTab) {
        const char *options[] = {"INTERNAL", "MIDI NOTE", "BOTH"};
        for (int k = 0; k < 3; k++)
          tab(
              cell(25, 116, 750, 42, 4, k), options[k], [=] { cmd(25, k + 1); },
              k == int(v[8119]));
        act(cell(25, 116, 750, 42, 4, 3),
            "CH " + std::to_string(int(v[42010 + bank() * 3])), [this] {
              channelSlot = bank() * 3;
              page = CcChannels;
            });
      } else {
        txt({25, 113, 775, 144},
            "DAW AUDIO   ·   " + std::to_string(int(v[44029])) +
                " Hz   ·   STEREO",
            ink, 15, kLeftText);
        if (mode() != 3)
          slider(cell(20, 152, 760, 77, 3, 0, 8), "BANK LEVEL",
                 std::to_string(int(v[8215])) + "%", v[8215] / 100,
                 [this](float x) { cmd(60, 0, x); });
        auto started = std::make_shared<bool>(false);
        slider(cell(20, 152, 760, 77, 3, 1, 8), "MAIN",
               std::to_string(int(v[8100])) + "%", v[8100] / 100,
               [this, started](float x) {
                 if (!*started) {
                   *started = true;
                   f.gesture(0, 1);
                 }
                 f.uiParam(0, x * 100);
               });
        hits.back().release = [this] { f.gesture(0, 4); };
        act(cell(20, 152, 760, 77, 3, 2, 8),
            std::string("HIGH PASS  ") +
                (v[44030] ? std::to_string(int(v[44030])) + " Hz" : "OFF"),
            [this] { open(HighPass); });
        txt({25, 238, 775, 266}, "DAW OUTPUTS", ink, 13, kLeftText);
        bool tap = v[8234] != 0;
        tab(cell(22, 269, 756, 42, 2, 0), "MAIN ONLY",
            [this] { cmd(30, 0); }, !tap);
        tab(cell(22, 269, 756, 42, 2, 1), "MAIN + BANKS",
            [this] { cmd(30, 1); }, tap);
        txt({25, 321, 775, 350},
            tap ? "Banks follow submix levels, mutes and crossfades, before shared FX."
                : "Main 1–2 carries the stereo mix. Bank outputs are silent.",
            ink, 13, kLeftText);
        if (tap) {
          for (int i = 0; i < 8; i++) {
            auto r = cell(22, 352, 756, 36, 8, i);
            fill(r, panel);
            txt(r, bankLabel(i) + "  " + std::to_string(3 + 2 * i) + "–" +
                       std::to_string(4 + 2 * i), ink, 12);
          }
          txt({25, 394, 775, 431},
              "Main 1–2 keeps the full mix and shared FX. Monitor Main or the bank tracks.",
              dim, 12, kLeftText);
        } else if (v[8199])
          txt({25, 357, 775, 391},
              "Enable stereo pairs for Bank A–H in your DAW for separate recording.", dim, 13, kLeftText);
      }
    } else if (page == PercLink)
      percLink();
    else if (page == Slice)
      slicePage();
    else if (page == Browser)
      browser();
    else if (page == Engine)
      engine();
    else
      misc();
    if ((page == Engine || page == Fx) && choice >= 0)
      choiceDialog();
    lowerPanel();
    if (naming) {
      fill({0, 0, 800, 450}, back);
      hits.erase(
          std::remove_if(hits.begin(), hits.end(),
                         [](const Hit &h) { return h.bounds.left < 800; }),
          hits.end());
      txt({22, 50, 776, 108},
          nameOp == 7 ? "MARKER NAME"
                      : nameOp == 4 ? "SAVE SOUND PRESET"
                                    : nameOp == 5 ? "SAVE CHAIN"
                                                  : nameOp == 8 ? "CHAIN NAME"
                                                                : "SCENE NAME",
          ink, 18, kLeftText);
      fill({22, 126, 778, 183}, panel);
      box({22, 126, 778, 183}, accent);
      txt({33, 126, 767, 183}, inputName + "│", ink, 18, kLeftText);
      act({22, 225, 386, 280}, "CANCEL", [this] { naming = false; });
      act({395, 225, 778, 280}, "SAVE", [this] { saveName(); });
    }
    for (auto &p : pointers) if (p.pressed && p.page == page) {
      c->setFrameColor(accent);
      c->setLineWidth(2);
      c->drawRect(p.bounds, kDrawStroked);
    }
    if (keyFocus >= 0 && keyFocus < int(hits.size()))
      box(hits[keyFocus].bounds, accent);
    c = nullptr;
    setDirty(false);
  }
  // Group motion has a single undo/recording boundary across both fingers.
  // Incremental changes avoid jumps when the second finger lands or lifts.
  void groupMove(Pointer &p, CPoint pos, int action) {
    Pointer *peer = nullptr;
    for (auto &other : pointers)
      if (&other != &p && other.field == 5) peer = &other;
    if (action == 0) {
      if (!peer) cmd(170, 0);
      return;
    }
    if (action == 3) {
      if (peer) peer->field = -1;
      cmd(170, 3);
      return;
    }
    // Use the same clamped, Y-up coordinates as Thor's group transform.
    auto fieldPoint = [](CPoint q) {
      return CPoint{std::clamp((q.x - 8) / 784, 0., 1.),
                    std::clamp(1 - (q.y - 8) / 434, 0., 1.)};
    };
    auto prev = fieldPoint(p.last), now = fieldPoint(pos);
    if (now != prev) {
      double n = peer ? 2. : 1.;
      cmd(170, 5, (now.x - prev.x) / n, (now.y - prev.y) / n);
      if (peer) {
        auto origin = fieldPoint(peer->last);
        CPoint a = prev - origin, b = now - origin;
        double from = std::hypot(a.x, a.y), to = std::hypot(b.x, b.y);
        if (std::min(from, to) > .004)
          cmd(170, 6, to / from, std::atan2(a.x * b.y - a.y * b.x, a.x * b.x + a.y * b.y));
      }
    }
    if (action == 1) cmd(170, peer ? 7 : 1);
  }
  void moveField(int id, CPoint pos, int action, float pressure) {
    auto &p = pointers[id];
    float x = std::clamp(float((pos.x - 8) / 784), 0.f, 1.f),
          y = std::clamp(float(1 - (pos.y - 8) / 434), 0.f, 1.f);
    if (p.field == 5)
      groupMove(p, pos, action);
    else if (p.field == 6)
      cmd(170, action == 2 ? 4 : action, x, y);
    else if (p.field == 4) {
      if (action == 0 && points.size() < 32)
        points.push_back({x, y});
    } else if (p.field == 3)
      cmd(78, action, x, y);
    else if (p.field == 0) {
      int op = action == 0 ? 3 : action == 2 ? 4 : action == 3 ? 31 : 5;
      f.command(op, (id << 8) | int(p.shift), x, y, eventTime, pressure);
      feedback.clear();
    } else
      cmd(44, (id << 8) | action, x, y);
  }
  int keyFocus = -1;
  bool beginPointer(int id, CPoint pos, bool shift, bool twice, float pressure) {
    auto &p = pointers[id];
    if (p.busy()) endPointer(id, p.last, true);
    if (getFrame()) getFrame()->setFocusView(this);
    keyFocus = -1;
    p.last = pos;
    p.page = page;
    int groups = 0;
    for (auto &other : pointers) {
      if (other.exclusive || other.pressed) return true;
      if (other.field == 5) ++groups;
    }
    for (auto it = hits.rbegin(); it != hits.rend(); ++it) {
      if (!it->bounds.pointInside(pos)) continue;
      auto h = *it;
      // Never change page, bank or capture target underneath a live drag.
      if ((h.click || h.exclusive) && busy()) return true;
      for (auto &other : pointers)
        if (other.drag && other.bounds == h.bounds) return true;
      p.bounds = h.bounds;
      if (twice && h.reset) {
        h.reset();
      } else if (h.click) {
        p.pressed = h.bounds.getHeight() <= 96;
        h.click();
      } else {
        p.exclusive = h.exclusive;
        p.drag = h.drag;
        p.release = h.release;
        p.cancel = h.cancel;
        if (p.drag) p.drag(pos);
      }
      invalid();
      return true;
    }
    if (chains || naming || page != Performance || !CRect(8, 8, 792, 442).pointInside(pos))
      return false;
    if (surf == 1 && (CRect(16, 62, 100, 388).pointInside(pos) ||
                      CRect(700, 62, 784, 388).pointInside(pos))) return true;
    int field = surf ? surf : lower == 1 ? (shift ? 6 : 5)
              : lower == 2 && shape >= 0 ? 4 : v[8198] ? 3 : 0;
    // Single-owner tools (cell placement, Space, individual path controls).
    bool exclusive = field == 2 || field == 3 || field == 4 || field == 6 ||
                     (field == 0 && v[8246]);
    if ((exclusive && busy()) || (field == 5 && groups >= 2)) return true;
    p.exclusive = exclusive;
    p.field = field;
    p.shift = shift;
    moveField(id, pos, 0, pressure);
    invalid();
    return true;
  }
  void movePointer(int id, CPoint pos, float pressure) {
    auto &p = pointers[id];
    if (p.field >= 0) moveField(id, pos, 2, pressure);
    p.last = pos;
    if (p.drag) p.drag(pos);
  }
  void endPointer(int id, CPoint pos, bool cancel) {
    auto &p = pointers[id];
    if (p.field >= 0) moveField(id, pos, cancel ? 3 : 1, -1);
    if (p.exclusive && timelineDrag) {
      cmd(170, cancel ? 3 : 1);
      timelineDrag = false;
    }
    if (!cancel && p.drag && p.cancel && pos != p.last) p.drag(pos);
    auto release = cancel && p.cancel ? std::move(p.cancel) : std::move(p.release);
    p = {};
    if (release) release();
    invalid();
  }
  void cancelPointers() {
    for (int i = 0; i <= TouchInput::limit; ++i)
      if (pointers[i].busy()) endPointer(i, pointers[i].last, true);
  }
  void contact(const Contact &e) override {
    eventTime = e.ms;
    CPoint pos{e.x, e.y};
    if (e.phase == Phase::Down) beginPointer(e.slot, pos, false, e.twice, e.pressure);
    else if (e.phase == Phase::Move) movePointer(e.slot, pos, e.pressure);
    else endPointer(e.slot, pos, e.phase == Phase::Cancel);
  }
  void onMouseDownEvent(MouseDownEvent &e) override {
    if (!e.buttonState.isLeft()) return;
    eventTime = int64_t(e.timestamp);
    e.consumed = beginPointer(0, e.mousePosition, e.modifiers.has(ModifierKey::Shift),
                              e.clickCount == 2, penPressure(eventTime));
  }
  void onMouseMoveEvent(MouseMoveEvent &e) override {
    if (!pointers[0].busy()) return;
    eventTime = int64_t(e.timestamp);
    movePointer(0, e.mousePosition, penPressure(eventTime));
    e.consumed = true;
  }
  void onMouseUpEvent(MouseUpEvent &e) override {
    eventTime = int64_t(e.timestamp);
    endPointer(0, e.mousePosition, false);
    e.consumed = true;
  }
  void onMouseCancelEvent(MouseCancelEvent &e) override {
    eventTime = int64_t(e.timestamp);
    endPointer(0, pointers[0].last, true);
    e.consumed = true;
  }
  // Keep page keys on the same actions as the right-hand performance panel.
  // Leave modified keystrokes, text entry, confirmations and active gestures alone.
  bool navigate(char32_t key) {
    if (busy() || picker || page == Confirm || naming ||
        !getFrame() || getFrame()->getFocusView() != this) return false;
    if (key >= 'A' && key <= 'Z') key += 'a' - 'A';
    auto section = [&](int i) {
      lower = i;
      close();
      setup = 0;
      cmd(46, lower == 1);
    };
    if (key >= '1' && key <= '3') {
      close();
      surf = int(key - '1');
      cmd(42, surf);
    } else if (key == 'u' || key == 'd' || key == 'k') {
      section(4);
      if (key != 'u') open(key == 'd' ? Daw : Shortcuts);
    } else if (key == 'l') section(3);
    else if (key == 'a' || key == 'g') {
      section(6);
      open(BankMix);
      busTab = key == 'g';
    } else if (key == 'j') {
      section(4);
      open(Dj44);
    }
    else if (key == 'c' && page == Clips) page = previous;
    else if (mode() == 3 && key != 't') return false;
    else if (key == 'c') {
      resetMenus();
      if (chains) close();
      showClips();
    } else {
      int tab = key == 'm' ? 1 : key == 'q' ? 2 : key == 'i' ? 3 :
                key == 's' ? 4 : key == 'f' ? 5 : key == 't' ? 6 :
                key == 'b' || key == 'e' ? 0 : -1;
      if (tab < 0) return false;
      section(5);
      noteTab = tab;
      const Page target[] = {Performance,Mix,Eq,Insert,Sends,Performance,Tempo};
      if (key == 'e') { open(Engine); cmd(54,0); }
      else if (key == 'b') open(Browser);
      else open(target[tab]);
    }
    keyFocus = -1;
    return true;
  }
  void onKeyboardEvent(KeyboardEvent &e) override {
    if (e.type != EventType::KeyDown)
      return;
    auto key = e.virt;
    if (naming) {
      if (key == VirtualKey::Escape)
        naming = false;
      else if (key == VirtualKey::Return || key == VirtualKey::Enter)
        saveName();
      else if (key == VirtualKey::Back || key == VirtualKey::Delete) {
        if (!inputName.empty())
          inputName.pop_back();
      } else if (e.character >= 32 && e.character < 127 &&
                 inputName.size() < 48)
        inputName += char(e.character);
      e.consumed = true;
      invalid();
      return;
    }
    if (!e.isRepeat && e.modifiers.is(ModifierKey::None) && navigate(e.character)) {
      e.consumed = true;
      invalid();
      return;
    }
    if (key == VirtualKey::Escape) {
      if (choice >= 0)
        choice = -1;
      else if (engineList)
        engineList = false;
      else if (page == CcChannels && routeTab) {
        channelSlot = -1;
        page = Output;
      } else if (page == Presets)
        page = Browser;
      else if (chains)
        chains = false;
      else if (page == Insert && selectedInsert)
        selectedInsert = 0;
      else if (page == Clips)
        page = previous;
      else if (page == Slice) {
        if (sliceMenu)
          sliceMenu = 0;
        else
          open(Engine);
      } else
        close();
    } else if (key == VirtualKey::Space)
      cmd(6);
    else if (key == VirtualKey::Tab || key == VirtualKey::Right ||
             key == VirtualKey::Left || key == VirtualKey::Down ||
             key == VirtualKey::Up) {
      if (hits.empty())
        return;
      int step = key == VirtualKey::Left || key == VirtualKey::Up ? -1 : 1;
      keyFocus = (keyFocus + step + int(hits.size())) % int(hits.size());
    } else if ((key == VirtualKey::Enter || key == VirtualKey::Return) &&
               keyFocus >= 0 && keyFocus < int(hits.size())) {
      if (hits[keyFocus].click)
        hits[keyFocus].click();
    } else if ((e.character == 'x' || e.character == 'X') &&
               (page == Browser || page == Engine))
      cmd(page == Browser ? 94 : 88);
    else if ((e.character == 'y' || e.character == 'Y') && page == Browser)
      autoAudition = !autoAudition;
    else if ((e.character == 'y' || e.character == 'Y') && page == Engine)
      cmd(90, focus);
    else
      return;
    e.consumed = true;
    invalid();
  }
  // Per editor, so other plugins in the host keep their own idle cadence.
  SharedPointer<CVSTGUITimer> refresh;

public:
  explicit Panel(Instrument &i)
      : f(i), lower(i.panelState[0]), surf(i.panelState[1]),
        noteTab(i.panelState[2]), laneTab(i.panelState[3]),
        setup(i.panelState[4]), busTab(i.panelState[5]) {
    setWantsFocus(true);
    resume();
  }
  ~Panel() {
    cancelPointers();
    if (page == MidiLearn)
      cmd(152, 0);
    f.viewing = false;
    life.reset();
    if (picker)
      picker->cancel();
  }
  void suspend() override {
    cancelPointers();
    if (page == MidiLearn)
      cmd(152, 0);
    f.viewing = false;
    if (refresh) refresh->stop();
  }
  void resume() override {
    f.viewing = true;
    if (!refresh)
      refresh = makeOwned<CVSTGUITimer>([this](CVSTGUITimer *timer) {
        bool moving = page == Performance && (busy() || v[3] || v[8235] || v[8227]);
        timer->setFireTime(moving ? 16 : 33);
        if (busy() || page == Settings || page == Dj44 ||
            (v[DJ] && std::chrono::steady_clock::now() <
                std::max({cueUntil,pickupUntil,mixUntil}) + std::chrono::milliseconds(100)) ||
            f.revision.load(std::memory_order_acquire) != paintedRevision)
          invalid();
      }, 16);
    else refresh->start();
    invalid();
  }
};
} // namespace
Surface *makeSurface(Instrument &f) { return new Panel(f); }
} // namespace desktop
