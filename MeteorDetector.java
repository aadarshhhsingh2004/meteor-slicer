package com.noob.meteorslicer;

import android.graphics.Bitmap;
import android.graphics.Color;
import java.util.ArrayList;
import java.util.List;

/**
 * Detects meteors and skulls in a captured frame using pixel-color analysis.
 *
 * HOW IT WORKS:
 *   Meteor head: bright white/yellow core (high R, high G, high B — near white)
 *                with a pink/purple trail behind it.
 *   Skull:       dark center (very low R, G, B) surrounded by orange/fire glow
 *                (high R, mid G, low B) with red eyes visible.
 *
 * We scan the bitmap in a grid, classify each cell, then cluster nearby positive
 * cells into single objects to avoid dispatching dozens of gestures per meteor.
 *
 * All detection is on the CPU — no native libs required. Fast enough at 540x1203.
 */
public class MeteorDetector {

    public enum ObjectType { METEOR, SKULL }

    public static class DetectedObject {
        public final ObjectType type;
        public final int cx; // center X in capture coords
        public final int cy; // center Y in capture coords
        DetectedObject(ObjectType type, int cx, int cy) {
            this.type = type; this.cx = cx; this.cy = cy;
        }
    }

    // Grid cell size for scanning (pixels in capture space)
    private static final int CELL = 12;

    // ---- Meteor head thresholds (bright white-yellow core) ----
    // Meteor glowing head: R > 200, G > 190, B > 180 (near-white), overall high luminance
    private static final int METEOR_R_MIN = 200;
    private static final int METEOR_G_MIN = 185;
    private static final int METEOR_B_MIN = 175;

    // ---- Skull thresholds ----
    // Skull center: very dark (R<60, G<60, B<60)
    // Surrounding fire: R>180, G>80, B<80
    // We detect the fire ring first, then verify a dark core nearby.
    private static final int SKULL_FIRE_R_MIN = 170;
    private static final int SKULL_FIRE_G_MIN = 70;
    private static final int SKULL_FIRE_B_MAX = 90;
    private static final int SKULL_CORE_MAX   = 70; // core channel max

    // Cluster merge radius — detections within this many cells merge into one object
    private static final int MERGE_RADIUS = 6; // cells

    // Active zone: only scan between y=5% and y=90% of capture height
    // (top bar has score UI, bottom is planet — no meteors there)
    private static final float SCAN_Y_MIN_FRAC = 0.05f;
    private static final float SCAN_Y_MAX_FRAC = 0.90f;

    // Cooldown per cell: skip if we sliced here recently (reduces gesture spam)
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

        List<int[]> meteorCells = new ArrayList<>(); // [cellRow, cellCol]
        List<int[]> skullCells  = new ArrayList<>();

        long now = System.currentTimeMillis();

        for (int y = yStart; y < yEnd; y += CELL) {
            for (int x = 0; x < w; x += CELL) {
                int cellRow = y / CELL;
                int cellCol = x / CELL;

                // Sample a small patch center
                int px = Math.min(x + CELL/2, w - 1);
                int py = Math.min(y + CELL/2, h - 1);
                int pixel = bmp.getPixel(px, py);
                int r = Color.red(pixel);
                int g = Color.green(pixel);
                int b = Color.blue(pixel);

                if (isMeteorHead(r, g, b)) {
                    meteorCells.add(new int[]{cellRow, cellCol, px, py});
                } else if (isSkullFire(r, g, b)) {
                    // Verify dark core nearby (5px offset checks)
                    if (hasDarkCore(bmp, px, py, 10)) {
                        skullCells.add(new int[]{cellRow, cellCol, px, py});
                    }
                }
            }
        }

        // Cluster and deduplicate
        List<DetectedObject> results = new ArrayList<>();
        clusterInto(meteorCells, ObjectType.METEOR, now, results);
        clusterInto(skullCells,  ObjectType.SKULL,  now, results);

        return results;
    }

    /**
     * Meteor head: very bright, near-white pixel.
     * The glowing core of a comet is bright white-yellow.
     */
    private boolean isMeteorHead(int r, int g, int b) {
        return r >= METEOR_R_MIN && g >= METEOR_G_MIN && b >= METEOR_B_MIN;
    }

    /**
     * Skull fire ring: orange-red glow — high R, moderate G, low B.
     */
    private boolean isSkullFire(int r, int g, int b) {
        return r >= SKULL_FIRE_R_MIN && g >= SKULL_FIRE_G_MIN && b <= SKULL_FIRE_B_MAX;
    }

    /**
     * Verifies a dark core exists within radius pixels of (cx, cy).
     * The skull has a black/very dark center surrounded by fire.
     */
    private boolean hasDarkCore(Bitmap bmp, int cx, int cy, int radius) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        // Check 8 points around center
        int[][] offsets = {{0,0},{radius,0},{-radius,0},{0,radius},{0,-radius},
                           {radius,radius},{-radius,-radius},{radius,-radius}};
        for (int[] off : offsets) {
            int px = cx + off[0];
            int py = cy + off[1];
            if (px < 0 || px >= w || py < 0 || py >= h) continue;
            int pixel = bmp.getPixel(px, py);
            if (Color.red(pixel)   < SKULL_CORE_MAX &&
                Color.green(pixel) < SKULL_CORE_MAX &&
                Color.blue(pixel)  < SKULL_CORE_MAX) {
                return true;
            }
        }
        return false;
    }

    /**
     * Merge nearby detections into single objects, respecting cooldown.
     */
    private void clusterInto(List<int[]> cells, ObjectType type,
                              long now, List<DetectedObject> out) {
        boolean[] used = new boolean[cells.size()];
        for (int i = 0; i < cells.size(); i++) {
            if (used[i]) continue;
            int[] ci = cells.get(i);
            // Start a cluster from cell i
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

            // Cooldown check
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
