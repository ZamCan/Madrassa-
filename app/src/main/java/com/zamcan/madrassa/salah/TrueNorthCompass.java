package com.zamcan.madrassa.salah;

import android.app.Activity;
import android.hardware.GeomagneticField;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.Surface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.zamcan.madrassa.domain.salah.CompassHeading;

import com.zamcan.madrassa.domain.geography.LocationProfile;

public final class TrueNorthCompass implements SensorEventListener {
    public interface Listener {
        void heading(float degrees, boolean reliable);
    }

    private final Activity activity;
    private final SensorManager sensors;
    private final Listener listener;
    private final float[] matrix = new float[9];
    private final float[] adjusted = new float[9];
    private final float[] angles = new float[3];
    private float declination;
    private float filtered = Float.NaN;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final float[] gravity = new float[3], field = new float[3];
    private Sensor primary, magnetometer;
    private int source;
    private boolean haveGravity, haveField, fieldReliable;
    private long lastReading;
    private final Runnable unavailable;
    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            if (primary == null) return;
            long elapsed = SystemClock.uptimeMillis() - lastReading;
            if (elapsed < 2500) handler.postDelayed(this, 2500 - elapsed);
            else if (!tryNext()) unavailable.run();
        }
    };

    public TrueNorthCompass(Activity activity, Listener listener, Runnable unavailable) {
        this.unavailable = unavailable;
        this.activity = activity;
        this.listener = listener;
        sensors = activity.getSystemService(SensorManager.class);
    }

    public void useLocation(LocationProfile location) {
        declination = new GeomagneticField((float) location.latitude, (float) location.longitude,
                0, System.currentTimeMillis()).getDeclination();
    }

    public boolean start() {
        filtered = Float.NaN;
        source = 0;
        return tryNext();
    }

    private boolean register(Sensor sensor) {
        return sensor != null && sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME);
    }

    private boolean tryNext() {
        stop();
        if (sensors == null) return false;
        int[] types = {Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR,
                Sensor.TYPE_ACCELEROMETER};
        while (source < types.length) {
            int type = types[source++];
            primary = sensors.getDefaultSensor(type);
            if (type == Sensor.TYPE_ACCELEROMETER) {
                magnetometer = sensors.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
            }
            if (register(primary) && (type != Sensor.TYPE_ACCELEROMETER || register(magnetometer))) {
                lastReading = SystemClock.uptimeMillis();
                handler.postDelayed(watchdog, 2500);
                return true;
            }
            stop();
        }
        return false;
    }

    public void stop() {
        handler.removeCallbacks(watchdog);
        if (sensors != null) sensors.unregisterListener(this);
        primary = magnetometer = null;
        haveGravity = haveField = fieldReliable = false;
    }

    @Override public void onSensorChanged(SensorEvent event) {
        if (primary == null || (event.sensor != primary && event.sensor != magnetometer)) return;
        boolean reliable = event.accuracy >= SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM;
        if (magnetometer == null) {
            SensorManager.getRotationMatrixFromVector(matrix, event.values);
        } else {
            if (event.sensor == magnetometer) {
                System.arraycopy(event.values, 0, field, 0, 3);
                haveField = true;
                fieldReliable = reliable;
            } else {
                System.arraycopy(event.values, 0, gravity, 0, 3);
                haveGravity = true;
            }
            if (!haveField || !haveGravity || !SensorManager.getRotationMatrix(matrix, null, gravity, field)) return;
            reliable = fieldReliable;
        }
        int x = SensorManager.AXIS_X;
        int y = SensorManager.AXIS_Y;
        switch (activity.getWindowManager().getDefaultDisplay().getRotation()) {
            case Surface.ROTATION_90:
                x = SensorManager.AXIS_Y;
                y = SensorManager.AXIS_MINUS_X;
                break;
            case Surface.ROTATION_180:
                x = SensorManager.AXIS_MINUS_X;
                y = SensorManager.AXIS_MINUS_Y;
                break;
            case Surface.ROTATION_270:
                x = SensorManager.AXIS_MINUS_Y;
                y = SensorManager.AXIS_X;
                break;
            default:
                break;
        }
        SensorManager.remapCoordinateSystem(matrix, x, y, adjusted);
        SensorManager.getOrientation(adjusted, angles);
        float heading = ((float) Math.toDegrees(angles[0]) + declination + 360) % 360;
        if (!Float.isFinite(heading)) return;
        lastReading = SystemClock.uptimeMillis();
        filtered = CompassHeading.smooth(filtered, heading);
        listener.heading(filtered, reliable && Math.abs(angles[1]) < Math.PI / 3
                && Math.abs(angles[2]) < Math.PI / 3);
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {
        // Use the accuracy of each actual reading, including after a sensor change.
    }
}
