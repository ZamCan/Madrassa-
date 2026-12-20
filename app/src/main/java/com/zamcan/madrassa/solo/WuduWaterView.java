package com.zamcan.madrassa.solo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/** Small, on-demand illustration of a running tap for the ablution lesson. */
final class WuduWaterView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path tap = new Path();
    private final long started = SystemClock.uptimeMillis();

    WuduWaterView(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        tap.moveTo(29, 46);
        tap.cubicTo(29, 27, 45, 20, 64, 20);
        tap.cubicTo(84, 20, 94, 32, 94, 47);
        tap.lineTo(94, 57);
        tap.lineTo(80, 57);
        tap.lineTo(80, 47);
        tap.cubicTo(80, 39, 74, 34, 64, 34);
        tap.cubicTo(51, 34, 43, 38, 43, 47);
        tap.lineTo(43, 69);
        tap.lineTo(29, 69);
        tap.close();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float scale = Math.min(getWidth() / 120f, getHeight() / 112f);
        canvas.save();
        canvas.translate((getWidth() - 120 * scale) / 2, (getHeight() - 112 * scale) / 2);
        canvas.scale(scale, scale);
        paint.setColor(0xfff3e8d3);
        canvas.drawRoundRect(5, 6, 115, 108, 18, 18, paint);
        paint.setColor(0xffddc7a5);
        canvas.drawOval(66, 98, 107, 104, paint);
        paint.setShader(new LinearGradient(29, 20, 94, 57,
                new int[]{0xff775638, 0xffdfbb81, 0xff8d6740},
                null, Shader.TileMode.CLAMP));
        canvas.drawPath(tap, paint);
        canvas.drawRoundRect(21, 64, 51, 74, 3, 3, paint);
        canvas.drawRoundRect(28, 51, 50, 56, 2, 2, paint);
        paint.setShader(null);
        float phase = ((SystemClock.uptimeMillis() - started) % 950L) / 950f;
        for (int i = 0; i < 6; i++) {
            float position = (phase + i / 6f) % 1f;
            paint.setColor(Color.argb(Math.round(200 - 115 * position), 62, 134, 150));
            float x = 86 + (i % 3 - 1) * (1.4f + position);
            canvas.drawRoundRect(x, 58 + 38 * position, x + 1.8f,
                    63 + 38 * position, 1, 1, paint);
        }
        canvas.restore();
        if (isShown()) postInvalidateDelayed(33);
    }
}
