package com.harbi.tv;

import android.annotation.SuppressLint;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.JsResult;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.PlayerView;
import com.harbi.tv.network.LibraryManager;
import java.util.HashMap;
import java.util.Map;

public class PlayerActivity extends AppCompatActivity {

    private ExoPlayer player;
    private PlayerView playerView;
    private WebView webView;
    private TextView txtPlayerStatus;
    private LibraryManager libraryManager;
    private String streamUrl;
    private String streamReferer;
    private String streamUa;
    private String playbackKey;
    private boolean isWebEmbed = false;
    private final Handler progressHandler = new Handler(Looper.getMainLooper());
    private final Runnable progressSaver = new Runnable() {
        @Override
        public void run() {
            saveCurrentProgress();
            if (player != null) progressHandler.postDelayed(this, 10000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_player);

        playerView = findViewById(R.id.player_view);
        txtPlayerStatus = findViewById(R.id.txt_player_status);
        libraryManager = new LibraryManager(this);

        streamUrl = getIntent().getStringExtra("stream_url");
        streamReferer = getIntent().getStringExtra("stream_referer");
        streamUa = getIntent().getStringExtra("stream_ua");
        playbackKey = getIntent().getStringExtra("playback_key");
        if (playbackKey == null) playbackKey = "default";

        if (streamUrl == null || streamUrl.isEmpty()) {
            finish();
            return;
        }

        if (streamUrl.contains("/embed/")) {
            Toast.makeText(this, "تم تجاهل مشغل الويب لأنه قد يعرض إعلانات. اختر سيرفراً مباشراً.",
                    Toast.LENGTH_LONG).show();
            finish();
            return;
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupWebEmbedPlayer() {
        playerView.setVisibility(View.GONE);
        txtPlayerStatus.setVisibility(View.VISIBLE);
        txtPlayerStatus.setText("جاري تحميل مشغل السيرفر السحابي...");

        webView = new WebView(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        );
        ViewGroup root = (ViewGroup) playerView.getParent();
        root.addView(webView, 0, lp);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setUserAgentString("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/122.0.0.0 Safari/537.36");

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
                // بعض المشغلات تعرض الإعلان كنافذة JavaScript مزيفة فوق الفيديو.
                result.cancel();
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
                result.cancel();
                return true;
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog,
                                          boolean isUserGesture, android.os.Message resultMsg) {
                // منع فتح نوافذ إعلانية جديدة خارج المشغل.
                return false;
            }
        });
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return shouldBlockExternalNavigation(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return shouldBlockExternalNavigation(Uri.parse(url));
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                view.evaluateJavascript(
                        "(function(){" +
                        "window.open=function(){return null;};" +
                        "window.alert=function(){};" +
                        "window.confirm=function(){return false;};" +
                        "var s=document.createElement('style');" +
                        "s.innerHTML='[id*=\\\"ad\\\"],[class*=\\\"ad-\\\"],[class*=\\\"popup\\\"],[class*=\\\"popunder\\\"],[class*=\\\"advert\\\"]{display:none!important;visibility:hidden!important;}';" +
                        "document.head.appendChild(s);" +
                        "})();", null);
                txtPlayerStatus.setVisibility(View.GONE);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request.isForMainFrame()) {
                    txtPlayerStatus.setVisibility(View.VISIBLE);
                    txtPlayerStatus.setText("تعذر فتح مشغل الويب. جرّب سيرفراً آخر أو تحقق من الإنترنت.");
                }
            }
        });

        webView.loadUrl(streamUrl);
    }

    private boolean shouldBlockExternalNavigation(Uri uri) {
        if (uri == null) return true;
        String scheme = uri.getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            return true;
        }

        String host = uri.getHost();
        if (host == null) return true;
        host = host.toLowerCase();

        // السماح فقط بنطاقات المشغل ومزودي الفيديو، ومنع Google والإعلانات الخارجية.
        return !(host.contains("vidsrc")
                || host.contains("cloudnestra")
                || host.contains("vidplay")
                || host.contains("embed")
                || host.contains("filemoon")
                || host.contains("stream"));
    }

    @OptIn(markerClass = UnstableApi.class)
    private void initializePlayer() {
        if (isWebEmbed || player != null) return;

        txtPlayerStatus.setVisibility(View.VISIBLE);
        txtPlayerStatus.setText("جاري الاتصال بالسيرفر وتشغيل الفيديو...");

        String ua = (streamUa != null && !streamUa.isEmpty())
                ? streamUa
                : "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/122.0.0.0 Safari/537.36";

        Map<String, String> headers = new HashMap<>();
        if (streamReferer != null && !streamReferer.isEmpty()) {
            headers.put("Referer", streamReferer);
        }

        DefaultHttpDataSource.Factory httpDataSourceFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent(ua)
                .setDefaultRequestProperties(headers)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(15000);

        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(httpDataSourceFactory))
                .build();

        playerView.setPlayer(player);

        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (playbackState == Player.STATE_READY) {
                    txtPlayerStatus.setVisibility(View.GONE);
                } else if (playbackState == Player.STATE_BUFFERING) {
                    txtPlayerStatus.setVisibility(View.VISIBLE);
                    txtPlayerStatus.setText("جاري التحميل...");
                }
            }

            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                txtPlayerStatus.setVisibility(View.VISIBLE);
                txtPlayerStatus.setText("تعذر تشغيل هذا السيرفر، جرب سيرفراً آخر من القائمة.\n("
                        + error.getErrorCodeName() + ")");
            }
        });

        MediaItem mediaItem = MediaItem.fromUri(Uri.parse(streamUrl));
        player.setMediaItem(mediaItem);

        long savedPos = libraryManager.getPlaybackPosition(playbackKey);
        if (savedPos > 0) {
            player.seekTo(savedPos);
            txtPlayerStatus.setText("استكمال المشاهدة من " + formatPosition(savedPos));
        }

        player.prepare();
        player.play();
        progressHandler.removeCallbacks(progressSaver);
        progressHandler.postDelayed(progressSaver, 10000);
    }

    private void saveCurrentProgress() {
        if (player == null || playbackKey == null) return;
        long position = player.getCurrentPosition();
        if (position > 5000) {
            libraryManager.savePlaybackPosition(playbackKey, position);
        }
    }

    private String formatPosition(long positionMs) {
        long totalSeconds = positionMs / 1000;
        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;
        return String.format("%02d:%02d", minutes, seconds);
    }

    private void releasePlayer() {
        if (player != null) {
            progressHandler.removeCallbacks(progressSaver);
            saveCurrentProgress();
            long pos = player.getCurrentPosition();
            long dur = player.getDuration();
            if (dur > 0 && pos >= dur - 30000) {
                libraryManager.savePlaybackPosition(playbackKey, 0L);
            } else {
                libraryManager.savePlaybackPosition(playbackKey, pos);
            }
            player.release();
            player = null;
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        initializePlayer();
    }

    @Override
    protected void onStop() {
        super.onStop();
        releasePlayer();
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (player != null && event.getAction() == KeyEvent.ACTION_DOWN && !playerView.isControllerFullyVisible()) {
            int keyCode = event.getKeyCode();
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                player.seekTo(player.getCurrentPosition() + 15000);
                return true;
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                player.seekTo(Math.max(0, player.getCurrentPosition() - 15000));
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }
}
