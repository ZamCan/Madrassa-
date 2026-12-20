package com.zamcan.madrassa.solo;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.widget.ImageView;

/** Bounded pinch, double-tap and pan for the publisher's unchanged PDF page. */
final class ZoomPageView extends ImageView {
    private final Matrix transform = new Matrix();
    private final ScaleGestureDetector pinch;
    private final GestureDetector taps;
    private float zoom = 1, lastX, lastY;
    ZoomPageView(Context context) {
        super(context); setScaleType(ScaleType.MATRIX);
        pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                float next = Math.max(1, Math.min(4, zoom * detector.getScaleFactor()));
                transform.postScale(next / zoom, next / zoom, detector.getFocusX(), detector.getFocusY());
                zoom = next; constrain(); return true;
            }
        });
        taps = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent event) { return true; }
            @Override public boolean onSingleTapConfirmed(MotionEvent event) { performClick(); return true; }
            @Override public boolean onDoubleTap(MotionEvent event) {
                if (zoom > 1) fit();
                else { transform.postScale(2.5f, 2.5f, event.getX(), event.getY()); zoom = 2.5f; constrain(); }
                return true;
            }
        });
    }
    @Override public void setImageBitmap(Bitmap image) { super.setImageBitmap(image); fit(); }
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) { super.onSizeChanged(w, h, oldw, oldh); fit(); }
    private RectF source() { return new RectF(0, 0, getDrawable().getIntrinsicWidth(), getDrawable().getIntrinsicHeight()); }
    private void fit() {
        if (getDrawable() == null || getWidth() == 0 || getHeight() == 0) return;
        zoom = 1; transform.setRectToRect(source(), new RectF(0, 0, getWidth(), getHeight()), Matrix.ScaleToFit.CENTER);
        setImageMatrix(transform);
    }
    private void constrain() {
        if (getDrawable() == null) return;
        RectF bounds = source(); transform.mapRect(bounds);
        float dx = bounds.width() <= getWidth() ? getWidth() / 2f - bounds.centerX()
                : bounds.left > 0 ? -bounds.left : bounds.right < getWidth() ? getWidth() - bounds.right : 0;
        float dy = bounds.height() <= getHeight() ? getHeight() / 2f - bounds.centerY()
                : bounds.top > 0 ? -bounds.top : bounds.bottom < getHeight() ? getHeight() - bounds.bottom : 0;
        transform.postTranslate(dx, dy); setImageMatrix(transform);
    }
    @Override public boolean onTouchEvent(MotionEvent event) {
        pinch.onTouchEvent(event); taps.onTouchEvent(event);
        if (event.getActionMasked() == MotionEvent.ACTION_MOVE && !pinch.isInProgress() && event.getPointerCount() == 1 && zoom > 1) {
            transform.postTranslate(event.getX() - lastX, event.getY() - lastY); constrain();
        }
        lastX = event.getX(); lastY = event.getY(); return true;
    }
    @Override public boolean performClick() { super.performClick(); return true; }
}
