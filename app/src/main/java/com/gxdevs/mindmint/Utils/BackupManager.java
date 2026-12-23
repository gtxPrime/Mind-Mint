package com.gxdevs.mindmint.Utils;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Base64;

import androidx.preference.PreferenceManager;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.gxdevs.mindmint.db.MindMintRoomDatabase;
import com.gxdevs.mindmint.db.entities.BlockedAppEntity;
import com.gxdevs.mindmint.db.entities.DailyStatsEntity;
import com.gxdevs.mindmint.db.entities.FocusDailyStatEntity;
import com.gxdevs.mindmint.db.entities.FocusScheduleEntity;
import com.gxdevs.mindmint.db.entities.FocusSessionEntity;
import com.gxdevs.mindmint.db.entities.FocusTopicEntity;
import com.gxdevs.mindmint.db.entities.HabitCachedStatsEntity;
import com.gxdevs.mindmint.db.entities.HabitCompletionEntity;
import com.gxdevs.mindmint.db.entities.HabitEntity;
import com.gxdevs.mindmint.db.entities.TaskEntity;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Exports and imports the user's data.
 * <p>
 * The encryption key ships with the app, so it only guards against damage and casual edits: it does
 * not keep a backup secret. Never put anything in a backup that must stay private from its holder.
 * <p>
 * Both calls do slow work and must run off the main thread.
 */
public class BackupManager {

    private static final int CURRENT_VERSION = 2;
    private static final String V2_HEADER = "MINDMINT2:";
    private static final int GCM_IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final int MAX_BACKUP_BYTES = 64 * 1024 * 1024;

    // Version 1 parameters. Still used to derive the key and to read old files.
    private static final String STATIC_SALT = "MindMintSalt123";
    private static final String STATIC_IV = "MindMintIV123456";
    private static final String SECRET_KEY = "MindMintBackupKey";

    /** Thrown with a message that can be shown to the user. Nothing has been changed when it is thrown. */
    public static class InvalidBackupException extends Exception {
        InvalidBackupException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public static class BackupData {
        public long timestamp;
        public int version;
        public List<TaskEntity> tasks;
        public List<HabitEntity> habits;
        public List<HabitCompletionEntity> habitCompletions;
        public List<HabitCachedStatsEntity> habitCachedStats;
        public List<FocusDailyStatEntity> focusDailyStats;
        public List<FocusSessionEntity> focusSessions;
        public List<DailyStatsEntity> dailyStats;
        public List<FocusTopicEntity> focusTopics;
        // Added in version 2
        public List<FocusScheduleEntity> focusSchedules;
        public List<BlockedAppEntity> blockedApps;
        public JsonObject defaultPrefs;
        public JsonObject peaceCoinsPrefs;
    }

    public static void exportData(Context context, Uri uri) throws Exception {
        MindMintRoomDatabase db = MindMintRoomDatabase.getInstance(context);
        BackupData data = new BackupData();
        db.runInTransaction(() -> {
            data.tasks = db.taskDao().getAll();
            data.habits = db.habitDao().getAll();
            data.habitCompletions = db.habitCompletionDao().getAll();
            data.habitCachedStats = db.habitCachedStatsDao().getAll();
            data.focusDailyStats = db.focusDao().getAllDailyStats();
            data.focusSessions = db.focusDao().getAllSessions();
            data.dailyStats = db.dailyStatsDao().getAll();
            data.focusTopics = db.focusTopicDao().getAllTopicsSync();
            data.focusSchedules = db.focusScheduleDao().getAll();
            data.blockedApps = db.blockedAppDao().getAllSync();
        });
        data.timestamp = System.currentTimeMillis();
        data.version = CURRENT_VERSION;
        data.defaultPrefs = BackupPrefs.encode(PreferenceManager.getDefaultSharedPreferences(context).getAll());
        data.peaceCoinsPrefs = BackupPrefs.encode(coinPrefs(context).getAll());

        byte[] bytes = encrypt(new Gson().toJson(data)).getBytes(StandardCharsets.UTF_8);
        try (OutputStream os = context.getContentResolver().openOutputStream(uri, "wt")) {
            if (os == null) throw new IOException("Couldn't open the file for writing");
            os.write(bytes);
        }
    }

    /**
     * @param override true replaces the user's data with the backup; false adds what is missing.
     *                 Neither changes locks, PINs, blocker strength or today's usage, and neither
     *                 makes blocking weaker.
     */
    public static void importData(Context context, Uri uri, boolean override) throws Exception {
        // Read and check everything first, so a bad file can't cost the user any data.
        BackupData data = parse(readAll(context, uri));

        MindMintRoomDatabase db = MindMintRoomDatabase.getInstance(context);
        db.runInTransaction(() -> {
            if (override) {
                replaceDatabase(db, data);
            } else {
                mergeDatabase(db, data);
            }
            strengthenBlockedApps(db, data.blockedApps);
        });

        restorePrefs(PreferenceManager.getDefaultSharedPreferences(context), data.defaultPrefs, override);
        restoreCoins(coinPrefs(context), data.peaceCoinsPrefs, override);
    }

    private static SharedPreferences coinPrefs(Context context) {
        return context.getSharedPreferences("PeaceCoinsPrefs", Context.MODE_PRIVATE);
    }

    private static String readAll(Context context, Uri uri) throws IOException, InvalidBackupException {
        try (InputStream is = context.getContentResolver().openInputStream(uri)) {
            if (is == null) throw new IOException("Couldn't open the file");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = is.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                if (out.size() > MAX_BACKUP_BYTES) {
                    throw new InvalidBackupException("This file is too large to be a Mind Mint backup", null);
                }
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    static BackupData parse(String fileContent) throws InvalidBackupException {
        BackupData data;
        try {
            data = new Gson().fromJson(decrypt(fileContent.trim()), BackupData.class);
        } catch (GeneralSecurityException | JsonParseException | IllegalArgumentException e) {
            throw new InvalidBackupException("This isn't a Mind Mint backup, or the file is damaged", e);
        }
        if (data == null || data.version < 1 || data.tasks == null || data.habits == null) {
            throw new InvalidBackupException("This backup is incomplete", null);
        }
        if (data.version > CURRENT_VERSION) {
            throw new InvalidBackupException("This backup is from a newer version of Mind Mint. Update the app first", null);
        }

        data.tasks = clean(data.tasks);
        data.habits = clean(data.habits);
        data.habitCompletions = clean(data.habitCompletions);
        data.habitCachedStats = clean(data.habitCachedStats);
        data.focusDailyStats = clean(data.focusDailyStats);
        data.focusSessions = clean(data.focusSessions);
        data.dailyStats = clean(data.dailyStats);
        data.focusTopics = clean(data.focusTopics);
        data.focusSchedules = clean(data.focusSchedules);
        data.blockedApps = clean(data.blockedApps);

        // Rows without their primary key can't be stored.
        data.tasks.removeIf(t -> t.id == null);
        data.habits.removeIf(h -> h.id == null);
        data.habitCompletions.removeIf(c -> c.habit_id == null);
        data.habitCachedStats.removeIf(s -> s.habit_id == null);
        data.focusDailyStats.removeIf(s -> s.date == null);
        data.dailyStats.removeIf(s -> s.date == null);
        data.focusTopics.removeIf(t -> t.name == null);
        data.blockedApps.removeIf(a -> a.packageName == null || a.packageName.isEmpty());
        return data;
    }

    private static <T> List<T> clean(List<T> list) {
        List<T> result = new ArrayList<>();
        if (list != null) {
            for (T item : list) {
                if (item != null) result.add(item);
            }
        }
        return result;
    }

    private static void replaceDatabase(MindMintRoomDatabase db, BackupData data) {
        db.taskDao().deleteAll();
        db.habitDao().deleteAll();
        db.habitCompletionDao().deleteAll();
        db.habitCachedStatsDao().deleteAll();
        db.focusDao().deleteAllSessions();
        db.focusDao().deleteAllDailyStats();
        // focus_state is left alone: it belongs to a session that may be running right now.
        db.dailyStatsDao().deleteAll();
        db.focusTopicDao().deleteAll();

        db.taskDao().insertAll(data.tasks);
        db.habitDao().insertAll(data.habits);
        db.habitCompletionDao().insertAll(data.habitCompletions);
        for (HabitCachedStatsEntity e : data.habitCachedStats) db.habitCachedStatsDao().insertOrUpdate(e);
        for (FocusDailyStatEntity e : data.focusDailyStats) db.focusDao().insertOrReplaceDaily(e);
        for (FocusSessionEntity e : data.focusSessions) db.focusDao().insertSession(e);
        for (DailyStatsEntity e : data.dailyStats) db.dailyStatsDao().insertOrReplace(e);
        for (FocusTopicEntity e : data.focusTopics) db.focusTopicDao().insert(e);
        addMissingSchedules(db, data.focusSchedules);
    }

    /** Adds what is missing. Where both sides have a row, the phone's own row wins. */
    private static void mergeDatabase(MindMintRoomDatabase db, BackupData data) {
        Set<String> ids = new HashSet<>();
        for (TaskEntity t : db.taskDao().getAll()) ids.add(t.id);
        for (TaskEntity t : data.tasks) if (ids.add(t.id)) db.taskDao().insert(t);

        ids.clear();
        for (HabitEntity h : db.habitDao().getAll()) ids.add(h.id);
        for (HabitEntity h : data.habits) if (ids.add(h.id)) db.habitDao().insert(h);

        // Row ids are local counters, so the same id on two phones means nothing. Match by content.
        Set<String> seen = new HashSet<>();
        for (HabitCompletionEntity c : db.habitCompletionDao().getAll()) {
            seen.add(c.habit_id + "|" + c.completion_date_ms);
        }
        for (HabitCompletionEntity c : data.habitCompletions) {
            if (seen.add(c.habit_id + "|" + c.completion_date_ms)) {
                c.id = 0;
                db.habitCompletionDao().insert(c);
            }
        }

        for (HabitCachedStatsEntity s : data.habitCachedStats) {
            if (db.habitCachedStatsDao().getByHabitId(s.habit_id) == null) {
                db.habitCachedStatsDao().insertOrUpdate(s);
            }
        }

        seen.clear();
        for (FocusSessionEntity s : db.focusDao().getAllSessions()) seen.add(String.valueOf(s.start_time_ms));
        for (FocusSessionEntity s : data.focusSessions) {
            if (seen.add(String.valueOf(s.start_time_ms))) {
                s.id = 0;
                db.focusDao().insertSession(s);
            }
        }

        for (FocusDailyStatEntity s : data.focusDailyStats) {
            Long local = db.focusDao().getSecondsForDate(s.date);
            if (local == null || local < s.seconds) db.focusDao().insertOrReplaceDaily(s);
        }

        for (DailyStatsEntity s : data.dailyStats) {
            DailyStatsEntity local = db.dailyStatsDao().getByDate(s.date);
            if (local != null) {
                s.tasks_completed = Math.max(s.tasks_completed, local.tasks_completed);
                s.habits_completed = Math.max(s.habits_completed, local.habits_completed);
                s.total_screen_time_seconds = Math.max(s.total_screen_time_seconds, local.total_screen_time_seconds);
                s.total_scrolls = Math.max(s.total_scrolls, local.total_scrolls);
            }
            db.dailyStatsDao().insertOrReplace(s);
        }

        Set<String> names = new HashSet<>();
        for (FocusTopicEntity t : db.focusTopicDao().getAllTopicsSync()) names.add(t.name);
        for (FocusTopicEntity t : data.focusTopics) {
            if (names.add(t.name)) {
                t.id = 0;
                db.focusTopicDao().insert(t);
            }
        }

        addMissingSchedules(db, data.focusSchedules);
    }

    private static void addMissingSchedules(MindMintRoomDatabase db, List<FocusScheduleEntity> schedules) {
        Set<String> seen = new HashSet<>();
        for (FocusScheduleEntity s : db.focusScheduleDao().getAll()) seen.add(scheduleKey(s));
        for (FocusScheduleEntity s : schedules) {
            if (seen.add(scheduleKey(s))) {
                s.id = 0;
                db.focusScheduleDao().insert(s);
            }
        }
    }

    private static String scheduleKey(FocusScheduleEntity s) {
        return s.startHour + ":" + s.startMinute + "|" + s.daysOfWeek + "|" + s.isLockedIn;
    }

    /** A backup can block more apps, or block more of an app, but never less. */
    private static void strengthenBlockedApps(MindMintRoomDatabase db, List<BlockedAppEntity> apps) {
        for (BlockedAppEntity incoming : apps) {
            BlockedAppEntity local = db.blockedAppDao().getByPackageName(incoming.packageName);
            if (local == null) {
                db.blockedAppDao().insert(incoming);
            } else if (incoming.isRestricted) {
                boolean full = "full".equals(incoming.scope) || (local.isRestricted && "full".equals(local.scope));
                local.scope = full ? "full" : incoming.scope;
                local.useMod = local.useMod || incoming.useMod;
                local.isRestricted = true;
                db.blockedAppDao().update(local);
            }
        }
    }

    private static void restorePrefs(SharedPreferences prefs, JsonObject data, boolean override) {
        if (data == null) return;
        Map<String, ?> current = prefs.getAll();
        SharedPreferences.Editor editor = prefs.edit();
        if (override) {
            for (String key : current.keySet()) {
                if (!BackupPrefs.isProtected(key) && !BackupPrefs.isBlockingRule(key)) editor.remove(key);
            }
        }
        for (Map.Entry<String, JsonElement> entry : data.entrySet()) {
            String key = entry.getKey();
            if (BackupPrefs.isProtected(key)) continue;
            Object existing = current.get(key);
            Object value = BackupPrefs.resolve(key, existing, BackupPrefs.decode(key, entry.getValue(), existing));
            put(editor, key, value);
        }
        editor.commit();
    }

    private static void restoreCoins(SharedPreferences prefs, JsonObject data, boolean override) {
        if (data == null) return;
        Map<String, ?> current = prefs.getAll();
        SharedPreferences.Editor editor = prefs.edit();
        for (Map.Entry<String, JsonElement> entry : data.entrySet()) {
            Object existing = current.get(entry.getKey());
            Object value = BackupPrefs.decode(entry.getKey(), entry.getValue(), existing);
            if (!override && existing instanceof Integer && value instanceof Integer) {
                value = Math.max((Integer) existing, (Integer) value);
            }
            put(editor, entry.getKey(), value);
        }
        editor.commit();
    }

    private static void put(SharedPreferences.Editor editor, String key, Object value) {
        if (value instanceof Boolean) {
            editor.putBoolean(key, (Boolean) value);
        } else if (value instanceof Float) {
            editor.putFloat(key, (Float) value);
        } else if (value instanceof Integer) {
            editor.putInt(key, (Integer) value);
        } else if (value instanceof Long) {
            editor.putLong(key, (Long) value);
        } else if (value instanceof String) {
            editor.putString(key, (String) value);
        } else if (value instanceof Set) {
            Set<String> strings = new HashSet<>();
            for (Object item : (Set<?>) value) strings.add(String.valueOf(item));
            editor.putStringSet(key, strings);
        }
    }

    // ─── Encryption ──────────────────────────────────────────────────────────

    private static SecretKeySpec deriveKey() throws GeneralSecurityException {
        SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        PBEKeySpec spec = new PBEKeySpec(SECRET_KEY.toCharArray(),
                STATIC_SALT.getBytes(StandardCharsets.UTF_8), 65536, 256);
        return new SecretKeySpec(factory.generateSecret(spec).getEncoded(), "AES");
    }

    private static String encrypt(String plain) throws GeneralSecurityException {
        byte[] iv = new byte[GCM_IV_BYTES];
        new SecureRandom().nextBytes(iv);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(), new GCMParameterSpec(GCM_TAG_BITS, iv));
        byte[] body = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        byte[] out = new byte[iv.length + body.length];
        System.arraycopy(iv, 0, out, 0, iv.length);
        System.arraycopy(body, 0, out, iv.length, body.length);
        return V2_HEADER + Base64.encodeToString(out, Base64.NO_WRAP);
    }

    private static String decrypt(String content) throws GeneralSecurityException {
        byte[] plain;
        if (content.startsWith(V2_HEADER)) {
            byte[] raw = Base64.decode(content.substring(V2_HEADER.length()), Base64.DEFAULT);
            if (raw.length <= GCM_IV_BYTES) throw new GeneralSecurityException("Backup too short");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, deriveKey(), new GCMParameterSpec(GCM_TAG_BITS, raw, 0, GCM_IV_BYTES));
            plain = cipher.doFinal(raw, GCM_IV_BYTES, raw.length - GCM_IV_BYTES);
        } else {
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE, deriveKey(),
                    new IvParameterSpec(STATIC_IV.getBytes(StandardCharsets.UTF_8)));
            plain = cipher.doFinal(Base64.decode(content, Base64.DEFAULT));
        }
        return new String(plain, StandardCharsets.UTF_8);
    }
}
