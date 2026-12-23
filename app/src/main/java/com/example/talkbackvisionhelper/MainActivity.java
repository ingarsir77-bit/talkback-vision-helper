package com.example.talkbackvisionhelper;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final int REQ_RECORD_AUDIO = 101;
    private static final int REQ_VOICE_COMMAND = 102;
    private SharedPreferences prefs;
    private TextView speedText;
    private float speechRate = 0.85f;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        prefs = getSharedPreferences("vision_helper_prefs", MODE_PRIVATE);
        speechRate = prefs.getFloat("speech_rate", 0.85f);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        layout.setPadding(48, 48, 48, 48);

        TextView title = new TextView(this);
        title.setText("TalkBack Vision Helper");
        title.setTextSize(22);
        title.setPadding(0, 0, 0, 32);
        layout.addView(title);

        speedText = new TextView(this);
        updateSpeedLabel();
        speedText.setTextSize(18);
        speedText.setPadding(0, 0, 0, 16);
        layout.addView(speedText);

        Button slowerBtn = new Button(this);
        slowerBtn.setText("Speed Slower (-)");
        slowerBtn.setOnClickListener(v -> {
            speechRate = Math.max(0.5f, speechRate - 0.15f);
            saveSpeed();
        });
        layout.addView(slowerBtn);

        Button fasterBtn = new Button(this);
        fasterBtn.setText("Speed Faster (+)");
        fasterBtn.setOnClickListener(v -> {
            speechRate = Math.min(2.0f, speechRate + 0.15f);
            saveSpeed();
        });
        layout.addView(fasterBtn);

        Button voiceBtn = new Button(this);
        voiceBtn.setText("Voice Command");
        voiceBtn.setPadding(0, 24, 0, 24);
        voiceBtn.setOnClickListener(v -> checkMicAndListen());
        layout.addView(voiceBtn);

        Button accSettingsBtn = new Button(this);
        accSettingsBtn.setText("Open Accessibility Settings");
        accSettingsBtn.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        layout.addView(accSettingsBtn);

        setContentView(layout);

        // એપ ખોલતા જ માઈક્રોફોન પરમિશન માંગશે (એક જ વાર)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.RECORD_AUDIO}, REQ_RECORD_AUDIO);
        }
    }

    private void updateSpeedLabel() {
        speedText.setText(String.format(Locale.US, "Speech Speed: %.2fx", speechRate));
    }

    private void saveSpeed() {
        prefs.edit().putFloat("speech_rate", speechRate).apply();
        updateSpeedLabel();
        Toast.makeText(this, String.format(Locale.US, "Speed set to %.2fx", speechRate), Toast.LENGTH_SHORT).show();
    }

    private void checkMicAndListen() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.RECORD_AUDIO}, REQ_RECORD_AUDIO);
            return;
        }
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN");
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "Say: Open settings, Open TalkBack, Slower, or Faster");
        try {
            startActivityForResult(intent, REQ_VOICE_COMMAND);
        } catch (Exception e) {
            Toast.makeText(this, "Voice recognition not available", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_VOICE_COMMAND && resultCode == RESULT_OK && data != null) {
            ArrayList<String> results = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (results != null && !results.isEmpty()) {
                String cmd = results.get(0).toLowerCase(Locale.US);
                if (cmd.contains("talkback") || cmd.contains("accessibility")) {
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                } else if (cmd.contains("setting")) {
                    startActivity(new Intent(Settings.ACTION_SETTINGS));
                } else if (cmd.contains("slower") || cmd.contains("slow")) {
                    speechRate = Math.max(0.5f, speechRate - 0.15f);
                    saveSpeed();
                } else if (cmd.contains("faster") || cmd.contains("fast")) {
                    speechRate = Math.min(2.0f, speechRate + 0.15f);
                    saveSpeed();
                } else {
                    Toast.makeText(this, "Heard: " + cmd, Toast.LENGTH_SHORT).show();
                }
            }
        }
    }
}
