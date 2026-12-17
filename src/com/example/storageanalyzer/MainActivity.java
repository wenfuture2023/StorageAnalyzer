package com.example.storageanalyzer;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final int REQ_PICK_FOLDER = 1001;
    private static final int REQ_STORAGE_PERM = 1002;

    private TextView pathText;
    private TextView summaryText;
    private TextView selectionText;
    private ProgressBar progress;
    private Button scanButton;
    private Button pickButton;
    private Button upButton;
    private Button viewToggleButton;
    private TreemapView treemapView;
    private ListView listView;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ArrayDeque<FsNode> navStack = new ArrayDeque<FsNode>();
    private final List<FsNode> currentChildren = new ArrayList<FsNode>();
    private NodeAdapter listAdapter;
    private boolean listMode = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        pathText = (TextView) findViewById(R.id.pathText);
        summaryText = (TextView) findViewById(R.id.summaryText);
        selectionText = (TextView) findViewById(R.id.selectionText);
        progress = (ProgressBar) findViewById(R.id.progress);
        scanButton = (Button) findViewById(R.id.scanButton);
        pickButton = (Button) findViewById(R.id.pickButton);
        upButton = (Button) findViewById(R.id.upButton);
        viewToggleButton = (Button) findViewById(R.id.viewToggleButton);
        treemapView = (TreemapView) findViewById(R.id.treemapView);
        listView = (ListView) findViewById(R.id.listView);

        listAdapter = new NodeAdapter();
        listView.setAdapter(listAdapter);

        scanButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startPrimaryScan(); }
        });
        pickButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { launchFolderPicker(); }
        });
        upButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { navigateUp(); }
        });
        viewToggleButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleViewMode(); }
        });

        treemapView.setOnNodeClickListener(new TreemapView.OnNodeClickListener() {
            @Override
            public void onNodeClick(FsNode node) {
                handleNodeClick(node);
            }
        });

        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                FsNode node = (FsNode) listAdapter.getItem(position);
                handleNodeClick(node);
            }
        });
        listView.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                FsNode node = (FsNode) listAdapter.getItem(position);
                showNodeActions(node);
                return true;
            }
        });

        updateSummary(null);
        upButton.setEnabled(false);
        applyViewMode();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }

    private void toggleViewMode() {
        listMode = !listMode;
        applyViewMode();
    }

    private void applyViewMode() {
        treemapView.setVisibility(listMode ? View.GONE : View.VISIBLE);
        listView.setVisibility(listMode ? View.VISIBLE : View.GONE);
        viewToggleButton.setText(listMode ? "堆积图模式" : "列表模式");
    }

    private void handleNodeClick(FsNode node) {
        selectionText.setText(node.name + "\n" + node.formattedSize() + "\n" + node.path);
        if (node.isDir) {
            openDirectory(node);
        } else {
            openFileNode(node);
        }
    }

    private void startPrimaryScan() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (Environment.isExternalStorageManager()) {
                scanPrimaryStorage();
            } else {
                try {
                    Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                    intent.setData(Uri.parse("package:" + getPackageName()));
                    startActivity(intent);
                } catch (Throwable t) {
                    try {
                        Intent intent = new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
                        startActivity(intent);
                    } catch (Throwable ignored) {}
                }
                Toast.makeText(this, "请授予“所有文件访问权限”后返回再点扫描，或使用“选择文件夹”。", Toast.LENGTH_LONG).show();
            }
        } else {
            if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) {
                scanPrimaryStorage();
            } else {
                requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_STORAGE_PERM);
            }
        }
    }

    private void launchFolderPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        intent.addFlags(Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQ_PICK_FOLDER);
        } catch (Throwable t) {
            Toast.makeText(this, "无法打开文件夹选择器", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_STORAGE_PERM) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                scanPrimaryStorage();
            } else {
                Toast.makeText(this, R.string.no_permission, Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_FOLDER && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri != null) {
                try {
                    final int takeFlags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                    getContentResolver().takePersistableUriPermission(uri, takeFlags & Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Throwable ignored) {}
                scanUri(uri);
            }
        }
    }

    private void scanPrimaryStorage() {
        final File target = Environment.getExternalStorageDirectory();
        if (target == null || !target.exists()) {
            Toast.makeText(this, "未找到内置存储目录", Toast.LENGTH_SHORT).show();
            return;
        }
        setLoading(true, "正在扫描: " + target.getAbsolutePath());
        executor.execute(new Runnable() {
            @Override
            public void run() {
                final FsNode node;
                try {
                    node = StorageScanner.scanFile(target, 2);
                } catch (Throwable t) {
                    postError("扫描失败: " + t.getMessage());
                    return;
                }
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        setLoading(false, null);
                        if (node == null) {
                            Toast.makeText(MainActivity.this, "扫描失败或无权限", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        navStack.clear();
                        navStack.addLast(node);
                        showNode(node);
                    }
                });
            }
        });
    }

    private void scanUri(final Uri uri) {
        setLoading(true, "正在扫描所选文件夹...");
        executor.execute(new Runnable() {
            @Override
            public void run() {
                final FsNode node;
                try {
                    node = StorageScanner.scanDocumentTree(MainActivity.this, uri);
                } catch (Throwable t) {
                    postError("扫描失败: " + t.getMessage());
                    return;
                }
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        setLoading(false, null);
                        navStack.clear();
                        navStack.addLast(node);
                        showNode(node);
                    }
                });
            }
        });
    }

    private void openDirectory(final FsNode node) {
        if (node.children != null && !node.children.isEmpty()) {
            navStack.addLast(node);
            showNode(node);
            return;
        }
        // Try rescan for filesystem paths (depth-limited root scan).
        final File file = new File(node.path);
        if (file.exists() && file.isDirectory()) {
            setLoading(true, "正在扫描: " + node.path);
            executor.execute(new Runnable() {
                @Override
                public void run() {
                    final FsNode rescanned;
                    try {
                        rescanned = StorageScanner.scanFile(file, 2);
                    } catch (Throwable t) {
                        postError("扫描失败: " + t.getMessage());
                        return;
                    }
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            setLoading(false, null);
                            if (rescanned != null && rescanned.children != null && !rescanned.children.isEmpty()) {
                                navStack.addLast(rescanned);
                                showNode(rescanned);
                            } else {
                                Toast.makeText(MainActivity.this, "文件夹为空或无法读取", Toast.LENGTH_SHORT).show();
                            }
                        }
                    });
                }
            });
        } else {
            // Maybe a content:// directory with children not loaded (should be rare). Try to scan as doc tree.
            if (node.path != null && node.path.startsWith("content://")) {
                setLoading(true, "正在扫描...");
                executor.execute(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            final FsNode scanned = scanContentDir(Uri.parse(node.path), node.name);
                            mainHandler.post(new Runnable() {
                                @Override public void run() {
                                    setLoading(false, null);
                                    if (scanned != null) {
                                        navStack.addLast(scanned);
                                        showNode(scanned);
                                    } else {
                                        Toast.makeText(MainActivity.this, "无法打开该文件夹", Toast.LENGTH_SHORT).show();
                                    }
                                }
                            });
                        } catch (Throwable t) {
                            postError("扫描失败: " + t.getMessage());
                        }
                    }
                });
            } else {
                Toast.makeText(this, "该目录没有可展开的数据", Toast.LENGTH_SHORT).show();
            }
        }
    }

    // Scan a content:// document directory (non-tree root) by listing its children.
    private FsNode scanContentDir(Uri dirUri, String fallbackName) {
        // Reuse StorageScanner by building a temporary tree-like scan via DocumentsContract is complex;
        // instead scan directly using document children if possible.
        try {
            java.util.List<FsNode> children = new java.util.ArrayList<FsNode>();
            android.database.Cursor c = null;
            try {
                Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(dirUri, DocumentsContract.getDocumentId(dirUri));
                c = getContentResolver().query(childrenUri, new String[] {
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_SIZE
                }, null, null, null);
                if (c != null) {
                    int idCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID);
                    int nameCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME);
                    int mimeCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE);
                    int sizeCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE);
                    while (c.moveToNext()) {
                        String docId = idCol >= 0 ? c.getString(idCol) : null;
                        String displayName = nameCol >= 0 ? c.getString(nameCol) : "item";
                        String mime = mimeCol >= 0 ? c.getString(mimeCol) : null;
                        long size = (sizeCol >= 0 && !c.isNull(sizeCol)) ? c.getLong(sizeCol) : 0L;
                        if (docId == null) continue;
                        Uri docUri = DocumentsContract.buildDocumentUriUsingTree(dirUri, docId);
                        boolean isDir = DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);
                        if (isDir) {
                            long total = StorageScannerScanDirSize(dirUri, docId);
                            children.add(new FsNode(displayName, docUri.toString(), true, total, null));
                        } else {
                            children.add(new FsNode(displayName, docUri.toString(), false, Math.max(0, size), null));
                        }
                    }
                }
            } finally {
                if (c != null) try { c.close(); } catch (Throwable ignored) {}
            }
            long total = 0;
            for (FsNode n : children) total += n.sizeBytes;
            Collections.sort(children, new Comparator<FsNode>() {
                @Override public int compare(FsNode a, FsNode b) {
                    if (a.sizeBytes == b.sizeBytes) return a.name.compareToIgnoreCase(b.name);
                    return a.sizeBytes > b.sizeBytes ? -1 : 1;
                }
            });
            return new FsNode(fallbackName, dirUri.toString(), true, total, children);
        } catch (Throwable t) {
            return null;
        }
    }

    private long StorageScannerScanDirSize(Uri treeUri, String docId) {
        // lightweight size walk
        long total = 0L;
        java.util.ArrayDeque<String> stack = new java.util.ArrayDeque<String>();
        stack.add(docId);
        while (!stack.isEmpty()) {
            String cur = stack.removeLast();
            android.database.Cursor c = null;
            try {
                Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, cur);
                c = getContentResolver().query(childrenUri, new String[] {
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
                    if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) stack.add(id);
                    else total += Math.max(0, size);
                }
            } catch (Throwable ignored) {
            } finally {
                if (c != null) try { c.close(); } catch (Throwable ignored) {}
            }
        }
        return total;
    }

    private void showNode(FsNode node) {
        pathText.setText(getString(R.string.path_label, node.path));
        selectionText.setText(node.name + "\n" + node.formattedSize());
        List<FsNode> children = node.children == null ? new ArrayList<FsNode>() : new ArrayList<FsNode>(node.children);
        List<FsNode> filtered = new ArrayList<FsNode>();
        for (FsNode c : children) {
            if (c != null && c.sizeBytes > 0) filtered.add(c);
        }
        Collections.sort(filtered, new Comparator<FsNode>() {
            @Override
            public int compare(FsNode a, FsNode b) {
                if (a.sizeBytes == b.sizeBytes) return a.name.compareToIgnoreCase(b.name);
                return a.sizeBytes > b.sizeBytes ? -1 : 1;
            }
        });
        currentChildren.clear();
        currentChildren.addAll(filtered);
        treemapView.setNodes(filtered);
        listAdapter.notifyDataSetChanged();
        updateSummary(node);
        upButton.setEnabled(navStack.size() > 1);
    }

    private void navigateUp() {
        if (navStack.size() > 1) {
            navStack.removeLast();
            FsNode parent = navStack.peekLast();
            if (parent != null) showNode(parent);
        }
    }

    private void updateSummary(FsNode node) {
        if (node == null) {
            summaryText.setText("");
            return;
        }
        int count = node.children == null ? 0 : node.children.size();
        summaryText.setText("总计: " + node.formattedSize() + "  项目: " + count);
    }

    private void setLoading(final boolean loading, final String message) {
        progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        scanButton.setEnabled(!loading);
        pickButton.setEnabled(!loading);
        upButton.setEnabled(!loading && navStack.size() > 1);
        if (message != null) pathText.setText(message);
    }

    private void postError(final String msg) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                setLoading(false, null);
                Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void openFileNode(FsNode node) {
        try {
            Uri uri;
            String mime = guessMime(node.name);
            if (node.path != null && node.path.startsWith("content://")) {
                uri = Uri.parse(node.path);
            } else {
                File f = new File(node.path);
                if (!f.exists()) {
                    Toast.makeText(this, "文件不存在", Toast.LENGTH_SHORT).show();
                    return;
                }
                uri = LocalFileProvider.uriForFile(f);
            }
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, mime);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                startActivity(Intent.createChooser(intent, "打开文件"));
            } catch (Throwable t) {
                // fallback to */*
                Intent i2 = new Intent(Intent.ACTION_VIEW);
                i2.setDataAndType(uri, "*/*");
                i2.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                i2.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(Intent.createChooser(i2, "打开文件"));
            }
        } catch (Throwable t) {
            Toast.makeText(this, "无法打开: " + (t.getMessage() == null ? t.toString() : t.getMessage()), Toast.LENGTH_LONG).show();
        }
    }

    private String guessMime(String name) {
        if (name == null) return "*/*";
        int dot = name.lastIndexOf('.');
        if (dot >= 0 && dot < name.length() - 1) {
            String ext = name.substring(dot + 1).toLowerCase();
            String mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            if (mime != null) return mime;
        }
        return "*/*";
    }

    private void showNodeActions(final FsNode node) {
        String[] actions = new String[] {"打开", "重命名", "删除"};
        new AlertDialog.Builder(this)
                .setTitle(node.name)
                .setItems(actions, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            handleNodeClick(node);
                        } else if (which == 1) {
                            promptRename(node);
                        } else if (which == 2) {
                            confirmDelete(node);
                        }
                    }
                })
                .show();
    }

    private void promptRename(final FsNode node) {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setText(node.name);
        input.setSelection(input.getText().length());
        FrameLayout container = new FrameLayout(this);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        container.setPadding(pad, pad / 2, pad, 0);
        container.addView(input);
        new AlertDialog.Builder(this)
                .setTitle("重命名")
                .setView(container)
                .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String newName = input.getText().toString().trim();
                        if (newName.isEmpty() || newName.equals(node.name)) return;
                        doRename(node, newName);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmDelete(final FsNode node) {
        new AlertDialog.Builder(this)
                .setTitle("删除")
                .setMessage("确定删除 \"" + node.name + "\" 吗？" + (node.isDir ? "\n(文件夹将递归删除)" : ""))
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        doDelete(node);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void doRename(final FsNode node, final String newName) {
        setLoading(true, "正在重命名...");
        executor.execute(new Runnable() {
            @Override
            public void run() {
                boolean ok = false;
                String err = null;
                try {
                    if (node.path != null && node.path.startsWith("content://")) {
                        Uri uri = Uri.parse(node.path);
                        Uri renamed = DocumentsContract.renameDocument(getContentResolver(), uri, newName);
                        ok = renamed != null;
                        if (!ok) err = "系统不支持重命名";
                    } else {
                        File f = new File(node.path);
                        File dst = new File(f.getParentFile(), newName);
                        if (dst.exists()) {
                            err = "目标名称已存在";
                        } else {
                            ok = f.renameTo(dst);
                            if (!ok) err = "重命名失败（可能无权限）";
                        }
                    }
                } catch (Throwable t) {
                    err = t.getMessage();
                }
                final boolean fok = ok;
                final String ferr = err;
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        setLoading(false, null);
                        if (fok) {
                            Toast.makeText(MainActivity.this, "已重命名", Toast.LENGTH_SHORT).show();
                            refreshCurrent();
                        } else {
                            Toast.makeText(MainActivity.this, "重命名失败: " + (ferr == null ? "" : ferr), Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        });
    }

    private void doDelete(final FsNode node) {
        setLoading(true, "正在删除...");
        executor.execute(new Runnable() {
            @Override
            public void run() {
                boolean ok = false;
                String err = null;
                try {
                    if (node.path != null && node.path.startsWith("content://")) {
                        Uri uri = Uri.parse(node.path);
                        ok = DocumentsContract.deleteDocument(getContentResolver(), uri);
                        if (!ok) err = "删除失败";
                    } else {
                        File f = new File(node.path);
                        ok = deleteRecursively(f);
                        if (!ok) err = "删除失败（可能无权限）";
                    }
                } catch (Throwable t) {
                    err = t.getMessage();
                }
                final boolean fok = ok;
                final String ferr = err;
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        setLoading(false, null);
                        if (fok) {
                            Toast.makeText(MainActivity.this, "已删除", Toast.LENGTH_SHORT).show();
                            refreshCurrent();
                        } else {
                            Toast.makeText(MainActivity.this, "删除失败: " + (ferr == null ? "" : ferr), Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        });
    }

    private boolean deleteRecursively(File f) {
        if (f == null || !f.exists()) return true;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) {
                for (File k : kids) {
                    if (!deleteRecursively(k)) {
                        // continue trying others
                    }
                }
            }
        }
        return f.delete() || !f.exists();
    }

    private void refreshCurrent() {
        FsNode current = navStack.peekLast();
        if (current == null) return;
        // rescan current node
        if (current.path != null && current.path.startsWith("content://")) {
            // for SAF root we can rescan tree; for doc dirs try scanContentDir
            final Uri uri = Uri.parse(current.path);
            setLoading(true, "正在刷新...");
            executor.execute(new Runnable() {
                @Override public void run() {
                    FsNode rescanned = null;
                    try {
                        // If it's a tree uri, scanDocumentTree works; if it's a document uri, try scanContentDir
                        if (isTreeUri(uri)) {
                            rescanned = StorageScanner.scanDocumentTree(MainActivity.this, uri);
                        } else {
                            rescanned = scanContentDir(uri, current.name);
                        }
                    } catch (Throwable ignored) {}
                    final FsNode r = rescanned;
                    mainHandler.post(new Runnable() {
                        @Override public void run() {
                            setLoading(false, null);
                            if (r != null) {
                                navStack.removeLast();
                                navStack.addLast(r);
                                showNode(r);
                            }
                        }
                    });
                }
            });
        } else {
            final File file = new File(current.path);
            setLoading(true, "正在刷新...");
            executor.execute(new Runnable() {
                @Override public void run() {
                    final FsNode rescanned = StorageScanner.scanFile(file, 2);
                    mainHandler.post(new Runnable() {
                        @Override public void run() {
                            setLoading(false, null);
                            if (rescanned != null) {
                                navStack.removeLast();
                                navStack.addLast(rescanned);
                                showNode(rescanned);
                            }
                        }
                    });
                }
            });
        }
    }

    private boolean isTreeUri(Uri uri) {
        try {
            String s = uri.toString();
            return s.contains("/tree/");
        } catch (Throwable t) {
            return false;
        }
    }

    private class NodeAdapter extends BaseAdapter {
        @Override public int getCount() { return currentChildren.size(); }
        @Override public Object getItem(int position) { return currentChildren.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView;
            if (v == null) {
                v = getLayoutInflater().inflate(android.R.layout.simple_list_item_2, parent, false);
            }
            TextView t1 = (TextView) v.findViewById(android.R.id.text1);
            TextView t2 = (TextView) v.findViewById(android.R.id.text2);
            FsNode n = currentChildren.get(position);
            String icon = n.isDir ? "[目录] " : "[文件] ";
            t1.setText(icon + n.name);
            t2.setText(n.formattedSize() + "   " + n.path);
            t2.setSingleLine(true);
            return v;
        }
    }
}
