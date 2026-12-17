package com.example.storageanalyzer;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;

public class LocalFileProvider extends ContentProvider {
    public static final String AUTHORITY = "com.example.storageanalyzer.files";

    public static Uri uriForFile(File file) {
        String path = file.getAbsolutePath();
        // encode by using Uri.Builder path segments
        Uri.Builder b = new Uri.Builder().scheme("content").authority(AUTHORITY);
        // keep leading slash as a single segment representation
        b.encodedPath(Uri.encode(path, "/"));
        return b.build();
    }

    @Override
    public boolean onCreate() { return true; }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        String path = uri.getPath();
        if (path == null) throw new FileNotFoundException("No path");
        File file = new File(path);
        if (!file.exists() || !file.isFile()) throw new FileNotFoundException(path);
        int pMode = ParcelFileDescriptor.MODE_READ_ONLY;
        return ParcelFileDescriptor.open(file, pMode);
    }

    @Override
    public String getType(Uri uri) {
        String path = uri.getPath();
        if (path == null) return "application/octet-stream";
        int dot = path.lastIndexOf('.');
        if (dot >= 0 && dot < path.length() - 1) {
            String ext = path.substring(dot + 1).toLowerCase();
            String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            if (mime != null) return mime;
        }
        return "application/octet-stream";
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
}
