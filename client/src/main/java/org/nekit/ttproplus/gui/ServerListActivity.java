/*
 * Copyright (c) 2005-2018, BearWare.dk
 * 
 * Contact Information:
 *
 * Bjoern D. Rasmussen
 * Kirketoften 5
 * DK-8260 Viby J
 * Denmark
 * Email: contact@bearware.dk
 * Phone: +45 20 20 54 59
 * Web: http://www.bearware.dk
 *
 * This source code is part of the TeamTalk SDK owned by
 * BearWare.dk. Use of this file, or its compiled unit, requires a
 * TeamTalk SDK License Key issued by BearWare.dk.
 *
 * The TeamTalk SDK License Agreement along with its Terms and
 * Conditions are outlined in the file License.txt included with the
 * TeamTalk SDK distribution.
 *
 */

package org.nekit.ttproplus.gui;

import org.nekit.ttproplus.data.ProfileStore;
import org.nekit.ttproplus.backend.ServerHandoff;
import org.nekit.ttproplus.BuildConfig;
import org.nekit.ttproplus.R;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import org.nekit.ttproplus.data.BearWareAccount;
import org.nekit.ttproplus.data.BearWareAccountManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.widget.Button;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.TextUtils;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import androidx.core.content.FileProvider;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.view.ActionMode;
import androidx.core.view.ViewCompat;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.Vector;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import dk.bearware.Constants;
import dk.bearware.TeamTalkBase;
import dk.bearware.User;
import dk.bearware.UserAccount;
import android.preference.PreferenceActivity;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.materialswitch.MaterialSwitch;
import org.nekit.ttproplus.backend.TeamTalkConnection;
import org.nekit.ttproplus.backend.TeamTalkConnectionListener;
import org.nekit.ttproplus.backend.TeamTalkService;
import org.nekit.ttproplus.data.AppInfo;
import org.nekit.ttproplus.data.Permissions;
import org.nekit.ttproplus.data.Preferences;
import org.nekit.ttproplus.data.ServerEntry;
import dk.bearware.events.ClientEventListener;

public class ServerListActivity extends AppCompatActivity
        implements TeamTalkConnectionListener,
        Comparator<ServerEntry>,
        ClientEventListener.OnCmdMyselfLoggedInListener {

    private TeamTalkConnection mConnection;
    private ServerEntry serverentry;

    private ServerListAdapter adapter;
    private RecyclerView recyclerView;
    private EditText searchEditText;
    private TextView emptyView;
    private ExecutorService executorService;
    private AlertDialog connectingDialog;
    private volatile boolean isConnectionCancelled = false;
    
    private final Map<String, Long> pingCache = new ConcurrentHashMap<>();
    private final Map<String, Long> pingTimestamp = new ConcurrentHashMap<>();
    private final Set<String> inFlightPings = Collections.synchronizedSet(new HashSet<>());
    private ExecutorService pingExecutor;
    
    private final Vector<ServerEntry> servers = new Vector<>();

    private static final String TAG = "bearware";
    private SharedPreferences serverPreferences;
    private static final int MANAGE_PROFILES = 4628;
    private String resumeAfterSwitch;
    private String managerSelection;
    private boolean listVisible;
    private boolean changingServer;
    private boolean profileRecreation;
    private final Runnable renderServers = this::refreshConnections;

    private void refreshConnections() {
        TeamTalkService service = getService();
        if (!listVisible || isFinishing() || changingServer || service == null) return;
        if (managerSelection != null) {
            String id = managerSelection;
            managerSelection = null;
            if (service.backgroundLabel(id) != null) resumeProfile(id);
            else switchProfile(id);
            if (changingServer) return;
        }
        ServerSwitcher.render(this, service, false, this::openConnection);
        ServerHandoff request = service.switches.take();
        if (request != null) openConnection(request.target, request.connected);
    }

    private void openConnection(String id, boolean connected) {
        if (changingServer || isFinishing()) return;
        if (id == null) {
            manageProfiles(true);
        } else if (connected) {
            if (getService() == null || getService().backgroundLabel(id) == null) {
                Toast.makeText(this, R.string.multi_lost, Toast.LENGTH_SHORT).show();
                return;
            }
            resumeProfile(id);
        } else if (!new ProfileStore(this).current().equals(id)) {
            switchProfile(id);
        } else if (bottomNavigation != null) {
            bottomNavigation.setSelectedItemId(R.id.nav_tab_servers);
        }
    }

    private void manageProfiles(boolean create) {
        startActivityForResult(new Intent(this, ProfileManagerActivity.class).putExtra("create", create), MANAGE_PROFILES);
    }

    private static final int REQUEST_EDITSERVER = 1;
    private static final int REQUEST_NEWSERVER = 2;
    private static final int REQUEST_IMPORT_SERVERLIST = 3;
    private static final int REQUEST_JOINCODE = 4;
    private static final int REQUEST_BEARWARE = 6;
    private static final String POSITION_NAME = "pos";

    private BottomNavigationView bottomNavigation;
    private View tabLayoutServers;
    private View tabLayoutSettings;
    private View tabLayoutProfile;
    private ExtendedFloatingActionButton fabAddServer;

    private TextView profileHeroNickname;
    private TextView profileHeroStatus;
    private TextView profileValueNickname;
    private TextView profileValueStatusmsg;
    private TextView profileValueGender;
    private MaterialSwitch switchProfileGender;
    private TextView profileValueBearware;
    private TextView profileValueClientname;

    private String appliedTheme;
    private String appliedAccent;
    private ActionMode mActionMode;

    private void updateActionModeTitle() {
        if (mActionMode != null && adapter != null) {
            int count = adapter.getSelectedCount();
            mActionMode.setTitle(getString(R.string.bulk_servers_selected_count, count));
            mActionMode.invalidate();
        }
    }

    private final ActionMode.Callback actionModeCallback = new ActionMode.Callback() {
        @Override
        public boolean onCreateActionMode(ActionMode mode, Menu menu) {
            mActionMode = mode;
            mode.getMenuInflater().inflate(R.menu.menu_server_selection, menu);
            return true;
        }

        @Override
        public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
            if (adapter != null && menu != null) {
                int count = adapter.getSelectedCount();
                MenuItem editItem = menu.findItem(R.id.action_cab_edit);
                if (editItem != null) {
                    editItem.setVisible(count == 1);
                }
                MenuItem exportItem = menu.findItem(R.id.action_cab_export);
                if (exportItem != null) {
                    int resId = (count == 1) ? R.string.action_exportsrv : R.string.action_export_serverlist;
                    exportItem.setTitle(resId);
                    androidx.core.view.MenuItemCompat.setContentDescription(exportItem, getString(resId));
                    androidx.core.view.MenuItemCompat.setTooltipText(exportItem, getString(resId));
                }
            }
            return true;
        }

        @Override
        public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
            if (adapter == null) return false;
            int itemId = item.getItemId();
            List<ServerEntry> selected = adapter.getSelectedServers();

            if (itemId == R.id.action_cab_ping) {
                if (selected.isEmpty()) {
                    Toast.makeText(ServerListActivity.this, R.string.bulk_servers_none_selected, Toast.LENGTH_SHORT).show();
                } else {
                    performBulkServerPing(selected);
                }
                return true;
            } else if (itemId == R.id.action_cab_edit) {
                if (selected.size() == 1) {
                    ServerEntry entry = selected.get(0);
                    int pos = servers.indexOf(entry);
                    Intent intent = new Intent(ServerListActivity.this, ServerEntryActivity.class);
                    startActivityForResult(Utils.putServerEntry(intent, entry).putExtra(POSITION_NAME, pos), REQUEST_EDITSERVER);
                    mode.finish();
                }
                return true;
            } else if (itemId == R.id.action_cab_export) {
                if (selected.isEmpty()) {
                    Toast.makeText(ServerListActivity.this, R.string.bulk_servers_none_selected, Toast.LENGTH_SHORT).show();
                } else {
                    performBulkServerExport(selected);
                    mode.finish();
                }
                return true;
            } else if (itemId == R.id.action_cab_delete) {
                if (selected.isEmpty()) {
                    Toast.makeText(ServerListActivity.this, R.string.bulk_servers_none_selected, Toast.LENGTH_SHORT).show();
                } else {
                    performBulkServerDelete(selected, mode);
                }
                return true;
            } else if (itemId == R.id.action_cab_select_all) {
                adapter.toggleSelectAll();
                mode.invalidate();
                return true;
            }
            return false;
        }

        @Override
        public void onDestroyActionMode(ActionMode mode) {
            mActionMode = null;
            if (adapter != null) {
                adapter.exitSelectionMode();
            }
        }
    };

    @Override
    public void onBackPressed() {
        if (mActionMode != null) {
            mActionMode.finish();
            return;
        }
        if (bottomNavigation != null && bottomNavigation.getSelectedItemId() != R.id.nav_tab_servers) {
            bottomNavigation.setSelectedItemId(R.id.nav_tab_servers);
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeHelper.applyTheme(this);
        this.appliedTheme = ProfileStore.settings(this).getString(ThemeHelper.THEME_PREF_KEY, "dark");
        this.appliedAccent = ProfileStore.settings(this).getString(ThemeHelper.ACCENT_COLOR_PREF_KEY, "blue") + "_" + ProfileStore.settings(this).getString(ThemeHelper.ACCENT_COLOR_CUSTOM_HEX_KEY, "");
        super.onCreate(savedInstanceState);

        mConnection = new TeamTalkConnection(this);

        if (savedInstanceState != null) {
            resumeAfterSwitch = savedInstanceState.getString("resumeAfterSwitch");
            managerSelection = savedInstanceState.getString("managerSelection");
        }
        serverPreferences = ProfileStore.servers(this);
        setContentView(R.layout.activity_server_list);
        EdgeToEdgeHelper.enableEdgeToEdge(this);

        initializeViews();
        setupRecyclerView();
        setupSearch();
        synchronized (servers) {
            loadLocalServers();
        }
        setTitle(R.string.title_activity_server_list);
        executorService = Executors.newFixedThreadPool(2);
        pingExecutor = Executors.newFixedThreadPool(4);

        // Check for app updates from GitHub Releases
        AppUpdateManager.checkUpdate(this, false);

        // Show welcome screen on first launch
        SharedPreferences appPrefs = ProfileStore.settings(this);
        if (!appPrefs.getBoolean(Preferences.PREF_WELCOME_SHOWN, false)) {
            Intent welcomeIntent = new Intent(this, WelcomeActivity.class);
            startActivity(welcomeIntent);
        }
    }

    private void initializeViews() {
        recyclerView = findViewById(R.id.servers_recycler_view);
        searchEditText = findViewById(R.id.search_edit_text);
        emptyView = findViewById(R.id.empty_view);

        fabAddServer = findViewById(R.id.fab_add_server);
        if (fabAddServer != null) {
            fabAddServer.setOnClickListener(v -> {
                Intent edit = new Intent(this, ServerEntryActivity.class);
                startActivityForResult(edit, REQUEST_NEWSERVER);
            });
        }
        View btnClearSearch = findViewById(R.id.btn_clear_search);
        if (btnClearSearch != null) {
            btnClearSearch.setOnClickListener(v -> {
                if (searchEditText != null) {
                    searchEditText.setText("");
                }
            });
        }

        tabLayoutServers = findViewById(R.id.tab_layout_servers);
        tabLayoutSettings = findViewById(R.id.tab_layout_settings);
        tabLayoutProfile = findViewById(R.id.tab_layout_profile);
        bottomNavigation = findViewById(R.id.bottom_navigation_server_list);

        if (bottomNavigation != null && fabAddServer != null) {
            bottomNavigation.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                int barHeight = bottom - top;
                if (barHeight > 0) {
                    ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) fabAddServer.getLayoutParams();
                    int marginAbove = (int) (16 * getResources().getDisplayMetrics().density);
                    int desiredMargin = barHeight + marginAbove;
                    if (lp.bottomMargin != desiredMargin) {
                        lp.bottomMargin = desiredMargin;
                        fabAddServer.setLayoutParams(lp);
                    }
                }
            });
        }

        setupBottomNavigation();
        setupSettingsTab();
        setupProfileTab();
    }

    private void setupRecyclerView() {
        adapter = new ServerListAdapter();
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        recyclerView.setAdapter(adapter);
        recyclerView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                ExtendedFloatingActionButton fab = findViewById(R.id.fab_add_server);
                if (fab != null) {
                    if (dy > 4 && fab.isExtended()) {
                        fab.shrink();
                    } else if (dy < -4 && !fab.isExtended()) {
                        fab.extend();
                    }
                }
            }
        });
        updateEmptyView();
    }

    private void setupSearch() {
        View btnClearSearch = findViewById(R.id.btn_clear_search);
        searchEditText.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (btnClearSearch != null) {
                    btnClearSearch.setVisibility(s != null && s.length() > 0 ? View.VISIBLE : View.GONE);
                }
                adapter.filter(s != null ? s.toString() : "");
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });
    }

    private void updateEmptyView() {
        if (adapter == null) return;
        boolean isEmpty = adapter.getItemCount() == 0;
        emptyView.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
        recyclerView.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
    }

    TeamTalkService getService() {
        return mConnection != null ? mConnection.getService() : null;
    }

    TeamTalkBase getClient() {
        TeamTalkService service = getService();
        return service != null ? service.getTTInstance() : null;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (serverPreferences != ProfileStore.servers(this)) {
            if (!profileRecreation) recreate();
            return;
        }

        String currentTheme = ProfileStore.settings(this).getString(ThemeHelper.THEME_PREF_KEY, "dark");
        if (this.appliedTheme != null && !this.appliedTheme.equals(currentTheme)) {
            this.appliedTheme = currentTheme;
            recreate();
            return;
        }

        String currentAccent = ProfileStore.settings(this).getString(ThemeHelper.ACCENT_COLOR_PREF_KEY, "blue") + "_" + ProfileStore.settings(this).getString(ThemeHelper.ACCENT_COLOR_CUSTOM_HEX_KEY, "");
        if (this.appliedAccent != null && !this.appliedAccent.equals(currentAccent)) {
            this.appliedAccent = currentAccent;
            recreate();
            return;
        }

        handleIncomingIntent(getIntent());

        synchronized (servers) {
            servers.clear();
            loadLocalServers();
        }
        if (adapter != null) {
            adapter.updateServers();
        }
        updateProfileUI();
        listVisible = true;
        changingServer = false;
        if (mConnection.isBound() && getService() != null) getService().switches.observe(renderServers);

        if (mConnection.isBound()) {
            if (getService() != null && getService().getEventHandler() != null) {
                getService().getEventHandler().registerOnCmdMyselfLoggedIn(this, true);
            }

            // Connect to server if 'serverentry' is specified.
            // Connection to server is either started here or in onServiceConnected()
            if (this.serverentry != null) {
                if (getService() != null) {
                    getService().resetState();
                }
                if (getClient() != null) {
                    getClient().closeSoundInputDevice();
                    getClient().closeSoundOutputDevice();
                }
                connectToServerAsync(this.serverentry);
            }
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_VIEW.equals(action)) {
            Uri uri = intent.getData();
            if (uri != null) {
                intent.setData(null);
                loadServerFromUri(uri);
            }
        } else if (Intent.ACTION_SEND.equals(action)) {
            Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri != null) {
                intent.removeExtra(Intent.EXTRA_STREAM);
                loadServerFromUri(uri);
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("resumeAfterSwitch", resumeAfterSwitch);
        outState.putString("managerSelection", managerSelection);
    }

    @Override
    protected void onPause() {
        listVisible = false;
        if (getService() != null) getService().switches.remove(renderServers);
        super.onPause();
        if (mConnection.isBound())
            getService().getEventHandler().unregisterListener(this);
    }

    @Override
    protected void onStart() {
        super.onStart();

        if (serverentry != null) {
            saveServers();
        }

        // The setup wizard explains optional permissions before requesting them.
        if (ProfileStore.settings(this).getBoolean(Preferences.PREF_WELCOME_SHOWN, false)) {
            Permissions.POST_NOTIFICATIONS.request(this);
            Permissions.RECORD_AUDIO.request(this);
        }
        Permissions.INTERNET.request(this);
        Permissions.MODIFY_AUDIO_SETTINGS.request(this);

        // Bind to LocalService if not already
        if (!mConnection.isBound()) {
            Intent intent = new Intent(getApplicationContext(), TeamTalkService.class);
            if (!bindService(intent, mConnection, Context.BIND_AUTO_CREATE))
                Log.e(TAG, "Failed to bind to TeamTalk service");
            else
                startService(intent);
        }
    }

    @Override
    protected void onStop() {
        super.onStop();

        if (connectingDialog != null && connectingDialog.isShowing() && isFinishing()) {
            cancelConnection();
        }

        if (isFinishing() && mConnection.isBound()) {
            boolean isConnected = getClient() != null && (getClient().getFlags() & 1) != 0;
            if (!isConnected && !getService().hasBackgroundServers()) {
                // Unbind and stop service only if not connected to server
                getService().resetState();
                onServiceDisconnected(getService());
                stopService(new Intent(getApplicationContext(), TeamTalkService.class));
            }
            unbindService(mConnection);
            mConnection.setBound(false);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        if (executorService != null) {
            executorService.shutdown();
        }
        if (pingExecutor != null) {
            pingExecutor.shutdownNow();
        }

        // Unbind from the service
        if (mConnection.isBound()) {
            Log.d(TAG, "Unbinding TeamTalk service");
            onServiceDisconnected(getService());
            unbindService(mConnection);
            mConnection.setBound(false);
        }

        Log.d(TAG, "Activity destroyed " + this.hashCode());
    }


    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == MANAGE_PROFILES) {
            if (resultCode == RESULT_OK && data != null) {
                managerSelection = data.getStringExtra("profileId");
                if (listVisible) refreshConnections();
            }
            return;
        }
        switch (requestCode) {
            case REQUEST_NEWSERVER :
                if(resultCode == RESULT_OK) {
                    ServerEntry entry = Utils.getServerEntry(data);
                    if(entry != null) {
                        servers.add(entry);
                        Collections.sort(servers, this);
                        adapter.updateServers();
                        saveServers();
                    }
                }
                break;
            case REQUEST_EDITSERVER :
                if(resultCode == RESULT_OK) {
                    ServerEntry entry = Utils.getServerEntry(data);
                    if(entry != null) {
                        int pos = data.getIntExtra(POSITION_NAME, -1);
                        if ((pos >= 0) && (pos < servers.size())) {
                            servers.removeElementAt(pos);
                            servers.insertElementAt(entry, pos);
                        }
                        else {
                            servers.add(entry);
                        }
                        Collections.sort(servers, this);
                        adapter.updateServers();
                        saveServers();
                    }
                }
                break;
            case REQUEST_IMPORT_SERVERLIST :
                if(resultCode == RESULT_OK) {
                    StringBuilder xml = new StringBuilder();
                    try (InputStream inputStream = this.getContentResolver().openInputStream(data.getData())) {
                        String line;
                        if (inputStream != null) {
                            BufferedReader source = new BufferedReader(new InputStreamReader(inputStream));
                            while ((line = source.readLine()) != null) {
                                xml.append(line);
                            }
                            source.close();
                        }
                    }
                    catch (Exception ex) {
                    }
                    Vector<ServerEntry> entries = Utils.getXmlServerEntries(xml.toString());
                    processImportedServers(entries);
                }
                break;
            case REQUEST_CUSTOM_FILE_PICKER:
                if (resultCode == RESULT_OK && data != null) {
                    String filePath = data.getStringExtra(CustomFilePickerActivity.EXTRA_FILE_PATH);
                    if (filePath != null) {
                        try {
                            File file = new File(filePath);
                            StringBuilder xml = new StringBuilder();
                            try (java.io.FileInputStream fis = new java.io.FileInputStream(file)) {
                                BufferedReader source = new BufferedReader(new java.io.InputStreamReader(fis));
                                String line;
                                while ((line = source.readLine()) != null) {
                                    xml.append(line);
                                }
                            }
                            Vector<ServerEntry> entries = Utils.getXmlServerEntries(xml.toString());
                            processImportedServers(entries);
                        } catch (Exception e) {
                            Toast.makeText(this, R.string.err_invalid_tt_file, Toast.LENGTH_LONG).show();
                        }
                    }
                }
                break;
            case REQUEST_JOINCODE:
                enterJoinCode();
                break;
            case REQUEST_BEARWARE:
                updateProfileUI();
                break;
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        // Inflate the menu; this adds items to the action bar if it is present.
        getMenuInflater().inflate(R.menu.server_list, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        boolean isServersTab = (bottomNavigation == null || bottomNavigation.getSelectedItemId() == R.id.nav_tab_servers);
        MenuItem newServer = menu.findItem(R.id.action_newserverentry);
        if (newServer != null) newServer.setVisible(isServersTab);
        MenuItem refresh = menu.findItem(R.id.action_refreshserverlist);
        if (refresh != null) refresh.setVisible(isServersTab);
        MenuItem joinCode = menu.findItem(R.id.action_enter_joincode);
        if (joinCode != null) joinCode.setVisible(isServersTab);
        MenuItem importSrv = menu.findItem(R.id.action_import_serverlist);
        if (importSrv != null) importSrv.setVisible(isServersTab);
        MenuItem exportSrv = menu.findItem(R.id.action_export_serverlist);
        if (exportSrv != null) exportSrv.setVisible(isServersTab);
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int itemId = item.getItemId();
        if (itemId == R.id.action_profiles) {
            manageProfiles(false);
        } else if (itemId == R.id.action_newserverentry) {
            Intent edit = new Intent(this, ServerEntryActivity.class);
            startActivityForResult(edit, REQUEST_NEWSERVER);
        } else if (itemId == R.id.action_refreshserverlist) {
            refreshServerList();
        } else if (itemId == R.id.action_import_serverlist) {
            if ((Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) || Permissions.READ_EXTERNAL_STORAGE.request(this)) {
                fileSelectionStart();
            }
        } else if (itemId == R.id.action_export_serverlist) {
            if ((Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) || Permissions.WRITE_EXTERNAL_STORAGE.request(this)) {
                exportServers();
            }
        } else if (itemId == R.id.action_enter_joincode) {
            enterJoinCode();
        } else if (itemId == R.id.action_settings) {
            Intent intent = new Intent(ServerListActivity.this, PreferencesActivity.class);
            startActivity(intent);
        } else if (itemId == R.id.action_plugins) {
            startActivity(new Intent(this, PluginManagerActivity.class));
        } else if (itemId == R.id.action_check_updates) {
            AppUpdateManager.checkUpdate(this, true);
        } else if (itemId == R.id.action_exit) {
            finish();
        } else {
            return super.onOptionsItemSelected(item);
        }
        return true;
    }

    private void onServerClick(ServerEntry entry) {
        this.serverentry = entry;
        connectToServerAsync(entry);
    }

    private void cancelConnection() {
        this.isConnectionCancelled = true;
        this.serverentry = null;
        if (getService() != null) {
            getService().cancelReconnect();
        }
        if (getClient() != null) {
            getClient().disconnect();
        }
        if (connectingDialog != null && connectingDialog.isShowing()) {
            try { connectingDialog.dismiss(); } catch (Exception ignored) {}
        }
        showToast(getString(R.string.connection_cancelled));
    }

    private void connectToServerAsync(final ServerEntry entry) {
        if (entry == null || getService() == null) return;
        if (getService().backgroundLabel(new ProfileStore(this).current()) != null) {
            serverentry = null;
            manageProfiles(false);
            return;
        }
        this.isConnectionCancelled = false;
        this.serverentry = entry;
        getService().setServerEntry(entry);

        if (connectingDialog != null && connectingDialog.isShowing()) {
            try { connectingDialog.dismiss(); } catch (Exception ignored) {}
        }

        View progressView = LayoutInflater.from(this).inflate(R.layout.dialog_progress_m3, null);
        TextView msgView = progressView.findViewById(R.id.progress_message);
        if (msgView != null) {
            msgView.setText(getString(R.string.connecting_to_server_async) + "\n" + entry.servername);
        }

        connectingDialog = new MaterialAlertDialogBuilder(this)
                .setView(progressView)
                .setCancelable(true)
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> cancelConnection())
                .setOnCancelListener(dialog -> cancelConnection())
                .create();
        connectingDialog.setCanceledOnTouchOutside(true);
        try {
            connectingDialog.show();
        } catch (Exception ignored) {}

        getService().reconnectAsync(new TeamTalkService.ConnectionCallback() {
            @Override
            public void onConnectionResult(boolean success) {
                if (isFinishing() || isDestroyed() || isConnectionCancelled) return;
                if (!success) {
                    if (connectingDialog != null && connectingDialog.isShowing()) {
                        try { connectingDialog.dismiss(); } catch (Exception ignored) {}
                    }
                    showToast(getString(R.string.err_connection));
                }
            }
        });
    }

    private void onServerLongClick(View view, ServerEntry entry, int position) {
        PopupMenu serverActions = new PopupMenu(this, view);
        serverActions.inflate(R.menu.server_actions);
        serverActions.setOnMenuItemClickListener(item -> {
            int itemId = item.getItemId();
            if (itemId == R.id.action_publishsrv) {
                confirmAndPublishServer(entry);
                return true;
            } else if (itemId == R.id.action_exportsrv) {
                if ((Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) || Permissions.WRITE_EXTERNAL_STORAGE.request(this)) {
                    exportServer(entry);
                }
                return true;
            } else if (itemId == R.id.action_editsrv) {
                Intent intent = new Intent(this, ServerEntryActivity.class);
                startActivityForResult(Utils.putServerEntry(intent, entry).putExtra(POSITION_NAME, position), REQUEST_EDITSERVER);
                return true;
            } else if (itemId == R.id.action_removesrv) {
                showRemoveServerDialog(entry);
                return true;
            } else {
                return false;
            }
        });
        serverActions.show();
    }

    private void confirmAndPublishServer(ServerEntry entry) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.title_publish_server)
                .setMessage(getString(R.string.msg_publish_server_confirmation, entry.servername))
                .setPositiveButton(android.R.string.yes, (dialog, whichButton) -> publishServer(entry))
                .setNegativeButton(android.R.string.no, null)
                .show();
    }

    private void publishServer(ServerEntry entry) {
        if (executorService == null) {
            showToast(getString(R.string.err_publish_server_failed));
            return;
        }

        BearWareAccountManager.getInstance(this).selectAccountAndExecute(this, getString(R.string.title_select_bearware_account), account -> {
            executorService.execute(() -> {
                String serverXml = Utils.generateServerEntryXml(entry);
                String response = Utils.postURL(AppInfo.getPublishServerUrl(ServerListActivity.this, account.username, account.token), serverXml);
                final boolean finalSuccess = response != null && !response.isEmpty();

                runOnUiThread(() -> {
                    if (finalSuccess) {
                        new MaterialAlertDialogBuilder(ServerListActivity.this)
                                .setTitle(R.string.text_publish_server_success)
                                .setMessage(R.string.msg_publish_server_verification_detail)
                                .setPositiveButton(android.R.string.ok, null)
                                .setNeutralButton(R.string.action_copy_tag, (dialog, which) -> {
                                    ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                                    ClipData clip = ClipData.newPlainText(getString(R.string.tag_clipboard), getString(R.string.tag_publish_server));
                                    if (clipboard != null) {
                                        clipboard.setPrimaryClip(clip);
                                    }
                                    showToast(getString(R.string.text_copied_to_clipboard, getString(R.string.tag_publish_server)));
                                })
                                .show();
                    } else {
                        showToast(getString(R.string.err_publish_server_failed));
                    }
                });
            });
        });
    }

    private void loadServerFromUri(Uri uri) {
        if (uri == null) return;

        String scheme = uri.getScheme();
        String path = uri.getPath();

        if ("file".equalsIgnoreCase(scheme) || "content".equalsIgnoreCase(scheme) || (path != null && path.toLowerCase().endsWith(".tt"))) {
            StringBuilder xml = new StringBuilder();
            try (InputStream inputStream = this.getContentResolver().openInputStream(uri)) {
                if (inputStream != null) {
                    BufferedReader source = new BufferedReader(new InputStreamReader(inputStream));
                    String line;
                    while ((line = source.readLine()) != null) {
                        xml.append(line).append("\n");
                    }
                    source.close();
                }
            } catch (Exception ex) {
                Log.e(TAG, "Failed to read .tt file from URI: " + uri, ex);
            }

            Vector<ServerEntry> entries = Utils.getXmlServerEntries(xml.toString());
            if (entries != null && !entries.isEmpty()) {
                processImportedServers(entries);
            } else {
                Toast.makeText(this, R.string.err_invalid_tt_file, Toast.LENGTH_SHORT).show();
            }
            return;
        }

        ServerEntry entry = new ServerEntry();
        String host = uri.getHost();

        if (host != null && !host.isEmpty()) {
            entry.ipaddr = host;
            entry.servername = host + ":" + getIntParameterOrDefault(uri, "tcpport", Constants.DEFAULT_TCP_PORT);
        }

        entry.tcpport = getIntParameterOrDefault(uri, "tcpport", Constants.DEFAULT_TCP_PORT);
        entry.udpport = getIntParameterOrDefault(uri, "udpport", Constants.DEFAULT_UDP_PORT);
        entry.username = getStringParameterOrDefault(uri, "username", "");
        entry.password = getStringParameterOrDefault(uri, "password", "");
        entry.channel = getStringParameterOrDefault(uri, "channel", entry.channel);
        entry.chanpasswd = getStringParameterOrDefault(uri, "chanpasswd", entry.chanpasswd);

        String encrypted = uri.getQueryParameter("encrypted");
        entry.encrypted = encrypted != null && (encrypted.equalsIgnoreCase("true") || encrypted.equals("1"));

        Vector<ServerEntry> singleList = new Vector<>();
        singleList.add(entry);
        processImportedServers(singleList);
    }

    private int getIntParameterOrDefault(Uri uri, String parameter, int defaultValue) {
        String value = uri.getQueryParameter(parameter);
        if (value == null || value.trim().isEmpty()) return defaultValue;
        try {
            int val = Integer.parseInt(value.trim());
            return (val > 0 && val <= 65535) ? val : defaultValue;
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    private String getStringParameterOrDefault(Uri uri, String parameter, String defaultValue) {
        String value = uri.getQueryParameter(parameter);
        return value != null ? value : defaultValue;
    }

    private class ServerListAdapter extends RecyclerView.Adapter<ServerListAdapter.ServerViewHolder> {
        private final List<ServerEntry> filteredServers = new ArrayList<>();
        private String currentFilter = "";
        private boolean isSelectionMode = false;
        private final Set<Integer> selectedPositions = new HashSet<>();

        public ServerListAdapter() {
            updateFilteredList();
        }

        public boolean isSelectionMode() {
            return isSelectionMode;
        }

        public int getSelectedCount() {
            return selectedPositions.size();
        }

        public List<ServerEntry> getSelectedServers() {
            List<ServerEntry> list = new ArrayList<>();
            for (int pos : selectedPositions) {
                if (pos >= 0 && pos < filteredServers.size()) {
                    list.add(filteredServers.get(pos));
                }
            }
            return list;
        }

        public void enterSelectionMode(int initialPosition) {
            isSelectionMode = true;
            selectedPositions.clear();
            if (initialPosition >= 0 && initialPosition < filteredServers.size()) {
                selectedPositions.add(initialPosition);
            }
            notifyDataSetChanged();
            startSupportActionMode(actionModeCallback);
            updateActionModeTitle();
        }

        public void exitSelectionMode() {
            isSelectionMode = false;
            selectedPositions.clear();
            notifyDataSetChanged();
        }

        public void toggleSelection(int position) {
            if (selectedPositions.contains(position)) {
                selectedPositions.remove(position);
            } else {
                selectedPositions.add(position);
            }
            notifyItemChanged(position);
            updateActionModeTitle();
            if (mActionMode != null) {
                mActionMode.invalidate();
            }
        }

        public void toggleSelectAll() {
            if (selectedPositions.size() == filteredServers.size()) {
                selectedPositions.clear();
            } else {
                for (int i = 0; i < filteredServers.size(); i++) {
                    selectedPositions.add(i);
                }
            }
            notifyDataSetChanged();
            updateActionModeTitle();
        }

        @NonNull
        @Override
        public ServerViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_serverentry, parent, false);
            return new ServerViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ServerViewHolder holder, int position) {
            ServerEntry entry = filteredServers.get(position);
            holder.bind(entry, position);
        }

        @Override
        public void onBindViewHolder(@NonNull ServerViewHolder holder, int position, @NonNull List<Object> payloads) {
            if (!payloads.isEmpty() && payloads.contains("PING_UPDATE")) {
                ServerEntry entry = filteredServers.get(position);
                holder.updatePing(entry);
            } else {
                super.onBindViewHolder(holder, position, payloads);
            }
        }

        public int findPositionOf(ServerEntry entry) {
            if (entry == null) return -1;
            for (int i = 0; i < filteredServers.size(); i++) {
                ServerEntry e = filteredServers.get(i);
                if (e == entry || (e.ipaddr != null && e.ipaddr.equalsIgnoreCase(entry.ipaddr) && e.tcpport == entry.tcpport)) {
                    return i;
                }
            }
            return -1;
        }

        @Override
        public int getItemCount() {
            return filteredServers.size();
        }

        public void filter(String query) {
            String newFilter = query.toLowerCase(Locale.ROOT).trim();
            if (!newFilter.equals(currentFilter)) {
                currentFilter = newFilter;
                updateFilteredList();
            }
        }

        private void updateFilteredList() {
            List<ServerEntry> newFilteredList = new ArrayList<>();
            if (currentFilter.isEmpty()) {
                newFilteredList.addAll(servers);
            } else {
                for (ServerEntry server : servers) {
                    if (matchesFilter(server, currentFilter)) {
                        newFilteredList.add(server);
                    }
                }
            }
            
            filteredServers.clear();
            filteredServers.addAll(newFilteredList);
            if (isSelectionMode) {
                java.util.Iterator<Integer> it = selectedPositions.iterator();
                while (it.hasNext()) {
                    if (it.next() >= filteredServers.size()) {
                        it.remove();
                    }
                }
                updateActionModeTitle();
            }
            notifyDataSetChanged();
            updateEmptyView();
        }

        private boolean matchesFilter(ServerEntry server, String filter) {
            return server.servername.toLowerCase(Locale.ROOT).contains(filter) ||
                   server.ipaddr.toLowerCase(Locale.ROOT).contains(filter);
        }

        public void updateServers() {
            updateFilteredList();
        }

        public void removeServer(ServerEntry entry) {
            int index = filteredServers.indexOf(entry);
            if (index != -1) {
                filteredServers.remove(index);
                notifyItemRemoved(index);
            }
        }

        private class ServerViewHolder extends RecyclerView.ViewHolder {
            private final CheckBox serverCheckbox;
            private final ImageView serverIcon;
            private final TextView serverName;
            private final TextView serverSummary;
            private final TextView serverPing;

            public ServerViewHolder(@NonNull View itemView) {
                super(itemView);
                serverCheckbox = itemView.findViewById(R.id.server_checkbox);
                serverIcon = itemView.findViewById(R.id.servericon);
                serverName = itemView.findViewById(R.id.server_name);
                serverSummary = itemView.findViewById(R.id.server_summary);
                serverPing = itemView.findViewById(R.id.server_ping);
            }

            public void bind(ServerEntry entry, int position) {
                serverName.setText(entry.servername);
                setServerIcon(entry);
                serverSummary.setText(getString(R.string.text_server_summary, 
                    entry.ipaddr, entry.tcpport, entry.stats_usercount, entry.stats_country));
                updatePing(entry);

                if (isSelectionMode) {
                    if (serverCheckbox != null) {
                        serverCheckbox.setVisibility(View.VISIBLE);
                        serverCheckbox.setChecked(selectedPositions.contains(position));
                    }
                    itemView.setSelected(selectedPositions.contains(position));
                } else {
                    if (serverCheckbox != null) {
                        serverCheckbox.setVisibility(View.GONE);
                        serverCheckbox.setChecked(false);
                    }
                    itemView.setSelected(false);
                }

                itemView.setOnClickListener(v -> {
                    if (isSelectionMode) {
                        toggleSelection(position);
                    } else {
                        onServerClick(entry);
                    }
                });

                itemView.setOnLongClickListener(v -> {
                    if (!isSelectionMode) {
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                        enterSelectionMode(position);
                    } else {
                        toggleSelection(position);
                    }
                    return true;
                });
                
                if (!isSelectionMode) {
                    setupAccessibilityActions(entry, position);
                }
            }

            private void setupAccessibilityActions(ServerEntry entry, int position) {
                ViewCompat.addAccessibilityAction(itemView, 
                    getString(R.string.action_editsrv),
                    (view, arguments) -> {
                        Intent intent = new Intent(ServerListActivity.this, ServerEntryActivity.class);
                        startActivityForResult(Utils.putServerEntry(intent, entry)
                            .putExtra(POSITION_NAME, position), REQUEST_EDITSERVER);
                        return true;
                    });
                    
                ViewCompat.addAccessibilityAction(itemView,
                    getString(R.string.action_exportsrv), 
                    (view, arguments) -> {
                        if ((Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) || 
                            Permissions.WRITE_EXTERNAL_STORAGE.request(ServerListActivity.this)) {
                            exportServer(entry);
                        }
                        return true;
                    });
                    
                ViewCompat.addAccessibilityAction(itemView,
                    getString(R.string.action_removesrv),
                    (view, arguments) -> {
                        showRemoveServerDialog(entry);
                        return true;
                    });
            }

            private void setServerIcon(ServerEntry entry) {
                switch (entry.servertype) {
                    case LOCAL:
                        serverIcon.setImageResource(R.drawable.teamtalk_yellow);
                        serverIcon.setContentDescription(getString(R.string.text_localserver));
                        serverIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                        break;
                    case OFFICIAL:
                        serverIcon.setImageResource(R.drawable.teamtalk_blue);
                        serverIcon.setContentDescription(getString(R.string.text_officialserver));
                        serverIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                        break;
                    case PUBLIC:
                        serverIcon.setImageResource(R.drawable.teamtalk_green);
                        serverIcon.setContentDescription(getString(R.string.text_publicserver));
                        serverIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                        break;
                    case UNOFFICIAL:
                        serverIcon.setImageResource(R.drawable.teamtalk_orange);
                        serverIcon.setContentDescription(getString(R.string.text_unofficialserver));
                        serverIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                        break;
                }
            }

            public void updatePing(ServerEntry entry) {
                if (serverPing == null) return;
                boolean showPing = ProfileStore.settings(ServerListActivity.this)
                        .getBoolean(Preferences.PREF_DISPLAY_SHOW_PING_NO_SERVER, true);
                if (!showPing || entry == null || entry.ipaddr == null || entry.ipaddr.trim().isEmpty()) {
                    serverPing.setVisibility(View.GONE);
                    return;
                }
                serverPing.setVisibility(View.VISIBLE);
                int port = entry.tcpport > 0 ? entry.tcpport : 10333;
                String key = entry.ipaddr.trim() + ":" + port;
                Long pingMs = pingCache.get(key);
                if (pingMs == null) {
                    serverPing.setText("...");
                    serverPing.setTextColor(0xFF888888);
                    serverPing.setContentDescription(getString(R.string.label_ping));
                    triggerPing(entry);
                } else if (pingMs.longValue() < 0) {
                    serverPing.setText("timeout");
                    serverPing.setTextColor(0xFFF44336);
                    serverPing.setContentDescription(getString(R.string.label_ping) + " timeout");
                } else {
                    long ms = pingMs.longValue();
                    serverPing.setText(ms + " ms");
                    if (ms < 120) {
                        serverPing.setTextColor(0xFF4CAF50);
                    } else if (ms < 300) {
                        serverPing.setTextColor(0xFFFF9800);
                    } else {
                        serverPing.setTextColor(0xFFF44336);
                    }
                    serverPing.setContentDescription(getString(R.string.label_ping) + " " + ms + " ms");
                }
            }
        }
    }

    private void triggerPing(ServerEntry entry) {
        if (entry == null || entry.ipaddr == null || entry.ipaddr.trim().isEmpty() || pingExecutor == null || pingExecutor.isShutdown()) {
            return;
        }
        final String ip = entry.ipaddr.trim();
        final int port = entry.tcpport > 0 ? entry.tcpport : 10333;
        final String key = ip + ":" + port;
        if (inFlightPings.contains(key)) {
            return;
        }
        Long lastTime = pingTimestamp.get(key);
        if (lastTime != null && (SystemClock.elapsedRealtime() - lastTime.longValue()) < 60000L) {
            return;
        }
        inFlightPings.add(key);
        pingExecutor.execute(() -> {
            long startTime = SystemClock.elapsedRealtime();
            boolean reachable = false;
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(ip, port), 1500);
                reachable = true;
            } catch (Exception ignored) {
                try {
                    reachable = InetAddress.getByName(ip).isReachable(1500);
                } catch (Exception ignored2) {}
            }
            long elapsed = SystemClock.elapsedRealtime() - startTime;
            final long result = reachable ? elapsed : -1L;
            pingCache.put(key, result);
            pingTimestamp.put(key, SystemClock.elapsedRealtime());
            inFlightPings.remove(key);

            runOnUiThread(() -> {
                if (isFinishing() || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1 && isDestroyed())) {
                    return;
                }
                if (adapter != null) {
                    int pos = adapter.findPositionOf(entry);
                    if (pos != -1) {
                        adapter.notifyItemChanged(pos, "PING_UPDATE");
                    }
                }
            });
        });
    }

    private SharedPreferences getServerListSharedPreferences() {
        return serverPreferences;
    }

    private void saveServers() {
        SharedPreferences pref = getServerListSharedPreferences();
        SharedPreferences.Editor edit = pref.edit();

        clearExistingServerPreferences(pref, edit);
        saveLocalServersToPreferences(edit);
        edit.apply();
    }

    private void clearExistingServerPreferences(SharedPreferences pref, SharedPreferences.Editor edit) {
        int i = 0;
        while (!pref.getString(i + ServerEntry.KEY_SERVERNAME, "").isEmpty()) {
            removeServerPreferencesAtIndex(edit, i);
            i++;
        }
    }

    private void removeServerPreferencesAtIndex(SharedPreferences.Editor edit, int index) {
        String[] keys = {
            ServerEntry.KEY_SERVERNAME, ServerEntry.KEY_IPADDR, ServerEntry.KEY_TCPPORT,
            ServerEntry.KEY_UDPPORT, ServerEntry.KEY_ENCRYPTED, ServerEntry.KEY_USERNAME,
            ServerEntry.KEY_PASSWORD, ServerEntry.KEY_NICKNAME, ServerEntry.KEY_STATUSMSG, ServerEntry.KEY_REMEMBER_LAST_CHANNEL,
            ServerEntry.KEY_CHANNEL, ServerEntry.KEY_CHANPASSWD
        };
        
        for (String key : keys) {
            edit.remove(index + key);
        }
    }

    private void saveLocalServersToPreferences(SharedPreferences.Editor edit) {
        int localServerIndex = 0;
        for (ServerEntry server : servers) {
            if (server.servertype == ServerEntry.ServerType.LOCAL) {
                saveServerToPreferences(edit, server, localServerIndex);
                localServerIndex++;
            }
        }
    }

    private void saveServerToPreferences(SharedPreferences.Editor edit, ServerEntry server, int index) {
        edit.putString(index + ServerEntry.KEY_SERVERNAME, server.servername);
        edit.putString(index + ServerEntry.KEY_IPADDR, server.ipaddr);
        edit.putInt(index + ServerEntry.KEY_TCPPORT, server.tcpport);
        edit.putInt(index + ServerEntry.KEY_UDPPORT, server.udpport);
        edit.putBoolean(index + ServerEntry.KEY_ENCRYPTED, server.encrypted);
        edit.putString(index + ServerEntry.KEY_USERNAME, server.username);
        edit.putString(index + ServerEntry.KEY_PASSWORD, server.password);
        edit.putString(index + ServerEntry.KEY_NICKNAME, server.nickname);
        edit.putString(index + ServerEntry.KEY_STATUSMSG, server.statusmsg);
        edit.putBoolean(index + ServerEntry.KEY_REMEMBER_LAST_CHANNEL, server.rememberLastChannel);
        edit.putString(index + ServerEntry.KEY_CHANNEL, server.channel);
        edit.putString(index + ServerEntry.KEY_CHANPASSWD, server.chanpasswd);
    }

    private void loadLocalServers() {
        SharedPreferences pref = getServerListSharedPreferences();
        int i = 0;
        while (!pref.getString(i + ServerEntry.KEY_SERVERNAME, "").isEmpty()) {
            ServerEntry entry = loadServerFromPreferences(pref, i);
            servers.add(entry);
            i++;
        }

        Collections.sort(servers, this);
        adapter.updateServers();
    }

    private ServerEntry loadServerFromPreferences(SharedPreferences pref, int index) {
        ServerEntry entry = new ServerEntry();
        entry.servername = pref.getString(index + ServerEntry.KEY_SERVERNAME, "");
        entry.ipaddr = pref.getString(index + ServerEntry.KEY_IPADDR, "");
        entry.tcpport = pref.getInt(index + ServerEntry.KEY_TCPPORT, 0);
        entry.udpport = pref.getInt(index + ServerEntry.KEY_UDPPORT, 0);
        entry.encrypted = pref.getBoolean(index + ServerEntry.KEY_ENCRYPTED, false);
        entry.username = pref.getString(index + ServerEntry.KEY_USERNAME, "");
        entry.password = pref.getString(index + ServerEntry.KEY_PASSWORD, "");
        entry.nickname = pref.getString(index + ServerEntry.KEY_NICKNAME, "");
        entry.statusmsg = pref.getString(index + ServerEntry.KEY_STATUSMSG, "");
        entry.rememberLastChannel = pref.getBoolean(index + ServerEntry.KEY_REMEMBER_LAST_CHANNEL, true);
        entry.channel = pref.getString(index + ServerEntry.KEY_CHANNEL, "");
        entry.chanpasswd = pref.getString(index + ServerEntry.KEY_CHANPASSWD, "");
        return entry;
    }

    private void loadServerListAsync() {
        if (isFinishing() || isDestroyed() || executorService == null || executorService.isShutdown()) return;
        
        executorService.execute(() -> {
            SharedPreferences pref = ProfileStore.settings(getBaseContext());

            String urlToRead = AppInfo.getServerListURL(ServerListActivity.this,
                    pref.getBoolean(Preferences.PREF_GENERAL_OFFICIALSERVERS, true),
                    pref.getBoolean(Preferences.PREF_GENERAL_UNOFFICIALSERVERS, true));

            String xml = Utils.getURL(urlToRead);
            Vector<ServerEntry> entries = null;
            if (!xml.isEmpty()) {
                entries = Utils.getXmlServerEntries(xml);
            }

            final Vector<ServerEntry> finalEntries = entries;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (finalEntries == null) {
                    showToast(getString(R.string.err_retrieve_public_server_list));
                } else if (finalEntries.size() > 0) {
                    Collections.sort(finalEntries, ServerListActivity.this);
                    synchronized (servers) {
                        servers.addAll(finalEntries);
                    }
                    adapter.updateServers();
                }
            });
        });
    }

    private void refreshServerList() {
        synchronized(servers) {
            servers.clear();
            loadLocalServers();        
        }

        // Get public servers from http. TeamTalk DLL must be loaded by
        // service, otherwise static methods are unavailable (for getting DLL
        // version number).
        loadServerListAsync();
    }

    private void checkVersionAsync() {
        if (isFinishing() || isDestroyed() || executorService == null || executorService.isShutdown()) return;
        
        executorService.execute(() -> {
            String urlToRead = AppInfo.getUpdateURL(ServerListActivity.this);
            String xml = Utils.getURL(urlToRead);
            String latestClient = "";
            String versionMsg = "";

            if (!xml.isEmpty()) {
                try {
                    DocumentBuilderFactory dbFactory = Utils.createSecureDocumentBuilderFactory();
                    DocumentBuilder dBuilder = dbFactory.newDocumentBuilder();
                    Document doc = dBuilder.parse(new InputSource(new StringReader(xml)));
                    doc.getDocumentElement().normalize();

                    NodeList nList = doc.getElementsByTagName("teamtalk");
                    for (int i = 0; i < nList.getLength(); i++) {
                        Node nNode = nList.item(i);
                        if (nNode.getNodeType() == Node.ELEMENT_NODE) {
                            Element eElement = (Element) nNode;
                            NodeList nName = eElement.getElementsByTagName("name");
                            if (nName.getLength() > 0) {
                                latestClient = nName.item(0).getTextContent();
                            }
                        }
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Error parsing version XML", e);
                }
            }

            final String finalLatestClient = latestClient;
            final String finalVersionMsg = versionMsg;
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed() && finalVersionMsg.length() > 0) {
                    showToast(getString(R.string.version_update, finalLatestClient));
                }
            });
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        Permissions granted = Permissions.onRequestResult(this, requestCode, grantResults);
        if (granted == null)
            return;
        switch (granted) {
            case READ_EXTERNAL_STORAGE:
                fileSelectionStart();
                break;
            case WRITE_EXTERNAL_STORAGE:
                exportServers();
                break;
        }
    }

    @Override
    public void onServiceConnected(TeamTalkService service) {
        if (isFinishing() || isDestroyed()) return;
        service.getEventHandler().registerOnCmdMyselfLoggedIn(this, true);
        if (listVisible) service.switches.observe(renderServers);
        if (resumeAfterSwitch != null) {
            String id = resumeAfterSwitch;
            resumeAfterSwitch = null;
            resumeProfile(id);
        }

        // Connect to server if 'serverentry' is specified.
        // Connection to server is either started here or in onResume()
        if (serverentry != null) {
            connectToServerAsync(serverentry);
        }

        refreshServerList();

        String version = AppInfo.getVersion(this);

        TextView tv_version = findViewById(R.id.version_textview);
        TextView tv_dllversion = findViewById(R.id.dllversion_textview);
        if (tv_version != null) {
            tv_version.setText(String.format(Locale.ROOT, "%s%s%s Build %d", getString(R.string.ttversion), version, AppInfo.APPVERSION_POSTFIX, BuildConfig.VERSION_CODE));
        }
        if (tv_dllversion != null) {
            tv_dllversion.setText(getString(R.string.ttdllversion) + TeamTalkBase.getVersion());
        }

        checkVersionAsync();
    }

    @Override
    public void onServiceDisconnected(TeamTalkService service) {
        if (service != null) {
            service.getEventHandler().unregisterListener(this);
        }
    }

    @Override
    public void onCmdMyselfLoggedIn(int my_userid, UserAccount useraccount) {
        if (isConnectionCancelled) {
            if (getClient() != null) {
                getClient().disconnect();
            }
            return;
        }
        if (connectingDialog != null && connectingDialog.isShowing()) {
            try { connectingDialog.dismiss(); } catch (Exception ignored) {}
        }
        if (serverentry != null) {
            Intent intent = new Intent(getBaseContext(), MainActivity.class);
            startActivity(intent.putExtra(ServerEntry.KEY_SERVERNAME, serverentry.servername));

            serverentry = null;
        }
    }

    @Override
    public int compare(ServerEntry s1, ServerEntry s2) {
        switch (s1.servertype) {
            case LOCAL :
                switch (s2.servertype) {
                    case LOCAL :
                        return s1.servername.compareToIgnoreCase(s2.servername);
                    case OFFICIAL :
                    case PUBLIC :
                    case UNOFFICIAL :
                        return -1;
                }
                break;

            case OFFICIAL:
                switch (s2.servertype) {
                    case LOCAL :
                        return 1;
                    case OFFICIAL :
                        return 0; // order determined by xml-reply (from web-request)
                    case PUBLIC :
                    case UNOFFICIAL :
                        return -1;
                }
                break;

            case PUBLIC :
                switch (s2.servertype) {
                    case LOCAL :
                    case OFFICIAL :
                        return 1;
                    case PUBLIC :
                        return 0; // order determined by xml-reply (from web-request)
                    case UNOFFICIAL :
                        return -1;
                }
                break;

            case UNOFFICIAL:
                switch (s2.servertype) {
                    case LOCAL :
                    case OFFICIAL :
                    case PUBLIC :
                        return 1;
                    case UNOFFICIAL :
                        return s1.servername.compareToIgnoreCase(s2.servername);
                }
                break;
        }
        return 0;
    }

    private static final int REQUEST_CUSTOM_FILE_PICKER = 5;

    private void openCustomFileManager() {
        Intent intent = new Intent(this, CustomFilePickerActivity.class);
        startActivityForResult(intent, REQUEST_CUSTOM_FILE_PICKER);
    }

    private void processImportedServers(final Vector<ServerEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            Toast.makeText(this, R.string.err_invalid_tt_file, Toast.LENGTH_LONG).show();
            return;
        }

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder.setTitle(R.string.tt_file_action_title);

        StringBuilder sb = new StringBuilder();
        if (entries.size() == 1) {
            ServerEntry entry = entries.get(0);
            sb.append(getString(R.string.tt_file_server_name, entry.servername)).append("\n");
            sb.append(getString(R.string.tt_file_server_host, entry.ipaddr)).append("\n");
            sb.append(getString(R.string.tt_file_server_ports, entry.tcpport, entry.udpport)).append("\n");
            sb.append(getString(R.string.tt_file_server_encrypted, entry.encrypted ? getString(R.string.yes) : getString(R.string.no))).append("\n");
            if (!TextUtils.isEmpty(entry.username)) {
                sb.append(getString(R.string.tt_file_server_username, entry.username)).append("\n");
            }
            if (!TextUtils.isEmpty(entry.password)) {
                sb.append(getString(R.string.tt_file_server_password, "••••••••")).append("\n");
            }
            if (!TextUtils.isEmpty(entry.channel)) {
                sb.append(getString(R.string.tt_file_server_channel, entry.channel)).append("\n");
            }
        } else {
            sb.append(getString(R.string.tt_file_multiple_servers, entries.size())).append("\n\n");
            for (int i = 0; i < Math.min(entries.size(), 5); i++) {
                ServerEntry e = entries.get(i);
                sb.append("• ").append(e.servername).append(" (").append(e.ipaddr).append(":").append(e.tcpport).append(")\n");
            }
            if (entries.size() > 5) {
                sb.append("… ").append(getString(R.string.and_more, entries.size() - 5)).append("\n");
            }
        }
        sb.append("\n").append(getString(R.string.tt_file_action_message));
        builder.setMessage(sb.toString());

        builder.setPositiveButton(R.string.tt_file_action_import, (dialog, which) -> {
            for (ServerEntry entry : entries) {
                entry.servertype = ServerEntry.ServerType.LOCAL;
                boolean exists = false;
                for (ServerEntry s : servers) {
                    if (s.ipaddr != null && s.ipaddr.equalsIgnoreCase(entry.ipaddr) && s.tcpport == entry.tcpport) {
                        exists = true;
                        break;
                    }
                }
                if (!exists) {
                    servers.add(entry);
                }
            }
            Collections.sort(servers, this);
            saveServers();
            adapter.updateServers();
            Toast.makeText(this, R.string.servers_imported_successfully, Toast.LENGTH_SHORT).show();
            if (entries.size() == 1) {
                onServerClick(entries.get(0));
            }
        });

        builder.setNegativeButton(R.string.tt_file_action_connect_only, (dialog, which) -> {
            ServerEntry firstEntry = entries.get(0);
            firstEntry.servertype = ServerEntry.ServerType.LOCAL;
            boolean exists = false;
            for (ServerEntry s : servers) {
                if (s.ipaddr != null && s.ipaddr.equalsIgnoreCase(firstEntry.ipaddr) && s.tcpport == firstEntry.tcpport) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                servers.add(firstEntry);
                Collections.sort(servers, this);
                saveServers();
                adapter.updateServers();
            }
            onServerClick(firstEntry);
        });

        builder.setNeutralButton(android.R.string.cancel, (dialog, which) -> dialog.dismiss());

        builder.show();
    }

    private void fileSelectionStart() {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder.setTitle(R.string.import_method_title);
        String[] options = {
            getString(R.string.import_method_custom),
            getString(R.string.import_method_system)
        };
        builder.setItems(options, (dialog, which) -> {
            if (which == 0) {
                openCustomFileManager();
            } else {
                Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                Intent i = Intent.createChooser(intent, "File");
                startActivityForResult(i, REQUEST_IMPORT_SERVERLIST);
            }
        });
        builder.show();
    }

    private void exportServers() {
        Vector<ServerEntry> localServers = getLocalServers();
        File ttFile = createExportFile("tt5servers.tt");
        if (ttFile != null) {
            exportToFile(localServers, ttFile, R.string.serverlist_export_confirmation);
        }
    }

    private void exportServer(ServerEntry entry) {
        Vector<ServerEntry> singleServer = new Vector<>(Collections.singletonList(entry));
        String safeName = entry.servername != null ? entry.servername.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]", "_").trim() : "server";
        if (safeName.isEmpty()) safeName = "server";
        File ttFile = createExportFile(safeName + ".tt");
        if (ttFile != null) {
            exportToFile(singleServer, ttFile, R.string.server_export_confirmation);
        }
    }

    private Vector<ServerEntry> getLocalServers() {
        Vector<ServerEntry> localServers = new Vector<>();
        synchronized(servers) {
            for (ServerEntry entry : servers) {
                if (entry.servertype == ServerEntry.ServerType.LOCAL) {
                    localServers.add(entry);
                }
            }
        }
        return localServers;
    }

    private File createExportFile(String fileName) {
        File dirPath = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (dirPath.mkdirs() || dirPath.isDirectory()) {
            return new File(dirPath, fileName);
        }
        return null;
    }

    private void exportToFile(Vector<ServerEntry> entries, File ttFile, int successMsgId) {
        final String filePath = ttFile.getAbsolutePath();
        
        if (ttFile.exists()) {
            showFileOverrideDialog(entries, ttFile, filePath, successMsgId);
        } else {
            performExport(entries, filePath, successMsgId);
        }
    }

    private void showFileOverrideDialog(Vector<ServerEntry> entries, File ttFile, String filePath, int successMsgId) {
        MaterialAlertDialogBuilder alert = new MaterialAlertDialogBuilder(this);
        alert.setMessage(getString(R.string.alert_file_override, filePath));
        alert.setPositiveButton(android.R.string.yes, (dialog, whichButton) -> {
            if (ttFile.delete()) {
                performExport(entries, filePath, successMsgId);
            } else {
                showToast(getString(R.string.err_file_delete, filePath));
            }
        });
        alert.setNegativeButton(android.R.string.no, null);
        alert.show();
    }

    private void performExport(Vector<ServerEntry> entries, String filePath, int successMsgId) {
        boolean success = Utils.saveServers(entries, filePath);
        int msgId = success ? successMsgId : R.string.err_file_write;
        showToast(getString(msgId, filePath));
        if (success) {
            shareExportedFile(new File(filePath));
        }
    }

    private void shareExportedFile(File file) {
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", file);
            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType("application/octet-stream");
            shareIntent.putExtra(Intent.EXTRA_STREAM, uri);
            shareIntent.putExtra(Intent.EXTRA_SUBJECT, file.getName());
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(shareIntent, getString(R.string.action_export_tt)));
        } catch (Exception e) {
            Log.e(TAG, "Error sharing exported file", e);
        }
    }

    private void showToast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private void showRemoveServerDialog(ServerEntry entry) {
        MaterialAlertDialogBuilder alert = new MaterialAlertDialogBuilder(this);
        alert.setMessage(getString(R.string.server_remove_confirmation, entry.servername));
        alert.setPositiveButton(android.R.string.yes, (dialog, whichButton) -> {
            servers.remove(entry);
            adapter.removeServer(entry);
            saveServers();
            updateEmptyView();
        });
        alert.setNegativeButton(android.R.string.no, null);
        alert.show();
    }

    private void enterJoinCode() {
        MaterialAlertDialogBuilder alert = new MaterialAlertDialogBuilder(this);
        alert.setTitle(R.string.action_enter_joincode);
        alert.setMessage(R.string.text_specify_joincode);
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.requestFocus();
        alert.setView(ThemeHelper.wrapForDialog(input, this));
        alert.setPositiveButton(android.R.string.ok, (dialog, whichButton) -> {
            InputMethodManager im = (InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE);
            im.hideSoftInputFromWindow(input.getWindowToken(), 0);
            getServerFromJoinCode(input.getText().toString().trim());
        });
        alert.setNegativeButton(android.R.string.cancel, (dialog, whichButton) -> {
            InputMethodManager im = (InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE);
            im.hideSoftInputFromWindow(input.getWindowToken(), 0);
        });
        final AlertDialog dialog = alert.create();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
    }

    private void getServerFromJoinCode(String joincode) {
        if (isFinishing() || isDestroyed() || executorService == null || executorService.isShutdown()) return;

        executorService.execute(() -> {
            String urlToRead = AppInfo.getJoinCodeUrl(ServerListActivity.this, joincode);
            String xml = Utils.getURL(urlToRead);
            Vector<ServerEntry> entries = new Vector<>();
            if (!xml.isEmpty()) {
                entries = Utils.getXmlServerEntries(xml);
            }
            final Vector<ServerEntry> finalEntries = entries;
            runOnUiThread(() -> {
                if (!finalEntries.isEmpty()) {
                    ServerListActivity.this.serverentry = finalEntries.firstElement();
                    getService().setServerEntry(this.serverentry);

                    if (!getService().reconnect()) {
                        showToast(getString(R.string.err_connection));
                    }
                }
                else {
                    showToast(getString(R.string.err_enter_joincode));
                }
            });
        });
    }


    private void performBulkServerPing(final List<ServerEntry> selected) {
        View progressView = LayoutInflater.from(this).inflate(R.layout.dialog_progress_m3, null);
        TextView msgView = progressView.findViewById(R.id.progress_message);
        if (msgView != null) {
            msgView.setText(R.string.net_quality_calculating);
        }

        final AlertDialog pd = new MaterialAlertDialogBuilder(this)
                .setView(progressView)
                .setCancelable(false)
                .show();

        new Thread(() -> {
            final StringBuilder report = new StringBuilder();
            for (ServerEntry se : selected) {
                long start = SystemClock.elapsedRealtime();
                boolean success = false;
                String err = "";
                try {
                    java.net.Socket socket = new java.net.Socket();
                    socket.connect(new java.net.InetSocketAddress(se.ipaddr, se.tcpport), 3000);
                    socket.close();
                    success = true;
                } catch (Exception e) {
                    err = (e.getMessage() != null && !e.getMessage().isEmpty()) ? e.getMessage() : "Timeout";
                }
                long duration = SystemClock.elapsedRealtime() - start;
                report.append(se.servername).append(" (").append(se.ipaddr).append("):\n");
                if (success) {
                    report.append("  ✓ OK (").append(duration).append(" ms)\n\n");
                } else {
                    report.append("  ✗ ").append(err).append("\n\n");
                }
            }

            runOnUiThread(() -> {
                try { pd.dismiss(); } catch (Exception ignored) {}
                new MaterialAlertDialogBuilder(ServerListActivity.this)
                    .setTitle(R.string.bulk_servers_ping)
                    .setMessage(report.toString().trim())
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            });
        }).start();
    }

    private void performBulkServerExport(final List<ServerEntry> selected) {
        if ((Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) || Permissions.WRITE_EXTERNAL_STORAGE.request(this)) {
            String fileName;
            if (selected.size() == 1) {
                String safeName = selected.get(0).servername != null ? selected.get(0).servername.replaceAll("[^a-zA-Z0-9._-]", "_") : "server";
                if (safeName.isEmpty()) safeName = "server";
                fileName = safeName + ".tt";
            } else {
                fileName = "servers_export_" + System.currentTimeMillis() + ".tt";
            }
            File ttFile = createExportFile(fileName);
            if (ttFile != null) {
                exportToFile(new Vector<>(selected), ttFile, selected.size() == 1 ? R.string.server_export_confirmation : R.string.serverlist_export_confirmation);
                if (selected.size() > 1) {
                    Toast.makeText(this, getString(R.string.bulk_servers_exported_success, selected.size(), ttFile.getName()), Toast.LENGTH_LONG).show();
                }
            }
        }
    }

    private void performBulkServerDelete(final List<ServerEntry> selected) {
        performBulkServerDelete(selected, mActionMode);
    }

    private void setupBottomNavigation() {
        if (bottomNavigation == null) return;
        bottomNavigation.setItemActiveIndicatorEnabled(false);
        // Move the entire row together within the bar, above the system navigation inset.
        bottomNavigation.getMenuViewGroup().setTranslationY(
                6 * getResources().getDisplayMetrics().density);
        bottomNavigation.setOnItemSelectedListener(item -> {
            int itemId = item.getItemId();
            if (itemId == R.id.nav_tab_servers) {
                if (tabLayoutServers != null) tabLayoutServers.setVisibility(View.VISIBLE);
                if (tabLayoutSettings != null) tabLayoutSettings.setVisibility(View.GONE);
                if (tabLayoutProfile != null) tabLayoutProfile.setVisibility(View.GONE);
                if (fabAddServer != null) fabAddServer.show();
                setTitle(R.string.title_activity_server_list);
                invalidateOptionsMenu();
                return true;
            } else if (itemId == R.id.nav_tab_settings) {
                if (tabLayoutServers != null) tabLayoutServers.setVisibility(View.GONE);
                if (tabLayoutSettings != null) tabLayoutSettings.setVisibility(View.VISIBLE);
                if (tabLayoutProfile != null) tabLayoutProfile.setVisibility(View.GONE);
                if (fabAddServer != null) fabAddServer.hide();
                setTitle(R.string.nav_tab_settings);
                invalidateOptionsMenu();
                return true;
            } else if (itemId == R.id.nav_tab_profile) {
                if (tabLayoutServers != null) tabLayoutServers.setVisibility(View.GONE);
                if (tabLayoutSettings != null) tabLayoutSettings.setVisibility(View.GONE);
                if (tabLayoutProfile != null) tabLayoutProfile.setVisibility(View.VISIBLE);
                if (fabAddServer != null) fabAddServer.hide();
                setTitle(R.string.nav_tab_profile);
                updateProfileUI();
                invalidateOptionsMenu();
                return true;
            }
            return false;
        });
    }

    private static class SettingsCategory {
        final int iconRes;
        final int titleRes;
        final int descRes;
        final Class<?> targetClass;
        final String fragmentName;

        SettingsCategory(int iconRes, int titleRes, int descRes, Class<?> targetClass, String fragmentName) {
            this.iconRes = iconRes;
            this.titleRes = titleRes;
            this.descRes = descRes;
            this.targetClass = targetClass;
            this.fragmentName = fragmentName;
        }
    }

    private void setupSettingsTab() {
        RecyclerView recyclerSettings = findViewById(R.id.recycler_settings_categories);
        if (recyclerSettings == null) return;
        recyclerSettings.setLayoutManager(new LinearLayoutManager(this));

        List<SettingsCategory> list = new ArrayList<>();
        list.add(new SettingsCategory(R.drawable.ic_pref_general, R.string.settings_cat_general, R.string.settings_cat_general_desc, PreferencesActivity.class, PreferencesActivity.GeneralPreferenceFragment.class.getName()));
        list.add(new SettingsCategory(R.drawable.ic_pref_background, R.string.settings_cat_background, R.string.settings_cat_background_desc, PreferencesActivity.class, PreferencesActivity.BackgroundMgmtPreferenceFragment.class.getName()));
        list.add(new SettingsCategory(R.drawable.ic_pref_display, R.string.settings_cat_display, R.string.settings_cat_display_desc, PreferencesActivity.class, PreferencesActivity.DisplayPreferenceFragment.class.getName()));
        list.add(new SettingsCategory(R.drawable.ic_pref_sound_pack, R.string.settings_cat_sound_themes, R.string.settings_cat_sound_themes_desc, SoundThemesActivity.class, null));
        list.add(new SettingsCategory(R.drawable.ic_pref_sound_events, R.string.settings_cat_sound_events, R.string.settings_cat_sound_events_desc, PreferencesActivity.class, PreferencesActivity.SoundEventsPreferenceFragment.class.getName()));
        list.add(new SettingsCategory(R.drawable.ic_pref_antispam, R.string.settings_cat_antispam, R.string.settings_cat_antispam_desc, PreferencesActivity.class, PreferencesActivity.AntiSpamPreferenceFragment.class.getName()));
        list.add(new SettingsCategory(R.drawable.ic_pref_tts, R.string.settings_cat_tts, R.string.settings_cat_tts_desc, PreferencesActivity.class, PreferencesActivity.TtsPreferenceFragment.class.getName()));
        list.add(new SettingsCategory(R.drawable.ic_pref_serverlist, R.string.settings_cat_serverlist, R.string.settings_cat_serverlist_desc, PreferencesActivity.class, PreferencesActivity.ServerListPreferenceFragment.class.getName()));
        list.add(new SettingsCategory(R.drawable.ic_pref_connection, R.string.settings_cat_connection, R.string.settings_cat_connection_desc, PreferencesActivity.class, PreferencesActivity.ConnectionPreferenceFragment.class.getName()));
        list.add(new SettingsCategory(R.drawable.ic_pref_soundsystem, R.string.settings_cat_soundsystem, R.string.settings_cat_soundsystem_desc, PreferencesActivity.class, PreferencesActivity.SoundSystemPreferenceFragment.class.getName()));
        list.add(new SettingsCategory(R.drawable.ic_pref_recording, R.string.settings_cat_recording, R.string.settings_cat_recording_desc, PreferencesActivity.class, PreferencesActivity.RecordingPreferenceFragment.class.getName()));
        list.add(new SettingsCategory(R.drawable.ic_pref_performance, R.string.settings_cat_performance, R.string.settings_cat_performance_desc, PreferencesActivity.class, PreferencesActivity.PerformancePreferenceFragment.class.getName()));
        list.add(new SettingsCategory(R.drawable.ic_pref_about, R.string.settings_cat_about, R.string.settings_cat_about_desc, PreferencesActivity.class, PreferencesActivity.AboutPreferenceFragment.class.getName()));
        list.add(new SettingsCategory(R.drawable.ic_pref_debug, R.string.settings_cat_debug, R.string.settings_cat_debug_desc, PreferencesActivity.class, PreferencesActivity.DebugPreferenceFragment.class.getName()));

        recyclerSettings.setAdapter(new SettingsCategoriesAdapter(list));
    }

    private class SettingsCategoriesAdapter extends RecyclerView.Adapter<SettingsCategoriesAdapter.ViewHolder> {
        private final List<SettingsCategory> items;

        SettingsCategoriesAdapter(List<SettingsCategory> items) {
            this.items = items;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_settings_category, parent, false);
            return new ViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            SettingsCategory item = items.get(position);
            holder.icon.setImageResource(item.iconRes);
            holder.title.setText(item.titleRes);
            holder.desc.setText(item.descRes);
            holder.itemView.setContentDescription(getString(item.titleRes) + ", " + getString(item.descRes));

            holder.itemView.setOnClickListener(v -> {
                if (item.targetClass == SoundThemesActivity.class) {
                    startActivity(new Intent(ServerListActivity.this, SoundThemesActivity.class));
                } else {
                    Intent intent = new Intent(ServerListActivity.this, PreferencesActivity.class);
                    if (item.fragmentName != null) {
                        intent.putExtra(PreferenceActivity.EXTRA_SHOW_FRAGMENT, item.fragmentName);
                        intent.putExtra(PreferenceActivity.EXTRA_NO_HEADERS, true);
                    }
                    startActivity(intent);
                }
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            ImageView icon;
            TextView title;
            TextView desc;

            ViewHolder(@NonNull View itemView) {
                super(itemView);
                icon = itemView.findViewById(R.id.settings_icon);
                title = itemView.findViewById(R.id.settings_title);
                desc = itemView.findViewById(R.id.settings_description);
            }
        }
    }

    void resumeProfile(String id) {
        if (!new ProfileStore(this).current().equals(id)) {
            switchProfile(id);
            return;
        }
        TeamTalkService service = getService();
        if (service != null && service.restoreServer(id)) {
            changingServer = true;
            startActivity(new Intent(this, MainActivity.class)
                    .putExtra(ServerEntry.KEY_SERVERNAME, service.getServerEntry().servername));
        } else {
            Toast.makeText(this, R.string.multi_lost, Toast.LENGTH_SHORT).show();
        }
    }

    boolean switchProfile(String id) {
        TeamTalkService service = getService();
        if (service == null || getClient() == null || serverentry != null
                || (getClient().getFlags() & dk.bearware.ClientFlag.CLIENT_CONNECTION) != 0
                || service.isRecording() || service.isScreenSharingActive() || service.isStreamingMedia()
                || (connectingDialog != null && connectingDialog.isShowing())) {
            Toast.makeText(this, R.string.profiles_busy, Toast.LENGTH_LONG).show();
            return false;
        }
        service.resetState();
        SharedPreferences previous = ProfileStore.settings(this);
        ProfileStore store = new ProfileStore(this);
        if (!store.select(id)) {
            Toast.makeText(this, R.string.profiles_failed, Toast.LENGTH_LONG).show();
            return false;
        }
        service.reloadProfile(previous);
        Toast.makeText(this, getString(R.string.profile_switched_toast, store.names().get(id)), Toast.LENGTH_SHORT).show();
        changingServer = true;
        if (service.backgroundLabel(id) != null) resumeAfterSwitch = id;
        else if (bottomNavigation != null) bottomNavigation.setSelectedItemId(R.id.nav_tab_servers);
        profileRecreation = true;
        setIntent(new Intent(this, ServerListActivity.class));
        recreate();
        return true;
    }

    private void setupProfileTab() {
        findViewById(R.id.manage_profiles).setOnClickListener(v -> manageProfiles(false));
        profileHeroNickname = findViewById(R.id.profile_hero_nickname);
        profileHeroStatus = findViewById(R.id.profile_hero_status);
        profileValueNickname = findViewById(R.id.profile_value_nickname);
        profileValueStatusmsg = findViewById(R.id.profile_value_statusmsg);
        profileValueGender = findViewById(R.id.profile_value_gender);
        switchProfileGender = findViewById(R.id.switch_profile_gender);
        switchProfileGender.setSaveEnabled(false);
        profileValueBearware = findViewById(R.id.profile_value_bearware);
        profileValueClientname = findViewById(R.id.profile_value_clientname);

        View cardNick = findViewById(R.id.card_profile_nickname);
        if (cardNick != null) cardNick.setOnClickListener(v -> showEditNicknameDialog());

        View cardStatus = findViewById(R.id.card_profile_statusmsg);
        if (cardStatus != null) cardStatus.setOnClickListener(v -> showEditStatusMsgDialog());

        if (switchProfileGender != null) {
            switchProfileGender.setOnCheckedChangeListener((buttonView, isChecked) -> {
                ProfileStore.settings(this).edit().putBoolean(Preferences.PREF_GENERAL_GENDER, isChecked).apply();
                if (profileValueGender != null) {
                    profileValueGender.setText(isChecked ? R.string.profile_gender_female : R.string.profile_gender_male);
                }
                updateServiceProfile();
            });
        }

        View cardGender = findViewById(R.id.card_profile_gender);
        if (cardGender != null) {
            cardGender.setOnClickListener(v -> {
                if (switchProfileGender != null) {
                    switchProfileGender.setChecked(!switchProfileGender.isChecked());
                }
            });
        }

        View cardBearware = findViewById(R.id.card_profile_bearware);
        if (cardBearware != null) {
            cardBearware.setOnClickListener(v -> {
                Intent edit = new Intent(this, WebLoginActivity.class);
                startActivityForResult(edit, REQUEST_BEARWARE);
            });
        }

        View cardClient = findViewById(R.id.card_profile_clientname);
        if (cardClient != null) cardClient.setOnClickListener(v -> showEditClientNameDialog());

        updateProfileUI();
    }

    private void updateProfileUI() {
        SharedPreferences prefs = ProfileStore.settings(this);
        String nick = prefs.getString(Preferences.PREF_GENERAL_NICKNAME, "");
        if (TextUtils.isEmpty(nick)) {
            nick = getString(R.string.pref_default_nickname);
        }
        if (profileHeroNickname != null) profileHeroNickname.setText(nick);
        if (profileValueNickname != null) profileValueNickname.setText(nick);

        String status = prefs.getString(Preferences.PREF_GENERAL_STATUSMSG, "");
        if (profileHeroStatus != null) {
            profileHeroStatus.setText(TextUtils.isEmpty(status) ? getString(R.string.profile_status_empty) : status);
        }
        if (profileValueStatusmsg != null) {
            profileValueStatusmsg.setText(TextUtils.isEmpty(status) ? getString(R.string.profile_status_empty) : status);
        }

        boolean isFemale = prefs.getBoolean(Preferences.PREF_GENERAL_GENDER, false);
        if (switchProfileGender != null) {
            switchProfileGender.setChecked(isFemale);
        }
        if (profileValueGender != null) {
            profileValueGender.setText(isFemale ? R.string.profile_gender_female : R.string.profile_gender_male);
        }

        BearWareAccountManager manager = BearWareAccountManager.getInstance(this);
        if (profileValueBearware != null) {
            if (manager.hasAccounts()) {
                BearWareAccount active = manager.getActiveAccount();
                String name = active != null ? active.getDisplayName() : "";
                profileValueBearware.setText(getString(R.string.profile_bearware_active, name));
            } else {
                profileValueBearware.setText(R.string.profile_bearware_none);
            }
        }

        String clientName = prefs.getString(Preferences.PREF_GENERAL_CLIENTNAME, "");
        if (profileValueClientname != null) {
            profileValueClientname.setText(TextUtils.isEmpty(clientName) ? getString(R.string.profile_clientname_hint) : clientName);
        }
    }

    private void showEditNicknameDialog() {
        SharedPreferences prefs = ProfileStore.settings(this);
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(prefs.getString(Preferences.PREF_GENERAL_NICKNAME, ""));
        input.setSelection(input.getText().length());

        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        android.widget.FrameLayout layout = new android.widget.FrameLayout(this);
        layout.setPadding(pad, pad / 2, pad, pad / 2);
        layout.addView(input);

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.profile_nickname_title)
                .setView(layout)
                .setPositiveButton(R.string.action_save, (dialog, which) -> {
                    String val = input.getText().toString().trim();
                    prefs.edit().putString(Preferences.PREF_GENERAL_NICKNAME, val).apply();
                    updateProfileUI();
                    updateServiceProfile();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showEditStatusMsgDialog() {
        SharedPreferences prefs = ProfileStore.settings(this);
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(prefs.getString(Preferences.PREF_GENERAL_STATUSMSG, ""));
        input.setSelection(input.getText().length());

        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        android.widget.FrameLayout layout = new android.widget.FrameLayout(this);
        layout.setPadding(pad, pad / 2, pad, pad / 2);
        layout.addView(input);

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.profile_statusmsg_title)
                .setView(layout)
                .setPositiveButton(R.string.action_save, (dialog, which) -> {
                    String val = input.getText().toString().trim();
                    prefs.edit().putString(Preferences.PREF_GENERAL_STATUSMSG, val).apply();
                    updateProfileUI();
                    updateServiceProfile();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showEditClientNameDialog() {
        SharedPreferences prefs = ProfileStore.settings(this);
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(prefs.getString(Preferences.PREF_GENERAL_CLIENTNAME, ""));
        input.setSelection(input.getText().length());

        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        android.widget.FrameLayout layout = new android.widget.FrameLayout(this);
        layout.setPadding(pad, pad / 2, pad, pad / 2);
        layout.addView(input);

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.profile_clientname_title)
                .setView(layout)
                .setPositiveButton(R.string.action_save, (dialog, which) -> {
                    String val = input.getText().toString().trim();
                    prefs.edit().putString(Preferences.PREF_GENERAL_CLIENTNAME, val).apply();
                    updateProfileUI();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void updateServiceProfile() {
        try {
            if (getService() == null || getClient() == null || getService().getUsers() == null) {
                return;
            }
            User myself = getService().getUsers().get(Integer.valueOf(getClient().getMyUserID()));
            if (myself != null) {
                SharedPreferences prefs = ProfileStore.settings(this);
                String nickname = prefs.getString(Preferences.PREF_GENERAL_NICKNAME, "");
                if (!TextUtils.isEmpty(nickname)) {
                    getClient().doChangeNickname(nickname);
                }
                int statusmode = myself.nStatusMode & (-257);
                String statusmsg = prefs.getString(Preferences.PREF_GENERAL_STATUSMSG, "");
                if (prefs.getBoolean(Preferences.PREF_GENERAL_GENDER, false)) {
                    statusmode |= 256;
                }
                getClient().doChangeStatus(statusmode, statusmsg);
            }
        } catch (Exception ignored) {}
    }

    private void performBulkServerDelete(final List<ServerEntry> selected, final ActionMode mode) {
        new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.action_removesrv)
            .setMessage(getString(R.string.bulk_servers_delete_confirm, selected.size()))
            .setPositiveButton(android.R.string.yes, (dialog, which) -> {
                synchronized (servers) {
                    for (ServerEntry se : selected) {
                        servers.remove(se);
                        adapter.removeServer(se);
                    }
                }
                saveServers();
                refreshServerList();
                Toast.makeText(ServerListActivity.this, getString(R.string.bulk_servers_deleted, selected.size()), Toast.LENGTH_SHORT).show();
                if (mode != null) {
                    mode.finish();
                }
            })
            .setNegativeButton(android.R.string.no, null)
            .show();
    }
}
