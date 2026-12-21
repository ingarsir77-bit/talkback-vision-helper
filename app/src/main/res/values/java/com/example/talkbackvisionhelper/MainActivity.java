package com.example.talkbackvisionhelper;
 
 import android.content.Intent;
 import android.os.Bundle;
 import android.provider.Settings;
 import android.widget.Button;
 import android.widget.LinearLayout;
 import android.widget.TextView;
 import androidx.appcompat.app.AppCompatActivity;
 
 public class MainActivity extends AppCompatActivity {
     @Override
     protected void onCreate(Bundle savedInstanceState) {
         super.onCreate(savedInstanceState);
 
         LinearLayout layout = new LinearLayout(this);
         layout.setOrientation(LinearLayout.VERTICAL);
         layout.setPadding(48, 64, 48, 64);
 
         TextView title = new TextView(this);
         title.setText("TalkBack Vision Helper");
         title.setTextSize(24f);
         title.setPadding(0, 0, 0, 32);
 
         TextView info = new TextView(this);
         info.setText("આ એપ કોઈ પણ એપમાં રહેલા અનલેબલ્ડ બટનો અને અવરોધોને સ્કેન કરીને બોલીને જણાવશે.\n\nશરૂ કરવા માટે નીચેના બટન પર ક્લિક કરીને Accessibility Settings માં 'TalkBack Vision Helper' ચાલુ કરો.");
         info.setTextSize(16f);
         info.setPadding(0, 0, 0, 48);
 
         Button openSettingsBtn = new Button(this);
         openSettingsBtn.setText("Accessibility Settings ખોલો");
         openSettingsBtn.setOnClickListener(v -> {
             Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
             startActivity(intent);
         });
 
         layout.addView(title);
         layout.addView(info);
         layout.addView(openSettingsBtn);
 
         setContentView(layout);
     }
 }
