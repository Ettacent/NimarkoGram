// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import org.telegram.tlgen.*;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessageObject;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

public final class ScopedPostRequests {
    private record Source(int account, long dialog, int rowId, int realId, MessageObject row) {}
    private static final Source INVALID = new Source(-1, 0, 0, 0, null);
    private static final Map<TLObject, Source> sources = Collections.synchronizedMap(new WeakHashMap<>());

    private ScopedPostRequests() {}

    public static boolean isBound(TLObject request) {
        return sources.containsKey(request);
    }

    public static <T extends TLObject> T bind(int account, T request, MessageObject row) {
        Source source = TimelinePosts.isCurrentPost(account, row)
                ? new Source(account, row.getDialogId(), row.getId(), row.getRealId(), row) : INVALID;
        sources.put(request, source);
        return request;
    }

    public static TLObject normalize(int account, TLObject request) {
        Source source = sources.get(request);
        if (source == null) return request;
        if (source.account != account) return null;
        TimelineController controller = TimelineController.peekInstance(account);
        if (controller == null || !TimelineSourceConfig.getInstance(account).currentSession()
                || controller.resolveRealDialogId(source.rowId) != source.dialog
                || controller.resolveRealMessageId(source.dialog, source.rowId) != source.realId) return null;
        if (!TimelinePosts.isCurrentPost(account, source.row)) return null;
        return apply(request, source);
    }

    private static TLObject apply(TLObject request, Source source) {
        if (request instanceof TLMethod_channels_exportMessageLink link) {
            if (link.channel == null || link.channel.channel_id != -source.dialog || !matches(link.id, source)) return null;
            link.id = source.realId;
        } else if (request instanceof TLMethod_messages_sendReaction reaction) {
            if (!matches(reaction.peer, reaction.msg_id, source)) return null;
            reaction.msg_id = source.realId;
        } else if (request instanceof TLMethod_messages_sendVote vote) {
            if (!matches(vote.peer, vote.msg_id, source)) return null;
            vote.msg_id = source.realId;
        } else if (request instanceof TLMethod_messages_transcribeAudio audio) {
            if (!matches(audio.peer, audio.msg_id, source)) return null;
            audio.msg_id = source.realId;
        } else {
            return null;
        }
        return request;
    }

    private static boolean matches(TLGen_InputPeer peer, int id, Source source) {
        return peer != null && DialogObject.getPeerDialogId(peer) == source.dialog && matches(id, source);
    }

    private static boolean matches(int id, Source source) {
        return id == source.rowId || id == source.realId;
    }
}
