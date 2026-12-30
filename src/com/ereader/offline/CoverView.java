package com.ereader.offline;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.FrameLayout;

/** 固定 3:4 比例的封面容器，宽度由网格决定，高度自动算。 */
public class CoverView extends FrameLayout {

    public CoverView(Context context) { super(context); }
    public CoverView(Context context, AttributeSet attrs) { super(context, attrs); }
    public CoverView(Context context, AttributeSet attrs, int defStyle) { super(context, attrs, defStyle); }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        if (width <= 0) width = 100;
        int height = Math.round(width * 4f / 3f);
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
    }
}
