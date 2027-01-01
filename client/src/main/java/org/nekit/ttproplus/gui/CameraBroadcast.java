package org.nekit.ttproplus.gui;

import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.Camera;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;

import dk.bearware.TeamTalkBase;
import org.nekit.ttproplus.utils.LiveVideo;

/** Android preview and real-time TeamTalk VP8 transmission. */
@SuppressWarnings("deprecation")
final class CameraBroadcast {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final HandlerThread thread = new HandlerThread("CameraBroadcast");
    private final Handler worker;
    private final TeamTalkBase client;
    private final int channel;
    private final Runnable failure;
    private volatile boolean closed;
    private Camera camera;
    private SurfaceTexture texture;
    private long nextFrame;
    private LiveVideo video;
    private volatile int generation;
    interface Preview { void show(int width, int height, byte[] rgba); }
    private final Preview preview;
    private volatile boolean pending;
    private byte[] previewBuffer;

    CameraBroadcast(TeamTalkBase client, Runnable failure, Preview preview) {
        this.preview = preview;
        this.client = client;
        this.channel = client.getMyChannelID();
        this.failure = failure;
        thread.start();
        worker = new Handler(thread.getLooper());
    }

    void select(int facing, int rotation, boolean saver) {
        worker.post(() -> {
            releaseCamera();
            if (closed) return;
            try {
                Camera.CameraInfo info = new Camera.CameraInfo();
                int id = 0;
                for (; id < Camera.getNumberOfCameras(); id++) {
                    Camera.getCameraInfo(id, info);
                    if (info.facing == facing) break;
                }
                if (id == Camera.getNumberOfCameras()) throw new IllegalStateException();
                camera = Camera.open(id);
                camera.setErrorCallback((error, source) -> {
                    if (source == camera) fail();
                });
                Camera.Parameters params = camera.getParameters();
                Camera.Size size = null;
                int target = saver ? 320 : 640;
                for (Camera.Size candidate : params.getSupportedPreviewSizes()) {
                    if (size == null || Math.abs(candidate.width - target) < Math.abs(size.width - target))
                        size = candidate;
                }
                if (size == null) throw new IllegalStateException();
                params.setPreviewSize(size.width, size.height);
                params.setPreviewFormat(ImageFormat.NV21);
                camera.setParameters(params);
                Camera.Size actual = camera.getParameters().getPreviewSize();
                int w = actual.width, h = actual.height;
                int degrees = (info.orientation + (facing == Camera.CameraInfo.CAMERA_FACING_FRONT
                        ? rotation : -rotation) + 360) % 360;
                int outW = Math.min(target, w) & ~3;
                int outH = Math.max(4, (h * outW / w) & ~3);
                final int width = degrees % 180 == 0 ? outW : outH;
                final int height = degrees % 180 == 0 ? outH : outW;
                final int fps = saver ? 8 : 15;
                final int epoch = generation;
                byte[] rgba = new byte[width * height * 4];
                int[] columns = sourceColumns(w, outW);
                nextFrame = 0;
                video = new LiveVideo(client, channel, width, height, fps, saver ? 160 : 560, false);
                texture = new SurfaceTexture(0);
                camera.setPreviewTexture(texture);
                camera.setPreviewCallbackWithBuffer((bytes, source) -> {
                    if (closed || source != camera) return;
                    try {
                        long now = SystemClock.elapsedRealtime();
                        if (channel <= 0 || client.getMyChannelID() != channel) {
                            fail();
                            return;
                        }
                        if (now >= nextFrame) {
                            nextFrame = now + 1000 / fps;
                            convert(bytes, w, h, outW, outH, degrees, rgba, columns);
                            if (closed) return;
                            if (!pending) {
                                pending = true;
                                if (previewBuffer == null || previewBuffer.length != rgba.length)
                                    previewBuffer = new byte[rgba.length];
                                System.arraycopy(rgba, 0, previewBuffer, 0, rgba.length);
                                main.post(() -> {
                                    try {
                                        if (!closed && epoch == generation) preview.show(width, height, previewBuffer);
                                    } finally {
                                        pending = false;
                                    }
                                });
                            }
                            if (!video.send(rgba)) {
                                fail();
                                return;
                            }
                        }
                        source.addCallbackBuffer(bytes);
                    } catch (RuntimeException error) {
                        fail();
                    }
                });
                camera.addCallbackBuffer(new byte[w * h * 3 / 2]);
                camera.startPreview();
            } catch (Exception error) {
                fail();
            }
        });
    }

    private static int clamp(int value) {
        return Math.max(0, Math.min(255, value >> 8));
    }

    // NV21 uses a V,U pair per 2x2 block. TeamTalk desktop RGB32 uses R,G,B,X.
    static void convert(byte[] input, int w, int h, int width, int height, int rotation, byte[] output) {
        convert(input, w, h, width, height, rotation, output, sourceColumns(w, width));
    }

    private static int[] sourceColumns(int w, int width) {
        int[] columns = new int[width];
        for (int x = 0; x < width; x++) columns[x] = x * w / width;
        return columns;
    }

    private static void convert(byte[] input, int w, int h, int width, int height,
                                int rotation, byte[] output, int[] columns) {
        final int start, step, rowStep;
        switch (rotation) {
            case 90: start = height - 1; step = height; rowStep = -1; break;
            case 180: start = width * height - 1; step = -1; rowStep = -width; break;
            case 270: start = (width - 1) * height; step = -height; rowStep = 1; break;
            default: start = 0; step = 1; rowStep = width;
        }
        for (int y = 0; y < height; y++) {
            int sy = y * h / height;
            int chroma = w * h + (sy / 2) * w;
            int pixel = start + y * rowStep;
            for (int x = 0; x < width; x++, pixel += step) {
                int sx = columns[x];
                int uv = chroma + (sx & ~1);
                int luma = 298 * ((input[sy * w + sx] & 255) - 16) + 128;
                int v = (input[uv] & 255) - 128, u = (input[uv + 1] & 255) - 128;
                int i = pixel * 4;
                output[i] = (byte) clamp(luma + 409 * v);
                output[i + 1] = (byte) clamp(luma - 100 * u - 208 * v);
                output[i + 2] = (byte) clamp(luma + 516 * u);
                output[i + 3] = (byte) 255;
            }
        }
    }

    private void fail() {
        releaseCamera();
        main.post(() -> { if (!closed) failure.run(); });
    }

    private void releaseCamera() {
        generation++;
        if (video != null) {
            video.close();
            video = null;
        }
        if (camera != null) {
            try { camera.setPreviewCallbackWithBuffer(null); camera.stopPreview(); }
            catch (RuntimeException ignored) { }
            camera.release();
            camera = null;
        }
        if (texture != null) {
            texture.release();
            texture = null;
        }
    }

    void stop() {
        closed = true;
        worker.post(() -> {
            try {
                releaseCamera();
            } finally {
                thread.quitSafely();
            }
        });
    }
}
