package org.nekit.ttproplus.plugin;

import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * JNI bridge to the embedded PocketPy Python 3 interpreter (libttpython.so).
 */
public class PythonEngine {
    private static final String TAG = "PythonEngine";

    private static volatile boolean libraryLoaded = false;
    private static volatile boolean initialized = false;
    private static final List<File> searchDirs = new CopyOnWriteArrayList<>();
    private static volatile File activePluginDir = null;

    public interface BridgeHandler {
        String handleCall(String op, String pluginId, String arg1, String arg2, String arg3);
        void handlePrint(String text);
    }

    private static volatile BridgeHandler bridgeHandler;

    public static void setBridgeHandler(BridgeHandler handler) {
        bridgeHandler = handler;
    }

    public static void setActivePluginDir(File dir) {
        activePluginDir = dir;
    }

    public static void addSearchDir(File dir) {
        if (dir != null && dir.isDirectory() && !searchDirs.contains(dir)) {
            searchDirs.add(dir);
        }
    }

    public static void removeSearchDir(File dir) {
        if (dir != null) {
            searchDirs.remove(dir);
        }
    }

    public static synchronized boolean ensureInitialized() {
        if (initialized) return true;
        try {
            if (!libraryLoaded) {
                System.loadLibrary("ttpython");
                libraryLoaded = true;
            }
            if (nativeInit()) {
                installBuiltinModules();
                initialized = true;
                Log.i(TAG, "PythonEngine initialized successfully");
                return true;
            }
        } catch (Throwable t) {
            Log.e(TAG, "Failed to initialize PythonEngine", t);
        }
        return false;
    }

    public static boolean isAvailable() {
        return ensureInitialized();
    }

    private static void installBuiltinModules() {
        // 1. tt module (TeamTalk & UI bridge)
        String ttPy =
                "import _tt_native\n" +
                "import json\n" +
                "\n" +
                "def _call(op, pid='', a1='', a2='', a3=''):\n" +
                "    return _tt_native.call(str(op), str(pid), str(a1) if a1 is not None else '', str(a2) if a2 is not None else '', str(a3) if a3 is not None else '')\n" +
                "\n" +
                "def _call_json(op, pid='', a1='', a2='', a3=''):\n" +
                "    raw = _call(op, pid, a1, a2, a3)\n" +
                "    if not raw:\n" +
                "        return None\n" +
                "    return json.loads(raw)\n" +
                "\n" +
                "def log(msg, pid='python'):\n" +
                "    _call('log', pid, str(msg))\n" +
                "\n" +
                "def toast(msg, pid='python'):\n" +
                "    _call('toast', pid, str(msg))\n" +
                "\n" +
                "def alert(title, msg, pid='python'):\n" +
                "    _call('alert', pid, str(title), str(msg))\n" +
                "\n" +
                "def send_channel_message(text, pid='python'):\n" +
                "    _call('send_channel_msg', pid, str(text))\n" +
                "\n" +
                "def send_user_message(user_id, text, pid='python'):\n" +
                "    _call('send_user_msg', pid, str(user_id), str(text))\n" +
                "\n" +
                "def send_broadcast_message(text, pid='python'):\n" +
                "    _call('send_broadcast_msg', pid, str(text))\n" +
                "\n" +
                "def join_channel(channel_id, password='', pid='python'):\n" +
                "    _call('join_channel', pid, str(channel_id), str(password or ''))\n" +
                "\n" +
                "def leave_channel(pid='python'):\n" +
                "    _call('leave_channel', pid)\n" +
                "\n" +
                "def get_my_user(pid='python'):\n" +
                "    return _call_json('get_my_user', pid)\n" +
                "\n" +
                "def get_users(pid='python'):\n" +
                "    return _call_json('get_users', pid) or []\n" +
                "\n" +
                "def get_channels(pid='python'):\n" +
                "    return _call_json('get_channels', pid) or []\n" +
                "\n" +
                "def get_current_channel(pid='python'):\n" +
                "    return _call_json('get_current_channel', pid)\n" +
                "\n" +
                "def get_plugin_dir(pid='python'):\n" +
                "    return _call('get_plugin_dir', pid)\n" +
                "\n" +
                "def get_data_dir(pid='python'):\n" +
                "    return _call('get_data_dir', pid)\n" +
                "\n" +
                "def pref_get(key, default=None, pid='python'):\n" +
                "    res = _call_json('pref_get', pid, str(key))\n" +
                "    if res is None or not res.get('found'):\n" +
                "        return default\n" +
                "    return res.get('value', default)\n" +
                "\n" +
                "def pref_set(key, value, pid='python'):\n" +
                "    _call('pref_set', pid, str(key), json.dumps(value))\n" +
                "\n" +
                "def run_async(fn_name, pid='python', delay_ms=0):\n" +
                "    _call('schedule', pid, str(fn_name), str(delay_ms))\n" +
                "\n" +
                "def get_app_state(pid='python'):\n" +
                "    return _call_json('app_get_state', pid) or {}\n" +
                "\n" +
                "def list_app_settings(pid='python'):\n" +
                "    return _call_json('app_pref_list', pid) or {}\n" +
                "\n" +
                "def get_app_setting(key, pid='python'):\n" +
                "    return _call_json('app_pref_get', pid, str(key))\n" +
                "\n" +
                "def set_app_setting(key, value, val_type='auto', pid='python'):\n" +
                "    return _call_json('app_pref_set', pid, str(key), json.dumps(value), str(val_type))\n" +
                "\n" +
                "def set_nickname(nickname, pid='python'):\n" +
                "    _call('set_nickname', pid, str(nickname))\n" +
                "\n" +
                "def set_status(mode, msg='', pid='python'):\n" +
                "    _call('set_status', pid, str(mode), str(msg))\n" +
                "\n" +
                "def set_mute(muted, pid='python'):\n" +
                "    _call('set_mute', pid, '1' if muted else '0')\n" +
                "\n" +
                "def disconnect(pid='python'):\n" +
                "    _call('disconnect', pid)\n" +
                "\n" +
                "def kick_user(user_id, channel_id=0, pid='python'):\n" +
                "    _call('kick_user', pid, str(user_id), str(channel_id))\n" +
                "\n" +
                "def ban_user(user_id, channel_id=0, pid='python'):\n" +
                "    _call('ban_user', pid, str(user_id), str(channel_id))\n" +
                "\n" +
                "def move_user(user_id, channel_id, pid='python'):\n" +
                "    _call('move_user', pid, str(user_id), str(channel_id))\n" +
                "\n" +
                "def remove_channel(channel_id, pid='python'):\n" +
                "    _call('remove_channel', pid, str(channel_id))\n" +
                "\n" +
                "def install_plugin_code(filename, code, pid='python'):\n" +
                "    return _call_json('plugin_install_code', pid, str(filename), str(code))\n" +
                "\n" +
                "def list_plugins(pid='python'):\n" +
                "    return _call_json('plugin_list', pid) or []\n" +
                "\n" +
                "def toggle_plugin(plugin_id, enabled, pid='python'):\n" +
                "    return _call_json('plugin_toggle', pid, str(plugin_id), '1' if enabled else '0')\n" +
                "\n" +
                "def delete_plugin(plugin_id, pid='python'):\n" +
                "    return _call_json('plugin_delete', pid, str(plugin_id))\n";

        String err = nativeExec(ttPy, "tt.py", "tt");
        if (err != null) Log.e(TAG, "Error loading tt.py: " + err);

        // 2. http module (Full HTTP/HTTPS networking via Android HttpURLConnection)
        String httpPy =
                "import _tt_native\n" +
                "import json\n" +
                "\n" +
                "def request(method, url, headers=None, body=None, timeout=None):\n" +
                "    payload = {\n" +
                "        'method': str(method).upper(),\n" +
                "        'url': str(url),\n" +
                "        'headers': headers or {},\n" +
                "        'body': body if body is None or isinstance(body, str) else json.dumps(body),\n" +
                "    }\n" +
                "    if timeout is not None:\n" +
                "        payload['timeout'] = int(timeout * 1000)\n" +
                "    raw = _tt_native.call('http_request', '', json.dumps(payload), '', '')\n" +
                "    if not raw:\n" +
                "        return {'ok': False, 'status': 0, 'text': '', 'error': 'Empty bridge response'}\n" +
                "    return json.loads(raw)\n" +
                "\n" +
                "def get(url, headers=None, timeout=None):\n" +
                "    return request('GET', url, headers=headers, timeout=timeout)\n" +
                "\n" +
                "def post(url, body=None, headers=None, timeout=None):\n" +
                "    return request('POST', url, headers=headers, body=body, timeout=timeout)\n" +
                "\n" +
                "def put(url, body=None, headers=None, timeout=None):\n" +
                "    return request('PUT', url, headers=headers, body=body, timeout=timeout)\n" +
                "\n" +
                "def delete(url, headers=None, timeout=None):\n" +
                "    return request('DELETE', url, headers=headers, timeout=timeout)\n" +
                "\n" +
                "def download(url, dest_path, headers=None, timeout=None):\n" +
                "    payload = {'url': str(url), 'dest': str(dest_path), 'headers': headers or {}}\n" +
                "    if timeout is not None:\n" +
                "        payload['timeout'] = int(timeout * 1000)\n" +
                "    raw = _tt_native.call('http_download', '', json.dumps(payload), '', '')\n" +
                "    return json.loads(raw) if raw else {'ok': False, 'error': 'Empty response'}\n" +
                "\n" +
                "def upload(url, file_path, field_name='file', headers=None, timeout=None):\n" +
                "    payload = {'url': str(url), 'path': str(file_path), 'field': str(field_name), 'headers': headers or {}}\n" +
                "    if timeout is not None:\n" +
                "        payload['timeout'] = int(timeout * 1000)\n" +
                "    raw = _tt_native.call('http_upload', '', json.dumps(payload), '', '')\n" +
                "    return json.loads(raw) if raw else {'ok': False, 'error': 'Empty response'}\n";

        err = nativeExec(httpPy, "http.py", "http");
        if (err != null) Log.e(TAG, "Error loading http.py: " + err);

        // 3. shell module (Binary / process execution)
        String shellPy =
                "import _tt_native\n" +
                "import json\n" +
                "\n" +
                "def run(cmd, cwd=None, timeout=None):\n" +
                "    payload = {'cmd': cmd, 'cwd': cwd or ''}\n" +
                "    if timeout is not None:\n" +
                "        payload['timeout'] = int(timeout * 1000)\n" +
                "    raw = _tt_native.call('shell_run', '', json.dumps(payload), '', '')\n" +
                "    return json.loads(raw) if raw else {'returncode': -1, 'stdout': '', 'stderr': 'Bridge error'}\n" +
                "\n" +
                "def exec(cmd, cwd=None):\n" +
                "    return run(cmd, cwd=cwd)\n";

        err = nativeExec(shellPy, "shell.py", "shell");
        if (err != null) Log.e(TAG, "Error loading shell.py: " + err);

        // 4. media module (Audio playback for sounds in plugin folder)
        String mediaPy =
                "import _tt_native\n" +
                "import json\n" +
                "\n" +
                "def play_sound(path, volume=1.0):\n" +
                "    raw = _tt_native.call('media_play', '', str(path), str(volume), '')\n" +
                "    return json.loads(raw) if raw else {'ok': False}\n" +
                "\n" +
                "def stop_sound():\n" +
                "    _tt_native.call('media_stop', '', '', '', '')\n";

        err = nativeExec(mediaPy, "media.py", "media");
        if (err != null) Log.e(TAG, "Error loading media.py: " + err);

        // 5. fs module (File system helpers)
        String fsPy =
                "import _tt_native\n" +
                "import json\n" +
                "\n" +
                "def read_text(path):\n" +
                "    res = json.loads(_tt_native.call('fs_read', '', str(path), '', ''))\n" +
                "    if not res.get('ok'):\n" +
                "        raise OSError(res.get('error', 'Failed to read file'))\n" +
                "    return res.get('data', '')\n" +
                "\n" +
                "def write_text(path, content):\n" +
                "    res = json.loads(_tt_native.call('fs_write', '', str(path), str(content), ''))\n" +
                "    if not res.get('ok'):\n" +
                "        raise OSError(res.get('error', 'Failed to write file'))\n" +
                "    return True\n" +
                "\n" +
                "def exists(path):\n" +
                "    return _tt_native.call('fs_exists', '', str(path), '', '') == '1'\n" +
                "\n" +
                "def listdir(path):\n" +
                "    raw = _tt_native.call('fs_listdir', '', str(path), '', '')\n" +
                "    return json.loads(raw) if raw else []\n" +
                "\n" +
                "def mkdir(path):\n" +
                "    return _tt_native.call('fs_mkdir', '', str(path), '', '') == '1'\n" +
                "\n" +
                "def remove(path):\n" +
                "    return _tt_native.call('fs_remove', '', str(path), '', '') == '1'\n" +
                "\n" +
                "def join(*parts):\n" +
                "    cleaned = [str(p).rstrip('/') for p in parts if p]\n" +
                "    return '/'.join(cleaned)\n";

        err = nativeExec(fsPy, "fs.py", "fs");
        if (err != null) Log.e(TAG, "Error loading fs.py: " + err);

        // 6. base_plugin module (ExteraGram-style BasePlugin)
        String basePluginPy =
                "import _tt_native\n" +
                "import tt\n" +
                "import json\n" +
                "\n" +
                "class BasePlugin:\n" +
                "    def __init__(self):\n" +
                "        self.id = ''\n" +
                "        self._commands = {}\n" +
                "        self._actions = {}\n" +
                "        self._timers = {}\n" +
                "        self._ui_callbacks = {}\n" +
                "        self._timer_seq = 0\n" +
                "\n" +
                "    def log(self, msg):\n" +
                "        tt.log(msg, self.id)\n" +
                "\n" +
                "    def toast(self, msg):\n" +
                "        tt.toast(msg, self.id)\n" +
                "\n" +
                "    def alert(self, title, msg):\n" +
                "        tt.alert(title, msg, self.id)\n" +
                "\n" +
                "    def send_channel_message(self, text):\n" +
                "        tt.send_channel_message(text, self.id)\n" +
                "\n" +
                "    def send_user_message(self, user_id, text):\n" +
                "        tt.send_user_message(user_id, text, self.id)\n" +
                "\n" +
                "    def send_broadcast_message(self, text):\n" +
                "        tt.send_broadcast_message(text, self.id)\n" +
                "\n" +
                "    def join_channel(self, channel_id, password=''):\n" +
                "        tt.join_channel(channel_id, password, self.id)\n" +
                "\n" +
                "    def leave_channel(self):\n" +
                "        tt.leave_channel(self.id)\n" +
                "\n" +
                "    def get_plugin_dir(self):\n" +
                "        return tt.get_plugin_dir(self.id)\n" +
                "\n" +
                "    def get_data_dir(self):\n" +
                "        return tt.get_data_dir(self.id)\n" +
                "\n" +
                "    def get_setting(self, key, default=None):\n" +
                "        return tt.pref_get(key, default, self.id)\n" +
                "\n" +
                "    def set_setting(self, key, value):\n" +
                "        tt.pref_set(key, value, self.id)\n" +
                "\n" +
                "    def register_command(self, cmd, callback):\n" +
                "        name = str(cmd).lstrip('/').lower()\n" +
                "        self._commands[name] = callback\n" +
                "        _tt_native.call('register_command', self.id, name, '', '')\n" +
                "\n" +
                "    def unregister_command(self, cmd):\n" +
                "        name = str(cmd).lstrip('/').lower()\n" +
                "        self._commands.pop(name, None)\n" +
                "        _tt_native.call('unregister_command', self.id, name, '', '')\n" +
                "\n" +
                "    def register_action(self, action_id, title, callback):\n" +
                "        aid = str(action_id)\n" +
                "        self._actions[aid] = callback\n" +
                "        _tt_native.call('register_action', self.id, aid, str(title), '')\n" +
                "\n" +
                "    def run_async(self, callback, delay_ms=0):\n" +
                "        self._timer_seq += 1\n" +
                "        tid = str(self._timer_seq)\n" +
                "        self._timers[tid] = callback\n" +
                "        _tt_native.call('schedule', self.id, tid, str(int(delay_ms)), '')\n" +
                "\n" +
                "    def _dispatch_command(self, cmd, sender_json, args_json):\n" +
                "        cb = self._commands.get(str(cmd).lower())\n" +
                "        if cb is None:\n" +
                "            return False\n" +
                "        sender = json.loads(sender_json) if sender_json else {}\n" +
                "        args = json.loads(args_json) if args_json else []\n" +
                "        res = cb(sender, cmd, args)\n" +
                "        return True if res is None else bool(res)\n" +
                "\n" +
                "    def _dispatch_action(self, action_id):\n" +
                "        cb = self._actions.get(str(action_id))\n" +
                "        if cb is not None:\n" +
                "            cb()\n" +
                "\n" +
                "    def _dispatch_timer(self, tid):\n" +
                "        cb = self._timers.pop(str(tid), None)\n" +
                "        if cb is not None:\n" +
                "            cb()\n" +
                "\n" +
                "    def show_menu(self, title, items, callback):\n" +
                "        self._timer_seq += 1\n" +
                "        cid = 'ui_' + str(self._timer_seq)\n" +
                "        self._ui_callbacks[cid] = callback\n" +
                "        _tt_native.call('ui_show_menu', self.id, str(title), json.dumps(items), cid)\n" +
                "\n" +
                "    def show_form(self, title, fields, callback):\n" +
                "        self._timer_seq += 1\n" +
                "        cid = 'ui_' + str(self._timer_seq)\n" +
                "        self._ui_callbacks[cid] = callback\n" +
                "        _tt_native.call('ui_show_form', self.id, str(title), json.dumps(fields), cid)\n" +
                "\n" +
                "    def open_chat(self, title, on_message_cb):\n" +
                "        self._timer_seq += 1\n" +
                "        cid = 'chat_' + str(self._timer_seq)\n" +
                "        self._ui_callbacks[cid] = on_message_cb\n" +
                "        _tt_native.call('ui_open_chat', self.id, str(title), cid, '')\n" +
                "\n" +
                "    def chat_log(self, text):\n" +
                "        _tt_native.call('ui_chat_log', self.id, str(text), '', '')\n" +
                "\n" +
                "    def confirm(self, title, message):\n" +
                "        return _tt_native.call('ui_confirm', self.id, str(title), str(message), '') == '1'\n" +
                "\n" +
                "    def _dispatch_ui(self, cid, payload):\n" +
                "        cb = self._ui_callbacks.get(str(cid))\n" +
                "        if cb is None:\n" +
                "            return ''\n" +
                "        res = cb(payload)\n" +
                "        return '' if res is None else str(res)\n" +
                "\n" +
                "    # Lifecycle & Event hooks (override in subclass)\n" +
                "    def on_plugin_load(self): pass\n" +
                "    def on_plugin_unload(self): pass\n" +
                "    def on_enable(self): pass\n" +
                "    def on_disable(self): pass\n" +
                "    def on_connect_success(self): pass\n" +
                "    def on_connect_failed(self): pass\n" +
                "    def on_connection_lost(self): pass\n" +
                "    def on_logged_on(self, user): pass\n" +
                "    def on_logged_out(self): pass\n" +
                "    def on_text_message_received(self, message): return False\n" +
                "    def on_text_message_sending(self, message): return False\n" +
                "    def on_channel_joined(self, channel): pass\n" +
                "    def on_channel_left(self, channel): pass\n" +
                "    def on_user_joined(self, user): pass\n" +
                "    def on_user_left(self, user): pass\n" +
                "    def on_user_speaking(self, user, speaking): pass\n" +
                "    def on_voice_transmission_state_changed(self, transmitting): pass\n";

        err = nativeExec(basePluginPy, "base_plugin.py", "base_plugin");
        if (err != null) Log.e(TAG, "Error loading base_plugin.py: " + err);
    }

    public static String exec(String source, String filename, String moduleName) {
        if (!ensureInitialized()) return "PythonEngine not initialized";
        return nativeExec(source, filename, moduleName);
    }

    public static String eval(String expr, String moduleName) {
        if (!ensureInitialized()) return "ERR:PythonEngine not initialized";
        return nativeEval(expr, moduleName);
    }

    // Called from C JNI
    @SuppressWarnings("unused")
    public static void onNativePrint(String text) {
        BridgeHandler h = bridgeHandler;
        if (h != null) {
            h.handlePrint(text);
        }
    }

    // Called from C JNI for Python `import` statements
    @SuppressWarnings("unused")
    public static byte[] onNativeImport(String path) {
        if (path == null || path.isEmpty()) return null;
        String clean = path.replace('\\', '/');
        if (clean.startsWith("./")) clean = clean.substring(2);

        // Try active plugin directory first, then all registered search dirs
        if (activePluginDir != null) {
            byte[] data = tryReadFromDir(activePluginDir, clean);
            if (data != null) return data;
        }
        for (File dir : searchDirs) {
            byte[] data = tryReadFromDir(dir, clean);
            if (data != null) return data;
        }
        return null;
    }

    private static byte[] tryReadFromDir(File dir, String relPath) {
        if (dir == null || !dir.isDirectory()) return null;
        String[] candidates = relPath.endsWith(".py") || relPath.endsWith(".plugin")
                ? new String[]{relPath}
                : new String[]{relPath + ".py", relPath + "/__init__.py", relPath + ".plugin"};

        for (String c : candidates) {
            File f = new File(dir, c);
            if (f.exists() && f.isFile()) {
                try (InputStream is = new FileInputStream(f);
                     ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[4096];
                    int r;
                    while ((r = is.read(buf)) != -1) {
                        bos.write(buf, 0, r);
                    }
                    return bos.toByteArray();
                } catch (Exception e) {
                    Log.w(TAG, "Failed to read import file " + f.getAbsolutePath(), e);
                }
            }
        }
        return null;
    }

    // Called from C JNI (UTF-8 byte arrays to avoid Modified UTF-8 issues with emojis)
    @SuppressWarnings("unused")
    public static String onNativeCallBytes(byte[] opB, byte[] pidB, byte[] a1B, byte[] a2B, byte[] a3B) {
        String op = opB != null ? new String(opB, StandardCharsets.UTF_8) : "";
        String pid = pidB != null ? new String(pidB, StandardCharsets.UTF_8) : "";
        String a1 = a1B != null ? new String(a1B, StandardCharsets.UTF_8) : "";
        String a2 = a2B != null ? new String(a2B, StandardCharsets.UTF_8) : "";
        String a3 = a3B != null ? new String(a3B, StandardCharsets.UTF_8) : "";
        return onNativeCall(op, pid, a1, a2, a3);
    }

    // Called from C JNI
    @SuppressWarnings("unused")
    public static String onNativeCall(String op, String pluginId, String arg1, String arg2, String arg3) {
        BridgeHandler h = bridgeHandler;
        if (h == null) return "";
        try {
            return h.handleCall(op, pluginId, arg1, arg2, arg3);
        } catch (Throwable t) {
            Log.e(TAG, "Bridge call failed: op=" + op + " pid=" + pluginId, t);
            return "";
        }
    }

    private static native boolean nativeInit();
    private static native String nativeExec(String source, String filename, String moduleName);
    private static native String nativeEval(String expr, String moduleName);
}
