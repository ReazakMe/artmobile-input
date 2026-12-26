package com.limelight;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;

/**
 * ArtMobile: keeps the process and the network alive while a stream runs, so the sound of the PC
 * goes on when the user switches to another app or turns the screen off. It is started while the
 * stream is on the screen, because Android doesn't let apps in the background start such services.
 */
public class StreamKeepAliveService extends Service {

    private static final String CHANNEL = "artmobile_stream";
    private static final int NOTIFICATION_ID = 0x4152;
    static final String ACTION_DISCONNECT = "com.limelight.artmobile.DISCONNECT";

    private PowerManager.WakeLock wakeLock;

    static void start(Context c) {
        try {
            // A plain start is enough while the app is on the screen, and unlike
            // startForegroundService() it doesn't crash if the stream ends right away
            c.startService(new Intent(c, StreamKeepAliveService.class));
        } catch (RuntimeException e) {
            LimeLog.warning("Keep-alive service not started: " + e);
        }
    }

    static void stop(Context c) {
        c.stopService(new Intent(c, StreamKeepAliveService.class));
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(),
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                            ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK : 0);
        } catch (RuntimeException e) {
            LimeLog.warning("Keep-alive service refused: " + e);
            stopSelf();
            return START_NOT_STICKY;
        }

        Game game = Game.instance;
        if (intent != null && ACTION_DISCONNECT.equals(intent.getAction())) {
            if (game != null) {
                game.disconnect();
            }
            stopSelf();
            return START_NOT_STICKY;
        }
        if (game == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        acquireWakeLock();
        return START_NOT_STICKY;
    }

    /** The CPU must keep receiving sound when the screen is off. Released with the service. */
    @SuppressLint("WakelockTimeout")
    private void acquireWakeLock() {
        if (wakeLock == null) {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ArtMobile:stream");
            wakeLock.setReferenceCounted(false);
        }
        wakeLock.acquire();
    }

    private Notification notification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL,
                    getString(R.string.background_channel), NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).createNotificationChannel(ch);
        }
        int immutable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0;
        // Brings the running stream back: Game is singleTask, so it is not created again
        PendingIntent open = PendingIntent.getActivity(this, 1,
                new Intent(this, Game.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                immutable | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent disconnect = PendingIntent.getService(this, 2,
                new Intent(this, StreamKeepAliveService.class).setAction(ACTION_DISCONNECT),
                immutable | PendingIntent.FLAG_UPDATE_CURRENT);
        return new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_play)
                .setContentTitle(getString(R.string.background_title))
                .setContentText(getString(R.string.background_text))
                .setContentIntent(open)
                .addAction(0, getString(R.string.background_disconnect), disconnect)
                .setOngoing(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .build();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // Swiped away from recents: the user wants it closed
        if (Game.instance != null) {
            Game.instance.disconnect();
        }
        stopSelf();
    }

    @Override
    public void onDestroy() {
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        super.onDestroy();
    }
}
