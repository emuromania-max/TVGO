package com.tvrongo.app.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

/** Separate TV launcher: no first-launch disclaimer dialog. */
public class TvHomeActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN |
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        TvCatalog catalog = TvCatalog.get(this);
        catalog.startRefresh();
        FrameLayout root = new FrameLayout(this);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{0xFF07111F, 0xFF17364A, 0xFF080F1D}));
        TvChannelList list = new TvChannelList(this, null, channel -> open(this, channel));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER);
        int margin = Math.round(24 * getResources().getDisplayMetrics().density);
        lp.setMargins(margin, margin, margin, margin);
        root.addView(list, lp);
        setContentView(root);
    }
    static void open(Activity activity, TvCatalog.Channel channel) {
        Intent intent = new Intent(activity, TvPlayerActivity.class);
        intent.putExtra("channel_name", channel.name);
        intent.putExtra("channel_url", channel.url);
        intent.putExtra("channel_logo", channel.logo);
        intent.putExtra("channel_category", channel.category);
        activity.startActivity(intent);
    }
}
