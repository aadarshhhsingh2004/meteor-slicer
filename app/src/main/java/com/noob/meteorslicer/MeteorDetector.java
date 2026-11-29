package com.noob.meteorslicer;

import android.graphics.Bitmap;
import android.graphics.Color;
import java.util.ArrayList;
import java.util.List;

public class MeteorDetector {

    public enum ObjectType { METEOR, SKULL }

    public static class DetectedObject {
        public final ObjectType type;
        public final int cx;
        public final int cy;
        DetectedObject(ObjectType type, int cx, int cy) {
            this.type = type; this.cx = cx; this.cy = cy;
        }
    }

    private static final int CELL = 12;
    private static final int METEOR_R_MIN = 200;
    private static final int METEOR_G_MIN = 185;
    private static final int METEOR_B_MIN = 175;
    private static final int SKULL_FIRE_R_MIN = 170;
    private static final int SKULL_FIRE_G_MIN = 70;
    private static final int SKULL_FIRE_B_MAX = 90;
    private static final int SKULL_CORE_MAX = 70;
    private static final int MERGE_RADIUS = 6;
    private static final float SCAN_Y_MIN_FRAC = 0.05f;
    private static final float SCAN_Y_MAX_FRAC = 0.90f;
    private final long[][] lastSliceTime;
    private static final long COOLDOWN_MS = 300;

    public MeteorDetector() {
        int cols = (540 / CELL) + 1;
        int rows = (1203 / CELL) + 1;
        lastSliceTime = new long[rows][cols];
    }

    public List<DetectedObject> detect(Bitmap bmp) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int yStart = (int)(h * SCAN_Y_MIN_FRAC);
        int yEnd   = (int)(h * SCAN_Y_MAX_FRAC);
        List<int[]> meteorCells = new ArrayList<>();
        List<int[]> skullCells  = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (int y = yStart; y < yEnd; y += CELL) {
            for (int x = 0; x < w; x += CELL) {
                int cellRow = y / CELL;
                int cellCol = x / CELL;
                int px = Math.min(x + CELL/2, w - 1);
                int py = Math.min(y + CELL/2, h - 1);
                int pixel = bmp.getPixel(px, py);
                int r = Color.red(pixel);
                int g = Color.green(pixel);
                int b = Color.blue(pixel);
                if (isMeteorHead(r, g, b)) {
                    meteorCells.add(new int[]{cellRow, cellCol, px, py});
                } else if (isSkullFire(r, g, b)) {
                    if (hasDarkCore(bmp, px, py, 10)) {
                        skullCells.add(new int[]{cellRow, cellCol, px, py});
                    }
                }
            }
        }
        List<DetectedObject> results = new ArrayList<>();
        clusterInto(meteorCells, ObjectType.METEOR, now, results);
        clusterInto(skullCells,  ObjectType.SKULL,  now, results);
        return results;
    }

    private boolean isMeteorHead(int r, int g, int b) {
        return r >= METEOR_R_MIN && g >= METEOR_G_MIN && b >= METEOR_B_MIN;
    }

    private boolean isSkullFire(int r, int g, int b) {
        return r >= SKULL_FIRE_R_MIN && g >= SKULL_FIRE_G_MIN && b <= SKULL_FIRE_B_MAX;
    }

    private boolean hasDarkCore(Bitmap bmp, int cx, int cy, int radius) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int[][] offsets = {{0,0},{radius,0},{-radius,0},{0,radius},{0,-radius},{radius,radius},{-radius,-radius},{radius,-radius}};
        for (int[] off : offsets) {
            int px = cx + off[0];
            int py = cy + off[1];
            if (px < 0 || px >= w || py < 0 || py >= h) continue;
            int pixel = bmp.getPixel(px, py);
            if (Color.red(pixel) < SKULL_CORE_MAX && Color.green(pixel) < SKULL_CORE_MAX && Color.blue(pixel) < SKULL_CORE_MAX) {
                return true;
            }
        }
        return false;
    }

    private void clusterInto(List<int[]> cells, ObjectType type, long now, List<DetectedObject> out) {
        boolean[] used = new boolean[cells.size()];
        for (int i = 0; i < cells.size(); i++) {
            if (used[i]) continue;
            int[] ci = cells.get(i);
            long sumX = ci[2], sumY = ci[3];
            int count = 1;
            used[i] = true;
            for (int j = i + 1; j < cells.size(); j++) {
                if (used[j]) continue;
                int[] cj = cells.get(j);
                int dr = Math.abs(ci[0] - cj[0]);
                int dc = Math.abs(ci[1] - cj[1]);
                if (dr <= MERGE_RADIUS && dc <= MERGE_RADIUS) {
                    sumX += cj[2]; sumY += cj[3];
                    count++;
                    used[j] = true;
                }
            }
            int cx = (int)(sumX / count);
            int cy = (int)(sumY / count);
            int cellRow = cy / CELL;
            int cellCol = cx / CELL;
            if (cellRow < lastSliceTime.length && cellCol < lastSliceTime[0].length) {
                if (now - lastSliceTime[cellRow][cellCol] < COOLDOWN_MS) continue;
                if (type == ObjectType.METEOR) {
                    lastSliceTime[cellRow][cellCol] = now;
                }
            }
            out.add(new DetectedObject(type, cx, cy));
        }
    }
}
