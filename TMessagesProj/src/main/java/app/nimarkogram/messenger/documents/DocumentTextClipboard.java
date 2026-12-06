/* Modifications Copyright (C) 2026 Ettacent */
package app.nimarkogram.messenger.documents;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.net.Uri;

import androidx.core.content.FileProvider;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.utils.CustomHtml;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class DocumentTextClipboard {
    private static final int INLINE_CHARS = 64 * 1024;

    private DocumentTextClipboard() {}

    static void copy(Context context, String text, BooleanSupplier current, Consumer<Boolean> completion) {
        if (text.length() <= INLINE_CHARS) {
            if (current.getAsBoolean()) completion.accept(AndroidUtilities.addToClipboard(text));
            return;
        }

        Context app = context.getApplicationContext();
        Utilities.globalQueue.postRunnable(() -> {
            File dir = new File(app.getCacheDir(), "document_clipboard");
            File created = null;
            try {
                if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) throw new IOException("Clipboard cache unavailable");
                File[] previous = dir.listFiles();
                created = File.createTempFile("clip-", ".txt", dir);
                try (OutputStreamWriter writer = new OutputStreamWriter(new FileOutputStream(created), StandardCharsets.UTF_8)) {
                    writer.write(text);
                }
                File file = created;
                Uri uri = FileProvider.getUriForFile(app, ApplicationLoader.getApplicationId() + ".provider", file);
                AndroidUtilities.runOnUIThread(() -> {
                    boolean published = false;
                    try {
                        if (!current.getAsBoolean()) return;
                        ClipboardManager clipboard = (ClipboardManager) app.getSystemService(Context.CLIPBOARD_SERVICE);
                        clipboard.setPrimaryClip(ClipData.newUri(app.getContentResolver(), "Text", uri));
                        published = true;
                        CustomHtml.clearTelegramEntitiesClipboard();
                    } catch (RuntimeException error) {
                        FileLog.e(error);
                    } finally {
                        if (published) {
                            if (previous != null) Utilities.globalQueue.postRunnable(() -> {
                                for (File old : previous) old.delete();
                            });
                        } else {
                            Utilities.globalQueue.postRunnable(file::delete);
                        }
                    }
                    completion.accept(published);
                });
            } catch (IOException | RuntimeException error) {
                if (created != null) created.delete();
                FileLog.e(error);
                AndroidUtilities.runOnUIThread(() -> {
                    if (current.getAsBoolean()) completion.accept(false);
                });
            }
        });
    }
}
