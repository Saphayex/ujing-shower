package com.dot.ujingshower;

import android.os.Build;
import android.util.SizeF;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;
import java.util.LinkedHashMap;
import java.util.Map;

/** Only presentation: binds the already-authorized display string to eight fixed cells.
 * No network, storage, timers or authorization. Geometry never depends on characters or visibility.
 */
public final class WidgetCodePresentation {
    private WidgetCodePresentation() {}
    private static final int[] DIGITS = {
            R.id.w_digit0, R.id.w_digit1, R.id.w_digit2, R.id.w_digit3,
            R.id.w_digit4, R.id.w_digit5, R.id.w_digit6, R.id.w_digit7 };
    private static final int[] DOTS = {
            R.id.w_dot0, R.id.w_dot1, R.id.w_dot2, R.id.w_dot3,
            R.id.w_dot4, R.id.w_dot5, R.id.w_dot6, R.id.w_dot7 };

    // Minimum allocated width/height, common physical-dp font size for ALL digits.
    // One smaller fallback plus 12 fitting breakpoints (under RemoteViews' size-map limit).
    // Deliberately fixed per bucket so accessibility/font and character width cannot cause
    // different sizes in the same code or move its centers. Other widget labels retain autosize.
    private static final int[][] BUCKETS = {
            {1,   1,   12},
            {250, 110, 18},
            {280, 110, 23},
            {300, 110, 24},
            {300, 130, 28},
            {326, 110, 24},
            {326, 130, 28},
            {326, 146, 32},
            {340, 110, 24},
            {340, 130, 28},
            {340, 146, 32},
            {340, 152, 34},
            {352, 160, 36}
    };

    public static void bind(RemoteViews v, String code) {
        // Original condition: reveal only when the incoming display string has eight characters.
        boolean show = code != null && code.length() == 8;
        for (int i = 0; i < 8; i++) {
            // Do not leave an invisible old code in a hidden text view.
            v.setTextViewText(DIGITS[i], show ? code.substring(i, i + 1) : "");
            v.setViewVisibility(DIGITS[i], show ? View.VISIBLE : View.INVISIBLE);
            v.setViewVisibility(DOTS[i], show ? View.INVISIBLE : View.VISIBLE);
        }
        v.setContentDescription(R.id.w_code, show
                ? "用水码 " + code.substring(0, 4) + " " + code.substring(4) + "，点按隐藏"
                : "用水码已隐藏，点按显示");
    }

    private static RemoteViews sizedCopy(RemoteViews template, int fontDp) {
        RemoteViews output = new RemoteViews(template);
        for (int id : DIGITS) {
            output.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, fontDp);
        }
        return output;
    }

    /** API 31+ chooses matching viewport. No generated bitmaps or content-based sizing. */
    public static RemoteViews responsive(RemoteViews full, RemoteViews compact) {
        // Size-map RemoteViews constructor is API 31+; older hosts get the full layout.
        if (Build.VERSION.SDK_INT < 31) return full;
        Map<SizeF, RemoteViews> variants = new LinkedHashMap<>();
        for (int[] b : BUCKETS) {
            variants.put(new SizeF(b[0], b[1]), sizedCopy(b[0] < 326 ? compact : full, b[2]));
        }
        return new RemoteViews(variants);
    }

    /** Independent preview and legacy-host fallback. Match the nearest fitting size bucket. */
    public static RemoteViews forSize(RemoteViews full, RemoteViews compact, int width, int height) {
        int[] best = BUCKETS[0];
        long bestDistance = Long.MAX_VALUE;
        boolean useCompact = width < 326;
        for (int[] b : BUCKETS) {
            // At wide sizes metadata stays full even when height is unusually short.
            if ((b[0] < 326) != useCompact || b[0] > width || b[1] > height) continue;
            long dw = (long) width - b[0], dh = (long) height - b[1];
            long score = dw * dw + dh * dh;
            if (score < bestDistance) {
                best = b;
                bestDistance = score;
            }
        }
        return sizedCopy(useCompact ? compact : full, best[2]);
    }
}
