package com.example.storageanalyzer;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class StorageScanner {

    public static FsNode scanFile(File path, int maxDepth) {
        return scanFile(path, maxDepth, 0);
    }

    private static FsNode scanFile(File path, int maxDepth, int depth) {
        if (path == null || !path.exists()) return null;
        String name = path.getName();
        if (name == null || name.isEmpty()) name = path.getAbsolutePath();
        if (path.isFile()) {
            return new FsNode(name, path.getAbsolutePath(), false, path.length(), null);
        }

        File[] list = path.listFiles();
        List<FsNode> children = new ArrayList<FsNode>();
        long total = 0L;
        if (list != null) {
            if (depth < maxDepth) {
                for (File child : list) {
                    try {
                        FsNode n = scanFile(child, maxDepth, depth + 1);
                        if (n != null) {
                            children.add(n);
                            total += n.sizeBytes;
                        }
                    } catch (Throwable ignored) {}
                }
                sortChildren(children);
            } else {
                // Deeper levels: compute sizes only to keep memory/time reasonable.
                for (File child : list) {
                    try {
                        long s = folderSize(child);
                        total += s;
                        String childName = child.getName();
                        if (childName == null || childName.isEmpty()) childName = child.getAbsolutePath();
                        children.add(new FsNode(childName, child.getAbsolutePath(), child.isDirectory(), s, null));
                    } catch (Throwable ignored) {}
                }
                sortChildren(children);
            }
        }
        return new FsNode(name, path.getAbsolutePath(), true, total, children);
    }

    public static long folderSize(File file) {
        if (file == null || !file.exists()) return 0L;
        if (file.isFile()) return file.length();
        long total = 0L;
        java.util.ArrayDeque<File> stack = new java.util.ArrayDeque<File>();
        stack.add(file);
        while (!stack.isEmpty()) {
            File cur = stack.removeLast();
            File[] list = cur.listFiles();
            if (list == null) continue;
            for (File f : list) {
                try {
                    if (f.isFile()) total += f.length();
                    else stack.add(f);
                } catch (Throwable ignored) {}
            }
        }
        return total;
    }

    public static FsNode scanDocumentTree(Context context, Uri treeUri) {
        String name = getDisplayName(context.getContentResolver(), treeUri);
        if (name == null || name.isEmpty()) name = "Selected";
        List<FsNode> children = listDocumentChildren(context, treeUri, 0, 2);
        long total = 0L;
        for (FsNode c : children) total += c.sizeBytes;
        sortChildren(children);
        return new FsNode(name, treeUri.toString(), true, total, children);
    }

    private static List<FsNode> listDocumentChildren(Context context, Uri treeUri, int depth, int maxDepth) {
        List<FsNode> result = new ArrayList<FsNode>();
        ContentResolver resolver = context.getContentResolver();
        Uri childrenUri;
        try {
            String docId = DocumentsContract.getTreeDocumentId(treeUri);
            childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId);
        } catch (Throwable t) {
            // Maybe already a document uri
            try {
                String docId = DocumentsContract.getDocumentId(treeUri);
                childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId);
            } catch (Throwable t2) {
                return result;
            }
        }

        Cursor c = null;
        try {
            c = resolver.query(childrenUri, new String[] {
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE
            }, null, null, null);
            if (c == null) return result;
            int idCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID);
            int nameCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME);
            int mimeCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE);
            int sizeCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE);
            while (c.moveToNext()) {
                String docId = idCol >= 0 ? c.getString(idCol) : null;
                String displayName = nameCol >= 0 ? c.getString(nameCol) : null;
                String mime = mimeCol >= 0 ? c.getString(mimeCol) : null;
                long size = (sizeCol >= 0 && !c.isNull(sizeCol)) ? c.getLong(sizeCol) : 0L;
                if (docId == null) continue;
                Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                boolean isDir = DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);
                if (displayName == null || displayName.isEmpty()) displayName = docId;

                if (isDir) {
                    List<FsNode> kids = (depth < maxDepth) ? listDocumentChildrenForDoc(context, treeUri, docId, depth + 1, maxDepth) : new ArrayList<FsNode>();
                    long total = 0L;
                    if (!kids.isEmpty()) {
                        for (FsNode k : kids) total += k.sizeBytes;
                    } else {
                        // Fallback size estimate by walking deeper without keeping tree
                        total = computeDocumentDirSize(context, treeUri, docId);
                    }
                    sortChildren(kids);
                    result.add(new FsNode(displayName, docUri.toString(), true, total, kids));
                } else {
                    if (size <= 0) {
                        Long q = querySize(resolver, docUri);
                        if (q != null) size = q;
                    }
                    result.add(new FsNode(displayName, docUri.toString(), false, size, null));
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) try { c.close(); } catch (Throwable ignored) {}
        }
        return result;
    }

    private static List<FsNode> listDocumentChildrenForDoc(Context context, Uri treeUri, String parentDocId, int depth, int maxDepth) {
        List<FsNode> result = new ArrayList<FsNode>();
        ContentResolver resolver = context.getContentResolver();
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId);
        Cursor c = null;
        try {
            c = resolver.query(childrenUri, new String[] {
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE
            }, null, null, null);
            if (c == null) return result;
            int idCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID);
            int nameCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME);
            int mimeCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE);
            int sizeCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE);
            while (c.moveToNext()) {
                String docId = idCol >= 0 ? c.getString(idCol) : null;
                String displayName = nameCol >= 0 ? c.getString(nameCol) : null;
                String mime = mimeCol >= 0 ? c.getString(mimeCol) : null;
                long size = (sizeCol >= 0 && !c.isNull(sizeCol)) ? c.getLong(sizeCol) : 0L;
                if (docId == null) continue;
                Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                boolean isDir = DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);
                if (displayName == null || displayName.isEmpty()) displayName = docId;
                if (isDir) {
                    List<FsNode> kids = (depth < maxDepth) ? listDocumentChildrenForDoc(context, treeUri, docId, depth + 1, maxDepth) : new ArrayList<FsNode>();
                    long total = 0L;
                    if (!kids.isEmpty()) {
                        for (FsNode k : kids) total += k.sizeBytes;
                    } else {
                        total = computeDocumentDirSize(context, treeUri, docId);
                    }
                    sortChildren(kids);
                    result.add(new FsNode(displayName, docUri.toString(), true, total, kids));
                } else {
                    if (size <= 0) {
                        Long q = querySize(resolver, docUri);
                        if (q != null) size = q;
                    }
                    result.add(new FsNode(displayName, docUri.toString(), false, size, null));
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) try { c.close(); } catch (Throwable ignored) {}
        }
        sortChildren(result);
        return result;
    }

    private static long computeDocumentDirSize(Context context, Uri treeUri, String docId) {
        long total = 0L;
        ContentResolver resolver = context.getContentResolver();
        java.util.ArrayDeque<String> stack = new java.util.ArrayDeque<String>();
        stack.add(docId);
        while (!stack.isEmpty()) {
            String cur = stack.removeLast();
            Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, cur);
            Cursor c = null;
            try {
                c = resolver.query(childrenUri, new String[] {
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_SIZE
                }, null, null, null);
                if (c == null) continue;
                int idCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID);
                int mimeCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE);
                int sizeCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE);
                while (c.moveToNext()) {
                    String id = idCol >= 0 ? c.getString(idCol) : null;
                    String mime = mimeCol >= 0 ? c.getString(mimeCol) : null;
                    long size = (sizeCol >= 0 && !c.isNull(sizeCol)) ? c.getLong(sizeCol) : 0L;
                    if (id == null) continue;
                    if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                        stack.add(id);
                    } else {
                        total += Math.max(0L, size);
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (c != null) try { c.close(); } catch (Throwable ignored) {}
            }
        }
        return total;
    }

    private static Long querySize(ContentResolver resolver, Uri uri) {
        Cursor c = null;
        try {
            c = resolver.query(uri, new String[]{DocumentsContract.Document.COLUMN_SIZE}, null, null, null);
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE);
                if (idx >= 0 && !c.isNull(idx)) return c.getLong(idx);
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) try { c.close(); } catch (Throwable ignored) {}
        }
        return null;
    }

    private static String getDisplayName(ContentResolver resolver, Uri uri) {
        Cursor c = null;
        try {
            c = resolver.query(uri, new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME);
                if (idx >= 0) return c.getString(idx);
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) try { c.close(); } catch (Throwable ignored) {}
        }
        return null;
    }

    private static void sortChildren(List<FsNode> children) {
        Collections.sort(children, new Comparator<FsNode>() {
            @Override
            public int compare(FsNode a, FsNode b) {
                if (a.sizeBytes == b.sizeBytes) return a.name.compareToIgnoreCase(b.name);
                return (a.sizeBytes > b.sizeBytes) ? -1 : 1;
            }
        });
    }
}
