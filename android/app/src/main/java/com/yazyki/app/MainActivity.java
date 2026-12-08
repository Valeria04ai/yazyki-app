package com.yazyki.app;

import android.os.Bundle;
import androidx.activity.EdgeToEdge;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        registerPlugin(TutorPlugin.class); // on-device AI conversation partner
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
    }
}
