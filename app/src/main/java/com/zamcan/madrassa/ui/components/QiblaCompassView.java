package com.zamcan.madrassa.ui.components;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import com.zamcan.madrassa.R;

/** Native compass dial and Qibla pointer share the current true-north sensor heading. */
public final class QiblaCompassView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path pointer = new Path();
    private final String[] cardinals;
    private double bearing = Double.NaN;
    private double heading;
    private boolean reliable;

    public QiblaCompassView(Context context) {
        super(context);
        cardinals = context.getResources().getStringArray(R.array.compass_cardinals);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void setBearing(double degrees) { bearing = degrees; invalidate(); }

    public void setHeading(double degrees, boolean accurate) {
        if (accurate) heading = degrees;
        reliable = accurate;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float x = getWidth() / 2f, y = getHeight() / 2f;
        float r = Math.min(x, y) * .92f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(getContext().getColor(R.color.edunoor_surface));
        canvas.drawCircle(x, y, r, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(r * .012f);
        paint.setColor(getContext().getColor(R.color.edunoor_gold_deep));
        canvas.drawCircle(x, y, r, paint);
        canvas.save();
        canvas.rotate((float)-heading, x, y);
        for (int tick = 0; tick < 72; tick++) {
            float length = tick % 18 == 0 ? .10f : tick % 6 == 0 ? .065f : .033f;
            canvas.drawLine(x, y - r * .95f, x, y - r * (.95f - length), paint);
            canvas.rotate(5, x, y);
        }
        canvas.restore();
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(r * .20f);
        paint.setColor(getContext().getColor(R.color.edunoor_ink));
        for (int cardinal = 0; cardinal < 4; cardinal++) {
            double angle = Math.toRadians(90 * cardinal - heading);
            canvas.drawText(cardinals[cardinal], x + (float)Math.sin(angle) * r * .70f,
                    y - (float)Math.cos(angle) * r * .70f + r * .06f, paint);
        }
        if (Double.isFinite(bearing)) {
            canvas.save();
            canvas.rotate((float)(bearing - heading), x, y);
            paint.setColor(getContext().getColor(R.color.edunoor_gold_deep));
            paint.setAlpha(reliable ? 255 : 100);
            pointer.reset();
            pointer.moveTo(x, y - r * .57f);
            pointer.lineTo(x + r * .16f, y + r * .18f);
            pointer.lineTo(x, y + r * .10f);
            pointer.lineTo(x - r * .16f, y + r * .18f);
            pointer.close();
            canvas.drawPath(pointer, paint);
            paint.setAlpha(255);
            canvas.restore();
        }
        canvas.drawCircle(x, y, r * .045f, paint);
    }
}
