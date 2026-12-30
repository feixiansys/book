package com.ereader.offline;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;

/** 由书名生成固定配色的渐变封面（和原网页一样的思路）。 */
public final class Covers {

    private Covers() {}

    public static GradientDrawable gradient(Context ctx, String title) {
        int h = hash(title);
        float hue = h % 360;
        float hue2 = (hue + 40) % 360;
        int start = Color.HSVToColor(new float[]{hue, 0.38f, 0.34f});
        int end = Color.HSVToColor(new float[]{hue2, 0.45f, 0.19f});
        GradientDrawable gd = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[]{start, end});
        gd.setCornerRadius(6f * ctx.getResources().getDisplayMetrics().density);
        return gd;
    }

    static int hash(String s) {
        int h = 0;
        for (int i = 0; i < s.length(); i++) h = (h * 31 + s.charAt(i)) | 0;
        return Math.abs(h);
    }
}
