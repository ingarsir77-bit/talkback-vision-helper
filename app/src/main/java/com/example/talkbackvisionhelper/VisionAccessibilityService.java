package com.example.talkbackvisionhelper;
 
 import android.accessibilityservice.AccessibilityService;
 import android.speech.tts.TextToSpeech;
 import android.view.accessibility.AccessibilityEvent;
 import android.view.accessibility.AccessibilityNodeInfo;
 import java.util.Locale;
 
 public class VisionAccessibilityService extends AccessibilityService implements TextToSpeech.OnInitListener {
     private TextToSpeech tts;
     private String lastPackageName = "";
     private long lastAnnounceTime = 0;
 
     @Override
     public void onServiceConnected() {
         super.onServiceConnected();
         tts = new TextToSpeech(this, this);
     }
 
     @Override
     public void onInit(int status) {
         if (status == TextToSpeech.SUCCESS) {
             tts.setLanguage(new Locale("gu", "IN"));
             speak("TalkBack Vision Helper શરૂ થઈ ગયું છે.");
         }
     }
 
     @Override
     public void onAccessibilityEvent(AccessibilityEvent event) {
         if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
             return;
         }
 
         CharSequence pkgChar = event.getPackageName();
         if (pkgChar == null) return;
         String pkg = pkgChar.toString();
 
         if (pkg.equals(getPackageName()) || pkg.equals("com.android.systemui") || pkg.equals("com.google.android.marvin.talkback")) {
             return;
         }
 
         long now = System.currentTimeMillis();
         if (pkg.equals(lastPackageName) && (now - lastAnnounceTime) < 5000) {
             return;
         }
 
         lastPackageName = pkg;
         lastAnnounceTime = now;
 
         AccessibilityNodeInfo root = getRootInActiveWindow();
         if (root == null) return;
 
         int[] stats = new int[3]; // 0: clickable, 1: unlabeled, 2: custom/webview/canvas
         scanNode(root, stats);
         root.recycle();
 
         int totalClickable = stats[0];
         int unlabeled = stats[1];
         int customViews = stats[2];
 
         if (unlabeled > 0 || customViews > 0) {
             StringBuilder msg = new StringBuilder();
             msg.append("આ સ્ક્રીન પર કુલ ").append(totalClickable).append(" બટનો મળ્યા છે. ");
             if (unlabeled > 0) {
                 msg.append("જેમાંથી ").append(unlabeled).append(" બટનો પર નામ નથી. ");
             }
             if (customViews > 0) {
                 msg.append("અહીં કસ્ટમ વ્યુ અથવા વેબ વ્યુ છે, એટલે ટોકબેકનું કર્સર અટકી શકે છે.");
             }
             speak(msg.toString());
         }
     }
 
     private void scanNode(AccessibilityNodeInfo node, int[] stats) {
         if (node == null) return;
 
         CharSequence className = node.getClassName();
         if (className != null) {
             String cls = className.toString().toLowerCase();
             if (cls.contains("webview") || cls.contains("surfaceview") || cls.contains("canvas") || cls.contains("unity")) {
                 stats[2]++;
             }
         }
 
         if (node.isClickable()) {
             stats[0]++;
             CharSequence text = node.getText();
             CharSequence desc = node.getContentDescription();
             boolean hasLabel = (text != null && text.toString().trim().length() > 0) ||
                                (desc != null && desc.toString().trim().length() > 0);
             if (!hasLabel) {
                 stats[1]++;
             }
         }
 
         for (int i = 0; i < node.getChildCount(); i++) {
             AccessibilityNodeInfo child = node.getChild(i);
             if (child != null) {
                 scanNode(child, stats);
                 child.recycle();
             }
         }
     }
 
     private void speak(String message) {
         if (tts != null) {
             tts.speak(message, TextToSpeech.QUEUE_FLUSH, null, "vision_helper_utterance");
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
