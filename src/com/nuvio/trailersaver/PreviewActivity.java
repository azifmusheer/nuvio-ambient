package com.nuvio.trailersaver;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;

public class PreviewActivity extends Activity implements TrailerPlayerController.Host {
    public static volatile boolean isActive = false;
    private TrailerPlayerController controller;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        isActive = true;
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        setContentView(R.layout.dream_trailer);
        controller = new TrailerPlayerController(this);
        controller.attach(findViewById(R.id.rootContainer));
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (controller != null && controller.handleKeyEvent(event)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onDestroy() {
        isActive = false;
        AmbientIdleService.notifyUserActivity();
        if (controller != null) {
            controller.destroy();
            controller = null;
        }
        super.onDestroy();
    }

    @Override
    public Context getHostContext() {
        return this;
    }

    @Override
    public void finishHost() {
        finish();
    }
}
