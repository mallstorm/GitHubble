package app.githubble.mobile.util;

import android.graphics.Color;

/** Colour interpolation shared by every screen. */
public final class Colors {
    private Colors() {}

    /** {@code a} at weight 0, {@code b} at weight 1; weight is not clamped. */
    public static int mix(int a, int b, float w) {
        return Color.rgb((int) (Color.red(a) * (1 - w) + Color.red(b) * w),
                (int) (Color.green(a) * (1 - w) + Color.green(b) * w),
                (int) (Color.blue(a) * (1 - w) + Color.blue(b) * w));
    }

    /** Same as {@link #mix} with the weight clamped to 0..1. */
    public static int blend(int base, int accent, float amount) { return mix(base, accent, Math.max(0f, Math.min(1f, amount))); }
}
