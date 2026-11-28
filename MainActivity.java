package com.noob.meteorslicer;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;

public class MainActivity extends AppCompatActivity {

    private static final int REQUEST_MEDIA_PROJECTION = 100;

    private Button btnAccessibility;
    private Button btnStartStop;
    private TextView tvStatus;
    private MediaProjectionManager projectionManager;
    private boolean isRunning = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        btnAccessibility = findViewById(R.id.btnAccessibility);
        btnStartStop = findViewById(R.id.btnStartStop);
        tvStatus = findViewById(R.id.tvStatus);

        projectionManager = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);

        btnAccessibility.setOnClickListener(v -> {
            // Open accessibility settings so user can enable the service
            Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            startActivity(intent);
        });

        btnStartStop.setOnClickListener(v -> {
            if (!isRunning) {
                startProjection();
            } else {
                stopSlicer();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateAccessibilityStatus();
    }

    private void updateAccessibilityStatus() {
        boolean enabled = SlicerAccessibilityService.isRunning();
        if (enabled) {
            tvStatus.setText("Accessibility: ✓ Enabled — tap START to begin");
            btnStartStop.setEnabled(true);
        } else {
            tvStatus.setText(getString(R.string.status_idle));
            btnStartStop.setEnabled(false);
        }
    }

    private void startProjection() {
        // Request MediaProjection permission — user sees a system dialog
        Intent captureIntent = projectionManager.createScreenCaptureIntent();
        startActivityForResult(captureIntent, REQUEST_MEDIA_PROJECTION);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_MEDIA_PROJECTION) {
            if (resultCode == Activity.RESULT_OK && data != null) {
                // Pass projection token to the foreground service
                Intent serviceIntent = new Intent(this, ScreenCaptureService.class);
                serviceIntent.putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode);
                serviceIntent.putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data);
                startForegroundService(serviceIntent);

                isRunning = true;
                btnStartStop.setText(getString(R.string.btn_stop));
                btnStartStop.setBackgroundTintList(
                        getColorStateList(android.R.color.holo_red_light));
                tvStatus.setText(getString(R.string.status_running));
            }
        }
    }

    private void stopSlicer() {
        Intent serviceIntent = new Intent(this, ScreenCaptureService.class);
        serviceIntent.setAction(ScreenCaptureService.ACTION_STOP);
        startService(serviceIntent);

        isRunning = false;
        btnStartStop.setText(getString(R.string.btn_start));
        btnStartStop.setBackgroundTintList(getColorStateList(android.R.color.holo_green_light));
        tvStatus.setText(getString(R.string.status_stopped));
    }
}
