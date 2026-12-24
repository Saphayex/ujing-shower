package com.dot.ujingshower.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Ticket card: rounded rect with side notches and a dashed perforation line. */
public final class TicketDrawable extends Drawable {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dash = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float radius, notch, dashYRatio;
    private final int bgColor;

    public TicketDrawable(int surface, int bg, int outline, float radiusPx, float notchPx,
                          float dashYRatio) {
        fill.setColor(surface);
        fill.setStyle(Paint.Style.FILL);
        dash.setColor(outline);
        dash.setStyle(Paint.Style.STROKE);
        dash.setStrokeWidth(2f);
        dash.setPathEffect(new DashPathEffect(new float[]{10f, 8f}, 0f));
        this.radius = radiusPx;
        this.notch = notchPx;
        this.dashYRatio = dashYRatio;
        this.bgColor = bg;
    }

    @Override public void draw(Canvas canvas) {
        Rect b = getBounds();
        float dashY = b.top + b.height() * dashYRatio;
        Path path = new Path();
        path.addRoundRect(new RectF(b), radius, radius, Path.Direction.CW);
        canvas.drawPath(path, fill);
        // Notches: punch bg-colored circles at both ends of the perforation.
        Paint punch = new Paint(Paint.ANTI_ALIAS_FLAG);
        punch.setColor(bgColor);
        canvas.drawCircle(b.left, dashY, notch, punch);
        canvas.drawCircle(b.right, dashY, notch, punch);
        canvas.drawLine(b.left + notch + 14f, dashY, b.right - notch - 14f, dashY, dash);
    }

    @Override public void setAlpha(int alpha) { fill.setAlpha(alpha); dash.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter filter) {
        fill.setColorFilter(filter); dash.setColorFilter(filter);
    }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
