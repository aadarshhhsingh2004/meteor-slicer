package com.noob.meteorslicer;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AccessibilityService — the gesture dispatcher.
 *
 * MediaProjection lives in ScreenCaptureService (a foreground service).
 * This service receives detected meteor coordinates and fires swipe gestures
 * via GestureDescription.dispatchGesture(), which works without root.
 *
 * GESTURE STRATEGY:
 *   A "slice" is a short diagonal swipe centered on the meteor's head.
 *   Length: 180px (real screen coords). Duration: 60ms.
 *   Direction: randomized slightly to look natural and avoid anti-cheat pattern detection.
 *
 * DEDUPLICATION:
 *   Each screen region gets a cooldown so we don't spam 30 gestures/second
 *   on the same meteor. Cooldown matches MeteorDetector's COOLDOWN_MS.
 */
public class SlicerAccessibilityService extends AccessibilityService {

    private static final String TAG = "SlicerA11y";

    // Singleton reference — ScreenCaptureService calls sliceAt() through this
    private static SlicerAccessibilityService instance;
    private static boolean serviceRunning = false;

    // Per-region gesture cooldown (ms) — prevents gesture queue overflow
    private static final long GESTURE_COOLDOWN_MS = 250;
    private static final int  REGION_SIZE = 120; // pixels — merge gestures in same region
    private final ConcurrentHashMap<Long, Long> lastGestureTime = new ConcurrentHashMap<>();

    // Swipe parameters
    private static final int   SWIPE_LENGTH_PX = 180;  // real screen pixels
    private static final long  SWIPE_DURATION_MS = 55; // ms — fast but registers as swipe

    // Gesture direction rotates through these angles for variety
    private static final double[] SLICE_ANGLES_RAD = {
        Math.toRadians(45),   // bottom-right
        Math.toRadians(135),  // bottom-left
        Math.toRadians(-45),  // top-right
        Math.toRadians(225),  // bottom-left alt
    };
    private int angleIndex = 0;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        serviceRunning = true;
        Log.d(TAG, "Accessibility service connected");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // We don't need UI events — gesture dispatch only
    }

    @Override
    public void onInterrupt() {
        Log.d(TAG, "Service interrupted");
    }

    @Override
    public void onDestroy() {
        instance = null;
        serviceRunning = false;
        super.onDestroy();
    }

    public static SlicerAccessibilityService getInstance() {
        return instance;
    }

    public static boolean isRunning() {
        return serviceRunning;
    }

    /**
     * Dispatches a slice gesture centered at (x, y) in real screen coordinates.
     * Called from ScreenCaptureService on the capture thread — thread-safe.
     *
     * @param x center X (real screen px)
     * @param y center Y (real screen px)
     */
    public void sliceAt(int x, int y) {
        // Region dedup: bucket into REGION_SIZE grid
        long regionKey = ((long)(x / REGION_SIZE)) * 100000L + (y / REGION_SIZE);
        long now = System.currentTimeMillis();
        Long last = lastGestureTime.get(regionKey);
        if (last != null && now - last < GESTURE_COOLDOWN_MS) return;
        lastGestureTime.put(regionKey, now);

        // Pick next angle
        double angle = SLICE_ANGLES_RAD[angleIndex % SLICE_ANGLES_RAD.length];
        angleIndex++;

        // Compute swipe start and end from center
        int halfLen = SWIPE_LENGTH_PX / 2;
        float startX = x - (float)(Math.cos(angle) * halfLen);
        float startY = y - (float)(Math.sin(angle) * halfLen);
        float endX   = x + (float)(Math.cos(angle) * halfLen);
        float endY   = y + (float)(Math.sin(angle) * halfLen);

        // Clamp to screen bounds
        startX = Math.max(10, Math.min(startX, ScreenCaptureService.SCREEN_WIDTH  - 10));
        startY = Math.max(10, Math.min(startY, ScreenCaptureService.SCREEN_HEIGHT - 10));
        endX   = Math.max(10, Math.min(endX,   ScreenCaptureService.SCREEN_WIDTH  - 10));
        endY   = Math.max(10, Math.min(endY,   ScreenCaptureService.SCREEN_HEIGHT - 10));

        Path path = new Path();
        path.moveTo(startX, startY);
        path.lineTo(endX, endY);

        GestureDescription.StrokeDescription stroke =
                new GestureDescription.StrokeDescription(path, 0, SWIPE_DURATION_MS);

        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(stroke)
                .build();

        dispatchGesture(gesture, new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription gestureDescription) {
                // Gesture fired successfully
            }
            @Override
            public void onCancelled(GestureDescription gestureDescription) {
                Log.w(TAG, "Gesture cancelled at (" + x + "," + y + ")");
            }
        }, null);
    }
}
