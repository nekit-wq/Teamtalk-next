package org.nekit.ttproplus.utils;

import org.nekit.ttproplus.data.ProfileStore;

import android.content.Context;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import dk.bearware.DesktopWindow;
import dk.bearware.TeamTalkBase;
import java.util.Collections;
import java.util.List;

public class ScreenShareManager {
    private static final String TAG = "ScreenShareManager";
    private final Context context;
    private final ClientProvider clientProvider;
    private final Handler mainHandler;
    private Handler handler;
    private HandlerThread handlerThread;
    private ImageReader imageReader;
    private VirtualDisplay virtualDisplay;
    private volatile MediaProjection mediaProjection;
    private OnStoppedBySystemListener stoppedBySystemListener;
    private final PowerManager powerManager;
    private PowerManager.WakeLock screenShareWakeLock;
    private final java.util.Map<TeamTalkBase, LiveVideo> videos = new java.util.IdentityHashMap<>();
    private boolean saver;
    private int width, height;
    private int frameInterval;
    private boolean hasFrame;
    private final java.util.Map<TeamTalkBase, Integer> channels = new java.util.IdentityHashMap<>();
    private volatile boolean isSharing = false;
    private volatile boolean stoppingByApp = false;
    private byte[] cachedFrameBuffer = null;

    private synchronized byte[] getOrCreateFrameBuffer(int size) {
        if (this.cachedFrameBuffer == null || this.cachedFrameBuffer.length != size) {
            this.cachedFrameBuffer = new byte[size];
        }
        return this.cachedFrameBuffer;
    }

    public interface ClientProvider {
        List<TeamTalkBase> getClients();
    }

    public interface OnStoppedBySystemListener {
        void onScreenShareStoppedBySystem();
    }

    public ScreenShareManager(Context context, final TeamTalkBase teamTalkBase) {
        this(context, new ClientProvider() {
            @Override
            public List<TeamTalkBase> getClients() {
                return teamTalkBase != null ? Collections.singletonList(teamTalkBase) : Collections.<TeamTalkBase>emptyList();
            }
        });
    }

    public ScreenShareManager(Context context, ClientProvider clientProvider) {
        this.context = context;
        this.clientProvider = clientProvider;
        this.mainHandler = new Handler(Looper.getMainLooper());
        this.powerManager = context != null ? (PowerManager) context.getSystemService(Context.POWER_SERVICE) : null;
    }

    public void setOnStoppedBySystemListener(OnStoppedBySystemListener listener) {
        this.stoppedBySystemListener = listener;
    }

    public boolean isSharing() {
        return this.isSharing;
    }

    public void startShare(MediaProjection projection) {
        startShare(projection, false);
    }

    public synchronized void startShare(MediaProjection projection, boolean asVideo) {
        if (this.isSharing) {
            return;
        }
        saver = ProfileStore.settings(context)
                .getBoolean("stream_saver", false);
        android.util.DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        int limit = asVideo ? (saver ? 480 : 800) : (saver ? 480 : 720);
        int longest = Math.max(1, Math.max(metrics.widthPixels, metrics.heightPixels));
        width = VideoPixels.scaledEdge(metrics.widthPixels, longest, limit);
        height = VideoPixels.scaledEdge(metrics.heightPixels, longest, limit);
        int fps = saver ? 8 : 15;
        frameInterval = 1000 / fps;
        hasFrame = false;
        this.mediaProjection = projection;
        this.isSharing = true;
        this.stoppingByApp = false;
        List<TeamTalkBase> initialClients = clientProvider != null ? clientProvider.getClients() : null;
        if (initialClients != null) {
            for (TeamTalkBase client : initialClients)
                if (client != null) channels.put(client, client.getMyChannelID());
        }
        if (asVideo) {
            List<TeamTalkBase> clients = initialClients;
            if (clients != null) {
                for (TeamTalkBase client : clients) {
                    if (client == null || videos.containsKey(client)) continue;
                    videos.put(client, new LiveVideo(client, channels.get(client), width, height,
                            fps, saver ? 260 : 850, true));
                }
            }
            if (videos.isEmpty()) throw new IllegalStateException("No video session");
        }

        if (this.powerManager != null) {
            try {
                this.screenShareWakeLock = this.powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ttproplus:ScreenShareLock");
                this.screenShareWakeLock.setReferenceCounted(false);
                this.screenShareWakeLock.acquire();
            } catch (Exception e) {
                Log.w(TAG, "Failed to acquire screenShareWakeLock", e);
            }
        }

        HandlerThread ht = new HandlerThread("ScreenShareThread");
        this.handlerThread = ht;
        ht.start();
        this.handler = new Handler(this.handlerThread.getLooper());

        this.imageReader = ImageReader.newInstance(this.width, this.height, 1, 2); // PixelFormat.RGBA_8888 = 1
        this.mediaProjection.registerCallback(new MediaProjection.Callback() {
            @Override
            public void onStop() {
                synchronized (ScreenShareManager.this) {
                    if (stoppingByApp || mediaProjection != projection) return;
                    ScreenShareManager.this.stopShareInternal();
                }
                final OnStoppedBySystemListener listener = ScreenShareManager.this.stoppedBySystemListener;
                if (listener != null) {
                    ScreenShareManager.this.mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (mediaProjection == null) listener.onScreenShareStoppedBySystem();
                        }
                    });
                }
            }
        }, this.handler);

        this.virtualDisplay = this.mediaProjection.createVirtualDisplay(
                "ScreenShare",
                this.width,
                this.height,
                metrics.densityDpi,
                16, // DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR
                this.imageReader.getSurface(),
                null,
                this.handler
        );

        if (virtualDisplay == null) throw new IllegalStateException("No virtual display");
        // Poll the latest image instead of discarding the final change while waiting for an ACK.
        final Handler worker = handler;
        worker.post(new Runnable() {
            @Override public void run() {
                long start = SystemClock.uptimeMillis();
                synchronized (ScreenShareManager.this) {
                    if (!isSharing || mediaProjection != projection) return;
                    try {
                        pumpFrame();
                    } catch (RuntimeException error) {
                        Log.e(TAG, "Screen transmission stopped", error);
                        stopShareInternal();
                        mainHandler.post(() -> {
                            if (mediaProjection == null && stoppedBySystemListener != null)
                                stoppedBySystemListener.onScreenShareStoppedBySystem();
                        });
                        return;
                    }
                    worker.postAtTime(this, Math.max(start + frameInterval, SystemClock.uptimeMillis() + 1));
                }
            }
        });
    }

    private void pumpFrame() {
        for (java.util.Map.Entry<TeamTalkBase, Integer> entry : channels.entrySet()) {
            if (entry.getValue() <= 0 || entry.getKey().getMyChannelID() != entry.getValue())
                throw new IllegalStateException("Screen share channel changed");
        }
        boolean video = !videos.isEmpty();
        if (powerManager != null && !powerManager.isInteractive()) {
            hasFrame = false;
            try (Image ignored = imageReader.acquireLatestImage()) { }
            return;
        }
        List<TeamTalkBase> clients = video ? null : clientProvider.getClients();
        if (!video) {
            if (clients == null) return;
            boolean ready = false;
            for (TeamTalkBase client : clients) if (canSend(client)) { ready = true; break; }
            if (!ready) return;
        }
        try (Image image = imageReader.acquireLatestImage()) {
            if (image != null) {
                Image.Plane plane = image.getPlanes()[0];
                if (plane.getPixelStride() != 4) throw new IllegalStateException("Expected RGBA");
                byte[] pixels = getOrCreateFrameBuffer(width * height * 4);
                VideoPixels.copyRgba(plane.getBuffer(), plane.getRowStride(), width, height, pixels);
                hasFrame = true;
            } else if (!video || !hasFrame) {
                return;
            }
        }
        if (video) {
            // Keep the VP8 stream decodable for late joiners even on a static screen.
            for (LiveVideo sender : videos.values())
                if (!sender.send(cachedFrameBuffer)) throw new IllegalStateException("Channel changed");
            return;
        }
        DesktopWindow desktop = new DesktopWindow();
        desktop.nWidth = width;
        desktop.nHeight = height;
        desktop.bmpFormat = dk.bearware.BitmapFormat.BMP_RGB32;
        desktop.nBytesPerLine = width * 4;
        desktop.frameBuffer = cachedFrameBuffer;
        desktop.nProtocol = dk.bearware.DesktopProtocol.DESKTOPPROTOCOL_ZLIB_1;
        for (TeamTalkBase client : clients)
            if (canSend(client)) client.sendDesktopWindow(desktop, dk.bearware.BitmapFormat.BMP_RGB16_555);
    }

    private boolean canSend(TeamTalkBase client) {
        if (client == null || !channels.containsKey(client) || stoppingByApp || !isSharing) return false;
        int flags = client.getFlags();
        return (flags & dk.bearware.ClientFlag.CLIENT_AUTHORIZED) != 0
                && (flags & dk.bearware.ClientFlag.CLIENT_TX_DESKTOP) == 0
                && client.getMyChannelID() == channels.get(client);
    }

    public synchronized void stopShare() {
        if (this.isSharing) {
            this.stoppingByApp = true;
            stopShareInternal();
        }
    }

    public synchronized void stopShareInternal() {
        if (this.isSharing) {
            this.isSharing = false;
            List<TeamTalkBase> clients = this.clientProvider != null ? this.clientProvider.getClients() : null;
            if (!videos.isEmpty()) {
                for (LiveVideo sender : videos.values()) sender.close();
                videos.clear();
            } else if (clients != null) {
                for (TeamTalkBase client : clients) {
                    if (client != null) {
                        try {
                            client.closeDesktopWindow();
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
            if (this.virtualDisplay != null) {
                this.virtualDisplay.release();
                this.virtualDisplay = null;
            }
            if (this.imageReader != null) {
                this.imageReader.close();
                this.imageReader = null;
            }
            if (this.mediaProjection != null) {
                this.mediaProjection.stop();
                this.mediaProjection = null;
            }
            if (this.handlerThread != null) {
                this.handlerThread.quitSafely();
                this.handlerThread = null;
            }
            if (this.screenShareWakeLock != null && this.screenShareWakeLock.isHeld()) {
                try {
                    this.screenShareWakeLock.release();
                } catch (Exception ignored) {}
                this.screenShareWakeLock = null;
            }
            channels.clear();
            this.cachedFrameBuffer = null;
        }
    }
}
