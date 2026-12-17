package com.example.storageanalyzer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class TreemapView extends View {

    public interface OnNodeClickListener {
        void onNodeClick(FsNode node);
    }

    private static class Tile {
        FsNode node;
        RectF rect;
        int color;
        Tile(FsNode node, RectF rect, int color) {
            this.node = node;
            this.rect = rect;
            this.color = color;
        }
    }

    private List<FsNode> nodes = new ArrayList<FsNode>();
    private List<Tile> tiles = new ArrayList<Tile>();
    private OnNodeClickListener listener;

    private final Paint rectPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint emptyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final int[] palette = new int[] {
            Color.parseColor("#4E8C79"),
            Color.parseColor("#6A9F89"),
            Color.parseColor("#8FB3A1"),
            Color.parseColor("#D4A373"),
            Color.parseColor("#C97B63"),
            Color.parseColor("#7A8FA3"),
            Color.parseColor("#A3B18A"),
            Color.parseColor("#B07D62"),
            Color.parseColor("#5E8B7E"),
            Color.parseColor("#9C6644")
    };

    public TreemapView(Context context) {
        super(context);
        init();
    }

    public TreemapView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public TreemapView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        rectPaint.setStyle(Paint.Style.FILL);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setColor(Color.WHITE);
        borderPaint.setStrokeWidth(2f);
        textPaint.setColor(Color.WHITE);
        textPaint.setTextSize(32f);
        subTextPaint.setColor(Color.parseColor("#F2F2F2"));
        subTextPaint.setTextSize(24f);
        emptyPaint.setColor(Color.parseColor("#66706D"));
        emptyPaint.setTextSize(34f);
    }

    public void setOnNodeClickListener(OnNodeClickListener l) {
        this.listener = l;
    }

    public void setNodes(List<FsNode> newNodes) {
        nodes = new ArrayList<FsNode>();
        if (newNodes != null) {
            for (FsNode n : newNodes) {
                if (n != null && n.sizeBytes > 0) nodes.add(n);
            }
        }
        Collections.sort(nodes, new Comparator<FsNode>() {
            @Override
            public int compare(FsNode a, FsNode b) {
                if (a.sizeBytes == b.sizeBytes) return 0;
                return a.sizeBytes > b.sizeBytes ? -1 : 1;
            }
        });
        layoutTiles();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        layoutTiles();
    }

    private void layoutTiles() {
        tiles = new ArrayList<Tile>();
        if (getWidth() <= 0 || getHeight() <= 0 || nodes.isEmpty()) return;
        RectF bounds = new RectF(0, 0, getWidth(), getHeight());
        double total = 0;
        for (FsNode n : nodes) total += n.sizeBytes;
        if (total <= 0) return;
        ArrayList<FsNode> remaining = new ArrayList<FsNode>(nodes);
        squarify(remaining, bounds, total);
    }

    private void squarify(ArrayList<FsNode> remaining, RectF bounds, double total) {
        if (remaining.isEmpty()) return;
        if (bounds.width() < 1 || bounds.height() < 1) return;

        ArrayList<FsNode> row = new ArrayList<FsNode>();
        double rowArea = 0.0;
        double w = Math.min(bounds.width(), bounds.height());
        double worst = Double.MAX_VALUE;
        final double totalPixels = (double) getWidth() * (double) getHeight();

        while (!remaining.isEmpty()) {
            FsNode node = remaining.get(0);
            double nodeArea = (node.sizeBytes / total) * totalPixels;
            double nextWorst = worstRatio(row, nodeArea, rowArea, w, total, totalPixels);
            if (row.isEmpty() || nextWorst <= worst) {
                row.add(node);
                remaining.remove(0);
                rowArea += nodeArea;
                worst = nextWorst;
            } else {
                break;
            }
        }

        RectF rest = layoutRow(row, rowArea, bounds, total, totalPixels);
        squarify(remaining, rest, total);
    }

    private double worstRatio(ArrayList<FsNode> row, double nodeArea, double rowArea, double w, double total, double totalPixels) {
        double sum = rowArea + nodeArea;
        if (sum <= 0 || w <= 0) return Double.MAX_VALUE;
        double w2 = w * w;
        double s2 = sum * sum;
        double worst = 0.0;
        for (int i = 0; i < row.size(); i++) {
            double a = (row.get(i).sizeBytes / total) * totalPixels;
            if (a <= 0) continue;
            double r = Math.max((w2 * a) / s2, s2 / (w2 * a));
            if (r > worst) worst = r;
        }
        if (nodeArea > 0) {
            double r = Math.max((w2 * nodeArea) / s2, s2 / (w2 * nodeArea));
            if (r > worst) worst = r;
        }
        return worst;
    }

    private RectF layoutRow(ArrayList<FsNode> row, double rowArea, RectF bounds, double total, double totalPixels) {
        if (row.isEmpty() || rowArea <= 0) return bounds;
        boolean horizontal = bounds.width() >= bounds.height();
        if (horizontal) {
            float rowWidth = (float) (rowArea / bounds.height());
            if (rowWidth > bounds.width()) rowWidth = bounds.width();
            if (rowWidth < 1) rowWidth = 1;
            float y = bounds.top;
            for (int i = 0; i < row.size(); i++) {
                FsNode node = row.get(i);
                double nodePixels = (node.sizeBytes / total) * totalPixels;
                float h;
                if (i == row.size() - 1) {
                    h = bounds.bottom - y;
                } else {
                    h = (float) (nodePixels / rowWidth);
                    if (y + h > bounds.bottom) h = bounds.bottom - y;
                }
                if (h < 0) h = 0;
                RectF rect = new RectF(bounds.left, y, bounds.left + rowWidth, y + h);
                tiles.add(new Tile(node, rect, colorFor(node)));
                y += h;
            }
            return new RectF(bounds.left + rowWidth, bounds.top, bounds.right, bounds.bottom);
        } else {
            float rowHeight = (float) (rowArea / bounds.width());
            if (rowHeight > bounds.height()) rowHeight = bounds.height();
            if (rowHeight < 1) rowHeight = 1;
            float x = bounds.left;
            for (int i = 0; i < row.size(); i++) {
                FsNode node = row.get(i);
                double nodePixels = (node.sizeBytes / total) * totalPixels;
                float w;
                if (i == row.size() - 1) {
                    w = bounds.right - x;
                } else {
                    w = (float) (nodePixels / rowHeight);
                    if (x + w > bounds.right) w = bounds.right - x;
                }
                if (w < 0) w = 0;
                RectF rect = new RectF(x, bounds.top, x + w, bounds.top + rowHeight);
                tiles.add(new Tile(node, rect, colorFor(node)));
                x += w;
            }
            return new RectF(bounds.left, bounds.top + rowHeight, bounds.right, bounds.bottom);
        }
    }

    private int colorFor(FsNode node) {
        int idx = Math.abs((node.name + "|" + node.path).hashCode());
        int base = palette[idx % palette.length];
        if (node.isDir) return base;
        return blend(base, Color.parseColor("#455A64"), 0.25f);
    }

    private int blend(int c1, int c2, float ratio) {
        float inv = 1f - ratio;
        int r = Math.round(Color.red(c1) * inv + Color.red(c2) * ratio);
        int g = Math.round(Color.green(c1) * inv + Color.green(c2) * ratio);
        int b = Math.round(Color.blue(c1) * inv + Color.blue(c2) * ratio);
        return Color.rgb(r, g, b);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (tiles.isEmpty()) {
            String msg = "暂无数据";
            float x = (getWidth() - emptyPaint.measureText(msg)) / 2f;
            float y = getHeight() / 2f;
            canvas.drawText(msg, Math.max(0f, x), y, emptyPaint);
            return;
        }
        for (int i = 0; i < tiles.size(); i++) {
            Tile tile = tiles.get(i);
            rectPaint.setColor(tile.color);
            canvas.drawRect(tile.rect, rectPaint);
            canvas.drawRect(tile.rect, borderPaint);
            drawLabel(canvas, tile);
        }
    }

    private void drawLabel(Canvas canvas, Tile tile) {
        RectF r = tile.rect;
        if (r.width() < 90 || r.height() < 55) return;
        float pad = 8f;
        float maxW = r.width() - pad * 2;
        if (maxW <= 10) return;
        String name = tile.node.name == null ? "" : tile.node.name;
        String size = tile.node.formattedSize();
        canvas.drawText(ellipsize(name, maxW, textPaint), r.left + pad, r.top + pad + 28f, textPaint);
        if (r.height() >= 85) {
            canvas.drawText(ellipsize(size, maxW, subTextPaint), r.left + pad, r.top + pad + 58f, subTextPaint);
        }
    }

    private String ellipsize(String text, float maxWidth, Paint paint) {
        if (text == null) return "";
        if (paint.measureText(text) <= maxWidth) return text;
        String ell = "…";
        int end = text.length();
        while (end > 0) {
            String candidate = text.substring(0, end) + ell;
            if (paint.measureText(candidate) <= maxWidth) return candidate;
            end--;
        }
        return ell;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_UP) {
            float x = event.getX();
            float y = event.getY();
            Tile hit = null;
            for (int i = tiles.size() - 1; i >= 0; i--) {
                Tile t = tiles.get(i);
                if (t.rect.contains(x, y)) { hit = t; break; }
            }
            if (hit != null && listener != null) {
                listener.onNodeClick(hit.node);
                performClick();
                return true;
            }
        }
        return true;
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }
}
