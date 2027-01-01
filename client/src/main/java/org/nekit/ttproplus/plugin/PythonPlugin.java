package org.nekit.ttproplus.plugin;

import android.content.Context;
import android.util.Log;

import com.google.gson.Gson;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dk.bearware.Channel;
import dk.bearware.TextMessage;
import dk.bearware.User;

/**
 * ExteraGram-style Python (.plugin) adapter implementing Plugin and PluginEventListener.
 * Supports both standalone .plugin text files and folder-based plugins with submodules/assets.
 */
public class PythonPlugin implements Plugin, PluginEventListener {
    private static final String TAG = "PythonPlugin";
    private static final Gson GSON = new Gson();

    private final File entryFile;
    private final File pluginDir;
    private final PluginInfo info;
    private final String moduleName;
    private PluginContext context;
    private boolean loadedInVm = false;

    public PythonPlugin(File entryFile, File pluginDir, PluginInfo info) {
        this.entryFile = entryFile;
        this.pluginDir = pluginDir;
        this.info = info;
        String safeId = info.getId().replaceAll("[^a-zA-Z0-9_]", "_");
        this.moduleName = "tt_plugin_" + safeId;
    }

    /**
     * Parses ExteraGram-style metadata variables (__id__, __name__, __version__, etc.) from a .plugin script.
     */
    public static PluginInfo parseMetadata(File file, String fallbackId) throws IOException {
        String source = readFileUtf8(file);
        PluginInfo info = new PluginInfo();

        String id = extractMeta(source, "__id__");
        String name = extractMeta(source, "__name__");
        String desc = extractMeta(source, "__description__");
        String author = extractMeta(source, "__author__");
        String version = extractMeta(source, "__version__");
        String minVer = extractMeta(source, "__min_version__");

        if (id == null || id.isEmpty()) {
            id = fallbackId != null ? fallbackId : file.getName().replaceAll("\\.plugin$|\\.py$", "");
        }
        info.setId(id);
        info.setName(name != null && !name.isEmpty() ? name : id);
        info.setDescription(desc != null ? desc : "");
        info.setAuthor(author != null ? author : "");
        info.setVersion(version != null && !version.isEmpty() ? version : "1.0.0");
        if (minVer != null && !minVer.isEmpty()) {
            info.setMinClientVersion(minVer);
        }
        info.setMainClass("python:" + file.getName());
        return info;
    }

    private static String extractMeta(String source, String varName) {
        Pattern p = Pattern.compile("(?m)^\\s*" + Pattern.quote(varName) + "\\s*=\\s*([\"'])(.*?)\\1");
        Matcher m = p.matcher(source);
        if (m.find()) {
            return m.group(2).trim();
        }
        // Also support triple-quoted strings for __description__
        Pattern p3 = Pattern.compile("(?s)^\\s*" + Pattern.quote(varName) + "\\s*=\\s*(\"\"\"|''')(.*?)\\1", Pattern.MULTILINE);
        Matcher m3 = p3.matcher(source);
        if (m3.find()) {
            return m3.group(2).trim();
        }
        return null;
    }

    public static String readFileUtf8(File file) throws IOException {
        try (FileInputStream fis = new FileInputStream(file);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int r;
            while ((r = fis.read(buf)) != -1) {
                bos.write(buf, 0, r);
            }
            return bos.toString("UTF-8");
        }
    }

    public File getEntryFile() {
        return entryFile;
    }

    public File getPluginDir() {
        return pluginDir;
    }

    @Override
    public void onLoad(PluginContext context) throws Exception {
        this.context = context;
        if (!PythonEngine.ensureInitialized()) {
            throw new IllegalStateException("Embedded Python runtime failed to initialize");
        }

        if (pluginDir != null && pluginDir.isDirectory()) {
            PythonEngine.addSearchDir(pluginDir);
            PythonEngine.setActivePluginDir(pluginDir);
        }

        String source = readFileUtf8(entryFile);
        String err = PythonEngine.exec(source, entryFile.getName(), moduleName);
        if (err != null) {
            throw new IllegalStateException("Python syntax/load error: " + err);
        }

        // Find BasePlugin subclass in module and instantiate _plugin_instance
        String initScript =
                "from base_plugin import BasePlugin as _TTBasePlugin\n" +
                "_plugin_instance = None\n" +
                "for _k, _v in list(globals().items()):\n" +
                "    if isinstance(_v, type) and issubclass(_v, _TTBasePlugin) and _v is not _TTBasePlugin:\n" +
                "        _plugin_instance = _v()\n" +
                "        break\n" +
                "if _plugin_instance is not None:\n" +
                "    _plugin_instance.id = " + pyQuote(info.getId()) + "\n" +
                "    _plugin_instance.on_plugin_load()\n";

        err = PythonEngine.exec(initScript, entryFile.getName(), moduleName);
        if (err != null) {
            throw new IllegalStateException("on_plugin_load failed: " + err);
        }

        loadedInVm = true;
        if (context != null) {
            context.registerEventListener(this);
        }
    }

    @Override
    public void onEnable() throws Exception {
        callHook("if _plugin_instance is not None: _plugin_instance.on_enable()");
    }

    @Override
    public void onDisable() throws Exception {
        callHook("if _plugin_instance is not None: _plugin_instance.on_disable()");
    }

    @Override
    public void onUnload() throws Exception {
        if (context != null) {
            context.unregisterEventListener(this);
        }
        if (loadedInVm) {
            callHook("if _plugin_instance is not None: _plugin_instance.on_plugin_unload()");
        }
        if (pluginDir != null) {
            PythonEngine.removeSearchDir(pluginDir);
        }
    }

    @Override
    public PluginInfo getInfo() {
        return info;
    }

    public boolean dispatchCommand(PluginCommandSender sender, String command, String[] args) {
        if (!loadedInVm) return false;
        com.google.gson.JsonObject sObj = new com.google.gson.JsonObject();
        sObj.addProperty("is_local", sender.isLocalUser());
        sObj.addProperty("user_id", sender.getSenderUserId());
        sObj.addProperty("channel_id", sender.getChannelId());
        String senderJson = GSON.toJson(sObj);
        String argsJson = GSON.toJson(args != null ? args : new String[0]);

        String expr = "_plugin_instance._dispatch_command(" +
                pyQuote(command) + ", " + pyQuote(senderJson) + ", " + pyQuote(argsJson) +
                ") if _plugin_instance is not None else False";
        String res = PythonEngine.eval(expr, moduleName);
        return "OK:true".equalsIgnoreCase(res);
    }

    public void dispatchAction(String actionId) {
        if (!loadedInVm) {
            showUiError("Плагин не загружен в Python VM");
            return;
        }
        String err = PythonEngine.exec(
                "if _plugin_instance is not None: _plugin_instance._dispatch_action(" + pyQuote(actionId) + ")",
                entryFile.getName(),
                moduleName
        );
        if (err != null) {
            Log.e(TAG, "Action error in " + info.getId() + ": " + err);
            showUiError("Ошибка плагина: " + err);
        }
    }

    private void showUiError(String msg) {
        Context uiCtx = PluginManager.getInstance().getUiContext();
        if (uiCtx != null) {
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                try {
                    new com.google.android.material.dialog.MaterialAlertDialogBuilder(uiCtx)
                            .setTitle(info.getName())
                            .setMessage(msg)
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                } catch (Throwable t) {
                    android.widget.Toast.makeText(uiCtx, msg, android.widget.Toast.LENGTH_LONG).show();
                }
            });
        }
    }

    public void dispatchTimer(String timerId) {
        if (!loadedInVm) return;
        callHook("if _plugin_instance is not None: _plugin_instance._dispatch_timer(" + pyQuote(timerId) + ")");
    }

    public String dispatchUi(String callbackId, String payload) {
        if (!loadedInVm) return "";
        String expr = "_plugin_instance._dispatch_ui(" + pyQuote(callbackId) + ", " + pyQuote(payload) + ") if _plugin_instance is not None else ''";
        String res = PythonEngine.eval(expr, moduleName);
        if (res != null && res.startsWith("OK:")) {
            return res.substring(3);
        }
        return res != null ? res : "";
    }

    // Event listener forwarding
    @Override
    public void onConnectSuccess() {
        callHook("if _plugin_instance is not None: _plugin_instance.on_connect_success()");
    }

    @Override
    public void onConnectFailed() {
        callHook("if _plugin_instance is not None: _plugin_instance.on_connect_failed()");
    }

    @Override
    public void onConnectionLost() {
        callHook("if _plugin_instance is not None: _plugin_instance.on_connection_lost()");
    }

    @Override
    public void onLoggedOn(User myUser) {
        String uJson = myUser != null ? GSON.toJson(PythonBridge.userToJson(myUser)) : "null";
        callHook("import json\nif _plugin_instance is not None: _plugin_instance.on_logged_on(json.loads(" + pyQuote(uJson) + "))");
    }

    @Override
    public void onLoggedOut() {
        callHook("if _plugin_instance is not None: _plugin_instance.on_logged_out()");
    }

    @Override
    public boolean onTextMessageReceived(TextMessage message) {
        if (!loadedInVm || message == null) return false;
        String mJson = GSON.toJson(PythonBridge.messageToJson(message));
        String expr = "__import__('json').loads(" + pyQuote(mJson) + ")";
        String call = "_plugin_instance.on_text_message_received(" + expr + ") if _plugin_instance is not None else False";
        String res = PythonEngine.eval(call, moduleName);
        return "OK:true".equalsIgnoreCase(res);
    }

    @Override
    public boolean onTextMessageSending(TextMessage message) {
        if (!loadedInVm || message == null) return false;
        String mJson = GSON.toJson(PythonBridge.messageToJson(message));
        String expr = "__import__('json').loads(" + pyQuote(mJson) + ")";
        String call = "_plugin_instance.on_text_message_sending(" + expr + ") if _plugin_instance is not None else False";
        String res = PythonEngine.eval(call, moduleName);
        return "OK:true".equalsIgnoreCase(res);
    }

    @Override
    public void onChannelJoined(Channel channel) {
        String cJson = channel != null ? GSON.toJson(PythonBridge.channelToJson(channel)) : "null";
        callHook("import json\nif _plugin_instance is not None: _plugin_instance.on_channel_joined(json.loads(" + pyQuote(cJson) + "))");
    }

    @Override
    public void onChannelLeft(Channel channel) {
        String cJson = channel != null ? GSON.toJson(PythonBridge.channelToJson(channel)) : "null";
        callHook("import json\nif _plugin_instance is not None: _plugin_instance.on_channel_left(json.loads(" + pyQuote(cJson) + "))");
    }

    @Override
    public void onUserJoined(User user) {
        String uJson = user != null ? GSON.toJson(PythonBridge.userToJson(user)) : "null";
        callHook("import json\nif _plugin_instance is not None: _plugin_instance.on_user_joined(json.loads(" + pyQuote(uJson) + "))");
    }

    @Override
    public void onUserLeft(User user) {
        String uJson = user != null ? GSON.toJson(PythonBridge.userToJson(user)) : "null";
        callHook("import json\nif _plugin_instance is not None: _plugin_instance.on_user_left(json.loads(" + pyQuote(uJson) + "))");
    }

    @Override
    public void onUserSpeaking(User user, boolean speaking) {
        String uJson = user != null ? GSON.toJson(PythonBridge.userToJson(user)) : "null";
        callHook("import json\nif _plugin_instance is not None: _plugin_instance.on_user_speaking(json.loads(" + pyQuote(uJson) + "), " + (speaking ? "True" : "False") + ")");
    }

    @Override
    public void onVoiceTransmissionStateChanged(boolean transmitting) {
        callHook("if _plugin_instance is not None: _plugin_instance.on_voice_transmission_state_changed(" + (transmitting ? "True" : "False") + ")");
    }

    private void callHook(String code) {
        if (!loadedInVm) return;
        String err = PythonEngine.exec(code, entryFile.getName(), moduleName);
        if (err != null) {
            Log.e(TAG, "Error in plugin " + info.getId() + ": " + err);
        }
    }

    private static String pyQuote(String s) {
        if (s == null) return "''";
        return "'" + s.replace("\\", "\\\\")
                .replace("'", "\\'")
                .replace("\n", "\\n")
                .replace("\r", "\\r") + "'";
    }
}
