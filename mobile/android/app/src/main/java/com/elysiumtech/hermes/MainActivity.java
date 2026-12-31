package com.elysiumtech.hermes;

import android.Manifest;
import android.app.PendingIntent;
import android.app.PictureInPictureParams;
import android.app.RemoteAction;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Rational;
import androidx.annotation.RequiresApi;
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
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends BridgeActivity {
  public static final String EXTRA_NOTIFICATION_ROUTE = "notification_route";
  private static final int MEDIA_PERMISSION_REQUEST_CODE = 1001;
  private static final int HERMES_SURFACE_COLOR = Color.parseColor("#121212");

  private static WeakReference<MainActivity> activeInstance = new WeakReference<>(null);
  private static volatile boolean callActive = false;
  private static volatile boolean callMicOn = true;
  private static volatile boolean callCamOn = false;
  private PermissionRequest pendingWebPermissionRequest;

  public static void updateCallPipState(boolean active, boolean micOn, boolean camOn) {
    callActive = active;
    callMicOn = micOn;
    callCamOn = camOn;
    MainActivity instance = activeInstance.get();
    if (instance != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      instance.runOnUiThread(() -> {
        instance.refreshPipParams();
        if (!active && instance.isInPictureInPictureMode()) {
          instance.moveTaskToBack(false);
        }
      });
    }
  }

  @RequiresApi(api = Build.VERSION_CODES.O)
  private List<RemoteAction> buildPipRemoteActions() {
    List<RemoteAction> actions = new ArrayList<>();
    actions.add(new RemoteAction(
        Icon.createWithResource(
            this,
            callMicOn ? R.drawable.ic_call_mic_off : R.drawable.ic_call_mic_on
        ),
        callMicOn ? "Desativar microfone" : "Ativar microfone",
        callMicOn ? "Desativar microfone" : "Ativar microfone",
        pipActionIntent(CallForegroundService.ACTION_TOGGLE_MIC, 51)
    ));
    actions.add(new RemoteAction(
        Icon.createWithResource(
            this,
            callCamOn ? R.drawable.ic_call_cam_off : R.drawable.ic_call_cam_on
        ),
        callCamOn ? "Desligar câmera" : "Ligar câmera",
        callCamOn ? "Desligar câmera" : "Ligar câmera",
        pipActionIntent(CallForegroundService.ACTION_TOGGLE_CAM, 52)
    ));
    actions.add(new RemoteAction(
        Icon.createWithResource(this, R.drawable.ic_call_end),
        "Encerrar",
        "Encerrar chamada",
        pipActionIntent(CallForegroundService.ACTION_HANGUP, 53)
    ));
    return actions;
  }

  private PendingIntent pipActionIntent(String action, int requestCode) {
    Intent intent = new Intent(this, CallActionReceiver.class);
    intent.setAction(action);
    return PendingIntent.getBroadcast(
        this,
        requestCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
    );
  }

  @RequiresApi(api = Build.VERSION_CODES.O)
  private PictureInPictureParams buildPipParams() {
    PictureInPictureParams.Builder builder = new PictureInPictureParams.Builder()
        .setAspectRatio(new Rational(3, 4))
        .setActions(buildPipRemoteActions());
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      builder.setAutoEnterEnabled(callActive);
      builder.setSeamlessResizeEnabled(true);
    }
    return builder.build();
  }

  @RequiresApi(api = Build.VERSION_CODES.O)
  private void refreshPipParams() {
    if (getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
      setPictureInPictureParams(buildPipParams());
    }
  }

  public void enterCallPipMode() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
        && getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
      enterPictureInPictureMode(buildPipParams());
    }
  }

  @Override
  protected void onUserLeaveHint() {
    super.onUserLeaveHint();
    if (callActive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      enterCallPipMode();
    }
  }

  @Override
  public void onPictureInPictureModeChanged(
      boolean isInPictureInPictureMode,
      Configuration newConfig
  ) {
    super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
    HermesNotificationsPlugin.dispatchPipModeChanged(isInPictureInPictureMode);
  }

  @Override
  public void onCreate(Bundle savedInstanceState) {
    SplashScreen.installSplashScreen(this);
    activeInstance = new WeakReference<>(this);
    registerPlugin(ScreenSharePlugin.class);
    registerPlugin(HermesNotificationsPlugin.class);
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

        @Override
        public Bitmap getDefaultVideoPoster() {
          return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        }
      });

      handleInviteIntent(getIntent());
      handleNotificationIntent(getIntent());
    }
  }

  @Override
  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    setIntent(intent);
    handleInviteIntent(intent);
    handleNotificationIntent(intent);
  }

  private void handleNotificationIntent(Intent intent) {
    if (intent == null) {
      return;
    }
    String route = intent.getStringExtra(EXTRA_NOTIFICATION_ROUTE);
    if (route == null || route.isEmpty()) {
      return;
    }
    HermesNotificationsPlugin.dispatchNotificationRoute(route);
    if (bridge != null && bridge.getWebView() != null) {
      bridge.getWebView().postDelayed(() ->
          bridge.getWebView().evaluateJavascript(
              "window.location.assign(" + org.json.JSONObject.quote(route) + ")",
              null
          ),
          300
      );
    }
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
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) {
      missing.add(Manifest.permission.POST_NOTIFICATIONS);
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
