package org.nekit.ttproplus.plugin;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.preference.PreferenceManager;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import dk.bearware.Channel;
import dk.bearware.TeamTalkBase;
import dk.bearware.TextMessage;
import dk.bearware.User;
import org.nekit.ttproplus.backend.TeamTalkService;

/**
 * Implements native bridge operations invoked by Python plugins via _tt_native.call().
 */
public class PythonBridge implements PythonEngine.BridgeHandler {
    private static final String TAG = "PythonBridge";
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private final PluginManager manager;
    private MediaPlayer activePlayer;
    private volatile ChatAppender activeChatAppender;

    private interface ChatAppender {
        void append(String kind, String text);
    }

    public PythonBridge(PluginManager manager) {
        this.manager = manager;
    }

    @Override
    public void handlePrint(String text) {
        Log.i(TAG, "[Python] " + text);
        Context ctx = manager.getContext();
        TeamTalkService svc = manager.getService();
        if (ctx != null && svc != null && PreferenceManager.getDefaultSharedPreferences(ctx).getBoolean("exp_plugins_stdout_chat", false)) {
            try {
                svc.getChatLogTextMsgs().add(org.nekit.ttproplus.data.MyTextMessage.createLogMsg(
                        org.nekit.ttproplus.data.MyTextMessage.MSGTYPE_LOG_INFO, "[Python] " + text));
            } catch (Throwable ignored) {}
        }
    }

    @Override
    public String handleCall(String op, String pluginId, String arg1, String arg2, String arg3) {
        switch (op) {
            case "log":
                Log.i("Plugin:" + pluginId, arg1);
                return "";

            case "toast": {
                Context ctx = manager.getContext();
                if (ctx != null) {
                    new Handler(Looper.getMainLooper()).post(() ->
                            Toast.makeText(ctx, arg1, Toast.LENGTH_SHORT).show()
                    );
                }
                return "";
            }

            case "alert": {
                Context ctx = manager.getUiContext();
                if (ctx != null) {
                    new Handler(Looper.getMainLooper()).post(() -> {
                        try {
                            new MaterialAlertDialogBuilder(ctx)
                                    .setTitle(arg1)
                                    .setMessage(arg2)
                                    .setPositiveButton(android.R.string.ok, null)
                                    .show();
                        } catch (Throwable t) {
                            Toast.makeText(ctx, arg1 + ": " + arg2, Toast.LENGTH_LONG).show();
                        }
                    });
                }
                return "";
            }

            case "app_get_state":
                return handleAppGetState();

            case "app_pref_list":
                return handleAppPrefList();

            case "app_pref_get":
                return handleAppPrefGet(arg1);

            case "app_pref_set":
                return handleAppPrefSet(arg1, arg2, arg3);

            case "set_nickname": {
                TeamTalkBase client = getClient();
                if (client != null && arg1 != null) client.doChangeNickname(arg1);
                return "";
            }

            case "set_status": {
                TeamTalkBase client = getClient();
                if (client != null) {
                    try {
                        int mode = Integer.parseInt(arg1.trim());
                        client.doChangeStatus(mode, arg2 != null ? arg2 : "");
                    } catch (NumberFormatException ignored) {}
                }
                return "";
            }

            case "set_mute": {
                TeamTalkService svc = manager.getService();
                if (svc != null) svc.setMute("1".equals(arg1));
                return "";
            }

            case "disconnect": {
                TeamTalkBase client = getClient();
                if (client != null) client.disconnect();
                return "";
            }

            case "kick_user": {
                TeamTalkBase client = getClient();
                if (client != null) {
                    try {
                        int uid = Integer.parseInt(arg1.trim());
                        int cid = arg2 != null && !arg2.isEmpty() ? Integer.parseInt(arg2.trim()) : 0;
                        client.doKickUser(uid, cid);
                    } catch (NumberFormatException ignored) {}
                }
                return "";
            }

            case "ban_user": {
                TeamTalkBase client = getClient();
                if (client != null) {
                    try {
                        int uid = Integer.parseInt(arg1.trim());
                        int cid = arg2 != null && !arg2.isEmpty() ? Integer.parseInt(arg2.trim()) : 0;
                        client.doBanUser(uid, cid);
                    } catch (NumberFormatException ignored) {}
                }
                return "";
            }

            case "move_user": {
                TeamTalkBase client = getClient();
                if (client != null) {
                    try {
                        int uid = Integer.parseInt(arg1.trim());
                        int cid = Integer.parseInt(arg2.trim());
                        client.doMoveUser(uid, cid);
                    } catch (NumberFormatException ignored) {}
                }
                return "";
            }

            case "remove_channel": {
                TeamTalkBase client = getClient();
                if (client != null) {
                    try {
                        int cid = Integer.parseInt(arg1.trim());
                        client.doRemoveChannel(cid);
                    } catch (NumberFormatException ignored) {}
                }
                return "";
            }

            case "ui_show_menu":
                handleUiShowMenu(pluginId, arg1, arg2, arg3);
                return "";

            case "ui_show_form":
                handleUiShowForm(pluginId, arg1, arg2, arg3);
                return "";

            case "ui_open_chat":
                handleUiOpenChat(pluginId, arg1, arg2);
                return "";

            case "ui_chat_log":
                if (activeChatAppender != null && arg1 != null && !arg1.isEmpty()) {
                    activeChatAppender.append("action", arg1);
                }
                return "";

            case "ui_confirm":
                return handleUiConfirm(arg1, arg2);

            case "plugin_install_code":
                return handlePluginInstallCode(arg1, arg2);

            case "plugin_list":
                return handlePluginList();

            case "plugin_toggle": {
                boolean en = "1".equals(arg2) || "true".equalsIgnoreCase(arg2);
                boolean ok = en ? manager.enablePlugin(arg1) : manager.disablePlugin(arg1);
                JsonObject o = new JsonObject();
                o.addProperty("ok", ok);
                return GSON.toJson(o);
            }

            case "plugin_delete": {
                boolean ok = manager.deletePlugin(arg1);
                JsonObject o = new JsonObject();
                o.addProperty("ok", ok);
                return GSON.toJson(o);
            }

            case "send_channel_msg": {
                TeamTalkBase client = getClient();
                if (client != null && arg1 != null) {
                    TextMessage msg = new TextMessage();
                    msg.nMsgType = 2;
                    msg.nChannelID = client.getMyChannelID();
                    msg.szMessage = arg1;
                    client.doTextMessage(msg);
                }
                return "";
            }

            case "send_user_msg": {
                TeamTalkBase client = getClient();
                if (client != null && arg2 != null) {
                    try {
                        int uid = Integer.parseInt(arg1.trim());
                        TextMessage msg = new TextMessage();
                        msg.nMsgType = 1;
                        msg.nToUserID = uid;
                        msg.szMessage = arg2;
                        client.doTextMessage(msg);
                    } catch (NumberFormatException ignored) {}
                }
                return "";
            }

            case "send_broadcast_msg": {
                TeamTalkBase client = getClient();
                if (client != null && arg1 != null) {
                    TextMessage msg = new TextMessage();
                    msg.nMsgType = 3;
                    msg.szMessage = arg1;
                    client.doTextMessage(msg);
                }
                return "";
            }

            case "join_channel": {
                TeamTalkBase client = getClient();
                if (client != null) {
                    try {
                        int cid = Integer.parseInt(arg1.trim());
                        client.doJoinChannelByID(cid, arg2 != null ? arg2 : "");
                    } catch (NumberFormatException ignored) {}
                }
                return "";
            }

            case "leave_channel": {
                TeamTalkBase client = getClient();
                if (client != null) {
                    client.doLeaveChannel();
                }
                return "";
            }

            case "get_my_user": {
                TeamTalkService svc = manager.getService();
                TeamTalkBase client = getClient();
                if (svc != null && client != null) {
                    User u = svc.getUsers().get(client.getMyUserID());
                    if (u != null) return GSON.toJson(userToJson(u));
                }
                return "";
            }

            case "get_users": {
                TeamTalkService svc = manager.getService();
                JsonArray arr = new JsonArray();
                if (svc != null) {
                    for (User u : svc.getUsers().values()) {
                        if (u != null) arr.add(userToJson(u));
                    }
                }
                return GSON.toJson(arr);
            }

            case "get_channels": {
                TeamTalkService svc = manager.getService();
                JsonArray arr = new JsonArray();
                if (svc != null) {
                    for (Channel c : svc.getChannels().values()) {
                        if (c != null) arr.add(channelToJson(c));
                    }
                }
                return GSON.toJson(arr);
            }

            case "get_current_channel": {
                TeamTalkService svc = manager.getService();
                TeamTalkBase client = getClient();
                if (svc != null && client != null) {
                    Channel c = svc.getChannels().get(client.getMyChannelID());
                    if (c != null) return GSON.toJson(channelToJson(c));
                }
                return "";
            }

            case "get_plugin_dir": {
                PluginContainer c = manager.getPlugin(pluginId);
                if (c != null && c.getSourceFile() != null) {
                    File src = c.getSourceFile();
                    File dir = src.isDirectory() ? src : src.getParentFile();
                    return dir != null ? dir.getAbsolutePath() : "";
                }
                File internal = manager.getInternalPluginsDir();
                return internal != null ? internal.getAbsolutePath() : "";
            }

            case "get_data_dir": {
                File dir = new File(manager.getInternalPluginsDir(), pluginId + "_data");
                if (!dir.exists()) dir.mkdirs();
                return dir.getAbsolutePath();
            }

            case "pref_get": {
                Context ctx = manager.getContext();
                JsonObject res = new JsonObject();
                if (ctx != null) {
                    SharedPreferences prefs = ctx.getSharedPreferences("plugin_" + pluginId, Context.MODE_PRIVATE);
                    if (prefs.contains(arg1)) {
                        String raw = prefs.getString(arg1, null);
                        res.addProperty("found", true);
                        try {
                            res.add("value", JsonParser.parseString(raw));
                        } catch (Exception e) {
                            res.addProperty("value", raw);
                        }
                        return GSON.toJson(res);
                    }
                }
                res.addProperty("found", false);
                return GSON.toJson(res);
            }

            case "pref_set": {
                Context ctx = manager.getContext();
                if (ctx != null) {
                    SharedPreferences prefs = ctx.getSharedPreferences("plugin_" + pluginId, Context.MODE_PRIVATE);
                    prefs.edit().putString(arg1, arg2).apply();
                }
                return "";
            }

            case "register_command": {
                PluginContainer container = manager.getPlugin(pluginId);
                if (container != null && container.getPlugin() instanceof PythonPlugin) {
                    PythonPlugin pyPlugin = (PythonPlugin) container.getPlugin();
                    manager.registerCommandForPlugin(container, arg1, (sender, command, args) ->
                            pyPlugin.dispatchCommand(sender, command, args)
                    );
                }
                return "";
            }

            case "unregister_command": {
                PluginContainer container = manager.getPlugin(pluginId);
                if (container != null) {
                    manager.unregisterCommandForPlugin(container, arg1);
                }
                return "";
            }

            case "register_action": {
                PluginContainer container = manager.getPlugin(pluginId);
                if (container != null && container.getPlugin() instanceof PythonPlugin) {
                    PythonPlugin pyPlugin = (PythonPlugin) container.getPlugin();
                    final String actionId = arg1;
                    final String title = arg2;
                    manager.registerActionForPlugin(container, new PluginAction() {
                        @Override
                        public String getId() { return actionId; }
                        @Override
                        public String getTitle() { return title; }
                        @Override
                        public void onActionClick(Context context) {
                            if (context instanceof android.app.Activity) {
                                manager.setCurrentActivity((android.app.Activity) context);
                            }
                            pyPlugin.dispatchAction(actionId);
                        }
                    });
                }
                return "";
            }

            case "schedule": {
                PluginContainer container = manager.getPlugin(pluginId);
                if (container != null && container.getPlugin() instanceof PythonPlugin) {
                    PythonPlugin pyPlugin = (PythonPlugin) container.getPlugin();
                    long delay = 0;
                    try { delay = Long.parseLong(arg2.trim()); } catch (Exception ignored) {}
                    final String timerId = arg1;
                    manager.scheduleAsync(() -> pyPlugin.dispatchTimer(timerId), delay);
                }
                return "";
            }

            case "http_request":
                return handleHttpRequest(arg1);

            case "http_download":
                return handleHttpDownload(arg1);

            case "http_upload":
                return handleHttpUpload(arg1);

            case "shell_run":
                return handleShellRun(arg1);

            case "media_play":
                return handleMediaPlay(arg1, arg2);

            case "media_stop":
                handleMediaStop();
                return "";

            case "fs_read":
                return handleFsRead(arg1);

            case "fs_write":
                return handleFsWrite(arg1, arg2);

            case "fs_exists":
                return new File(arg1).exists() ? "1" : "0";

            case "fs_listdir": {
                File dir = new File(arg1);
                JsonArray arr = new JsonArray();
                File[] files = dir.listFiles();
                if (files != null) {
                    for (File f : files) arr.add(f.getName());
                }
                return GSON.toJson(arr);
            }

            case "fs_mkdir": {
                File dir = new File(arg1);
                return (dir.exists() || dir.mkdirs()) ? "1" : "0";
            }

            case "fs_remove": {
                File f = new File(arg1);
                return deleteRecursive(f) ? "1" : "0";
            }

            default:
                Log.w(TAG, "Unknown native op: " + op);
                return "";
        }
    }

    private TeamTalkBase getClient() {
        TeamTalkService svc = manager.getService();
        return svc != null ? svc.getTTInstance() : null;
    }

    public static JsonObject userToJson(User u) {
        JsonObject o = new JsonObject();
        o.addProperty("id", u.nUserID);
        o.addProperty("username", u.szUsername != null ? u.szUsername : "");
        o.addProperty("nickname", u.szNickname != null ? u.szNickname : "");
        o.addProperty("channel_id", u.nChannelID);
        o.addProperty("status_msg", u.szStatusMsg != null ? u.szStatusMsg : "");
        return o;
    }

    public static JsonObject channelToJson(Channel c) {
        JsonObject o = new JsonObject();
        o.addProperty("id", c.nChannelID);
        o.addProperty("parent_id", c.nParentID);
        o.addProperty("name", c.szName != null ? c.szName : "");
        o.addProperty("topic", c.szTopic != null ? c.szTopic : "");
        return o;
    }

    public static JsonObject messageToJson(TextMessage m) {
        JsonObject o = new JsonObject();
        o.addProperty("type", m.nMsgType);
        o.addProperty("from_user_id", m.nFromUserID);
        o.addProperty("from_username", m.szFromUsername != null ? m.szFromUsername : "");
        o.addProperty("to_user_id", m.nToUserID);
        o.addProperty("channel_id", m.nChannelID);
        o.addProperty("text", m.szMessage != null ? m.szMessage : "");
        return o;
    }

    private boolean isPythonNetworkEnabled() {
        Context context = manager.getContext();
        return context == null || PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean("exp_plugins_allow_http", true);
    }

    private String pythonNetworkDisabledResponse() {
        JsonObject out = new JsonObject();
        out.addProperty("ok", false);
        out.addProperty("status", 0);
        out.addProperty("text", "");
        out.addProperty("error", "HTTP network disabled in Experimental settings");
        return GSON.toJson(out);
    }

    private int getPythonOperationTimeout(JsonObject request, int defaultMs) {
        if (request.has("timeout")) {
            return request.get("timeout").getAsInt();
        }
        Context context = manager.getContext();
        if (context == null) {
            return defaultMs;
        }
        String seconds = PreferenceManager.getDefaultSharedPreferences(context)
                .getString("exp_plugins_timeout_sec", null);
        if ("15".equals(seconds) || "30".equals(seconds) || "60".equals(seconds) || "120".equals(seconds)) {
            return Integer.parseInt(seconds) * 1000;
        }
        return defaultMs;
    }

    private String handleHttpRequest(String payloadJson) {
        if (!isPythonNetworkEnabled()) {
            return pythonNetworkDisabledResponse();
        }
        JsonObject out = new JsonObject();
        HttpURLConnection conn = null;
        try {
            JsonObject req = JsonParser.parseString(payloadJson).getAsJsonObject();
            String method = req.has("method") ? req.get("method").getAsString() : "GET";
            String urlStr = req.get("url").getAsString();
            int timeout = getPythonOperationTimeout(req, 15000);

            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(timeout);
            conn.setReadTimeout(timeout);
            conn.setInstanceFollowRedirects(true);

            if (req.has("headers") && req.get("headers").isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : req.getAsJsonObject("headers").entrySet()) {
                    conn.setRequestProperty(e.getKey(), e.getValue().getAsString());
                }
            }

            if (req.has("body") && !req.get("body").isJsonNull()) {
                String body = req.get("body").getAsString();
                if (!body.isEmpty()) {
                    conn.setDoOutput(true);
                    if (conn.getRequestProperty("Content-Type") == null) {
                        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                    }
                    try (OutputStream os = conn.getOutputStream()) {
                        os.write(body.getBytes(StandardCharsets.UTF_8));
                    }
                }
            }

            int status = conn.getResponseCode();
            InputStream is = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String respText = "";
            if (is != null) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int r;
                while ((r = is.read(buf)) != -1) bos.write(buf, 0, r);
                respText = unescapeJsonUnicode(bos.toString("UTF-8"));
                is.close();
            }

            out.addProperty("ok", status >= 200 && status < 300);
            out.addProperty("status", status);
            out.addProperty("text", respText);
            try {
                out.add("json", JsonParser.parseString(respText));
            } catch (Exception ignored) {}
        } catch (Exception e) {
            out.addProperty("ok", false);
            out.addProperty("status", 0);
            out.addProperty("text", "");
            out.addProperty("error", e.getMessage() != null ? e.getMessage() : e.toString());
        } finally {
            if (conn != null) conn.disconnect();
        }
        return GSON.toJson(out);
    }

    private String handleHttpDownload(String payloadJson) {
        if (!isPythonNetworkEnabled()) {
            return pythonNetworkDisabledResponse();
        }
        JsonObject out = new JsonObject();
        HttpURLConnection conn = null;
        try {
            JsonObject req = JsonParser.parseString(payloadJson).getAsJsonObject();
            String urlStr = req.get("url").getAsString();
            String destPath = req.get("dest").getAsString();
            int timeout = getPythonOperationTimeout(req, 30000);

            File destFile = new File(destPath);
            if (destFile.getParentFile() != null && !destFile.getParentFile().exists()) {
                destFile.getParentFile().mkdirs();
            }

            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(timeout);
            conn.setReadTimeout(timeout);
            conn.setInstanceFollowRedirects(true);
            if (req.has("headers") && req.get("headers").isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : req.getAsJsonObject("headers").entrySet()) {
                    conn.setRequestProperty(e.getKey(), e.getValue().getAsString());
                }
            }

            int status = conn.getResponseCode();
            long total = 0;
            try (InputStream is = conn.getInputStream();
                 FileOutputStream fos = new FileOutputStream(destFile)) {
                byte[] buf = new byte[8192];
                int r;
                while ((r = is.read(buf)) != -1) {
                    fos.write(buf, 0, r);
                    total += r;
                }
            }
            out.addProperty("ok", status >= 200 && status < 300);
            out.addProperty("status", status);
            out.addProperty("bytes", total);
            out.addProperty("path", destFile.getAbsolutePath());
        } catch (Exception e) {
            out.addProperty("ok", false);
            out.addProperty("error", e.getMessage() != null ? e.getMessage() : e.toString());
        } finally {
            if (conn != null) conn.disconnect();
        }
        return GSON.toJson(out);
    }

    private String handleHttpUpload(String payloadJson) {
        if (!isPythonNetworkEnabled()) {
            return pythonNetworkDisabledResponse();
        }
        JsonObject out = new JsonObject();
        HttpURLConnection conn = null;
        try {
            JsonObject req = JsonParser.parseString(payloadJson).getAsJsonObject();
            String urlStr = req.get("url").getAsString();
            String filePath = req.get("path").getAsString();
            String fieldName = req.has("field") ? req.get("field").getAsString() : "file";
            int timeout = getPythonOperationTimeout(req, 30000);

            File file = new File(filePath);
            if (!file.exists()) {
                out.addProperty("ok", false);
                out.addProperty("error", "File not found: " + filePath);
                return GSON.toJson(out);
            }

            String boundary = "----TTNextBoundary" + System.currentTimeMillis();
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(timeout);
            conn.setReadTimeout(timeout);
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);

            if (req.has("headers") && req.get("headers").isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : req.getAsJsonObject("headers").entrySet()) {
                    conn.setRequestProperty(e.getKey(), e.getValue().getAsString());
                }
            }

            try (OutputStream os = conn.getOutputStream();
                 FileInputStream fis = new FileInputStream(file)) {
                String header = "--" + boundary + "\r\n" +
                        "Content-Disposition: form-data; name=\"" + fieldName + "\"; filename=\"" + file.getName() + "\"\r\n" +
                        "Content-Type: application/octet-stream\r\n\r\n";
                os.write(header.getBytes(StandardCharsets.UTF_8));
                byte[] buf = new byte[8192];
                int r;
                while ((r = fis.read(buf)) != -1) os.write(buf, 0, r);
                os.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            }

            int status = conn.getResponseCode();
            InputStream is = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String respText = "";
            if (is != null) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int r;
                while ((r = is.read(buf)) != -1) bos.write(buf, 0, r);
                respText = bos.toString("UTF-8");
                is.close();
            }

            out.addProperty("ok", status >= 200 && status < 300);
            out.addProperty("status", status);
            out.addProperty("text", respText);
        } catch (Exception e) {
            out.addProperty("ok", false);
            out.addProperty("error", e.getMessage() != null ? e.getMessage() : e.toString());
        } finally {
            if (conn != null) conn.disconnect();
        }
        return GSON.toJson(out);
    }

    private String handleShellRun(String payloadJson) {
        JsonObject out = new JsonObject();
        Context ctx = manager.getContext();
        if (ctx != null && !PreferenceManager.getDefaultSharedPreferences(ctx).getBoolean("exp_plugins_allow_shell", true)) {
            out.addProperty("returncode", -1);
            out.addProperty("stdout", "");
            out.addProperty("stderr", "Shell execution disabled in Experimental settings");
            return GSON.toJson(out);
        }
        try {
            JsonObject req = JsonParser.parseString(payloadJson).getAsJsonObject();
            List<String> cmdList = new ArrayList<>();
            JsonElement cmdEl = req.get("cmd");
            if (cmdEl.isJsonArray()) {
                for (JsonElement e : cmdEl.getAsJsonArray()) {
                    cmdList.add(e.getAsString());
                }
            } else {
                cmdList.add("/system/bin/sh");
                cmdList.add("-c");
                cmdList.add(cmdEl.getAsString());
            }

            ProcessBuilder pb = new ProcessBuilder(cmdList);
            if (req.has("cwd") && !req.get("cwd").getAsString().isEmpty()) {
                pb.directory(new File(req.get("cwd").getAsString()));
            }
            int timeout = getPythonOperationTimeout(req, 30000);

            Process proc = pb.start();
            ByteArrayOutputStream stdoutBos = new ByteArrayOutputStream();
            ByteArrayOutputStream stderrBos = new ByteArrayOutputStream();

            Thread tOut = new Thread(() -> copyStream(proc.getInputStream(), stdoutBos));
            Thread tErr = new Thread(() -> copyStream(proc.getErrorStream(), stderrBos));
            tOut.start();
            tErr.start();

            boolean finished;
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                finished = proc.waitFor(timeout, TimeUnit.MILLISECONDS);
                if (!finished) proc.destroyForcibly();
            } else {
                proc.waitFor();
                finished = true;
            }
            tOut.join(1000);
            tErr.join(1000);

            out.addProperty("returncode", finished ? proc.exitValue() : -1);
            out.addProperty("timeout", !finished);
            out.addProperty("stdout", stdoutBos.toString("UTF-8"));
            out.addProperty("stderr", stderrBos.toString("UTF-8"));
        } catch (Exception e) {
            out.addProperty("returncode", -1);
            out.addProperty("stdout", "");
            out.addProperty("stderr", e.getMessage() != null ? e.getMessage() : e.toString());
        }
        return GSON.toJson(out);
    }

    private static void copyStream(InputStream is, OutputStream os) {
        try {
            byte[] buf = new byte[4096];
            int r;
            while ((r = is.read(buf)) != -1) os.write(buf, 0, r);
        } catch (Exception ignored) {}
    }

    private synchronized String handleMediaPlay(String path, String volStr) {
        JsonObject out = new JsonObject();
        try {
            handleMediaStop();
            float vol = 1.0f;
            try { vol = Float.parseFloat(volStr); } catch (Exception ignored) {}
            MediaPlayer mp = new MediaPlayer();
            mp.setDataSource(path);
            mp.setVolume(vol, vol);
            mp.setOnCompletionListener(MediaPlayer::release);
            mp.prepare();
            mp.start();
            activePlayer = mp;
            out.addProperty("ok", true);
        } catch (Exception e) {
            out.addProperty("ok", false);
            out.addProperty("error", e.getMessage() != null ? e.getMessage() : e.toString());
        }
        return GSON.toJson(out);
    }

    private synchronized void handleMediaStop() {
        if (activePlayer != null) {
            try {
                if (activePlayer.isPlaying()) activePlayer.stop();
                activePlayer.release();
            } catch (Exception ignored) {}
            activePlayer = null;
        }
    }

    private String handleFsRead(String path) {
        JsonObject out = new JsonObject();
        try (FileInputStream fis = new FileInputStream(new File(path));
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int r;
            while ((r = fis.read(buf)) != -1) bos.write(buf, 0, r);
            out.addProperty("ok", true);
            out.addProperty("data", bos.toString("UTF-8"));
        } catch (Exception e) {
            out.addProperty("ok", false);
            out.addProperty("error", e.getMessage() != null ? e.getMessage() : e.toString());
        }
        return GSON.toJson(out);
    }

    private String handleFsWrite(String path, String content) {
        JsonObject out = new JsonObject();
        try {
            File f = new File(path);
            if (f.getParentFile() != null && !f.getParentFile().exists()) {
                f.getParentFile().mkdirs();
            }
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(content.getBytes(StandardCharsets.UTF_8));
            }
            out.addProperty("ok", true);
        } catch (Exception e) {
            out.addProperty("ok", false);
            out.addProperty("error", e.getMessage() != null ? e.getMessage() : e.toString());
        }
        return GSON.toJson(out);
    }

    public static boolean deleteRecursive(File file) {
        if (file == null || !file.exists()) return true;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursive(child);
                }
            }
        }
        file.setWritable(true);
        return file.delete();
    }

    private String handleAppGetState() {
        JsonObject out = new JsonObject();
        TeamTalkService svc = manager.getService();
        TeamTalkBase client = getClient();
        boolean connected = svc != null && svc.isConnected();
        out.addProperty("connected", connected);
        out.addProperty("muted", svc != null && svc.isMute());
        out.addProperty("app_version", org.nekit.ttproplus.BuildConfig.VERSION_NAME);
        if (svc != null && client != null) {
            out.addProperty("my_user_id", client.getMyUserID());
            out.addProperty("my_channel_id", client.getMyChannelID());
            out.addProperty("users_count", svc.getUsers().size());
            out.addProperty("channels_count", svc.getChannels().size());
            User me = svc.getUsers().get(client.getMyUserID());
            if (me != null) out.add("my_user", userToJson(me));
            Channel ch = svc.getChannels().get(client.getMyChannelID());
            if (ch != null) out.add("current_channel", channelToJson(ch));
        } else {
            out.addProperty("users_count", 0);
            out.addProperty("channels_count", 0);
        }
        return GSON.toJson(out);
    }

    private String handleAppPrefList() {
        Context ctx = manager.getContext();
        JsonObject out = new JsonObject();
        if (ctx != null) {
            SharedPreferences prefs = org.nekit.ttproplus.data.ProfileStore.settings(ctx);
            for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
                Object v = e.getValue();
                if (v instanceof Boolean) out.addProperty(e.getKey(), (Boolean) v);
                else if (v instanceof Number) out.addProperty(e.getKey(), (Number) v);
                else if (v != null) out.addProperty(e.getKey(), v.toString());
            }
        }
        return GSON.toJson(out);
    }

    private String handleAppPrefGet(String key) {
        Context ctx = manager.getContext();
        JsonObject out = new JsonObject();
        if (ctx != null && key != null) {
            SharedPreferences prefs = org.nekit.ttproplus.data.ProfileStore.settings(ctx);
            if (prefs.contains(key)) {
                Object v = prefs.getAll().get(key);
                out.addProperty("found", true);
                if (v instanceof Boolean) out.addProperty("value", (Boolean) v);
                else if (v instanceof Number) out.addProperty("value", (Number) v);
                else if (v != null) out.addProperty("value", v.toString());
                return GSON.toJson(out);
            }
        }
        out.addProperty("found", false);
        return GSON.toJson(out);
    }

    private String handleAppPrefSet(String key, String valueJson, String valType) {
        JsonObject out = new JsonObject();
        Context ctx = manager.getContext();
        if (ctx == null || key == null || key.isEmpty()) {
            out.addProperty("ok", false);
            return GSON.toJson(out);
        }
        try {
            SharedPreferences prefs = org.nekit.ttproplus.data.ProfileStore.settings(ctx);
            SharedPreferences.Editor ed = prefs.edit();
            JsonElement el = JsonParser.parseString(valueJson);
            String t = valType != null ? valType.toLowerCase() : "auto";
            if ("bool".equals(t) || "boolean".equals(t) || ("auto".equals(t) && el.isJsonPrimitive() && el.getAsJsonPrimitive().isBoolean())) {
                ed.putBoolean(key, el.getAsBoolean());
            } else if ("int".equals(t) || ("auto".equals(t) && el.isJsonPrimitive() && el.getAsJsonPrimitive().isNumber())) {
                ed.putInt(key, el.getAsInt());
            } else if ("float".equals(t)) {
                ed.putFloat(key, el.getAsFloat());
            } else {
                ed.putString(key, el.isJsonPrimitive() ? el.getAsString() : valueJson);
            }
            ed.apply();
            out.addProperty("ok", true);
        } catch (Exception e) {
            out.addProperty("ok", false);
            out.addProperty("error", e.getMessage());
        }
        return GSON.toJson(out);
    }

    private void handleUiShowMenu(String pluginId, String title, String itemsJson, String callbackId) {
        Context ctx = manager.getUiContext();
        if (ctx == null) return;
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                JsonArray arr = JsonParser.parseString(itemsJson).getAsJsonArray();
                String[] items = new String[arr.size()];
                for (int i = 0; i < arr.size(); i++) items[i] = arr.get(i).getAsString();
                new MaterialAlertDialogBuilder(ctx)
                        .setTitle(title)
                        .setItems(items, (d, which) -> manager.scheduleAsync(() -> {
                            PluginContainer c = manager.getPlugin(pluginId);
                            if (c != null && c.getPlugin() instanceof PythonPlugin) {
                                JsonObject res = new JsonObject();
                                res.addProperty("index", which);
                                res.addProperty("item", items[which]);
                                ((PythonPlugin) c.getPlugin()).dispatchUi(callbackId, GSON.toJson(res));
                            }
                        }, 0))
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            } catch (Throwable t) {
                Log.e(TAG, "ui_show_menu error", t);
                Toast.makeText(ctx, "Menu error: " + t.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void handleUiShowForm(String pluginId, String title, String fieldsJson, String callbackId) {
        Context ctx = manager.getUiContext();
        if (ctx == null) return;
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                JsonArray fields = JsonParser.parseString(fieldsJson).getAsJsonArray();
                ScrollView scroll = new ScrollView(ctx);
                LinearLayout layout = new LinearLayout(ctx);
                layout.setOrientation(LinearLayout.VERTICAL);
                int pad = (int) (16 * ctx.getResources().getDisplayMetrics().density);
                layout.setPadding(pad, pad / 2, pad, pad / 2);
                scroll.addView(layout);

                List<String> keys = new ArrayList<>();
                List<View> inputs = new ArrayList<>();

                for (JsonElement fe : fields) {
                    JsonObject f = fe.getAsJsonObject();
                    String key = f.get("key").getAsString();
                    String label = f.has("label") ? f.get("label").getAsString() : key;
                    String type = f.has("type") ? f.get("type").getAsString() : "text";
                    String defVal = f.has("value") ? f.get("value").getAsString() : "";

                    TextView tv = new TextView(ctx);
                    tv.setText(label);
                    tv.setPadding(0, pad / 2, 0, 4);
                    layout.addView(tv);

                    keys.add(key);
                    if ("select".equals(type) && f.has("options")) {
                        Spinner sp = new Spinner(ctx);
                        JsonArray opts = f.getAsJsonArray("options");
                        List<String> optList = new ArrayList<>();
                        int selIdx = 0;
                        for (int i = 0; i < opts.size(); i++) {
                            String opt = opts.get(i).getAsString();
                            optList.add(opt);
                            if (opt.equals(defVal)) selIdx = i;
                        }
                        sp.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item, optList));
                        sp.setSelection(selIdx);
                        layout.addView(sp);
                        inputs.add(sp);
                    } else {
                        EditText et = new EditText(ctx);
                        et.setText(defVal);
                        if (f.has("hint")) et.setHint(f.get("hint").getAsString());
                        if ("password".equals(type)) {
                            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                        }
                        layout.addView(et);
                        inputs.add(et);
                    }
                }

                new MaterialAlertDialogBuilder(ctx)
                        .setTitle(title)
                        .setView(scroll)
                        .setPositiveButton(android.R.string.ok, (d, w) -> {
                            JsonObject result = new JsonObject();
                            for (int i = 0; i < keys.size(); i++) {
                                View v = inputs.get(i);
                                if (v instanceof Spinner) {
                                    Object sel = ((Spinner) v).getSelectedItem();
                                    result.addProperty(keys.get(i), sel != null ? sel.toString() : "");
                                } else if (v instanceof EditText) {
                                    result.addProperty(keys.get(i), ((EditText) v).getText().toString());
                                }
                            }
                            final String payload = GSON.toJson(result);
                            manager.scheduleAsync(() -> {
                                PluginContainer c = manager.getPlugin(pluginId);
                                if (c != null && c.getPlugin() instanceof PythonPlugin) {
                                    ((PythonPlugin) c.getPlugin()).dispatchUi(callbackId, payload);
                                }
                            }, 0);
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            } catch (Throwable t) {
                Log.e(TAG, "ui_show_form error", t);
                Toast.makeText(ctx, "Form error: " + t.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private String handleUiConfirm(String title, String message) {
        Context ctx = manager.getUiContext();
        if (ctx == null || Looper.myLooper() == Looper.getMainLooper()) {
            return "1";
        }
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        final boolean[] allowed = new boolean[]{false};
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                new MaterialAlertDialogBuilder(ctx)
                        .setTitle(title != null && !title.isEmpty() ? title : "Подтверждение")
                        .setMessage(message)
                        .setCancelable(false)
                        .setPositiveButton("Разрешить", (d, w) -> {
                            allowed[0] = true;
                            latch.countDown();
                        })
                        .setNegativeButton("Отклонить", (d, w) -> {
                            allowed[0] = false;
                            latch.countDown();
                        })
                        .show();
            } catch (Throwable t) {
                Log.e(TAG, "ui_confirm error", t);
                allowed[0] = false;
                latch.countDown();
            }
        });
        try {
            latch.await();
        } catch (InterruptedException ignored) {}
        return allowed[0] ? "1" : "0";
    }

    private String handlePluginInstallCode(String fileName, String code) {
        JsonObject out = new JsonObject();
        try {
            if (fileName == null || fileName.trim().isEmpty()) {
                fileName = "bot_" + System.currentTimeMillis() + ".plugin";
            }
            String safeName = new File(fileName.trim()).getName();
            if (!safeName.toLowerCase().endsWith(".plugin")) {
                safeName += ".plugin";
            }
            File dir = manager.getInternalPluginsDir();
            if (dir == null) {
                out.addProperty("ok", false);
                out.addProperty("error", "Plugins directory not available");
                return GSON.toJson(out);
            }
            File dest = new File(dir, safeName);
            try (FileOutputStream fos = new FileOutputStream(dest)) {
                fos.write((code != null ? code : "").getBytes(StandardCharsets.UTF_8));
            }
            PluginContainer c = manager.loadPluginFromFile(dest);
            out.addProperty("ok", c.getLastError() == null);
            out.addProperty("id", c.getInfo().getId());
            out.addProperty("name", c.getInfo().getName());
            out.addProperty("enabled", c.isEnabled());
            out.addProperty("file", dest.getAbsolutePath());
            if (c.getLastError() != null) {
                out.addProperty("error", c.getLastError());
            }
        } catch (Throwable t) {
            out.addProperty("ok", false);
            out.addProperty("error", t.getMessage() != null ? t.getMessage() : t.toString());
        }
        return GSON.toJson(out);
    }

    private String handlePluginList() {
        JsonArray arr = new JsonArray();
        for (PluginContainer c : manager.getLoadedPlugins()) {
            JsonObject o = new JsonObject();
            o.addProperty("id", c.getInfo().getId());
            o.addProperty("name", c.getInfo().getName());
            o.addProperty("version", c.getInfo().getVersion());
            o.addProperty("enabled", c.isEnabled());
            o.addProperty("is_python", c.getPlugin() instanceof PythonPlugin);
            if (c.getLastError() != null) o.addProperty("error", c.getLastError());
            arr.add(o);
        }
        return GSON.toJson(arr);
    }

    private void handleUiOpenChat(String pluginId, String title, String callbackId) {
        Context ctx = manager.getUiContext();
        if (ctx == null) return;
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                float d = ctx.getResources().getDisplayMetrics().density;
                int pad = (int) (12 * d);
                boolean isNight = (ctx.getResources().getConfiguration().uiMode
                        & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                        == android.content.res.Configuration.UI_MODE_NIGHT_YES;

                LinearLayout root = new LinearLayout(ctx);
                root.setOrientation(LinearLayout.VERTICAL);
                root.setPadding(pad, (int) (8 * d), pad, (int) (8 * d));

                ScrollView scroll = new ScrollView(ctx);
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        (int) (360 * d));
                scroll.setLayoutParams(sp);

                LinearLayout msgContainer = new LinearLayout(ctx);
                msgContainer.setOrientation(LinearLayout.VERTICAL);
                msgContainer.setPadding(0, 0, 0, (int) (8 * d));
                scroll.addView(msgContainer);
                root.addView(scroll);

                TextView typingView = new TextView(ctx);
                typingView.setText("Агент думает и выполняет действия...");
                typingView.setTextSize(12f);
                typingView.setTextColor(isNight ? Color.parseColor("#8B949E") : Color.parseColor("#57606A"));
                typingView.setPadding((int) (4 * d), (int) (4 * d), 0, (int) (4 * d));
                typingView.setVisibility(View.GONE);
                root.addView(typingView);

                ChatAppender appender = (kind, text) -> new Handler(Looper.getMainLooper()).post(() -> {
                    TextView bubble = new TextView(ctx);
                    bubble.setTextIsSelectable(true);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
                    lp.topMargin = (int) (6 * d);

                    GradientDrawable bg = new GradientDrawable();
                    if ("user".equals(kind)) {
                        lp.gravity = Gravity.END;
                        lp.leftMargin = (int) (42 * d);
                        bg.setColor(Color.parseColor("#2563EB"));
                        bg.setCornerRadius(16 * d);
                        bubble.setTextColor(Color.WHITE);
                        bubble.setTextSize(14f);
                        bubble.setPadding((int) (13 * d), (int) (9 * d), (int) (13 * d), (int) (9 * d));
                        bubble.setText(text);
                    } else if ("action".equals(kind)) {
                        lp.gravity = Gravity.START;
                        lp.rightMargin = (int) (24 * d);
                        bg.setColor(isNight ? Color.parseColor("#161F2C") : Color.parseColor("#EEF4FF"));
                        bg.setStroke((int) (1 * d), Color.parseColor("#3B82F6"));
                        bg.setCornerRadius(10 * d);
                        bubble.setTextColor(isNight ? Color.parseColor("#93C5FD") : Color.parseColor("#1D4ED8"));
                        bubble.setTypeface(Typeface.MONOSPACE);
                        bubble.setTextSize(11.5f);
                        bubble.setPadding((int) (10 * d), (int) (6 * d), (int) (10 * d), (int) (6 * d));
                        bubble.setText(text);
                    } else {
                        lp.gravity = Gravity.START;
                        lp.rightMargin = (int) (32 * d);
                        bg.setColor(isNight ? Color.parseColor("#21262D") : Color.parseColor("#F3F4F6"));
                        bg.setStroke((int) (1 * d), isNight ? Color.parseColor("#30363D") : Color.parseColor("#D1D5DB"));
                        bg.setCornerRadius(16 * d);
                        bubble.setTextColor(isNight ? Color.parseColor("#F0F6FC") : Color.parseColor("#111827"));
                        bubble.setTextSize(14f);
                        bubble.setPadding((int) (13 * d), (int) (9 * d), (int) (13 * d), (int) (9 * d));
                        bubble.setText(text);
                    }
                    bubble.setBackground(bg);
                    bubble.setLayoutParams(lp);
                    msgContainer.addView(bubble);
                    scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
                });

                activeChatAppender = appender;
                appender.append("agent", "Агент готов к работе. Задайте вопрос или дайте задачу — все действия будут отображаться здесь.");

                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, (int) (6 * d), 0, 0);

                EditText input = new EditText(ctx);
                input.setHint("Напишите агенту...");
                input.setTextSize(14f);
                input.setMaxLines(4);
                GradientDrawable inBg = new GradientDrawable();
                inBg.setColor(isNight ? Color.parseColor("#161B22") : Color.parseColor("#F9FAFB"));
                inBg.setStroke((int) (1 * d), isNight ? Color.parseColor("#30363D") : Color.parseColor("#D1D5DB"));
                inBg.setCornerRadius(20 * d);
                input.setBackground(inBg);
                input.setPadding((int) (14 * d), (int) (10 * d), (int) (14 * d), (int) (10 * d));
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                ip.rightMargin = (int) (8 * d);
                input.setLayoutParams(ip);
                row.addView(input);

                MaterialButton sendBtn = new MaterialButton(ctx);
                sendBtn.setText("→");
                sendBtn.setCornerRadius((int) (20 * d));
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams((int) (52 * d), (int) (46 * d));
                sendBtn.setLayoutParams(bp);
                row.addView(sendBtn);
                root.addView(row);

                sendBtn.setOnClickListener(v -> {
                    String text = input.getText().toString().trim();
                    if (text.isEmpty()) return;
                    input.setText("");
                    appender.append("user", text);
                    typingView.setVisibility(View.VISIBLE);
                    sendBtn.setEnabled(false);

                    manager.scheduleAsync(() -> {
                        String reply = "";
                        PluginContainer c = manager.getPlugin(pluginId);
                        if (c != null && c.getPlugin() instanceof PythonPlugin) {
                            reply = ((PythonPlugin) c.getPlugin()).dispatchUi(callbackId, text);
                        }
                        final String finalReply = (reply != null && !reply.isEmpty()) ? reply : "(нет ответа)";
                        new Handler(Looper.getMainLooper()).post(() -> {
                            typingView.setVisibility(View.GONE);
                            appender.append("agent", finalReply);
                            sendBtn.setEnabled(true);
                        });
                    }, 0);
                });

                androidx.appcompat.app.AlertDialog dlg = new MaterialAlertDialogBuilder(ctx)
                        .setTitle(title)
                        .setView(root)
                        .setPositiveButton("Закрыть", null)
                        .create();
                dlg.setOnDismissListener(d2 -> {
                    if (activeChatAppender == appender) activeChatAppender = null;
                });
                dlg.show();
            } catch (Throwable t) {
                Log.e(TAG, "ui_open_chat error", t);
                Toast.makeText(ctx, "Chat error: " + t.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private static String unescapeJsonUnicode(String input) {
        if (input == null || !input.contains("\\u")) return input;
        StringBuilder sb = new StringBuilder(input.length());
        int n = input.length();
        for (int i = 0; i < n; i++) {
            char c = input.charAt(i);
            if (c == '\\' && i + 5 < n && input.charAt(i + 1) == 'u') {
                String hex = input.substring(i + 2, i + 6);
                try {
                    int code = Integer.parseInt(hex, 16);
                    if (code >= 0xD800 && code <= 0xDBFF && i + 11 < n && input.charAt(i + 6) == '\\' && input.charAt(i + 7) == 'u') {
                        int low = Integer.parseInt(input.substring(i + 8, i + 12), 16);
                        if (low >= 0xDC00 && low <= 0xDFFF) {
                            int cp = 0x10000 + ((code - 0xD800) << 10) + (low - 0xDC00);
                            sb.append(Character.toChars(cp));
                            i += 11;
                            continue;
                        }
                    }
                    if (code == '"') sb.append("\\\"");
                    else if (code == '\\') sb.append("\\\\");
                    else if (code == '\n') sb.append("\\n");
                    else if (code == '\r') sb.append("\\r");
                    else if (code == '\t') sb.append("\\t");
                    else if (code < 0x20) sb.append(' ');
                    else sb.append((char) code);
                    i += 5;
                    continue;
                } catch (NumberFormatException ignored) {}
            }
            sb.append(c);
        }
        return sb.toString();
    }
}
