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
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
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
 *  1) Pornire instantanee pe fluxurile HLS/TS directe verificate din assets/streams.json
 *     (cu antete HTTP per-CDN, proxy local pentru rundle.tv *-got.htm si Media3 ExoPlayer),
 *     fara a astepta Cloudflare pe tvron.me.
 *  2) Failover automat intre servere la eroare sau timeout de buffering (12s), plus
 *     comutare instant din telecomanda (STANGA/DREAPTA cand controalele nu sunt vizibile,
 *     sau butonul „Server 1/N” / tasta MENU).
 *  3) Nici o deschidere de browser extern: butonul „Site” (btnSite) si orice startActivity
 *     cu Intent.ACTION_VIEW sunt interceptate si transformate in comutare de server sau
 *     player WebView integrat in aplicatie.
 */
public class ServerPlayerActivity extends PlayerActivity {

    // ID-uri din R.id ale APK-ului v1.7-leanback (extrase din resources.arsc).
    private static final int ID_PLAYER_ROOT   = 0x7f080168; // FrameLayout radacina
    private static final int ID_PLAYER_VIEW   = 0x7f080169; // PlayerView Media3
    private static final int ID_CONTROLS      = 0x7f080088; // LinearLayout controlsOverlay
    private static final int ID_BTN_WEB       = 0x7f08006a; // Button „Mod Web”
    private static final int ID_BTN_RETRY     = 0x7f080068; // Button „Reincearca”
    private static final int ID_BTN_SITE      = 0x7f080069; // Button „Site” (reconfigurat intern!)
    private static final int ID_LOADING_PANEL = 0x7f080107; // LinearLayout loading
    private static final int ID_ERROR_PANEL   = 0x7f0800bc; // LinearLayout error

    private static final long FAILOVER_TIMEOUT_MS = 12000L;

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

    private TextView badge;
    private TextView serverBtn;
    private LinearLayout quickBar;
    private Runnable hideBadgeTask;
    private Runnable watchdogTask;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Intent in = getIntent();
        if (in != null) {
            String orig = in.getStringExtra("orig_url");
            String cur = in.getStringExtra("url");
            baseUrl = (orig != null && !orig.isEmpty()) ? orig : cur;
            channelName = in.getStringExtra("name");
            channelLogo = in.getStringExtra("logo");
            channelCategory = in.getStringExtra("category");
            currentIdx = in.getIntExtra("server_idx", 0);
        }

        // Construim imediat lista de servere directe din assets/streams.json
        List<String> directUrls = DirectHls.urlsFor(this, baseUrl);
        if (!directUrls.isEmpty()) {
            List<SiteServers.Server> initial = new ArrayList<>(directUrls.size());
            for (int i = 0; i < directUrls.size(); i++) {
                String u = directUrls.get(i);
                initial.add(new SiteServers.Server(i + 1, labelForUrl(i + 1, u), u, true));
            }
            servers = initial;
            if (currentIdx < 0 || currentIdx >= servers.size()) currentIdx = 0;
        }

        super.onCreate(savedInstanceState);
        attachUi();
        hijackExternalButtons();

        // Daca avem server direct la pozitia curenta, pornim redarea direct fara sa
        // asteptam rezolvarea tvron.me (care poate fi blocata de Cloudflare).
        if (!servers.isEmpty() && currentIdx < servers.size() && servers.get(currentIdx).direct) {
            final SiteServers.Server first = servers.get(currentIdx);
            ui.post(() -> playDirect(first));
        }

        loadAdditionalSiteServersAsync();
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

    private void hijackExternalButtons() {
        // Reconfiguram butonul „Site” (ID_BTN_SITE) incat sa NU deschida niciodata browserul,
        // ci sa deschida selectorul de servere (sau playerul intern daca e un singur server).
        View btnSite = findViewById(ID_BTN_SITE);
        if (btnSite instanceof TextView) {
            ((TextView) btnSite).setText("Servere");
        }
        if (btnSite != null) {
            btnSite.setOnClickListener(v -> showServerDialog());
        }
        View btnRetry = findViewById(ID_BTN_RETRY);
        if (btnRetry != null) {
            btnRetry.setOnClickListener(v -> {
                if (!servers.isEmpty()) {
                    consecutiveFails = 0;
                    switchToServer(currentIdx);
                } else {
                    recreate();
                }
            });
        }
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
            wi.putExtra("url", target != null ? target : "https://tvron.me/");
            wi.putExtra("name", channelName != null ? channelName : "TV Live");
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
        View root = findViewById(ID_PLAYER_ROOT);
        if (root instanceof FrameLayout) {
            FrameLayout fl = (FrameLayout) root;

            // Ecuson colt dreapta-sus cu canalul + serverul curent
            badge = new TextView(this);
            badge.setTextColor(Color.WHITE);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            int padH = dp(14), padV = dp(7);
            badge.setPadding(padH, padV, padH, padV);
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setColor(0xCC0F172A);
            badgeBg.setCornerRadius(dp(10));
            badgeBg.setStroke(dp(1), 0x6638BDF8);
            badge.setBackground(badgeBg);
            badge.setVisibility(View.GONE);

            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
            blp.setMargins(dp(24), dp(20), dp(24), dp(20));
            fl.addView(badge, blp);
        }

        // Adaugam butonul „Server X/N” + bara rapida de servere in controlsOverlay
        View controls = findViewById(ID_CONTROLS);
        View btnWeb = findViewById(ID_BTN_WEB);
        if (btnWeb != null && btnWeb.getParent() instanceof LinearLayout) {
            LinearLayout row = (LinearLayout) btnWeb.getParent();
            serverBtn = buildActionPill(serverButtonLabel(), true);
            serverBtn.setOnClickListener(v -> showServerDialog());

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(dp(10));
            int idx = row.indexOfChild(btnWeb);
            row.addView(serverBtn, Math.max(0, idx), lp);
            serverBtn.setNextFocusRightId(ID_BTN_WEB);
            btnWeb.setNextFocusLeftId(serverBtn.getId());

            // De asemenea, ne asiguram ca „Mod Web” deschide doar WebViewActivity intern
            btnWeb.setOnClickListener(v -> openInAppWebFallback());
        } else if (controls instanceof LinearLayout) {
            LinearLayout col = (LinearLayout) controls;
            serverBtn = buildActionPill(serverButtonLabel(), true);
            serverBtn.setOnClickListener(v -> showServerDialog());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(8);
            col.addView(serverBtn, lp);
        }

        if (controls instanceof LinearLayout) {
            LinearLayout col = (LinearLayout) controls;
            quickBar = new LinearLayout(this);
            quickBar.setOrientation(LinearLayout.HORIZONTAL);
            quickBar.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
            qlp.topMargin = dp(8);
            col.addView(quickBar, qlp);
            rebuildQuickBar();
        }

        refreshIndicators(true);
    }

    private void rebuildQuickBar() {
        if (quickBar == null) return;
        quickBar.removeAllViews();
        if (servers.size() <= 1) {
            quickBar.setVisibility(View.GONE);
            return;
        }
        quickBar.setVisibility(View.VISIBLE);
        int maxPills = Math.min(servers.size(), 7);
        for (int i = 0; i < maxPills; i++) {
            final int idx = i;
            boolean active = (i == currentIdx);
            TextView pill = buildServerChip("S" + (i + 1), active);
            pill.setOnClickListener(v -> {
                consecutiveFails = 0;
                switchToServer(idx);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(dp(8));
            quickBar.addView(pill, lp);
        }
    }

    private TextView buildActionPill(String label, boolean accent) {
        TextView tv = new TextView(this);
        tv.setId(View.generateViewId());
        tv.setText(label);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(16), dp(9), dp(16), dp(9));
        tv.setFocusable(true);
        tv.setFocusableInTouchMode(true);
        tv.setClickable(true);
        stylePill(tv, false, accent);
        tv.setOnFocusChangeListener((v, hasFocus) -> stylePill(tv, hasFocus, accent));
        return tv;
    }

    private TextView buildServerChip(String label, boolean active) {
        TextView tv = new TextView(this);
        tv.setId(View.generateViewId());
        tv.setText(label);
        tv.setTextColor(active ? 0xFF06131F : Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(12), dp(6), dp(12), dp(6));
        tv.setFocusable(true);
        tv.setFocusableInTouchMode(true);
        tv.setClickable(true);
        styleChip(tv, false, active);
        tv.setOnFocusChangeListener((v, hasFocus) -> styleChip(tv, hasFocus, active));
        return tv;
    }

    private void stylePill(TextView tv, boolean focused, boolean accent) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(8));
        if (focused) {
            bg.setColor(0xFF0EA5E9);
            bg.setStroke(dp(2), Color.WHITE);
        } else if (accent) {
            bg.setColor(0xE60284C7);
            bg.setStroke(dp(1), 0x807DD3FC);
        } else {
            bg.setColor(0xCC1E293B);
            bg.setStroke(dp(1), 0x6694A3B8);
        }
        tv.setBackground(bg);
    }

    private void styleChip(TextView tv, boolean focused, boolean active) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(6));
        if (focused) {
            bg.setColor(0xFF38BDF8);
            bg.setStroke(dp(2), Color.WHITE);
            tv.setTextColor(0xFF06131F);
        } else if (active) {
            bg.setColor(0xFF22D3EE);
            bg.setStroke(dp(1), Color.WHITE);
            tv.setTextColor(0xFF06131F);
        } else {
            bg.setColor(0xB31E293B);
            bg.setStroke(dp(1), 0x5594A3B8);
            tv.setTextColor(Color.WHITE);
        }
        tv.setBackground(bg);
    }

    private String serverButtonLabel() {
        int total = servers.size();
        if (total == 0) return "Servere";
        int shown = Math.min(currentIdx + 1, total);
        return "Server " + shown + "/" + total;
    }

    private void refreshIndicators(boolean flashBadge) {
        if (serverBtn != null) {
            serverBtn.setText(serverButtonLabel());
        }
        rebuildQuickBar();
        if (badge != null && !servers.isEmpty() && currentIdx < servers.size()) {
            SiteServers.Server cur = servers.get(currentIdx);
            String title = (channelName != null && !channelName.isEmpty()) ? (channelName + "  •  ") : "";
            badge.setText(title + cur.label + " (" + (currentIdx + 1) + "/" + servers.size() + ")");
            if (flashBadge) showBadgeTemporarily();
        }
    }

    private void showBadgeTemporarily() {
        if (badge == null) return;
        badge.setVisibility(View.VISIBLE);
        if (hideBadgeTask != null) ui.removeCallbacks(hideBadgeTask);
        hideBadgeTask = () -> {
            if (badge != null) badge.setVisibility(View.GONE);
        };
        ui.postDelayed(hideBadgeTask, 4500);
    }

    // --------------------------------------------------- incarcare servere suplimentare

    private void loadAdditionalSiteServersAsync() {
        final String target = baseUrl;
        if (target == null || target.isEmpty()) return;
        final List<String> direct = DirectHls.urlsFor(this, target);
        bg.execute(() -> {
            List<SiteServers.Server> siteList = Collections.emptyList();
            try {
                siteList = SiteServers.fetch(target);
            } catch (Throwable ignored) {}

            // Pastram fluxurile directe pe primele pozitii, apoi adaugam eventualele pagini
            // de server suplimentare descoperite pe tvron.me.
            final List<SiteServers.Server> merged = new ArrayList<>();
            Set<String> seen = new LinkedHashSet<>();
            int num = 1;
            for (String u : direct) {
                if (u != null && !u.isEmpty() && seen.add(u)) {
                    merged.add(new SiteServers.Server(num, labelForUrl(num, u), u, true));
                    num++;
                }
            }
            for (SiteServers.Server s : siteList) {
                if (s.url != null && !s.url.isEmpty() && seen.add(s.url)) {
                    merged.add(new SiteServers.Server(num,
                        s.direct ? labelForUrl(num, s.url) : ("Server Web " + num),
                        s.url, s.direct));
                    num++;
                }
            }

            if (merged.isEmpty()) return;
            ui.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                boolean wasEmpty = servers.isEmpty();
                servers = merged;
                if (currentIdx >= servers.size()) currentIdx = 0;
                refreshIndicators(false);
                if (wasEmpty && servers.get(currentIdx).direct) {
                    playDirect(servers.get(currentIdx));
                }
            });
        });
    }

    // --------------------------------------------------- telecomanda & meniu

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            int code = event.getKeyCode();
            if (code == KeyEvent.KEYCODE_MENU
                    || code == KeyEvent.KEYCODE_INFO
                    || code == KeyEvent.KEYCODE_GUIDE
                    || code == KeyEvent.KEYCODE_CAPTIONS
                    || code == KeyEvent.KEYCODE_PROG_YELLOW
                    || code == KeyEvent.KEYCODE_PROG_BLUE) {
                showServerDialog();
                return true;
            }
            // Cand panoul de controale este ascuns, STANGA/DREAPTA sau CH+/CH- comuta rapid serverul!
            View controls = findViewById(ID_CONTROLS);
            boolean controlsHidden = (controls == null || controls.getVisibility() != View.VISIBLE);
            if (controlsHidden && servers.size() > 1) {
                if (code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_CHANNEL_UP) {
                    consecutiveFails = 0;
                    switchToServer((currentIdx + 1) % servers.size());
                    return true;
                }
                if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_CHANNEL_DOWN) {
                    consecutiveFails = 0;
                    switchToServer((currentIdx - 1 + servers.size()) % servers.size());
                    return true;
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private void showServerDialog() {
        if (servers.isEmpty()) {
            Toast.makeText(this, "Se incarca lista de servere...", Toast.LENGTH_SHORT).show();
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
        cancelWatchdog();
        SiteServers.Server target = servers.get(which);
        currentIdx = which;
        refreshIndicators(true);

        if (target.direct) {
            playDirect(target);
            return;
        }

        // Server de tip pagina tvron.me: repornim activitatea cu noul URL fara browser extern
        directHls.release();
        Intent next = new Intent(this, ServerPlayerActivity.class);
        next.putExtra("name", channelName);
        next.putExtra("logo", channelLogo);
        next.putExtra("category", channelCategory);
        next.putExtra("url", target.url);
        next.putExtra("orig_url", baseUrl);
        next.putExtra("server_idx", which);
        next.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        finish();
        overridePendingTransition(0, 0);
        super.startActivity(next);
        overridePendingTransition(0, 0);
    }

    /** Reda un flux HLS/TS direct in PlayerView fara a reporni activitatea. */
    private void playDirect(final SiteServers.Server target) {
        cancelWatchdog();
        View pv = findViewById(ID_PLAYER_VIEW);
        setPanelVisible(ID_ERROR_PANEL, false);
        setPanelVisible(ID_LOADING_PANEL, true);

        // Watchdog: daca streamul nu intra in STATE_READY in 12s, comutam automat pe urmatorul server
        watchdogTask = () -> {
            if (isFinishing() || isDestroyed()) return;
            triggerAutoFailover("Timeout conectare pe " + target.label);
        };
        ui.postDelayed(watchdogTask, FAILOVER_TIMEOUT_MS);

        boolean ok = directHls.play(this, pv, target.url, baseUrl, new DirectHls.Callbacks() {
            @Override public void onBuffering() {
                ui.post(() -> setPanelVisible(ID_LOADING_PANEL, true));
            }
            @Override public void onReady() {
                ui.post(() -> {
                    cancelWatchdog();
                    consecutiveFails = 0;
                    setPanelVisible(ID_LOADING_PANEL, false);
                    setPanelVisible(ID_ERROR_PANEL, false);
                });
            }
            @Override public void onError(final String reason) {
                ui.post(() -> {
                    cancelWatchdog();
                    triggerAutoFailover(reason);
                });
            }
        });

        if (!ok) {
            cancelWatchdog();
            triggerAutoFailover("Initializare esuata");
        }
    }

    private void triggerAutoFailover(String reason) {
        if (isFinishing() || isDestroyed()) return;
        consecutiveFails++;
        if (servers.size() > 1 && consecutiveFails < servers.size()) {
            int nextIdx = (currentIdx + 1) % servers.size();
            SiteServers.Server nextSrv = servers.get(nextIdx);
            Toast.makeText(this,
                "Comut automat pe " + nextSrv.label + "...",
                Toast.LENGTH_SHORT).show();
            switchToServer(nextIdx);
        } else {
            // Am epuizat toate serverele directe -> afisam panoul de eroare cu optiunea Servere / Mod Web intern
            setPanelVisible(ID_LOADING_PANEL, false);
            setPanelVisible(ID_ERROR_PANEL, true);
            Toast.makeText(this,
                "Flux indisponibil momentan. Apasa OK pe Servere sau Mod Web.",
                Toast.LENGTH_LONG).show();
        }
    }

    private void cancelWatchdog() {
        if (watchdogTask != null) {
            ui.removeCallbacks(watchdogTask);
            watchdogTask = null;
        }
    }

    private void setPanelVisible(int id, boolean visible) {
        View v = findViewById(id);
        if (v != null) v.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    @Override
    protected void onStop() {
        cancelWatchdog();
        if (directHls.isActive()) {
            directHls.release();
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        cancelWatchdog();
        directHls.release();
        if (hideBadgeTask != null) ui.removeCallbacks(hideBadgeTask);
        bg.shutdownNow();
        super.onDestroy();
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }
}
