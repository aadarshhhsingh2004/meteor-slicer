package com.noob.meteorslicer;

import android.graphics.Bitmap;
import android.graphics.Color;
import java.util.ArrayList;
import java.util.List;

/**
 * Detects meteors and skulls in the Slice mini-game.
 *
 * Calibrated from real screenshot pixel sampling (720x1604 source, half-res capture 540x1203):
 *
 * METEOR HEAD: bright white/cream ball, RGB ~(255,255,255) to (248,238,230)
 *   - Very high brightness all channels, slight warm tint
 *   - Surrounded by orange trail: R>240, G~185, B~90 -- NOT the head itself
 *
 * SKULL: dark indigo center RGB ~(28,23,79), surrounded by orange-yellow fire RGB ~(252,185,94)
 *   - Center: R<60, G<50, B<120 (dark indigo, not pure black)
 *   - Fire ring: R>200, G>120, B<130 (orange-yellow)
 *
 * BACKGROUND: purple ~(110,38,195) -- high B, low G distinguishes from orange fire
 */
public class MeteorDetector {

    public enum ObjectType { METEOR, SKULL }

    public static class DetectedObject {
        public final ObjectType type;
        public final int cx;
        public final int cy;
        DetectedObject(ObjectType type, int cx, int cy) {
            this.type = type;
            this.cx = cx;
            this.cy = cy;
        }
    }

    // Grid cell size for scanning (pixels in half-res 540x1203 space)
    private static final int CELL = 8;

    // METEOR HEAD: bright white/cream ball
    private static final int METEOR_MIN_BRIGHTNESS = 230;
    private static final int METEOR_MIN_R = 220;
    private static final int METEOR_MIN_G = 215;
    private static final int METEOR_MIN_B = 200;

    // SKULL FIRE RING: orange-yellow aura around skull
    private static final int SKULL_FIRE_R_MIN = 200;
    private static final int SKULL_FIRE_G_MIN = 120;
    private static final int SKULL_FIRE_G_MAX = 215;
    private static final int SKULL_FIRE_B_MAX = 130;

    // SKULL DARK CENTER: dark indigo/navy center
    private static final int SKULL_DARK_R_MAX = 60;
    private static final int SKULL_DARK_G_MAX = 50;
    private static final int SKULL_DARK_B_MAX = 120;

    // Cluster merge radius (cells)
    private static final int MERGE_RADIUS = 5;

    // Only scan the active game area, skip UI chrome top/bottom
    private static final float SCAN_Y_MIN_FRAC = 0.05f;
    private static final float SCAN_Y_MAX_FRAC = 0.88f;

    // Per-cell cooldown to avoid re-slicing same object
    private final long[][] lastSliceTime;
    private static final long COOLDOWN_MS = 400;

    public MeteorDetector() {
        int cols = (540 / CELL) + 2;
        int rows = (1203 / CELL) + 2;
        lastSliceTime = new long[rows][cols];
    }

    /**
     * Scan bitmap for meteors and skulls.
     * Bitmap is half-resolution: 540x1203.
     */
    public List<DetectedObject> detect(Bitmap bmp) {
        int bw = bmp.getWidth();
        int bh = bmp.getHeight();
        int yMin = (int)(bh * SCAN_Y_MIN_FRAC);
        int yMax = (int)(bh * SCAN_Y_MAX_FRAC);

        List<int[]> meteorCells = new ArrayList<>();
        List<int[]> skullCells  = new ArrayList<>();

        long now = System.currentTimeMillis();

        for (int y = yMin; y < yMax; y += CELL) {
            for (int x = 0; x < bw; x += CELL) {
                int px = bmp.getPixel(x, y);
                int r = Color.red(px);
                int g = Color.green(px);
                int b = Color.blue(px);

                int row = y / CELL;
                int col = x / CELL;

                if (isMeteorHead(r, g, b)) {
                    if (now - lastSliceTime[Math.min(row, lastSliceTime.length-1)][Math.min(col, lastSliceTime[0].length-1)] > COOLDOWN_MS) {
                        meteorCells.add(new int[]{x, y});
                    }
                } else if (isSkullFire(r, g, b)) {
                    if (hasDarkCenter(bmp, x, y, bw, bh)) {
                        skullCells.add(new int[]{x, y});
                    }
                }
            }
        }

        List<DetectedObject> results = new ArrayList<>();
        clusterInto(meteorCells, ObjectType.METEOR, results, now);
        clusterInto(skullCells, ObjectType.SKULL, results, now);
        return results;
    }

    private boolean isMeteorHead(int r, int g, int b) {
        int brightness = (r + g + b) / 3;
        return brightness >= METEOR_MIN_BRIGHTNESS
                && r >= METEOR_MIN_R
                && g >= METEOR_MIN_G
                && b >= METEOR_MIN_B;
    }

    private boolean isSkullFire(int r, int g, int b) {
        return r >= SKULL_FIRE_R_MIN
                && g >= SKULL_FIRE_G_MIN
                && g <= SKULL_FIRE_G_MAX
                && b <= SKULL_FIRE_B_MAX;
    }

    /**
     * Look for a dark indigo pixel within 20px of the fire pixel -- confirms skull center.
     */
    private boolean hasDarkCenter(Bitmap bmp, int fx, int fy, int bw, int bh) {
        int[] offsets = {-20, -14, -8, 0, 8, 14, 20};
        for (int dy : offsets) {
            for (int dx : offsets) {
                int nx = fx + dx;
                int ny = fy + dy;
                if (nx < 0 || ny < 0 || nx >= bw || ny >= bh) continue;
                int px = bmp.getPixel(nx, ny);
                int r = Color.red(px);
                int g = Color.green(px);
                int b = Color.blue(px);
                if (r <= SKULL_DARK_R_MAX && g <= SKULL_DARK_G_MAX && b <= SKULL_DARK_B_MAX) {
                    return true;
                }
            }
        }
        return false;
    }

    private void clusterInto(List<int[]> cells, ObjectType type,
                             List<DetectedObject> out, long now) {
        boolean[] used = new boolean[cells.size()];
        int mergePixels = MERGE_RADIUS * CELL;

        for (int i = 0; i < cells.size(); i++) {
            if (used[i]) continue;
            int[] c = cells.get(i);
            int sumX = c[0], sumY = c[1], count = 1;
            used[i] = true;

            for (int j = i + 1; j < cells.size(); j++) {
                if (used[j]) continue;
                int[] d = cells.get(j);
                int dx = Math.abs(d[0] - c[0]);
                int dy = Math.abs(d[1] - c[1]);
                if (dx <= mergePixels && dy <= mergePixels) {
                    sumX += d[0]; sumY += d[1]; count++;
                    used[j] = true;
                }
            }

            int cx = sumX / count;
            int cy = sumY / count;
            int row = Math.min(cy / CELL, lastSliceTime.length - 1);
            int col = Math.min(cx / CELL, lastSliceTime[0].length - 1);
            lastSliceTime[row][col] = now;
            out.add(new DetectedObject(type, cx, cy));
        }
    }
}