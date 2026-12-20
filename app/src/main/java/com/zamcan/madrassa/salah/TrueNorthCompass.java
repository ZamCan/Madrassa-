package com.zamcan.madrassa.salah;

import android.app.Activity;
import android.hardware.GeomagneticField;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.Surface;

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
    private boolean reliable = true;

    public TrueNorthCompass(Activity activity, Listener listener) {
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
        if (sensors == null) return false;
        Sensor sensor = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        if (sensor == null) sensor = sensors.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR);
        return sensor != null && sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI);
    }

    public void stop() {
        if (sensors != null) sensors.unregisterListener(this);
    }

    @Override public void onSensorChanged(SensorEvent event) {
        SensorManager.getRotationMatrixFromVector(matrix, event.values);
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
        if (Float.isNaN(filtered)) filtered = heading;
        else filtered += ((heading - filtered + 540) % 360 - 180) * 0.22f;
        // Rebase before modulo arithmetic can overflow its intended circular range.
        filtered = (filtered + 360) % 360;
        listener.heading(filtered, reliable && Math.abs(angles[1]) < Math.PI / 3
                && Math.abs(angles[2]) < Math.PI / 3);
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {
        reliable = accuracy != SensorManager.SENSOR_STATUS_UNRELIABLE;
    }
}
