package com.yazyki.app;

import android.os.StatFs;
import android.view.WindowManager;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.google.ai.edge.litertlm.Backend;
import com.google.ai.edge.litertlm.Content;
import com.google.ai.edge.litertlm.Contents;
import com.google.ai.edge.litertlm.Conversation;
import com.google.ai.edge.litertlm.ConversationConfig;
import com.google.ai.edge.litertlm.Engine;
import com.google.ai.edge.litertlm.EngineConfig;
import com.google.ai.edge.litertlm.Message;
import com.google.ai.edge.litertlm.MessageCallback;
import com.google.ai.edge.litertlm.Role;
import com.google.ai.edge.litertlm.SamplerConfig;
import com.google.ai.edge.litertlm.ThinkingConfig;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * On-device AI conversation partner (LiteRT-LM + Qwen3.5-4B, Apache-2.0).
 * The model is downloaded once from Hugging Face into the app's private storage and runs offline on the CPU.
 */
@CapacitorPlugin(name = "Tutor")
public class TutorPlugin extends Plugin {
    // pinned to one revision of the file that was tested
    static final String MODEL_URL = "https://huggingface.co/litert-community/Qwen3.5-4B/resolve/fbb2224ddec0ae5e4c834547c2e2fc326736477a/Qwen3.5-4B_mixed_int4.litertlm";
    static final String MODEL_FILE = "Qwen3.5-4B_mixed_int4.litertlm";
    static final long MODEL_SIZE = 2754166784L;

    private final ExecutorService engineExec = Executors.newSingleThreadExecutor();
    private final ExecutorService downloadExec = Executors.newSingleThreadExecutor();
    private volatile boolean downloading = false;
    private volatile boolean cancelDownload = false;
    private volatile Engine engine;
    private volatile Conversation running;

    private File modelFile() { return new File(new File(getContext().getFilesDir(), "models"), MODEL_FILE); }
    private File partFile() { return new File(modelFile().getPath() + ".part"); }
    private boolean modelReady() { File f = modelFile(); return f.exists() && f.length() == MODEL_SIZE; }

    private void keepScreenOn(boolean on) {
        if (getActivity() == null) return;
        getActivity().runOnUiThread(() -> {
            if (on) getActivity().getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else getActivity().getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        });
    }

    @PluginMethod
    public void status(PluginCall call) {
        JSObject r = new JSObject();
        r.put("downloaded", modelReady());
        r.put("partial", partFile().exists() ? partFile().length() : 0);
        r.put("total", MODEL_SIZE);
        r.put("downloading", downloading);
        r.put("loaded", engine != null);
        r.put("freeBytes", new StatFs(getContext().getFilesDir().getPath()).getAvailableBytes());
        call.resolve(r);
    }

    @PluginMethod
    public void download(PluginCall call) {
        if (modelReady()) { call.resolve(); return; }
        if (downloading) { call.resolve(); return; }
        downloading = true;
        cancelDownload = false;
        keepScreenOn(true);
        call.resolve();
        downloadExec.submit(this::runDownload);
    }

    private void runDownload() {
        File part = partFile();
        try {
            //noinspection ResultOfMethodCallIgnored
            part.getParentFile().mkdirs();
            long have = part.exists() ? part.length() : 0;
            HttpURLConnection c = (HttpURLConnection) new URL(MODEL_URL).openConnection();
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(20000);
            c.setReadTimeout(60000);
            if (have > 0) c.setRequestProperty("Range", "bytes=" + have + "-");
            int code = c.getResponseCode();
            if (code == 200) have = 0; // server ignored the range: start over
            else if (code != 206) throw new IOException("HTTP " + code);
            try (InputStream in = new BufferedInputStream(c.getInputStream(), 1 << 16);
                 FileOutputStream out = new FileOutputStream(part, have > 0)) {
                byte[] buf = new byte[1 << 16];
                long got = have, last = 0;
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (cancelDownload) throw new IOException("cancelled");
                    out.write(buf, 0, n);
                    got += n;
                    long now = System.currentTimeMillis();
                    if (now - last > 400) {
                        last = now;
                        JSObject e = new JSObject();
                        e.put("received", got);
                        e.put("total", MODEL_SIZE);
                        notifyListeners("downloadProgress", e);
                    }
                }
            }
            if (part.length() != MODEL_SIZE) throw new IOException("incomplete file: " + part.length() + " of " + MODEL_SIZE);
            if (!part.renameTo(modelFile())) throw new IOException("could not save the model file");
            notifyListeners("downloadDone", new JSObject());
        } catch (Exception ex) {
            JSObject e = new JSObject();
            e.put("error", String.valueOf(ex.getMessage()));
            e.put("cancelled", cancelDownload);
            notifyListeners("downloadError", e);
        } finally {
            downloading = false;
            keepScreenOn(false);
        }
    }

    @PluginMethod
    public void cancelDownload(PluginCall call) { cancelDownload = true; call.resolve(); }

    @PluginMethod
    public void deleteModel(PluginCall call) {
        cancelDownload = true;
        engineExec.submit(() -> {
            if (engine != null) { try { engine.close(); } catch (Exception ignored) { } engine = null; }
            //noinspection ResultOfMethodCallIgnored
            modelFile().delete();
            //noinspection ResultOfMethodCallIgnored
            partFile().delete();
            call.resolve();
        });
    }

    @PluginMethod
    public void load(PluginCall call) {
        if (!modelReady()) { call.reject("model not downloaded"); return; }
        engineExec.submit(() -> {
            try {
                if (engine == null) {
                    long t = System.currentTimeMillis();
                    Engine e = new Engine(new EngineConfig(modelFile().getPath(), new Backend.CPU()));
                    e.initialize();
                    engine = e;
                    JSObject r = new JSObject();
                    r.put("ms", System.currentTimeMillis() - t);
                    call.resolve(r);
                } else call.resolve(new JSObject());
            } catch (Throwable ex) {
                call.reject("load failed: " + ex.getMessage());
            }
        });
    }

    /**
     * One answer. Each call builds a short-lived conversation from: system text, example/history messages, and the new prompt.
     * Options: system, messages [{role:'user'|'model', text}], prompt, temperature, topK, stream (bool), id (for partial events).
     */
    @PluginMethod
    public void generate(PluginCall call) {
        if (engine == null) { call.reject("not loaded"); return; }
        final String system = call.getString("system", "");
        final String prompt = call.getString("prompt", "");
        final double temperature = call.getDouble("temperature", 0.7);
        final int topK = call.getInt("topK", 40);
        final boolean stream = Boolean.TRUE.equals(call.getBoolean("stream", false));
        final String id = call.getString("id", "");
        final List<Message> history = new ArrayList<>();
        try {
            JSArray arr = call.getArray("messages", new JSArray());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject m = arr.getJSONObject(i);
                Role role = "model".equals(m.optString("role")) ? Role.MODEL : Role.USER;
                history.add(new Message(role, Contents.Companion.of(m.optString("text")), Collections.emptyList(), Collections.emptyMap()));
            }
        } catch (Exception ex) { call.reject("bad messages: " + ex.getMessage()); return; }
        engineExec.submit(() -> {
            Conversation conv = null;
            try {
                conv = engine.createConversation(new ConversationConfig(Contents.Companion.of(system), history, Collections.emptyList(),
                        new SamplerConfig(topK, 0.9, temperature, 0), false));
                running = conv;
                ThinkingConfig noThinking = new ThinkingConfig(false);
                String text;
                if (stream) {
                    final StringBuilder sb = new StringBuilder();
                    final Throwable[] err = {null};
                    final CountDownLatch done = new CountDownLatch(1);
                    conv.sendMessageAsync(prompt, new MessageCallback() {
                        @Override public void onMessage(Message m) {
                            sb.append(textOf(m));
                            JSObject e = new JSObject();
                            e.put("id", id);
                            e.put("text", sb.toString());
                            notifyListeners("partial", e);
                        }
                        @Override public void onDone() { done.countDown(); }
                        @Override public void onError(Throwable t) { err[0] = t; done.countDown(); }
                    }, Collections.emptyMap(), null, null, null, null, noThinking, null, null);
                    if (!done.await(5, TimeUnit.MINUTES)) { conv.cancelProcess(); throw new IOException("timeout"); }
                    if (err[0] != null) throw err[0];
                    text = sb.toString();
                } else {
                    text = textOf(conv.sendMessage(prompt, Collections.emptyMap(), null, null, null, null, noThinking, null, null));
                }
                JSObject r = new JSObject();
                r.put("text", text.trim());
                call.resolve(r);
            } catch (Throwable ex) {
                call.reject("generate failed: " + ex.getMessage());
            } finally {
                running = null;
                if (conv != null) { try { conv.close(); } catch (Exception ignored) { } }
            }
        });
    }

    @PluginMethod
    public void stop(PluginCall call) {
        Conversation c = running;
        if (c != null) { try { c.cancelProcess(); } catch (Exception ignored) { } }
        call.resolve();
    }

    private static String textOf(Message m) {
        StringBuilder sb = new StringBuilder();
        for (Content c : m.getContents().getContents()) if (c instanceof Content.Text) sb.append(((Content.Text) c).getText());
        return sb.toString();
    }

    @Override
    protected void handleOnDestroy() {
        if (engine != null) { try { engine.close(); } catch (Exception ignored) { } engine = null; }
        engineExec.shutdownNow();
        downloadExec.shutdownNow();
    }
}
