package com.elysiumtech.hermes;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.webkit.PermissionRequest;
import android.webkit.WebSettings;
import androidx.annotation.NonNull;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.splashscreen.SplashScreen;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import com.getcapacitor.BridgeActivity;
import com.getcapacitor.BridgeWebChromeClient;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends BridgeActivity {
  private static final int MEDIA_PERMISSION_REQUEST_CODE = 1001;
  private static final int HERMES_SURFACE_COLOR = Color.parseColor("#121212");

  private PermissionRequest pendingWebPermissionRequest;

  @Override
  public void onCreate(Bundle savedInstanceState) {
    SplashScreen.installSplashScreen(this);
    registerPlugin(ScreenSharePlugin.class);
    super.onCreate(savedInstanceState);

    configureSafeAreaAndSystemBars();
    ensureRuntimeMediaPermissions();

    if (bridge != null && bridge.getWebView() != null) {
      WebSettings settings = bridge.getWebView().getSettings();
      settings.setMediaPlaybackRequiresUserGesture(false);

      bridge.getWebView().setWebChromeClient(new BridgeWebChromeClient(bridge) {
        @Override
        public void onPermissionRequest(final PermissionRequest request) {
          runOnUiThread(() -> handleWebPermissionRequest(request));
        }
      });

      handleInviteIntent(getIntent());
    }
  }

  @Override
  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    setIntent(intent);
    handleInviteIntent(intent);
  }

  private void handleInviteIntent(Intent intent) {
    if (intent == null || bridge == null || bridge.getWebView() == null) {
      return;
    }
    Uri data = intent.getData();
    if (data == null) {
      return;
    }
    String route = null;
    if ("hermes".equals(data.getScheme()) && "invite".equals(data.getHost())) {
      String path = data.getPath();
      if (path != null && path.length() > 1) {
        route = "/invite" + path;
      }
    } else if (("https".equals(data.getScheme()) || "http".equals(data.getScheme()))
        && data.getPath() != null
        && data.getPath().startsWith("/invite/")) {
      route = data.getPath();
    }

    if (route != null) {
      final String targetRoute = route;
      bridge.getWebView().postDelayed(() ->
          bridge.getWebView().evaluateJavascript(
              "window.location.assign(" + org.json.JSONObject.quote(targetRoute) + ")",
              null
          ),
          350
      );
    }
  }

  private void handleWebPermissionRequest(PermissionRequest request) {
    List<String> needed = getMissingPermissionsFor(request.getResources());
    if (needed.isEmpty()) {
      request.grant(request.getResources());
      return;
    }

    if (pendingWebPermissionRequest != null) {
      pendingWebPermissionRequest.deny();
    }
    pendingWebPermissionRequest = request;
    ActivityCompat.requestPermissions(
        this,
        needed.toArray(new String[0]),
        MEDIA_PERMISSION_REQUEST_CODE
    );
  }

  @Override
  public void onRequestPermissionsResult(
      int requestCode,
      @NonNull String[] permissions,
      @NonNull int[] grantResults
  ) {
    super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    if (requestCode == MEDIA_PERMISSION_REQUEST_CODE && pendingWebPermissionRequest != null) {
      PermissionRequest request = pendingWebPermissionRequest;
      pendingWebPermissionRequest = null;
      if (getMissingPermissionsFor(request.getResources()).isEmpty()) {
        request.grant(request.getResources());
      } else {
        request.deny();
      }
    }
  }

  private List<String> getMissingPermissionsFor(String[] resources) {
    List<String> missing = new ArrayList<>();
    for (String res : resources) {
      if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(res)
          && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
              != PackageManager.PERMISSION_GRANTED
          && !missing.contains(Manifest.permission.RECORD_AUDIO)) {
        missing.add(Manifest.permission.RECORD_AUDIO);
      }
      if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(res)
          && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
              != PackageManager.PERMISSION_GRANTED
          && !missing.contains(Manifest.permission.CAMERA)) {
        missing.add(Manifest.permission.CAMERA);
      }
    }
    return missing;
  }

  private void configureSafeAreaAndSystemBars() {
    getWindow().setStatusBarColor(HERMES_SURFACE_COLOR);
    getWindow().setNavigationBarColor(HERMES_SURFACE_COLOR);

    View decorView = getWindow().getDecorView();
    WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(getWindow(), decorView);
    if (controller != null) {
      controller.setAppearanceLightStatusBars(false);
      controller.setAppearanceLightNavigationBars(false);
    }

    View contentView = findViewById(android.R.id.content);
    if (contentView != null) {
      contentView.setBackgroundColor(HERMES_SURFACE_COLOR);
      ViewCompat.setOnApplyWindowInsetsListener(contentView, (view, windowInsets) -> {
        Insets insets = windowInsets.getInsets(
            WindowInsetsCompat.Type.systemBars()
                | WindowInsetsCompat.Type.displayCutout()
                | WindowInsetsCompat.Type.ime()
        );
        view.setPadding(insets.left, insets.top, insets.right, insets.bottom);
        return WindowInsetsCompat.CONSUMED;
      });
    }
  }

  private void ensureRuntimeMediaPermissions() {
    List<String> missing = new ArrayList<>();
    if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
        != PackageManager.PERMISSION_GRANTED) {
      missing.add(Manifest.permission.RECORD_AUDIO);
    }
    if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
        != PackageManager.PERMISSION_GRANTED) {
      missing.add(Manifest.permission.CAMERA);
    }
    if (!missing.isEmpty()) {
      ActivityCompat.requestPermissions(
          this,
          missing.toArray(new String[0]),
          MEDIA_PERMISSION_REQUEST_CODE
      );
    }
  }
}
