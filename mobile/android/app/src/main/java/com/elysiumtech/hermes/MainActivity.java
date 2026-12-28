package com.elysiumtech.hermes;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.webkit.PermissionRequest;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import com.getcapacitor.BridgeActivity;
import com.getcapacitor.BridgeWebChromeClient;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends BridgeActivity {
  private static final int MEDIA_PERMISSION_REQUEST_CODE = 1001;

  @Override
  public void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);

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
