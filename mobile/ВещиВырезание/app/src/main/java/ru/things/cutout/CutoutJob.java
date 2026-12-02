package ru.things.cutout;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.util.Log;

import com.google.firebase.components.ComponentRegistrar;
import com.google.mlkit.common.MlKitException;
import com.google.mlkit.common.internal.CommonComponentRegistrar;
import com.google.mlkit.common.sdkinternal.MlKitContext;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.common.internal.VisionCommonRegistrar;
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation;
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenter;
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions;
import com.google.mlkit.vision.segmentation.subject.internal.SubjectSegmentationRegistrar;

import java.io.Closeable;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;

final class CutoutJob {

    private static final float CONFIDENCE = 0.5f;
    private static final int MAX_SIDE = 1600;
    private static final String TAG = "ThingsCutout";
    private static final int MODULE_ATTEMPTS = 20;
    private static final long MODULE_RETRY_MS = 3000L;
    private static volatile boolean mlKitReady;

    private final Activity activity;
    private final long pointer;
    private final String jpegPath;
    private final String pngPath;

    private SubjectSegmenter segmenter;
    private boolean finished;
    private int moduleAttempts;

    CutoutJob(Activity activity, long pointer, String jpegPath, String pngPath) {
        this.activity = activity;
        this.pointer = pointer;
        this.jpegPath = jpegPath;
        this.pngPath = pngPath;
    }

    void start() {
        ensureMlKit();
        Bitmap photo = decode(jpegPath);
        SubjectSegmenterOptions options = new SubjectSegmenterOptions.Builder()
                .enableForegroundConfidenceMask()
                .build();
        segmenter = SubjectSegmentation.getClient(options);
        segment(photo);
    }

    private void segment(Bitmap photo) {
        if (finished) {
            return;
        }
        segmenter.process(InputImage.fromBitmap(photo, 0))
                .addOnSuccessListener(activity, result -> onMask(photo, result.getForegroundConfidenceMask()))
                .addOnFailureListener(activity, error -> onSegmentFailed(photo, error));
    }

    private void onSegmentFailed(Bitmap photo, Exception error) {
        if (moduleAttempts < MODULE_ATTEMPTS
                && error instanceof MlKitException
                && ((MlKitException) error).getErrorCode() == MlKitException.UNAVAILABLE) {
            moduleAttempts++;
            Log.i(TAG, "module download " + moduleAttempts);
            new Handler(Looper.getMainLooper()).postDelayed(() -> segment(photo), MODULE_RETRY_MS);
            return;
        }
        Log.e(TAG, "segmentation failed", error);
        report(photo, "Ошибка");
    }

    private void ensureMlKit() {
        if (mlKitReady) {
            return;
        }
        // Провайдер из APK компоненты не запускается, а манифест основного приложения этих регистраторов не содержит.
        List<ComponentRegistrar> registrars = new ArrayList<>();
        registrars.add(new CommonComponentRegistrar());
        registrars.add(new VisionCommonRegistrar());
        registrars.add(new SubjectSegmentationRegistrar());
        MlKitContext.initialize(activity, registrars);
        mlKitReady = true;
    }

    private void onMask(Bitmap photo, FloatBuffer buffer) {
        boolean masked;
        try {
            masked = applyMask(photo, buffer);
        } catch (RuntimeException error) {
            Log.e(TAG, "mask failed", error);
            report(photo, "Ошибка");
            return;
        }
        closeSegmenter();
        new Thread(() -> {
            String result = masked && writePng(photo) ? "Готово" : "Ошибка";
            activity.runOnUiThread(() -> report(photo, result));
        }).start();
    }

    private boolean applyMask(Bitmap photo, FloatBuffer buffer) {
        if (buffer == null) {
            return false;
        }
        int width = photo.getWidth();
        int height = photo.getHeight();
        buffer.rewind();
        if (height == 0 || buffer.remaining() < width * height) {
            return false;
        }
        int stride = buffer.remaining() / height;
        if (stride < width) {
            return false;
        }
        int[] pixels = new int[width * height];
        photo.getPixels(pixels, 0, width, 0, 0, width, height);
        boolean found = false;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int index = y * width + x;
                if (buffer.get(y * stride + x) < CONFIDENCE) {
                    pixels[index] = pixels[index] & 0x00FFFFFF;
                    continue;
                }
                pixels[index] = (255 << 24) | (pixels[index] & 0x00FFFFFF);
                found = true;
            }
        }
        if (!found) {
            return false;
        }
        // Снимок из JPEG не помечен как имеющий альфу, и PNG пишется без неё.
        photo.setHasAlpha(true);
        photo.setPremultiplied(false);
        photo.setPixels(pixels, 0, width, 0, 0, width, height);
        return true;
    }

    private boolean writePng(Bitmap photo) {
        try (FileOutputStream stream = new FileOutputStream(pngPath)) {
            return photo.compress(Bitmap.CompressFormat.PNG, 100, stream);
        } catch (IOException error) {
            Log.e(TAG, "png write failed", error);
            return false;
        }
    }

    private void report(Bitmap photo, String result) {
        if (finished) {
            return;
        }
        finished = true;
        closeSegmenter();
        recycle(photo);
        CutoutBridge.complete(pointer, result);
    }

    private void recycle(Bitmap photo) {
        if (photo != null && !photo.isRecycled()) {
            photo.recycle();
        }
    }

    private void closeSegmenter() {
        if (segmenter instanceof Closeable) {
            try {
                ((Closeable) segmenter).close();
            } catch (IOException ignored) {
                Log.i(TAG, "segmenter close failed");
            }
        }
        segmenter = null;
    }

    private static Bitmap decode(String path) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        int sample = 1;
        int longSide = Math.max(bounds.outWidth, bounds.outHeight);
        while (longSide / sample > MAX_SIDE) {
            sample *= 2;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap source = BitmapFactory.decodeFile(path, options);
        if (source == null) {
            throw new IllegalArgumentException("Снимок не прочитан");
        }
        Bitmap argb = source.copy(Bitmap.Config.ARGB_8888, true);
        if (argb != source) {
            source.recycle();
        }
        return rotate(path, argb);
    }

    private static Bitmap rotate(String path, Bitmap source) {
        int orientation;
        try {
            orientation = new ExifInterface(path).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL);
        } catch (IOException error) {
            return source;
        }
        Matrix matrix = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_ROTATE_90:
                matrix.postRotate(90f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                matrix.postRotate(180f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                matrix.postRotate(270f);
                break;
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                matrix.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                matrix.postScale(1f, -1f);
                break;
            default:
                return source;
        }
        Bitmap rotated = Bitmap.createBitmap(
                source, 0, 0, source.getWidth(), source.getHeight(), matrix, true);
        if (rotated != source) {
            source.recycle();
        }
        return rotated;
    }
}
