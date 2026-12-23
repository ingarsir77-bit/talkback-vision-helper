package com.example.talkbackvisionhelper;

import android.accessibilityservice.AccessibilityButtonController;
import android.accessibilityservice.AccessibilityService;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Build;
import android.speech.tts.TextToSpeech;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.annotation.NonNull;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.label.ImageLabel;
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

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();

        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int result = tts.setLanguage(new Locale("gu", "IN"));
                if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(new Locale("hi", "IN"));
                }
                isTtsReady = true;
            }
        });

        textRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        imageLabeler = ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS);

        // શોર્ટકટ બટન દબાવવા પર જ સ્કેન થાય તેવી વ્યવસ્થા
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            accessibilityButtonController = getAccessibilityButtonController();
            accessibilityButtonController.registerAccessibilityButtonCallback(
                    new AccessibilityButtonController.AccessibilityButtonCallback() {
                        @Override
                        public void onClicked(AccessibilityButtonController controller) {
                            scanCurrentScreen();
                        }
                    }
            );
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // ઓટોમેટિક બોલવાનું સંપૂર્ણ બંધ - TalkBack સાથે કોઈ ખલેલ નહીં પડે
    }

    private void scanCurrentScreen() {
        if (!isTtsReady) return;
        speak("સ્ક્રીન સ્કેન થઈ રહી છે...");

        AccessibilityNodeInfo root = getRootInActiveWindow();
        List<Rect> unlabeledBounds = new ArrayList<>();

        if (root != null) {
            collectUnlabeledButtons(root, unlabeledBounds);
            root.recycle();
        }

        // ઉપરથી નીચે અને ડાબેથી જમણે ક્રમમાં ગોઠવો
        Collections.sort(unlabeledBounds, (a, b) -> {
            if (Math.abs(a.top - b.top) > 60) {
                return Integer.compare(a.top, b.top);
            }
            return Integer.compare(a.left, b.left);
        });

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
                        speak("સ્ક્રીનશોટ લઈ શકાયો નહીં");
                        return;
                    }

                    Bitmap softBitmap = rawBitmap.copy(Bitmap.Config.ARGB_8888, false);
                    rawBitmap.recycle();
                    screenshotResult.getHardwareBuffer().close();

                    if (softBitmap == null) {
                        speak("સ્ક્રીનશોટ વાંચી શકાયો નહીં");
                        return;
                    }

                    if (unlabeledBounds.isEmpty()) {
                        // જો કોઈ અનલેબલ્ડ બટન ન હોય, તો આખી સ્ક્રીન (કેપ્ચા કે ઇમેજ) વાંચો
                        analyzeFullScreen(softBitmap);
                    } else {
                        // અનલેબલ્ડ બટનોને ક્રમવાર વાંચો
                        analyzeUnlabeledButtons(softBitmap, unlabeledBounds);
                    }
                }

                @Override
                public void onFailure(int errorCode) {
                    speak("સ્ક્રીન સ્કેન થઈ શકી નહીં");
                }
            });
        } else {
            speak("આ સુવિધા માટે Android 11 કે તેથી નવું વર્ઝન જરૂરી છે");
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

    private void analyzeUnlabeledButtons(Bitmap fullBitmap, List<Rect> boundsList) {
        int total = Math.min(boundsList.size(), 8); // વધુમાં વધુ ૮ બટનો એકસાથે વાંચશે જેથી લાંબું ન થાય
        String[] results = new String[total];
        AtomicInteger completed = new AtomicInteger(0);

        for (int i = 0; i < total; i++) {
            final int index = i;
            Rect r = boundsList.get(i);

            int left = Math.max(0, r.left);
            int top = Math.max(0, r.top);
            int width = Math.min(r.width(), fullBitmap.getWidth() - left);
            int height = Math.min(r.height(), fullBitmap.getHeight() - top);

            if (width <= 10 || height <= 10) {
                results[index] = (index + 1) + " નંબર: ખાલી બટન";
                if (completed.incrementAndGet() == total) {
                    finishButtonReport(fullBitmap, results, boundsList.size());
                }
                continue;
            }

            Bitmap crop = Bitmap.createBitmap(fullBitmap, left, top, width, height);
            InputImage image = InputImage.fromBitmap(crop, 0);

            textRecognizer.process(image)
                    .addOnSuccessListener(visionText -> {
                        String recognized = visionText.getText() != null ? visionText.getText().replace("\n", " ").trim() : "";
                        if (!recognized.isEmpty()) {
                            results[index] = (index + 1) + " નંબર: " + recognized;
                            crop.recycle();
                            if (completed.incrementAndGet() == total) {
                                finishButtonReport(fullBitmap, results, boundsList.size());
                            }
                        } else {
                            // જો લખાણ ન હોય તો ML Kit થી ચિત્ર/આઇકન ઓળખો
                            imageLabeler.process(image)
                                    .addOnSuccessListener(labels -> {
                                        if (labels != null && !labels.isEmpty()) {
                                            results[index] = (index + 1) + " નંબર: ચિત્ર " + labels.get(0).getText();
                                        } else {
                                            results[index] = (index + 1) + " નંબર: અજ્ઞાત આઇકન";
                                        }
                                        crop.recycle();
                                        if (completed.incrementAndGet() == total) {
                                            finishButtonReport(fullBitmap, results, boundsList.size());
                                        }
                                    })
                                    .addOnFailureListener(e -> {
                                        results[index] = (index + 1) + " નંબર: અજ્ઞાત આઇકન";
                                        crop.recycle();
                                        if (completed.incrementAndGet() == total) {
                                            finishButtonReport(fullBitmap, results, boundsList.size());
                                        }
                                    });
                        }
                    })
                    .addOnFailureListener(e -> {
                        results[index] = (index + 1) + " નંબર: વંચાયું નહીં";
                        crop.recycle();
                        if (completed.incrementAndGet() == total) {
                            finishButtonReport(fullBitmap, results, boundsList.size());
                        }
                    });
        }
    }

    private void finishButtonReport(Bitmap fullBitmap, String[] results, int originalCount) {
        fullBitmap.recycle();
        StringBuilder sb = new StringBuilder();
        sb.append("કુલ ").append(originalCount).append(" અનલેબલ્ડ બટનો મળ્યા. ");
        for (String res : results) {
            if (res != null) {
                sb.append(res).append(". ");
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
                        if (recognized.length() > 250) {
                            recognized = recognized.substring(0, 250);
                        }
                        speak("સ્ક્રીન પરનું લખાણ: " + recognized);
                    } else {
                        imageLabeler.process(image)
                                .addOnSuccessListener(labels -> {
                                    if (labels != null && !labels.isEmpty()) {
                                        StringBuilder sb = new StringBuilder("આ ગ્રાફિકલ સ્ક્રીન છે. દેખાય છે: ");
                                        int limit = Math.min(3, labels.size());
                                        for (int i = 0; i < limit; i++) {
                                            if (i > 0) sb.append(", ");
                                            sb.append(labels.get(i).getText());
                                        }
                                        speak(sb.toString());
                                    } else {
                                        speak("સ્ક્રીન પર કોઈ લખાણ કે અનલેબલ્ડ બટન મળ્યું નથી");
                                    }
                                });
                    }
                    fullBitmap.recycle();
                })
                .addOnFailureListener(e -> {
                    fullBitmap.recycle();
                    speak("સ્ક્રીન વાંચી શકાઈ નહીં");
                });
    }

    private void speak(String message) {
        if (tts != null && isTtsReady) {
            tts.speak(message, TextToSpeech.QUEUE_FLUSH, null, "vision_helper_report");
        }
    }

    @Override
    public void onInterrupt() {
        if (tts != null) tts.stop();
    }

    @Override
    public void onDestroy() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        super.onDestroy();
    }
}
