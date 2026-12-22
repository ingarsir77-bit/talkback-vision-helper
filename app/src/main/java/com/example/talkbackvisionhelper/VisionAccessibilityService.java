package com.example.talkbackvisionhelper;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Build;
import android.speech.tts.TextToSpeech;
import android.util.DisplayMetrics;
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

import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

public class VisionAccessibilityService extends AccessibilityService {

    private TextToSpeech tts;
    private boolean isTtsReady = false;
    private long lastSpokenTime = 0;
    private TextRecognizer textRecognizer;
    private ImageLabeler imageLabeler;
    private final Executor executor = Executors.newSingleThreadExecutor();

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
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || !isTtsReady) return;

        if (event.getEventType() != AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED) {
            return;
        }

        AccessibilityNodeInfo node = event.getSource();
        if (node == null) return;

        long now = System.currentTimeMillis();
        if (now - lastSpokenTime < 800) {
            node.recycle();
            return;
        }

        CharSequence text = node.getText();
        CharSequence contentDesc = node.getContentDescription();
        boolean hasLabel = (text != null && text.length() > 0) ||
                           (contentDesc != null && contentDesc.length() > 0);

        String className = node.getClassName() != null ? node.getClassName().toString() : "";
        boolean isImage = className.contains("ImageView") || className.contains("Image");
        String idName = node.getViewIdResourceName() != null ? node.getViewIdResourceName().toLowerCase() : "";
        boolean isCaptcha = idName.contains("captcha") || idName.contains("verify") || idName.contains("code");

        if ((isImage && !hasLabel) || isCaptcha) {
            Rect bounds = new Rect();
            node.getBoundsInScreen(bounds);
            lastSpokenTime = now;
            node.recycle();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && bounds.width() > 20 && bounds.height() > 20) {
                analyzeScreenRegion(bounds, isCaptcha);
            } else {
                speak("અનલેબલ્ડ ઇમેજ");
            }
            return;
        }

        if (!node.isClickable() || hasLabel) {
            node.recycle();
            return;
        }

        lastSpokenTime = now;
        String hint = buildSmartHint(node);
        speak(hint);
        node.recycle();
    }

    private void analyzeScreenRegion(Rect bounds, boolean isCaptcha) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;

        takeScreenshot(Display.DEFAULT_DISPLAY, executor, new TakeScreenshotCallback() {
            @Override
            public void onSuccess(@NonNull ScreenshotResult screenshotResult) {
                Bitmap rawBitmap = Bitmap.wrapHardwareBuffer(
                        screenshotResult.getHardwareBuffer(),
                        screenshotResult.getColorSpace()
                );
                if (rawBitmap == null) {
                    screenshotResult.getHardwareBuffer().close();
                    return;
                }

                Bitmap softBitmap = rawBitmap.copy(Bitmap.Config.ARGB_8888, false);
                rawBitmap.recycle();
                screenshotResult.getHardwareBuffer().close();

                if (softBitmap == null) return;

                int left = Math.max(0, bounds.left);
                int top = Math.max(0, bounds.top);
                int width = Math.min(bounds.width(), softBitmap.getWidth() - left);
                int height = Math.min(bounds.height(), softBitmap.getHeight() - top);

                if (width <= 10 || height <= 10) {
                    softBitmap.recycle();
                    return;
                }

                Bitmap cropped = Bitmap.createBitmap(softBitmap, left, top, width, height);
                softBitmap.recycle();

                InputImage inputImage = InputImage.fromBitmap(cropped, 0);

                textRecognizer.process(inputImage)
                        .addOnSuccessListener(visionText -> {
                            String recognized = visionText.getText() != null ? visionText.getText().trim() : "";
                            if (!recognized.isEmpty()) {
                                String prefix = isCaptcha ? "કેપ્ચા: " : "લખાણ: ";
                                speak(prefix + recognized.replace("\n", " "));
                                cropped.recycle();
                            } else {
                                labelImage(inputImage, cropped);
                            }
                        })
                        .addOnFailureListener(e -> labelImage(inputImage, cropped));
            }

            @Override
            public void onFailure(int errorCode) {
                speak("ઇમેજ સ્કેન થઈ શકી નહીં");
            }
        });
    }

    private void labelImage(InputImage inputImage, Bitmap cropped) {
        imageLabeler.process(inputImage)
                .addOnSuccessListener(labels -> {
                    if (labels != null && !labels.isEmpty()) {
                        StringBuilder sb = new StringBuilder("ચિત્ર: ");
                        int limit = Math.min(2, labels.size());
                        for (int i = 0; i < limit; i++) {
                            ImageLabel label = labels.get(i);
                            if (i > 0) sb.append(", ");
                            sb.append(label.getText());
                        }
                        speak(sb.toString());
                    } else {
                        speak("અનલેબલ્ડ ઇમેજ");
                    }
                    cropped.recycle();
                })
                .addOnFailureListener(e -> cropped.recycle());
    }

    private String buildSmartHint(AccessibilityNodeInfo node) {
        String idName = node.getViewIdResourceName();
        if (idName != null && idName.contains("/")) {
            String shortId = idName.substring(idName.lastIndexOf("/") + 1);
            shortId = shortId.replace("_", " ").replace("-", " ").trim();
            if (!shortId.isEmpty() && !shortId.equalsIgnoreCase("icon") && !shortId.equalsIgnoreCase("btn")) {
                return shortId;
            }
        }

        String childText = findChildText(node);
        if (childText != null && !childText.isEmpty()) {
            return childText;
        }

        Rect rect = new Rect();
        node.getBoundsInScreen(rect);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int screenW = dm.widthPixels;
        int screenH = dm.heightPixels;

        int cx = rect.centerX();
        int cy = rect.centerY();

        String vertical;
        if (cy < screenH * 0.25) {
            vertical = "ઉપર";
        } else if (cy > screenH * 0.75) {
            vertical = "નીચે";
        } else {
            vertical = "વચ્ચે";
        }

        String horizontal;
        if (cx < screenW * 0.35) {
            horizontal = "ડાબે";
        } else if (cx > screenW * 0.65) {
            horizontal = "જમણે";
        } else {
            horizontal = "મધ્યમાં";
        }

        return vertical + " " + horizontal + " બટન";
    }

    private String findChildText(AccessibilityNodeInfo node) {
        int count = node.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            CharSequence t = child.getText();
            CharSequence d = child.getContentDescription();
            if (t != null && t.length() > 0) {
                String res = t.toString().trim();
                child.recycle();
                return res;
            }
            if (d != null && d.length() > 0) {
                String res = d.toString().trim();
                child.recycle();
                return res;
            }
            String nested = findChildText(child);
            child.recycle();
            if (nested != null && !nested.isEmpty()) {
                return nested;
            }
        }
        return null;
    }

    private void speak(String message) {
        if (tts != null && isTtsReady) {
            tts.speak(message, TextToSpeech.QUEUE_FLUSH, null, "vision_hint");
        }
    }

    @Override
    public void onInterrupt() {
        if (tts != null) {
            tts.stop();
        }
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
