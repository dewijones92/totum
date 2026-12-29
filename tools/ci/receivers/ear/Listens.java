package totum.ear;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import java.io.IOException;
import java.io.OutputStream;

/** Gives what the other apps play, as 16-bit mono at 48 kHz, to one caller at a time. */
public class Listens extends Service {
    private static final int RATE = 48000;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("ear", "ear", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "ear").setSmallIcon(android.R.drawable.ic_media_play).build(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        MediaProjection allowed = getSystemService(MediaProjectionManager.class)
                .getMediaProjection(intent.getIntExtra("code", 0), intent.getParcelableExtra("data", Intent.class));
        allowed.registerCallback(new MediaProjection.Callback() { }, new Handler(Looper.getMainLooper()));
        new Thread(() -> give(allowed)).start();
        return START_NOT_STICKY;
    }

    private void give(MediaProjection allowed) {
        AudioRecord record = new AudioRecord.Builder()
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
                .setAudioPlaybackCaptureConfig(new AudioPlaybackCaptureConfiguration.Builder(allowed)
                        .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME)
                        .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build())
                .build();
        try (LocalServerSocket door = new LocalServerSocket("totum-ear")) {
            Log.i("TotumEar", "hears, state " + record.getState());
            while (true) {
                try (LocalSocket caller = door.accept()) {
                    record.startRecording();
                    OutputStream to = caller.getOutputStream();
                    byte[] block = new byte[RATE / 50 * 2];
                    for (int read = record.read(block, 0, block.length); read > 0; read = record.read(block, 0, block.length)) {
                        to.write(block, 0, read);
                    }
                } catch (IOException gone) {
                    Log.i("TotumEar", "the caller went away");
                } finally {
                    record.stop();
                }
            }
        } catch (IOException e) {
            Log.e("TotumEar", "no door", e);
        }
    }
}
