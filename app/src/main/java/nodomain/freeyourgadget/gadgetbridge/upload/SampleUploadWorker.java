package nodomain.freeyourgadget.gadgetbridge.upload;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import org.json.JSONArray;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

import nodomain.freeyourgadget.gadgetbridge.database.DBHandler;
import nodomain.freeyourgadget.gadgetbridge.GBApplication;
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceCoordinator;
import nodomain.freeyourgadget.gadgetbridge.devices.SampleProvider;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.model.ActivitySample;
import nodomain.freeyourgadget.gadgetbridge.util.DeviceHelper;

/**
 * Periodically uploads new activity samples (steps, heart rate) of every known device
 * to a custom server. Config lives in SharedPreferences "watch_uploader":
 * "url" (e.g. https://host/api/samples), "token" (Bearer). Empty url = disabled.
 * Progress is tracked per device in "last_ts_<address>" so nothing is sent twice.
 */
public class SampleUploadWorker extends Worker {
    private static final Logger LOG = LoggerFactory.getLogger(SampleUploadWorker.class);
    public static final String PREFS = "watch_uploader";
    private static final String UNIQUE_NAME = "watch_sample_upload";
    private static final int BATCH = 500;

    public SampleUploadWorker(@NonNull Context ctx, @NonNull WorkerParameters params) {
        super(ctx, params);
    }

    /** Call once at app start. WorkManager minimum period is 15 minutes. */
    public static void schedule(Context ctx) {
        PeriodicWorkRequest req = new PeriodicWorkRequest.Builder(SampleUploadWorker.class, 15, TimeUnit.MINUTES)
                .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build();
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, req);
    }

    @NonNull
    @Override
    public Result doWork() {
        SharedPreferences prefs = getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String url = prefs.getString("url", "");
        String token = prefs.getString("token", "");
        if (url.isEmpty()) return Result.success();

        try {
            for (GBDevice device : DeviceHelper.getInstance().getAvailableDevices()) {
                uploadDevice(prefs, url, token, device);
            }
            return Result.success();
        } catch (Exception e) {
            LOG.error("Sample upload failed", e);
            return Result.retry();
        }
    }

    private void uploadDevice(SharedPreferences prefs, String url, String token, GBDevice device) throws Exception {
        String key = "last_ts_" + device.getAddress();
        int from = prefs.getInt(key, 0) + 1;
        int to = (int) (System.currentTimeMillis() / 1000L);
        if (from >= to) return;

        JSONArray out = new JSONArray();
        int maxTs = from - 1;
        try (DBHandler db = GBApplication.acquireDB()) {
            DeviceCoordinator coordinator = device.getDeviceCoordinator();
            SampleProvider<? extends ActivitySample> provider = coordinator.getSampleProvider(device, db.getDaoSession());
            List<? extends ActivitySample> samples = provider.getAllActivitySamples(from, to);
            for (ActivitySample s : samples) {
                if (out.length() >= BATCH) break;
                // NOT_MEASURED (-1) means the watch reported nothing: send null, skip fully empty samples
                int steps = s.getSteps();
                int hr = s.getHeartRate();
                maxTs = Math.max(maxTs, s.getTimestamp());
                if (steps == ActivitySample.NOT_MEASURED && hr == ActivitySample.NOT_MEASURED) continue;
                JSONObject o = new JSONObject();
                o.put("ts", s.getTimestamp());
                o.put("steps", steps == ActivitySample.NOT_MEASURED ? JSONObject.NULL : steps);
                o.put("heartRate", hr == ActivitySample.NOT_MEASURED ? JSONObject.NULL : hr);
                out.put(o);
            }
        }
        if (out.length() == 0) {
            if (maxTs >= from) prefs.edit().putInt(key, maxTs).apply();
            return;
        }

        JSONObject body = new JSONObject();
        body.put("deviceId", device.getAddress());
        body.put("deviceName", device.getName());
        body.put("samples", out);

        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod("POST");
            c.setConnectTimeout(15000);
            c.setReadTimeout(15000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            if (!token.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + token);
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new java.io.IOException("Server returned " + code);
        } finally {
            c.disconnect();
        }
        prefs.edit().putInt(key, maxTs).apply();
        LOG.info("Uploaded {} samples for {}", out.length(), device.getAddress());
    }
}
