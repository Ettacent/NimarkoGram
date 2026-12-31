/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Stories;

import static org.telegram.messenger.MessagesController.findUpdates;
import static org.telegram.messenger.MessagesController.findUpdatesAndRemove;

import android.content.Context;

import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.utils.tlutils.TlUtils;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.Vector;
import org.telegram.tgnet.tl.TL_stories;
import org.telegram.tlgen.*;

import java.util.ArrayList;

public abstract class LivePlayer implements NotificationCenter.NotificationCenterDelegate {

    public static LivePlayer recording;

    public TL_stories.StoryItem storyItem;
    public final long dialogId;
    public final int storyId;
    public final Context context;
    public final int currentAccount;
    public final TLGen_InputGroupCall inputCall;
    public final boolean isRtmpStream;
    public boolean outgoing;

    public static LivePlayer create(
        Context context,
        int currentAccount,
        TL_stories.StoryItem storyItem,
        long dialogId,
        int storyId,
        boolean isRtmpStream,
        TLGen_InputGroupCall inputCall
    ) {
        return create(context, currentAccount, storyItem, dialogId, storyId, isRtmpStream, inputCall, false, false);
    }

    public static LivePlayer create(
        Context context,
        int currentAccount,
        TL_stories.StoryItem storyItem,
        long dialogId,
        int storyId,
        boolean isRtmpStream,
        TLGen_InputGroupCall inputCall,

        boolean outgoing,
        boolean isFront
    ) {
        final LivePlayer player;
        if (isRtmpStream && !outgoing) {
            player = new RtmpLivePlayer(context, currentAccount, storyItem, dialogId, storyId, inputCall);
        } else {
            player = new RtcLivePlayer(context, currentAccount, storyItem, dialogId, storyId, isRtmpStream, inputCall, outgoing, isFront);
        }
        player.init();
        return player;
    }

    protected LivePlayer(
        Context context,
        int currentAccount,
        TL_stories.StoryItem storyItem,
        long dialogId,
        int storyId,
        boolean isRtmpStream,
        TLGen_InputGroupCall inputCall,
        boolean outgoing
    ) {
        this.context = context;
        this.currentAccount = currentAccount;
        this.inputCall = inputCall;
        this.storyItem = storyItem;
        this.dialogId = dialogId;
        this.storyId = storyId;
        this.isRtmpStream = isRtmpStream;
        this.outgoing = outgoing;

        FileLog.d("[LivePlayer] setup to call " + inputCall.id);

        NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.storyGroupCallUpdated);
    }


    public boolean isMuted() {
        return false;
    }

    public void setMuted(boolean muted) {
    }

    public void switchCamera() {
    }

    public boolean canContinueEmptyStream() {
        return false;
    }

    public void continueStreaming() {
    }

    public abstract void clearDisplay();


    protected boolean emptyStream = false;
    public void setEmptyStream(boolean isEmpty) {
        if (destroyed) return;
        if (emptyStream == isEmpty) return;
        if (outgoing && isEmpty) return;

        emptyStream = isEmpty;
        NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.liveStoryUpdated, getCallId());
    }
    public boolean isEmptyStream() {
        return !destroyed && emptyStream;
    }

    protected TLGen_GroupCall call;

    public boolean destroyed = false;
    private boolean joined;

    protected TLGen_GroupCallParticipant participant;

    protected int mySource;


    protected volatile boolean joinInFlight;

    protected abstract void init();

    protected abstract boolean isEngineFree();

    protected abstract boolean canUseJoin();

    protected abstract void onJoined(TLGen_DataJSON params, boolean isRtmpStream);

    protected void onJoinCompleted() {
    }

    protected void onJoinFailed(TLRPC.TL_error err) {
    }

    protected void joinCall(int ssrc, String json) {
        mySource = ssrc;
        joinInFlight = true;

        final TLMethod_phone_joinGroupCall req = new TLMethod_phone_joinGroupCall();
        req.muted = !outgoing;
        req.video_stopped = !outgoing;
        req.call = inputCall;
        req.params = new TLGen_DataJSON();
        req.params.data = json;
        req.join_as = new TLGen_InputPeer_inputPeerUser();
        req.join_as.user_id = AccountInstance.getInstance(currentAccount).getUserConfig().getClientUserId();
        ConnectionsManager.getInstance(currentAccount).sendRequest(req, (res, err) -> {
            joinInFlight = false;
            if (res instanceof TLGen_Updates) {
                final TLGen_Updates updates = (TLGen_Updates) res;
                MessagesController.getInstance(currentAccount).putUsers(updates.users, false);
                MessagesController.getInstance(currentAccount).putChats(updates.chats, false);
                for (TLGen_Update_updateGroupCall upd : findUpdates(updates, TLGen_Update_updateGroupCall.class)) {
                    this.call = upd.call;
                }
                final ArrayList<TLGen_Update_updateGroupCallMessage> history = findUpdatesAndRemove(updates, TLGen_Update_updateGroupCallMessage.class);
                AndroidUtilities.runOnUIThread(() -> {
                    for (TLGen_Update_updateGroupCallMessage u : history) {
                        NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.liveStoryMessageUpdate, u.call.id, u, true);
                    }
                });
                MessagesController.getInstance(currentAccount).processUpdates(updates, false);
                final boolean isRtmpStream = isEngineFree() || call != null && call.rtmp_stream;
                for (TLGen_Update_updateGroupCallParticipants upd : findUpdates(updates, TLGen_Update_updateGroupCallParticipants.class)) {
                    if (upd.call.id == getCallId() && !isRtmpStream) {
                        for (int i = 0; i < upd.participants.size(); ++i) {
                            if (DialogObject.getPeerDialogId(upd.participants.get(i).peer) == dialogId) {
                                participant = upd.participants.get(i);
                                break;
                            }
                        }
                        if (participant != null)
                            break;
                    }
                }
                TLGen_DataJSON params = null;
                for (TLGen_Update_updateGroupCallConnection upd : findUpdates(updates, TLGen_Update_updateGroupCallConnection.class)) {
                    params = upd.params;
                }

                FileLog.d("[LivePlayer] joined call " + inputCall.id);

                joined = true;

                if (destroyed || !canUseJoin()) {
                    final TLMethod_phone_leaveGroupCall leaveReq = new TLMethod_phone_leaveGroupCall();
                    leaveReq.call = inputCall;
                    leaveReq.source = ssrc;
                    ConnectionsManager.getInstance(currentAccount).sendRequest(leaveReq, (res2, err2) -> {
                        if (res2 instanceof TLGen_Updates) {
                            MessagesController.getInstance(currentAccount).processUpdates((TLGen_Updates) res2, false);
                        }
                    });
                    return;
                }

                onJoined(params, isRtmpStream);

                AndroidUtilities.runOnUIThread(() -> {
                    onJoinCompleted();
                    NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.liveStoryUpdated, call.id);
                    setPolling(true);
                });
            } else if (err != null) {
                if ("GROUPCALL_INVALID".equalsIgnoreCase(err.text)) {
                    AndroidUtilities.runOnUIThread(this::storyDeleted);
                } else {
                    onJoinFailed(err);
                }
            }
        });
    }


    private volatile boolean connected;

    public boolean isConnected() {
        return connected;
    }

    protected void setConnected(boolean connected) {
        if (this.connected == connected) return;
        this.connected = connected;
        AndroidUtilities.runOnUIThread(() -> {
            NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.liveStoryUpdated, getCallId());
        });
    }


    protected float volume = 1.0f;
    public void setVolume(float volume) {
        volume = Utilities.clamp01(volume);
        if (LiveStoryPipContent.isInPip(this))
            volume = LiveStoryPipContent.getPipVolume();
        FileLog.d("setVolume(" + volume + ")");
        if (Math.abs(volume - this.volume) < 0.01f) return;
        this.volume = volume;
        if (destroyed) return;
        applyVolume();
    }

    protected abstract void applyVolume();

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.storyGroupCallUpdated) {
            final long dialogId = (long) args[0];
            final TLGen_GroupCall call = (TLGen_GroupCall) args[1];
            if (this.dialogId == dialogId) {
                this.call = TlUtils.applyGroupCallUpdate(this.call, call);

                NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.liveStoryUpdated, call.id);
            }
        }
    }

    public void storyDeleted() {
        final TLGen_Update_updateStory upd = new TLGen_Update_updateStory();
        upd.peer = MessagesController.getInstance(currentAccount).getPeer(dialogId);
        upd.story = new TL_stories.TL_storyItemDeleted();
        upd.story.id = storyId;
        MessagesController.getInstance(currentAccount).getStoriesController().processUpdate(upd);
        destroy();
    }

    public boolean equals(TLGen_InputGroupCall call) {
        return (
            this.inputCall == call ||
            this.inputCall.id == call.id
        );
    }


    protected abstract void onDestroy();

    public void destroy() {
        if (this.destroyed) return;
        this.destroyed = true;
        setPolling(false);

        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.storyGroupCallUpdated);

        FileLog.d("[LivePlayer] destroyed");

        if (joined) {
            final TLMethod_phone_leaveGroupCall req = new TLMethod_phone_leaveGroupCall();
            req.call = inputCall;
            req.source = mySource;
            ConnectionsManager.getInstance(currentAccount).sendRequest(req, (res, err) -> {
                if (res instanceof TLGen_Updates) {
                    MessagesController.getInstance(currentAccount).processUpdates((TLGen_Updates) res, false);
                }
            });
        }

        onDestroy();

        if (recording == this) {
            recording = null;
            NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.liveStoryUpdated, getCallId());
        }
    }

    public int getWatchersCount() {
        return Math.max(1, call == null ? 0 : call.participants_count);
    }

    public boolean areMessagesEnabled() {
        if (call == null) return true;
        return call.messages_enabled;
    }

    public long getSendPaidMessagesStars() {
        if (call == null) return 0;
        return call.send_paid_messages_stars;
    }

    protected int getCallStreamDatacenterId() {
        if (call == null)
            return Integer.MAX_VALUE;
        if ((call.flags & 16) != 0)
            return call.stream_dc_id;
        return Integer.MAX_VALUE;
    }


    protected void onNetworkClass(boolean wifi) {
    }

    protected abstract void onJoinMissing();

    protected void onJoinConfirmed() {
    }

    private boolean polling;
    private Runnable pollRunnable;
    private Runnable poll2Runnable;
    private int pollingRequestId = -1;
    private int polling2RequestId = -1;
    protected void setPolling(boolean poll) {
        if (destroyed) poll = false;
        if (this.polling == poll) return;

        this.polling = poll;

        if (!poll) {
            if (pollingRequestId != -1) {
                ConnectionsManager.getInstance(currentAccount).cancelRequest(pollingRequestId, true);
                pollingRequestId = -1;
            }
            if (polling2RequestId != -1) {
                ConnectionsManager.getInstance(currentAccount).cancelRequest(polling2RequestId, true);
                polling2RequestId = -1;
            }
            if (pollRunnable != null) {
                AndroidUtilities.cancelRunOnUIThread(pollRunnable);
                pollRunnable = null;
            }
            if (poll2Runnable != null) {
                AndroidUtilities.cancelRunOnUIThread(poll2Runnable);
                poll2Runnable = null;
            }
            return;
        }

        if (pollRunnable != null) AndroidUtilities.cancelRunOnUIThread(pollRunnable);
        AndroidUtilities.runOnUIThread(pollRunnable = () -> this.poll(), 4000);

        if (poll2Runnable != null) AndroidUtilities.cancelRunOnUIThread(poll2Runnable);
        AndroidUtilities.runOnUIThread(poll2Runnable = () -> this.poll2(), pollingGroupCallInterval());
    }

    private int pollingGroupCallInterval() {
        return isAdmin() ? 5_000 : 20_000;
    }
    private void poll2() {
        poll2Runnable = null;
        if (destroyed) return;

        final TLMethod_phone_getGroupCall req = new TLMethod_phone_getGroupCall();
        req.call = inputCall;
        ConnectionsManager.getInstance(currentAccount).sendRequest(req, (res, err) -> AndroidUtilities.runOnUIThread(() -> {
            if (destroyed) return;

            if (res instanceof TLGen_phone_GroupCall) {
                final TLGen_phone_GroupCall r = (TLGen_phone_GroupCall) res;
                MessagesController.getInstance(currentAccount).putUsers(r.users, false);
                MessagesController.getInstance(currentAccount).putChats(r.chats, false);

                call = r.call;

                NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.liveStoryUpdated, call.id);
            } else if (err != null) {
                if ("GROUPCALL_INVALID".equalsIgnoreCase(err.text)) {
                    AndroidUtilities.runOnUIThread(this::storyDeleted);
                }
            }

            if (this.polling) {
                if (poll2Runnable != null) AndroidUtilities.cancelRunOnUIThread(poll2Runnable);
                AndroidUtilities.runOnUIThread(poll2Runnable = () -> this.poll2(), pollingGroupCallInterval());
            }
        }));
    }

    private void poll() {
        pollRunnable = null;
        if (destroyed) return;

        onNetworkClass(ApplicationLoader.isConnectedToWiFi());

        final TLMethod_phone_checkGroupCall req = new TLMethod_phone_checkGroupCall();
        req.call = inputCall;
        final int source = mySource;
        req.sources.add(source);
        ConnectionsManager.getInstance(currentAccount).sendRequest(req, (res, err) -> AndroidUtilities.runOnUIThread(() -> {
            if (destroyed) return;

            if (joinInFlight || source != mySource) {
            } else if (res instanceof Vector) {
                Vector vector = (Vector) res;
                if (!vector.toIntArray().contains(mySource)) {
                    onJoinMissing();
                } else {
                    onJoinConfirmed();
                }
            } else if (res instanceof TLGen_phone_GroupCall) {
                final TLGen_phone_GroupCall r = (TLGen_phone_GroupCall) res;
                MessagesController.getInstance(currentAccount).putUsers(r.users, false);
                MessagesController.getInstance(currentAccount).putChats(r.chats, false);

                call = r.call;

                NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.liveStoryUpdated, call.id);
            } else if (err != null) {
                if ("GROUPCALL_JOIN_MISSING".equals(err.text)) {
                    FileLog.d("[LivePlayer] received GROUPCALL_JOIN_MISSING on checkGroupCall => rejoining");
                    AndroidUtilities.runOnUIThread(() -> {
                        if (!destroyed) {
                            onJoinMissing();
                        }
                    });
                } else if ("GROUPCALL_INVALID".equalsIgnoreCase(err.text)) {
                    AndroidUtilities.runOnUIThread(this::storyDeleted);
                }
            }

            if (this.polling) {
                if (pollRunnable != null) AndroidUtilities.cancelRunOnUIThread(pollRunnable);
                AndroidUtilities.runOnUIThread(pollRunnable = () -> this.poll(), 4000);
            }
        }));
    }

    public long getCallId() {
        if (call != null) {
            return call.id;
        }
        if (inputCall != null) {
            return inputCall.id;
        }
        return 0;
    }

    public boolean commentsDisabled() {
        if (call == null) return false;
        if (isAdmin()) return false;
        return !call.messages_enabled;
    }

    public boolean sendAsDisabled() {
        if (call == null) return false;
        return !call.messages_enabled;
    }

    public boolean isCreator() {
        return call != null && call.creator;
    }

    public boolean isAdmin() {
        return isAdmin(ChatObject.ACTION_MANAGE_CALLS);
    }

    public boolean isAdmin(int action) {
        if (isCreator()) return true;
        if (dialogId >= 0) {
            return UserConfig.getInstance(currentAccount).getClientUserId() == dialogId;
        } else {
            final TLGen_Chat chat = MessagesController.getInstance(currentAccount).getChat(-dialogId);
            return ChatObject.canUserDoAction(chat, action);
        }
    }

    public void end() {
        if (destroyed) return;
        final TLMethod_phone_discardGroupCall req = new TLMethod_phone_discardGroupCall();
        req.call = inputCall;
        ConnectionsManager.getInstance(currentAccount).sendRequest(req, (res, err) -> {
            if (res instanceof TLGen_Updates) {
                final TLGen_Updates updates = (TLGen_Updates) res;
                MessagesController.getInstance(currentAccount).putUsers(updates.users, false);
                MessagesController.getInstance(currentAccount).putChats(updates.chats, false);
                MessagesController.getInstance(currentAccount).processUpdates(updates, false);
            } else if (err != null) {
                if ("GROUPCALL_ALREADY_DISCARDED".equalsIgnoreCase(err.text)) {
                    AndroidUtilities.runOnUIThread(this::storyDeleted);
                }
            }
        });
        destroy();
    }

    public TLGen_Peer getDefaultSendAs() {
        if (call == null) return null;
        return call.default_send_as;
    }

    public void setDefaultSendAs(TLGen_Peer peer) {
        if (call == null) return;
        call.flags = TLObject.setFlag(call.flags, TLObject.FLAG_21, peer != null);
        call.default_send_as = peer;
    }

    public ArrayList<LiveCommentsView.Message> messages;
    public ArrayList<LiveCommentsView.TopSender> topMessages;

}
