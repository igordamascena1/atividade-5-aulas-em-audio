package com.example.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;

import androidx.core.app.NotificationCompat;

import java.io.IOException;

public class ServicoReproducaoAudio extends Service {

    public static final String ACTION_PLAY = "com.example.service.action.PLAY";
    public static final String ACTION_STOP = "com.example.service.action.STOP";
    public static final String EXTRA_AUDIO_RESOURCE = "extra_audio_resource";
    public static final String EXTRA_TITLE = "extra_title";

    private static final String CHANNEL_ID = "aulas_em_audio_channel";
    private static final int NOTIFICATION_ID = 5101;

    private final VinculoLocal binder = new VinculoLocal();
    private MediaPlayer mediaPlayer;
    private int currentAudioResource;
    private String currentTitle;
    private boolean preparing;
    private boolean sessionEnded;
    private String lastError;

    public class VinculoLocal extends Binder {
        public ServicoReproducaoAudio getService() {
            return ServicoReproducaoAudio.this;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, getString(R.string.playback_channel),
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription(getString(R.string.playback_channel_description));
            channel.setShowBadge(false);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP.equals(intent.getAction())) {
            finishPlayback(null);
        } else if (ACTION_PLAY.equals(intent.getAction())) {
            int audioResource = intent.getIntExtra(EXTRA_AUDIO_RESOURCE, 0);
            if (!isActive() || currentAudioResource != audioResource) {
                startPlayback(audioResource, intent.getStringExtra(EXTRA_TITLE));
            }
        }
        return START_NOT_STICKY;
    }

    private void startPlayback(int audioResource, String title) {
        releasePlayer();
        currentAudioResource = audioResource;
        currentTitle = title == null ? getString(R.string.app_name) : title;
        sessionEnded = false;
        lastError = null;
        preparing = true;

        Notification notification = buildNotification();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }

        try (AssetFileDescriptor audio = getResources().openRawResourceFd(audioResource)) {
            mediaPlayer = new MediaPlayer();
            mediaPlayer.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            mediaPlayer.setOnPreparedListener(this::playPreparedAudio);
            mediaPlayer.setOnCompletionListener(player -> {
                if (player == mediaPlayer) {
                    finishPlayback(null);
                }
            });
            mediaPlayer.setOnErrorListener((player, what, extra) -> {
                if (player == mediaPlayer) {
                    finishPlayback(getString(R.string.playback_error));
                }
                return true;
            });
            mediaPlayer.setDataSource(audio.getFileDescriptor(), audio.getStartOffset(), audio.getLength());
            mediaPlayer.prepareAsync();
        } catch (IOException | RuntimeException e) {
            finishPlayback(getString(R.string.playback_open_error));
        }
    }

    private void playPreparedAudio(MediaPlayer player) {
        if (player != mediaPlayer) {
            return;
        }
        try {
            player.start();
            preparing = false;
            getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, buildNotification());
        } catch (IllegalStateException e) {
            finishPlayback(getString(R.string.playback_error));
        }
    }

    private Notification buildNotification() {
        Intent openApp = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent openPlayer = PendingIntent.getActivity(this, 1, openApp, pendingFlags);
        Intent stopPlayback = new Intent(this, ServicoReproducaoAudio.class).setAction(ACTION_STOP);
        PendingIntent stop = PendingIntent.getService(this, 2, stopPlayback, pendingFlags);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_headphones)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.notification_playing, currentTitle))
                .setStyle(new NotificationCompat.BigTextStyle().bigText(
                        getString(R.string.notification_playing, currentTitle)))
                .setContentIntent(openPlayer)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(R.drawable.ic_stop_white, getString(R.string.stop), stop)
                .build();
    }

    private void finishPlayback(String error) {
        lastError = error;
        sessionEnded = true;
        releasePlayer();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void releasePlayer() {
        preparing = false;
        if (mediaPlayer != null) {
            MediaPlayer player = mediaPlayer;
            mediaPlayer = null;
            player.release();
        }
    }

    public boolean isActive() {
        return mediaPlayer != null;
    }

    public boolean isPreparing() {
        return preparing;
    }

    public boolean hasSessionEnded() {
        return sessionEnded;
    }

    public String getCurrentTitle() {
        return currentTitle;
    }

    public int getCurrentPosition() {
        return !isActive() || preparing ? 0 : mediaPlayer.getCurrentPosition();
    }

    public int getDuration() {
        return !isActive() || preparing ? 0 : mediaPlayer.getDuration();
    }

    public String consumeLastError() {
        String error = lastError;
        lastError = null;
        return error;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onDestroy() {
        releasePlayer();
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
