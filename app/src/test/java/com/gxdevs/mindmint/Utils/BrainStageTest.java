package com.gxdevs.mindmint.Utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

public class BrainStageTest {

    @Test
    public void stageChangesExactlyAtEachLimit() {
        int[] limits = {150, 300, 500, 700, 900, 1100, 1200, 1400};
        for (int i = 0; i < limits.length; i++) {
            assertEquals(i, BrainStage.of(limits[i] - 1));
            assertEquals(i + 1, BrainStage.of(limits[i]));
        }
        assertEquals(0, BrainStage.of(0));
        assertEquals(8, BrainStage.of(1_000_000));
    }

    @Test
    public void decayOnlyGrowsAndNeverShowsTheNextStageEarly() {
        float before = 0;
        Set<Float> looks = new HashSet<>();
        for (int scrolls = 0; scrolls <= 1600; scrolls++) {
            float decay = BrainStage.decay(scrolls);
            assertTrue("at " + scrolls, decay >= before);
            assertEquals("at " + scrolls, BrainStage.of(scrolls), (int) decay);
            looks.add(decay);
            before = decay;
        }
        assertTrue("redrawn too often: " + looks.size(), looks.size() < 100);
        assertEquals(0f, BrainStage.decay(-5), 0f);
    }
}
