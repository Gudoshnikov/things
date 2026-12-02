package ru.things.cutout;

import android.app.Activity;
import android.util.Log;

public final class CutoutBridge {

    private static volatile boolean busy;

    private CutoutBridge() {
    }

    public static void start(Activity activity, long pointer, String jpegPath, String pngPath) {
        Log.i("ThingsCutout", "start");
        if (busy) {
            return;
        }
        busy = true;
        activity.runOnUiThread(() -> {
            try {
                new CutoutJob(activity, pointer, jpegPath, pngPath).start();
            } catch (RuntimeException error) {
                Log.e("ThingsCutout", "cutout failed", error);
                complete(pointer, "Ошибка");
            }
        });
    }

    static void complete(long pointer, String result) {
        busy = false;
        Log.i("ThingsCutout", "result " + result);
        onFinished(pointer, result);
    }

    private static native void onFinished(long pointer, String result);
}
