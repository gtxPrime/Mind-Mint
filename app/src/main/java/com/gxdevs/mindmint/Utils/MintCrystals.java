package com.gxdevs.mindmint.Utils;

import android.content.Context;
import android.content.SharedPreferences;

public class MintCrystals {
    private static final String PREFS_NAME = "PeaceCoinsPrefs";
    private static final String COINS_KEY = "PeaceCoins";
    /** Shared, because every screen and service creates its own instance. */
    private static final Object LOCK = new Object();
    private final SharedPreferences prefs;

    public MintCrystals(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public void addCoins(int amount) {
        synchronized (LOCK) {
            setCoins(getCoins() + amount);
        }
    }

    public void subtractCoins(int amount) {
        synchronized (LOCK) {
            setCoins(Math.max(0, getCoins() - amount));
        }
    }

    public int getCoins() {
        return prefs.getInt(COINS_KEY, 0);
    }

    private void setCoins(int coins) {
        prefs.edit().putInt(COINS_KEY, coins).apply();
    }
}
