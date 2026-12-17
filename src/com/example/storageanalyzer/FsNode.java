package com.example.storageanalyzer;

import java.util.Collections;
import java.util.List;

public class FsNode {
    public final String name;
    public final String path;
    public final boolean isDir;
    public final long sizeBytes;
    public final List<FsNode> children;

    public FsNode(String name, String path, boolean isDir, long sizeBytes, List<FsNode> children) {
        this.name = name;
        this.path = path;
        this.isDir = isDir;
        this.sizeBytes = sizeBytes;
        this.children = children == null ? Collections.<FsNode>emptyList() : children;
    }

    public String formattedSize() {
        return formatSize(sizeBytes);
    }

    public static String formatSize(long bytes) {
        double kb = 1024.0;
        double mb = kb * 1024.0;
        double gb = mb * 1024.0;
        if (bytes >= gb) return String.format("%.2f GB", bytes / gb);
        if (bytes >= mb) return String.format("%.2f MB", bytes / mb);
        if (bytes >= kb) return String.format("%.2f KB", bytes / kb);
        return bytes + " B";
    }
}
