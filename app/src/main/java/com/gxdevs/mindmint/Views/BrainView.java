package com.gxdevs.mindmint.Views;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.gxdevs.mindmint.R;
import com.gxdevs.mindmint.Utils.BrainStage;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * The living brain. It rots as the scroll count grows, blinks, looks around and reacts to a poke.
 * It rests while it can't be seen and when the phone's animations are off (battery saver included).
 */
public class BrainView extends View {

    /** At most about 60 frames a second, also on 90 and 120 Hz screens. */
    private static final long MIN_FRAME_NANOS = 14_000_000L;
    private static final int FRAMES_BETWEEN_CHECKS = 20;
    private static final long OFF_SCREEN_CHECK_MS = 400;
    private static final long POP_MS = 600;
    private static final long CHANGE_MS = 700;
    private static final long LOOK_MS = 2500;
    /** The moment shown when the brain holds still. */
    private static final float STILL_TIME = 1.2f;
    private static final float SIMPLE_BELOW_DP = 48;

    private static final ThreadPoolExecutor BAKER = new ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), task -> new Thread(task, "brain-baker"));

    static {
        BAKER.allowCoreThreadTimeOut(true);
    }

    private final BrainPainter painter = new BrainPainter();
    private final BrainPainter.Frame frame = new BrainPainter.Frame();
    private final Rect visiblePart = new Rect();
    private final Choreographer.FrameCallback onFrame = this::onFrame;
    private final Runnable resume = this::resume;
    private final boolean idleMotion;
    private final long startedAt = SystemClock.uptimeMillis();

    @Nullable
    private Bitmap body, oldBody;
    private boolean hasScrolls, onScreen, running;
    private float decay, oldDecay;
    /** Where the brain is heading. Differs from {@link #decay} while the new body is being drawn. */
    private float target;
    /** Goes up with every change, so a body that finished too late is ignored. */
    private int version;
    private long poppedAt, changedAt, lookedAt, lastFrameNanos;
    private int framesUntilCheck;

    public BrainView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.BrainView);
        idleMotion = a.getBoolean(R.styleable.BrainView_idleMotion, true);
        frame.angry = a.getBoolean(R.styleable.BrainView_angry, false);
        a.recycle();
    }

    /** Shows the brain for this many scrolls. A later change is animated. */
    public void setScrolls(int scrolls) {
        float next = BrainStage.decay(scrolls);
        boolean first = !hasScrolls;
        hasScrolls = true;
        if (next == target || frame.angry) return;
        target = next;
        int wanted = ++version;
        int size = Math.min(getWidth(), getHeight());
        if (first || body == null || size == 0 || !onScreen) {
            decay = next;
            body = oldBody = null;
            invalidate();
            return;
        }
        BAKER.execute(() -> {
            Bitmap ready = BrainPainter.bakeBody(size, next);
            post(() -> {
                if (wanted != version || body == null) return;
                oldBody = body;
                body = ready;
                oldDecay = decay;
                decay = next;
                changedAt = SystemClock.uptimeMillis();
                start();
            });
        });
    }

    /** A quick squash and stretch, for a new scroll or a tap. */
    public void pop() {
        if (!canMove()) return;
        poppedAt = SystemClock.uptimeMillis();
        start();
    }

    /** One still picture of the brain, for places that can't draw it live, such as widgets. */
    @NonNull
    public static Bitmap picture(int size, int scrolls) {
        float decay = BrainStage.decay(scrolls);
        BrainPainter painter = new BrainPainter();
        painter.setDecay(decay);
        BrainPainter.Frame frame = new BrainPainter.Frame();
        frame.time = frame.slowTime = STILL_TIME;
        Bitmap picture = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        painter.drawFrame(new Canvas(picture), size, frame, BrainPainter.bakeBody(size, decay), null);
        return picture;
    }

    private boolean canMove() {
        return onScreen && ValueAnimator.areAnimatorsEnabled();
    }

    private boolean isReacting(long now) {
        return within(poppedAt, now, POP_MS) || within(changedAt, now, CHANGE_MS);
    }

    private static boolean within(long since, long now, long length) {
        return since != 0 && now - since < length;
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        int size = Math.min(getWidth(), getHeight());
        if (size == 0) return;
        if (body == null) body = BrainPainter.bakeBody(size, decay);
        long now = SystemClock.uptimeMillis();
        boolean moving = ValueAnimator.areAnimatorsEnabled();
        if (moving && idleMotion) {
            float time = (now - startedAt) / 1000f;
            // Added up in small steps, so the movement doesn't jump when its speed changes
            frame.slowTime += Math.min(.1f, Math.max(0, time - frame.time)) * painter.speed();
            frame.time = time;
        } else {
            frame.time = frame.slowTime = STILL_TIME;
        }
        frame.simple = size < SIMPLE_BELOW_DP * getResources().getDisplayMetrics().density;
        frame.squash = moving && within(poppedAt, now, POP_MS) ? wobble((now - poppedAt) / (float) POP_MS) * .14f : 0;
        frame.looking = within(lookedAt, now, LOOK_MS);
        frame.fade = 1;
        frame.burst = 0;
        float shown = decay;
        if (moving && oldBody != null && within(changedAt, now, CHANGE_MS)) {
            float progress = (now - changedAt) / (float) CHANGE_MS;
            frame.fade = progress;
            shown = oldDecay + (decay - oldDecay) * progress;
            if ((int) oldDecay != (int) decay) { // A whole new stage, not just a bit more rot
                frame.burst = 1 - progress;
                frame.squash += wobble(progress) * .09f;
            }
        } else {
            oldBody = null;
        }
        painter.setDecay(shown);
        int save = canvas.save();
        canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
        painter.drawFrame(canvas, size, frame, body, oldBody);
        canvas.restoreToCount(save);
    }

    private static float wobble(float progress) {
        return (float) Math.sin(3 * Math.PI * progress) * (1 - progress);
    }

    // ---------------------------------------------------------------- when to move

    private void start() {
        removeCallbacks(resume);
        invalidate();
        if (running || !canMove()) return;
        running = true;
        framesUntilCheck = 0;
        Choreographer.getInstance().postFrameCallback(onFrame);
    }

    private void stop() {
        running = false;
        removeCallbacks(resume);
        Choreographer.getInstance().removeFrameCallback(onFrame);
    }

    private void resume() {
        start();
    }

    private void onFrame(long nanos) {
        if (!running) return;
        if (!canMove() || !idleMotion && !isReacting(SystemClock.uptimeMillis())) {
            stop();
            invalidate(); // The resting pose
            return;
        }
        // Tabs next to the open one count as visible, so check that the brain can really be seen
        if (framesUntilCheck-- <= 0) {
            framesUntilCheck = FRAMES_BETWEEN_CHECKS;
            if (!getGlobalVisibleRect(visiblePart)) {
                stop();
                postDelayed(resume, OFF_SCREEN_CHECK_MS);
                return;
            }
        }
        if (nanos - lastFrameNanos >= MIN_FRAME_NANOS) {
            lastFrameNanos = nanos;
            invalidate();
        }
        Choreographer.getInstance().postFrameCallback(onFrame);
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        onScreen = isVisible;
        if (isVisible) start();
        else stop();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        version++;
        decay = target;
        body = oldBody = null;
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        version++;
        decay = target;
        body = oldBody = null;
        super.onDetachedFromWindow();
    }

    /** When it can be tapped, the eyes follow the finger. */
    @SuppressLint("ClickableViewAccessibility") // Taps still go through super and performClick
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (isClickable() && getWidth() > 0 && getHeight() > 0) {
            frame.lookX = Math.max(-1, Math.min(1, (event.getX() / getWidth() - .42f) * 2));
            frame.lookY = Math.max(-1, Math.min(1, (event.getY() / getHeight() - .47f) * 2));
            lookedAt = SystemClock.uptimeMillis();
        }
        return super.onTouchEvent(event);
    }
}
