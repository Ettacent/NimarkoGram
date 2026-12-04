/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.utils.twidget;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BuildVars;
import org.telegram.tgnet.tl.TL_bots;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.Deflater;

public final class WidgetProfileDebug {
    private static final String TAG = "WidgetConformance";

    private static volatile long botId;
    private static volatile TL_bots.TL_botProfileWidget widget;
    private static volatile String testId;
    private static volatile JSONArray actions;
    private static WidgetSandboxSession watched;

    private static String read(File file) throws Exception {
        try (InputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            int n;
            while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            return out.toString("UTF-8");
        }
    }

    private WidgetProfileDebug() {
    }

    public static boolean set(Context context, String file, long bot) {
        if (!BuildVars.DEBUG_PRIVATE_VERSION) return false;
        if (bot == 0) {
            Log.e(TAG, "profile " + file + ": no bot (--el bot <id> or --es botUsername <name> of a bot the account knows)");
            return false;
        }
        try {
            File directory = new File(context.getExternalFilesDir(null), "conformance");
            String html = read(new File(directory, file));
            String kind = "profile-prestart", id = file;
            JSONArray tests = new JSONObject(read(new File(directory, "manifest.json"))).getJSONArray("tests");
            for (int i = 0; i < tests.length(); i++) {
                JSONObject test = tests.getJSONObject(i);
                if (!file.equals(test.optString("file"))) continue;
                id = test.optString("id", file);
                actions = test.optJSONArray("actions");
                JSONArray message = test.optJSONArray("message");
                if (message != null && message.length() > 0) kind = message.getJSONObject(0).optString("kind", kind);
            }
            TL_bots.TL_botProfileWidget made = new TL_bots.TL_botProfileWidget();
            made.payload = deflate(html.getBytes(StandardCharsets.UTF_8));
            made.can_query = made.background_query = "profile".equals(kind);
            widget = made;
            testId = id;
            botId = bot;
            WidgetEngine.conformance(true);
            Log.i(TAG, "profile " + id + " · " + kind + " · bot " + bot);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "profile " + file + ": " + e);
            return false;
        }
    }

    public static TL_bots.TL_botProfileWidget override(long bot) {
        return BuildVars.DEBUG_PRIVATE_VERSION && bot != 0 && bot == botId ? widget : null;
    }

    public static void watch(WidgetSandboxMessage message) {
        if (widget == null || message == null) return;
        WidgetSandboxSession session = message.session();
        if (session == null || session == watched) return;
        watched = session;
        String id = testId;
        boolean[] told = new boolean[1];
        session.setConformanceListener(json -> {
            try {
                JSONObject verdict = new JSONObject(json);
                if ("awaiting".equals(verdict.optString("status"))) {
                    taps(session, verdict);
                    return;
                }
                if (!"done".equals(verdict.optString("status")) || told[0]) return;
                told[0] = true;
                StringBuilder line = new StringBuilder("profile ").append(id).append(" · done");
                JSONObject n = verdict.optJSONObject("n");
                for (String key : new String[] {"pass", "fail", "xfail", "xpass", "skip", "pending"}) {
                    if (n != null && n.optInt(key) > 0) line.append(" · ").append(key).append(' ').append(n.optInt(key));
                }
                JSONArray checks = verdict.optJSONArray("checks");
                for (int c = 0; checks != null && c < checks.length(); c++) {
                    JSONArray check = checks.optJSONArray(c);
                    String status = check == null ? "" : check.optString(2);
                    if (status.equals("fail") || status.equals("xpass") || status.equals("pending")) {
                        line.append("\n    ").append(status).append(" · ").append(check.optString(0)).append(" · ")
                                .append(check.optString(1)).append(" · ").append(check.optString(3));
                    }
                }
                Log.i(TAG, line.toString());
            } catch (Exception e) {
                Log.e(TAG, "profile " + id + ": " + e);
            }
        });
    }

    private static void taps(WidgetSandboxSession session, JSONObject verdict) {
        JSONArray list = actions;
        JSONObject targets = verdict.optJSONObject("targets");
        if (list == null || targets == null || tapped == session) return;
        tapped = session;
        long delay = 0;
        for (int i = 0; i < list.length(); i++) {
            JSONArray rect = targets.optJSONArray(list.optJSONObject(i) == null ? "" : list.optJSONObject(i).optString("tap"));
            if (rect == null) continue;
            float x = (float) (rect.optDouble(0) + rect.optDouble(2) / 2), y = (float) (rect.optDouble(1) + rect.optDouble(3) / 2);
            AndroidUtilities.runOnUIThread(() -> session.touch(0, x, y, 0, true), delay);
            AndroidUtilities.runOnUIThread(() -> session.touch(2, x, y, 0, true), delay + 60);
            delay += 300;
        }
    }

    private static WidgetSandboxSession tapped;

    private static byte[] deflate(byte[] data) {
        Deflater deflater = new Deflater(9);
        deflater.setInput(data);
        deflater.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream(data.length / 2 + 64);
        byte[] buffer = new byte[8192];
        while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer));
        deflater.end();
        return out.toByteArray();
    }
}
