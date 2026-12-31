/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui;


import android.graphics.Bitmap;
import android.net.Uri;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.browser.Browser;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tlgen.*;

import java.util.ArrayList;
import java.util.HashSet;

public class NewsAds {

    public static final boolean CONSTRUCTOR = false;

    public static final int DESIGN_OFF = 0, DESIGN_POST = 1, DESIGN_CARD = 2, DESIGN_BANNER = 3;
    public static final String[] DESIGN_NAMES = {"No ads", "Post", "Card", "Banner"};
    public static final String[] LABELS = {"Ad", "what's this?", "Ad · what's this?", "Sponsored"};
    public static final int BUTTON_BELOW = 0, BUTTON_PHOTO_PILL = 1, BUTTON_PHOTO_BAR = 2, BUTTON_PHOTO_ISLANDS = 3, BUTTON_NONE = 4;
    public static final String[] BUTTON_NAMES = {"Under the photo", "On the photo · pill", "On the photo · bar", "On the photo · islands", "No button"};

    private static final String DESIGN_KEY = "news_ads_design", LABEL_KEY = "news_ads_label", LABEL_BOLD_KEY = "news_ads_label_bold", LABEL_DOTS_KEY = "news_ads_label_dots", BUTTON_KEY = "news_ads_button";

    private static final int DEFAULT_POSTS_BETWEEN = 10;

    private static long nextId = 1;

    public static class Ad {
        public final long id;
        public final TLGen_SponsoredMessage message;
        public final String name, text, button, url, sponsorInfo, additionalInfo;
        public final String[] inline = null;

        public String afterKey;
        public boolean hidden;
        boolean viewed;

        Ad(TLGen_SponsoredMessage message) {
            this.id = nextId++;
            this.message = message;
            this.name = message.title != null ? message.title : "";
            this.text = message.message != null ? message.message : "";
            this.button = message.button_text != null ? message.button_text : "";
            this.url = message.url;
            this.sponsorInfo = message.sponsor_info;
            this.additionalInfo = message.additional_info;
        }

        public String displayUrl() {
            if (url == null) return "";
            String result = url;
            try {
                Uri uri = Uri.parse(url);
                if (uri.getHost() != null) result = Browser.replaceHostname(uri, Browser.IDN_toUnicode(uri.getHost()), null);
            } catch (Exception ignore) {}
            return result.replaceFirst("(?i)^https?://", "");
        }

        public String domain() {
            if (url == null) return "";
            String d = url.replaceFirst("^https?://", "");
            int slash = d.indexOf('/');
            return slash > 0 ? d.substring(0, slash) : d;
        }
    }

    public static class Queue {
        private final int account;
        private final boolean forYou;
        public final ArrayList<Ad> pending = new ArrayList<>();
        public final ArrayList<Ad> placed = new ArrayList<>();
        public int firstAfterPosts = 1, postsBetween = DEFAULT_POSTS_BETWEEN;
        private boolean loading, exhausted, spacingSet;
        private int requestId = -1;

        public Queue(int account, boolean forYou) {
            this.account = account;
            this.forYou = forYou;
        }

        public boolean isLoading() {
            return loading;
        }

        public Ad lastPlaced() {
            return placed.isEmpty() ? null : placed.get(placed.size() - 1);
        }

        public void load(int classGuid, java.util.function.BooleanSupplier admitted, Runnable onLoaded) {
            if (!admitted.getAsBoolean() || loading || exhausted || !pending.isEmpty()) return;
            loading = true;
            TLMethod_feed_getSponsoredMessages req = new TLMethod_feed_getSponsoredMessages();
            req.for_you = forYou;
            ConnectionsManager connections = ConnectionsManager.getInstance(account);
            requestId = connections.sendRequestTyped(req, AndroidUtilities::runOnUIThread, (res, error) -> {
                requestId = -1;
                loading = false;
                if (!admitted.getAsBoolean()) return;
                if (!(res instanceof TLGen_messages_SponsoredMessages_sponsoredMessages) || res.messages.isEmpty()) {
                    exhausted = true;
                    return;
                }
                MessagesController.getInstance(account).putUsers(res.users, false);
                MessagesController.getInstance(account).putChats(res.chats, false);
                int between = TLObject.hasFlag(res.flags, TLObject.FLAG_0) && res.posts_between > 0 ? res.posts_between : DEFAULT_POSTS_BETWEEN;
                postsBetween = between;
                if (!spacingSet) {
                    spacingSet = true;
                    firstAfterPosts = Math.max(1, TLObject.hasFlag(res.flags, TLObject.FLAG_3) ? res.first_after_posts : between);
                }
                for (TLGen_SponsoredMessage message : res.messages) {
                    if (message != null) pending.add(new Ad(message));
                }
                if (onLoaded != null) onLoaded.run();
            });
            if (classGuid != 0) connections.bindRequestToGuid(requestId, classGuid);
        }

        public void newSession() {
            exhausted = false;
        }

        public void clearPlacements() {
            placed.clear();
        }

        public void unplace(HashSet<String> keys) {
            int at = 0;
            for (int i = 0; i < placed.size(); i++) {
                Ad ad = placed.get(i);
                if (!keys.contains(ad.afterKey)) continue;
                placed.remove(i--);
                ad.afterKey = null;
                if (!ad.viewed && !ad.hidden) pending.add(at++, ad);
            }
        }

        public void markViewed(Ad ad) {
            if (ad == null || ad.viewed) return;
            ad.viewed = true;
            TLMethod_messages_viewSponsoredMessage req = new TLMethod_messages_viewSponsoredMessage();
            req.random_id = ad.message.random_id;
            ConnectionsManager.getInstance(account).sendRequest(req, null);
        }

        public void markClicked(Ad ad, boolean media) {
            if (ad == null) return;
            TLMethod_messages_clickSponsoredMessage req = new TLMethod_messages_clickSponsoredMessage();
            req.random_id = ad.message.random_id;
            req.media = media;
            ConnectionsManager.getInstance(account).sendRequest(req, null);
        }
    }


    public static int getDesign() {
        return DESIGN_POST;
    }

    public static void setDesign(int design) {
        MessagesController.getGlobalMainSettings().edit().putInt(DESIGN_KEY, design).apply();
    }

    public static int getLabel() {
        if (!CONSTRUCTOR) return 0;
        return MessagesController.getGlobalMainSettings().getInt(LABEL_KEY, 0);
    }

    public static void setLabel(int label) {
        MessagesController.getGlobalMainSettings().edit().putInt(LABEL_KEY, label).apply();
    }

    public static boolean isLabelBold() {
        if (!CONSTRUCTOR) return false;
        return MessagesController.getGlobalMainSettings().getBoolean(LABEL_BOLD_KEY, false);
    }

    public static void setLabelBold(boolean bold) {
        MessagesController.getGlobalMainSettings().edit().putBoolean(LABEL_BOLD_KEY, bold).apply();
    }

    public static boolean hasLabelDots() {
        if (!CONSTRUCTOR) return true;
        return MessagesController.getGlobalMainSettings().getBoolean(LABEL_DOTS_KEY, true);
    }

    public static void setLabelDots(boolean dots) {
        MessagesController.getGlobalMainSettings().edit().putBoolean(LABEL_DOTS_KEY, dots).apply();
    }

    public static int getButton() {
        if (!CONSTRUCTOR) return BUTTON_NONE;
        return MessagesController.getGlobalMainSettings().getInt(BUTTON_KEY, BUTTON_NONE);
    }

    public static void setButton(int button) {
        MessagesController.getGlobalMainSettings().edit().putInt(BUTTON_KEY, button).apply();
    }


    public static Bitmap blurred(Bitmap source) {
        if (source == null || source.isRecycled()) return null;
        int w = Math.max(1, source.getWidth() / 12), h = Math.max(1, source.getHeight() / 12);
        Bitmap result = Bitmap.createScaledBitmap(source, w, h, true).copy(Bitmap.Config.ARGB_8888, true);
        Utilities.stackBlurBitmap(result, Math.max(3, Math.min(w, h) / 10));
        return result;
    }
}
