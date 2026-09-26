package com.tvrongo.app.ui;

import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Extensie mica peste playerul TVRON GO v1.7: pastram ExoPlayer, grila si
 * resolverul originale. Candidatii gasiti de resolver sunt afisati in topBar.
 * Folosim reflectie doar pentru membrii privati ai propriei aplicatii; codul
 * de redare si descarcare a serverelor ramane cel din APK-ul de baza.
 */
public class ServerPlayerActivity extends PlayerActivity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Object> visible = new ArrayList<>();
    private LinearLayout serverRow;
    private TextView message;
    private int selectedNumber = Integer.MIN_VALUE;
    private boolean stopped;
    private int pollCount;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            Object binding = field(PlayerActivity.class, this, "b");
            LinearLayout top = (LinearLayout) field(binding.getClass(), binding, "topBar");
            TextView title = (TextView) field(binding.getClass(), binding, "channelTitle");
            // Castigam loc in bara EXISTENTA, fara sa modificam layout-ul XML.
            LinearLayout.LayoutParams titleParams = (LinearLayout.LayoutParams) title.getLayoutParams();
            titleParams.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            titleParams.weight = 0;
            title.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * .28f));
            title.setLayoutParams(titleParams);

            serverRow = new LinearLayout(this);
            serverRow.setOrientation(LinearLayout.HORIZONTAL);
            serverRow.setGravity(Gravity.CENTER_VERTICAL);
            message = new TextView(this);
            message.setText("Se caută serverele…");
            message.setTextColor(Color.LTGRAY);
            message.setTextSize(13);
            serverRow.addView(message);
            HorizontalScrollView scroll = new HorizontalScrollView(this);
            scroll.setHorizontalScrollBarEnabled(false);
            scroll.setFillViewport(false);
            scroll.addView(serverRow);
            LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(0, dp(44), 1);
            slot.leftMargin = dp(10);
            top.addView(scroll, top.indexOfChild(title) + 1, slot);
            handler.post(poll);
        } catch (Exception e) {
            Toast.makeText(this, "Selectorul de servere nu este disponibil", Toast.LENGTH_SHORT).show();
        }
    }

    // In original lista este atribuita asincron, pe thread-ul UI. O citim pe
    // thread-ul UI si actualizam si dupa revenirea din background / fallback.
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (stopped || serverRow == null) return;
            try {
                Object value = field(PlayerActivity.class, ServerPlayerActivity.this, "candidates");
                if (value instanceof List) {
                    List<?> fresh = (List<?>) value;
                    if (!sameCandidates(fresh)) render(fresh);
                    if (fresh.isEmpty() && pollCount > 20) {
                        message.setText("Nu sunt servere disponibile");
                    }
                    // Originalul poate trece automat la urmatorul server.
                    // Lasam selectorul vizibil si dupa esecul unui flux.
                }
            } catch (Exception ignored) {
                if (pollCount > 20) message.setText("Serverele nu pot fi citite");
            }
            pollCount++;
            handler.postDelayed(this, pollCount < 60 ? 500 : 2000);
        }
    };

    private boolean sameCandidates(List<?> fresh) {
        if (fresh.size() != visible.size()) return false;
        for (int i = 0; i < fresh.size(); i++) {
            if (fresh.get(i) != visible.get(i)) return false;
        }
        return true;
    }

    private void render(List<?> fresh) throws Exception {
        visible.clear();
        visible.addAll(fresh);
        serverRow.removeAllViews();
        if (visible.isEmpty()) {
            message.setText("Nu sunt servere disponibile");
            serverRow.addView(message);
            return;
        }
        int index = 0;
        for (Object candidate : visible) {
            final Object choice = candidate;
            // Numarul este cel dat de site, NU pozitia in lista (pot lipsi 1/3).
            int number = ((Number) candidate.getClass().getMethod("getServerNumber").invoke(candidate)).intValue();
            final int serverNumber = number;
            String label = number > 0 ? "Server " + number : "Rezervă " + (++index);
            TextView chip = new TextView(this);
            chip.setText(label);
            chip.setContentDescription(label + ", selectează pentru redare");
            chip.setTextColor(Color.WHITE);
            chip.setTextSize(14);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(12), dp(7), dp(12), dp(7));
            chip.setFocusable(true);
            chip.setClickable(true);
            chip.setBackground(background(number == selectedNumber));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(38));
            params.rightMargin = dp(6);
            serverRow.addView(chip, params);
            chip.setOnClickListener(view -> select(choice, serverNumber, chip));
            chip.setOnFocusChangeListener((view, focused) -> {
                if (focused) view.setBackground(background(true));
                else view.setBackground(background(serverNumber == selectedNumber));
            });
        }
    }

    private void select(Object candidate, int number, TextView chip) {
        try {
            // play(StreamCandidate) este metoda privata din playerul original:
            // reconfigureaza ExoPlayer, headerele HTTP si fallback-ul.
            Method play = PlayerActivity.class.getDeclaredMethod("play", candidate.getClass());
            play.setAccessible(true);
            // Permite reselectarea unui server marcat anterior ca esuat de
            // fallback-ul automat al originalului.
            Object tried = field(PlayerActivity.class, this, "triedServers");
            if (tried instanceof java.util.Set) ((java.util.Set<?>) tried).clear();
            play.invoke(this, candidate);
            selectedNumber = number;
            for (int i = 0; i < serverRow.getChildCount(); i++) {
                View view = serverRow.getChildAt(i);
                if (view instanceof TextView) view.setBackground(background(view == chip));
            }
            Toast.makeText(this, "Se încarcă " + chip.getText(), Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Serverul nu a putut fi pornit", Toast.LENGTH_SHORT).show();
        }
    }

    private GradientDrawable background(boolean active) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(active ? Color.rgb(15, 80, 75) : Color.rgb(30, 40, 55));
        shape.setCornerRadius(dp(7));
        shape.setStroke(dp(2), active ? Color.rgb(0, 229, 199) : Color.rgb(90, 105, 120));
        return shape;
    }

    private static Object field(Class<?> owner, Object instance, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(instance);
    }

    private int dp(int value) { return (int) (value * getResources().getDisplayMetrics().density + .5f); }

    @Override protected void onDestroy() {
        stopped = true;
        handler.removeCallbacks(poll);
        super.onDestroy();
    }
}
