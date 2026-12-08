package com.yazyki.app;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.util.Log;
import androidx.activity.EdgeToEdge;
import com.getcapacitor.BridgeActivity;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class MainActivity extends BridgeActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // on-device AI conversation partner: if its library cannot load, the rest of the app still works
        try { registerPlugin(TutorPlugin.class); } catch (Throwable e) { Log.e("Yazyki", "AI partner unavailable", e); }
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        showLastCrash();
    }

    private void showLastCrash() {
        File f = App.crashFile(this);
        if (!f.exists()) return;
        String text;
        try { text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); } catch (Exception e) { text = String.valueOf(e); }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
        final String report = text.length() > 6000 ? text.substring(0, 6000) : text;
        new AlertDialog.Builder(this)
                .setTitle("Приложение закрылось с ошибкой")
                .setMessage("Скопируйте текст и пришлите его в чат — так будет понятно, что исправить.\n\n" + report)
                .setPositiveButton("Скопировать", (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Ошибка Языки", report));
                })
                .setNegativeButton("Закрыть", null)
                .show();
    }
}
