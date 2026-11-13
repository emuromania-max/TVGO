package com.tvrongo.app.ui;

import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Extinde playerul original, fara sa inlocuiasca ExoPlayer sau catalogul.
 *
 * Meniul „Servere" arata, pentru acelasi canal, TOATE sursele disponibile:
 *  - serverele descoperite pe site (serversData din embed_player);
 *  - sursele suplimentare: candidati inclusi in APK + cele adaugate de utilizator
 *    (ExtraSources: assets/streams_extra.json + filesDir/extra_sources.json);
 *  - lista originala de rezerva a resolverului v1.7;
 * plus „Adaugă sursă…” / „Șterge o sursă adăugată…”.
 */
public class ServerPlayerActivity extends PlayerActivity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<SiteServers.Option> siteOptions = new ArrayList<>();
    private final List<Object> nativeOptions = new ArrayList<>();
    private final List<ExtraSources.Entry> extraOptions = new ArrayList<>();
    private TextView dropdown;
    private View video;
    private FrameLayout webOverlay;
    private WebView web;
    private boolean destroyed;
    private boolean discoveryFinished;
    private SiteServers.Option directOption;
    private ExtraSources.Entry directExtra;
    private String channelUrl;
    private int pollCount;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        channelUrl = getIntent().getStringExtra("channel_url");
        try {
            Object binding = field(PlayerActivity.class, this, "b");
            LinearLayout top = (LinearLayout) field(binding.getClass(), binding, "topBar");
            TextView title = (TextView) field(binding.getClass(), binding, "channelTitle");
            video = (View) field(binding.getClass(), binding, "playerView");
            LinearLayout.LayoutParams titleParams = (LinearLayout.LayoutParams) title.getLayoutParams();
            titleParams.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            titleParams.weight = 0;
            title.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * .36f));
            title.setLayoutParams(titleParams);

            dropdown = new TextView(this);
            dropdown.setText("Servere: se caută… ▾");
            dropdown.setTextSize(15);
            dropdown.setTextColor(Color.WHITE);
            dropdown.setGravity(Gravity.CENTER);
            dropdown.setPadding(dp(12), dp(6), dp(12), dp(6));
            dropdown.setFocusable(true);
            dropdown.setClickable(true);
            dropdown.setBackground(background(false));
            dropdown.setOnFocusChangeListener((view, focused) -> view.setBackground(background(focused)));
            dropdown.setOnClickListener(view -> showServers());
            LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(0, dp(42), 1);
            slot.leftMargin = dp(10);
            top.addView(dropdown, top.indexOfChild(title) + 1, slot);
            handler.post(pollOriginal);
            discoverSite();
            loadExtras();
        } catch (Exception e) {
            Toast.makeText(this, "Meniul de servere nu a putut fi afișat", Toast.LENGTH_SHORT).show();
        }
    }

    /** Nu asteptam resolverul original: acesta elimina optiunile care nu trec
     * prin regexp-ul vechi din player.php, chiar daca merg in browser. */
    private void discoverSite() {
        new Thread(() -> {
            List<SiteServers.Option> found = new ArrayList<>();
            try {
                if (channelUrl != null && channelUrl.startsWith("https://tvron.me/")) {
                    String page = fetch(channelUrl, "https://tvron.me/");
                    String id = SiteServers.embedId(page);
                    if (id != null) {
                        String embed = fetch("https://tvron.me/embed_player.php?id=" + id, channelUrl);
                        found = SiteServers.parse(embed, id);
                    }
                }
            } catch (Exception ignored) { }
            final List<SiteServers.Option> result = found;
            handler.post(() -> {
                if (destroyed || dropdown == null) return;
                discoveryFinished = true;
                siteOptions.clear();
                siteOptions.addAll(result);
                updateLabel();
            });
        }, "tvron-site-servers").start();
    }

    /** Sursele suplimentare (candidati din APK + cele adaugate de utilizator). */
    private void loadExtras() {
        new Thread(() -> {
            List<ExtraSources.Entry> found = ExtraSources.load(
                this, channelUrl == null ? "" : channelUrl);
            final List<ExtraSources.Entry> result = new ArrayList<>(found);
            handler.post(() -> {
                if (destroyed || dropdown == null) return;
                extraOptions.clear();
                extraOptions.addAll(result);
                updateLabel();
            });
        }, "tvron-extra-sources").start();
    }

    private String fetch(String url, String referer) throws Exception {
        // Folosim acelasi client HTTP din aplicatia originala (User-Agent,
        // Referer, cookie-uri / strategii de retea), nu un parser de fluxuri.
        Class<?> api = Class.forName("com.tvrongo.app.data.TvroApiClient");
        Object instance = api.getField("INSTANCE").get(null);
        Object result = api.getMethod("getSmart", String.class, String.class)
            .invoke(instance, url, referer);
        return result instanceof String ? (String) result : "";
    }

    /** Lista originala ramane rezerva cand site-ul nu poate fi citit. */
    private final Runnable pollOriginal = new Runnable() {
        @Override public void run() {
            if (destroyed || dropdown == null) return;
            try {
                Object raw = field(PlayerActivity.class, ServerPlayerActivity.this, "candidates");
                if (raw instanceof List && !sameCandidates((List<?>) raw)) {
                    nativeOptions.clear();
                    nativeOptions.addAll((List<?>) raw);
                    updateLabel();
                }
            } catch (Exception ignored) { }
            // Resolverul original poate termina dupa ce utilizatorul a ales
            // web. Nu lasam un al doilea flux audio pornit in spate.
            if (webOverlay != null) {
                releaseNative();
                hideNativeOverlays();
            }
            pollCount++;
            handler.postDelayed(this, pollCount < 60 ? 500 : 2000);
        }
    };

    private boolean sameCandidates(List<?> fresh) {
        if (fresh.size() != nativeOptions.size()) return false;
        for (int i = 0; i < fresh.size(); i++) {
            if (fresh.get(i) != nativeOptions.get(i)) return false;
        }
        return true;
    }

    private void updateLabel() {
        if (dropdown == null) return;
        int total = siteOptions.size() + extraOptions.size() + nativeOptions.size();
        if (total > 0) dropdown.setText("Servere (" + total + ") ▾");
        else dropdown.setText(discoveryFinished ? "Surse: niciuna — adaugă ▾" : "Servere: se caută… ▾");
    }

    private void showServers() {
        PopupMenu menu = new PopupMenu(this, dropdown);
        final List<Object> picks = new ArrayList<>();
        int order = 0;
        for (int i = 0; i < siteOptions.size(); i++) {
            menu.getMenu().add(1, order, order, siteOptions.get(i).label());
            picks.add(siteOptions.get(i));
            order++;
        }
        for (ExtraSources.Entry entry : extraOptions) {
            menu.getMenu().add(2, order, order, ExtraSources.menuLabel(entry));
            picks.add(entry);
            order++;
        }
        for (int i = 0; i < nativeOptions.size(); i++) {
            int number = number(nativeOptions.get(i));
            menu.getMenu().add(3, order, order, number > 0 ? "Rezervă " + number : "Rezervă " + (i + 1));
            picks.add(nativeOptions.get(i));
            order++;
        }
        boolean hasUserExtras = !ExtraSources.userEntries(this, channelUrl == null ? "" : channelUrl).isEmpty();
        if (hasUserExtras) {
            menu.getMenu().add(4, order, order, "🗑 Șterge o sursă adăugată…");
            picks.add("delete");
            order++;
        }
        menu.getMenu().add(4, order, order, "➕ Adaugă sursă…");
        picks.add("add");
        if (siteOptions.isEmpty() && extraOptions.isEmpty() && nativeOptions.isEmpty()) {
            Toast.makeText(this,
                discoveryFinished ? "Nicio sursă găsită — poți adăuga una manual" : "Se caută serverele…",
                Toast.LENGTH_SHORT).show();
        }
        menu.setOnMenuItemClickListener(item -> {
            Object pick = picks.get(item.getItemId());
            if ("add".equals(pick)) { showAddDialog(); return true; }
            if ("delete".equals(pick)) { showDeleteDialog(); return true; }
            if (pick instanceof ExtraSources.Entry) {
                chooseExtra((ExtraSources.Entry) pick);
                return true;
            }
            if (pick instanceof SiteServers.Option) {
                chooseSite((SiteServers.Option) pick);
                return true;
            }
            directOption = null;
            directExtra = null;
            closeWeb();
            selectNative(pick);
            dropdown.setText(item.getTitle() + " ▾");
            return true;
        });
        menu.show();
    }

    private int number(Object candidate) {
        try { return ((Number) candidate.getClass().getMethod("getServerNumber").invoke(candidate)).intValue(); }
        catch (Exception ignored) { return 0; }
    }

    private void chooseSite(SiteServers.Option option) {
        dropdown.setText(option.label() + " ▾");
        // Confirmat din Network (PRO TV, Server 2): un playlist HLS direct,
        // cu Origin si Referer de la tvron.me. Nu confundam Server 4 (un HTML
        // intermediar de pe alt domeniu) cu un playlist video.
        if ("https://tvron.me/pro-tv-hd-live".equals(channelUrl) && option.number == 2) {
            if (playDirectProTv(option)) return;
        }
        openSitePlayer(option);
    }

    private boolean playDirectProTv(SiteServers.Option option) {
        closeWeb();
        releaseNative();
        directOption = option;
        try {
            Object player = DirectHls.start(this, video,
                "https://dokagents.site/live/2pro/mono.m3u8",
                "https://tvron.me", "https://tvron.me/",
                () -> handler.post(() -> {
                    if (!destroyed && directOption == option) {
                        directOption = null;
                        Toast.makeText(this, "Fluxul direct a eșuat; încerc playerul web", Toast.LENGTH_LONG).show();
                        openSitePlayer(option);
                    }
                }));
            setExoPlayer(player);
            hideNativeOverlays();
            dropdown.setText(option.label() + " ▶ ▾");
            return true;
        } catch (Exception error) {
            directOption = null;
            Toast.makeText(this, "Nu pot porni fluxul direct; încerc playerul web", Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    /** O sursa suplimentara (adaugata sau candidat): HLS direct, apoi web. */
    private void chooseExtra(final ExtraSources.Entry entry) {
        dropdown.setText(entry.label + " ▾");
        closeWeb();
        releaseNative();
        directOption = null;
        directExtra = entry;
        try {
            Object player = DirectHls.start(this, video, entry.url,
                "https://tvron.me", "https://tvron.me/",
                () -> handler.post(() -> {
                    if (!destroyed && directExtra == entry) {
                        directExtra = null;
                        Toast.makeText(this, "Fluxul direct a eșuat; încerc playerul web", Toast.LENGTH_LONG).show();
                        openWeb(entry.url, "https://tvron.me/");
                    }
                }));
            setExoPlayer(player);
            hideNativeOverlays();
            dropdown.setText(entry.label + " ▶ ▾");
        } catch (Exception error) {
            directExtra = null;
            openWeb(entry.url, "https://tvron.me/");
        }
    }

    private void setExoPlayer(Object player) throws Exception {
        Field f = PlayerActivity.class.getDeclaredField("exoPlayer");
        f.setAccessible(true);
        f.set(this, player);
    }

    private boolean selectNative(Object candidate) {
        try {
            Method play = PlayerActivity.class.getDeclaredMethod("play", candidate.getClass());
            play.setAccessible(true);
            Object tried = field(PlayerActivity.class, this, "triedServers");
            if (tried instanceof java.util.Set) ((java.util.Set<?>) tried).clear();
            play.invoke(this, candidate);
            return true;
        } catch (Exception e) {
            Toast.makeText(this, "Redarea nativă a eșuat", Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    private void openSitePlayer(SiteServers.Option option) {
        openWeb(option.playerUrl(), "https://tvron.me/embed_player.php?id=" + option.playerId);
    }

    /** WebView pentru orice URL (pagina player.php de pe site sau un link direct). */
    private void openWeb(String url, String referer) {
        directOption = null;
        directExtra = null;
        closeWeb();
        releaseNative();
        webOverlay = new FrameLayout(this);
        webOverlay.setBackgroundColor(Color.BLACK);
        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setMediaPlaybackRequiresUserGesture(false);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.getSettings().setMixedContentMode(android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String scheme = request.getUrl().getScheme();
                return !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme));
            }
        });
        webOverlay.addView(web, new FrameLayout.LayoutParams(-1, -1));
        TextView close = new TextView(this);
        close.setText("✕ Închide playerul web");
        close.setTextColor(Color.WHITE);
        close.setTextSize(15);
        close.setPadding(dp(12), dp(9), dp(12), dp(9));
        close.setFocusable(true);
        close.setBackground(background(false));
        close.setOnClickListener(view -> {
            closeWeb();
            restartNative();
        });
        FrameLayout.LayoutParams closeParams = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT);
        closeParams.setMargins(dp(8), dp(8), dp(8), dp(8));
        webOverlay.addView(close, closeParams);
        // PlayerView este un FrameLayout: suprapunem WebView-ul doar peste video,
        // fara a reutiliza LayoutParams din ConstraintLayout (ar strica layout-ul).
        ((ViewGroup) video).addView(webOverlay, new FrameLayout.LayoutParams(-1, -1));
        hideNativeOverlays();
        Map<String, String> headers = new HashMap<>();
        headers.put("Referer", referer);
        web.loadUrl(url, headers);
        close.requestFocus();
    }

    // ---------------------------------------------------- surse adaugate

    private void showAddDialog() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(16), dp(4), dp(16), 0);
        final EditText label = new EditText(this);
        label.setHint("Etichetă (ex. „Server 2 backup”)");
        label.setInputType(InputType.TYPE_CLASS_TEXT);
        form.addView(label, new LinearLayout.LayoutParams(-1, -2));
        final EditText url = new EditText(this);
        url.setHint("URL stream (.m3u8, proxy.php…) sau pagină");
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        LinearLayout.LayoutParams urlParams = new LinearLayout.LayoutParams(-1, -2);
        urlParams.topMargin = dp(8);
        form.addView(url, urlParams);
        new AlertDialog.Builder(this)
            .setTitle("Adaugă sursă pentru acest canal")
            .setView(form)
            .setPositiveButton("Salvează", (dialog, which) -> {
                String text = url.getText().toString().trim();
                if (!text.startsWith("http")) {
                    Toast.makeText(this, "URL invalid — trebuie să înceapă cu http(s)://", Toast.LENGTH_LONG).show();
                    return;
                }
                try {
                    ExtraSources.add(this, channelUrl == null ? "" : channelUrl,
                        label.getText().toString(), text);
                    loadExtras();
                    Toast.makeText(this, "Sursa a fost adăugată în meniul de servere", Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    Toast.makeText(this, "Nu am putut salva sursa", Toast.LENGTH_SHORT).show();
                }
            })
            .setNegativeButton("Renunță", null)
            .show();
    }

    private void showDeleteDialog() {
        final List<ExtraSources.Entry> user =
            ExtraSources.userEntries(this, channelUrl == null ? "" : channelUrl);
        if (user.isEmpty()) {
            Toast.makeText(this, "Nu ai surse adăugate manual", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[user.size()];
        for (int i = 0; i < user.size(); i++) labels[i] = user.get(i).label + "\n" + user.get(i).url;
        new AlertDialog.Builder(this)
            .setTitle("Șterge o sursă adăugată")
            .setItems(labels, (dialog, which) -> {
                try {
                    ExtraSources.remove(this, channelUrl == null ? "" : channelUrl, user.get(which).url);
                    loadExtras();
                    Toast.makeText(this, "Sursa a fost ștearsă", Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    Toast.makeText(this, "Nu am putut șterge sursa", Toast.LENGTH_SHORT).show();
                }
            })
            .setNegativeButton("Renunță", null)
            .show();
    }

    private void hideNativeOverlays() {
        try {
            Object binding = field(PlayerActivity.class, this, "b");
            ((View) field(binding.getClass(), binding, "offlineOverlay")).setVisibility(View.GONE);
            ((View) field(binding.getClass(), binding, "loadingOverlay")).setVisibility(View.GONE);
        } catch (Exception ignored) { }
    }

    private void releaseNative() {
        try {
            if (field(PlayerActivity.class, this, "exoPlayer") == null) return;
            Method release = PlayerActivity.class.getDeclaredMethod("releasePlayer");
            release.setAccessible(true);
            release.invoke(this);
        } catch (Exception ignored) { }
    }

    private void restartNative() {
        try {
            Method start = PlayerActivity.class.getDeclaredMethod("startLoad");
            start.setAccessible(true);
            start.invoke(this);
        } catch (Exception ignored) { }
    }

    private void closeWeb() {
        directExtra = null;
        if (web != null) {
            web.stopLoading();
            web.loadUrl("about:blank");
            web.destroy();
            web = null;
        }
        if (webOverlay != null) {
            ((ViewGroup) video).removeView(webOverlay);
            webOverlay = null;
        }
    }

    private static Object field(Class<?> owner, Object instance, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(instance);
    }
    private GradientDrawable background(boolean focused) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(focused ? Color.rgb(15, 80, 75) : Color.rgb(30, 40, 55));
        shape.setCornerRadius(dp(7));
        shape.setStroke(dp(2), focused ? Color.rgb(0, 229, 199) : Color.rgb(90, 105, 120));
        return shape;
    }
    private int dp(int value) { return (int) (value * getResources().getDisplayMetrics().density + .5f); }

    @Override public void onBackPressed() {
        if (webOverlay != null) {
            closeWeb();
            restartNative();
        } else {
            super.onBackPressed();
        }
    }

    @Override protected void onDestroy() {
        destroyed = true;
        directOption = null;
        directExtra = null;
        handler.removeCallbacks(pollOriginal);
        closeWeb();
        super.onDestroy();
    }
}
