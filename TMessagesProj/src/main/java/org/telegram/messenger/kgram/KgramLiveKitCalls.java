package org.telegram.messenger.kgram;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.kgram.KgramLiveKitCallActivity;

import java.util.ArrayList;

/**
 * OpenIM-mode call entry: divert Telegram VoIP into LiveKit 1:1 rooms.
 */
public final class KgramLiveKitCalls {
    private KgramLiveKitCalls() {}

    public static boolean shouldHandleOpenImCalls() {
        return KgramServerConfig.USE_OPENIM_AUTH && KgramServerConfig.ENABLE_LIVEKIT_1V1;
    }

    public static void startOutgoing1v1(Activity activity, String peerOpenImUserId, boolean video) {
        if (activity == null) {
            return;
        }
        if (!shouldHandleOpenImCalls()) {
            toast(activity, KgramLiveKitPolicy.liveKitDisabledMessage());
            return;
        }
        Context app = activity.getApplicationContext();
        if (!KgramSession.hasSession(app)) {
            toast(activity, "请先登录后再拨打电话");
            return;
        }
        String me = KgramSession.userID(app);
        String peer = peerOpenImUserId != null ? peerOpenImUserId.trim() : "";
        if (peer.length() == 0 || peer.equals(me)) {
            toast(activity, "无法呼叫该用户");
            return;
        }
        String chatToken = KgramSession.chatToken(app);
        if (chatToken.length() == 0) {
            toast(activity, KgramLiveKitPolicy.missingChatTokenMessage());
            return;
        }
        if (Build.VERSION.SDK_INT >= 23) {
            ArrayList<String> need = new ArrayList<>();
            if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                need.add(Manifest.permission.RECORD_AUDIO);
            }
            if (video && activity.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                need.add(Manifest.permission.CAMERA);
            }
            if (!need.isEmpty()) {
                activity.requestPermissions(need.toArray(new String[0]), video ? 102 : 101);
                // Caller should re-enter after grant; still continue best-effort after toast.
                // ChatActivity onRequestPermissionsResult(101/102) will re-call VoIPHelper.startCall.
                return;
            }
        }

        final String room = KgramLiveKitPolicy.roomNameForPair(me, peer);
        final boolean videoCall = video;
        final String identity = me;
        final String peerFinal = peer;

        toast(activity, videoCall ? "正在发起视频通话…" : "正在发起语音通话…");
        OpenIMChatClient.getTokenForVideoMeetingAsync(chatToken, room, identity, rtc -> AndroidUtilities.runOnUIThread(() -> {
            if (!rtc.ok()) {
                String msg = OpenIMChatClient.friendlyMessage(
                        new OpenIMChatClient.Result(rtc.errCode, rtc.errMsg, rtc.errDlt, null, null, null, null));
                if (rtc.errCode == OpenIMChatClient.ERR_ARGS && rtc.errDlt != null && rtc.errDlt.contains("chatToken")) {
                    msg = KgramLiveKitPolicy.missingChatTokenMessage();
                }
                showError(activity, "无法获取通话凭证", msg + (rtc.errDlt.length() > 0 ? "\n" + rtc.errDlt : ""));
                return;
            }
            String url = KgramLiveKitPolicy.resolveServerUrl(rtc.serverUrl, KgramServerConfig.LIVEKIT_URL_FALLBACK);
            if (url == null || url.length() == 0) {
                showError(activity, "LiveKit 地址无效", "Chat 未返回 serverUrl，且客户端回退地址为空");
                return;
            }
            // Fire-and-forget invite so the peer can one-tap join the same room.
            sendInviteAsync(app, peerFinal, room, videoCall);
            launchCallActivity(activity, url, rtc.token, room, peerFinal, videoCall, true);
        }));
    }

    public static void startIncoming1v1(Activity activity, String peerOpenImUserId, String room, boolean video) {
        if (activity == null) {
            return;
        }
        Context app = activity.getApplicationContext();
        String me = KgramSession.userID(app);
        String chatToken = KgramSession.chatToken(app);
        if (chatToken.length() == 0) {
            toast(activity, KgramLiveKitPolicy.missingChatTokenMessage());
            return;
        }
        final String roomFinal = room;
        final boolean videoCall = video;
        final String peerFinal = peerOpenImUserId;
        OpenIMChatClient.getTokenForVideoMeetingAsync(chatToken, roomFinal, me, rtc -> AndroidUtilities.runOnUIThread(() -> {
            if (!rtc.ok()) {
                showError(activity, "无法接听", rtc.errMsg + " " + rtc.errDlt);
                return;
            }
            String url = KgramLiveKitPolicy.resolveServerUrl(rtc.serverUrl, KgramServerConfig.LIVEKIT_URL_FALLBACK);
            launchCallActivity(activity, url, rtc.token, roomFinal, peerFinal, videoCall, false);
        }));
    }

    public static void notifyGroupCallNotReady(Activity activity) {
        if (activity == null) {
            return;
        }
        try {
            new AlertDialog.Builder(activity)
                    .setTitle("群通话")
                    .setMessage(KgramLiveKitPolicy.groupCallNotReadyMessage())
                    .setPositiveButton("知道了", null)
                    .show();
        } catch (Exception e) {
            toast(activity, KgramLiveKitPolicy.groupCallNotReadyMessage());
        }
    }

    /**
     * Called from WS push path when a call invite arrives. Shows accept/decline.
     */
    public static void onInviteReceived(Context ctx, String fromUserID, String room, boolean video) {
        if (ctx == null || room == null || room.length() == 0) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> {
            Activity activity = foregroundActivity();
            if (activity == null) {
                toast(ctx, (video ? "视频" : "语音") + "通话邀请来自 " + fromUserID);
                return;
            }
            try {
                new AlertDialog.Builder(activity)
                        .setTitle(video ? "视频通话邀请" : "语音通话邀请")
                        .setMessage("来自用户 " + fromUserID + "\n房间 " + room)
                        .setPositiveButton("接听", (d, w) -> startIncoming1v1(activity, fromUserID, room, video))
                        .setNegativeButton("拒绝", null)
                        .show();
            } catch (Exception e) {
                FileLog.e(e);
                toast(activity, "收到通话邀请，请从聊天重新进入");
            }
        });
    }

    private static void sendInviteAsync(Context app, String peer, String room, boolean video) {
        try {
            String imToken = KgramSession.imToken(app);
            String nick = KgramSession.nickname(app);
            String me = KgramSession.userID(app);
            String text = KgramLiveKitPolicy.buildInviteText(room, video, me);
            OpenIMImClient.sendTextAsync(imToken, me, peer, nick, text, null, result -> {
                if (result == null || !result.ok()) {
                    FileLog.e("kgram livekit invite send failed err="
                            + (result != null ? result.errCode + " " + result.errMsg : "null"));
                }
            });
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    private static void launchCallActivity(Activity activity, String url, String token, String room,
                                           String peer, boolean video, boolean outgoing) {
        try {
            Intent i = new Intent(activity, KgramLiveKitCallActivity.class);
            i.putExtra(KgramLiveKitCallActivity.EXTRA_URL, url);
            i.putExtra(KgramLiveKitCallActivity.EXTRA_TOKEN, token);
            i.putExtra(KgramLiveKitCallActivity.EXTRA_ROOM, room);
            i.putExtra(KgramLiveKitCallActivity.EXTRA_PEER, peer != null ? peer : "");
            i.putExtra(KgramLiveKitCallActivity.EXTRA_VIDEO, video);
            i.putExtra(KgramLiveKitCallActivity.EXTRA_OUTGOING, outgoing);
            activity.startActivity(i);
        } catch (Throwable t) {
            FileLog.e(t);
            showError(activity, "无法打开通话界面", t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName());
        }
    }

    private static Activity foregroundActivity() {
        try {
            if (ApplicationLoader.applicationContext instanceof android.app.Application) {
                // LaunchActivity may be available via ApplicationLoader
            }
            // Best-effort: use AndroidUtilities.findActivity if present; else null.
        } catch (Throwable ignore) {
        }
        try {
            return org.telegram.ui.LaunchActivity.instance;
        } catch (Throwable t) {
            return null;
        }
    }

    private static void showError(Activity activity, String title, String message) {
        try {
            new AlertDialog.Builder(activity)
                    .setTitle(title)
                    .setMessage(message != null ? message : "")
                    .setPositiveButton("知道了", null)
                    .show();
        } catch (Exception e) {
            toast(activity, title + ": " + message);
        }
    }

    private static void toast(Context ctx, String msg) {
        try {
            Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show();
        } catch (Exception ignore) {
        }
    }
}
