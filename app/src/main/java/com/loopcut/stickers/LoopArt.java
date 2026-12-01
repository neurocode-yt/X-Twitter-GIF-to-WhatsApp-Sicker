package com.loopcut.stickers;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

final class LoopArt extends View {
    static final int LINK = 0;
    static final int GRID = 1;
    static final int PLACEHOLDER = 2;

    private final int art;
    private final int tint;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    LoopArt(Context context, int art, int tint) {
        super(context);
        this.art = art;
        this.tint = tint;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        switch (art) {
            case LINK -> drawLink(canvas);
            case GRID -> drawGrid(canvas);
            case PLACEHOLDER -> drawPlaceholder(canvas);
            default -> {}
        }
    }

    private void drawLink(Canvas canvas) {
        canvas.save();
        canvas.scale(getWidth() / 24f, getHeight() / 24f);
        canvas.rotate(-43, 12, 12);
        stroke(tint, 1.9f);
        canvas.drawRoundRect(2.5f, 8.2f, 11.3f, 15.8f, 3.7f, 3.7f, paint);
        canvas.drawRoundRect(12.7f, 8.2f, 21.5f, 15.8f, 3.7f, 3.7f, paint);
        canvas.drawLine(8.6f, 12f, 15.4f, 12f, paint);
        canvas.restore();
    }

    private void drawGrid(Canvas canvas) {
        fill(tint);
        float tile = 14f * getResources().getDisplayMetrics().density;
        for (int row = 0; row * tile < getHeight(); row++) {
            for (int col = row % 2; col * tile < getWidth(); col += 2) {
                canvas.drawRect(col * tile, row * tile, (col + 1) * tile, (row + 1) * tile, paint);
            }
        }
        RectF border = new RectF(0.75f, 0.75f, getWidth() - 0.75f, getHeight() - 0.75f);
        float corner = 19f * getResources().getDisplayMetrics().density;
        stroke(MainActivity.LINE, 1.5f);
        canvas.drawRoundRect(border, corner, corner, paint);
    }

    private void drawPlaceholder(Canvas canvas) {
        canvas.save();
        canvas.scale(getWidth() / 104f, getHeight() / 82f);

        canvas.save();
        canvas.rotate(13, 61, 44);
        fill(0xff49644b);
        canvas.drawRoundRect(34, 22, 84, 71, 10, 10, paint);
        stroke(0xff79977a, 1.1f);
        canvas.drawRoundRect(34, 22, 84, 71, 10, 10, paint);
        canvas.restore();

        canvas.save();
        canvas.rotate(-11, 49, 43);
        Path sticker = new Path();
        sticker.moveTo(32, 16);
        sticker.lineTo(63, 16);
        sticker.quadTo(73, 16, 73, 26);
        sticker.lineTo(73, 50);
        sticker.quadTo(73, 55, 69, 59);
        sticker.lineTo(58, 69);
        sticker.quadTo(55, 72, 51, 72);
        sticker.lineTo(32, 72);
        sticker.quadTo(21, 72, 21, 61);
        sticker.lineTo(21, 27);
        sticker.quadTo(21, 16, 32, 16);
        fill(0xffd6cef9);
        canvas.drawPath(sticker, paint);

        Path corner = new Path();
        corner.moveTo(55, 70);
        corner.lineTo(55, 60);
        corner.quadTo(55, 54, 62, 54);
        corner.lineTo(71, 54);
        corner.quadTo(70, 57, 67, 60);
        corner.lineTo(58, 69);
        corner.close();
        fill(0xff9891bf);
        canvas.drawPath(corner, paint);

        Path play = new Path();
        play.moveTo(41, 34);
        play.quadTo(41, 31, 44, 33);
        play.lineTo(55, 39);
        play.quadTo(58, 41, 55, 43);
        play.lineTo(44, 50);
        play.quadTo(41, 52, 41, 49);
        play.close();
        fill(0xff332b47);
        canvas.drawPath(play, paint);
        canvas.restore();

        sparkle(canvas, 88, 17, 8);
        sparkle(canvas, 13, 62, 5);
        fill(0xff809980);
        canvas.drawCircle(15, 19, 1.8f, paint);
        canvas.drawCircle(90, 58, 1.6f, paint);
        canvas.restore();
    }

    private void sparkle(Canvas canvas, float x, float y, float radius) {
        Path path = new Path();
        path.moveTo(x, y - radius);
        path.quadTo(x + 1, y - 1, x + radius, y);
        path.quadTo(x + 1, y + 1, x, y + radius);
        path.quadTo(x - 1, y + 1, x - radius, y);
        path.quadTo(x - 1, y - 1, x, y - radius);
        path.close();
        fill(tint);
        canvas.drawPath(path, paint);
    }

    private void stroke(int color, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(color);
    }

    private void fill(int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
    }
}
