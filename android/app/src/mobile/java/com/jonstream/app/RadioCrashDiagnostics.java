package com.jonstream.app;

import android.content.Context;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Mobile 7.4 only: stores Radio diagnostics locally for user-assisted crash reports.
 * No network requests, permissions, Firebase access, or external storage.
 */
public final class RadioCrashDiagnostics {
    private static final String REPORT_FILE = "jon-radio-crash-report.txt";
    private static boolean installed;

    private RadioCrashDiagnostics() {}

    public static synchronized void install(Context context) {
        if (installed) return;
        installed = true;

        final Context appContext = context.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            record(appContext, "FATAL UNCAUGHT EXCEPTION on thread "
                    + (thread == null ? "unknown" : thread.getName()), error);
            if (previous != null) {
                previous.uncaughtException(thread, error);
            } else {
                android.os.Process.killProcess(android.os.Process.myPid());
                System.exit(10);
            }
        });
    }

    public static void record(Context context, String event, Throwable error) {
        if (context == null) return;
        File file = new File(context.getFilesDir(), REPORT_FILE);
        String timestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z",
                Locale.US).format(new Date());
        synchronized (RadioCrashDiagnostics.class) {
            try (FileOutputStream stream = new FileOutputStream(file, true);
                 OutputStreamWriter output = new OutputStreamWriter(stream, "UTF-8");
                 BufferedWriter writer = new BufferedWriter(output);
                 PrintWriter printer = new PrintWriter(writer)) {
                printer.println();
                printer.println("[" + timestamp + "] " + event);
                if (error != null) error.printStackTrace(printer);
                printer.flush();
            } catch (Exception ignored) {
                // Diagnostics must never interfere with playback or app startup.
            }
        }
    }

    public static boolean hasFatalCrash(Context context) {
        String report = readReport(context);
        return report.contains("FATAL UNCAUGHT EXCEPTION");
    }

    public static String readReport(Context context) {
        if (context == null) return "";
        File file = new File(context.getFilesDir(), REPORT_FILE);
        if (!file.isFile()) return "";
        StringBuilder report = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new java.io.FileInputStream(file), "UTF-8"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                report.append(line).append('\n');
                // Keep the on-screen report bounded if a device repeatedly crashes.
                if (report.length() > 60000) {
                    report.append("\n[Report shortened at 60 KB]\n");
                    break;
                }
            }
        } catch (Exception ignored) {
            return "";
        }
        return report.toString().trim();
    }

    public static void clearReport(Context context) {
        if (context == null) return;
        try {
            new File(context.getFilesDir(), REPORT_FILE).delete();
        } catch (Exception ignored) {
        }
    }
}
