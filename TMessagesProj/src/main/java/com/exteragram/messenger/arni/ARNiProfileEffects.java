package com.exteragram.messenger.arni;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.exteragram.messenger.badges.BadgesController;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.ui.ActionBar.SimpleTextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ARNiProfileEffects {

    private static final ExecutorService mediaExecutor = Executors.newCachedThreadPool();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final Set<Long> requestedIds = ConcurrentHashMap.newKeySet();

    /**
     * Контейнер для шапки профиля: фото-баннер / видео-баннер + частицы.
     */
    public static class BannerOverlayView extends FrameLayout {
        private ImageView photoView;
        private TextureView videoView;
        private MediaPlayer mediaPlayer;
        private ParticlesView particlesView;
        private long boundUserId = -1;

        public BannerOverlayView(Context context) {
            super(context);
            setClickable(false);
            setFocusable(false);
        }

        public void bindUser(long userId) {
            if (userId <= 0) return;
            boundUserId = userId;
            applyCached(userId);

            if (ARNiManager.getCachedCosmetics(userId) == null) {
                ARNiManager.fetchUsersCosmetics(Collections.singletonList(userId), () ->
                        mainHandler.post(() -> {
                            if (boundUserId == userId) {
                                applyCached(userId);
                            }
                        })
                );
            }
        }

        private void applyCached(long userId) {
            releaseVideo();
            removeAllViews();

            String videoUrl = ARNiManager.getEquippedValue(userId, "banner_video");
            String photoUrl = ARNiManager.getEquippedValue(userId, "banner_photo");
            String particles = ARNiManager.getEquippedValue(userId, "profile_particles");

            if (videoUrl != null && !videoUrl.isEmpty()) {
                setupVideoBanner(videoUrl);
            } else if (photoUrl != null && !photoUrl.isEmpty()) {
                setupPhotoBanner(photoUrl);
            }

            if ((videoUrl != null && !videoUrl.isEmpty()) || (photoUrl != null && !photoUrl.isEmpty())) {
                View scrim = new View(getContext());
                scrim.setBackgroundColor(0x55000000);
                addView(scrim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            }

            if (particles != null && !particles.isEmpty()) {
                particlesView = new ParticlesView(getContext(), particles);
                addView(particlesView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            }
        }

        private void setupPhotoBanner(String urlStr) {
            photoView = new ImageView(getContext());
            photoView.setScaleType(ImageView.ScaleType.CENTER_CROP);
            addView(photoView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            downloadToCache(urlStr, ".img", file -> {
                if (file == null || photoView == null) return;
                Bitmap bmp = BitmapFactory.decodeFile(file.getAbsolutePath());
                if (bmp != null) {
                    mainHandler.post(() -> {
                        if (photoView != null) photoView.setImageBitmap(bmp);
                    });
                }
            });
        }

        private void setupVideoBanner(String urlStr) {
            videoView = new TextureView(getContext());
            addView(videoView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            downloadToCache(urlStr, ".mp4", file -> {
                if (file == null) return;
                mainHandler.post(() -> startVideoOnTexture(file));
            });
        }

        private void startVideoOnTexture(File videoFile) {
            if (videoView == null) return;
            TextureView.SurfaceTextureListener listener = new TextureView.SurfaceTextureListener() {
                @Override
                public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
                    playFile(videoFile, new Surface(surface));
                }

                @Override
                public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {}

                @Override
                public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
                    releaseVideo();
                    return true;
                }

                @Override
                public void onSurfaceTextureUpdated(SurfaceTexture surface) {}
            };

            videoView.setSurfaceTextureListener(listener);
            if (videoView.isAvailable() && videoView.getSurfaceTexture() != null) {
                playFile(videoFile, new Surface(videoView.getSurfaceTexture()));
            }
        }

        private void playFile(File videoFile, Surface surface) {
            releaseVideo();
            try {
                mediaPlayer = new MediaPlayer();
                mediaPlayer.setDataSource(videoFile.getAbsolutePath());
                mediaPlayer.setSurface(surface);
                mediaPlayer.setLooping(true);
                mediaPlayer.setVolume(0f, 0f);
                mediaPlayer.setOnPreparedListener(MediaPlayer::start);
                mediaPlayer.prepareAsync();
            } catch (Exception ignored) {}
        }

        public void releaseVideo() {
            if (mediaPlayer != null) {
                try {
                    mediaPlayer.stop();
                    mediaPlayer.release();
                } catch (Exception ignored) {}
                mediaPlayer = null;
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            releaseVideo();
        }
    }

    /**
     * Универсальный градиент для SimpleTextView (профиль юзера/канала, шапка чата).
     * Для юзера передаётся +userId, для канала/группы — -chatId.
     */
    public static void applyNameGradient(SimpleTextView nameView, long dialogId) {
        if (nameView == null || dialogId == 0) return;

        String value = ARNiManager.getEquippedValue(dialogId, "name_gradient");
        if (value == null && ARNiManager.getCachedCosmetics(dialogId) == null && requestedIds.add(dialogId)) {
            ARNiManager.fetchUsersCosmetics(Collections.singletonList(dialogId), () ->
                    mainHandler.post(() -> applyNameGradient(nameView, dialogId))
            );
            return;
        }

        if (value == null || !value.contains(",")) {
            nameView.getPaint().setShader(null);
            nameView.invalidate();
            return;
        }

        float width = Math.max(nameView.getTextWidth(), AndroidUtilities.dp(120));
        Shader shader = createGradientShader(value, width);
        nameView.getPaint().setShader(shader);
        nameView.invalidate();
    }

    /**
     * Универсальный градиент для Paint (список чатов DialogCell, имена в сообщениях ChatMessageCell).
     * Возвращает true, если градиент применён.
     */
    public static boolean applyPaintGradient(Paint paint, long dialogId, float width) {
        if (paint == null || dialogId == 0) return false;

        String value = ARNiManager.getEquippedValue(dialogId, "name_gradient");
        if (value == null && ARNiManager.getCachedCosmetics(dialogId) == null && requestedIds.add(dialogId)) {
            ARNiManager.fetchUsersCosmetics(Collections.singletonList(dialogId), () -> {
                if (ARNiManager.getEquippedValue(dialogId, "name_gradient") != null) {
                    mainHandler.post(BadgesController.INSTANCE::notifyBadgesChanged);
                }
            });
            return false;
        }

        if (value == null || !value.contains(",")) {
            return false;
        }

        Shader shader = createGradientShader(value, Math.max(width, AndroidUtilities.dp(80)));
        if (shader != null) {
            paint.setShader(shader);
            return true;
        }
        return false;
    }

    private static Shader createGradientShader(String value, float width) {
        try {
            String[] parts = value.split(",");
            int c1 = Color.parseColor(parts[0].trim());
            int c2 = Color.parseColor(parts[1].trim());
            return new LinearGradient(0, 0, width, 0, c1, c2, Shader.TileMode.CLAMP);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Создаёт цветную плашку-тег (например "OWNER|#FF007F").
     */
    public static TextView createCustomTagView(Context context, long userId) {
        String raw = ARNiManager.getEquippedValue(userId, "custom_tag");
        if (raw == null || raw.trim().isEmpty()) return null;

        String[] parts = raw.split("\\|");
        String text = parts[0].trim();
        int bgColor = 0xFF7B61FF;
        if (parts.length > 1) {
            try {
                bgColor = Color.parseColor(parts[1].trim());
            } catch (Exception ignored) {}
        }

        TextView tag = new TextView(context);
        tag.setText(text);
        tag.setTextColor(Color.WHITE);
        tag.setTextSize(11);
        int ph = AndroidUtilities.dp(7);
        int pv = AndroidUtilities.dp(2);
        tag.setPadding(ph, pv, ph, pv);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(AndroidUtilities.dp(6));
        tag.setBackground(bg);
        return tag;
    }

    private interface FileCallback {
        void onReady(File file);
    }

    private static void downloadToCache(String urlStr, String ext, FileCallback cb) {
        mediaExecutor.execute(() -> {
            try {
                File dir = new File(ApplicationLoader.getFilesDirFixed(), "arni_media");
                if (!dir.exists()) dir.mkdirs();
                File out = new File(dir, "m_" + Math.abs(urlStr.hashCode()) + ext);
                if (out.exists() && out.length() > 0) {
                    cb.onReady(out);
                    return;
                }
                HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(15000);
                try (InputStream is = conn.getInputStream(); FileOutputStream fos = new FileOutputStream(out)) {
                    byte[] buf = new byte[8192];
                    int len;
                    while ((len = is.read(buf)) != -1) fos.write(buf, 0, len);
                }
                cb.onReady(out);
            } catch (Exception e) {
                cb.onReady(null);
            }
        });
    }

    /**
     * Лёгкий слой с падающими частицами (snow / stars / hearts).
     */
    private static class ParticlesView extends View {
        private final String mode;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Random rnd = new Random();
        private final float[] px = new float[28];
        private final float[] py = new float[28];
        private final float[] speed = new float[28];
        private final float[] size = new float[28];
        private boolean inited = false;

        ParticlesView(Context context, String mode) {
            super(context);
            this.mode = mode.toLowerCase().trim();
            paint.setTextAlign(Paint.Align.CENTER);
        }

        private void initParticles(int w, int h) {
            for (int i = 0; i < px.length; i++) {
                px[i] = rnd.nextFloat() * w;
                py[i] = rnd.nextFloat() * h;
                speed[i] = AndroidUtilities.dp(0.8f) + rnd.nextFloat() * AndroidUtilities.dp(1.8f);
                size[i] = AndroidUtilities.dp(4) + rnd.nextFloat() * AndroidUtilities.dp(8);
            }
            inited = true;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w == 0 || h == 0) return;
            if (!inited) initParticles(w, h);

            for (int i = 0; i < px.length; i++) {
                py[i] += speed[i];
                if (py[i] > h + size[i]) {
                    py[i] = -size[i];
                    px[i] = rnd.nextFloat() * w;
                }
                if ("hearts".equals(mode)) {
                    paint.setColor(0xCCFF4081);
                    paint.setTextSize(size[i] * 1.6f);
                    canvas.drawText("♥", px[i], py[i], paint);
                } else if ("stars".equals(mode)) {
                    paint.setColor(0xDDFFD54F);
                    paint.setTextSize(size[i] * 1.6f);
                    canvas.drawText("✦", px[i], py[i], paint);
                } else {
                    paint.setColor(0xCCFFFFFF);
                    canvas.drawCircle(px[i], py[i], size[i] * 0.35f, paint);
                }
            }
            postInvalidateOnAnimation();
        }
    }
}
