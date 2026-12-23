package com.example.talkbackvisionhelper;

import android.accessibilityservice.AccessibilityButtonController;
import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.annotation.NonNull;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.label.ImageLabeler;
import com.google.mlkit.vision.label.ImageLabeling;
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public class VisionAccessibilityService extends AccessibilityService {

    private TextToSpeech tts;
    private boolean isTtsReady = false;
    private TextRecognizer textRecognizer;
    private ImageLabeler imageLabeler;
    private final Executor executor = Executors.newSingleThreadExecutor();
    private AccessibilityButtonController accessibilityButtonController;
    private SpeechRecognizer speechRecognizer;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private float speechRate = 0.85f;

    private static class ButtonItem {
        Rect rect;
        int rowNumber;
        int colNumber;
        String label = "Unknown";

        ButtonItem(Rect rect) {
            this.rect = rect;
        }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();

        prefs = getSharedPreferences("vision_helper_prefs", MODE_PRIVATE);
        speechRate = prefs.getFloat("speech_rate", 0.85f);

        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int result = tts.setLanguage(new Locale("en", "IN"));
                if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(Locale.US);
                }
                tts.setSpeechRate(speechRate);
                isTtsReady = true;
            }
        });

        textRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        imageLabeler = ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            accessibilityButtonController = getAccessibilityButtonController();
            accessibilityButtonController.registerAccessibilityButtonCallback(
                    new AccessibilityButtonController.AccessibilityButtonCallback() {
                        @Override
                        public void onClicked(AccessibilityButtonController controller) {
                            startVoiceCommand();
                        }
                    }
            );
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // સામાન્ય વપરાશ દરમિયાન બિલકુલ મૌન રહેશે
    }

    public void startVoiceCommand() {
        mainHandler.post(() -> {
            if (tts != null) {
                tts.stop();
            }

            if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                scanCurrentScreen();
                return;
            }

            if (speechRecognizer != null) {
                speechRecognizer.destroy();
            }

            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
            speechRecognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle params) {}
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float rmsdB) {}
                @Override public void onBufferReceived(byte[] buffer) {}
                @Override public void onEndOfSpeech() {}
                @Override
                public void onError(int error) {
                    speak("Could not hear clearly.");
                }
                @Override
                public void onResults(Bundle results) {
                    ArrayList<String> matches = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (matches != null && !matches.isEmpty()) {
                        handleVoiceCommand(matches.get(0).toLowerCase(Locale.US).trim());
                    }
                }
                @Override public void onPartialResults(Bundle partialResults) {}
                @Override public void onEvent(int eventType, Bundle params) {}
            });

            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN");
            intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);

            speechRecognizer.startListening(intent);
        });
    }

    private void handleVoiceCommand(String cmd) {
        String cleanCmd = cmd.replace("open ", "")
                             .replace("start ", "")
                             .replace("launch ", "")
                             .replace("close ", "")
                             .replace("go to ", "")
                             .trim();

        if (cmd.contains("scan") || cmd.contains("read") || cmd.contains("button") || cmd.contains("screen")) {
            scanCurrentScreen();
        } else if (cmd.contains("talkback") || cmd.contains("talk back") || cmd.contains("accessibility")) {
            openTalkBackOrAccessibility();
        } else if (cmd.contains("setting")) {
            Intent i = new Intent(Settings.ACTION_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(i);
        } else if (cmd.contains("slower") || cmd.contains("slow")) {
            speechRate = Math.max(0.5f, speechRate - 0.15f);
            saveAndApplySpeechRate();
            speak("Slower.");
        } else if (cmd.contains("faster") || cmd.contains("fast")) {
            speechRate = Math.min(2.0f, speechRate + 0.15f);
            saveAndApplySpeechRate();
            speak("Faster.");
        } else if (cmd.contains("normal")) {
            speechRate = 0.85f;
            saveAndApplySpeechRate();
            speak("Normal.");
        } else {
            // બીજી કોઈ પણ એપ્લિકેશનનું નામ બોલ્યું હોય તો તેને શોધીને ખોલો
            if (!openAppByName(cleanCmd)) {
                speak("App not found: " + cleanCmd);
            }
        }
    }

    private void openTalkBackOrAccessibility() {
        try {
            Intent talkBackIntent = new Intent();
            talkBackIntent.setComponent(new ComponentName(
                    "com.google.android.marvin.talkback",
                    "com.android.talkback.TalkBackPreferencesActivity"
            ));
            talkBackIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(talkBackIntent);
        } catch (Exception e) {
            Intent accIntent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            accIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(accIntent);
        }
    }

    private boolean openAppByName(String appName) {
        if (appName.isEmpty()) return false;
        PackageManager pm = getPackageManager();
        List<ApplicationInfo> apps = pm.getInstalledApplications(PackageManager.GET_META_DATA);

        for (ApplicationInfo app : apps) {
            Intent launchIntent = pm.getLaunchIntentForPackage(app.packageName);
            if (launchIntent == null) continue;

            CharSequence labelSeq = pm.getApplicationLabel(app);
            if (labelSeq != null) {
                String label = labelSeq.toString().toLowerCase(Locale.US);
                if (label.contains(appName) || appName.contains(label)) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                    startActivity(launchIntent);
                    return true;
                }
            }
        }
        return false;
    }

    private void saveAndApplySpeechRate() {
        if (prefs != null) {
            prefs.edit().putFloat("speech_rate", speechRate).apply();
        }
        if (tts != null) {
            tts.setSpeechRate(speechRate);
        }
    }

    private void scanCurrentScreen() {
        if (!isTtsReady) return;
        speak("Scanning screen.");

        AccessibilityNodeInfo root = getRootInActiveWindow();
        List<Rect> unlabeledBounds = new ArrayList<>();

        if (root != null) {
            collectUnlabeledButtons(root, unlabeledBounds);
            root.recycle();
        }

        Collections.sort(unlabeledBounds, (a, b) -> {
            if (Math.abs(a.centerY() - b.centerY()) > 60) {
                return Integer.compare(a.centerY(), b.centerY());
            }
            return Integer.compare(a.left, b.left);
        });

        List<ButtonItem> items = new ArrayList<>();
        int currentRow = 0;
        int lastRowY = -1000;
        int col = 0;

        for (Rect r : unlabeledBounds) {
            if (Math.abs(r.centerY() - lastRowY) > 60) {
                currentRow++;
                col = 1;
                lastRowY = r.centerY();
            } else {
                col++;
            }
            ButtonItem item = new ButtonItem(r);
            item.rowNumber = currentRow;
            item.colNumber = col;
            items.add(item);
        }

        final int totalRows = currentRow;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            takeScreenshot(Display.DEFAULT_DISPLAY, executor, new TakeScreenshotCallback() {
                @Override
                public void onSuccess(@NonNull ScreenshotResult screenshotResult) {
                    Bitmap rawBitmap = Bitmap.wrapHardwareBuffer(
                            screenshotResult.getHardwareBuffer(),
                            screenshotResult.getColorSpace()
                    );
                    if (rawBitmap == null) {
                        screenshotResult.getHardwareBuffer().close();
                        speak("Failed to capture screen.");
                        return;
                    }

                    Bitmap softBitmap = rawBitmap.copy(Bitmap.Config.ARGB_8888, false);
                    rawBitmap.recycle();
                    screenshotResult.getHardwareBuffer().close();

                    if (softBitmap == null) {
                        speak("Failed to process screenshot.");
                        return;
                    }

                    if (items.isEmpty()) {
                        analyzeFullScreen(softBitmap);
                    } else {
                        analyzeAllButtonsByRow(softBitmap, items, totalRows);
                    }
                }

                @Override
                public void onFailure(int errorCode) {
                    speak("Screen scan failed.");
                }
            });
        } else {
            speak("Android 11 or higher is required for screen scanning.");
        }
    }

    private void collectUnlabeledButtons(AccessibilityNodeInfo node, List<Rect> list) {
        if (node == null) return;

        CharSequence text = node.getText();
        CharSequence contentDesc = node.getContentDescription();
        boolean hasLabel = (text != null && text.length() > 0) ||
                           (contentDesc != null && contentDesc.length() > 0);

        String className = node.getClassName() != null ? node.getClassName().toString() : "";
        boolean isButtonOrImage = node.isClickable() ||
                                  className.contains("Button") ||
                                  className.contains("ImageView") ||
                                  className.contains("Image");

        if (isButtonOrImage && !hasLabel && node.isVisibleToUser()) {
            Rect rect = new Rect();
            node.getBoundsInScreen(rect);
            if (rect.width() > 30 && rect.height() > 30 && rect.width() < 1000 && rect.height() < 600) {
                list.add(rect);
            }
        }

        int count = node.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                collectUnlabeledButtons(child, list);
                child.recycle();
            }
        }
    }

    private void analyzeAllButtonsByRow(Bitmap fullBitmap, List<ButtonItem> items, int totalRows) {
        int total = items.size();
        AtomicInteger completed = new AtomicInteger(0);

        for (ButtonItem item : items) {
            Rect r = item.rect;
            int left = Math.max(0, r.left);
            int top = Math.max(0, r.top);
            int width = Math.min(r.width(), fullBitmap.getWidth() - left);
            int height = Math.min(r.height(), fullBitmap.getHeight() - top);

            if (width <= 10 || height <= 10) {
                item.label = "Empty";
                if (completed.incrementAndGet() == total) {
                    finishRowReport(fullBitmap, items, totalRows);
                }
                continue;
            }

            Bitmap crop = Bitmap.createBitmap(fullBitmap, left, top, width, height);
            InputImage image = InputImage.fromBitmap(crop, 0);

            textRecognizer.process(image)
                    .addOnSuccessListener(visionText -> {
                        String recognized = visionText.getText() != null ? visionText.getText().replace("\n", " ").trim() : "";
                        if (!recognized.isEmpty()) {
                            item.label = recognized;
                            crop.recycle();
                            if (completed.incrementAndGet() == total) {
                                finishRowReport(fullBitmap, items, totalRows);
                            }
                        } else {
                            imageLabeler.process(image)
                                    .addOnSuccessListener(labels -> {
                                        if (labels != null && !labels.isEmpty()) {
                                            item.label = "Icon " + labels.get(0).getText();
                                        } else {
                                            item.label = "Unlabeled icon";
                                        }
                                        crop.recycle();
                                        if (completed.incrementAndGet() == total) {
                                            finishRowReport(fullBitmap, items, totalRows);
                                        }
                                    })
                                    .addOnFailureListener(e -> {
                                        item.label = "Unlabeled icon";
                                        crop.recycle();
                                        if (completed.incrementAndGet() == total) {
                                            finishRowReport(fullBitmap, items, totalRows);
                                        }
                                    });
                        }
                    })
                    .addOnFailureListener(e -> {
                        item.label = "Unreadable";
                        crop.recycle();
                        if (completed.incrementAndGet() == total) {
                            finishRowReport(fullBitmap, items, totalRows);
                        }
                    });
        }
    }

    private void finishRowReport(Bitmap fullBitmap, List<ButtonItem> items, int totalRows) {
        fullBitmap.recycle();
        StringBuilder sb = new StringBuilder();
        sb.append("Found ").append(items.size()).append(" unlabeled buttons in ").append(totalRows).append(" rows. ");

        for (int row = 1; row <= totalRows; row++) {
            List<ButtonItem> rowItems = new ArrayList<>();
            for (ButtonItem item : items) {
                if (item.rowNumber == row) {
                    rowItems.add(item);
                }
            }
            if (!rowItems.isEmpty()) {
                sb.append("Row ").append(row).append(" has ").append(rowItems.size()).append(" buttons: ");
                for (ButtonItem ri : rowItems) {
                    sb.append(ri.colNumber).append(", ").append(ri.label).append(". ");
                }
            }
        }
        speak(sb.toString());
    }

    private void analyzeFullScreen(Bitmap fullBitmap) {
        InputImage image = InputImage.fromBitmap(fullBitmap, 0);
        textRecognizer.process(image)
                .addOnSuccessListener(visionText -> {
                    String recognized = visionText.getText() != null ? visionText.getText().replace("\n", " ").trim() : "";
                    if (!recognized.isEmpty()) {
                        if (recognized.length() > 350) {
                            recognized = recognized.substring(0, 350);
                        }
                        speak("Screen text: " + recognized);
                    } else {
                        imageLabeler.process(image)
                                .addOnSuccessListener(labels -> {
                                    if (labels != null && !labels.isEmpty()) {
                                        StringBuilder sb = new StringBuilder("Graphical screen showing: ");
                                        int limit = Math.min(4, labels.size());
                                        for (int i = 0; i < limit; i++) {
                                            if (i > 0) sb.append(", ");
                                            sb.append(labels.get(i).getText());
                                        }
                                        speak(sb.toString());
                                    } else {
                                        speak("No text or unlabeled buttons found on screen.");
                                    }
                                });
                    }
                    fullBitmap.recycle();
                })
                .addOnFailureListener(e -> {
                    fullBitmap.recycle();
                    speak("Could not read screen.");
                });
    }

    private void speak(String message) {
        if (tts != null && isTtsReady) {
            tts.setSpeechRate(speechRate);
            tts.speak(message, TextToSpeech.QUEUE_FLUSH, null, "vision_helper_report");
        }
    }

    @Override
    public void onInterrupt() {
        if (tts != null) tts.stop();
    }

    @Override
    public void onDestroy() {
        if (speechRecognizer != null) {
            speechRecognizer.destroy();
        }
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        super.onDestroy();
    }
}
