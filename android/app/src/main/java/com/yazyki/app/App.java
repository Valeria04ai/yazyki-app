package com.yazyki.app;

import android.app.Application;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;

/** Saves the stack trace of a crash, so the next start can show it to the user. */
public class App extends Application {
    static File crashFile(android.content.Context c) { return new File(c.getFilesDir(), "last_crash.txt"); }

    @Override
    public void onCreate() {
        super.onCreate();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try (PrintWriter w = new PrintWriter(new FileWriter(crashFile(this)))) {
                w.println("Языки " + BuildConfig.VERSION_NAME + ", Android " + android.os.Build.VERSION.RELEASE + ", " + android.os.Build.MODEL + ", thread " + t.getName());
                e.printStackTrace(w);
            } catch (Throwable ignored) { }
            if (prev != null) prev.uncaughtException(t, e);
        });
    }
}
