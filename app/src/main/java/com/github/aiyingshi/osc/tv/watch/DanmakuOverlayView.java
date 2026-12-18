package com.github.aiyingshi.osc.tv.watch;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 一起看聊天弹幕飘屏：自绘简单实现，多泳道从右向左滚动。
 * 只飘房间聊天，不接外部弹幕源。
 */
public class DanmakuOverlayView extends View {

    private static final int LANES = 5;
    private static final long DURATION_MS = 8_000;

    private static final class Item {
        String text;
        int lane;
        long startAt;
        float width;
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<Item> items = new ArrayList<>();
    private int nextLane;

    public DanmakuOverlayView(Context context) {
        super(context);
        init();
    }

    public DanmakuOverlayView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        float density = getResources().getDisplayMetrics().density;
        paint.setColor(0xFFFFFFFF);
        paint.setTextSize(15 * density);
        shadow.setColor(0xAA000000);
        shadow.setTextSize(15 * density);
        setClickable(false);
        setFocusable(false);
    }

    public void shoot(String text) {
        if (text == null || text.isEmpty() || getWidth() == 0) return;
        Item item = new Item();
        item.text = text.length() > 60 ? text.substring(0, 60) : text;
        item.lane = nextLane;
        nextLane = (nextLane + 1) % LANES;
        item.startAt = System.currentTimeMillis();
        item.width = paint.measureText(item.text);
        items.add(item);
        if (items.size() > 60) items.remove(0);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (items.isEmpty()) return;
        long now = System.currentTimeMillis();
        float laneHeight = paint.getTextSize() * 1.7f;
        Iterator<Item> iterator = items.iterator();
        while (iterator.hasNext()) {
            Item item = iterator.next();
            float progress = (now - item.startAt) / (float) DURATION_MS;
            if (progress >= 1f) {
                iterator.remove();
                continue;
            }
            float x = getWidth() - progress * (getWidth() + item.width);
            float y = laneHeight * (item.lane + 1);
            canvas.drawText(item.text, x + 1.5f, y + 1.5f, shadow);
            canvas.drawText(item.text, x, y, paint);
        }
        if (!items.isEmpty()) postInvalidateDelayed(16);
    }
}
