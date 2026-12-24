package com.dot.ujingshower;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;

/** Ticket background for the widget: rounded surface, notches, dashed divider. */
public final class TicketBackground {
    public static Bitmap draw(int w, int h, float dp, int surface, int outline) {
        Bitmap b = Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(surface);
        c.drawRoundRect(0, 0, w, h, 26 * dp, 26 * dp, p);
        float x = w - 116 * dp;
        p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        c.drawCircle(x, 0, 8 * dp, p);
        c.drawCircle(x, h, 8 * dp, p);
        p.setXfermode(null);
        p.setColor(outline);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2 * dp);
        p.setPathEffect(new DashPathEffect(new float[]{5 * dp, 4 * dp}, 0));
        c.drawLine(x, 12 * dp, x, h - 12 * dp, p);
        return b;
    }
}
