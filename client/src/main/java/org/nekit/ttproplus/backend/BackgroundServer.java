package org.nekit.ttproplus.backend;

import static dk.bearware.ClientEvent.*;
import android.content.SharedPreferences;
import dk.bearware.*;
import java.util.*;
import org.nekit.ttproplus.R;
import org.nekit.ttproplus.data.MyTextMessage;
import org.nekit.ttproplus.data.ProfileStore;
import org.nekit.ttproplus.data.ServerEntry;
import org.nekit.ttproplus.gui.SpeechGrammar;

// Each profile retains its own live SDK client. All polling and handoffs run on the main looper.
final class BackgroundServer {
    final String id;
    final TeamTalkBase client;
    final ServerEntry server;
    final Map<Integer, Channel> channels;
    final Map<Integer, User> users;
    final Map<Integer, RemoteFile> files;
    final Vector<MyTextMessage> chat;
    final Map<Integer, Vector<MyTextMessage>> privateChats;
    final Map<String, TeamTalkService.SessionDialogInfo> dialogs;
    private final TeamTalkService service;
    private final SharedPreferences prefs;
    private final Map<String, String> fragments = new HashMap<>();

    BackgroundServer(String id, TeamTalkService service, Map<String, TeamTalkService.SessionDialogInfo> dialogs) {
        this(id, service.ttclient, service.ttserver, service, ProfileStore.settingsFor(service, id));
        this.dialogs.putAll(dialogs);
        channels.putAll(service.channels);
        users.putAll(service.users);
        files.putAll(service.remoteFiles);
        chat.addAll(service.chatlogtxtmsgs);
        privateChats.putAll(service.usertxtmsgs);
    }

    BackgroundServer(String id, TeamTalkBase client, ServerEntry server,
                     TeamTalkService service, SharedPreferences prefs) {
        this.id = id;
        this.client = client;
        this.server = server;
        this.service = service;
        this.prefs = prefs;
        dialogs = new LinkedHashMap<>();
        channels = new HashMap<>();
        users = new HashMap<>();
        files = new HashMap<>();
        chat = new Vector<>();
        privateChats = new HashMap<>();
    }

    String label() {
        return server.servername == null || server.servername.trim().isEmpty() ? server.ipaddr : server.servername;
    }

    private boolean enabled(String key) {
        return !prefs.getBoolean("pref_tts_muted", false) && prefs.getBoolean(key, false);
    }

    private void say(String key, String state, String text) {
        if (!prefs.getBoolean("pref_tts_muted", false))
            service.announceBackground(id, key, state, label(), text);
    }

    private String name(User user) {
        return user.szNickname == null || user.szNickname.isEmpty() ? user.szUsername : user.szNickname;
    }

    private void movement(User user, int channelId, boolean join) {
        boolean local = channelId == client.getMyChannelID();
        String action = join ? "join" : "leave";
        if (user.nUserID == client.getMyUserID()) return;
        Channel channel = channels.get(channelId);
        if (local && enabled("channel_" + action + "_checkbox")) {
            int verb = join ? R.string.text_tts_joined_chan : R.string.text_tts_left_chan;
            say("move" + user.nUserID, action + channelId, name(user) + " " +
                    SpeechGrammar.inflect(user.nStatusMode, service.getString(verb)));
        } else if (!local && (enabled("all_channel_" + action + "_checkbox")
                || enabled("all_users_channel_movement_checkbox"))) {
            int verb = join ? R.string.text_tts_user_joined_other_channel : R.string.text_tts_user_left_other_channel;
            String template = SpeechGrammar.inflect(user.nStatusMode, service.getString(verb));
            say("move" + user.nUserID, action + channelId, String.format(template, name(user),
                    channel == null ? String.valueOf(channelId) : channel.szName));
        }
    }

    private void message(TextMessage m) {
        if (m == null || m.nMsgType < 1 || m.nMsgType > 3 || m.szMessage == null) return;
        User sender = users.get(m.nFromUserID);
        String who = sender == null ? m.szFromUsername : name(sender);
        String key = m.nMsgType + "/" + m.nChannelID + "/" + m.nFromUserID;
        String old = fragments.remove(key);
        String text = old == null ? m.szMessage : old + m.szMessage;
        if (m.bMore) {
            if (fragments.size() < 64 && text.length() <= 32768) fragments.put(key, text);
            return;
        }
        MyTextMessage item = new MyTextMessage(m, who);
        item.szMessage = text;
        Vector<MyTextMessage> list = chat;
        if (m.nMsgType == 1) {
            list = privateChats.get(m.nFromUserID);
            if (list == null) {
                list = new Vector<>();
                privateChats.put(m.nFromUserID, list);
            }
        }
        if (list.size() >= 500) list.remove(0);
        list.add(item);
        if (m.nFromUserID == client.getMyUserID()) return;
        String option = m.nMsgType == 1 ? "private" : m.nMsgType == 2 ? "channel" : "broadcast";
        if (enabled(option + "_message_checkbox")) {
            int template = m.nMsgType == 1 ? R.string.text_tts_private_message :
                    m.nMsgType == 2 ? R.string.text_tts_channel_message : R.string.text_tts_broadcast_message;
            say(null, null, service.getString(template, who, text));
        }
    }

    boolean poll() {
        for (int i = 0; i < 80; i++) {
            TTMessage m = new TTMessage();
            if (!client.getMessage(m, 0)) break;
            User u = m.user;
            switch (m.nClientEvent) {
                case CLIENTEVENT_CON_LOST:
                case CLIENTEVENT_CMD_MYSELF_LOGGEDOUT:
                    return false;
                case CLIENTEVENT_CMD_USER_LOGGEDIN:
                case CLIENTEVENT_CMD_USER_LOGGEDOUT:
                    if (u == null) break;
                    boolean login = m.nClientEvent == CLIENTEVENT_CMD_USER_LOGGEDIN;
                    if (login) users.put(u.nUserID, u);
                    else users.remove(u.nUserID);
                    if (enabled(login ? "server_login_checkbox" : "server_logout_checkbox")) {
                        int verb = login ? R.string.text_tts_loggedin : R.string.text_tts_loggedout;
                        say("user" + u.nUserID, String.valueOf(login), name(u) + " " +
                                SpeechGrammar.inflect(u.nStatusMode, service.getString(verb)));
                    }
                    break;
                case CLIENTEVENT_CMD_USER_JOINED:
                case CLIENTEVENT_CMD_USER_LEFT:
                case CLIENTEVENT_CMD_USER_UPDATE:
                case CLIENTEVENT_USER_STATECHANGE:
                    if (u == null) break;
                    users.put(u.nUserID, u);
                    if (m.nClientEvent == CLIENTEVENT_CMD_USER_JOINED) movement(u, u.nChannelID, true);
                    if (m.nClientEvent == CLIENTEVENT_CMD_USER_LEFT) movement(u, m.nSource, false);
                    break;
                case CLIENTEVENT_CMD_CHANNEL_NEW:
                case CLIENTEVENT_CMD_CHANNEL_UPDATE:
                    if (m.channel != null) channels.put(m.channel.nChannelID, m.channel);
                    break;
                case CLIENTEVENT_CMD_CHANNEL_REMOVE:
                    if (m.channel != null) channels.remove(m.channel.nChannelID);
                    break;
                case CLIENTEVENT_CMD_FILE_NEW:
                    if (m.remotefile != null) files.put(m.remotefile.nFileID, m.remotefile);
                    break;
                case CLIENTEVENT_CMD_FILE_REMOVE:
                    if (m.remotefile != null) files.remove(m.remotefile.nFileID);
                    break;
                case CLIENTEVENT_CMD_USER_TEXTMSG: message(m.textmessage); break;
            }
        }
        return (client.getFlags() & ClientFlag.CLIENT_AUTHORIZED) != 0;
    }

    void lost() { say("lost", "lost", service.getString(R.string.multi_lost)); }

    void close() {
        client.closeSoundOutputDevice();
        client.disconnect();
        client.closeTeamTalk();
    }
}
