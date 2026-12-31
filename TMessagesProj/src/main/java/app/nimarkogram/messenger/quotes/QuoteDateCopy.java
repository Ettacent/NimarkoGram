/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.quotes;

import org.telegram.tlgen.*;
import android.webkit.MimeTypeMap;

import org.telegram.messenger.FileLoader;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.Vector;

import java.util.List;
import java.util.Locale;

final class QuoteDateCopy {
    private QuoteDateCopy() {}

    static TLRPC.MessageMedia visualMedia(TLRPC.MessageMedia src, boolean hideDates, boolean hideLabels) {
        require(src.ttl_seconds == 0 && !src.spoiler && src.extended_media.isEmpty() && src.storyItem == null);
        if (src instanceof TLRPC.TL_messageMediaPhoto) return photoMedia(src, hideDates, hideLabels);
        if (src instanceof TLRPC.TL_messageMediaDocument) return documentMedia(src, hideDates, hideLabels);
        if (src instanceof TLRPC.TL_messageMediaWebPage && src.webpage instanceof TLGen_WebPage_webPage) {
            return webPage(src, hideDates, hideLabels);
        }
        if (src instanceof TLRPC.TL_messageMediaGeoLive) {
            require(src.geo instanceof TLGen_GeoPoint_geoPoint);
            if (!hideDates && !hideLabels) return leaf(src, TLRPC.MessageMedia::TLdeserialize);
            TLRPC.TL_messageMediaGeo pin = new TLRPC.TL_messageMediaGeo();
            pin.geo = leaf(src.geo, TLGen_GeoPoint::TLdeserialize);
            return pin;
        }
        if (src instanceof TLRPC.TL_messageMediaDice dice) {
            TLRPC.TL_messageMediaDice copy = new TLRPC.TL_messageMediaDice();
            copy.emoticon = dice.emoticon;
            copy.value = dice.value;
            if (dice.game_outcome != null) {
                copy.game_outcome = new TLGen_messages_EmojiGameOutcome();
                copy.game_outcome.seed = new byte[0];
                copy.game_outcome.stake_ton_amount = dice.game_outcome.stake_ton_amount;
                copy.game_outcome.ton_amount = dice.game_outcome.ton_amount;
                copy.flags |= TLObject.FLAG_0;
            }
            return copy;
        }
        if (src instanceof TLRPC.TL_messageMediaContact || src instanceof TLRPC.TL_messageMediaGeo
                || src instanceof TLRPC.TL_messageMediaVenue || src instanceof TLRPC.TL_messageMediaVenue_layer71) {
            return leaf(src, TLRPC.MessageMedia::TLdeserialize);
        }
        return null;
    }

    private static TLRPC.MessageMedia webPage(TLRPC.MessageMedia src, boolean hideDates, boolean hideLabels) {
        TLGen_WebPage page = src.webpage;
        TLGen_WebPage_webPage copy = new TLGen_WebPage_webPage();
        copy.id = page.id;
        copy.url = hideLabels || page.url == null ? "" : page.url;
        copy.display_url = hideLabels || page.display_url == null ? "" : page.display_url;
        if (!hideLabels) {
            copy.type = page.type;
            copy.site_name = page.site_name;
            copy.title = page.title;
            copy.description = page.description;
            copy.author = page.author;
            copy.flags = page.flags & (TLObject.FLAG_0 | TLObject.FLAG_1 | TLObject.FLAG_2 | TLObject.FLAG_3 | TLObject.FLAG_8);
        }
        if (page.photo instanceof TLRPC.TL_photo) {
            copy.photo = copyPhoto(page.photo, hideDates);
            copy.flags |= TLObject.FLAG_4;
        }
        if (page.document instanceof TLRPC.TL_document) {
            copy.document = copyDocument(page.document, hideDates, hideLabels);
            copy.flags |= TLObject.FLAG_9;
        }
        if (hideLabels && copy.photo == null && copy.document == null) return null;
        copy.has_large_media = page.has_large_media;
        copy.video_cover_photo = page.video_cover_photo;
        TLRPC.TL_messageMediaWebPage media = new TLRPC.TL_messageMediaWebPage();
        media.force_large_media = src.force_large_media;
        media.force_small_media = src.force_small_media;
        media.webpage = copy;
        return media;
    }

    private static TLRPC.MessageMedia photoMedia(TLRPC.MessageMedia src, boolean hideDates, boolean hideLabels) {
        require(src.photo instanceof TLRPC.TL_photo);
        TLRPC.TL_messageMediaPhoto media = new TLRPC.TL_messageMediaPhoto();
        media.flags = TLObject.FLAG_0 | (src.spoiler ? TLObject.FLAG_3 : 0);
        media.spoiler = src.spoiler;
        media.photo = copyPhoto(src.photo, hideDates);
        if (src.live_photo) {
            media.document = copyDocument(src.document, hideDates, hideLabels);
            media.live_photo = true;
            media.flags |= TLObject.FLAG_4;
        }
        return media;
    }

    static TLRPC.Photo copyPhoto(TLRPC.Photo photo, boolean hideDates) {
        require(photo instanceof TLRPC.TL_photo);
        TLRPC.TL_photo image = new TLRPC.TL_photo();
        image.flags = TLObject.setFlag(photo.flags, TLObject.FLAG_1, !photo.video_sizes.isEmpty());
        image.has_stickers = photo.has_stickers;
        image.id = photo.id;
        image.date = hideDates ? 0 : photo.date;
        image.access_hash = photo.access_hash;
        image.dc_id = photo.dc_id;
        image.file_reference = bytes(photo.file_reference);
        copyThumbs(photo.sizes, image.sizes, photo.id, 0);
        copyVideoThumbs(photo.video_sizes, image.video_sizes, photo.id, 0);
        return image;
    }

    private static void copyThumbs(List<TLRPC.PhotoSize> source, List<TLRPC.PhotoSize> target, long photoId, long docId) {
        for (TLRPC.PhotoSize size : source) {
            require(size != null);
            TLRPC.PhotoSize thumb = leaf(size, (s, c, e) -> TLRPC.PhotoSize.TLdeserialize(photoId, docId, 0, s, c, e));
            if (size.location != null) {
                thumb.location = copyLocation(size.location);
            }
            thumb.bytes = bytes(size.bytes);
            thumb.w = size.w;
            thumb.h = size.h;
            thumb.size = size.size;
            thumb.gradientTopColor = size.gradientTopColor;
            thumb.gradientBottomColor = size.gradientBottomColor;
            target.add(thumb);
        }
    }

    private static void copyVideoThumbs(List<TLRPC.VideoSize> source, List<TLRPC.VideoSize> target, long photoId, long docId) {
        for (TLRPC.VideoSize size : source) {
            require(size != null);
            TLRPC.VideoSize thumb = leaf(size, (s, c, e) -> TLRPC.VideoSize.TLdeserialize(photoId, docId, s, c, e));
            if (size.location != null) {
                thumb.location = copyLocation(size.location);
            }
            target.add(thumb);
        }
    }

    private static TLRPC.FileLocation copyLocation(TLRPC.FileLocation src) {
        require(!(src instanceof TLRPC.TL_fileEncryptedLocation) && src.key == null && src.iv == null);
        TLRPC.FileLocation copy = leaf(src, TLRPC.FileLocation::TLdeserialize);
        copy.dc_id = src.dc_id;
        copy.secret = src.secret;
        copy.file_reference = bytes(src.file_reference);
        return copy;
    }

    private static TLRPC.Document copyDocument(TLRPC.Document doc, boolean hideDates, boolean hideLabels) {
        require(doc instanceof TLRPC.TL_document && !(doc instanceof TLRPC.TL_documentEncrypted_old)
                && doc.key == null && doc.iv == null);
        TLRPC.TL_document file = new TLRPC.TL_document();
        file.flags = (doc.thumbs.isEmpty() ? 0 : TLObject.FLAG_0) | (doc.video_thumbs.isEmpty() ? 0 : TLObject.FLAG_1);
        file.id = doc.id;
        file.date = hideDates ? 0 : doc.date;
        file.access_hash = doc.access_hash;
        file.file_reference = bytes(doc.file_reference);
        file.mime_type = doc.mime_type == null ? "application/octet-stream" : doc.mime_type;
        file.size = doc.size;
        file.dc_id = doc.dc_id;
        file.file_name = hideLabels ? anonymousFileName(doc) : doc.file_name;
        file.file_name_fixed = hideLabels ? file.file_name : doc.file_name_fixed;
        file.localPath = doc.localPath;
        file.localThumbPath = doc.localThumbPath;
        copyThumbs(doc.thumbs, file.thumbs, 0, doc.id);
        copyVideoThumbs(doc.video_thumbs, file.video_thumbs, 0, doc.id);
        for (TLRPC.DocumentAttribute a : doc.attributes) {
            TLRPC.DocumentAttribute copy;
            if (a instanceof TLRPC.TL_documentAttributeAudio) {
                copy = new TLRPC.TL_documentAttributeAudio();
                copy.voice = a.voice;
                copy.duration = a.duration;
                copy.waveform = bytes(a.waveform);
                copy.title = a.title;
                copy.performer = a.performer;
            } else if (a instanceof TLRPC.TL_documentAttributeVideo) {
                copy = new TLRPC.TL_documentAttributeVideo();
                copy.round_message = a.round_message;
                copy.duration = a.duration;
                copy.supports_streaming = a.supports_streaming;
                copy.w = a.w;
                copy.h = a.h;
                copy.preload_prefix_size = a.preload_prefix_size;
                copy.video_start_ts = a.video_start_ts;
                copy.nosound = a.nosound;
                copy.video_codec = a.video_codec;
            } else if (a instanceof TLRPC.TL_documentAttributeCustomEmoji) {
                TLRPC.TL_documentAttributeCustomEmoji emoji = new TLRPC.TL_documentAttributeCustomEmoji();
                emoji.free = ((TLRPC.TL_documentAttributeCustomEmoji) a).free;
                emoji.text_color = ((TLRPC.TL_documentAttributeCustomEmoji) a).text_color;
                copy = emoji;
                copy.alt = a.alt;
                require(a.stickerset != null);
                copy.stickerset = leaf(a.stickerset, TLGen_InputStickerSet::TLdeserialize);
            } else if (a != null && a.getClass() == TLRPC.TL_documentAttributeSticker.class) {
                require(a.stickerset != null && ((a.flags & TLObject.FLAG_0) == 0 || a.mask_coords != null));
                copy = new TLRPC.TL_documentAttributeSticker();
                copy.alt = a.alt;
                copy.mask = a.mask;
                copy.mask_coords = leaf(a.mask_coords, TLGen_MaskCoords::TLdeserialize);
                copy.stickerset = leaf(a.stickerset, TLGen_InputStickerSet::TLdeserialize);
            } else {
                require(a instanceof TLRPC.TL_documentAttributeFilename || a instanceof TLRPC.TL_documentAttributeImageSize
                        || a instanceof TLRPC.TL_documentAttributeAnimated || a instanceof TLRPC.TL_documentAttributeHasStickers
                        || a instanceof TLRPC.TL_documentAttributeSticker_old || a instanceof TLRPC.TL_documentAttributeSticker_old2
                        || a instanceof TLRPC.TL_documentAttributeSticker_layer55);
                copy = leaf(a, TLRPC.DocumentAttribute::TLdeserialize);
            }
            copy.flags = a.flags;
            if (hideLabels) {
                if (copy instanceof TLRPC.TL_documentAttributeFilename) copy.file_name = file.file_name;
                if (copy instanceof TLRPC.TL_documentAttributeAudio) {
                    copy.title = copy.performer = null;
                    copy.flags &= ~(TLObject.FLAG_0 | TLObject.FLAG_1);
                }
                if (copy instanceof TLRPC.TL_documentAttributeSticker || copy instanceof TLRPC.TL_documentAttributeCustomEmoji) {
                    copy.alt = "";
                }
            }
            file.attributes.add(copy);
        }
        return file;
    }

    private static String anonymousFileName(TLRPC.Document doc) {
        String name = FileLoader.getDocumentFileName(doc);
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
        MimeTypeMap types = MimeTypeMap.getSingleton();
        if (!types.hasExtension(ext) && !"tgs".equals(ext) && !"tgv".equals(ext)) {
            ext = doc.mime_type == null ? null : types.getExtensionFromMimeType(doc.mime_type);
        }
        return ext == null || ext.isEmpty() ? "file" : "file." + ext;
    }

    private static TLRPC.MessageMedia documentMedia(TLRPC.MessageMedia src, boolean hideDates, boolean hideLabels) {
        TLRPC.TL_messageMediaDocument media = new TLRPC.TL_messageMediaDocument();
        media.document = copyDocument(src.document, hideDates, hideLabels);
        if (src.video_cover instanceof TLRPC.TL_photo) {
            try {
                media.video_cover = copyPhoto(src.video_cover, hideDates);
            } catch (RuntimeException invalidCover) {
            }
        }
        if (src.alt_documents != null) {
            for (TLRPC.Document alternate : src.alt_documents) {
                try {
                    media.alt_documents.add(copyDocument(alternate, hideDates, hideLabels));
                } catch (RuntimeException invalidAlternate) {
                }
            }
        }
        media.attachPath = src.attachPath;
        media.flags = TLObject.FLAG_0 | (media.alt_documents.isEmpty() ? 0 : TLObject.FLAG_5)
                | (media.video_cover == null ? 0 : TLObject.FLAG_9) | (src.flags & TLObject.FLAG_10);
        media.nopremium = src.nopremium;
        media.spoiler = src.spoiler;
        media.video = src.video;
        media.round = src.round;
        media.voice = src.voice;
        media.live_photo = src.live_photo;
        media.video_timestamp = src.video_timestamp;
        return media;
    }

    static TLGen_MessageReactions_messageReactions reactions(TLGen_MessageReactions src, boolean anonymous, boolean hideDates) {
        TLGen_MessageReactions_messageReactions copy = new TLGen_MessageReactions_messageReactions();
        copy.flags = src.flags;
        copy.min = src.min;
        copy.can_see_list = !anonymous && src.can_see_list;
        copy.reactions_as_tags = !anonymous && src.reactions_as_tags;
        for (TLRPC.ReactionCount count : src.results) {
            require(count != null && count.reaction != null);
            TLRPC.TL_reactionCount item = new TLRPC.TL_reactionCount();
            item.flags = count.flags;
            item.count = count.count;
            item.chosen = count.chosen;
            item.chosen_order = count.chosen_order;
            item.reaction = leaf(count.reaction, TLRPC.Reaction::TLdeserialize);
            copy.results.add(item);
        }
        if (anonymous) {
            copy.flags &= ~(TLObject.FLAG_1 | TLObject.FLAG_2 | TLObject.FLAG_3 | TLObject.FLAG_4);
            return copy;
        }
        for (TLGen_MessagePeerReaction recent : src.recent_reactions) {
            require(recent != null && recent.peer_id != null && recent.reaction != null);
            TLGen_MessagePeerReaction_messagePeerReaction item = new TLGen_MessagePeerReaction_messagePeerReaction();
            item.flags = recent.flags;
            item.big = recent.big;
            item.date = hideDates ? 0 : recent.date;
            item.unread = recent.unread;
            item.peer_id = peer(recent.peer_id);
            item.reaction = leaf(recent.reaction, TLRPC.Reaction::TLdeserialize);
            copy.recent_reactions.add(item);
        }
        for (TLGen_MessageReactor reactor : src.top_reactors) {
            require(reactor != null);
            TLGen_MessageReactor_messageReactor item = new TLGen_MessageReactor_messageReactor();
            item.flags = reactor.flags;
            item.top = reactor.top;
            item.my = reactor.my;
            item.anonymous = reactor.anonymous;
            item.count = reactor.count;
            item.peer_id = peer(reactor.peer_id);
            copy.top_reactors.add(item);
        }
        return copy;
    }

    static TLGen_Peer peer(TLGen_Peer src) {
        if (src instanceof TLGen_Peer_peerUser) {
            TLGen_Peer copy = new TLGen_Peer_peerUser();
            copy.user_id = src.user_id;
            return copy;
        }
        if (src instanceof TLGen_Peer_peerChat) {
            TLGen_Peer copy = new TLGen_Peer_peerChat();
            copy.chat_id = src.chat_id;
            return copy;
        }
        if (src instanceof TLGen_Peer_peerChannel) {
            TLGen_Peer copy = new TLGen_Peer_peerChannel();
            copy.channel_id = src.channel_id;
            return copy;
        }
        return null;
    }

    private static byte[] bytes(byte[] src) {
        return src == null ? null : src.clone();
    }

    static <T extends TLObject> T leaf(T src, Vector.TLDeserializer<T> read) {
        if (src == null) return null;
        SerializedData output = new SerializedData();
        src.serializeToStream(output);
        require(output.length() >= 4);
        SerializedData input = new SerializedData(output.toByteArray());
        T copy = read.deserialize(input, input.readInt32(true), true);
        require(copy != null && input.remaining() == 0);
        SerializedData size = new SerializedData(true);
        copy.serializeToStream(size);
        require(size.length() == output.length());
        return copy;
    }

    private static void require(boolean supported) {
        if (!supported) throw new IllegalArgumentException("Unsupported native quote payload");
    }
}
