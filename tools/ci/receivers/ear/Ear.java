package totum.ear;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.util.Log;

/** Asks Android whether it may hear the other apps. In the tests `appops` has said yes already. */
public class Ear extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        startActivityForResult(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(), 1);
    }

    @Override
    protected void onActivityResult(int request, int code, Intent data) {
        Log.i("TotumEar", "allowed: " + (data != null));
        if (data != null) {
            startForegroundService(new Intent(this, Listens.class).putExtra("code", code).putExtra("data", data));
        }
        finish();
    }
}
