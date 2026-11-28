package com.noob.meteorslicer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.DisplayMetrics;
import android.util.Log;
import androidx.core.app.NotificationCompat;
import java.nio.ByteBuffer;

/**
 * Foreground service that:
 * 1. Holds the MediaProjection token (required by Android 10+)
 * 2. Captures frames from a VirtualDisplay via ImageReader
 * 3. Passes each frame to MeteorDetector for analysis
 * 4. Sends detected meteor positions to SlicerAccessibilityService for gesture dispatch
 */
public class ScreenCaptureService extends Service {

    private static final String TAG = "ScreenCaptureService";
    public static final String EXTRA_RESULT_CODE = "result_code";
    public static final String EXTRA_RESULT_DATA = "result_data";
    public static final String ACTION_STOP = "com.noob.meteorslicer.STOP";

    private static final String CHANNEL_ID = "MeteorSlicerChannel";
    private static final int NOTIFICATION_ID = 1;

    // Screen dimensions — matches Slice app target device
    public static final int SCREEN_WIDTH  = 1080;
    public static final int SCREEN_HEIGHT = 2406;
    // Capture at half resolution for speed — detector scales coordinates back up
    private static final int CAPTURE_WIDTH  = 540;
    private static final int CAPTURE_HEIGHT = 1203;

    // Frame rate: capture every 33ms (~30fps). Meteors fall slowly, 30fps is enough.
    private static final long CAPTURE_INTERVAL_MS = 33;

    private MediaProjection mediaProjection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;
    private HandlerThread captureThread;
    private Handler captureHandler;
    private MeteorDetector detector;
    private boolean running = false;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        detector = new MeteorDetector();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopCapture();
            stopSelf();
            return START_NOT_STICKY;
        }

        // Start as foreground with notification (required for mediaProjection type)
        startForeground(NOTIFICATION_ID, buildNotification());

        int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, -1);
        Intent resultData = intent.getParcelableExtra(EXTRA_RESULT_DATA);

        MediaProjectionManager mgr =
                (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        mediaProjection = mgr.getMediaProjection(resultCode, resultData);

        if (mediaProjection == null) {
            Log.e(TAG, "Failed to get MediaProjection");
            stopSelf();
            return START_NOT_STICKY;
        }

        // Register a callback so we know if projection is revoked
        mediaProjection.registerCallback(new MediaProjection.Callback() {
            @Override
            public void onStop() {
                stopCapture();
            }
        }, null);

        startCapture();
        return START_STICKY;
    }

    private void startCapture() {
        captureThread = new HandlerThread("CaptureThread");
        captureThread.start();
        captureHandler = new Handler(captureThread.getLooper());

        // ImageReader: single buffer, discard old frames
        imageReader = ImageReader.newInstance(
                CAPTURE_WIDTH, CAPTURE_HEIGHT,
                PixelFormat.RGBA_8888, 2);

        DisplayMetrics dm = getResources().getDisplayMetrics();
        virtualDisplay = mediaProjection.createVirtualDisplay(
                "MeteorCapture",
                CAPTURE_WIDTH, CAPTURE_HEIGHT, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader.getSurface(), null, null);

        running = true;
        captureHandler.post(captureLoop);
    }

    private final Runnable captureLoop = new Runnable() {
        @Override
        public void run() {
            if (!running) return;

            android.media.Image image = imageReader.acquireLatestImage();
            if (image != null) {
                try {
                    processFrame(image);
                } finally {
                    image.close();
                }
            }

            if (running) {
                captureHandler.postDelayed(this, CAPTURE_INTERVAL_MS);
            }
        }
    };

    private void processFrame(android.media.Image image) {
        android.media.Image.Plane[] planes = image.getPlanes();
        ByteBuffer buffer = planes[0].getBuffer();
        int pixelStride = planes[0].getPixelStride();
        int rowStride = planes[0].getRowStride();
        int rowPadding = rowStride - pixelStride * CAPTURE_WIDTH;

        // Build bitmap from raw RGBA buffer
        Bitmap bmp = Bitmap.createBitmap(
                CAPTURE_WIDTH + rowPadding / pixelStride,
                CAPTURE_HEIGHT, Bitmap.Config.ARGB_8888);
        bmp.copyPixelsFromBuffer(buffer);

        // Crop to exact capture size (strip row padding)
        Bitmap cropped = Bitmap.createBitmap(bmp, 0, 0, CAPTURE_WIDTH, CAPTURE_HEIGHT);
        bmp.recycle();

        // Detect objects — returns list of DetectedObject
        java.util.List<MeteorDetector.DetectedObject> objects = detector.detect(cropped);
        cropped.recycle();

        // Send meteor positions to accessibility service for gesture dispatch
        SlicerAccessibilityService svc = SlicerAccessibilityService.getInstance();
        if (svc != null) {
            for (MeteorDetector.DetectedObject obj : objects) {
                if (obj.type == MeteorDetector.ObjectType.METEOR) {
                    // Scale capture coords back to real screen coords
                    int realX = (int)(obj.cx * (float) SCREEN_WIDTH  / CAPTURE_WIDTH);
                    int realY = (int)(obj.cy * (float) SCREEN_HEIGHT / CAPTURE_HEIGHT);
                    svc.sliceAt(realX, realY);
                }
                // SKULL — do nothing, skip
            }
        }
    }

    private void stopCapture() {
        running = false;
        if (virtualDisplay != null) { virtualDisplay.release(); virtualDisplay = null; }
        if (imageReader != null)    { imageReader.close();      imageReader = null; }
        if (mediaProjection != null){ mediaProjection.stop();   mediaProjection = null; }
        if (captureThread != null)  { captureThread.quitSafely(); captureThread = null; }
    }

    private void createNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "Meteor Slicer", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Running meteor auto-slicer");
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(channel);
    }

    private Notification buildNotification() {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Meteor Slicer Active")
                .setContentText("Auto-slicing meteors — tap to open")
                .setSmallIcon(android.R.drawable.star_on)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onDestroy() {
        stopCapture();
        super.onDestroy();
    }
}
