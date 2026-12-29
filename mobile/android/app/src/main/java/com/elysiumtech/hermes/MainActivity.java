package com.elysiumtech.hermes;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.webkit.PermissionRequest;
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

  @Override
  public void onCreate(Bundle savedInstanceState) {
    SplashScreen.installSplashScreen(this);
    registerPlugin(ScreenSharePlugin.class);
    super.onCreate(savedInstanceState);

    configureSafeAreaAndSystemBars();

    if (bridge != null && bridge.getWebView() != null) {
      bridge.getWebView().setWebChromeClient(new BridgeWebChromeClient(bridge) {
        @Override
        public void onPermissionRequest(final PermissionRequest request) {
          runOnUiThread(() -> {
            ensureRuntimeMediaPermissions();
            request.grant(request.getResources());
          });
        }
      });
    }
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
