package com.s3g.midixy;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Locale;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME;
import static android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID;
import static android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE;
import static android.provider.DocumentsContract.Document.COLUMN_SIZE;
import static android.provider.DocumentsContract.Document.MIME_TYPE_DIR;

/** Backup destination in the Documents tree granted through Android Files. */
final class RoutDocuments {
    static final String NAME = "s3g ROUT";
    private static final String RECORDINGS = "Recordings", SAMPLES = "Samples";
    static final Uri DOCUMENTS = DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents", "primary:Documents");

    private final ContentResolver resolver;
    final Uri root;

    private RoutDocuments(ContentResolver resolver, Uri root) {
        this.resolver = resolver;
        this.root = root;
    }

    static RoutDocuments open(ContentResolver resolver, Uri tree) throws IOException {
        String id = DocumentsContract.getTreeDocumentId(tree);
        Uri parent = DocumentsContract.buildDocumentUriUsingTree(tree, id);
        try (Cursor details = resolver.query(parent, new String[] {COLUMN_DISPLAY_NAME, COLUMN_MIME_TYPE},
                null, null, null)) {
            if (details == null || !details.moveToFirst() || !MIME_TYPE_DIR.equals(details.getString(1))) {
                throw new IOException("The selected folder is unavailable");
            }
            if (NAME.equals(details.getString(0))) return new RoutDocuments(resolver, parent);
        }
        RoutDocuments parentFolder = new RoutDocuments(resolver, parent);
        return new RoutDocuments(resolver, parentFolder.directory(parent, NAME, true));
    }

    static RoutDocuments viewTree(ContentResolver resolver, Uri tree) {
        return new RoutDocuments(resolver, DocumentsContract.buildDocumentUriUsingTree(tree,
                DocumentsContract.getTreeDocumentId(tree)));
    }

    private Uri directory(Uri parent, String name, boolean create) throws IOException {
        try (Cursor entries = children(parent)) {
            while (entries.moveToNext()) {
                if (name.equals(entries.getString(1)) && MIME_TYPE_DIR.equals(entries.getString(2))) {
                    return child(entries.getString(0));
                }
            }
        }
        if (!create) return null;
        Uri folder = DocumentsContract.createDocument(resolver, parent, MIME_TYPE_DIR, name);
        if (folder == null) throw new IOException("Cannot create " + name);
        return child(DocumentsContract.getDocumentId(folder));
    }

    static final class Entry {
        final Uri uri;
        final String name;
        final long bytes;
        final boolean directory;

        Entry(Uri uri, String name, long bytes) { this(uri, name, bytes, false); }

        Entry(Uri uri, String name, long bytes, boolean directory) {
            this.uri = uri;
            this.name = name;
            this.bytes = bytes;
            this.directory = directory;
        }
    }

    private Cursor children(Uri parent) throws IOException {
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(root,
                DocumentsContract.getDocumentId(parent));
        Cursor cursor = resolver.query(children, new String[] {
                COLUMN_DOCUMENT_ID, COLUMN_DISPLAY_NAME, COLUMN_MIME_TYPE, COLUMN_SIZE
        }, null, null, null);
        if (cursor == null) throw new IOException("Cannot read the ROUT folder");
        return cursor;
    }

    private Uri child(String document) {
        return DocumentsContract.buildDocumentUriUsingTree(root, document);
    }

    List<Entry> list(boolean videos) throws IOException {
        Uri location = videos ? directory(root, RECORDINGS, false) : root;
        List<Entry> files = new ArrayList<>();
        if (location == null) return files;
        try (Cursor entries = children(location)) {
            while (entries.moveToNext()) {
                String name = entries.getString(1);
                if (name == null || MIME_TYPE_DIR.equals(entries.getString(2))
                        || !RoutWebShare.validName(name) || videos != RoutWebShare.isRecording(name)) continue;
                files.add(new Entry(child(entries.getString(0)), name, entries.isNull(3) ? -1 : entries.getLong(3)));
            }
        }
        files.sort((a, b) -> String.CASE_INSENSITIVE_ORDER.compare(a.name, b.name));
        return files;
    }

    RoutDocuments samples() throws IOException {
        Uri location = directory(root, SAMPLES, false);
        return location == null ? null : new RoutDocuments(resolver, location);
    }

    RoutDocuments browse(Entry folder) { return new RoutDocuments(resolver, folder.uri); }

    List<Entry> browseSamples() throws IOException {
        ArrayList<Entry> result = new ArrayList<>();
        try (Cursor entries = children(root)) {
            while (entries.moveToNext()) {
                String name = entries.getString(1);
                boolean directory = MIME_TYPE_DIR.equals(entries.getString(2));
                if (name == null || !directory && !RoutWebShare.isWav(name)) continue;
                result.add(new Entry(child(entries.getString(0)), name,
                        entries.isNull(3) ? -1 : entries.getLong(3), directory));
            }
        }
        result.sort((a, b) -> a.directory == b.directory ? a.name.compareToIgnoreCase(b.name) : a.directory ? -1 : 1);
        return result;
    }

    List<Entry> sharedSamples() throws IOException {
        ArrayList<Entry> result = new ArrayList<>();
        RoutDocuments samples = samples();
        if (samples != null) samples.collectSamples(result, "", 0);
        return result;
    }

    private void collectSamples(List<Entry> result, String prefix, int depth) throws IOException {
        for (Entry entry : browseSamples()) {
            String path = prefix + entry.name;
            if (entry.directory && depth < 7) browse(entry).collectSamples(result, path + "/", depth + 1);
            else if (!entry.directory) result.add(new Entry(entry.uri, path, entry.bytes));
        }
    }

    String receiveSample(String path, long length, InputStream input) throws IOException {
        if (!RoutWebShare.validSamplePath(path)) throw new IOException("Invalid sample path");
        Uri parent = directory(root, SAMPLES, true);
        String[] parts = path.split("/");
        StringBuilder saved = new StringBuilder();
        for (int i = 0; i < parts.length - 1; i++) {
            parent = directory(parent, parts[i], true);
            saved.append(parts[i]).append('/');
        }
        return saved.append(receiveAt(parent, parts[parts.length - 1], length, input, "audio/wav")).toString();
    }

    static String projectName(ContentResolver resolver, Uri uri) {
        try (Cursor details = resolver.query(uri, new String[] {COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (details != null && details.moveToFirst() && !details.isNull(0)) {
                String name = details.getString(0);
                if (ProjectFilename.error(name) == null) return ProjectFilename.stem(name);
            }
        } catch (RuntimeException ignored) {
            // A readable project can come from a provider without filename metadata.
        }
        return null;
    }

    String writeBackup(File source, String stem, boolean makeCopy) throws IOException {
        java.util.TreeSet<String> names = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        String name = stem + RoutSceneLibrary.PROJECT_EXTENSION;
        Uri existing = null;
        try (Cursor entries = children(root)) {
            while (entries.moveToNext()) {
                String found = entries.getString(1);
                if (found == null) continue;
                names.add(found);
                if (!makeCopy && found.equalsIgnoreCase(name)) {
                    if (existing != null || MIME_TYPE_DIR.equals(entries.getString(2))) {
                        throw new IOException("Project name is ambiguous or belongs to a folder");
                    }
                    existing = child(entries.getString(0));
                    name = found;
                }
            }
        }
        String spare = ProjectFilename.available(ProjectFilename.stem(name), names);
        try (FileInputStream input = new FileInputStream(source)) {
            return writeDocument(root, makeCopy ? spare : name, source.length(), input,
                    "application/octet-stream", existing, spare);
        }
    }

    String receive(String name, long length, InputStream input, boolean recording) throws IOException {
        Uri destination = recording ? directory(root, RECORDINGS, true) : root;
        String mime = !recording ? "application/octet-stream"
                : name.toLowerCase(Locale.ROOT).endsWith(".wav") ? "audio/wav" : "video/mp4";
        return receiveAt(destination, name, length, input, mime);
    }

    private String receiveAt(Uri destination, String name, long length, InputStream input, String mime)
            throws IOException {
        return writeDocument(destination, name, length, input, mime, null, null);
    }

    private String writeDocument(Uri destination, String name, long length, InputStream input, String mime,
                                 Uri existing, String spare) throws IOException {
        Uri partial = DocumentsContract.createDocument(resolver, destination,
                mime, ".rout-" + UUID.randomUUID() + ".partial");
        if (partial == null) throw new IOException("Cannot create the file");
        Uri complete;
        try {
            try (OutputStream output = resolver.openOutputStream(partial, "w")) {
                if (output == null) throw new IOException("Cannot write the file");
                RoutWebShare.copyExact(input, output, length);
            }
            complete = existing == null ? rename(partial, name) : replace(partial, existing, name, spare);
        } catch (IOException | RuntimeException failure) {
            try {
                DocumentsContract.deleteDocument(resolver, partial);
            } catch (IOException | RuntimeException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
        try (Cursor details = resolver.query(complete, new String[] {COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (details != null && details.moveToFirst() && !details.isNull(0)) return details.getString(0);
        } catch (RuntimeException ignored) {
            // The rename completed. Some providers do not immediately expose the new metadata.
        }
        return name;
    }
    private Uri rename(Uri file, String name) throws IOException {
        Uri result = DocumentsContract.renameDocument(resolver, file, name);
        if (result == null) throw new IOException("Cannot rename document to " + name);
        return result;
    }

    private Uri replace(Uri staged, Uri existing, String name, String spare) throws IOException {
        // SAF has no atomic replace. Keep the old archive under a loadable name during the swap.
        Uri previous = rename(existing, spare);
        Uri updated;
        try {
            updated = rename(staged, name);
        } catch (IOException | RuntimeException failure) {
            try {
                rename(previous, name);
            } catch (IOException | RuntimeException rollback) {
                failure.addSuppressed(rollback);
            }
            throw failure;
        }
        try {
            DocumentsContract.deleteDocument(resolver, previous);
        } catch (IOException | RuntimeException ignored) {
            // The update is complete. A provider that declines cleanup keeps the numbered backup.
        }
        return updated;
    }

}
