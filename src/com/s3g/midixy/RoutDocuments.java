package com.s3g.midixy;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.UUID;

import static android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME;
import static android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID;
import static android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE;
import static android.provider.DocumentsContract.Document.MIME_TYPE_DIR;

/** Backup destination in the Documents tree granted through Android Files. */
final class RoutDocuments {
    static final String NAME = "s3g ROUT";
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
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id);
        try (Cursor entries = resolver.query(children,
                new String[] {COLUMN_DOCUMENT_ID, COLUMN_DISPLAY_NAME, COLUMN_MIME_TYPE}, null, null, null)) {
            if (entries == null) throw new IOException("Cannot read the selected folder");
            while (entries.moveToNext()) {
                if (NAME.equals(entries.getString(1)) && MIME_TYPE_DIR.equals(entries.getString(2))) {
                    return new RoutDocuments(resolver,
                            DocumentsContract.buildDocumentUriUsingTree(tree, entries.getString(0)));
                }
            }
        }
        Uri folder = DocumentsContract.createDocument(resolver, parent, MIME_TYPE_DIR, NAME);
        if (folder == null) throw new IOException("Cannot create the ROUT folder");
        return new RoutDocuments(resolver,
                DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getDocumentId(folder)));
    }

    void writeBackup(File source, String name) throws IOException {
        Uri partial = DocumentsContract.createDocument(resolver, root, "application/octet-stream",
                ".rout-" + UUID.randomUUID() + ".partial");
        if (partial == null) throw new IOException("Cannot create the backup");
        try {
            try (FileInputStream input = new FileInputStream(source);
                 OutputStream output = resolver.openOutputStream(partial, "w")) {
                if (output == null) throw new IOException("Cannot write the backup");
                byte[] buffer = new byte[32768];
                for (int size; (size = input.read(buffer)) != -1; ) output.write(buffer, 0, size);
            }
            if (DocumentsContract.renameDocument(resolver, partial, name) == null) {
                throw new IOException("Cannot finish the backup");
            }
        } catch (IOException | RuntimeException failure) {
            try {
                DocumentsContract.deleteDocument(resolver, partial);
            } catch (IOException | RuntimeException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }
}
