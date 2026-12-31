/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.quotes;

import org.telegram.tlgen.*;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.RichQuote;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_iv;

import java.util.ArrayList;

final class QuoteRichMessage {
    private final int hidden;
    private final String overlay;
    private final StringBuilder body = new StringBuilder();
    private final TLGen_RichMessage result = new TLGen_RichMessage();
    private TLGen_RichMessage mediaSource;

    private QuoteRichMessage(int hidden, String overlay) {
        this.hidden = hidden;
        this.overlay = overlay;
    }

    static String body(TLRPC.Message owner, int hidden) {
        try {
            QuoteRichMessage projection = new QuoteRichMessage(hidden, null);
            projection.blocks(owner.rich_message.blocks, projection.result.blocks, 0);
            String rich = projection.body.toString();
            if (!QuotePrivacyText.validTextEntities(owner.message, owner.entities, true)) return "";
            String fallback = QuotePrivacyText.redactEntities(owner.message, owner.entities, (hidden & QuotePrivacy.DATES) != 0);
            if (owner.message != null && !fallback.equals(owner.message)) {
                return QuotePrivacyText.commonSafeText(fallback, rich);
            }
            return rich;
        } catch (RuntimeException malformed) {
            return "";
        }
    }

    static TLGen_RichMessage copy(MessageObject source, int hidden, String safe) {
        TLRPC.Message owner = source.messageOwner;
        if (safe.isEmpty() && (owner.message != null && !owner.message.isEmpty()
                || !QuotePrivacyText.validTextEntities(owner.message, owner.entities, true))) return null;
        QuoteRichMessage projection = new QuoteRichMessage(hidden, safe);
        if (safe.indexOf('█') < 0 && QuotePrivacyText.canProjectMedia(source)) {
            projection.mediaSource = owner.rich_message;
        }
        projection.result.rtl = owner.rich_message.rtl;
        projection.blocks(owner.rich_message.blocks, projection.result.blocks, 0);
        return projection.body.length() == safe.length() && !projection.result.blocks.isEmpty() ? projection.result : null;
    }

    static String excerpt(TLRPC.MessageReplyHeader header, int hidden) {
        try {
            QuoteRichMessage p = new QuoteRichMessage(hidden, null);
            for (TL_iv.RichText node : header.quote_rich) p.field(node, false);
            return QuotePrivacyText.commonSafeText(header.quote_text, p.body.toString());
        } catch (RuntimeException malformed) {
            return "";
        }
    }

    static byte[] snapshot(TLRPC.Message owner) {
        ArrayList<TL_iv.RichText> quote = owner.reply_to == null ? null : owner.reply_to.quote_rich;
        if (owner.rich_message == null && (quote == null || quote.isEmpty())) return null;
        try {
            QuoteRichMessage p = new QuoteRichMessage(0, null);
            SerializedData data = new SerializedData();
            data.writeBool(owner.rich_message != null);
            if (owner.rich_message != null) {
                p.blocks(owner.rich_message.blocks, p.result.blocks, 0);
                p.result.serializeToStream(data);
            }
            if (quote != null) {
                for (TL_iv.RichText node : quote) p.inline(node, false, 0).serializeToStream(data);
            }
            return data.toByteArray();
        } catch (RuntimeException malformed) {
            return new byte[0];
        }
    }

    private boolean hides(int field) {
        return (hidden & field) != 0;
    }

    private void blocks(ArrayList<TL_iv.PageBlock> blocks, ArrayList<TL_iv.PageBlock> out, int depth) {
        checkDepth(depth);
        for (TL_iv.PageBlock block : blocks) {
            TL_iv.PageBlock copy;
            if (block instanceof TL_iv.pageBlockGroup group) {
                blocks(group.blocks, out, depth + 1);
                continue;
            } else if (block instanceof TL_iv.pageBlockBlockquoteBlocks quote) {
                TL_iv.pageBlockBlockquoteBlocks q = new TL_iv.pageBlockBlockquoteBlocks();
                blocks(quote.blocks, q.blocks, depth + 1);
                q.caption = field(quote.caption, hides(QuotePrivacy.AVATARS));
                q.collapsed = quote.collapsed;
                copy = q;
            } else if (block instanceof TL_iv.pageBlockBlockquote quote) {
                TL_iv.pageBlockBlockquote q = new TL_iv.pageBlockBlockquote();
                q.text = field(quote.text, false);
                q.caption = field(quote.caption, hides(QuotePrivacy.AVATARS));
                q.collapsed = quote.collapsed;
                copy = q;
            } else if (block instanceof TL_iv.pageBlockPullquote quote) {
                TL_iv.pageBlockPullquote q = new TL_iv.pageBlockPullquote();
                q.text = field(quote.text, false);
                q.caption = field(quote.caption, hides(QuotePrivacy.AVATARS));
                copy = q;
            } else if (block instanceof TL_iv.pageBlockMath math) {
                TL_iv.textMath text = new TL_iv.textMath();
                text.source = math.source;
                TL_iv.RichText value = field(text, false);
                if (value instanceof TL_iv.textMath formula) {
                    TL_iv.pageBlockMath m = new TL_iv.pageBlockMath();
                    m.source = formula.source;
                    copy = m;
                } else {
                    copy = new TL_iv.pageBlockParagraph();
                    copy.text = value;
                }
            } else if (block instanceof TL_iv.pageBlockPhoto || block instanceof TL_iv.pageBlockVideo
                    || block instanceof TL_iv.pageBlockAudio || block instanceof TL_iv.pageBlockDocument
                    || block instanceof TL_iv.pageBlockMap) {
                addMedia(block, out);
                continue;
            } else if (block instanceof TL_iv.pageBlockCollage collage) {
                TL_iv.pageBlockCollage c = new TL_iv.pageBlockCollage();
                blocks(collage.items, c.items, depth + 1);
                c.caption = caption(collage.caption);
                addGallery(out, c, c.items);
                continue;
            } else if (block instanceof TL_iv.pageBlockSlideshow slideshow) {
                TL_iv.pageBlockSlideshow s = new TL_iv.pageBlockSlideshow();
                blocks(slideshow.items, s.items, depth + 1);
                s.caption = caption(slideshow.caption);
                addGallery(out, s, s.items);
                continue;
            } else if (block instanceof TL_iv.pageBlockCover cover) {
                ArrayList<TL_iv.PageBlock> covered = new ArrayList<>(1);
                covered.add(cover.cover);
                blocks(covered, out, depth + 1);
                continue;
            } else if (block instanceof TL_iv.pageBlockDetails details) {
                TL_iv.pageBlockDetails d = new TL_iv.pageBlockDetails();
                d.title = field(details.title, false);
                d.open = details.open;
                blocks(details.blocks, d.blocks, depth + 1);
                copy = d;
            } else if (block instanceof TL_iv.pageBlockList list) {
                copy = unorderedList(list, depth);
            } else if (block instanceof TL_iv.pageBlockOrderedList list) {
                copy = orderedList(list, depth);
            } else if (block instanceof TL_iv.pageBlockTable table) {
                copy = table(table);
            } else {
                copy = textBlock(block);
                if (copy == null) {
                    if (block != null && block.caption != null) addCaption(out, caption(block.caption));
                    continue;
                }
                copy.text = field(block.text, false);
            }
            out.add(copy);
        }
    }

    private TLGen_PageCaption caption(TLGen_PageCaption source) {
        TLGen_PageCaption copy = new TLGen_PageCaption();
        copy.text = field(source == null ? null : source.text, false);
        copy.credit = field(source == null ? null : source.credit, hides(QuotePrivacy.AVATARS));
        return copy;
    }

    private void addMedia(TL_iv.PageBlock block, ArrayList<TL_iv.PageBlock> out) {
        TLGen_PageCaption caption = caption(block.caption);
        TL_iv.PageBlock copy = null;
        if (block instanceof TL_iv.pageBlockPhoto photo && !photo.spoiler && photo(photo.photo_id)) {
            TL_iv.pageBlockPhoto p = new TL_iv.pageBlockPhoto();
            p.photo_id = photo.photo_id;
            copy = p;
        } else if (block instanceof TL_iv.pageBlockVideo video && !video.spoiler && document(video.video_id)) {
            TL_iv.pageBlockVideo v = new TL_iv.pageBlockVideo();
            v.video_id = video.video_id;
            v.loop = video.loop;
            copy = v;
        } else if (block instanceof TL_iv.pageBlockAudio audio && document(audio.audio_id)) {
            TL_iv.pageBlockAudio a = new TL_iv.pageBlockAudio();
            a.audio_id = audio.audio_id;
            copy = a;
        } else if (block instanceof TL_iv.pageBlockDocument file && document(file.document_id)) {
            TL_iv.pageBlockDocument d = new TL_iv.pageBlockDocument();
            d.document_id = file.document_id;
            copy = d;
        } else if (block instanceof TL_iv.pageBlockMap map && mediaSource != null
                && map.geo != null && !(map.geo instanceof TLGen_GeoPoint_geoPointEmpty)) {
            TL_iv.pageBlockMap m = new TL_iv.pageBlockMap();
            TLGen_GeoPoint_geoPoint point = new TLGen_GeoPoint_geoPoint();
            point.lat = map.geo.lat;
            point._long = map.geo._long;
            m.geo = point;
            m.w = map.w;
            m.h = map.h;
            m.zoom = map.zoom;
            copy = m;
        }
        if (copy == null) addCaption(out, caption);
        else {
            copy.caption = caption;
            out.add(copy);
        }
    }

    private TL_iv.pageBlockList unorderedList(TL_iv.pageBlockList list, int depth) {
        TL_iv.pageBlockList copy = new TL_iv.pageBlockList();
        for (TLGen_PageListItem item : list.items) {
            TLGen_PageListItem entry;
            if (item instanceof TLGen_PageListItem_pageListItemText text) {
                TLGen_PageListItem_pageListItemText itemCopy = new TLGen_PageListItem_pageListItemText();
                itemCopy.text = field(text.text, false);
                entry = itemCopy;
            } else if (item instanceof TLGen_PageListItem_pageListItemBlocks children) {
                TLGen_PageListItem_pageListItemBlocks itemCopy = new TLGen_PageListItem_pageListItemBlocks();
                blocks(children.blocks, itemCopy.blocks, depth + 1);
                entry = itemCopy;
            } else continue;
            entry.checkbox = item.checkbox;
            entry.checked = item.checked;
            copy.items.add(entry);
        }
        return copy;
    }

    private TL_iv.pageBlockOrderedList orderedList(TL_iv.pageBlockOrderedList list, int depth) {
        TL_iv.pageBlockOrderedList copy = new TL_iv.pageBlockOrderedList();
        copy.reversed = list.reversed;
        copy.start = list.start;
        copy.flags = list.flags & TLObject.FLAG_0;
        for (TLGen_PageListOrderedItem item : list.items) {
            TLGen_PageListOrderedItem entry;
            if (item instanceof TLGen_PageListOrderedItem_pageListOrderedItemText text) {
                TLGen_PageListOrderedItem_pageListOrderedItemText itemCopy = new TLGen_PageListOrderedItem_pageListOrderedItemText();
                itemCopy.text = field(text.text, false);
                entry = itemCopy;
            } else if (item instanceof TLGen_PageListOrderedItem_pageListOrderedItemBlocks children) {
                TLGen_PageListOrderedItem_pageListOrderedItemBlocks itemCopy = new TLGen_PageListOrderedItem_pageListOrderedItemBlocks();
                blocks(children.blocks, itemCopy.blocks, depth + 1);
                entry = itemCopy;
            } else continue;
            entry.checkbox = item.checkbox;
            entry.checked = item.checked;
            copy.items.add(entry);
        }
        return copy;
    }

    private TL_iv.pageBlockTable table(TL_iv.pageBlockTable table) {
        TL_iv.pageBlockTable copy = new TL_iv.pageBlockTable();
        copy.title = field(table.title, false);
        copy.bordered = table.bordered;
        copy.striped = table.striped;
        copy.compact = table.compact;
        for (TLGen_PageTableRow row : table.rows) {
            TLGen_PageTableRow rowCopy = new TLGen_PageTableRow();
            for (TLGen_PageTableCell cell : row.cells) {
                TLGen_PageTableCell cellCopy = new TLGen_PageTableCell();
                cellCopy.text = field(cell.text, false);
                cellCopy.flags = TLObject.FLAG_7 | cell.flags & (TLObject.FLAG_1 | TLObject.FLAG_2);
                cellCopy.colspan = cell.colspan;
                cellCopy.rowspan = cell.rowspan;
                cellCopy.header = cell.header;
                cellCopy.align_center = cell.align_center;
                cellCopy.align_right = cell.align_right;
                cellCopy.valign_middle = cell.valign_middle;
                cellCopy.valign_bottom = cell.valign_bottom;
                rowCopy.cells.add(cellCopy);
            }
            copy.rows.add(rowCopy);
        }
        return copy;
    }

    private boolean photo(long id) {
        if (overlay == null) return true;
        if (mediaSource == null) return false;
        if (AndroidUtilities.findPhoto(result.photos, id) != null) return true;
        try {
            result.photos.add(QuoteDateCopy.copyPhoto(AndroidUtilities.findPhoto(mediaSource.photos, id), hides(QuotePrivacy.DATES)));
            return true;
        } catch (RuntimeException invalidPhoto) {
            return false;
        }
    }

    private boolean document(long id) {
        if (overlay == null) return true;
        if (mediaSource == null) return false;
        if (AndroidUtilities.findDocument(result.documents, id) != null) return true;
        try {
            TLRPC.TL_messageMediaDocument media = new TLRPC.TL_messageMediaDocument();
            media.document = AndroidUtilities.findDocument(mediaSource.documents, id);
            TLRPC.MessageMedia copy = QuoteDateCopy.visualMedia(media, hides(QuotePrivacy.DATES), hides(QuotePrivacy.AVATARS));
            result.documents.add(copy.document);
            return true;
        } catch (RuntimeException invalidDocument) {
            return false;
        }
    }

    private static void addCaption(ArrayList<TL_iv.PageBlock> out, TLGen_PageCaption caption) {
        addParagraph(out, caption.text);
        addParagraph(out, caption.credit);
    }

    private static void addParagraph(ArrayList<TL_iv.PageBlock> out, TL_iv.RichText text) {
        if (RichQuote.flatText(text).isEmpty()) return;
        TL_iv.pageBlockParagraph paragraph = new TL_iv.pageBlockParagraph();
        paragraph.text = text;
        out.add(paragraph);
    }

    private static void addGallery(ArrayList<TL_iv.PageBlock> out, TL_iv.PageBlock gallery, ArrayList<TL_iv.PageBlock> items) {
        if (!items.isEmpty() && items.stream().allMatch(item -> item instanceof TL_iv.pageBlockPhoto || item instanceof TL_iv.pageBlockVideo)) {
            out.add(gallery);
        } else {
            out.addAll(items);
            addCaption(out, gallery.caption);
        }
    }

    private static TL_iv.PageBlock textBlock(TL_iv.PageBlock block) {
        if (block instanceof TL_iv.pageBlockParagraph) return new TL_iv.pageBlockParagraph();
        if (block instanceof TL_iv.pageBlockHeading1) return new TL_iv.pageBlockHeading1();
        if (block instanceof TL_iv.pageBlockHeading2) return new TL_iv.pageBlockHeading2();
        if (block instanceof TL_iv.pageBlockHeading3) return new TL_iv.pageBlockHeading3();
        if (block instanceof TL_iv.pageBlockHeading4) return new TL_iv.pageBlockHeading4();
        if (block instanceof TL_iv.pageBlockHeading5) return new TL_iv.pageBlockHeading5();
        if (block instanceof TL_iv.pageBlockHeading6) return new TL_iv.pageBlockHeading6();
        if (block instanceof TL_iv.pageBlockTitle) return new TL_iv.pageBlockTitle();
        if (block instanceof TL_iv.pageBlockSubtitle) return new TL_iv.pageBlockSubtitle();
        if (block instanceof TL_iv.pageBlockHeader) return new TL_iv.pageBlockHeader();
        if (block instanceof TL_iv.pageBlockSubheader) return new TL_iv.pageBlockSubheader();
        if (block instanceof TL_iv.pageBlockThinking) return new TL_iv.pageBlockThinking();
        if (block instanceof TL_iv.pageBlockFooter) return new TL_iv.pageBlockFooter();
        if (block instanceof TL_iv.pageBlockDivider) return new TL_iv.pageBlockDivider();
        if (block instanceof TL_iv.pageBlockPreformatted) {
            TL_iv.pageBlockPreformatted pre = new TL_iv.pageBlockPreformatted();
            pre.language = "";
            return pre;
        }
        return null;
    }

    private TL_iv.RichText field(TL_iv.RichText source, boolean conceal) {
        TL_iv.RichText node = inline(source, conceal, 0);
        String text = RichQuote.flatText(node);
        if (text.isEmpty()) return node;
        if (body.length() > 0) body.append('\n');
        int start = body.length();
        body.append(text);
        if (overlay == null) return node;
        String safe = QuotePrivacyText.commonSafeText(text, overlay.substring(start, body.length()));
        if (safe.length() != text.length()) throw new IllegalArgumentException("Rich text range changed");
        return safe.indexOf('█') < 0 ? node : plain(QuoteDisplayMessage.fixedMaskText(safe));
    }

    private TL_iv.RichText inline(TL_iv.RichText source, boolean conceal, int depth) {
        checkDepth(depth);
        if (source == null || source instanceof TL_iv.textEmpty) return new TL_iv.textEmpty();
        if (source instanceof TL_iv.textPlain p) return literal(p.text, conceal);
        if (source instanceof TL_iv.textConcat concat) {
            TL_iv.textConcat copy = new TL_iv.textConcat();
            for (TL_iv.RichText child : concat.texts) copy.texts.add(inline(child, conceal, depth + 1));
            return copy;
        }
        if (source instanceof TL_iv.textMath math) {
            if (conceal) return literal(math.source, true);
            TL_iv.textMath copy = new TL_iv.textMath();
            copy.source = math.source;
            return copy;
        }
        if (source instanceof TL_iv.textCustomEmoji emoji) {
            String alt = emoji.alt == null || emoji.alt.isEmpty() ? "😀" : emoji.alt;
            if (conceal) return literal(alt, true);
            TL_iv.textCustomEmoji copy = new TL_iv.textCustomEmoji();
            copy.alt = alt;
            copy.document_id = emoji.document_id;
            return copy;
        }
        if (source instanceof TL_iv.textDiff diff) return inline(diff.text, conceal, depth + 1);
        boolean hide = conceal || source instanceof TL_iv.textSpoiler
                || source instanceof TL_iv.textDate && hides(QuotePrivacy.DATES)
                || (source instanceof TL_iv.textMentionName || source instanceof TL_iv.textMention) && hides(QuotePrivacy.AVATARS);
        TL_iv.RichText child = inline(source.text, hide, depth + 1);
        if (hide) return child;
        TL_iv.RichText copy;
        if (source instanceof TL_iv.textBold) copy = new TL_iv.textBold();
        else if (source instanceof TL_iv.textItalic) copy = new TL_iv.textItalic();
        else if (source instanceof TL_iv.textUnderline) copy = new TL_iv.textUnderline();
        else if (source instanceof TL_iv.textStrike) copy = new TL_iv.textStrike();
        else if (source instanceof TL_iv.textFixed) copy = new TL_iv.textFixed();
        else if (source instanceof TL_iv.textSubscript) copy = new TL_iv.textSubscript();
        else if (source instanceof TL_iv.textSuperscript) copy = new TL_iv.textSuperscript();
        else if (source instanceof TL_iv.textMarked) copy = new TL_iv.textMarked();
        else if (source instanceof TL_iv.textMention) copy = new TL_iv.textMention();
        else if (source instanceof TL_iv.textMentionName mention) {
            TL_iv.textMentionName m = new TL_iv.textMentionName();
            m.user_id = mention.user_id;
            copy = m;
        } else if (source instanceof TL_iv.textDate date) {
            TL_iv.textDate d = new TL_iv.textDate();
            d.date = date.date;
            d.relative = date.relative;
            d.short_time = date.short_time;
            d.long_time = date.long_time;
            d.short_date = date.short_date;
            d.long_date = date.long_date;
            d.day_of_week = date.day_of_week;
            copy = d;
        } else return child;
        copy.text = child;
        return copy;
    }

    private static void checkDepth(int depth) {
        if (depth > 64) throw new IllegalArgumentException("Rich message nested too deeply");
    }

    private static TL_iv.textPlain literal(String text, boolean conceal) {
        if (text == null) throw new IllegalArgumentException("Missing rich text");
        if (!conceal) return plain(text);
        char[] chars = text.toCharArray();
        QuotePrivacy.redact(chars, 0, chars.length);
        return plain(new String(chars));
    }

    private static TL_iv.textPlain plain(String text) {
        TL_iv.textPlain p = new TL_iv.textPlain();
        p.text = text;
        return p;
    }
}
