package com.zamcan.madrassa.domain.salah;

/** Clockwise from true north. A drag rotates the map, opposite to turning the phone. */
public final class CompassHeading {
    private CompassHeading() {}
    public static float normalize(float degrees) {
        return (degrees % 360f + 360f) % 360f;
    }
    public static float delta(float from, float to) {
        return normalize(to - from + 180f) - 180f;
    }
    public static float smooth(float previous, float reading) {
        if (!Float.isFinite(reading)) return previous;
        if (!Float.isFinite(previous)) return normalize(reading);
        return normalize(previous + delta(previous, reading) * .32f);
    }
    public static float drag(float heading, float start, float end) {
        return normalize(heading - delta(start, end));
    }
}
