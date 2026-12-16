package nodomain.freeyourgadget.gadgetbridge.upload;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

/**
 * Minimal screen to set the server URL and token of the sample uploader.
 * Built in code (no layout resources) to keep the fork's diff small.
 */
public class UploadSettingsActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final SharedPreferences prefs = getSharedPreferences(SampleUploadWorker.PREFS, Context.MODE_PRIVATE);

        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad * 3, pad, pad);

        TextView title = new TextView(this);
        title.setText("Watch data upload");
        title.setTextSize(22);
        root.addView(title);

        Button pair = new Button(this);
        pair.setText("Pasangkan dengan kode");
        pair.setOnClickListener(v -> startActivity(new android.content.Intent(this, PairActivity.class)));
        root.addView(pair);

        final EditText url = new EditText(this);
        url.setHint("Server URL, e.g. http://100.86.45.10:8795/api/samples");
        url.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        url.setText(prefs.getString("url", ""));
        root.addView(url, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final EditText token = new EditText(this);
        token.setHint("API token");
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        token.setText(prefs.getString("token", ""));
        root.addView(token, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView hint = new TextView(this);
        hint.setText("Empty URL = upload disabled. Samples are sent every 15 minutes when online.");
        root.addView(hint);

        Button save = new Button(this);
        save.setText("Save");
        save.setOnClickListener(v -> {
            prefs.edit().putString("url", url.getText().toString().trim())
                    .putString("token", token.getText().toString().trim()).apply();
            SampleUploadWorker.schedule(getApplicationContext());
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
        });
        root.addView(save);

        Button now = new Button(this);
        now.setText("Upload now");
        now.setOnClickListener(v -> {
            prefs.edit().putString("url", url.getText().toString().trim())
                    .putString("token", token.getText().toString().trim()).apply();
            WorkManager.getInstance(getApplicationContext())
                    .enqueue(new OneTimeWorkRequest.Builder(SampleUploadWorker.class).build());
            Toast.makeText(this, "Upload queued", Toast.LENGTH_SHORT).show();
        });
        root.addView(now);

        setContentView(root);
    }
}
