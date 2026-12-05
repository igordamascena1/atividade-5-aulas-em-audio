package com.example.service;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.card.MaterialCardView;

/** Seleciona uma das aulas e acompanha a reprodução mantida pelo Service. */
public class MainActivity extends AppCompatActivity {

    private static final int REQUEST_NOTIFICATIONS = 201;
    private static final long PLAY_BUTTON_TRANSITION_MS = 650;
    private static final String PREFS_NAME = "aulas_em_audio";
    private static final String KEY_SELECTED_LESSON = "selected_lesson";
    private static final String KEY_NOTIFICATIONS_REQUESTED = "notifications_requested";


    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private View selectionScreen;
    private View playerScreen;
    private MaterialCardView lessonCard1;
    private MaterialCardView lessonCard2;
    private RadioButton lesson1;
    private RadioButton lesson2;
    private TextView playerTitle;
    private TextView playerStatus;
    private TextView elapsedTime;
    private TextView durationTime;
    private ProgressBar progressBar;

    private SharedPreferences preferences;
    private int selectedLesson;
    private boolean notificationRequestPending;
    private long stopEnabledAt;

    private ServicoReproducaoAudio playbackService;
    private boolean serviceBound;

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            ServicoReproducaoAudio.VinculoLocal binder = (ServicoReproducaoAudio.VinculoLocal) service;
            playbackService = binder.getService();
            serviceBound = true;
            refreshPlayerUi();
            mainHandler.removeCallbacks(progressUpdater);
            if (serviceBound) {
                mainHandler.postDelayed(progressUpdater, 500);
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            playbackService = null;
            mainHandler.removeCallbacks(progressUpdater);
            showSelectionScreen();
        }
    };

    private final Runnable progressUpdater = new Runnable() {
        @Override
        public void run() {
            refreshPlayerUi();
            if (serviceBound) {
                mainHandler.postDelayed(this, 500);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        preferences = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        bindViews();
        loadSelectedLesson();
        configureListeners();
        showSelectionScreen();
    }

    private void bindViews() {
        selectionScreen = findViewById(R.id.selectionScreen);
        playerScreen = findViewById(R.id.playerScreen);
        lessonCard1 = findViewById(R.id.lessonCard1);
        lessonCard2 = findViewById(R.id.lessonCard2);
        lesson1 = findViewById(R.id.radioLesson1);
        lesson2 = findViewById(R.id.radioLesson2);
        playerTitle = findViewById(R.id.textPlayerTitle);
        playerStatus = findViewById(R.id.textPlayerStatus);
        elapsedTime = findViewById(R.id.textElapsedTime);
        durationTime = findViewById(R.id.textDurationTime);
        progressBar = findViewById(R.id.playbackProgress);
    }

    private void loadSelectedLesson() {
        selectedLesson = preferences.getInt(KEY_SELECTED_LESSON, 0);
        updateSelectionCards();
    }

    private void configureListeners() {
        lessonCard1.setOnClickListener(view -> selectLesson(0));
        lessonCard2.setOnClickListener(view -> selectLesson(1));
        lesson1.setOnClickListener(view -> selectLesson(0));
        lesson2.setOnClickListener(view -> selectLesson(1));
        findViewById(R.id.buttonPlay).setOnClickListener(view -> requestPlayback());
        findViewById(R.id.buttonStop).setOnClickListener(view -> stopPlayback());
    }

    private void selectLesson(int lesson) {
        selectedLesson = lesson;
        preferences.edit().putInt(KEY_SELECTED_LESSON, selectedLesson).apply();
        updateSelectionCards();
    }

    private void updateSelectionCards() {
        boolean firstSelected = selectedLesson == 0;
        lesson1.setChecked(firstSelected);
        lesson2.setChecked(!firstSelected);

        lessonCard1.setCardBackgroundColor(ContextCompat.getColor(this,
                firstSelected ? R.color.selected_card_background : R.color.card_background));
        lessonCard1.setStrokeColor(ContextCompat.getColor(this,
                firstSelected ? R.color.selected_card_stroke : R.color.card_stroke));
        lessonCard2.setCardBackgroundColor(ContextCompat.getColor(this,
                firstSelected ? R.color.card_background : R.color.selected_card_background));
        lessonCard2.setStrokeColor(ContextCompat.getColor(this,
                firstSelected ? R.color.card_stroke : R.color.selected_card_stroke));
    }

    private int getSelectedAudioResource() {
        return selectedLesson == 0 ? R.raw.aula_services : R.raw.aula_broadcast_receivers;
    }

    private String getSelectedAudioTitle() {
        return selectedLesson == 0
                ? getString(R.string.lesson_services_full)
                : getString(R.string.lesson_broadcast_full);
    }

    private void requestPlayback() {
        if (notificationRequestPending) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
                && !preferences.getBoolean(KEY_NOTIFICATIONS_REQUESTED, false)) {
            notificationRequestPending = true;
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
            return;
        }
        startPlaybackService();
    }

    private void startPlaybackService() {
        Intent serviceIntent = new Intent(this, ServicoReproducaoAudio.class)
                .setAction(ServicoReproducaoAudio.ACTION_PLAY)
                .putExtra(ServicoReproducaoAudio.EXTRA_AUDIO_RESOURCE, getSelectedAudioResource())
                .putExtra(ServicoReproducaoAudio.EXTRA_TITLE, getSelectedAudioTitle());

        try {
            ContextCompat.startForegroundService(this, serviceIntent);
            stopEnabledAt = SystemClock.uptimeMillis() + PLAY_BUTTON_TRANSITION_MS;
            playerTitle.setText(getSelectedAudioTitle());
            playerStatus.setText(R.string.preparing_playback);
            showPlayerScreen();
            bindPlaybackServiceIfNeeded();
        } catch (IllegalStateException | SecurityException e) {
            Toast.makeText(this, R.string.playback_start_error, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_NOTIFICATIONS) {
            notificationRequestPending = false;
            if (grantResults.length == 0) {
                return;
            }
            preferences.edit().putBoolean(KEY_NOTIFICATIONS_REQUESTED, true).apply();
            if (grantResults[0] != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, R.string.notifications_denied, Toast.LENGTH_LONG).show();
            }
            startPlaybackService();
        }
    }

    private void stopPlayback() {
        if (SystemClock.uptimeMillis() < stopEnabledAt) {
            return;
        }
        Intent serviceIntent = new Intent(this, ServicoReproducaoAudio.class);
        serviceIntent.setAction(ServicoReproducaoAudio.ACTION_STOP);
        startService(serviceIntent);

        progressBar.setProgress(0);
        elapsedTime.setText(R.string.zero_time);
        durationTime.setText(R.string.zero_time);
        showSelectionScreen();
        unbindPlaybackService();
    }

    private void refreshPlayerUi() {
        if (playbackService == null) {
            return;
        }

        String error = playbackService.consumeLastError();
        if (error != null) {
            Toast.makeText(this, error, Toast.LENGTH_LONG).show();
        }

        if (playbackService.isActive()) {
            playerTitle.setText(playbackService.getCurrentTitle());
            playerStatus.setText(playbackService.isPreparing()
                    ? getString(R.string.preparing_playback)
                    : getString(R.string.playing));

            int duration = playbackService.getDuration();
            int position = playbackService.getCurrentPosition();
            progressBar.setMax(Math.max(duration, 1));
            progressBar.setProgress(Math.min(position, Math.max(duration, 1)));
            elapsedTime.setText(formatTime(position));
            durationTime.setText(formatDuration(duration));
            showPlayerScreen();
        } else {
            progressBar.setMax(1000);
            progressBar.setProgress(0);
            elapsedTime.setText(R.string.zero_time);
            durationTime.setText(R.string.zero_time);
            showSelectionScreen();

            if (playbackService.hasSessionEnded()) {
                ServicoReproducaoAudio finishedService = playbackService;
                mainHandler.post(() -> {
                    if (serviceBound && playbackService == finishedService
                            && finishedService.hasSessionEnded()) {
                        unbindPlaybackService();
                    }
                });
            }
        }
    }

    private void showSelectionScreen() {
        selectionScreen.setVisibility(View.VISIBLE);
        playerScreen.setVisibility(View.GONE);
    }

    private void showPlayerScreen() {
        selectionScreen.setVisibility(View.GONE);
        playerScreen.setVisibility(View.VISIBLE);
    }

    private String formatTime(int milliseconds) {
        int totalSeconds = Math.max(milliseconds, 0) / 1000;
        return String.format(java.util.Locale.getDefault(), "%02d:%02d",
                totalSeconds / 60, totalSeconds % 60);
    }

    private String formatDuration(int milliseconds) {
        int totalSeconds = (Math.max(milliseconds, 0) + 500) / 1000;
        return String.format(java.util.Locale.getDefault(), "%02d:%02d",
                totalSeconds / 60, totalSeconds % 60);
    }

    private void bindPlaybackServiceIfNeeded() {
        if (!serviceBound) {
            Intent serviceIntent = new Intent(this, ServicoReproducaoAudio.class);
            serviceBound = bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE);
        }
    }

    private void unbindPlaybackService() {
        mainHandler.removeCallbacks(progressUpdater);
        if (serviceBound) {
            unbindService(serviceConnection);
            serviceBound = false;
        }
        playbackService = null;
    }

    @Override
    protected void onStart() {
        super.onStart();
        bindPlaybackServiceIfNeeded();
    }

    @Override
    protected void onStop() {
        unbindPlaybackService();
        super.onStop();
    }
}
