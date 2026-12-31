// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * Logcat (tag NordJar) and a file for "adb pull /sdcard/Android/data/net.ihuprobe.stream/files/".
 * nordjar.log is this run, nordjar-previous.log the one before; both together at most 512 kB.
 * Never give it a token or anything of the screen. IP addresses are cut to the last byte here.
 */
final class Journal {
    private static final int LIMIT = 256 * 1024;
    private static final Pattern IPV4 = Pattern.compile("\\b(?:\\d{1,3}\\.){3}(\\d{1,3})\\b");
    private static final Pattern IPV6 = Pattern.compile("(?i)\\b(?:[0-9a-f]{0,4}:){3,7}[0-9a-f]{0,4}\\b|[0-9a-f]{1,4}::[0-9a-f:]*");
    private static final ExecutorService writer = Executors.newSingleThreadExecutor();
    private static File file;
    private static String head = "";

    /** A new run: the file of the last one is kept. */
    static synchronized void start(Context context) {
        File dir = context.getExternalFilesDir(null);
        if (dir == null) {
            return;
        }
        File next = new File(dir, "nordjar.log");
        File previous = new File(dir, "nordjar-previous.log");
        boolean first = file == null;
        file = next;
        writer.execute(() -> {
            if (next.exists()) {
                previous.delete();
                next.renameTo(previous);
            }
        });
        head = Install.firstLine(context);
        say(head);
        if (first) {
            Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler((thread, e) -> {
                append(line("crash in " + thread.getName() + ": " + Log.getStackTraceString(e)));
                if (before != null) {
                    before.uncaughtException(thread, e);
                }
            });
        }
    }

    static void say(String text) {
        String line = line(text);
        Log.i("NordJar", line.substring(line.indexOf(' ', 11) + 1).trim());
        writer.execute(() -> append(line));
        RemoteLog.line(text);     // it adds the time itself
    }

    /** The run before and this one, for "Copy log". Call it on a background thread. */
    static synchronized String text() {
        StringBuilder all = new StringBuilder();
        File now = file;
        if (now != null) {
            for (File f : new File[] {new File(now.getParentFile(), "nordjar-previous.log"), now}) {
                try {
                    all.append(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
                } catch (java.io.IOException ignored) {
                    // not there yet
                }
            }
        }
        return all.toString();
    }

    static void error(String what, Throwable e) {
        StringBuilder text = new StringBuilder("error: ").append(what).append(": ").append(e);
        StackTraceElement[] at = e.getStackTrace();
        for (int i = 0; i < at.length && i < 4; i++) {
            text.append("\n    at ").append(at[i]);
        }
        say(text.toString());
    }

    static String hex(byte[] data) {
        StringBuilder out = new StringBuilder();
        for (byte b : data) {
            out.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        }
        return out.toString();
    }

    private static String line(String text) {
        String safe = IPV6.matcher(IPV4.matcher(text).replaceAll("x.x.x.$1")).replaceAll("(address)");
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).format(new Date()) + " " + safe + "\n";
    }

    private static void append(String line) {
        File to;
        synchronized (Journal.class) {
            to = file;
        }
        if (to == null) {
            return;
        }
        try {
            if (to.length() > LIMIT - 4096) {
                halve(to);
            }
            try (FileOutputStream out = new FileOutputStream(to, true)) {
                out.write(line.getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            Log.w("NordJar", "log file: " + e);
        }
    }

    /** Keeps the first line (who) and the newer half. */
    private static void halve(File f) throws IOException {
        byte[] tail = new byte[LIMIT / 2];
        try (RandomAccessFile in = new RandomAccessFile(f, "r")) {
            in.seek(in.length() - tail.length);
            in.readFully(tail);
        }
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(line(head + " (older lines cut)").getBytes(StandardCharsets.UTF_8));
            out.write(tail);
        }
    }
}
