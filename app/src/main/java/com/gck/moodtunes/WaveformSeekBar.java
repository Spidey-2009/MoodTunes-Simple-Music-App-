package com.gck.moodtunes;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import java.util.Random;

/**
 * A horizontal waveform "seek bar": a row of bars whose heights are randomly
 * seeded (real per-sample amplitude isn't available without decoding the
 * whole file, so this approximates the look), colored to show playback
 * progress, and draggable to seek - same role as a normal SeekBar but
 * matching the mockup's audio-waveform style instead of a plain line.
 */
public class WaveformSeekBar extends View {

    public interface OnSeekListener {
        void onSeek(int progressMs);
    }

    private static final int BAR_COUNT = 46;
    private final float[] barHeights = new float[BAR_COUNT];
    private final Paint playedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint remainingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private int max = 1;
    private int progress = 0;
    private OnSeekListener listener;
    private boolean userTouching = false;

    public WaveformSeekBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        remainingPaint.setColor(0x40FFFFFF);
        playedPaint.setColor(Color.WHITE);
        reseed(new Random(42));
    }

    private void reseed(Random random) {
        for (int i = 0; i < BAR_COUNT; i++) {
            // A gentle up-down-up shape so it doesn't look like flat noise.
            float envelope = (float) Math.sin(Math.PI * i / BAR_COUNT) * 0.7f + 0.3f;
            barHeights[i] = envelope * (0.35f + random.nextFloat() * 0.65f);
        }
    }

    public void setColors(int playedColor, int remainingColor) {
        playedPaint.setColor(playedColor);
        remainingPaint.setColor(remainingColor);
        invalidate();
    }

    public void setMax(int max) {
        this.max = Math.max(1, max);
        invalidate();
    }

    public void setProgress(int progress) {
        this.progress = progress;
        invalidate();
    }

    public void setOnSeekListener(OnSeekListener listener) {
        this.listener = listener;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width == 0 || height == 0) return;

        float barWidth = (float) width / BAR_COUNT;
        float gap = barWidth * 0.35f;
        float playedFraction = max > 0 ? (float) progress / max : 0f;
        int playedBars = Math.round(playedFraction * BAR_COUNT);

        for (int i = 0; i < BAR_COUNT; i++) {
            float barHeight = height * barHeights[i];
            float top = (height - barHeight) / 2f;
            float left = i * barWidth + gap / 2f;
            float right = left + (barWidth - gap);
            Paint paint = i < playedBars ? playedPaint : remainingPaint;
            canvas.drawRoundRect(left, top, right, top + barHeight, barWidth / 2f, barWidth / 2f, paint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
                userTouching = true;
                float fraction = Math.max(0f, Math.min(1f, event.getX() / getWidth()));
                progress = Math.round(fraction * max);
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                if (userTouching && listener != null) listener.onSeek(progress);
                userTouching = false;
                return true;
        }
        return super.onTouchEvent(event);
    }

    public boolean isUserTouching() {
        return userTouching;
    }
}
