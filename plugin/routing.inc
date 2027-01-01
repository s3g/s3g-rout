// Included inside Panel. Route IDs follow RoutModulation verbatim. Editing
// is staged on the worker, so the UI never shares mutable state with audio.
int routeStage = 0, routeTop = 0, sourceTop = 0, toBank = 0, toStrip = 0,
    signal = -1;
bool routeList = false;
std::string sourceName(int id, bool ext) {
  if (id < 0)
    return "LEARN CC";
  if (ext)
    return "CH " + std::to_string(1 + id / 128) + " / CC " +
           std::to_string(id % 128);
  static const char *signals[] = {
      "X",        "Y",        "Z",      "X VELOCITY",    "Y VELOCITY",
      "CENTER X", "CENTER Y", "SPREAD", "MOTION ENERGY", "PEAK Z"};
  if (id >= 30)
    return signals[5 + std::min(id - 30, 4)];
  return "P" + std::to_string(id / 5 + 1) + "  " + signals[id % 5];
}
std::string targetName(int id) {
  if (id < 0)
    return "TARGET";
  if (id >= 480) {
    if (id < 488)
      return "BANK " + bankLabel(id - 480) + " LEVEL";
    if (id >= 491 && id < 499)
      return "BANK " + bankLabel(id - 491) + " MUTE";
    if (id == 499)
      return "CROSSFADE ON";
    if (id >= 500)
      return id == 500 ? "MIX 1 MUTE" : "MIX 2 MUTE";
    return id == 488 ? "MIX 1 LEVEL" : id == 489 ? "MIX 2 LEVEL" : "CROSSFADE";
  }
  const char *names[] = {"LEVEL", "PAN", "DELAY SEND", "REVERB SEND",
                         "FILTER CUTOFF"};
  return bankLabel(id / 60) + (id % 60 >= 30 ? ":P" : ":N") +
         std::to_string((id / 5) % 6 + 1) + "  " + names[id % 5];
}
void beginMap(bool external) {
  open(external ? MidiLearn : ModMap);
  cmd(151, external ? -1 : bank());
  routeList = false;
  routeTop = routeStage = sourceTop = toStrip = 0;
  signal = -1;
  toBank = bank();
  for (int k = 0; k < 8 && v[18100 + toBank] == 3; k++)
    toBank = (toBank + 1) % 8;
}
void routeHeader(std::string name) {
  header(name);
  if (routeStage)
    hits.back().click = [this] {
      cmd(152, 0);
      if (routeStage == 2)
        routeStage = 1;
      else
        routeStage = 0;
    };
}
void chooseDest(int target) {
  cmd(154, 1, target);
  if (target >= 480)
    cmd(154, 2, 0);
  routeStage = 1;
}
void targetPicker() {
  routeHeader("TARGET");
  for (int i = 0; i <= 8; i++)
    tab(
        cell(25, 70, 750, 42, 9, i), i == 8 ? "MIX ALL" : bankLabel(i),
        [=] { toBank = i; }, toBank == i);
  if (toBank == 8) {
    for (int i = 0; i < 22; i++) {
      int t = 480 + i;
      act(
          cell(25, 124 + 48 * (i / 4), 750, 43, 4, i % 4, 5), targetName(t),
          [=] { chooseDest(t); }, int(v[42204]) == t);
    }
    return;
  }
  if (v[18100 + toBank] == 3) {
    txt({25, 154, 775, 212}, "Choose an audio bank", dim);
    return;
  }
  bool syn = v[18100 + toBank] == 2;
  for (int n = 0; n < 6; n++) {
    auto col = cell(25, 122, 750, 300, 6, n);
    txt({col.left, 122, col.right, 164},
        bankLabel(toBank) + (syn ? ":P" : ":N") + std::to_string(n + 1),
        accent);
    for (int k = 0; k < (syn ? 5 : 4); k++) {
      int t = toBank * 60 + (syn ? 30 : 0) + 5 * n + k;
      act(
          cell(25, 168 + 49 * k, 750, 44, 6, n), targetName(t).substr(6),
          [=] { chooseDest(t); }, int(v[42204]) == t);
    }
  }
}
void routeEdit(bool ext) {
  int src = int(v[42203]), dest = int(v[42204]);
  bool off = v[42205] && dest < 480;
  routeHeader(ext ? "MIDI LEARN" : "EDIT ROUTE");
  auto r = CRect(120, 117, 680, 338);
  fill(r, strip);
  box(r, line);
  txt({136, 126, 660, 148}, ext ? "MIDI MAPPING" : "MOD MAP", ink, 16,
      kLeftText, true);
  stroke({136, 154}, {664, 154}, line);
  act(
      {136, 160, 300, 202}, v[42201] ? "MOVE A CONTROL" : sourceName(src, ext),
      [=] {
        if (ext)
          cmd(152, !v[42201]);
        else
          routeStage = 0;
      },
      v[42201]);
  act({305, 160, 536, 202}, targetName(dest), [=] {
    if (ext)
      routeStage = 2;
    else
      routeStage = 0;
  });
  act(
      {541, 160, 664, 202}, off ? "OFFSET" : "RANGE",
      [=] {
        if (dest < 480)
          cmd(154, 2, off ? 0 : 1);
      },
      false, dest >= 480 ? dim : ink);
  for (int k = 0; k < (off ? 1 : 2); k++) {
    int field = off ? 5 : 3 + k, amount = int(v[42203 + field]);
    slider(cell(136, 208, 528, 75, off ? 1 : 2, k, 5),
           off ? "DEPTH" : k ? "TO" : "FROM", std::to_string(amount) + "%",
           off ? (amount + 100) / 200. : amount / 100.,
           [=](float x) { cmd(154, field, off ? 200 * x - 100 : 100 * x); });
    hits.back().reset = [=] { cmd(154, field, off ? 50 : k ? 100 : 0); };
  }
  act({136, 290, 292, 331}, "CANCEL", [this] {
    cmd(152, 0);
    routeStage = 0;
  });
  if (v[42202] >= 0)
    act(
        {297, 290, 467, 331}, "REMOVE",
        [this] {
          cmd(156);
          routeStage = 0;
        },
        false, record);
  bool ok = src >= 0 && dest >= 0 && !v[42201];
  act(
      {473, 290, 664, 331}, "SAVE",
      [=] {
        if (ok) {
          cmd(155);
          routeStage = 0;
        }
      },
      false, ok ? accent : dim);
  if (ok)
    fill({556, 325, 580, 327}, accent);
}
void mapPanel() {
  bool ext = page == MidiLearn;
  if (routeStage == 2) {
    targetPicker();
    return;
  }
  if (routeStage == 1) {
    routeEdit(ext);
    return;
  }
  routeHeader(ext ? "MIDI LEARN" : "MOD MAP");
  int total = std::clamp(int(v[42209]), 0, 256), sel = int(v[42202]);
  int dest = int(v[42204]);
  if (!ext) {
    tab(
        {25, 69, 205, 109}, "WIRES", [this] { routeList = false; }, !routeList);
    tab(
        {210, 69, 390, 109}, "ROUTES", [this] { routeList = true; }, routeList);
  } else {
    act({25, 69, 207, 109}, "ADD", [this] {
      cmd(153, -1);
      routeStage = 1;
    });
  }
  auto status = label(42210);
  txt({399, 69, 775, 109},
      status.empty() ? std::string(ext ? "DAW MIDI" : ccOutputLabel()) +
                           "   /   " + std::to_string(total) + " ROUTES"
                     : status,
      dim, 13, kRightText);
  if (ext || routeList) {
    if (!total)
      txt({25, 132, 775, 181},
          ext ? "No mappings yet. Choose Add, then Learn CC."
              : "Choose a source and destination in Wires.",
          dim);
    routeTop = std::min(routeTop, std::max(0, total - 6));
    for (int i = 0; i < 6 && routeTop + i < total; i++) {
      int index = routeTop + i, a = 42300 + 6 * index;
      auto r = CRect(25, 116 + i * 45, 775, 158 + i * 45);
      fill(r, sel == index ? active : strip);
      txt({35, r.top, 254, r.bottom}, sourceName(int(v[a]), ext), accent, 13,
          kLeftText);
      txt({265, r.top, 566, r.bottom}, "→  " + targetName(int(v[a + 1])), ink,
          14, kLeftText);
      txt({575, r.top, 766, r.bottom},
          v[a + 2] ? "OFFSET " + std::to_string(int(v[a + 5])) + "%"
                   : std::to_string(int(v[a + 3])) + "% → " +
                         std::to_string(int(v[a + 4])) + "%",
          dim, 13, kRightText);
      hits.push_back({r,
                      [=] {
                        cmd(153, index);
                        routeStage = 1;
                      },
                      {},
                      {}});
    }
    if (routeTop)
      act({25, 393, 223, 435}, "PREVIOUS",
          [this] { routeTop = std::max(0, routeTop - 6); });
    if (routeTop + 6 < total)
      act({575, 393, 775, 435}, "NEXT", [this] { routeTop += 6; });
    return;
  }
  toBank = std::clamp(toBank, 0, 7);
  txt({25, 111, 290, 134}, "SOURCE  /  " + bankLabel(bank()), accent, 13,
      kLeftText);
  txt({462, 111, 775, 134}, "DESTINATION  /  " + bankLabel(toBank), accent, 13,
      kLeftText);
  for (int i = 0; i < 8; i++)
    tab(
        cell(462, 135, 313, 32, 8, i), bankLabel(i), [=] { toBank = i; },
        toBank == i);
  for (int i = 0; i < 3; i++)
    tab(
        cell(25, 135, 265, 32, 3, i),
        i == 0 ? "POS" : i == 1 ? "MOTION" : "SPATIAL",
        [=] { sourceTop = i == 0 ? 0 : i == 1 ? 18 : 30; },
        sourceTop < 18 ? i == 0 : sourceTop < 30 ? i == 1 : i == 2);
  bool syn = v[18100 + toBank] == 2, available = v[18100 + toBank] != 3;
  for (int i = 0; i < 6; i++)
    tab(
        cell(462, 171, 313, 32, 6, i),
        std::string(syn ? "P" : "N") + std::to_string(i + 1),
        [=] { toStrip = i; }, toStrip == i);
  int first = toBank * 60 + (syn ? 30 : 0) + 5 * toStrip;
  int ids[6]{}, n = std::min(6, 35 - sourceTop);
  for (int i = 0; i < n; i++) {
    int k = sourceTop + i;
    ids[i] = k >= 30 ? k
                     : k >= 18 ? 5 * ((k - 18) / 2) + 3 + (k - 18) % 2
                               : (k / 3) * 5 + k % 3;
  }
  auto connect = [=](int id, int t) {
    for (int k = 0; k < total; k++)
      if (v[42300 + 6 * k] == id && v[42301 + 6 * k] == t) {
        cmd(153, k);
        signal = -1;
        return;
      }
    if (id < 0)
      return;
    cmd(153, -1);
    cmd(154, 0, id);
    cmd(154, 1, t);
    cmd(155);
    signal = -1;
  };
  int rows = syn ? 5 : 4;
  for (int i = 0; i < n; i++) {
    int id = ids[i];
    double y = 191 + 35 * i;
    auto r = CRect(25, y - 16, 290, y + 16);
    auto col = id >= 30 ? accent : pathColor(id / 5);
    fill(r, signal == id ? active : strip);
    txt({36, r.top, 244, r.bottom}, sourceName(id, false), col, 13, kLeftText);
    if (v[43900 + id] >= 0)
      fill({35, y + 12, 35 + 212 * v[43900 + id], y + 14}, col);
    c->setFillColor(col);
    c->drawEllipse({265, y - 4, 273, y + 4}, kDrawFilled);
    touch(
        r,
        [=](CPoint p) {
          signal = id;
          wireEnd = p;
          wireHeld = true;
        },
        [=] {
          wireHeld = false;
          int k = int(std::floor((wireEnd.y - 208) / 35));
          if (available && wireEnd.x >= 462 && wireEnd.x <= 775 && k >= 0 && k < rows)
            connect(id, first + k);
        });
    hits.back().exclusive = true;
    hits.back().cancel = [this] { wireHeld = false; };
    for (int k = 0; k < total; k++) {
      int a = 42300 + 6 * k;
      if (int(v[a]) != id || v[a + 1] < first || v[a + 1] >= first + rows ||
          !available)
        continue;
      auto p = owned(c->createGraphicsPath());
      double endY = 224 + 35 * (v[a + 1] - first);
      p->beginSubpath({273, y});
      p->addBezierCurve({350, y}, {390, endY}, {470, endY});
      c->setFrameColor(col);
      c->setLineWidth(sel == k ? 2. : 1.);
      c->drawGraphicsPath(p, CDrawContext::kPathStroked);
    }
    if (wireHeld && signal == id)
      stroke({273, y}, wireEnd, col, 1.5);
  }
  if (available)
    for (int i = 0; i < rows; i++) {
      int t = first + i;
      auto r = CRect(462, 208 + i * 35, 775, 240 + i * 35);
      fill(r, sel >= 0 && dest == t ? active : strip);
      txt({474, r.top, 760, r.bottom}, "●  " + targetName(t), ink, 13,
          kLeftText);
      hits.push_back({r,
                      [=] {
                        if (signal >= 0)
                          connect(signal, t);
                        else
                          for (int j = 0; j < total; j++)
                            if (v[42301 + 6 * j] == t) {
                              cmd(153, j);
                              break;
                            }
                      },
                      {},
                      {}});
    }
  else
    txt({462, 220, 775, 269}, "Choose an audio bank", dim);
  if (sourceTop > 0)
    act({299, 138, 366, 168}, "↑", [this] { sourceTop -= 6; });
  if (sourceTop < 30)
    act({372, 138, 439, 168}, "↓", [this] { sourceTop += 6; });
  bool ready = sel >= 0 && sel < total;
  act(
      {25, 393, 163, 435}, "EDIT",
      [=] {
        if (ready) {
          cmd(153, sel);
          routeStage = 1;
        }
      },
      false, ready ? ink : dim);
  act(
      {168, 393, 304, 435}, "REMOVE",
      [=] {
        if (ready)
          cmd(156);
      },
      false, ready ? record : dim);
  act(
      {309, 393, 504, 435}, "GO TO TARGET",
      [=] {
        if (!ready || dest < 0 || dest >= 480)
          return;
        int b = dest / 60, n = dest / 5 % 6, p = dest % 5;
        if (v[18100 + b] == 3 || (v[18100 + b] == 2) != (dest % 60 >= 30))
          return;
        cmd(1, b);
        cmd(41, n);
        lower = 5;
        noteTab = p == 4 ? 0 : p < 2 ? 1 : 4;
        open(p == 4 ? Engine : p < 2 ? Mix : Sends);
        if (p == 4) {
          cmd(54, 2);
          focus = 5;
        } else
          stripFocus = p < 2 ? 2 * n + p : 4 * n + p - 2;
      },
      false, ready ? ink : dim);
  if (!v[42002])
    act({509, 393, 775, 435}, "ENABLE INTERNAL + DAW", [this] { cmd(131, 2); });
}
bool wireHeld = false;
CPoint wireEnd{};
