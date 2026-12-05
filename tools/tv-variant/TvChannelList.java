package com.tvrongo.app.ui;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.util.List;

/** TV-first channel list, usable both on the home screen and in the player dialog. */
final class TvChannelList extends LinearLayout {
    interface OnChannel { void select(TvCatalog.Channel channel); }
    private final Activity activity;
    private final TvCatalog catalog;
    private final List<TvCatalog.Channel> channels;
    private final int initialSelection;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final BaseAdapter adapter;
    private final ListView list;
    private final Runnable refresh = new Runnable() {
        public void run() {
            for (int i = 0; i < list.getChildCount(); i++) {
                int position = list.getFirstVisiblePosition() + i;
                if (position >= channels.size()) break;
                TextView current = list.getChildAt(i).findViewWithTag("now");
                if (current != null) current.setText(nowText(channels.get(position)));
            }
            ui.postDelayed(this, 8000);
        }
    };

    TvChannelList(Activity activity, String currentUrl, OnChannel onChannel) {
        super(activity);
        this.activity = activity;
        this.catalog = TvCatalog.get(activity);
        this.channels = catalog.channels();
        int selected = 0;
        if (currentUrl != null) {
            for (int i = 0; i < channels.size(); i++) {
                if (currentUrl.equals(channels.get(i).url)) { selected = i; break; }
            }
        }
        this.initialSelection = selected;
        setOrientation(VERTICAL);
        setPadding(dp(22), dp(16), dp(22), dp(16));
        setBackground(panel(0xEC0B1727, 0x885FE7F5, 22));
        TextView title = new TextView(activity);
        title.setText("TVRomania  ·  CANALE");
        title.setTextColor(Color.WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextSize(22);
        addView(title, new LinearLayout.LayoutParams(-1, -2));
        TextView hint = new TextView(activity);
        hint.setText("Alege un post  •  OK pentru redare");
        hint.setTextColor(0xFFABC8D6); hint.setTextSize(13);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(-1, -2);
        hintLp.bottomMargin = dp(12);
        addView(hint, hintLp);
        list = new ListView(activity);
        list.setDivider(null);
        list.setVerticalScrollBarEnabled(true);
        list.setItemsCanFocus(true);
        list.setSelector(android.R.color.transparent);
        adapter = new BaseAdapter() {
            public int getCount() { return channels.size(); }
            public Object getItem(int position) { return channels.get(position); }
            public long getItemId(int position) { return position; }
            public View getView(int position, View convert, ViewGroup parent) {
                TvCatalog.Channel channel = channels.get(position);
                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(VERTICAL);
                row.setPadding(dp(16), dp(9), dp(16), dp(9));
                row.setFocusable(true); row.setClickable(true);
                row.setBackground(panel(0xAA253A50, 0x665FCBD8, 12));
                TextView name = new TextView(activity);
                name.setText(channel.name); name.setTextSize(17);
                name.setTextColor(Color.WHITE); name.setTypeface(Typeface.DEFAULT_BOLD);
                name.setMaxLines(1);
                row.addView(name);
                TextView current = new TextView(activity);
                current.setTag("now");
                current.setText(nowText(channel));
                current.setTextColor(0xFFB6CFDB); current.setTextSize(12);
                current.setMaxLines(1);
                current.setEllipsize(android.text.TextUtils.TruncateAt.END);
                row.addView(current);
                row.setOnFocusChangeListener((v, focused) -> row.setBackground(
                    panel(focused ? 0xEE176D83 : 0xAA253A50, focused ? 0xFFFFFFFF : 0x665FCBD8, 12)));
                row.setOnClickListener(v -> onChannel.select(channel));
                LinearLayout container = new LinearLayout(activity);
                container.setPadding(0, dp(3), 0, dp(3));
                container.setOrientation(VERTICAL);
                container.addView(row, new LinearLayout.LayoutParams(-1, -2));
                return container;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> onChannel.select(channels.get(position)));
        addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        list.requestFocus();
    }
    private String nowText(TvCatalog.Channel channel) {
        String now = catalog.now(channel.url);
        return now == null ? (catalog.hasGuideCheck(channel.url) ? "Program indisponibil" : "Se verifică programul…") : "ACUM  ·  " + now;
    }
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        list.post(() -> { if (!channels.isEmpty()) { list.setSelection(initialSelection); list.requestFocus(); } });
        ui.postDelayed(refresh, 8000);
    }
    @Override protected void onDetachedFromWindow() { ui.removeCallbacks(refresh); super.onDetachedFromWindow(); }
    private int dp(int v) { return Math.round(v * activity.getResources().getDisplayMetrics().density); }
    private GradientDrawable panel(int bg, int stroke, int radius) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{bg, 0xEF102639});
        d.setCornerRadius(dp(radius)); d.setStroke(dp(1), stroke); return d;
    }
}
