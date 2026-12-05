package cn.local.spark;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** 日程上的表盘显示用户设定的发送时间，文字时间负责无障碍朗读。 */
final class SparkDial extends View {
    private static final int SOFT_BLUE = 0xff829bbd;
    private static final int PALE_BLUE = 0xffc3d5e9;
    private static final int AMBER = 0xffffb155;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int hour, minute;

    SparkDial(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    void setTime(int hour, int minute) {
        if (this.hour == hour && this.minute == minute) return;
        this.hour = hour;
        this.minute = minute;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float size = Math.min(getWidth(), getHeight());
        if (size <= 0) return;
        canvas.save();
        canvas.translate(getWidth() / 2f, getHeight() / 2f);
        canvas.scale(size / 100f, size / 100f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f);
        paint.setColor(0xff405978);
        canvas.drawCircle(0, 0, 46, paint);
        for (int i = 0; i < 60; i++) {
            boolean major = i % 5 == 0;
            paint.setColor(major ? PALE_BLUE : SOFT_BLUE);
            paint.setStrokeWidth(major ? 1.8f : 0.85f);
            canvas.drawLine(0, -41, 0, major ? -35 : -39, paint);
            canvas.rotate(6);
        }
        hand(canvas, 30f * (hour % 12) + minute * .5f, 22, 3.8f, AMBER);
        hand(canvas, 6f * minute, 29, 2.7f, 0xffedf3fa);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(AMBER);
        canvas.drawCircle(0, 0, 3.4f, paint);
        canvas.restore();
    }

    private void hand(Canvas canvas, float degrees, float length, float width, int color) {
        canvas.save();
        canvas.rotate(degrees);
        paint.setColor(color);
        paint.setStrokeWidth(width);
        canvas.drawLine(0, 3, 0, -length, paint);
        canvas.restore();
    }
}
