package com.zamcan.madrassa.domain.salah;

import org.junit.Test;
import static org.junit.Assert.*;

public class CompassHeadingTest {
    @Test public void settlesOnAnActualTurnAndRejectsInvalidSamples() {
        float heading=CompassHeading.smooth(Float.NaN,0);
        assertEquals(0f,heading,0f);
        for(int i=0;i<20;i++) heading=CompassHeading.smooth(heading,90f);
        assertEquals(90f,heading,.1f);
        assertEquals(heading,CompassHeading.smooth(heading,Float.NaN),0f);
    }
    @Test public void crossesNorthByTheShortPath() {
        assertEquals(2f,CompassHeading.delta(359f,1f),.01f);
        assertEquals(-2f,CompassHeading.delta(1f,359f),.01f);
        assertEquals(359.64f,CompassHeading.smooth(359f,1f),.01f);
        assertEquals(.36f,CompassHeading.smooth(1f,359f),.01f);
    }
    @Test public void draggingTurnsTheMapWithTheFingerAcrossAtanBoundary() {
        assertEquals(270f,CompassHeading.drag(0f,-90f,0f),.01f);
        assertEquals(358f,CompassHeading.drag(0f,179f,-179f),.01f);
        assertEquals(0f,CompassHeading.drag(358f,-179f,179f),.01f);
    }
}
