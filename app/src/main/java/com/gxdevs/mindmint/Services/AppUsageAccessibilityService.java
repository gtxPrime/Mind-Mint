package com.gxdevs.mindmint.Services;

import static com.gxdevs.mindmint.Utils.Utils.isKeepAlive;

import android.accessibilityservice.AccessibilityService;
import android.annotation.SuppressLint;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.res.Resources;
import android.os.Build;
import android.provider.AlarmClock;
import android.provider.ContactsContract;
import android.provider.MediaStore;
import android.provider.Settings;
import android.provider.Telephony;
import android.telecom.TelecomManager;
import android.view.accessibility.AccessibilityWindowInfo;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;
import android.util.Pair;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.preference.PreferenceManager;

import com.gxdevs.mindmint.Activities.BlockingOverlayDisplayActivity;
import com.gxdevs.mindmint.Common.IntentActions;
import com.gxdevs.mindmint.R;
import com.gxdevs.mindmint.db.MindMintRoomDatabase;
import com.gxdevs.mindmint.db.entities.BlockedAppEntity;
import com.gxdevs.mindmint.Receivers.MidnightResetReceiver;
import com.gxdevs.mindmint.Receivers.NotificationDismissBroadcastReceiver;
import com.gxdevs.mindmint.Utils.AdultDomainListManager;
import com.gxdevs.mindmint.Utils.AlarmUtils;
import com.gxdevs.mindmint.Utils.BlockedSitesManager;
import com.gxdevs.mindmint.Utils.MintCrystals;
import com.gxdevs.mindmint.Utils.MidnightResetManager;
import com.gxdevs.mindmint.Utils.PauseManager;
import com.gxdevs.mindmint.Utils.SiteMatcher;
import com.gxdevs.mindmint.Utils.TrustedClock;
import com.gxdevs.mindmint.Utils.Utils;
import com.gxdevs.mindmint.Utils.WarningUtils;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@SuppressLint("AccessibilityPolicy")
public class AppUsageAccessibilityService extends AccessibilityService {

    /** By package name: this is looked up for every event. */
    private final Map<String, BlockedAppEntity> cachedBlockedApps = new HashMap<>();
    private volatile boolean hasFullyBlockedApp;

    /** One thread, so an older list can never overwrite a newer one. */
    private final java.util.concurrent.ExecutorService reloadExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private final java.util.concurrent.atomic.AtomicBoolean reloadQueued =
            new java.util.concurrent.atomic.AtomicBoolean();

    /** Several changes in a row share one reload, away from the main thread. */
    private void reloadBlockedApps() {
        if (reloadExecutor.isShutdown() || !reloadQueued.compareAndSet(false, true)) return;
        reloadExecutor.execute(() -> {
            reloadQueued.set(false); // Before reading: a later change queues another reload
            loadBlockedAppsFromDb();
        });
    }

    private void loadBlockedAppsFromDb() {
        try {
            MindMintRoomDatabase db = MindMintRoomDatabase.getInstance(this);
            List<BlockedAppEntity> apps = db.blockedAppDao().getAllSync();
            synchronized (cachedBlockedApps) {
                cachedBlockedApps.clear();
                boolean anyFull = false;
                for (BlockedAppEntity app : apps) {
                    cachedBlockedApps.put(app.packageName, app);
                    anyFull |= isFullyBlocked(app);
                }
                hasFullyBlockedApp = anyFull;
            }
            Log.d(TAG, "Loaded " + apps.size() + " apps from database for blocking.");
        } catch (Exception e) {
            Log.e(TAG, "Error loading blocked apps from database", e);
        }
    }

    private static final String TAG = "AppUsageAccessibilityService";
    // Reuse the Guard service's notification so only one notification is shown
    private static final String FGS_CHANNEL_ID = "mindmint_guard_channel";
    private static final int FGS_NOTIFICATION_ID = 42;

    // --- Constants for Custom Blocking (Focus Mode) ---
    public static final String PREF_CUSTOM_BLOCKED_APPS = "custom_blocked_apps_set";
    public static final String PREF_BLOCKING_POPUP_DURATION_SEC = "blocking_popup_duration_seconds";
    public static final String BLOCKING_OVERLAY_ACTIVITY_CLASS_NAME = "com.gxdevs.mindmint.Activities.BlockingOverlayDisplayActivity";
    public static final String EXTRA_BLOCKED_APP_NAME = "extra_blocked_app_name";
    public static final String EXTRA_BLOCKED_PACKAGE_NAME = "extra_blocked_package_name";
    public static final String EXTRA_IS_REMINDER_ONLY = "extra_is_reminder_only";
    public static final String EXTRA_IS_FOCUS = "extra_is_focus";
    public static final String EXTRA_CUSTOM_SUBTITLE = "extra_custom_subtitle";

    public static final String PREF_REMIND_DOOM_SCROLLING_ENABLED = "pref_remind_doom_scrolling_enabled";
    public static final String PREF_REMIND_DOOM_SCROLLING_MINUTES = "pref_remind_doom_scrolling_minutes";
    public static final int DEFAULT_REMIND_DOOM_SCROLLING_MINUTES = 10;
    public static final String PREF_BLOCK_AFTER_WASTED_TIME_ENABLED = "pref_block_after_wasted_time_enabled";
    public static final String PREF_BLOCK_AFTER_WASTED_TIME_HOURS = "pref_block_after_wasted_time_hours";
    public static final float DEFAULT_BLOCK_AFTER_WASTED_TIME_HOURS = 1.0f;
    public static final String PREF_BLOCK_BROWSERS_DOOMSCROLLING_ENABLED = "pref_block_browsers_doom_enabled";
    public static final String PREF_BLOCK_ADULT_SITES_ENABLED = "pref_block_adult_sites_enabled";

    public static final String PREF_APP_VIEW_ACCUMULATED_TIME_MS_PREFIX = "app_view_accumulated_time_ms_";
    public static final String PREF_LAST_VIEW_REMINDER_TIMESTAMP_PREFIX = "last_view_reminder_timestamp_";
    public static final String PREF_LAST_REMINDER_TIMESTAMP_APP_TAG_PREFIX = "last_reminder_timestamp_app_tag_";
    public static final String PREF_REMINDER_VIEW_ACCUMULATED_TIME_CYCLE_MS_APP_TAG_PREFIX = "reminder_view_accumulated_time_cycle_ms_app_tag_";

    // Action for the overlay to tell this service to close the current app
    public static final String ACTION_PERFORM_GLOBAL_HOME_FROM_OVERLAY = "com.gxdevs.mindmint.action.PERFORM_GLOBAL_HOME_FROM_OVERLAY";
    public static final String ACTION_PERFORM_GLOBAL_BACK_FROM_OVERLAY = "com.gxdevs.mindmint.action.PERFORM_GLOBAL_BACK_FROM_OVERLAY";

    // Broadcast Action for internal state refresh at midnight
    public static final String ACTION_REFRESH_DAILY_STATE_INTERNAL = "com.gxdevs.mindmint.action.REFRESH_DAILY_STATE_INTERNAL";
    public static final String ACTION_UPDATE_KEEP_ALIVE = "com.gxdevs.mindmint.action.UPDATE_KEEP_ALIVE";

    // Admin Guard — App Info page blocker
    public static final String PREF_ADMIN_GUARD_TRUSTED_TOKEN = "pref_admin_guard_trusted_token_ms";
    private static final long ADMIN_GUARD_TOKEN_VALIDITY_MS = 30_000L; // bypass window
    private static final long ADMIN_GUARD_COOLDOWN_MS = 800L; // HOME spam guard
    private long lastAdminGuardHomeTimeMs = -ADMIN_GUARD_COOLDOWN_MS;
    private final Map<String, Set<String>> dangerousActionLabels = new HashMap<>();

    private SharedPreferences sharedPreferences;
    /** Start of the part of the current session that isn't saved yet, on the {@link #elapsed()} clock. */
    private long startTimeMillis = 0L;
    private PowerManager powerManager;
    private String currentPackage = null;
    private BroadcastReceiver packageReceiver;
    private BroadcastReceiver overlayCommandReceiver;
    private BroadcastReceiver midnightStateRefreshReceiver;
    private BroadcastReceiver pauseServiceReceiver;
    private SharedPreferences.OnSharedPreferenceChangeListener preferenceChangeListener;


    // --- Variables for Custom Blocking (Focus Mode) ---
    private Set<String> customBlockedApps = new HashSet<>();

    // Exact-match set only for packages whose names contain no identifying
    // keywords.
    private static final Set<String> LOCKED_IN_ESSENTIAL_WHITELIST = new HashSet<>(java.util.Arrays.asList(
            "com.gxdevs.mindmint",
            "android",
            "com.android.server.telecom",
            "com.touchtype.swiftkey",
            "com.swiftkey.swiftkeyapp",
            "com.baidu.input_mi",
            "com.bbk.contacts",
            "com.samsung.rcs.eab",
            "com.google.android.apps.safetyhub",
            "com.google.android.marvin.talkback",
            "com.google.android.apps.jibe",
            "com.google.android.apps.nbu.files",
            "com.samsung.android.app.cocktailbarservice"));

    public static final String PREF_LOCKED_IN_EXTRA_WHITELIST = "pref_locked_in_extra_whitelist";
    private final Set<String> dynamicLauncherPackages = new HashSet<>();
    private Set<String> essentialPackages = new HashSet<>();
    private long essentialsLoadedAt;
    private final Map<String, Boolean> backgroundSystemApps = new HashMap<>();


    private boolean remindDoomScrollingEnabled;
    private int remindDoomScrollingMinutes;
    private final Map<String, Long> lastReminderTimestampForAppTag = new HashMap<>();
    private final Map<String, Long> appTagToTimeLeftForNextSessionMs = new HashMap<>();
    private final Map<String, Long> appTagToOriginalDelayMs = new HashMap<>();
    private final Map<String, Long> appTagToLastPostTimeMs = new HashMap<>();
    private final Map<String, ShowReminderRunnable> activeRunnables = new HashMap<>();
    private String currentAppTagForReminderViewTracking = null;
    private Handler reminderHandler;
    private final Map<String, Long> lastScrollEventTimestamp = new HashMap<>();

    // Cache for browser package checks
    private final Map<String, Boolean> browserCheckCache = new HashMap<>();

    // saveReminderViewAccumulatedTime method.
    private final Map<String, Long> reminderViewSessionStartTimeMs = new HashMap<>();
    private final Map<String, Long> reminderViewAccumulatedTimeCurrentCycleMs = new HashMap<>();

    // --- Variables for Blocking (Wasted Time) & General App Usage ---
    private boolean blockAfterWastedTimeEnabled;
    private float blockAfterWastedTimeHours;
    private boolean blockBrowsersDoomEnabled = false;
    private boolean blockAdultSitesEnabled = false;



    // --- PeaceCoins Reminder Ignore Tracking ---
    private static final String PREF_REMINDER_IGNORED_COUNT_PREFIX = "reminder_ignored_count_";

    // --- Overlay variables for Scroll Counter Pill ---
    private WindowManager windowManager;
    private View scrollPillOverlayView;
    private TextView pillScrollCountText;
    private ImageView pillAppIconImage;
    private boolean isScrollCounterPillVisible = false;
    private boolean scrollCounterEnabled = false;
    private boolean scrollCounterPerApp = false;
    private String lastSeenPillAppTag = null;
    private String lastSeenPillPackageName = null;
    private final android.os.Handler scrollPillHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final android.os.Handler timeLimitHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    /** While a tracked app is open: saves its time now and then, and applies limits as they are reached. */
    private final Runnable timeLimitCheckerRunnable = new Runnable() {
        @Override
        public void run() {
            if (currentPackage == null || !serviceStatus) return;
            if (elapsed() - startTimeMillis >= USAGE_SAVE_INTERVAL_MS) saveUsage();
            if (!PauseManager.isPaused(AppUsageAccessibilityService.this)) recheckForeground();
            timeLimitHandler.removeCallbacks(this);
            if (currentPackage != null) timeLimitHandler.postDelayed(this, LIMIT_CHECK_INTERVAL_MS);
        }
    };
    private final Runnable recheckRunnable = () -> {
        if (serviceStatus && !PauseManager.isPaused(this)) recheckForeground();
    };
    private final Runnable hideScrollPillRunnable = () -> {
        if (scrollPillOverlayView != null) {
            // First, double check if it's actually gone by requesting the root node
            AccessibilityNodeInfo rootNode = null;
            try {
                rootNode = getRootInActiveWindow();
                if (rootNode != null && lastSeenPillAppTag != null && lastSeenPillPackageName != null) {
                    String viewId = getReminderViewIdForAppTag(lastSeenPillAppTag);
                    if (viewId != null && isReminderViewVisible(rootNode, lastSeenPillPackageName, viewId)) {
                        return; // It's still visible! Abort hide.
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (rootNode != null)
                    rootNode.recycle();
            }

            android.view.View pillContainer = scrollPillOverlayView.findViewById(R.id.pillContainer);
            if (pillContainer != null) {
                pillContainer.animate().alpha(0f).setDuration(250).withEndAction(() -> {
                    if (scrollPillOverlayView != null && windowManager != null) {
                        try {
                            windowManager.removeView(scrollPillOverlayView);
                        } catch (Exception ignored) {
                        }
                        scrollPillOverlayView = null;
                    }
                }).start();
            } else {
                if (windowManager != null) {
                    try {
                        windowManager.removeView(scrollPillOverlayView);
                    } catch (Exception ignored) {
                    }
                }
                scrollPillOverlayView = null;
            }
            isScrollCounterPillVisible = false;
        }
    };

    private long lastActionTime = 0L;
    private long lastGoHomeTimeMs = -GO_HOME_GRACE_MS;
    public static boolean serviceStatus = false;

    private final Map<String, Long> lastLockInOverlayTimeMs = new HashMap<>();
    /** Only covers the moment until the block screen is up. Longer would let the user back into the app. */
    private static final long LOCK_IN_OVERLAY_DEBOUNCE_MS = 1200L;
    private static final long GO_HOME_GRACE_MS = 1200L;
    private static final long USAGE_SAVE_INTERVAL_MS = 30_000L;
    private static final long LIMIT_CHECK_INTERVAL_MS = 2_000L;
    private static final long ESSENTIALS_MAX_AGE_MS = 60_000L;
    
    public static final Map<String, Long> packageBypassExpiryTimeMap = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, Long> lastTimeSectionVisibleMap = new java.util.concurrent.ConcurrentHashMap<>();
    private boolean wasInstaCommentSectionOpen = false;
    
    public static void grantBypass(String packageName, int durationMinutes) {
        if (packageName != null) {
            packageBypassExpiryTimeMap.put(packageName, elapsed() + durationMinutes * 60_000L);
            Log.d(TAG, "Static bypass granted for package: " + packageName + " for " + durationMinutes + " mins");
        }
    }
    
    private boolean isPackageBypassed(String packageName) {
        if (packageName == null) return false;
        Long expiry = packageBypassExpiryTimeMap.get(packageName);
        return expiry != null && elapsed() < expiry;
    }

    /** Never the wall clock for durations: the user can change it. */
    private static long elapsed() {
        return android.os.SystemClock.elapsedRealtime();
    }
    private BroadcastReceiver screenReceiver;
    public static final String RESTORE_NOTIFICATION = "restore_notification";
    private BroadcastReceiver notificationRestoreReceiver;

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    @Override
    public void onCreate() {
        super.onCreate();
        sharedPreferences = PreferenceManager.getDefaultSharedPreferences(this);

        loadLauncherPackages();

        notificationRestoreReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent != null) {
                    if (RESTORE_NOTIFICATION.equals(intent.getAction())
                            || ACTION_UPDATE_KEEP_ALIVE.equals(intent.getAction())) {
                        if (isKeepAlive(context)) {
                            updateAddonsState(); // Force update
                        } else {
                            // Explicitly stop if toggle turned off and broadcast received
                            stopForeground(true);
                            AlarmUtils.cancelAlarm(AppUsageAccessibilityService.this);
                            WarningUtils.remove(AppUsageAccessibilityService.this);
                        }
                    }
                }
            }
        };

        IntentFilter notiFilter = new IntentFilter();
        notiFilter.addAction(RESTORE_NOTIFICATION);
        notiFilter.addAction(ACTION_UPDATE_KEEP_ALIVE);
        ContextCompat.registerReceiver(this, notificationRestoreReceiver, notiFilter,
                ContextCompat.RECEIVER_NOT_EXPORTED);

        pauseServiceReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                long pauseDuration = intent.getLongExtra("pause_duration", 0);
                if (pauseDuration <= 0) {
                    PauseManager.resume(context);
                } else if (!PauseManager.pause(context, pauseDuration)) {
                    Toast.makeText(context, "Blocking can't be paused right now.", Toast.LENGTH_SHORT).show();
                }
            }
        };
        IntentFilter pauseFilter = new IntentFilter(IntentActions.getActionPauseService(this));
        ContextCompat.registerReceiver(this, pauseServiceReceiver, pauseFilter, ContextCompat.RECEIVER_NOT_EXPORTED);

        loadConfiguration();
        loadLastReminderTimestampsForAppTags();

        reminderHandler = new Handler(Looper.getMainLooper());

        preferenceChangeListener = (sharedPrefs, key) -> {
            if (key != null) {
                switch (key) {
                    case PREF_CUSTOM_BLOCKED_APPS:
                    case "keepServiceAlive":
                        updateAddonsState();
                        if ("keepServiceAlive".equals(key))
                            break; // Don't reload config for keepServiceAlive, just update addons
                    case PREF_BLOCKING_POPUP_DURATION_SEC:
                    case PREF_REMIND_DOOM_SCROLLING_ENABLED:
                    case PREF_REMIND_DOOM_SCROLLING_MINUTES:
                    case PREF_BLOCK_AFTER_WASTED_TIME_ENABLED:
                    case PREF_BLOCK_AFTER_WASTED_TIME_HOURS:
                    case PREF_BLOCK_BROWSERS_DOOMSCROLLING_ENABLED:
                    case PREF_BLOCK_ADULT_SITES_ENABLED:
                    case com.gxdevs.mindmint.Utils.ChallengeLockManager.PREF_BLOCKER_INTENSITY:
                    case "pref_temp_lock_reminders_enabled":
                        loadConfiguration();
                        loadLastReminderTimestampsForAppTags();
                        break;
                    case FocusService.PREF_IS_LOCKED_IN:
                        lastLockInOverlayTimeMs.clear();
                        break;
                    case "pref_scroll_counter_enabled":
                    case "pref_scroll_counter_per_app":
                        scrollCounterEnabled = sharedPreferences.getBoolean("pref_scroll_counter_enabled", false);
                        scrollCounterPerApp = sharedPreferences.getBoolean("pref_scroll_counter_per_app", false);
                        if (!scrollCounterEnabled)
                            hideScrollCounterPill(true);
                        break;
                }
            }
        };
        sharedPreferences.registerOnSharedPreferenceChangeListener(preferenceChangeListener);

        packageReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                reloadBlockedApps();
                loadConfiguration();
            }
        };
        IntentFilter filter = new IntentFilter(IntentActions.getActionUpdatePackages(this));
        ContextCompat.registerReceiver(this, packageReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED);

        overlayCommandReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent != null && ACTION_PERFORM_GLOBAL_HOME_FROM_OVERLAY.equals(intent.getAction())) {
                    lastGoHomeTimeMs = elapsed();
                    Log.d(TAG, "Received ACTION_PERFORM_GLOBAL_HOME_FROM_OVERLAY. Setting lastGoHomeTimeMs = " + lastGoHomeTimeMs);
                    performThrottledGlobalAction(GLOBAL_ACTION_HOME);
                    // The app gets no new event if it is still in front, so look again.
                    recheckSoon(GO_HOME_GRACE_MS + 100);
                } else if (intent != null && ACTION_PERFORM_GLOBAL_BACK_FROM_OVERLAY.equals(intent.getAction())) {
                    performThrottledGlobalAction(GLOBAL_ACTION_BACK);
                } else if (intent != null && "com.gxdevs.mindmint.action.APP_BYPASS_GRANTED".equals(intent.getAction())) {
                    String pkg = intent.getStringExtra("package_name");
                    int durationMinutes = intent.getIntExtra("duration_minutes", 10);
                    if (pkg != null) {
                        grantBypass(pkg, durationMinutes);
                        Log.d(TAG, "Bypass granted for package: " + pkg + " for " + durationMinutes + " mins");
                    }
                }
            }
        };
        IntentFilter overlayIntentFilter = new IntentFilter(ACTION_PERFORM_GLOBAL_HOME_FROM_OVERLAY);
        overlayIntentFilter.addAction(ACTION_PERFORM_GLOBAL_BACK_FROM_OVERLAY);
        overlayIntentFilter.addAction("com.gxdevs.mindmint.action.APP_BYPASS_GRANTED");
        ContextCompat.registerReceiver(this, overlayCommandReceiver, overlayIntentFilter,
                ContextCompat.RECEIVER_NOT_EXPORTED);

        midnightStateRefreshReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent != null && ACTION_REFRESH_DAILY_STATE_INTERNAL.equals(intent.getAction())) {
                    refreshDailyServiceState();
                }
            }
        };
        IntentFilter midnightRefreshFilter = new IntentFilter(ACTION_REFRESH_DAILY_STATE_INTERNAL);
        ContextCompat.registerReceiver(this, midnightStateRefreshReceiver, midnightRefreshFilter,
                ContextCompat.RECEIVER_NOT_EXPORTED);

        scheduleMidnightReset();
        registerScreenReceiver();
    }

    private void loadLauncherPackages() {
        PackageManager pm = getPackageManager();
        ResolveInfo home = pm.resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                PackageManager.MATCH_DEFAULT_ONLY);
        // "android" is the "choose an app" dialog, shown while no default is set
        if (home != null && home.activityInfo != null && !"android".equals(home.activityInfo.packageName)) {
            dynamicLauncherPackages.add(home.activityInfo.packageName);
        }
        addSystemHandlers(dynamicLauncherPackages, new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME));
        dynamicLauncherPackages.remove("com.android.settings"); // Has a placeholder home screen for startup

        Set<String> found = new HashSet<>();
        TelecomManager telecom = getSystemService(TelecomManager.class);
        if (telecom != null) {
            found.add(telecom.getDefaultDialerPackage());
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) found.add(telecom.getSystemDialerPackage());
        }
        found.add(Telephony.Sms.getDefaultSmsPackage(this));
        String keyboard = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        if (keyboard != null) found.add(keyboard.split("/")[0]);
        addSystemHandlers(found, new Intent(Intent.ACTION_DIAL));
        addSystemHandlers(found, new Intent(Intent.ACTION_VIEW).setType(ContactsContract.Contacts.CONTENT_TYPE));
        addSystemHandlers(found, new Intent(MediaStore.ACTION_IMAGE_CAPTURE));
        addSystemHandlers(found, new Intent(AlarmClock.ACTION_SHOW_ALARMS));
        found.remove(null);
        essentialPackages = found;
        essentialsLoadedAt = elapsed();
    }

    /** Only preinstalled apps: anybody can write an app that claims to be a camera. */
    private void addSystemHandlers(Set<String> into, Intent intent) {
        for (ResolveInfo info : getPackageManager().queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)) {
            if (info.activityInfo != null && isSystemApp(info.activityInfo.packageName)) {
                into.add(info.activityInfo.packageName);
            }
        }
    }

    private boolean isSystemApp(String packageName) {
        try {
            return (getPackageManager().getApplicationInfo(packageName, 0).flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /**
     * Keyboard, status bar, launcher, phone and the like. Matched by what the app really is, because
     * matching words in its name let ordinary apps through ("ime" is in "anime" and "crimes").
     */
    private boolean isEssentialPackage(String packageName) {
        if (LOCKED_IN_ESSENTIAL_WHITELIST.contains(packageName)) return true;
        if (elapsed() - essentialsLoadedAt > ESSENTIALS_MAX_AGE_MS) {
            loadLauncherPackages(); // The default apps may have changed
            backgroundSystemApps.clear();
        }
        if (dynamicLauncherPackages.contains(packageName) || essentialPackages.contains(packageName)) return true;
        return backgroundSystemApps.computeIfAbsent(packageName, this::isBackgroundSystemApp);
    }

    /** Parts of the system that can't be opened like an app, such as permission dialogs. */
    private boolean isBackgroundSystemApp(String packageName) {
        try {
            ApplicationInfo info = getPackageManager().getApplicationInfo(packageName, 0);
            return (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    && getPackageManager().getLaunchIntentForPackage(packageName) == null;
        } catch (PackageManager.NameNotFoundException e) {
            // Hidden from us by Android. The manifest makes every app with an icon visible, so this has none.
            return true;
        }
    }

    @Override
    protected void onServiceConnected() {
        serviceStatus = true;
        super.onServiceConnected();

        loadBlockedAppsFromDb();
        updateAddonsState();
        loadLastReminderTimestampsForAppTags();

        if (appTagToTimeLeftForNextSessionMs.isEmpty()) {
            long defaultUserReminderIntervalMs = (long) sharedPreferences.getInt(PREF_REMIND_DOOM_SCROLLING_MINUTES,
                    DEFAULT_REMIND_DOOM_SCROLLING_MINUTES) * 60 * 1000;
            for (String pkgAppTag : Utils.ALL_PACKAGES.values()) {
                if (pkgAppTag != null && !appTagToTimeLeftForNextSessionMs.containsKey(pkgAppTag)) {
                    appTagToTimeLeftForNextSessionMs.put(pkgAppTag, defaultUserReminderIntervalMs);
                }
            }
        }

        trackForeground(getForegroundPackageName());
        // Whatever ended while the service was off
        FocusService.restoreIfNeeded(this);
        PauseManager.restoreAlarm(this);
        MidnightResetManager.checkAndPerformReset(this);
        WarningUtils.remove(this);
        recheckSoon(500);
    }

    private void updateAddonsState() {
        boolean shouldKeepAlive = isKeepAlive(this);
        if (shouldKeepAlive) {
            startForegroundProtection();
            AlarmUtils.scheduleAlarm(this);
        } else {
            stopForeground(true);
            AlarmUtils.cancelAlarm(this);
            WarningUtils.remove(this);
        }
    }

    private void unregisterScreenReceiver() {
        if (screenReceiver == null) return;
        unregisterReceiver(screenReceiver);
        screenReceiver = null;
    }

    private void registerScreenReceiver() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        screenReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                    trackForeground(null); // Time with the screen off isn't screen time
                    endReminderViewSession(currentAppTagForReminderViewTracking);
                } else {
                    trackForeground(getForegroundPackageName());
                    recheckSoon(300);
                }
            }
        };
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
    }

    private void startForegroundProtection() {
        if (WarningUtils.isWarningVisible(this)) {
            WarningUtils.remove(this);
        }
        createNotificationChannel();
        Notification notification = new NotificationCompat.Builder(this, FGS_CHANNEL_ID)
                .setContentTitle("MindMint Protected")
                .setContentText("Accessibility Service is Active")
                .setSmallIcon(R.mipmap.ic_launcher)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setDeleteIntent(PendingIntent.getBroadcast(this, 0,
                        new Intent(this, NotificationDismissBroadcastReceiver.class), PendingIntent.FLAG_IMMUTABLE))
                .build();

        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(FGS_NOTIFICATION_ID, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(FGS_NOTIFICATION_ID, notification);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error starting foreground service", e);
        }
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onDestroy() {
        reloadExecutor.shutdown();
        serviceStatus = false;

        unregisterScreenReceiver();

        if (notificationRestoreReceiver != null) {
            try {
                unregisterReceiver(notificationRestoreReceiver);
            } catch (Exception e) {
                Log.e(TAG, "Error unregistering notificationRestoreReceiver", e);
            }
        }

        super.onDestroy();
        if (packageReceiver != null) {
            unregisterReceiver(packageReceiver);
        }
        if (overlayCommandReceiver != null) {
            unregisterReceiver(overlayCommandReceiver);
        }
        if (midnightStateRefreshReceiver != null) {
            unregisterReceiver(midnightStateRefreshReceiver);
        }
        if (pauseServiceReceiver != null) {
            unregisterReceiver(pauseServiceReceiver);
        }
        if (sharedPreferences != null && preferenceChangeListener != null) {
            sharedPreferences.unregisterOnSharedPreferenceChangeListener(preferenceChangeListener);
        }
        trackForeground(null);

        // Clear pending tasks
        hideScrollCounterPill(true);
        if (reminderHandler != null) {
            reminderHandler.removeCallbacksAndMessages(null);
            reminderHandler = null;
        }
        timeLimitHandler.removeCallbacksAndMessages(null);
        // Schedule a restart to keep the service alive
        AlarmUtils.scheduleAlarm(this);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        AccessibilityNodeInfo root = null;
        try {
            if (powerManager == null) powerManager = getSystemService(PowerManager.class);
            if (!powerManager.isInteractive()) return;

            int type = event.getEventType();
            String eventPackage = event.getPackageName() != null ? event.getPackageName().toString() : null;
            boolean windowChanged = type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                    || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED;

            // Comes first: pausing the blocker must not open the way to uninstalling the app.
            if (eventPackage != null && type != AccessibilityEvent.TYPE_VIEW_SCROLLED) {
                handleAdminProtectionGuard(eventPackage);
            }
            if (PauseManager.isPaused(this)) {
                trackForeground(null);
                hideScrollCounterPill(false);
                return;
            }

            // Most content changes come from apps nothing has to be done for. Don't read their screens.
            if (!windowChanged && !isInteresting(eventPackage)) return;

            root = getRootInActiveWindow();
            // What counts is the app on the screen. Events can come from apps in the background.
            String activePackage = root != null && root.getPackageName() != null
                    ? root.getPackageName().toString()
                    : type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ? eventPackage : null;

            if (windowChanged) {
                TrustedClock.now(this); // Keeps a record of time passing, for the next reboot
                if (activePackage != null) {
                    manageFrictionSessions(activePackage);
                    // A keyboard or the notification shade on top doesn't end the app's session
                    if (isTracked(activePackage) || !isEssentialPackage(activePackage)
                            || dynamicLauncherPackages.contains(activePackage)) {
                        trackForeground(activePackage);
                    }
                }
            }
            if (activePackage != null && enforce(activePackage, root)) return;
            if (windowChanged && enforceOtherWindows(activePackage)) return;

            handleScrollCounting(event, activePackage, root);
            updateScrollPill(activePackage, root);
            if (type != AccessibilityEvent.TYPE_VIEW_SCROLLED) updateReminderSession(activePackage, root);
            if (isWebBlockingOn()) tryBlockBrowser(activePackage, root);
        } catch (Exception e) {
            Log.e(TAG, "Error processing accessibility event", e);
        } finally {
            if (root != null) root.recycle();
        }
    }

    private static boolean isFocusRunning(SharedPreferences prefs) {
        return FocusService.isPublicFocusRun || prefs.getBoolean(FocusService.PREF_IS_LOCKED_IN, false);
    }

    private boolean isInteresting(String packageName) {
        if (packageName == null) return false;
        return isTracked(packageName) || isFocusRunning(sharedPreferences)
                || (isWebBlockingOn() && isBrowserPackage(packageName, this));
    }

    private boolean isWebBlockingOn() {
        return blockBrowsersDoomEnabled || blockAdultSitesEnabled || hasFullyBlockedApp;
    }

    /** Apps whose screen time is counted: the known social apps and everything the user has blocked. */
    private boolean isTracked(String packageName) {
        if (Utils.ALL_PACKAGES.containsKey(packageName)) return true;
        BlockedAppEntity config = getBlockedAppConfig(packageName);
        return config != null && config.isRestricted;
    }

    /** Saves the time of the app shown until now and starts counting for the new one, if it is tracked. */
    private void trackForeground(@Nullable String packageName) {
        if (packageName != null && packageName.equals(currentPackage)) return;
        saveUsage();
        clearCurrentPackageTracking();
        if (packageName == null || !isTracked(packageName)) return;
        currentPackage = packageName;
        startTimeMillis = elapsed();
        timeLimitHandler.postDelayed(timeLimitCheckerRunnable, LIMIT_CHECK_INTERVAL_MS);
    }

    private void saveUsage() {
        if (currentPackage == null) return;
        long seconds = (elapsed() - startTimeMillis) / 1000L;
        if (seconds <= 0) return;
        startTimeMillis += seconds * 1000L;
        updateAppTimeSpent(currentPackage, (int) seconds);
    }

    private void recheckSoon(long delayMs) {
        timeLimitHandler.removeCallbacks(recheckRunnable);
        timeLimitHandler.postDelayed(recheckRunnable, delayMs);
    }

    private void recheckForeground() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        try {
            if (root.getPackageName() != null) enforce(root.getPackageName().toString(), root);
        } finally {
            root.recycle();
        }
    }

    /** Split screen and picture-in-picture: the blocked app can be visible without being the active one. */
    private boolean enforceOtherWindows(@Nullable String activePackage) {
        Rect ownScreen = new Rect();
        Rect bounds = new Rect();
        for (AccessibilityWindowInfo window : getWindows()) { // Topmost first
            if (window.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
            AccessibilityNodeInfo root = window.getRoot();
            if (root == null) continue;
            try {
                String name = String.valueOf(root.getPackageName());
                window.getBoundsInScreen(bounds);
                if (name.equals(getPackageName())) {
                    ownScreen.union(bounds);
                    continue;
                }
                // Behind our translucent block screen: starting that again would restart its countdown.
                if (window.isActive() || name.equals(activePackage) || ownScreen.contains(bounds)) continue;
                if (enforce(name, root)) return true;
            } finally {
                root.recycle();
            }
        }
        return false;
    }

    /** @return true when the app is blocked and nothing else needs to be done for this event */
    private boolean enforce(String packageName, @Nullable AccessibilityNodeInfo root) {
        if (packageName.equals(getPackageName())) return false;
        if (elapsed() - lastGoHomeTimeMs < GO_HOME_GRACE_MS) return false;

        boolean lockedIn = sharedPreferences.getBoolean(FocusService.PREF_IS_LOCKED_IN, false);
        boolean blockedByFocus = lockedIn
                ? !isPackageAllowedInLockedIn(packageName)
                : FocusService.isPublicFocusRun && customBlockedApps.contains(packageName);
        if (blockedByFocus) {
            if (canShowOverlay(packageName)) {
                resetUsageAndTimersForPackage(packageName);
                startActivity(buildBlockingIntent(packageName, "none", true));
            }
            return true;
        }
        return checkBlockerPipeline(packageName, root);
    }

    private boolean canShowOverlay(String packageName) {
        Long lastTime = lastLockInOverlayTimeMs.get(packageName);
        if (lastTime != null && elapsed() - lastTime <= LOCK_IN_OVERLAY_DEBOUNCE_MS) return false;
        lastLockInOverlayTimeMs.put(packageName, elapsed());
        return true;
    }

    private void updateScrollPill(@Nullable String packageName, @Nullable AccessibilityNodeInfo root) {
        if (!scrollCounterEnabled) return;
        String appTag = getAppTagFromAllPackages(packageName);
        String viewId = getReminderViewIdForAppTag(appTag);
        boolean visible = viewId != null && isReminderViewVisible(root, packageName, viewId)
                && !("insta".equals(appTag) && isInstaCommentSectionVisible(root, packageName));
        if (visible) showScrollCounterPill(appTag, packageName);
        else hideScrollCounterPill(false);
    }

    /** Apps with several packages share one reminder timer. Apps the user added have their own. */
    private String reminderKey(String packageName) {
        String appTag = getAppTagFromAllPackages(packageName);
        return appTag != null ? appTag : packageName;
    }

    private void updateReminderSession(@Nullable String packageName, @Nullable AccessibilityNodeInfo root) {
        if (!remindDoomScrollingEnabled) return;
        String key = null;
        BlockedAppEntity config = getBlockedAppConfig(packageName);
        if (config != null && config.isRestricted) {
            boolean showing = "full".equals(config.scope)
                    || isReminderViewVisible(root, packageName, config.sectionViewId);
            if (showing) key = reminderKey(packageName);
        }
        String previous = currentAppTagForReminderViewTracking;
        if (previous != null && !previous.equals(key)) endReminderViewSession(previous);
        if (key != null) startReminderViewSession(key, null);
    }

    private void handleScrollCounting(AccessibilityEvent event, @Nullable String packageName,
                                      @Nullable AccessibilityNodeInfo rootNode) {
        if (packageName == null || rootNode == null || !packageName.contentEquals(String.valueOf(event.getPackageName()))) {
            return;
        }

        String appTag = getAppTagFromAllPackages(packageName);
        if (appTag == null) {
            return;
        }

        String limitType = sharedPreferences.getString("pref_temp_lock_limit_type", "both");
        int intensity = sharedPreferences.getInt("pref_blocker_intensity", 0);
        boolean isScrollLimitActive = (intensity == 3) && ("scroll".equals(limitType) || "both".equals(limitType));

        if (!scrollCounterEnabled && !isScrollLimitActive) {
            return;
        }

        String viewId;
        int requiredEventType;
        long debounceMs;

        switch (appTag) {
            case "insta":
                viewId = Utils.instaViewId;
                requiredEventType = AccessibilityEvent.TYPE_VIEW_SCROLLED;
                debounceMs = 1000; // 1 sec
                break;
            case "yt":
                viewId = Utils.YtViewId;
                requiredEventType = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED;
                debounceMs = 2500; // 2.5 sec
                break;
            case "snap":
                viewId = Utils.snapViewId;
                requiredEventType = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED;
                debounceMs = 2500; // 2.5 sec
                break;
            default:
                viewId = getReminderViewIdForAppTag(appTag);
                requiredEventType = AccessibilityEvent.TYPE_VIEW_SCROLLED;
                debounceMs = 1000;
        }

        if (event.getEventType() != requiredEventType) {
            return;
        }
        
        // --- Special comment protection for Instagram ---
        if ("insta".equals(appTag)) {
            boolean commentVisible = isInstaCommentSectionVisible(rootNode, packageName);
            if (commentVisible) {
                wasInstaCommentSectionOpen = true;
                return; // Do not count scrolls while comment section is open
            }
            if (wasInstaCommentSectionOpen) {
                wasInstaCommentSectionOpen = false;
                lastScrollEventTimestamp.put("insta", elapsed()); // Debounce next immediate event
                Log.d(TAG, "Ignored scroll count on closing Instagram comment section.");
                return;
            }
        }

        if (isReminderViewVisible(rootNode, packageName, viewId)) {
            long lastTime = lastScrollEventTimestamp.getOrDefault(appTag, 0L);
            if (elapsed() - lastTime > debounceMs) {
                lastScrollEventTimestamp.put(appTag, elapsed());
                incrementScrollCount(packageName);
                enforce(packageName, rootNode); // This scroll may have reached the limit
            }
        }
    }

    private void incrementScrollCount(String packageName) {
        if (packageName == null)
            return;

        if (sharedPreferences == null) {
            sharedPreferences = PreferenceManager.getDefaultSharedPreferences(this);
        }

        long currentScrolls = sharedPreferences.getLong(packageName + "_scrolls", 0L);
        long newTotalScrolls = currentScrolls + 1;

        // Calculate random time spent on this scroll (reel) between 7 and 17 seconds
        int randomSeconds = (int) (Math.random() * (17 - 7 + 1) + 7);
        long currentEstimatedTime = sharedPreferences.getLong("total_estimated_wasted_time", 0);

        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putLong(packageName + "_scrolls", newTotalScrolls);
        editor.putLong("total_estimated_wasted_time", currentEstimatedTime + randomSeconds);
        editor.apply();

        if (isScrollCounterPillVisible && scrollCounterEnabled && scrollPillOverlayView != null) {
            String appTag = getAppTagFromAllPackages(packageName);
            if (appTag != null) {
                new Handler(Looper.getMainLooper()).post(() -> updateScrollCounterPillInternal(appTag));
            }
        }

        Intent intent = new Intent(IntentActions.getActionTimeUpdated(this));
        intent.setPackage(getPackageName());
        sendBroadcast(intent);
    }

    private boolean isPackageAllowedInLockedIn(String packageName) {
        if (packageName == null || isEssentialPackage(packageName)) return true;
        Set<String> extraWhitelist = sharedPreferences.getStringSet(PREF_LOCKED_IN_EXTRA_WHITELIST, null);
        return extraWhitelist != null && extraWhitelist.contains(packageName);
    }

    // Admin Guard

    private static boolean isSettingsPackage(String pkg) {
        if (pkg == null)
            return false;
        switch (pkg) {
            case "com.android.settings", "com.samsung.android.settings", "com.miui.settings",
                 "com.miui.securitycenter", "com.samsung.accessibility" -> {
                return true;
            }
            case "com.android.settings.applications" -> {
                return true; // AOSP/Samsung App Info
            }
        }
        if (pkg.startsWith("com.oneplus.settings") || pkg.startsWith("com.oplus.settings"))
            return true;
        if (pkg.startsWith("com.coloros.settings") || pkg.startsWith("com.realme.settings"))
            return true;
        if (pkg.startsWith("com.vivo.settings"))
            return true;
        if (pkg.startsWith("com.motorola.settings"))
            return true;
        if (pkg.startsWith("com.lge.settings"))
            return true;
        if (pkg.startsWith("com.huawei.settings") || pkg.startsWith("com.android.hwsettings"))
            return true;
        return pkg.startsWith("com.") && pkg.endsWith(".settings");
    }

    /**
     * True on the pages where this app can be stopped, uninstalled, stripped of its admin rights or
     * have its accessibility service turned off. Lists that merely mention the app don't count.
     */
    private boolean isOurSettingsPage(AccessibilityNodeInfo root, String settingsPackage) {
        Set<String> texts = new HashSet<>();
        collectTexts(root, texts);
        String accessibilityText = normalize(getString(R.string.accessibility_service_description));
        String adminText = normalize(getString(R.string.device_admin_description));
        for (String text : texts) {
            // Only these pages show the descriptions in full
            if (text.length() > 40 && (accessibilityText.startsWith(text) || text.startsWith(accessibilityText)
                    || adminText.startsWith(text) || text.startsWith(adminText))) return true;
        }
        if (!texts.contains(normalize(getString(R.string.app_name)))) return false;
        for (String action : dangerousActions(settingsPackage)) {
            if (texts.contains(action)) return true;
        }
        return false;
    }

    /** Button labels in the phone's language, read from the settings app itself, plus the English ones. */
    private Set<String> dangerousActions(String settingsPackage) {
        Set<String> labels = dangerousActionLabels.get(settingsPackage);
        if (labels != null) return labels;
        labels = new HashSet<>(java.util.Arrays.asList("force stop", "uninstall", "deactivate", "remove device admin app",
                "deactivate this device admin app"));
        try {
            Resources resources = getPackageManager().getResourcesForApplication(settingsPackage);
            for (String name : new String[]{"force_stop", "uninstall_text", "remove_device_admin",
                    "uninstall_device_admin", "remove_and_uninstall_device_admin", "disable_text"}) {
                int id = resources.getIdentifier(name, "string", settingsPackage);
                if (id != 0) labels.add(normalize(resources.getString(id)));
            }
        } catch (PackageManager.NameNotFoundException | Resources.NotFoundException e) {
            Log.w(TAG, "No labels for " + settingsPackage, e);
        }
        dangerousActionLabels.put(settingsPackage, labels);
        return labels;
    }

    private static String normalize(CharSequence text) {
        return text.toString().replaceAll("\\s+", " ").trim().toLowerCase(java.util.Locale.ROOT);
    }

    private static void collectTexts(AccessibilityNodeInfo root, Set<String> into) {
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(root);
        for (int visited = 0; !queue.isEmpty() && visited < 400; visited++) {
            AccessibilityNodeInfo node = queue.pollFirst();
            if (node.getText() != null) into.add(normalize(node.getText()));
            if (node.getContentDescription() != null) into.add(normalize(node.getContentDescription()));
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) queue.add(child);
            }
            if (node != root) node.recycle();
        }
    }

    private void handleAdminProtectionGuard(String eventPackageName) {
        if (!isSettingsPackage(eventPackageName))
            return;

        android.app.admin.DevicePolicyManager dpm = (android.app.admin.DevicePolicyManager) getSystemService(
                Context.DEVICE_POLICY_SERVICE);
        if (dpm == null)
            return;
        android.content.ComponentName adminComponent = new android.content.ComponentName(this,
                com.gxdevs.mindmint.Receivers.MindMintDeviceAdminReceiver.class);
        if (!dpm.isAdminActive(adminComponent))
            return;

        long tokenTimestamp = sharedPreferences.getLong(PREF_ADMIN_GUARD_TRUSTED_TOKEN, 0L);
        long tokenAge = System.currentTimeMillis() - tokenTimestamp;
        if (tokenAge >= 0 && tokenAge < ADMIN_GUARD_TOKEN_VALIDITY_MS) {
            return; // legit in-app navigation, let it through
        }

        long now = elapsed();
        if ((now - lastAdminGuardHomeTimeMs) < ADMIN_GUARD_COOLDOWN_MS)
            return;

        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
            if (root == null)
                return;
            if (eventPackageName.contentEquals(String.valueOf(root.getPackageName()))
                    && isOurSettingsPage(root, eventPackageName)) {
                Log.d(TAG, "AdminGuard: blocked settings page in " + eventPackageName);
                lastAdminGuardHomeTimeMs = now;

                // Launch the same BlockingOverlayDisplayActivity used for reel/app blocking.
                // The Activity handles HOME itself via ACTION_PERFORM_GLOBAL_HOME_FROM_OVERLAY
                // broadcast after its popup timer — no manual HOME call needed here.
                Intent overlay = new Intent(this, BlockingOverlayDisplayActivity.class);
                overlay.putExtra(EXTRA_BLOCKED_APP_NAME, getString(R.string.app_name));
                overlay.putExtra("extra_challenge_type", "none"); // Otherwise a 24-hour lock starts here
                overlay.putExtra(EXTRA_CUSTOM_SUBTITLE,
                        "Access denied. Disable Prevent Uninstall from Mind Mint settings first.");
                overlay.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
                        | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
                try {
                    startActivity(overlay);
                } catch (Exception e) {
                    Log.e(TAG, "AdminGuard overlay launch failed", e);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "AdminGuard error", e);
        } finally {
            if (root != null)
                root.recycle();
        }
    }

    private class ShowReminderRunnable implements Runnable {
        private final String appTag;

        ShowReminderRunnable(String appTag) {
            this.appTag = appTag;
        }

        @Override
        public void run() {
            activeRunnables.remove(appTag);

            if (!remindDoomScrollingEnabled) {
                resetTimerStateForApp(appTag);
                return;
            }

            String currentPackageName = getForegroundPackageName();
            if (currentPackageName == null || !appTag.equals(reminderKey(currentPackageName))) {
                Long originalDelayValue = appTagToOriginalDelayMs.get(appTag);
                long originalDelay = originalDelayValue != null ? originalDelayValue : 0L;
                Long postTimeValue = appTagToLastPostTimeMs.get(appTag);
                long postTime = postTimeValue != null ? postTimeValue : System.currentTimeMillis();
                long elapsed = System.currentTimeMillis() - postTime;
                long timeLeft = Math.max(0, originalDelay - elapsed);
                appTagToTimeLeftForNextSessionMs.put(appTag, timeLeft);
                return;
            }

            // --- PeaceCoins logic: track ignored reminders and subtract coins after 3rd
            // ---
            incrementReminderIgnoredCount(appTag);
            int ignoredCount = getReminderIgnoredCount(appTag);
            if (ignoredCount > 5) {
                try {
                    MintCrystals mintCrystals = new MintCrystals(getApplicationContext());
                    mintCrystals.subtractCoins(2);
                } catch (Exception e) {
                    Log.e(TAG, "PeaceCoins: Exception while subtracting coins for appTag " + appTag, e);
                }
            }
            // --- End PeaceCoins logic ---

            long userReminderIntervalMs = (long) remindDoomScrollingMinutes * 60 * 1000;
            Long lastActualReminderShownTimeValue = lastReminderTimestampForAppTag.get(appTag);
            long lastActualReminderShownTimeMs = lastActualReminderShownTimeValue != null
                    ? lastActualReminderShownTimeValue
                    : 0L;

            if ((System.currentTimeMillis() - lastActualReminderShownTimeMs) < userReminderIntervalMs) {
                appTagToTimeLeftForNextSessionMs.put(appTag, userReminderIntervalMs);
                return;
            }

            {
                Intent reminderIntent = getIntent(currentPackageName);
                try {
                    startActivity(reminderIntent);
                    saveLastReminderTimestampForAppTag(appTag, System.currentTimeMillis());
                    appTagToTimeLeftForNextSessionMs.put(appTag, userReminderIntervalMs);

                    if (appTag.equals(currentAppTagForReminderViewTracking)) {
                        currentAppTagForReminderViewTracking = null;
                    }
                    appTagToOriginalDelayMs.remove(appTag);
                    appTagToLastPostTimeMs.remove(appTag);

                } catch (Exception e) {
                    Log.e(TAG, "ShowReminderRunnable: EXCEPTION starting Reminder activity for " + appTag, e);
                }
            }
        }
    }

    private void startReminderViewSession(String appTag, String reminderViewId) {
        if (appTag == null || !remindDoomScrollingEnabled) {
            return;
        }

        reminderViewAccumulatedTimeCurrentCycleMs.putIfAbsent(appTag, 0L);
        reminderViewSessionStartTimeMs.putIfAbsent(appTag, System.currentTimeMillis());

        ShowReminderRunnable existingRunnable = activeRunnables.get(appTag);
        if (existingRunnable != null) {
            currentAppTagForReminderViewTracking = appTag;
            return;
        }

        long userReminderIntervalMs = (long) remindDoomScrollingMinutes * 60 * 1000;
        Long timeToDelayValue = appTagToTimeLeftForNextSessionMs.get(appTag);
        long timeToDelayMs = timeToDelayValue != null ? timeToDelayValue : userReminderIntervalMs;

        if (timeToDelayMs <= 0) {
            timeToDelayMs = userReminderIntervalMs;
            appTagToTimeLeftForNextSessionMs.put(appTag, timeToDelayMs);
        }

        ShowReminderRunnable newRunnable = new ShowReminderRunnable(appTag);
        activeRunnables.put(appTag, newRunnable);
        reminderHandler.postDelayed(newRunnable, timeToDelayMs);
        appTagToOriginalDelayMs.put(appTag, timeToDelayMs);
        appTagToLastPostTimeMs.put(appTag, System.currentTimeMillis());
        currentAppTagForReminderViewTracking = appTag;
    }

    private void endReminderViewSession(String appTagToEnd) {
        if (appTagToEnd == null)
            return;
        ShowReminderRunnable activeRunnable = activeRunnables.remove(appTagToEnd);
        if (activeRunnable == null) {
            if (appTagToEnd.equals(currentAppTagForReminderViewTracking)) {
                currentAppTagForReminderViewTracking = null;
            }
            return;
        }

        reminderHandler.removeCallbacks(activeRunnable);

        Long sessionStartTimeValue = reminderViewSessionStartTimeMs.remove(appTagToEnd);
        if (sessionStartTimeValue != null) {
            long sessionDuration = System.currentTimeMillis() - sessionStartTimeValue;
            if (sessionDuration > 0) {
                Long accumulatedValue = reminderViewAccumulatedTimeCurrentCycleMs.get(appTagToEnd);
                long accumulatedTime = accumulatedValue != null ? accumulatedValue : 0L;
                reminderViewAccumulatedTimeCurrentCycleMs.put(appTagToEnd, accumulatedTime + sessionDuration);
            }
        }

        Long originalDelayValue = appTagToOriginalDelayMs.get(appTagToEnd);
        long originalDelay = originalDelayValue != null ? originalDelayValue : 0L;
        Long lastPostTimeValue = appTagToLastPostTimeMs.get(appTagToEnd);
        long lastPostTime = lastPostTimeValue != null ? lastPostTimeValue : System.currentTimeMillis();
        long elapsedOnThisPost = System.currentTimeMillis() - lastPostTime;
        long timeLeftMs = Math.max(0, originalDelay - elapsedOnThisPost);

        appTagToTimeLeftForNextSessionMs.put(appTagToEnd, timeLeftMs);
        appTagToOriginalDelayMs.remove(appTagToEnd);
        appTagToLastPostTimeMs.remove(appTagToEnd);

        if (appTagToEnd.equals(currentAppTagForReminderViewTracking)) {
            currentAppTagForReminderViewTracking = null;
        }
    }

    private void resetTimerStateForApp(String appTag) {
        if (appTag == null)
            return;

        ShowReminderRunnable activeRunnable = activeRunnables.remove(appTag);
        if (activeRunnable != null) {
            reminderHandler.removeCallbacks(activeRunnable);
        }

        long userReminderIntervalMs = (long) sharedPreferences.getInt(PREF_REMIND_DOOM_SCROLLING_MINUTES,
                DEFAULT_REMIND_DOOM_SCROLLING_MINUTES) * 60 * 1000;
        appTagToTimeLeftForNextSessionMs.put(appTag, userReminderIntervalMs);
        appTagToOriginalDelayMs.remove(appTag);
        appTagToLastPostTimeMs.remove(appTag);

        if (appTag.equals(currentAppTagForReminderViewTracking)) {
            currentAppTagForReminderViewTracking = null;
        }
    }

    @NonNull
    private Intent getIntent(String currentEventPackageName) { // Primarily used for Reminders
        Intent reminderIntent = new Intent(this, BlockingOverlayDisplayActivity.class);
        reminderIntent.putExtra(EXTRA_IS_REMINDER_ONLY, true);
        reminderIntent.putExtra(EXTRA_BLOCKED_APP_NAME, getAppNameFromPackageManager(currentEventPackageName));
        reminderIntent.putExtra(EXTRA_BLOCKED_PACKAGE_NAME, currentEventPackageName);
        reminderIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return reminderIntent;
    }

    private void saveLastReminderTimestampForAppTag(String appTag, long timestamp) {
        if (sharedPreferences == null)
            sharedPreferences = PreferenceManager.getDefaultSharedPreferences(this);
        if (appTag == null || appTag.isEmpty()) {
            return;
        }
        lastReminderTimestampForAppTag.put(appTag, timestamp);
        sharedPreferences.edit().putLong(PREF_LAST_REMINDER_TIMESTAMP_APP_TAG_PREFIX + appTag, timestamp).apply();
    }

    private void loadLastReminderTimestampsForAppTags() {
        if (sharedPreferences == null)
            sharedPreferences = PreferenceManager.getDefaultSharedPreferences(this);
        lastReminderTimestampForAppTag.clear();
        Map<String, ?> allEntries = sharedPreferences.getAll();
        for (Map.Entry<String, ?> entry : allEntries.entrySet()) {
            if (entry.getKey().startsWith(PREF_LAST_REMINDER_TIMESTAMP_APP_TAG_PREFIX)) {
                try {
                    String appTag = entry.getKey().substring(PREF_LAST_REMINDER_TIMESTAMP_APP_TAG_PREFIX.length());
                    long timestamp = (Long) entry.getValue();
                    if (timestamp > 0L && !appTag.isEmpty()) {
                        lastReminderTimestampForAppTag.put(appTag, timestamp);
                    }
                } catch (ClassCastException e) {
                    Log.e(TAG, "Error casting preference for " + entry.getKey(), e);
                }
            }
        }
    }

    private String getReminderViewIdForAppTag(String appTag) {
        if (appTag == null)
            return null;
        return switch (appTag) {
            case "yt" -> Utils.YtViewId;
            case "insta" -> Utils.instaViewId;
            case "snap" -> Utils.snapViewId;
            case "facebook" -> Utils.facebookViewId;
            case "linkedin" -> Utils.linkedinViewId;
            case "reddit" -> Utils.redditViewId;
            case "tiktok" -> Utils.tiktokViewId;
            case "twitter" -> Utils.twitterViewId;
            default -> null;
        };
    }

    private boolean isReminderViewVisible(AccessibilityNodeInfo rootNode, String packageName, String viewId) {
        if (rootNode == null || packageName == null || viewId == null) {
            return false;
        }
        List<AccessibilityNodeInfo> nodes = rootNode.findAccessibilityNodeInfosByViewId(packageName + ":id/" + viewId);
        boolean visible = false;
        if (nodes != null && !nodes.isEmpty()) {
            for (AccessibilityNodeInfo node : nodes) {
                if (!visible && node != null && node.isVisibleToUser()) {
                    visible = true;
                }
            }
            for (AccessibilityNodeInfo node : nodes) {
                if (node != null)
                    node.recycle();
            }
        }
        return visible;
    }

    private boolean isInstaCommentSectionVisible(AccessibilityNodeInfo rootNode, String packageName) {
        if (rootNode == null || packageName == null) return false;
        List<AccessibilityNodeInfo> nodes = rootNode.findAccessibilityNodeInfosByViewId(packageName + ":id/bottom_sheet_drag_handle_frame");
        boolean visible = false;
        if (nodes != null && !nodes.isEmpty()) {
            for (AccessibilityNodeInfo node : nodes) {
                if (node != null) {
                    if (node.isVisibleToUser()) {
                        visible = true;
                    }
                    node.recycle();
                }
            }
        }
        return visible;
    }

    private void launchOverlay(String packageName) { // Used by Global Wasted Time Blocker
        if (isPackageBypassed(packageName)) {
            return;
        }
        String challengeType = sharedPreferences.getString(
                com.gxdevs.mindmint.Utils.ChallengeLockManager.PREF_BLOCKER_CHALLENGE_TYPE, "none");
        // A 24-hour countdown for one site would name the whole browser, which stays usable.
        // In Permanent mode there is nothing to solve.
        if ("oneday".equals(challengeType) || com.gxdevs.mindmint.Utils.ProtectionRules.isPermanent(this)) {
            challengeType = "none";
        }
        Intent intent = buildBlockingIntent(packageName, challengeType, false);
        intent.addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        try {
            startActivity(intent);
        } catch (Exception e) {
            Log.e(TAG, "EXCEPTION starting blocking screen for " + packageName, e);
        }
    }

    private Intent buildBlockingIntent(String packageName, String challengeType, boolean isFocus) {
        String appName = getAppNameFromPackageManager(packageName);
        BlockedAppEntity config = getBlockedAppConfig(packageName);
        String blockScope = (config != null) ? config.scope : "full";

        Intent intent;
        if ("none".equals(challengeType) || "oneday".equals(challengeType) || "permanent".equals(challengeType)) {
            // Overlay-based blocking (auto-close, countdown, or permanent)
            intent = new Intent(this, BlockingOverlayDisplayActivity.class);
            intent.putExtra(EXTRA_IS_FOCUS, isFocus);
            intent.putExtra(EXTRA_BLOCKED_PACKAGE_NAME, packageName);
            intent.putExtra(EXTRA_BLOCKED_APP_NAME, appName != null ? appName : packageName);
            intent.putExtra("extra_challenge_type", challengeType);
            intent.putExtra("extra_block_scope", blockScope);
        } else {
            // Challenge-based: launch LockChallengeActivity directly so the user
            // sees the challenge screen immediately without an intermediate overlay.
            intent = new Intent(this, com.gxdevs.mindmint.Activities.LockChallengeActivity.class);
            intent.putExtra(com.gxdevs.mindmint.Activities.LockChallengeActivity.EXTRA_LOCK_TYPE, challengeType);
            intent.putExtra(com.gxdevs.mindmint.Activities.LockChallengeActivity.EXTRA_TARGET_PACKAGE, packageName);
            intent.putExtra(com.gxdevs.mindmint.Activities.LockChallengeActivity.EXTRA_IS_SETTINGS_LOCK, false);
            intent.putExtra("extra_block_scope", blockScope);
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return intent;
    }

    private boolean isReminderEnabledForCurrentIntensity() {
        if (sharedPreferences == null) {
            sharedPreferences = PreferenceManager.getDefaultSharedPreferences(this);
        }
        int intensity = sharedPreferences.getInt(com.gxdevs.mindmint.Utils.ChallengeLockManager.PREF_BLOCKER_INTENSITY, 0);
        if (intensity == 2) {
            return true;
        }
        if (intensity == 3) {
            return sharedPreferences.getBoolean("pref_temp_lock_reminders_enabled", false);
        }
        return false;
    }

    private void loadConfiguration() {
        if (sharedPreferences == null) {
            sharedPreferences = PreferenceManager.getDefaultSharedPreferences(this);
        }
        customBlockedApps = sharedPreferences.getStringSet(PREF_CUSTOM_BLOCKED_APPS, new HashSet<>());

        boolean oldRemindDoomScrollingEnabled = remindDoomScrollingEnabled;
        int oldRemindDoomScrollingMinutes = remindDoomScrollingMinutes;

        remindDoomScrollingEnabled = isReminderEnabledForCurrentIntensity();
        remindDoomScrollingMinutes = sharedPreferences.getInt(PREF_REMIND_DOOM_SCROLLING_MINUTES,
                DEFAULT_REMIND_DOOM_SCROLLING_MINUTES);
        blockAfterWastedTimeEnabled = sharedPreferences.getBoolean(PREF_BLOCK_AFTER_WASTED_TIME_ENABLED, false);
        blockAfterWastedTimeHours = sharedPreferences.getFloat(PREF_BLOCK_AFTER_WASTED_TIME_HOURS,
                DEFAULT_BLOCK_AFTER_WASTED_TIME_HOURS);
        blockBrowsersDoomEnabled = sharedPreferences.getBoolean(PREF_BLOCK_BROWSERS_DOOMSCROLLING_ENABLED, false);
        blockAdultSitesEnabled = sharedPreferences.getBoolean(PREF_BLOCK_ADULT_SITES_ENABLED, false);

        scrollCounterEnabled = sharedPreferences.getBoolean("pref_scroll_counter_enabled", false);
        scrollCounterPerApp = sharedPreferences.getBoolean("pref_scroll_counter_per_app", false);

        long currentUserReminderIntervalMs = (long) remindDoomScrollingMinutes * 60 * 1000;
        boolean settingsChanged = oldRemindDoomScrollingEnabled != remindDoomScrollingEnabled
                || oldRemindDoomScrollingMinutes != remindDoomScrollingMinutes;

        if (settingsChanged || appTagToTimeLeftForNextSessionMs.isEmpty()) {
            appTagToTimeLeftForNextSessionMs.clear();
            appTagToOriginalDelayMs.clear();
            appTagToLastPostTimeMs.clear();
            for (ShowReminderRunnable activeRunnable : activeRunnables.values()) {
                reminderHandler.removeCallbacks(activeRunnable);
            }
            activeRunnables.clear();

            if (remindDoomScrollingEnabled) {
                for (String appTag : Utils.ALL_PACKAGES.values()) {
                    if (appTag != null) {
                        appTagToTimeLeftForNextSessionMs.put(appTag, currentUserReminderIntervalMs);
                    }
                }
            }
        }

        if (!remindDoomScrollingEnabled) {
            if (currentAppTagForReminderViewTracking != null) {
                resetTimerStateForApp(currentAppTagForReminderViewTracking);
            }
            appTagToTimeLeftForNextSessionMs.clear();
            appTagToOriginalDelayMs.clear();
            appTagToLastPostTimeMs.clear();
            for (ShowReminderRunnable activeRunnable : activeRunnables.values()) {
                reminderHandler.removeCallbacks(activeRunnable);
            }
            activeRunnables.clear();
        }

    }

    private void tryBlockBrowser(@Nullable String packageName, @Nullable AccessibilityNodeInfo rootNode) {
        if (packageName == null || rootNode == null || !isBrowserPackage(packageName, this)) return;
        if (isPackageBypassed(packageName)) return; // Before going back, or a solved challenge is useless

        String address = tryGetUrlBarText(packageName, rootNode).first;
        if (address == null || address.isEmpty()) address = findUrlOrDomainFromNodeTreeLimited(rootNode);
        if (address == null) return;

        boolean blocked = blockBrowsersDoomEnabled && SiteMatcher.isBlocked(address,
                BlockedSitesManager.getBlockedDomains(this), BlockedSitesManager.getBlockedExactUrls(this),
                isEdgeOrSamsung(packageName));
        if (!blocked && blockAdultSitesEnabled) {
            String host = SiteMatcher.hostOf(address);
            blocked = host != null && AdultDomainListManager.isAdultHost(this, host);
        }
        if (!blocked) blocked = isWebsiteOfBlockedApp(address);
        if (blocked && canShowOverlay(packageName)) {
            performThrottledGlobalAction(GLOBAL_ACTION_BACK);
            launchOverlay(packageName);
            resetUsageAndTimersForPackage(packageName);
        }
    }

    /** An app that is blocked completely can't be used through its website either. */
    private boolean isWebsiteOfBlockedApp(String address) {
        if (!hasFullyBlockedApp) return false;
        List<BlockedAppEntity> apps;
        synchronized (cachedBlockedApps) {
            apps = new ArrayList<>(cachedBlockedApps.values());
        }
        for (BlockedAppEntity app : apps) {
            if (isFullyBlocked(app) && SiteMatcher.isWebsiteOfApp(address, app.packageName)) {
                return isOpeningBlocked(app.packageName);
            }
        }
        return false;
    }

    private static boolean isFullyBlocked(BlockedAppEntity app) {
        return app.isRestricted && "full".equals(app.scope);
    }

    /** Whether the current level stops a fully blocked app from being opened right now. */
    private boolean isOpeningBlocked(String packageName) {
        switch (sharedPreferences.getInt(com.gxdevs.mindmint.Utils.ChallengeLockManager.PREF_BLOCKER_INTENSITY, 0)) {
            case 1:
            case 4:
                return true;
            case 2:
                return sharedPreferences.getBoolean("pref_reminder_friction_enabled", false);
            case 3:
                return sharedPreferences.getBoolean("pref_temp_lock_friction_enabled", false)
                        || isDailyLimitExceeded(packageName)
                        || new com.gxdevs.mindmint.Utils.ChallengeLockManager(this).isBlockerOneDayLockActive(packageName);
            default:
                return false;
        }
    }

    @Nullable
    private String findUrlOrDomainFromNodeTreeLimited(AccessibilityNodeInfo root) {
        if (root == null)
            return null;
        ArrayDeque<AccessibilityNodeInfo> queue = new java.util.ArrayDeque<>();
        queue.add(root);
        int visited = 0;

        while (!queue.isEmpty() && visited < 200) {
            AccessibilityNodeInfo node = queue.pollFirst();
            if (node == null)
                continue;
            visited++;

            // The page itself: an address mentioned there isn't the address of the page
            CharSequence className = node.getClassName();
            if (className != null && (className.toString().contains("WebView") || className.toString().contains("GeckoView"))) {
                node.recycle();
                continue;
            }

            // Examine text-like fields
            CharSequence t = node.getText();
            if (t != null) {
                String s = t.toString();
                if (SiteMatcher.hostOf(s) != null) {
                    node.recycle();
                    return s;
                }
            }
            CharSequence cd = node.getContentDescription();
            if (cd != null) {
                String s = cd.toString();
                if (SiteMatcher.hostOf(s) != null) {
                    node.recycle();
                    return s;
                }
            }

            // Traverse children
            int childCount = node.getChildCount();
            for (int i = 0; i < childCount; i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) {
                    queue.add(child);
                }
            }
            node.recycle();
        }

        return null;
    }

    private boolean isBrowserPackage(String packageName, Context context) {
        if (Utils.BROWSERS_PACKAGES.containsKey(packageName)) return true;
        Boolean cached = browserCheckCache.get(packageName);
        if (cached != null)
            return cached;
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("http://www.example.com"))
                .addCategory(Intent.CATEGORY_BROWSABLE);
        PackageManager pm = context.getPackageManager();
        List<ResolveInfo> resolveInfos = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL);
        boolean isBrowser = false;
        for (ResolveInfo info : resolveInfos) {
            if (info.activityInfo.packageName.equals(packageName)) {
                isBrowser = true;
                break;
            }
        }
        browserCheckCache.put(packageName, isBrowser);
        return isBrowser;
    }

    private Pair<String, Boolean> tryGetUrlBarText(String packageName, AccessibilityNodeInfo rootNode) {
        boolean nodeFound = false;
        String id = Utils.BROWSERS_PACKAGES.get(packageName);
        if (id != null) {
            List<AccessibilityNodeInfo> nodes = rootNode.findAccessibilityNodeInfosByViewId(packageName + ":id/" + id);
            if (nodes != null && !nodes.isEmpty()) {
                nodeFound = true;
                String foundText = null;
                for (AccessibilityNodeInfo n : nodes) {
                    if (n == null)
                        continue;
                    CharSequence t = n.getText();
                    if (t != null && !t.toString().isEmpty()) {
                        foundText = t.toString();
                        break;
                    }
                }
                for (AccessibilityNodeInfo n : nodes) {
                    if (n != null)
                        n.recycle();
                }
                if (foundText != null)
                    return new Pair<>(foundText, true);
            }
        }
        for (String candidateId : Utils.browserIds) {
            List<AccessibilityNodeInfo> nodes = rootNode
                    .findAccessibilityNodeInfosByViewId(packageName + ":id/" + candidateId);
            if (nodes == null || nodes.isEmpty())
                continue;
            nodeFound = true;
            String foundText = null;
            for (AccessibilityNodeInfo n : nodes) {
                if (n == null)
                    continue;
                CharSequence t = n.getText();
                if (t != null && !t.toString().isEmpty()) {
                    foundText = t.toString();
                    break;
                }
            }
            for (AccessibilityNodeInfo n : nodes) {
                if (n != null)
                    n.recycle();
            }
            if (foundText != null)
                return new Pair<>(foundText, true);
        }
        if (nodeFound)
            return new Pair<>("", true);
        return new Pair<>(null, false);
    }

    private boolean isEdgeOrSamsung(String packageName) {
        if (packageName == null)
            return false;
        if (packageName.startsWith("com.microsoft.emmx"))
            return true;
        return "com.sec.android.app.sbrowser".equals(packageName);
    }

    @Nullable
    private String getForegroundPackageName() {
        AccessibilityNodeInfo rootNode = getRootInActiveWindow();
        String foregroundPackageName = null;
        if (rootNode != null) {
            CharSequence packageNameChars = rootNode.getPackageName();
            if (packageNameChars != null) {
                foregroundPackageName = packageNameChars.toString();
            }
            rootNode.recycle();
        }
        return foregroundPackageName;
    }

    private void scheduleMidnightReset() {
        AlarmManager alarmManager = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
        Intent intent = new Intent(this, MidnightResetReceiver.class);
        intent.setAction(IntentActions.getActionResetAppTimes(this));
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pendingIntent = PendingIntent.getBroadcast(this, 0, intent, flags);
        Calendar calendar = Calendar.getInstance();
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        if (calendar.getTimeInMillis() <= System.currentTimeMillis()) {
            calendar.add(Calendar.DAY_OF_YEAR, 1);
        }
        alarmManager.setInexactRepeating(AlarmManager.RTC_WAKEUP, calendar.getTimeInMillis(), AlarmManager.INTERVAL_DAY,
                pendingIntent);
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
    }

    private void clearCurrentPackageTracking() {
        if (currentPackage != null) {
            Log.d(TAG, "Clearing general app usage tracking for '" + currentPackage + "'.");
        }
        currentPackage = null;
        startTimeMillis = 0L;
        timeLimitHandler.removeCallbacks(timeLimitCheckerRunnable);
    }

    private void resetUsageAndTimersForPackage(String packageName) {
        if (packageName == null)
            return;

        if (packageName.equals(this.currentPackage)) {
            trackForeground(null);
        }
        resetTimerStateForApp(reminderKey(packageName));
    }

    private void updateAppTimeSpent(String packageName, int timeSpentSeconds) {
        if (timeSpentSeconds <= 0)
            return;
        int currentTime = sharedPreferences.getInt(packageName + "_time", 0);
        int newTotalTime = currentTime + timeSpentSeconds;
        sharedPreferences.edit().putInt(packageName + "_time", newTotalTime).apply();

        Intent intent = new Intent(IntentActions.getActionTimeUpdated(this));
        intent.putExtra("packageName", packageName);
        intent.putExtra("timeSpent", timeSpentSeconds);
        intent.setPackage(getPackageName());
        sendBroadcast(intent);
    }

    private void refreshDailyServiceState() {
        loadLastReminderTimestampsForAppTags();
        resetAllReminderIgnoredCounts();

        long currentUserReminderIntervalMs = (long) remindDoomScrollingMinutes * 60 * 1000;
        appTagToTimeLeftForNextSessionMs.clear();
        appTagToOriginalDelayMs.clear();
        appTagToLastPostTimeMs.clear();
        for (ShowReminderRunnable activeRunnable : activeRunnables.values()) {
            reminderHandler.removeCallbacks(activeRunnable);
        }
        activeRunnables.clear();

        if (remindDoomScrollingEnabled) {
            for (String appTag : Utils.ALL_PACKAGES.values()) {
                if (appTag != null) {
                    appTagToTimeLeftForNextSessionMs.put(appTag, currentUserReminderIntervalMs);
                }
            }
        }
    }

    private String getAppNameFromPackageManager(String packageName) {
        PackageManager pm = getApplicationContext().getPackageManager();
        String appName;
        try {
            appName = pm.getApplicationLabel(pm.getApplicationInfo(packageName, PackageManager.GET_META_DATA))
                    .toString();
        } catch (PackageManager.NameNotFoundException e) {
            appName = packageName;
        }
        return appName;
    }

    private String getAppTagFromAllPackages(String packageName) {
        if (Utils.ALL_PACKAGES.containsKey(packageName)) {
            return Utils.ALL_PACKAGES.get(packageName);
        }
        return null;
    }

    private void performThrottledGlobalAction(int action) {
        long now = elapsed();
        if (now - lastActionTime < 800)
            return;
        lastActionTime = now;
        performGlobalAction(action);
    }

    private int getReminderIgnoredCount(String appTag) {
        if (sharedPreferences == null)
            sharedPreferences = PreferenceManager.getDefaultSharedPreferences(this);
        return sharedPreferences.getInt(PREF_REMINDER_IGNORED_COUNT_PREFIX + appTag, 0);
    }

    private void incrementReminderIgnoredCount(String appTag) {
        if (sharedPreferences == null)
            sharedPreferences = PreferenceManager.getDefaultSharedPreferences(this);
        int count = getReminderIgnoredCount(appTag) + 1;
        sharedPreferences.edit().putInt(PREF_REMINDER_IGNORED_COUNT_PREFIX + appTag, count).apply();
    }

    private void resetAllReminderIgnoredCounts() {
        if (sharedPreferences == null)
            sharedPreferences = PreferenceManager.getDefaultSharedPreferences(this);
        SharedPreferences.Editor editor = sharedPreferences.edit();
        for (String appTag : Utils.ALL_PACKAGES.values()) {
            editor.putInt(PREF_REMINDER_IGNORED_COUNT_PREFIX + appTag, 0);
        }
        editor.apply();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        serviceStatus = false;
        // Turned off in the phone's settings: say so at once instead of at the next check
        if (sharedPreferences.getInt(com.gxdevs.mindmint.Utils.ChallengeLockManager.PREF_BLOCKER_INTENSITY, 0) > 0
                && !Utils.isAccessibilityPermissionGranted(this)) {
            WarningUtils.showProtectionOff(this);
        }
        return super.onUnbind(intent);
    }

    private void createNotificationChannel() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        NotificationChannel serviceChannel = new NotificationChannel(
                FGS_CHANNEL_ID,
                "Mind Mint Service",
                NotificationManager.IMPORTANCE_LOW);
        manager.createNotificationChannel(serviceChannel);
    }

    private void showScrollCounterPill(String appTag, String packageName) {
        if (!scrollCounterEnabled || !serviceStatus) {
            hideScrollCounterPill(true);
            return;
        }

        scrollPillHandler.removeCallbacks(hideScrollPillRunnable);

        if (windowManager == null) {
            windowManager = (android.view.WindowManager) getSystemService(Context.WINDOW_SERVICE);
        }

        if (scrollPillOverlayView == null) {
            android.view.WindowManager.LayoutParams params = new android.view.WindowManager.LayoutParams(
                    android.view.WindowManager.LayoutParams.WRAP_CONTENT,
                    android.view.WindowManager.LayoutParams.WRAP_CONTENT,
                    android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    android.graphics.PixelFormat.TRANSLUCENT);

            params.gravity = android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL;

            scrollPillOverlayView = android.view.LayoutInflater.from(this).inflate(R.layout.overlay_scroll_pill, null);
            pillScrollCountText = scrollPillOverlayView.findViewById(R.id.pillScrollCount);
            pillAppIconImage = scrollPillOverlayView.findViewById(R.id.pillAppIcon);

            windowManager.addView(scrollPillOverlayView, params);
        }

        isScrollCounterPillVisible = true;
        lastSeenPillAppTag = appTag;
        lastSeenPillPackageName = packageName;
        updateScrollCounterPillInternal(appTag);

        // animate alpha if invisible
        android.view.View pillContainer = scrollPillOverlayView.findViewById(R.id.pillContainer);
        if (pillContainer != null) {
            pillContainer.animate().cancel();
            if (pillContainer.getAlpha() < 1f) {
                pillContainer.animate().alpha(1f).setDuration(250).start();
            }
        }
    }

    private void updateScrollCounterPillInternal(String appTag) {
        if (scrollPillOverlayView == null || pillScrollCountText == null)
            return;

        long scrollCount = 0;
        if (scrollCounterPerApp) {
            scrollCount = Utils.calculateTotalUsageScrolls(sharedPreferences, appTag);
        } else {
            for (String pkg : Utils.ALL_PACKAGES.keySet()) {
                scrollCount += sharedPreferences.getLong(pkg + "_scrolls", 0L);
            }
        }

        pillScrollCountText.setText(scrollCount + " scrolls");

        if (pillAppIconImage != null) {
            pillAppIconImage.setImageResource(getDrawableId((int) scrollCount));
        }
    }

    private static int getDrawableId(int totalWastedScrolls) {
        if (totalWastedScrolls < 150)
            return R.drawable.brain1;
        if (totalWastedScrolls < 300)
            return R.drawable.brain2;
        if (totalWastedScrolls < 500)
            return R.drawable.brain3;
        if (totalWastedScrolls < 700)
            return R.drawable.brain4;
        if (totalWastedScrolls < 900)
            return R.drawable.brain5;
        if (totalWastedScrolls < 1100)
            return R.drawable.brain6;
        if (totalWastedScrolls < 1200)
            return R.drawable.brain7;
        if (totalWastedScrolls < 1400)
            return R.drawable.brain8;
        return R.drawable.brain9;
    }

    private void hideScrollCounterPill(boolean immediate) {
        scrollPillHandler.removeCallbacks(hideScrollPillRunnable);
        if (immediate) {
            hideScrollPillRunnable.run();
        } else {
            scrollPillHandler.postDelayed(hideScrollPillRunnable, 1000); // 1-second debounce
        }
    }

    private BlockedAppEntity getBlockedAppConfig(String packageName) {
        if (packageName == null) return null;
        synchronized (cachedBlockedApps) {
            return cachedBlockedApps.get(packageName);
        }
    }

    private boolean isDailyLimitExceeded(String packageName) {
        String limitType = sharedPreferences.getString("pref_temp_lock_limit_type", "both");

        if ("time".equals(limitType) || "both".equals(limitType)) {
            if (blockAfterWastedTimeEnabled) {
                long currentGlobalDailyWastedTimeMs = 0;
                Set<String> counted = new HashSet<>(Utils.ALL_PACKAGES.keySet());
                synchronized (cachedBlockedApps) {
                    for (BlockedAppEntity app : cachedBlockedApps.values()) {
                        if (app.isRestricted) counted.add(app.packageName);
                    }
                }
                for (String pkg : counted) {
                    currentGlobalDailyWastedTimeMs += sharedPreferences.getInt(pkg + "_time", 0) * 1000L;
                }
                if (currentPackage != null) currentGlobalDailyWastedTimeMs += elapsed() - startTimeMillis;
                long globalBlockThresholdMs = (long) (blockAfterWastedTimeHours * 3600 * 1000);
                if (currentGlobalDailyWastedTimeMs >= globalBlockThresholdMs) {
                    return true;
                }
            }
        }

        if ("scroll".equals(limitType) || "both".equals(limitType)) {
            long scrollLimit = sharedPreferences.getLong("pref_daily_scroll_limit", 100);
            long currentScrolls = sharedPreferences.getLong(packageName + "_scrolls", 0L);
            if (currentScrolls >= scrollLimit) {
                return true;
            }
        }

        return false;
    }

    /** Intensity 4: shown every time the app is opened, for as long as Permanent mode is on. */
    private void triggerPermanentBlock(String packageName) {
        if (canShowOverlay(packageName)) startActivity(buildBlockingIntent(packageName, "permanent", false));
    }

    /** Intensity 3: the daily limit is used up. */
    private void triggerStrictLockout(String packageName) {
        if (!canShowOverlay(packageName)) return;
        saveUsage(); // Otherwise the last minutes are missing and the limit isn't exceeded on the next open
        startActivity(buildBlockingIntent(packageName, "oneday", false));
        resetUsageAndTimersForPackage(packageName);
    }

    private void triggerFrictionChallenge(String packageName) {
        if (canShowOverlay(packageName)) {
            String challengeType = sharedPreferences.getString(com.gxdevs.mindmint.Utils.ChallengeLockManager.PREF_BLOCKER_CHALLENGE_TYPE, "math");
            if ("none".equals(challengeType) || "oneday".equals(challengeType)) {
                challengeType = "math";
            }
            Intent intent = buildBlockingIntent(packageName, challengeType, false);
            startActivity(intent);
            resetUsageAndTimersForPackage(packageName);
        }
    }

    /** Leaving an app ends the time that a solved challenge bought for it. */
    private void manageFrictionSessions(String activePackageName) {
        if (activePackageName.equals(getPackageName())) return;
        // A keyboard or a phone call on top isn't leaving. Going to the launcher is.
        if (isEssentialPackage(activePackageName) && !dynamicLauncherPackages.contains(activePackageName)) return;
        packageBypassExpiryTimeMap.keySet().removeIf(p -> !p.equals(activePackageName));
    }

    /** @return true when the app or the section of it on the screen is blocked right now */
    private boolean checkBlockerPipeline(String eventPackageName, @Nullable AccessibilityNodeInfo rootNode) {
        BlockedAppEntity config = getBlockedAppConfig(eventPackageName);
        if (config == null || !config.isRestricted) {
            return false;
        }

        boolean isTriggered = false;
        if ("full".equals(config.scope)) {
            isTriggered = true;
        } else if ("section".equals(config.scope)) {
            if (config.sectionViewId != null && !config.sectionViewId.trim().isEmpty()) {
                isTriggered = isReminderViewVisible(rootNode, eventPackageName, config.sectionViewId);
            }
        }

        if ("section".equals(config.scope)) {
            if (isTriggered) {
                lastTimeSectionVisibleMap.put(eventPackageName, elapsed());
            } else {
                Long lastTimeVisible = lastTimeSectionVisibleMap.get(eventPackageName);
                if (lastTimeVisible != null && (elapsed() - lastTimeVisible > 3000)) {
                    if (isPackageBypassed(eventPackageName)) {
                        packageBypassExpiryTimeMap.remove(eventPackageName);
                        Log.d(TAG, "Section invisible for > 3s. Cleared bypass for: " + eventPackageName);
                    }
                    lastTimeSectionVisibleMap.remove(eventPackageName);
                }
            }
        }

        if (!isTriggered) {
            return false;
        }

        int intensity = sharedPreferences.getInt(com.gxdevs.mindmint.Utils.ChallengeLockManager.PREF_BLOCKER_INTENSITY, 0);
        if (intensity == 0) {
            return false;
        }

        if (intensity == 4) {
            if ("section".equals(config.scope)) {
                performThrottledGlobalAction(GLOBAL_ACTION_BACK);
            } else {
                triggerPermanentBlock(eventPackageName);
            }
            return true;
        }

        if (intensity == 3) {
            // The lockout lasts 24 hours, so a new day alone doesn't end it.
            boolean lockedOut = isDailyLimitExceeded(eventPackageName)
                    || new com.gxdevs.mindmint.Utils.ChallengeLockManager(this).isBlockerOneDayLockActive(eventPackageName);
            if (lockedOut) {
                triggerStrictLockout(eventPackageName);
                return true;
            } else {
                boolean hybridEnabled = sharedPreferences.getBoolean("pref_temp_lock_friction_enabled", false);
                if (hybridEnabled) {
                    if (isPackageBypassed(eventPackageName)) {
                        return false;
                    }
                    triggerFrictionChallenge(eventPackageName);
                    return true;
                }
            }
            return false;
        }

        if (intensity == 2) {
            boolean frictionEnabled = sharedPreferences.getBoolean("pref_reminder_friction_enabled", false);
            if (frictionEnabled) {
                if (isPackageBypassed(eventPackageName)) {
                    return false;
                }
                triggerFrictionChallenge(eventPackageName);
                return true;
            }
            return false;
        }

        if (intensity == 1) {
            if (isPackageBypassed(eventPackageName)) {
                return false;
            }
            triggerFrictionChallenge(eventPackageName);
            return true;
        }
        return false;
    }
}
