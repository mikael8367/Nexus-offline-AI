package com.mikael.nexusofflineai;

import android.app.Activity;
import android.os.Bundle;

/**
 * Minimal application entry point.
 * UI implementation is intentionally deferred.
 */
public final class MainActivity extends Activity {
    static {
        System.loadLibrary("nexus_inference");
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // No interface is created in this foundation stage.
    }

    public native String nativeEngineStatus();
}
