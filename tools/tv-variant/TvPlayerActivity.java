package com.tvrongo.app.ui;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Extensie a PlayerActivity-ului original din TVRON GO TV v1.7-leanback.
 *
 * Imbunatatiri fata de activitatea originala:
 * Porneste fluxurile directe din catalog cu Media3 si antete specifice sursei.
 * Bara originala contine selectorul de server, se ascunde dupa 3 secunde,
 * iar un watchdog schimba sursa directa la eroare sau blocaj prelungit.
 */
public class TvPlayerActivity extends PlayerActivity {

    // ID-uri verificate din res/layout/activity_player.xml al APK-ului v1.7.
    private static final int ID_TOP_BAR = 0x7f0a0236;
    private static final int ID_CHANNEL_TITLE = 0x7f0a007d;
    private static final int ID_PLAYER_VIEW = 0x7f0a01b5;
    private static final int ID_SCHEDULE = 0x7f0a0068;
    private static final int ID_SITE = 0x7f0a0069;
    private static final int ID_FULLSCREEN = 0x7f0a0067;
    private static final int ID_LOADING_PANEL = 0x7f0a013f;
    private static final int ID_ERROR_PANEL = 0x7f0a0194;
    private static final int ID_SCHEDULE_ROW = 0x7f0a01d0;
    private static final long FAILOVER_TIMEOUT_MS = 12000L;
    private static final long CONTROLS_TIMEOUT_MS = 3000L;
    private static final long MONITOR_INTERVAL_MS = 3000L;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final DirectHls directHls = new DirectHls();

    private String baseUrl;
    private String channelName;
    private String channelLogo;
    private String channelCategory;

    private List<SiteServers.Server> servers = Collections.emptyList();
    private int currentIdx = 0;
    private int consecutiveFails = 0;

    private HorizontalScrollView serverScroll;
    private LinearLayout serverBar;
    private boolean serverSearchPending;
    private boolean usingOriginalPlayer;
    private View topBar;
    private boolean fullscreen;
    private boolean popupOpen;
    private boolean consumeRevealTouch;
    private boolean resumeDirect;
    private int savedScheduleVisibility = View.GONE;
    private int originalTopToBottom, originalTopToTop, originalBottomToBottom;
    private String originalDimensionRatio;
    private boolean savedPlayerConstraints;
    private int playbackGeneration;
    private Runnable watchdogTask;
    private Runnable monitorTask;
    private final PlaybackMonitor playbackMonitor = new PlaybackMonitor();
    private final Runnable hideControls = () -> setFullscreen(true);
    private final Runnable guideTicker = new Runnable() {
        public void run() {
            if (isFinishing() || isDestroyed()) return;
            View title = findViewById(ID_CHANNEL_TITLE);
            if (title instanceof TextView && channelName != null && baseUrl != null) {
                String now = TvCatalog.get(TvPlayerActivity.this).now(baseUrl);
                TextView label = (TextView) title;
                label.setMaxLines(2);
                label.setText(now == null ? channelName : channelName + "\nACUM · " + now);
            }
            ui.postDelayed(this, 15000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Intent in = getIntent();
        String requestedWebUrl = null;
        if (in != null) {
            String orig = in.getStringExtra("orig_url");
            // Acestea sunt cheile folosite de MainActivity și PlayerActivity originale.
            String cur = in.getStringExtra("channel_url");
            baseUrl = (orig != null && !orig.isEmpty()) ? orig : cur;
            channelName = in.getStringExtra("channel_name");
            channelLogo = in.getStringExtra("channel_logo");
            channelCategory = in.getStringExtra("channel_category");
            currentIdx = in.getIntExtra("server_idx", 0);
            if (orig != null && !orig.isEmpty() && cur != null && !cur.isEmpty() && !orig.equals(cur)) {
                requestedWebUrl = cur;
            }
        }

        // Construim imediat lista de servere directe din assets/streams.json
        TvCatalog catalog = TvCatalog.get(this);
        List<SiteServers.Server> initialSources = catalog.sources(baseUrl);
        if (!initialSources.isEmpty()) {
            List<SiteServers.Server> initial = new ArrayList<>();
            for (SiteServers.Server source : initialSources) {
                int number = initial.size() + 1;
                initial.add(new SiteServers.Server(number,
                    source.direct ? labelForUrl(number, source.url) : "Server Web " + number,
                    source.url, source.direct));
            }
            servers = initial;
            if (currentIdx < 0 || currentIdx >= servers.size()) currentIdx = 0;
        }
        String requestedDirectUrl = in != null ? in.getStringExtra("selected_direct_url") : null;
        if (requestedDirectUrl != null && !requestedDirectUrl.isEmpty()) {
            List<SiteServers.Server> initial = new ArrayList<>(servers);
            int selected = -1;
            for (int i = 0; i < initial.size(); i++) {
                if (requestedDirectUrl.equals(initial.get(i).url)) { selected = i; break; }
            }
            if (selected < 0) {
                selected = initial.size();
                initial.add(new SiteServers.Server(selected + 1, labelForUrl(selected + 1, requestedDirectUrl), requestedDirectUrl, true));
            }
            servers = initial;
            currentIdx = selected;
        }
        if (requestedWebUrl != null) {
            List<SiteServers.Server> initial = new ArrayList<>(servers);
            currentIdx = initial.size();
            initial.add(new SiteServers.Server(currentIdx + 1, "Server Web " + (currentIdx + 1), requestedWebUrl, false));
            servers = initial;
        }

        serverSearchPending = baseUrl != null && !baseUrl.isEmpty();
        super.onCreate(savedInstanceState);
        attachUi();
        ui.post(guideTicker);
        scheduleHideControls();

        // Daca avem server direct la pozitia curenta, pornim redarea direct fara sa
        // asteptam rezolvarea tvron.me (care poate fi blocata de Cloudflare).
        if (!servers.isEmpty() && currentIdx < servers.size() && servers.get(currentIdx).direct) {
            final SiteServers.Server first = servers.get(currentIdx);
            ui.post(() -> {
                if (!isFinishing() && !isDestroyed() && !servers.isEmpty() &&
                    currentIdx < servers.size() && first.url.equals(servers.get(currentIdx).url)) playDirect(first);
            });
        }

        // startLoad din clasa originală este amânat de patch-ul tvgov1++.
        // Îl folosim doar pentru o pagină web sau dacă nu putem afla surse.
        if (requestedWebUrl != null || (!serverSearchPending && servers.isEmpty())) startOriginalPlayer();
        loadAdditionalSiteServersAsync();
    }

    private void startOriginalPlayer() {
        if (usingOriginalPlayer) return;
        usingOriginalPlayer = true;
        try {
            java.lang.reflect.Method method = PlayerActivity.class.getDeclaredMethod("startLoad");
            method.setAccessible(true);
            method.invoke(this);
        } catch (ReflectiveOperationException e) {
            setPanelVisible(ID_LOADING_PANEL, false);
            setPanelVisible(ID_ERROR_PANEL, true);
            Toast.makeText(this, "Nu se poate porni playerul original.", Toast.LENGTH_LONG).show();
        }
    }

    /**
     * Interceptam orice incercare a superclasei de a lansa un browser extern
     * (ex. Intent.ACTION_VIEW catre tvron.me) si o redirectionam in-app!
     */
    @Override
    public void startActivity(Intent intent) {
        if (intent != null && Intent.ACTION_VIEW.equals(intent.getAction())) {
            openInAppWebFallback();
            return;
        }
        super.startActivity(intent);
    }

    @Override
    public void startActivity(Intent intent, Bundle options) {
        if (intent != null && Intent.ACTION_VIEW.equals(intent.getAction())) {
            openInAppWebFallback();
            return;
        }
        super.startActivity(intent, options);
    }

    private void openInAppWebFallback() {
        try {
            Class<?> webCls = getClassLoader().loadClass("com.tvrongo.app.ui.WebViewActivity");
            Intent wi = new Intent(this, webCls);
            String target = baseUrl;
            if (!servers.isEmpty() && currentIdx >= 0 && currentIdx < servers.size()) {
                SiteServers.Server s = servers.get(currentIdx);
                if (!s.direct && s.url != null && !s.url.isEmpty()) {
                    target = s.url;
                }
            }
            wi.putExtra("web_channel_url", target != null ? target : "https://tvron.me/");
            wi.putExtra("web_channel_name", channelName != null ? channelName : "TV Live");
            super.startActivity(wi);
        } catch (Throwable t) {
            showServerDialog();
        }
    }

    private static String labelForUrl(int num, String url) {
        if (url == null) return "Server " + num;
        String low = url.toLowerCase();
        String tag;
        if (low.contains("lg.mncdn.com") || low.contains("kanald.ro") || low.contains("rcs-rds.ro")
                || low.contains("realitatea.net") || low.contains("broadcasting.ro")
                || low.contains("livemetropolatv") || low.contains("nasul.tv")) {
            tag = "Oficial HD";
        } else if (low.contains("91.235.165.117") || low.contains("92.114.85.87") || low.contains("89.45.22.101")) {
            tag = "Direct HD";
        } else if (low.contains("antenaplay.ro")) {
            tag = "CDN RO";
        } else if (low.contains("dokagents.site")) {
            tag = "Mirror HD";
        } else if (low.contains("rundle.tv")) {
            tag = "Backup Live";
        } else if (low.contains("protv.") || low.contains("cra.cz")) {
            tag = "Stream PRO";
        } else {
            tag = "Direct";
        }
        return "Server " + num + " · " + tag;
    }

    // ------------------------------------------------------------------ UI

    private void attachUi() {
        topBar = findViewById(ID_TOP_BAR);
        View schedule = findViewById(ID_SCHEDULE);
        View site = findViewById(ID_SITE);
        if (schedule != null) schedule.setVisibility(View.GONE);
        if (site != null) site.setVisibility(View.GONE);
        View fullscreenButton = findViewById(ID_FULLSCREEN);
        if (fullscreenButton != null) fullscreenButton.setOnClickListener(v -> setFullscreen(true));
        View player = findViewById(ID_PLAYER_VIEW);
        if (player != null) {
            try { player.getClass().getMethod("setControllerShowTimeoutMs", int.class).invoke(player, 3000); }
            catch (ReflectiveOperationException ignored) { }
        }

        if (topBar instanceof LinearLayout) {
            LinearLayout bar = (LinearLayout) topBar;
            GradientDrawable liquid = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xEE10283C, 0xDD1B4756, 0xEE091A2D});
            liquid.setCornerRadius(dp(12));
            liquid.setStroke(dp(1), 0x665FE7F5);
            bar.setBackground(liquid);
            serverScroll = new HorizontalScrollView(this);
            serverScroll.setHorizontalScrollBarEnabled(false);
            serverScroll.setFillViewport(false);
            serverScroll.setFocusable(false);
            serverBar = new LinearLayout(this);
            serverBar.setOrientation(LinearLayout.HORIZONTAL);
            serverBar.setGravity(Gravity.CENTER_VERTICAL);
            serverScroll.addView(serverBar, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
            // Împărțim spațiul dintre titlu și servere; pe telefon, lista se
            // derulează orizontal în loc să ascundă butoanele din afara ecranului.
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1.6f);
            lp.setMarginStart(dp(4));
            View title = findViewById(ID_CHANNEL_TITLE);
            int index = title != null ? bar.indexOfChild(title) + 1 : bar.getChildCount();
            bar.addView(serverScroll, Math.max(0, index), lp);
        }
        refreshIndicators(false);
    }

    private void styleServer(TextView chip, boolean focused, boolean active) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(9));
        bg.setColor(focused ? 0xFF087CA7 : active ? 0xFF106778 : 0xCC142E40);
        bg.setStroke(dp(focused ? 2 : 1), focused ? Color.WHITE : active ? 0xFF52F5E6 : 0xAA45DFF0);
        chip.setBackground(bg);
    }

    private void refreshIndicators(boolean announce) {
        if (serverBar != null) {
            View focused = getCurrentFocus();
            int focusedIndex = focused != null ? serverBar.indexOfChild(focused) : -1;
            serverBar.removeAllViews();
            if (servers.isEmpty()) {
                TextView status = new TextView(this);
                status.setText(serverSearchPending ? "Se caută servere" : "Fără servere");
                status.setTextColor(Color.WHITE);
                status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                status.setPadding(dp(8), 0, dp(8), 0);
                serverBar.addView(status);
            } else {
                for (int i = 0; i < servers.size(); i++) {
                    final int index = i;
                    final boolean active = !usingOriginalPlayer && i == currentIdx;
                    boolean responsive = TvCatalog.get(this).responded(baseUrl, servers.get(i).url);
                    TextView chip = new TextView(this);
                    chip.setId(View.generateViewId());
                    chip.setText("S" + (i + 1) + (responsive ? " ✓" : ""));
                    chip.setTextColor(Color.WHITE);
                    chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                    chip.setTypeface(Typeface.DEFAULT_BOLD);
                    chip.setGravity(Gravity.CENTER);
                    chip.setMinWidth(dp(48));
                    chip.setPadding(dp(8), 0, dp(8), 0);
                    chip.setFocusable(true);
                    chip.setClickable(true);
                    chip.setContentDescription(servers.get(i).label + (responsive ? ", a răspuns la verificare" : "") + (active ? ", selectat" : ""));
                    chip.setSelected(active);
                    styleServer(chip, false, active);
                    chip.setOnFocusChangeListener((v, hasFocus) -> {
                        styleServer(chip, hasFocus, active);
                        if (hasFocus) scheduleHideControls();
                    });
                    chip.setOnClickListener(v -> {
                        consecutiveFails = 0;
                        switchToServer(index);
                        scheduleHideControls();
                    });
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(48));
                    lp.setMarginEnd(dp(4));
                    serverBar.addView(chip, lp);
                }
                if (focusedIndex >= 0 && focusedIndex < serverBar.getChildCount()) {
                    serverBar.getChildAt(focusedIndex).requestFocus();
                }
            }
        }
        if (announce && !servers.isEmpty() && currentIdx >= 0 && currentIdx < servers.size()) {
            Toast.makeText(this, servers.get(currentIdx).label + " (" +
                (currentIdx + 1) + "/" + servers.size() + ")", Toast.LENGTH_SHORT).show();
        }
    }

    private void focusCurrentServer() {
        if (serverBar == null || servers.isEmpty()) return;
        View chip = serverBar.getChildAt(Math.max(0, Math.min(currentIdx, servers.size() - 1)));
        if (chip != null) chip.requestFocus();
    }

    private void scheduleHideControls() {
        ui.removeCallbacks(hideControls);
        if (!popupOpen && !isFinishing()) ui.postDelayed(hideControls, CONTROLS_TIMEOUT_MS);
    }

    /** Ocultă bara și întinde PlayerView până la marginile ecranului. */
    private void setFullscreen(boolean enabled) {
        if (topBar == null || isFinishing() || isDestroyed()) return;
        ui.removeCallbacks(hideControls);
        if (fullscreen == enabled) {
            if (!enabled) scheduleHideControls();
            return;
        }
        fullscreen = enabled;
        View playerView = findViewById(ID_PLAYER_VIEW);
        if (playerView != null) {
            ViewGroup.LayoutParams lp = playerView.getLayoutParams();
            try {
                Class<?> c = lp.getClass();
                if (!savedPlayerConstraints) {
                    originalTopToBottom = c.getField("topToBottom").getInt(lp);
                    originalTopToTop = c.getField("topToTop").getInt(lp);
                    originalBottomToBottom = c.getField("bottomToBottom").getInt(lp);
                    originalDimensionRatio = (String) c.getField("dimensionRatio").get(lp);
                    savedPlayerConstraints = true;
                }
                c.getField("topToBottom").setInt(lp, enabled ? -1 : originalTopToBottom);
                c.getField("topToTop").setInt(lp, enabled ? 0 : originalTopToTop);
                c.getField("bottomToBottom").setInt(lp, enabled ? 0 : originalBottomToBottom);
                c.getField("dimensionRatio").set(lp, enabled ? null : originalDimensionRatio);
                playerView.setLayoutParams(lp);
                // Controllerul Media3 nu trebuie să rămână peste imagine.
                if (enabled) playerView.getClass().getMethod("hideController").invoke(playerView);
            } catch (ReflectiveOperationException ignored) { }
        }
        View scheduleRow = findViewById(ID_SCHEDULE_ROW);
        if (scheduleRow != null) {
            if (enabled && topBar.getVisibility() == View.VISIBLE) {
                savedScheduleVisibility = scheduleRow.getVisibility();
                scheduleRow.setVisibility(View.GONE);
            } else if (!enabled) scheduleRow.setVisibility(savedScheduleVisibility);
        }
        topBar.setVisibility(enabled ? View.GONE : View.VISIBLE);
        int flags = enabled ? (View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION) : 0;
        getWindow().getDecorView().setSystemUiVisibility(flags);
        if (!enabled) scheduleHideControls();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN && fullscreen) {
            consumeRevealTouch = true;
            setFullscreen(false);
            return true;
        }
        if (consumeRevealTouch) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) consumeRevealTouch = false;
            return true;
        }
        if (!fullscreen && !popupOpen) scheduleHideControls();
        return super.dispatchTouchEvent(event);
    }

    // --------------------------------------------------- incarcare servere suplimentare

    private void loadAdditionalSiteServersAsync() {
        final String target = baseUrl;
        if (target == null || target.isEmpty()) return;
        bg.execute(() -> {
            TvCatalog catalog = TvCatalog.get(this);
            catalog.refresh(target); // priority probe; if already running, poll the result
            final List<SiteServers.Server> discovered = catalog.sources(target);
            final boolean completed = catalog.hasResult(target);
            ui.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                serverSearchPending = !completed;
                boolean wasEmpty = servers.isEmpty();
                List<SiteServers.Server> merged = new ArrayList<>(servers);
                Set<String> seen = new LinkedHashSet<>();
                for (SiteServers.Server item : merged) seen.add(item.url);
                for (SiteServers.Server item : discovered) {
                    if (item.url != null && seen.add(item.url)) {
                        int n = merged.size() + 1;
                        merged.add(new SiteServers.Server(n, item.direct ? labelForUrl(n, item.url) :
                            "Server Web " + n, item.url, item.direct));
                    }
                }
                servers = merged;
                if (currentIdx >= servers.size()) currentIdx = 0;
                refreshIndicators(false);
                if (wasEmpty && !servers.isEmpty() && servers.get(currentIdx).direct) playDirect(servers.get(currentIdx));
                else if (wasEmpty && completed && servers.isEmpty()) startOriginalPlayer();
                else if (wasEmpty && completed && !servers.isEmpty() && !servers.get(currentIdx).direct) startOriginalPlayer();
                if (!completed) ui.postDelayed(() -> {
                    if (!isFinishing() && !isDestroyed()) loadAdditionalSiteServersAsync();
                }, 5000);
            });
        });
    }

    // --------------------------------------------------- telecomanda & meniu

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            int code = event.getKeyCode();
            if (code == KeyEvent.KEYCODE_BACK) { finish(); return true; }
            if (fullscreen && (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER)) {
                showChannels();
                return true;
            }
            if (code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_INFO ||
                code == KeyEvent.KEYCODE_GUIDE || code == KeyEvent.KEYCODE_PROG_YELLOW ||
                code == KeyEvent.KEYCODE_PROG_BLUE) {
                if (fullscreen) setFullscreen(false);
                focusCurrentServer();
                return true;
            }
            if (fullscreen && servers.size() > 1 && event.getRepeatCount() == 0) {
                if (code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_CHANNEL_UP ||
                    code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_CHANNEL_DOWN) {
                    int step = (code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_CHANNEL_UP) ? 1 : -1;
                    consecutiveFails = 0;
                    switchToServer((currentIdx + step + servers.size()) % servers.size());
                    return true;
                }
            }
            if (fullscreen && (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN)) {
                setFullscreen(false);
                focusCurrentServer();
                return true;
            }
            if (!fullscreen && !popupOpen) scheduleHideControls();
        }
        return super.dispatchKeyEvent(event);
    }

    private void showChannels() {
        popupOpen = true;
        ui.removeCallbacks(hideControls);
        android.app.Dialog dialog = new android.app.Dialog(this);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        TvChannelList list = new TvChannelList(this, baseUrl, channel -> {
            dialog.dismiss();
            if (baseUrl != null && baseUrl.equals(channel.url)) return;
            android.content.Intent next = new android.content.Intent(this, TvPlayerActivity.class);
            next.putExtra("channel_name", channel.name);
            next.putExtra("channel_url", channel.url);
            next.putExtra("channel_logo", channel.logo);
            next.putExtra("channel_category", channel.category);
            finish();
            startActivity(next);
        });
        dialog.setContentView(list);
        dialog.setOnDismissListener(d -> { popupOpen = false; if (!fullscreen) scheduleHideControls(); });
        dialog.show();
        android.view.Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            w.setLayout(Math.min(getResources().getDisplayMetrics().widthPixels - dp(32), dp(700)),
                getResources().getDisplayMetrics().heightPixels - dp(40));
        }
    }

    private void showServerDialog() {
        if (servers.isEmpty()) {
            Toast.makeText(this, serverSearchPending ? "Se caută servere..." : "Nu sunt servere disponibile.", Toast.LENGTH_SHORT).show();
            return;
        }
        CharSequence[] items = new CharSequence[servers.size() + 1];
        for (int i = 0; i < servers.size(); i++) {
            SiteServers.Server s = servers.get(i);
            String prefix = (i == currentIdx) ? "▶ " : "   ";
            items[i] = prefix + s.label;
        }
        items[servers.size()] = "   Mod Player Web Integrat (fara browser extern)";

        String title = (channelName != null && !channelName.isEmpty())
            ? ("Alege serverul — " + channelName)
            : "Alege serverul";

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setSingleChoiceItems(items, currentIdx, (DialogInterface dialog, int which) -> {
                dialog.dismiss();
                if (which == servers.size()) {
                    openInAppWebFallback();
                } else {
                    consecutiveFails = 0;
                    switchToServer(which);
                }
            })
            .setNegativeButton("Inapoi", null)
            .show();
    }

    private void switchToServer(int which) {
        if (which < 0 || which >= servers.size()) return;
        cancelPlaybackMonitoring();
        SiteServers.Server target = servers.get(which);
        currentIdx = which;
        refreshIndicators(true);

        if (target.direct) {
            if (usingOriginalPlayer) {
                // Terminăm activitatea veche pentru ca sarcina asincronă a
                // playerului original să nu înlocuiască sursa aleasă manual.
                Intent next = new Intent(this, TvPlayerActivity.class);
                next.putExtra("channel_name", channelName);
                next.putExtra("channel_logo", channelLogo);
                next.putExtra("channel_category", channelCategory);
                next.putExtra("channel_url", baseUrl);
                next.putExtra("selected_direct_url", target.url);
                next.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
                finish();
                overridePendingTransition(0, 0);
                super.startActivity(next);
                overridePendingTransition(0, 0);
            } else playDirect(target);
            return;
        }

        // Server de tip pagina tvron.me: repornim activitatea cu noul URL fara browser extern
        directHls.release();
        Intent next = new Intent(this, TvPlayerActivity.class);
        next.putExtra("channel_name", channelName);
        next.putExtra("channel_logo", channelLogo);
        next.putExtra("channel_category", channelCategory);
        next.putExtra("channel_url", target.url);
        next.putExtra("orig_url", baseUrl);
        next.putExtra("server_idx", which);
        next.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        finish();
        overridePendingTransition(0, 0);
        super.startActivity(next);
        overridePendingTransition(0, 0);
    }

    /** Reda fluxul direct si monitorizeaza atat pornirea, cat si blocarea ulterioara. */
    private void playDirect(final SiteServers.Server target) {
        cancelPlaybackMonitoring();
        final int generation = playbackGeneration;
        View pv = findViewById(ID_PLAYER_VIEW);
        setPanelVisible(ID_ERROR_PANEL, false);
        setPanelVisible(ID_LOADING_PANEL, true);
        playbackMonitor.reset();
        armWatchdog(generation, "Timeout conectare");

        boolean ok = directHls.play(this, pv, target.url, baseUrl, new DirectHls.Callbacks() {
            @Override public void onBuffering() {
                ui.post(() -> {
                    if (generation != playbackGeneration || isFinishing() || isDestroyed()) return;
                    setPanelVisible(ID_LOADING_PANEL, true);
                    armWatchdog(generation, "Buffering prelungit");
                });
            }
            @Override public void onReady() {
                ui.post(() -> {
                    if (generation != playbackGeneration || isFinishing() || isDestroyed()) return;
                    cancelWatchdog();
                    playbackMonitor.reset();
                    setPanelVisible(ID_LOADING_PANEL, false);
                    setPanelVisible(ID_ERROR_PANEL, false);
                    startProgressMonitor(generation);
                });
            }
            @Override public void onError(final String reason) {
                ui.post(() -> {
                    if (generation == playbackGeneration && !isFinishing() && !isDestroyed())
                        triggerAutoFailover(reason);
                });
            }
        });
        if (!ok && generation == playbackGeneration) triggerAutoFailover("Inițializare eșuată");
    }

    private void armWatchdog(final int generation, final String reason) {
        cancelWatchdog();
        watchdogTask = () -> {
            if (generation != playbackGeneration || isFinishing() || isDestroyed()) return;
            DirectHls.Progress progress = directHls.progress();
            if (progress != null && !progress.playWhenReady) {
                // O pauză voluntară nu este o sursă blocată.
                armWatchdog(generation, reason);
            } else triggerAutoFailover(reason);
        };
        ui.postDelayed(watchdogTask, FAILOVER_TIMEOUT_MS);
    }

    private void startProgressMonitor(final int generation) {
        if (monitorTask != null) ui.removeCallbacks(monitorTask);
        monitorTask = new Runnable() {
            @Override public void run() {
                if (generation != playbackGeneration || isFinishing() || isDestroyed()) return;
                DirectHls.Progress progress = directHls.progress();
                if (progress != null) {
                    int state = playbackMonitor.sample(SystemClock.elapsedRealtime(), progress.positionMs, progress.playing);
                    if (state == PlaybackMonitor.STALLED) {
                        triggerAutoFailover("Redarea s-a blocat");
                        return;
                    }
                    if (state == PlaybackMonitor.STABLE) consecutiveFails = 0;
                }
                ui.postDelayed(this, MONITOR_INTERVAL_MS);
            }
        };
        ui.postDelayed(monitorTask, MONITOR_INTERVAL_MS);
    }

    private void triggerAutoFailover(String reason) {
        if (isFinishing() || isDestroyed()) return;
        cancelPlaybackMonitoring();
        consecutiveFails++;
        boolean[] direct = new boolean[servers.size()];
        for (int i = 0; i < servers.size(); i++) direct[i] = servers.get(i).direct;
        int next = PlaybackMonitor.nextDirect(direct, currentIdx, consecutiveFails);
        if (next >= 0) {
            Toast.makeText(this, reason + ": trec la " + servers.get(next).label, Toast.LENGTH_SHORT).show();
            switchToServer(next);
            return;
        }
        directHls.release();
        setPanelVisible(ID_LOADING_PANEL, false);
        setPanelVisible(ID_ERROR_PANEL, false);
        Toast.makeText(this, "Sursele directe nu răspund. Încerc playerul original.", Toast.LENGTH_LONG).show();
        startOriginalPlayer();
        refreshIndicators(false);
    }

    private void cancelWatchdog() {
        if (watchdogTask != null) ui.removeCallbacks(watchdogTask);
        watchdogTask = null;
    }

    private void cancelPlaybackMonitoring() {
        playbackGeneration++;
        cancelWatchdog();
        if (monitorTask != null) ui.removeCallbacks(monitorTask);
        monitorTask = null;
    }

    private void setPanelVisible(int id, boolean visible) {
        View v = findViewById(id);
        if (v != null) v.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    @Override
    protected void onStop() {
        cancelPlaybackMonitoring();
        ui.removeCallbacks(hideControls);
        resumeDirect = directHls.isActive();
        directHls.release();
        super.onStop();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (resumeDirect && currentIdx < servers.size() && servers.get(currentIdx).direct) {
            resumeDirect = false;
            playDirect(servers.get(currentIdx));
        }
        scheduleHideControls();
    }

    @Override
    protected void onDestroy() {
        cancelPlaybackMonitoring();
        ui.removeCallbacks(hideControls);
        ui.removeCallbacks(guideTicker);
        directHls.release();
        bg.shutdownNow();
        super.onDestroy();
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }
}
