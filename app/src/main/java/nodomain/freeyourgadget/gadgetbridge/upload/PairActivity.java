package nodomain.freeyourgadget.gadgetbridge.upload;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Pairing screen: the child types the XXXX-XXXX code from the dashboard, the app swaps it
 * for a device token (POST /v1/pair/claim) and configures the uploader. Built in code.
 */
public class PairActivity extends Activity {
    private SharedPreferences prefs;
    private LinearLayout root;
    private EditText code, server;
    private TextView message;
    private Button connect;

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences(SampleUploadWorker.PREFS, Context.MODE_PRIVATE);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(48), dp(20), dp(20));
        setContentView(root);
        showEnterCode(null);
    }

    private TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(8), 0, dp(8));
        root.addView(t);
        return t;
    }

    private Button button(String s, Runnable r) {
        Button bt = new Button(this);
        bt.setText(s);
        bt.setMinHeight(dp(48));
        bt.setOnClickListener(v -> r.run());
        root.addView(bt);
        return bt;
    }

    /** Screen A (and E when error != null). */
    private void showEnterCode(String error) {
        root.removeAllViews();
        text("Pasangkan jam", 22, true);
        text("Masukkan kode dari dashboard. Kode berlaku 15 menit dan hanya bisa dipakai sekali.", 16, false);
        code = new EditText(this);
        code.setHint("XXXX-XXXX");
        code.setTextSize(24);
        code.setGravity(Gravity.CENTER);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(9)});
        root.addView(code, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));
        message = text(error == null ? "" : error, 16, false);
        if (error != null) message.setTextColor(0xFFB3261E);
        connect = button("Hubungkan", this::startClaim);
        button("Tidak berhasil?", this::showHelp);

        text("Lanjutan", 14, true);
        server = new EditText(this);
        server.setHint("Alamat server, mis. http://100.86.45.10:8795");
        server.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        server.setText(prefs.getString("base", ""));
        root.addView(server, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        button("Isi URL dan token manual", () -> startActivity(new android.content.Intent(this, UploadSettingsActivity.class)));
    }

    /** Screen D. */
    private void showHelp() {
        root.removeAllViews();
        text("Tidak berhasil?", 22, true);
        text("• Bluetooth HP mati. Nyalakan Bluetooth.", 16, false);
        text("• Jam masih terhubung ke aplikasi lain. Putuskan dulu di sana.", 16, false);
        text("• Aplikasi dimatikan penghemat baterai. Izinkan berjalan di latar belakang.", 16, false);
        text("• Kode kedaluwarsa. Buat kode baru di dashboard.", 16, false);
        button("Kembali", () -> showEnterCode(null));
    }

    /** Screen B. */
    private void showConnecting() {
        root.removeAllViews();
        text("Menghubungkan...", 22, true);
        text("Memeriksa kode dan menyambungkan ke server.", 16, false);
    }

    /** Screen C. */
    private void showDone() {
        root.removeAllViews();
        text("Jam terhubung", 22, true);
        text("Data yang dikirim: detak jantung dan langkah. Orang tua tidak perlu melakukan apa pun.", 16, false);
        text("Data pertama sedang dikirim. Cek dashboard dalam beberapa menit.", 16, false);
        button("Selesai", this::finish);
    }

    private static String readAll(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        return bo.toString("UTF-8");
    }

    private void startClaim() {
        final String c = code.getText().toString().trim().toUpperCase(Locale.ROOT);
        String base = server.getText().toString().trim();
        if (c.length() < 8) { showEnterCode("Kode tidak lengkap."); return; }
        if (base.isEmpty()) { showEnterCode("Isi alamat server di bagian Lanjutan."); return; }
        if (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        final String baseUrl = base;
        showConnecting();
        new Thread(() -> {
            String err = null;
            String token = null;
            try {
                HttpURLConnection h = (HttpURLConnection) new URL(baseUrl + "/v1/pair/claim").openConnection();
                try {
                    h.setRequestMethod("POST");
                    h.setConnectTimeout(15000);
                    h.setReadTimeout(15000);
                    h.setDoOutput(true);
                    h.setRequestProperty("Content-Type", "application/json");
                    try (OutputStream os = h.getOutputStream()) {
                        os.write(new JSONObject().put("code", c).toString().getBytes(StandardCharsets.UTF_8));
                    }
                    int status = h.getResponseCode();
                    if (status == 200) {
                        try (InputStream in = h.getInputStream()) {
                            token = new JSONObject(readAll(in)).getString("token");
                        }
                    } else if (status == 429) {
                        err = "Terlalu banyak percobaan, tunggu beberapa menit.";
                    } else {
                        err = "Kode tidak berlaku. Buat kode baru di dashboard.";
                    }
                } finally {
                    h.disconnect();
                }
            } catch (Exception e) {
                err = "Tidak bisa menghubungi server. Cek internet atau Tailscale.";
            }
            final String fErr = err;
            final String fToken = token;
            runOnUiThread(() -> {
                if (fToken == null) { showEnterCode(fErr); return; }
                prefs.edit().putString("base", baseUrl)
                        .putString("url", baseUrl + "/v1/ingest")
                        .putString("token", fToken)
                        .apply();
                SampleUploadWorker.schedule(getApplicationContext());
                WorkManager.getInstance(getApplicationContext())
                        .enqueue(new OneTimeWorkRequest.Builder(SampleUploadWorker.class).build());
                showDone();
            });
        }).start();
    }
}
