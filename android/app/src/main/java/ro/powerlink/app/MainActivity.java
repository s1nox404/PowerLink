package ro.powerlink.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int BACKGROUND = Color.rgb(15, 20, 28);
    private static final int SURFACE = Color.rgb(26, 34, 45);
    private static final int TEXT = Color.rgb(241, 245, 249);
    private static final int MUTED = Color.rgb(156, 169, 185);
    private static final int GREEN = Color.rgb(70, 207, 151);
    private static final int RED = Color.rgb(245, 132, 132);

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ArrayList<Button> actionButtons = new ArrayList<>();
    private PairingStore store;
    private EditText mac;
    private EditText address;
    private EditText token;
    private TextView status;
    private Button save;
    private boolean busy;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        store = new PairingStore(this);
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(BACKGROUND);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BACKGROUND);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(24), dp(28), dp(24), dp(24));
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            layout.setPadding(dp(24), dp(28) + insets.getSystemWindowInsetTop(),
                dp(24), dp(24) + insets.getSystemWindowInsetBottom());
            return insets;
        });
        scroll.addView(layout, new ScrollView.LayoutParams(-1, -2));

        TextView heading = label("PowerLink", 34, TEXT);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        layout.addView(heading);
        addSpace(layout, 4);
        layout.addView(label("PC power control", 15, MUTED));
        addSpace(layout, 24);

        LinearLayout statusCard = new LinearLayout(this);
        statusCard.setOrientation(LinearLayout.VERTICAL);
        statusCard.setPadding(dp(16), dp(15), dp(16), dp(15));
        statusCard.setBackground(rounded(SURFACE, 16));
        statusCard.addView(label("STATUS", 12, MUTED));
        addSpace(statusCard, 6);
        status = label("Configure your PC to get started.", 15, TEXT);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        statusCard.addView(status);
        layout.addView(statusCard, new LinearLayout.LayoutParams(-1, -2));
        addSpace(layout, 20);

        addAction(layout, "Wake PC", "Wake-on-LAN · Home Wi-Fi", GREEN,
            v -> sendWake());
        addSpace(layout, 10);
        addAction(layout, "Shut down PC", "Shutdown", RED,
            v -> confirm(PowerClient.Action.SHUTDOWN, "Shut down the PC?"));
        addSpace(layout, 10);
        addAction(layout, "Restart PC", "Restart", TEXT,
            v -> confirm(PowerClient.Action.RESTART, "Restart the PC?"));
        addSpace(layout, 10);
        addAction(layout, "Sleep", "Sleep", TEXT,
            v -> confirm(PowerClient.Action.SLEEP, "Put the PC to sleep?"));
        addSpace(layout, 16);
        Button check = button("Check connection", SURFACE, TEXT);
        check.setOnClickListener(v -> send(PowerClient.Action.STATUS));
        actionButtons.add(check);
        layout.addView(check, new LinearLayout.LayoutParams(-1, dp(48)));
        addSpace(layout, 28);

        TextView settings = label("Configuration", 22, TEXT);
        settings.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        layout.addView(settings);
        addSpace(layout, 14);
        layout.addView(label("MAC address", 14, MUTED));
        mac = field("00:11:22:33:44:55", store.mac(), false);
        layout.addView(mac, new LinearLayout.LayoutParams(-1, dp(52)));
        addSpace(layout, 14);
        layout.addView(label("Tailscale HTTPS address", 14, MUTED));
        address = field("https://pc.example.ts.net:8443", store.address(), false);
        layout.addView(address, new LinearLayout.LayoutParams(-1, dp(52)));
        addSpace(layout, 14);
        layout.addView(label("Pairing code", 14, MUTED));
        token = field(store.hasToken() ? "Pairing code saved" : "Code shown by PowerLink on your PC", "", true);
        layout.addView(token, new LinearLayout.LayoutParams(-1, dp(52)));
        addSpace(layout, 12);
        save = button("Save configuration", GREEN, BACKGROUND);
        save.setOnClickListener(v -> saveConfiguration());
        layout.addView(save, new LinearLayout.LayoutParams(-1, dp(52)));
        addSpace(layout, 8);
        layout.addView(label("For shutdown, restart and sleep, Tailscale must be connected on both devices.", 13, MUTED));
        setContentView(scroll);
        if (store.hasToken() && !store.address().isEmpty()) {
            setStatus("Configuration saved. Check whether the PC is online.", MUTED);
        }
    }

    private void addAction(LinearLayout layout, String title, String subtitle, int color, View.OnClickListener listener) {
        Button action = button(title + "\n" + subtitle, SURFACE, color);
        action.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        action.setPadding(dp(18), 0, dp(16), 0);
        action.setOnClickListener(listener);
        actionButtons.add(action);
        layout.addView(action, new LinearLayout.LayoutParams(-1, dp(72)));
    }

    private void confirm(PowerClient.Action action, String question) {
        if (busy) return;
        new AlertDialog.Builder(this).setTitle(question)
            .setMessage("Save your open files before confirming.")
            .setNegativeButton("Cancel", (dialog, which) -> {})
            .setPositiveButton("Confirm", (dialog, which) -> send(action))
            .show();
    }

    private void saveConfiguration() {
        try {
            String savedMac = mac.getText().toString().trim();
            if (!savedMac.isEmpty()) savedMac = WakeOnLan.normalize(savedMac);
            String inputAddress = address.getText().toString().trim();
            String inputToken = token.getText().toString().trim();
            if (inputAddress.isEmpty() && inputToken.isEmpty() && !store.hasToken()) {
                store.saveMac(savedMac);
                setStatus("MAC address saved.", GREEN);
                return;
            }
            String normalizedAddress = PowerClient.normalizeAddress(inputAddress);
            boolean changedAddress = !normalizedAddress.equals(store.address());
            if (inputToken.isEmpty() && changedAddress) {
                throw new IllegalArgumentException("Enter the pairing code for the new address.");
            }
            if (inputToken.isEmpty()) inputToken = store.token();
            PowerClient.validateToken(inputToken);
            store.save(savedMac, normalizedAddress, inputToken);
            address.setText(normalizedAddress);
            token.setText("");
            token.setHint("Pairing code saved");
            setStatus("Configuration saved.", GREEN);
            send(PowerClient.Action.STATUS);
        } catch (Exception error) {
            setStatus("Configuration: " + error.getMessage(), RED);
        }
    }

    private void sendWake() {
        if (busy) return;
        String input = mac.getText().toString().trim();
        execute("Sending Wake-on-LAN packet…", () -> {
            WakeOnLan.send(this, input);
            store.saveMac(WakeOnLan.normalize(input));
            return "Wake-on-LAN packet sent. Allow a few seconds for the PC to start.";
        });
    }

    private void send(PowerClient.Action action) {
        if (busy) return;
        execute(action == PowerClient.Action.STATUS ? "Checking connection…" : "Sending command…", () -> {
            PowerClient.request(this, store.address(), store.token(), action);
            if (action == PowerClient.Action.STATUS) return "PC online · secure connection.";
            return "Command accepted by the PC.";
        });
    }

    private void execute(String waiting, NetworkWork operation) {
        busy = true;
        setStatus(waiting, MUTED);
        for (Button button : actionButtons) button.setEnabled(false);
        save.setEnabled(false);
        worker.execute(() -> {
            try {
                String result = operation.run();
                complete(result, GREEN);
            } catch (Exception error) {
                complete("Error: " + error.getMessage(), RED);
            }
        });
    }

    private void complete(String result, int color) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            busy = false;
            for (Button button : actionButtons) button.setEnabled(true);
            save.setEnabled(true);
            setStatus(result, color);
        });
    }

    private void setStatus(String text, int color) {
        status.setText(text);
        status.setTextColor(color);
    }

    private EditText field(String hint, String value, boolean secret) {
        EditText edit = new EditText(this);
        edit.setTextColor(TEXT);
        edit.setHintTextColor(MUTED);
        edit.setTextSize(15);
        edit.setSingleLine(true);
        edit.setPadding(dp(14), 0, dp(14), 0);
        edit.setBackground(rounded(SURFACE, 10));
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            | (secret ? InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_TEXT_VARIATION_URI));
        edit.setHint(hint);
        edit.setText(value);
        return edit;
    }

    private Button button(String text, int background, int foreground) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(text);
        button.setTextSize(16);
        button.setTextColor(foreground);
        button.setBackground(rounded(background, 12));
        return button;
    }

    private TextView label(String text, int size, int color) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(color);
        return label;
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private void addSpace(LinearLayout parent, int size) {
        View space = new View(this);
        parent.addView(space, new LinearLayout.LayoutParams(1, dp(size)));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    private interface NetworkWork {
        String run() throws Exception;
    }
}
