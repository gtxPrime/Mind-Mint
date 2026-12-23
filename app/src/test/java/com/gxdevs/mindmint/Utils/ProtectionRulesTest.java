package com.gxdevs.mindmint.Utils;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ProtectionRulesTest {

    private static final int NONE = 0, FRICTION = 1, REMINDER = 2, TEMP_LOCK = 3, PERMANENT = 4;

    private static boolean weaker(int from, int to) {
        return ProtectionRules.isWeakerLevel(from, to, false, false);
    }

    @Test
    public void leavingFrictionForALevelThatOpensFreelyIsWeaker() {
        assertTrue(weaker(FRICTION, REMINDER));
        assertTrue(weaker(FRICTION, TEMP_LOCK));
        assertFalse(ProtectionRules.isWeakerLevel(FRICTION, REMINDER, true, false));
        assertFalse(ProtectionRules.isWeakerLevel(FRICTION, TEMP_LOCK, false, true));
    }

    @Test
    public void givingUpTheDailyLimitIsWeaker() {
        assertTrue(weaker(TEMP_LOCK, FRICTION));
        assertTrue(weaker(TEMP_LOCK, REMINDER));
    }

    @Test
    public void strongerLevelsNeedNoCheck() {
        assertFalse(weaker(REMINDER, FRICTION));
        assertFalse(weaker(REMINDER, TEMP_LOCK));
        assertFalse(weaker(FRICTION, FRICTION));
        for (int level = NONE; level <= PERMANENT; level++) {
            assertFalse(weaker(NONE, level));
            assertFalse(weaker(level, PERMANENT));
        }
    }

    @Test
    public void turningOffAndLeavingPermanentAreWeaker() {
        for (int level = FRICTION; level <= PERMANENT; level++) assertTrue(weaker(level, NONE));
        for (int level = NONE; level < PERMANENT; level++) assertTrue(weaker(PERMANENT, level));
    }
}
