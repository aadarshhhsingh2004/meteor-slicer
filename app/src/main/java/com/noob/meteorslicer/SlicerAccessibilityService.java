package com.noob.meteorslicer;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import java.util.concurrent.ConcurrentHashMap;

public class SlicerAccessibilityService extends AccessibilityService {
    private static final String TAG = "SlicerA11y";
    private static SlicerAccessibilityService instance;
    private static boolean serviceRunning = false;
    private static final long GESTURE_COOLDOWN_MS = 250;
    private static final int REGION_SIZE = 120;
    private final ConcurrentHashMap<Long, Long> lastGestureTime = new ConcurrentHashMap<>();
    private static final int  SWIPE_LENGTH_PX = 180;
    private static final long  SWIPE_DURATION_MS = 55;
    private static final double[] SLICE_ANGLES_RAD = {
        Math.toRadians(45), Math.toRadians(135), Math.toRadians(-45), Math.toRadians(225)
    };
    private int angleIndex = 0;
    @Override protected void onServiceConnected() { super.onServiceConnected(); instance = this; serviceRunning = true; Log.d(TAG, "connected"); }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() { Log.d(TAG, "interrupted"); }
    @Override public void onDestroy() { instance = null; serviceRunning = false; super.onDestroy(); }
    public static SlicerAccessibilityService getInstance() { return instance; }
    public static boolean isRunning() { return serviceRunning; }
    public void sliceAt(int x, int y) {
        long key = ((long)(x/REGION_SIZE) << 32) | (y / REGION_SIZE);
        long now = System.currentTimeMillis();
        Long last = lastGestureTime.get(key);
        if (last != null && now - last < GESTURE_COOLDOWN_MS) return;
        lastGestureTime.put(key, now);
        double angle = SLICE_ANGLES_RAD[angleIndex % SLICE_ANGLES_RAD.length];
        angleIndex++;
        float half = SWIPE_LENGTH_PX / 2.0f;
        float x1 = x - (float)(half * Math.cos(angle));
        float y1 = y - (float)(half * Math.sin(angle));
        float x2 = x + (float)(half * Math.cos(angle));
        float y2 = y + (float)(half * Math.sin(angle));
        Path path = new Path(); path.moveTo(x1, y1); path.lineTo(x2, y2);
        GestureDescription.StrokeDescription stroke = new GestureDescription.StrokeDescription(path, 0, SWIPE_DURATION_MS);
        GestureDescription gesture = new GestureDescription.Builder().addStroke(stroke).build();
        dispatchGesture(gesture, null, null);
        Log.d(TAG, "sliceAt "+x+","+y);
    }
}
