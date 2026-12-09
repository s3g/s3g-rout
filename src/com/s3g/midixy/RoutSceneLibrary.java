package com.s3g.midixy;

import android.util.AtomicFile;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Named scene storage and the versioned .routproject bundle. */
final class RoutSceneLibrary {
    static final String PROJECT_EXTENSION = ".routproject";
    static final int MAX_NAME = 72;
    private static final String SCENE_EXTENSION = ".routscene";
    private static final int PROJECT_MAGIC = 0x5254504a; // RTPJ
    private static final int PROJECT_VERSION = 1;
    private final File files, library;
    private boolean initialized;

    static final class Entry {
        final File file;
        final String name;

        Entry(File file, String name) {
            this.file = file;
            this.name = name;
        }

        @Override public String toString() { return name; }
    }

    static final class Project {
        final GestureScenes.Scene working;
        final GestureMidiMap midi;
        final boolean spatialMidi;
        final int scenes;

        Project(GestureScenes.Scene working, GestureMidiMap midi, boolean spatialMidi, int scenes) {
            this.working = working;
            this.midi = midi;
            this.spatialMidi = spatialMidi;
            this.scenes = scenes;
        }
    }

    RoutSceneLibrary(File files) {
        this.files = files;
        library = new File(files, "scenes");
    }

    List<Entry> list() throws IOException {
        initialize();
        List<Entry> entries = new ArrayList<>();
        listDirectory(library, entries, true);
        Collections.sort(entries, (a, b) -> {
            int recent = Long.compare(b.file.lastModified(), a.file.lastModified());
            return recent == 0 ? String.CASE_INSENSITIVE_ORDER.compare(a.name, b.name) : recent;
        });
        return entries;
    }

    Entry save(String requested, GestureScenes.Scene scene) throws IOException {
        String name = availableName(validateName(requested), names(list(), null));
        Entry entry = new Entry(new File(library, UUID.randomUUID() + SCENE_EXTENSION), name);
        write(entry, scene);
        return entry;
    }

    void update(Entry entry, GestureScenes.Scene scene) throws IOException {
        write(entry, scene);
    }

    Entry rename(Entry entry, String requested) throws IOException {
        String name = availableName(validateName(requested), names(list(), entry.file));
        Entry renamed = new Entry(entry.file, name);
        write(renamed, read(entry));
        return renamed;
    }

    void delete(Entry entry) throws IOException {
        AtomicFile file = new AtomicFile(entry.file);
        file.delete();
        if (entry.file.exists() || new File(entry.file + ".bak").exists()) {
            throw new IOException("Could not delete the scene");
        }
    }

    GestureScenes.Scene read(Entry entry) throws IOException {
        try (DataInputStream in = open(entry.file)) {
            validateName(in.readUTF());
            return GestureScenes.read(in);
        }
    }

    void exportProject(File target, GestureScenes.Scene working, GestureMidiMap midi,
                       boolean spatialMidi) throws IOException {
        List<Entry> entries = list();
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(target)))) {
            DataOutputStream out = new DataOutputStream(zip);
            zip.putNextEntry(new ZipEntry("project.bin"));
            out.writeInt(PROJECT_MAGIC);
            out.writeInt(PROJECT_VERSION);
            out.writeInt(entries.size());
            out.writeBoolean(midi.paired);
            out.writeBoolean(spatialMidi);
            for (int cc : midi.standardCopy()) out.writeByte(cc);
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("working.rout"));
            GestureScenes.write(out, working);
            zip.closeEntry();
            for (int i = 0; i < entries.size(); i++) {
                Entry entry = entries.get(i);
                zip.putNextEntry(new ZipEntry(scenePath(i)));
                out.writeUTF(entry.name);
                GestureScenes.write(out, read(entry));
                zip.closeEntry();
            }
        }
    }

    Project importProject(InputStream input) throws IOException {
        Set<String> used = names(list(), null);
        String id = UUID.randomUUID().toString();
        File staging = new File(library, ".import-" + id);
        ensureDirectory(staging);
        Project project;
        try {
            try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(input))) {
                DataInputStream in = new DataInputStream(zip);
                requireEntry(zip, "project.bin");
                if (in.readInt() != PROJECT_MAGIC || in.readInt() != PROJECT_VERSION) {
                    throw new IOException("Unsupported ROUT project format");
                }
                int count = in.readInt();
                if (count < 0) throw new IOException("Invalid project scene count");
                boolean paired = in.readBoolean();
                boolean spatialMidi = in.readBoolean();
                int[] ccs = new int[GestureEngine.LANES * GestureMidiMap.SIGNALS];
                for (int i = 0; i < ccs.length; i++) ccs[i] = in.readByte();
                if (in.read() != -1 || GestureMidiMap.validate(ccs) != null) {
                    throw new IOException("Invalid project MIDI settings");
                }
                requireEntry(zip, "working.rout");
                GestureScenes.Scene working = GestureScenes.read(in);
                for (int i = 0; i < count; i++) {
                    requireEntry(zip, scenePath(i));
                    String name = availableName(validateName(in.readUTF()), used);
                    GestureScenes.Scene scene = GestureScenes.read(in);
                    write(new Entry(new File(staging, UUID.randomUUID() + SCENE_EXTENSION), name), scene);
                }
                if (zip.getNextEntry() != null) throw new IOException("Unexpected project entry");
                project = new Project(working, new GestureMidiMap(paired, ccs), spatialMidi, count);
            }

            // All entries and their ZIP checksums are read before exposing the imported library.
            if (project.scenes > 0 && !staging.renameTo(new File(library, "import-" + id))) {
                throw new IOException("Could not add the restored scenes");
            }
        } finally {
            discardStaging(staging);
        }
        return project;
    }

    private void initialize() throws IOException {
        if (initialized) return;
        ensureDirectory(library);
        File[] children = library.listFiles();
        if (children == null) throw new IOException("Cannot open the scene library");
        for (File child : children) {
            if (child.isDirectory() && child.getName().startsWith(".import-")) discardStaging(child);
        }
        for (int i = 0; i < 4; i++) {
            File old = new File(files, "rout-scene-" + i + ".bin");
            File marker = new File(library, ".migrated-" + i);
            if (marker.exists() || (!old.exists() && !new File(old + ".bak").exists())) continue;
            GestureScenes.Scene scene;
            try (DataInputStream in = open(old)) {
                scene = GestureScenes.read(in);
            } catch (IOException error) {
                Log.w("S3GROUT", "Unreadable legacy scene " + (i + 1), error);
                continue;
            }
            File destination = new File(library, "legacy-" + i + SCENE_EXTENSION);
            if (!destination.exists() && !new File(destination + ".bak").exists()) {
                write(new Entry(destination, "Scene " + (i + 1)), scene);
            }
            if (!marker.createNewFile() && !marker.exists()) throw new IOException("Could not mark scene migration");
        }
        initialized = true;
    }

    private static void listDirectory(File directory, List<Entry> entries, boolean includeImports)
            throws IOException {
        File[] files = directory.listFiles();
        if (files == null) throw new IOException("Cannot list scenes");
        Set<File> found = new HashSet<>();
        for (File file : files) {
            String name = file.getName();
            if (file.isDirectory()) {
                if (includeImports && name.startsWith("import-")) listDirectory(file, entries, false);
                continue;
            }
            if (name.endsWith(SCENE_EXTENSION + ".bak")) {
                file = new File(directory, name.substring(0, name.length() - 4));
            } else if (!name.endsWith(SCENE_EXTENSION)) {
                continue;
            }
            if (found.add(file)) {
                try (DataInputStream in = open(file)) {
                    entries.add(new Entry(file, validateName(in.readUTF())));
                } catch (IOException badHeader) {
                    Log.w("S3GROUT", "Unreadable scene name", badHeader);
                    entries.add(new Entry(file, "Unreadable scene " + file.getName()));
                }
            }
        }
    }

    private static DataInputStream open(File file) throws IOException {
        FileInputStream input = new AtomicFile(file).openRead();
        return new DataInputStream(new BufferedInputStream(input));
    }

    private static void write(Entry entry, GestureScenes.Scene scene) throws IOException {
        AtomicFile atomic = new AtomicFile(entry.file);
        FileOutputStream stream = atomic.startWrite();
        try {
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(stream));
            out.writeUTF(entry.name);
            GestureScenes.write(out, scene);
            out.flush();
            atomic.finishWrite(stream);
        } catch (IOException | RuntimeException error) {
            atomic.failWrite(stream);
            throw error;
        }
    }

    private static void ensureDirectory(File directory) throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create scene storage");
    }

    private static void discardStaging(File directory) {
        File[] files = directory.listFiles();
        if (files == null) return;
        for (File file : files) file.delete();
        directory.delete();
    }

    private static void requireEntry(ZipInputStream zip, String name) throws IOException {
        ZipEntry entry = zip.getNextEntry();
        if (entry == null || entry.isDirectory() || !name.equals(entry.getName())) {
            throw new IOException("Incomplete or invalid ROUT project");
        }
    }

    private static String scenePath(int index) {
        return "scenes/" + (index + 1) + SCENE_EXTENSION;
    }

    private static String validateName(String name) throws IOException {
        String clean = name.trim();
        if (clean.isEmpty() || clean.length() > MAX_NAME) throw new IOException("Enter a scene name");
        for (int i = 0; i < clean.length(); i++) {
            if (Character.isISOControl(clean.charAt(i))) throw new IOException("Invalid scene name");
        }
        return clean;
    }

    private static Set<String> names(List<Entry> entries, File except) {
        Set<String> result = new HashSet<>();
        for (Entry entry : entries) {
            if (!entry.file.equals(except)) result.add(entry.name.toLowerCase(Locale.ROOT));
        }
        return result;
    }

    private static String availableName(String name, Set<String> used) {
        String candidate = name;
        for (int copy = 2; !used.add(candidate.toLowerCase(Locale.ROOT)); copy++) {
            String suffix = " (" + copy + ")";
            int end = Math.min(name.length(), MAX_NAME - suffix.length());
            if (end < name.length() && Character.isHighSurrogate(name.charAt(end - 1))) end--;
            candidate = name.substring(0, end) + suffix;
        }
        return candidate;
    }
}
