package com.s3g.midixy;

import java.io.*;
import java.nio.file.*;

// The portable scene library only needs replace-on-success and openRead.
final class PluginAtomicFile {
  private final File file;
  private final Path next;
  PluginAtomicFile(File file) {
    this.file = file;
    next = file.toPath().resolveSibling(file.getName() + ".new");
  }
  FileOutputStream startWrite() throws IOException {
    Files.createDirectories(file.toPath().getParent());
    return new FileOutputStream(next.toFile());
  }
  void finishWrite(FileOutputStream stream) throws IOException {
    stream.close();
    Files.move(next, file.toPath(), StandardCopyOption.ATOMIC_MOVE,
               StandardCopyOption.REPLACE_EXISTING);
  }
  void failWrite(FileOutputStream stream) throws IOException {
    stream.close();
    Files.deleteIfExists(next);
  }
  void delete() { file.delete(); }
  FileInputStream openRead() throws IOException {
    return new FileInputStream(file);
  }
}
