package com.angelfirela.brawlermaker.game;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Process;
import android.provider.MediaStore;
import android.widget.Toast;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Goes into every game Brawler Maker builds. When the game crashed last time, this saves what Android logged
 * about it as a text file in Downloads. It's a provider because Android starts those before the game's own code,
 * so it still works when the game crashes right away. A game can only read its own part of the log.
 */
public final class CrashLog extends ContentProvider {
    private static final int MAX_LINES = 2500;
    private volatile String saved;

    @Override
    public boolean onCreate() {
        try {
            Thread worker = new Thread(new Runnable() {
                @Override public void run() {
                    try { saved = check(getContext()); } catch (Throwable ignored) { }
                }
            }, "CrashLog");
            worker.start();
            // Wait a little, because the game may be about to crash again. It must never be held up for long.
            worker.join(2000);
            if (saved != null) Toast.makeText(getContext(), "The game crashed last time. Saved a log: " + saved, Toast.LENGTH_LONG).show();
        } catch (Throwable ignored) {
            // The game matters more than its log.
        }
        return true;
    }

    /** Saves the last crash unless that was done before. Returns where, or null when there's nothing new. */
    private static String check(Context context) throws Exception {
        List<String> log = readLog();
        String crash = null;
        for (String line : log) if (line.contains("Fatal signal") || line.contains("FATAL EXCEPTION")) crash = line;
        String[] exits = Build.VERSION.SDK_INT >= 30 ? Exits.read(context) : new String[] {null, ""};
        String key = exits[0] != null ? exits[0] : Build.VERSION.SDK_INT >= 30 ? null : crash;
        if (key == null) return null;
        SharedPreferences known = context.getSharedPreferences("brawler_maker_crash_log", Context.MODE_PRIVATE);
        if (key.equals(known.getString("last", null))) return null;

        StringBuilder text = new StringBuilder("Crash log of a game made with AngelFire's Brawler Maker\n\n");
        text.append("Game: ").append(context.getPackageName()).append(' ')
            .append(context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName).append('\n');
        text.append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        text.append("Android: ").append(Build.VERSION.RELEASE).append(" (").append(Build.VERSION.SDK_INT).append(")\n");
        text.append("Processor: ").append(Arrays.toString(Build.SUPPORTED_ABIS)).append('\n');
        text.append("\nHow the game stopped, newest first:\n").append(exits[1].isEmpty() ? "This Android version doesn't tell.\n" : exits[1]);
        text.append("\nAndroid's log:\n");
        for (String line : log) text.append(line).append('\n');

        String name = "BrawlStars-crash-" + new SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.US).format(new Date()) + ".txt";
        String place = save(context, name, text.toString().getBytes("UTF-8"));
        known.edit().putString("last", key).commit();
        return place;
    }

    /** What Android logged for this game, without this run. */
    private static List<String> readLog() throws Exception {
        java.lang.Process logcat = new ProcessBuilder("logcat", "-d", "-v", "threadtime", "-b", "main,system,crash").redirectErrorStream(true).start();
        ArrayList<String> lines = new ArrayList<String>();
        String own = String.valueOf(Process.myPid());
        BufferedReader reader = new BufferedReader(new InputStreamReader(logcat.getInputStream(), "UTF-8"));
        try {
            for (String line; (line = reader.readLine()) != null; ) {
                String[] parts = line.trim().split("\\s+", 4);
                if (parts.length < 4 || !parts[2].equals(own)) lines.add(line);
            }
        } finally {
            reader.close();
        }
        return lines.size() <= MAX_LINES ? lines : lines.subList(lines.size() - MAX_LINES, lines.size());
    }

    private static String save(Context context, String name, byte[] bytes) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                return Downloads.save(context, name, bytes);
            } catch (Exception ignored) {
                // Some phones refuse this. The game's own folder always works.
            }
        }
        try {
            File shared = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            shared.mkdirs();
            write(new File(shared, name), bytes);
            return "Downloads/" + name;
        } catch (Exception ignored) {
            File own = new File(context.getExternalFilesDir(null), name);
            write(own, bytes);
            return own.getPath();
        }
    }

    private static void write(File file, byte[] bytes) throws Exception {
        OutputStream out = new FileOutputStream(file);
        try { out.write(bytes); } finally { out.close(); }
    }

    /** Kept apart so that older Android versions never load it. */
    private static final class Downloads {
        static String save(Context context, String name, byte[] bytes) throws Exception {
            ContentResolver resolver = context.getContentResolver();
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            values.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            OutputStream out = resolver.openOutputStream(uri);
            try { out.write(bytes); } finally { out.close(); }
            return "Downloads/" + name;
        }
    }

    /** Kept apart so that older Android versions never load it. */
    private static final class Exits {
        /** What identifies the last run if that crashed, or null, and a line about each of the last few runs. */
        static String[] read(Context context) {
            ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            StringBuilder text = new StringBuilder();
            String last = null;
            boolean first = true;
            for (ApplicationExitInfo exit : manager.getHistoricalProcessExitReasons(null, 0, 5)) {
                String report = null;
                if (first && isCrash(exit)) {
                    last = exit.getTimestamp() + " " + exit.getPid();
                    report = report(exit);
                }
                first = false;
                text.append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(exit.getTimestamp())))
                    .append("  ").append(name(exit.getReason())).append(", status ").append(exit.getStatus());
                if (exit.getRss() > 0) text.append(", memory ").append(exit.getRss() / 1024).append(" MB");
                if (exit.getDescription() != null) text.append(", ").append(exit.getDescription());
                text.append('\n');
                if (report != null) text.append(report);
            }
            return new String[] {last, text.toString()};
        }

        /** Android's own report of a crash. Unlike its log, this isn't lost when the phone is busy. */
        private static String report(ApplicationExitInfo exit) {
            try {
                InputStream in = exit.getTraceInputStream();
                if (in == null) return null;
                ByteArrayOutputStream all = new ByteArrayOutputStream();
                byte[] buffer = new byte[1 << 14];
                try {
                    for (int read; (read = in.read(buffer)) > 0 && all.size() < 4 << 20; ) all.write(buffer, 0, read);
                } finally {
                    in.close();
                }
                if (exit.getReason() == ApplicationExitInfo.REASON_CRASH_NATIVE) return new Tombstone(all.toByteArray()).text();
                String text = all.toString("UTF-8");
                return text.substring(0, Math.min(text.length(), 60000)) + "\n";
            } catch (Throwable ignored) {
                return null;
            }
        }

        private static boolean isCrash(ApplicationExitInfo exit) {
            switch (exit.getReason()) {
                case ApplicationExitInfo.REASON_CRASH:
                case ApplicationExitInfo.REASON_CRASH_NATIVE:
                case ApplicationExitInfo.REASON_ANR:
                case ApplicationExitInfo.REASON_INITIALIZATION_FAILURE:
                case ApplicationExitInfo.REASON_DEPENDENCY_DIED: return true;
                case ApplicationExitInfo.REASON_EXIT_SELF: return exit.getStatus() != 0;
                // 9 is how Android stops games it no longer needs, which isn't a crash.
                case ApplicationExitInfo.REASON_SIGNALED: return exit.getStatus() != 9;
                default: return false;
            }
        }

        private static String name(int reason) {
            switch (reason) {
                case ApplicationExitInfo.REASON_CRASH: return "crashed (Java)";
                case ApplicationExitInfo.REASON_CRASH_NATIVE: return "crashed (native)";
                case ApplicationExitInfo.REASON_ANR: return "stopped responding";
                case ApplicationExitInfo.REASON_LOW_MEMORY: return "stopped, the phone was out of memory";
                case ApplicationExitInfo.REASON_EXIT_SELF: return "closed itself";
                case ApplicationExitInfo.REASON_SIGNALED: return "stopped by a signal";
                case ApplicationExitInfo.REASON_INITIALIZATION_FAILURE: return "couldn't start";
                case ApplicationExitInfo.REASON_USER_REQUESTED: return "closed by the user";
                default: return "reason " + reason;
            }
        }
    }

    /** Reads the few useful parts of the protobuf Android 12 and newer describe native crashes with. */
    private static final class Tombstone {
        private final byte[] data;
        private int at;
        private final int end;
        private long number; // Of the field that was just read
        private int from;
        private int to;

        Tombstone(byte[] data) { this(data, 0, data.length); }

        private Tombstone(byte[] data, int at, int end) { this.data = data; this.at = at; this.end = end; }

        String text() throws Exception {
            StringBuilder text = new StringBuilder();
            long crashed = -1;
            for (int field; (field = next()) != 0; ) {
                if (field == 6) crashed = number;
                else if (field == 10) signal(inside(), text);
                else if (field == 14) text.append("    message: ").append(string()).append('\n');
                else if (field == 16) {
                    Tombstone entry = inside();
                    long id = -1;
                    for (int part; (part = entry.next()) != 0; ) {
                        if (part == 1) id = entry.number;
                        else if (part == 2 && id == crashed) thread(entry.inside(), text);
                    }
                }
            }
            return text.toString();
        }

        private static void signal(Tombstone in, StringBuilder text) throws Exception {
            text.append("    signal:");
            for (int field; (field = in.next()) != 0; ) {
                if (field == 2 || field == 4) text.append(' ').append(in.string());
                else if (field == 9) text.append(" at 0x").append(Long.toHexString(in.number));
            }
            text.append('\n');
        }

        private static void thread(Tombstone in, StringBuilder text) throws Exception {
            int frame = 0;
            for (int field; (field = in.next()) != 0; ) {
                if (field == 2) text.append("    thread: ").append(in.string()).append('\n');
                else if (field == 4) {
                    Tombstone part = in.inside();
                    String file = "", function = "";
                    long place = 0;
                    for (int piece; (piece = part.next()) != 0; ) {
                        if (piece == 1) place = part.number;
                        else if (piece == 4) function = part.string();
                        else if (piece == 6) file = part.string();
                    }
                    text.append("    #").append(frame++).append(" 0x").append(Long.toHexString(place)).append(' ')
                        .append(file.substring(file.lastIndexOf('/') + 1)).append(' ').append(function).append('\n');
                }
            }
        }

        /** Moves to the next field and returns which one it is, or 0 at the end. */
        private int next() {
            if (at >= end) return 0;
            long tag = varint();
            switch ((int) (tag & 7)) {
                case 0: number = varint(); break;
                case 1: at += 8; break;
                case 5: at += 4; break;
                case 2:
                    int size = (int) varint();
                    from = at;
                    at = to = from + size;
                    break;
                default: throw new IllegalStateException();
            }
            return (int) (tag >>> 3);
        }

        private long varint() {
            long value = 0;
            for (int shift = 0; ; shift += 7) {
                byte part = data[at++];
                value |= (long) (part & 0x7F) << shift;
                if (part >= 0) return value;
            }
        }

        private Tombstone inside() { return new Tombstone(data, from, to); }
        private String string() throws Exception { return new String(data, from, to - from, "UTF-8"); }
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] args) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { return 0; }
}
