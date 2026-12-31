package com.s3g.midixy;

import java.util.zip.ZipEntry;

// A DAW can compare two saved states byte for byte.
final class PluginZip {
  static ZipEntry entry(String name) {
    ZipEntry entry = new ZipEntry(name);
    entry.setTimeLocal(java.time.LocalDateTime.of(2000, 1, 1, 0, 0));
    return entry;
  }
}
