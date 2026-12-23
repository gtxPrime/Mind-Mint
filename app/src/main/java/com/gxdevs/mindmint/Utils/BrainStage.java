package com.gxdevs.mindmint.Utils;

/** How rotten the brain is for a scroll count. The stages match the messages on Home. */
public final class BrainStage {

    private static final int[] STARTS = {0, 150, 300, 500, 700, 900, 1100, 1200, 1400};
    public static final int LAST = STARTS.length - 1;
    /** How far the brain drifts towards the next stage before it gets there. */
    private static final float DRIFT = 0.55f;

    private BrainStage() {
    }

    /** @return 0 (fresh) to 8 (liquefied) */
    public static int of(int scrolls) {
        int stage = 0;
        while (stage < LAST && scrolls >= STARTS[stage + 1]) stage++;
        return stage;
    }

    /**
     * @return the stage plus a bit of the next one, in steps of 0.05, so the brain rots a little with
     * the scrolls without being redrawn for every single one
     */
    public static float decay(int scrolls) {
        int stage = of(scrolls);
        if (stage == LAST) return LAST;
        float progress = Math.max(0, scrolls - STARTS[stage]) / (float) (STARTS[stage + 1] - STARTS[stage]);
        return stage + (int) (progress * DRIFT * 20f) / 20f;
    }
}
