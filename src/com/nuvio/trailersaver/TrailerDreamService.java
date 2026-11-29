package com.nuvio.trailersaver;

import android.content.Context;
import android.service.dreams.DreamService;
import android.view.KeyEvent;

public class TrailerDreamService extends DreamService implements TrailerPlayerController.Host {
    public static volatile boolean isActive = false;
    private TrailerPlayerController controller;

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        isActive = true;
        setInteractive(true);
        setFullscreen(true);
        setScreenBright(true);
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
    public void onDetachedFromWindow() {
        isActive = false;
        AmbientIdleService.notifyUserActivity();
        if (controller != null) {
            controller.destroy();
            controller = null;
        }
        super.onDetachedFromWindow();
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
