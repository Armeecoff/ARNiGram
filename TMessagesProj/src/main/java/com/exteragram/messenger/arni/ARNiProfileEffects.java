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
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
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
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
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

    private static final int[] RAINBOW_COLORS = {
            0xFFFF3B30, 0xFFFF9500, 0xFFFFCC00, 0xFF34C759, 0xFF007AFF, 0xFFAF52DE
    };

    /**
     * Контейнер для шапки профиля: фото-баннер / видео-баннер + частицы + тег.
     */
    public static class BannerOverlayView extends FrameLayout {
        private ImageView photoView;
        private TextureView videoView;
        private MediaPlayer mediaPlayer;
        private Surface videoSurface;
        private ParticlesView particlesView;
        private long boundUserId = 0;

        public BannerOverlayView(Context context) {
            super(context);
            setClickable(false);
            setFocusable(false);
        }

        public void bindUser(long userId) {
            if (userId == 0) return;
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

            boolean hasBanner = false;
            if (videoUrl != null && !videoUrl.isEmpty()) {
                setupVideoBanner(videoUrl);
                hasBanner = true;
            } else if (photoUrl != null && !photoUrl.isEmpty()) {
                setupPhotoBanner(photoUrl);
                hasBanner = true;
            }

            if (hasBanner) {
                View scrim = new View(getContext());
                scrim.setBackgroundColor(0x44000000);
                addView(scrim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            }

            if (particles != null && !particles.isEmpty()) {
                particlesView = new ParticlesView(getContext(), particles);
                addView(particlesView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            }

            // Отображение тега в нижней части шапки профиля
            TextView tagView = createCustomTagView(getContext(), userId);
            if (tagView != null) {
                LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                lp.gravity = Gravity.BOTTOM | Gravity.START;
                lp.leftMargin = AndroidUtilities.dp(16);
                lp.bottomMargin = AndroidUtilities.dp(10);
                addView(tagView, lp);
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
                } else {
                    file.delete();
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
            videoSurface = surface;
            try (FileInputStream fis = new FileInputStream(videoFile)) {
                mediaPlayer = new MediaPlayer();
                mediaPlayer.setDataSource(fis.getFD());
                mediaPlayer.setSurface(videoSurface);
                mediaPlayer.setLooping(true);
                mediaPlayer.setVolume(0f, 0f);
                mediaPlayer.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING);
                mediaPlayer.setOnErrorListener((mp, what, extra) -> {
                    videoFile.delete();
                    return true;
                });
                mediaPlayer.setOnPreparedListener(MediaPlayer::start);
                mediaPlayer.prepareAsync();
            } catch (Exception ignored) {
                videoFile.delete();
            }
        }

        public void releaseVideo() {
            if (mediaPlayer != null) {
                try {
                    mediaPlayer.stop();
                    mediaPlayer.release();
                } catch (Exception ignored) {}
                mediaPlayer = null;
            }
            if (videoSurface != null) {
                try {
                    videoSurface.release();
                } catch (Exception ignored) {}
                videoSurface = null;
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            releaseVideo();
        }
    }

    /**
     * Универсальный градиент для SimpleTextView (профиль, настройки, шапка чата/канала).
     * Поддерживает 2+ цветов (#FF0000,#00FF00,#0000FF) и "rainbow".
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

        if (!isValidGradient(value)) {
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
     * Универсальный градиент для Paint (список чатов DialogCell, имена в сообщениях).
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

        if (!isValidGradient(value)) {
            return false;
        }

        Shader shader = createGradientShader(value, Math.max(width, AndroidUtilities.dp(80)));
        if (shader != null) {
            paint.setShader(shader);
            return true;
        }
        return false;
    }

    private static boolean isValidGradient(String value) {
        if (value == null) return false;
        String v = value.trim();
        return v.equalsIgnoreCase("rainbow") || v.contains(",");
    }

    private static Shader createGradientShader(String value, float width) {
        try {
            String trimmed = value.trim();
            if (trimmed.equalsIgnoreCase("rainbow")) {
                return new LinearGradient(0, 0, width, 0, RAINBOW_COLORS, null, Shader.TileMode.CLAMP);
            }
            String[] parts = trimmed.split(",");
            ArrayList<Integer> list = new ArrayList<>();
            for (String p : parts) {
                String c = p.trim();
                if (!c.isEmpty()) {
                    list.add(Color.parseColor(c));
                }
            }
            if (list.size() < 2) return null;
            int[] colors = new int[list.size()];
            for (int i = 0; i < list.size(); i++) {
                colors[i] = list.get(i);
            }
            return new LinearGradient(0, 0, width, 0, colors, null, Shader.TileMode.CLAMP);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Применяет цветную рамку (avatar_frame) к View аватарки.
     */
    public static void applyAvatarFrame(View avatarContainer, long userId) {
        if (avatarContainer == null || userId == 0) return;
        String raw = ARNiManager.getEquippedValue(userId, "avatar_frame");
        if (raw == null || raw.trim().isEmpty()) {
            avatarContainer.setForeground(null);
            return;
        }
        try {
            int color = raw.trim().equalsIgnoreCase("rainbow") ? 0xFFFF007F : Color.parseColor(raw.trim());
            GradientDrawable border = new GradientDrawable();
            border.setShape(GradientDrawable.OVAL);
            border.setColor(Color.TRANSPARENT);
            border.setStroke(AndroidUtilities.dp(3), color);
            avatarContainer.setForeground(border);
        } catch (Exception ignored) {}
    }

    /**
     * Создаёт цветную плашку-тег (например "OWNER|#FF007F").
     */
    public static TextView createCustomTagView(Context context, long userId) {
        String raw = ARNiManager.getEquippedValue(userId, "custom_tag");
        if (raw == null || raw.trim().isEmpty()) return null;

        String[] parts = raw.split("\\|");
        String text = parts[0].trim();
        if (text.isEmpty()) return null;

        int bgColor = 0xFF7B61FF;
        if (parts.length > 1) {
            try {
                bgColor = Color.parseColor(parts[1].trim());
            } catch (Exception ignored) {}
        }

        TextView tag = new TextView(context);
        tag.setText(text);
        tag.setTextColor(Color.WHITE);
        tag.setTypeface(Typeface.DEFAULT_BOLD);
        tag.setTextSize(11);
        int ph = AndroidUtilities.dp(8);
        int pv = AndroidUtilities.dp(3);
        tag.setPadding(ph, pv, ph, pv);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(AndroidUtilities.dp(8));
        bg.setStroke(AndroidUtilities.dp(1), 0x44FFFFFF);
        tag.setBackground(bg);
        return tag;
    }

    private interface FileCallback {
        void onReady(File file);
    }

    private static void downloadToCache(String urlStr, String ext, FileCallback cb) {
        mediaExecutor.execute(() -> {
            File tmp = null;
            try {
                File dir = new File(ApplicationLoader.getFilesDirFixed(), "arni_media");
                if (!dir.exists()) dir.mkdirs();
                File out = new File(dir, "m_" + Math.abs(urlStr.hashCode()) + ext);
                if (out.exists() && out.length() > 100) {
                    cb.onReady(out);
                    return;
                }

                HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android 14; Mobile) ARNiGram/1.0");
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(60000);

                int code = conn.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    cb.onReady(null);
                    return;
                }

                tmp = new File(dir, "tmp_" + Math.abs(urlStr.hashCode()) + ext);
                try (InputStream is = conn.getInputStream(); FileOutputStream fos = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[8192];
                    int len;
                    while ((len = is.read(buf)) != -1) {
                        fos.write(buf, 0, len);
                    }
                }

                if (tmp.length() > 100 && tmp.renameTo(out)) {
                    cb.onReady(out);
                } else {
                    tmp.delete();
                    cb.onReady(null);
                }
            } catch (Exception e) {
                if (tmp != null) tmp.delete();
                cb.onReady(null);
            }
        });
    }

    /**
     * Слой частиц: snow, stars, hearts, sakura, fire, rain, matrix, sparkles.
     */
    private static class ParticlesView extends View {
        private final String mode;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Random rnd = new Random();
        private final float[] px = new float[32];
        private final float[] py = new float[32];
        private final float[] speed = new float[32];
        private final float[] size = new float[32];
        private final float[] phase = new float[32];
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
                speed[i] = AndroidUtilities.dp(0.9f) + rnd.nextFloat() * AndroidUtilities.dp(2.0f);
                size[i] = AndroidUtilities.dp(4) + rnd.nextFloat() * AndroidUtilities.dp(8);
                phase[i] = rnd.nextFloat() * 6.28f;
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

            boolean isFire = "fire".equals(mode);
            boolean isRain = "rain".equals(mode);

            for (int i = 0; i < px.length; i++) {
                if (isFire) {
                    py[i] -= speed[i] * 1.1f;
                    px[i] += (float) Math.sin(py[i] * 0.04f + phase[i]) * 0.8f;
                    if (py[i] < -size[i]) {
                        py[i] = h + size[i];
                        px[i] = rnd.nextFloat() * w;
                    }
                } else {
                    py[i] += isRain ? speed[i] * 3.2f : speed[i];
                    if ("sakura".equals(mode)) {
                        px[i] += (float) Math.sin(py[i] * 0.03f + phase[i]) * 1.2f;
                    }
                    if (py[i] > h + size[i]) {
                        py[i] = -size[i];
                        px[i] = rnd.nextFloat() * w;
                    }
                }

                switch (mode) {
                    case "hearts":
                        paint.setColor(0xCCFF4081);
                        paint.setTextSize(size[i] * 1.6f);
                        canvas.drawText("♥", px[i], py[i], paint);
                        break;
                    case "stars":
                        paint.setColor(0xDDFFD54F);
                        paint.setTextSize(size[i] * 1.6f);
                        canvas.drawText("✦", px[i], py[i], paint);
                        break;
                    case "sakura":
                        paint.setColor(0xDDFFB7C5);
                        paint.setTextSize(size[i] * 1.7f);
                        canvas.drawText("❀", px[i], py[i], paint);
                        break;
                    case "fire":
                        paint.setColor(i % 2 == 0 ? 0xDDFF6D00 : 0xDDFF3D00);
                        canvas.drawCircle(px[i], py[i], size[i] * 0.32f, paint);
                        break;
                    case "rain":
                        paint.setColor(0x9980D8FF);
                        paint.setStrokeWidth(AndroidUtilities.dp(1.2f));
                        canvas.drawLine(px[i], py[i], px[i] - AndroidUtilities.dp(2), py[i] + size[i] * 1.8f, paint);
                        break;
                    case "matrix":
                        paint.setColor(0xCC00E676);
                        paint.setTextSize(size[i] * 1.5f);
                        canvas.drawText((i % 2 == 0) ? "1" : "0", px[i], py[i], paint);
                        break;
                    case "sparkles":
                        paint.setColor(0xEEFFFFFF);
                        paint.setTextSize(size[i] * 1.5f);
                        canvas.drawText("✧", px[i], py[i], paint);
                        break;
                    default: // snow
                        paint.setColor(0xCCFFFFFF);
                        canvas.drawCircle(px[i], py[i], size[i] * 0.35f, paint);
                        break;
                }
            }
            postInvalidateOnAnimation();
        }
    }
}
