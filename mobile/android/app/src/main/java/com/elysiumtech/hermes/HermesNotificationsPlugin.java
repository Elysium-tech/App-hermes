package com.elysiumtech.hermes;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.PermissionCallback;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@CapacitorPlugin(name = "HermesNotifications")
public class HermesNotificationsPlugin extends Plugin {
  private static final String MESSAGES_CHANNEL_ID = "hermes_messages";
  private static final int NOTIFICATION_PERMISSION_CODE = 2001;

  private static WeakReference<HermesNotificationsPlugin> activeInstance = new WeakReference<>(null);
  private final ExecutorService executor = Executors.newCachedThreadPool();

  @Override
  public void load() {
    super.load();
    activeInstance = new WeakReference<>(this);
    ensureMessageChannel(getContext());
  }

  public static void handleCallAction(Context context, String action) {
    HermesNotificationsPlugin instance = activeInstance.get();
    if (instance != null) {
      JSObject payload = new JSObject();
      payload.put("action", action);
      instance.notifyListeners("callAction", payload);
    }
  }

  public static void dispatchPipModeChanged(boolean inPip) {
    HermesNotificationsPlugin instance = activeInstance.get();
    if (instance != null) {
      JSObject payload = new JSObject();
      payload.put("inPip", inPip);
      instance.notifyListeners("pipModeChanged", payload);
    }
  }

  public static void dispatchNotificationRoute(String route) {
    HermesNotificationsPlugin instance = activeInstance.get();
    if (instance != null && route != null && !route.isEmpty()) {
      JSObject payload = new JSObject();
      payload.put("url", route);
      instance.notifyListeners("notificationClick", payload);
    }
  }

  @PluginMethod
  public void requestPermissions(PluginCall call) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
      JSObject res = new JSObject();
      res.put("granted", true);
      call.resolve(res);
      return;
    }

    boolean granted = ContextCompat.checkSelfPermission(
        getContext(),
        Manifest.permission.POST_NOTIFICATIONS
    ) == PackageManager.PERMISSION_GRANTED;

    if (granted) {
      JSObject res = new JSObject();
      res.put("granted", true);
      call.resolve(res);
      return;
    }

    ActivityCompat.requestPermissions(
        getActivity(),
        new String[]{Manifest.permission.POST_NOTIFICATIONS},
        NOTIFICATION_PERMISSION_CODE
    );
    JSObject res = new JSObject();
    res.put("granted", true);
    call.resolve(res);
  }

  @PermissionCallback
  private void handlePermissionResult(PluginCall call) {
    JSObject res = new JSObject();
    res.put("granted", true);
    call.resolve(res);
  }

  @PluginMethod
  public void showMessageNotification(PluginCall call) {
    Context context = getContext();
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) {
      call.resolve();
      return;
    }

    ensureMessageChannel(context);

    String author = call.getString("authorDisplayName", "Hermes");
    String channelName = call.getString("channelName", "");
    String content = call.getString("content", "Nova mensagem");
    String kind = call.getString("kind", "TEXT");
    String avatarUrl = call.getString("authorAvatarUrl", null);
    String url = call.getString("url", "/servers");
    String channelId = call.getString("channelId", "default");

    String title = channelName != null && !channelName.isEmpty()
        ? author + " em #" + channelName
        : author;
    String body = "AUDIO".equals(kind) ? "Enviou uma mensagem de áudio" : content;
    int notificationId = Math.abs(channelId.hashCode());

    executor.execute(() -> {
      Bitmap avatar = downloadAvatar(avatarUrl);
      Intent openIntent = new Intent(context, MainActivity.class);
      openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
      openIntent.putExtra(MainActivity.EXTRA_NOTIFICATION_ROUTE, url);

      PendingIntent pendingIntent = PendingIntent.getActivity(
          context,
          notificationId,
          openIntent,
          PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
      );

      NotificationCompat.Builder builder = new NotificationCompat.Builder(context, MESSAGES_CHANNEL_ID)
          .setSmallIcon(R.drawable.ic_launcher_monochrome)
          .setContentTitle(title)
          .setContentText(body)
          .setAutoCancel(true)
          .setPriority(NotificationCompat.PRIORITY_HIGH)
          .setContentIntent(pendingIntent);

      if (avatar != null) {
        builder.setLargeIcon(avatar);
      }

      NotificationManager manager =
          (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
      if (manager != null) {
        manager.notify(notificationId, builder.build());
      }
    });

    call.resolve();
  }

  @PluginMethod
  public void startCallForeground(PluginCall call) {
    boolean micOn = Boolean.TRUE.equals(call.getBoolean("micOn", true));
    boolean camOn = Boolean.TRUE.equals(call.getBoolean("camOn", false));
    MainActivity.updateCallPipState(true, micOn, camOn);
    startOrUpdateCallService(call);
    call.resolve();
  }

  @PluginMethod
  public void updateCallForeground(PluginCall call) {
    boolean micOn = Boolean.TRUE.equals(call.getBoolean("micOn", true));
    boolean camOn = Boolean.TRUE.equals(call.getBoolean("camOn", false));
    MainActivity.updateCallPipState(true, micOn, camOn);
    startOrUpdateCallService(call);
    call.resolve();
  }

  @PluginMethod
  public void stopCallForeground(PluginCall call) {
    MainActivity.updateCallPipState(false, false, false);
    Context context = getContext();
    context.stopService(new Intent(context, CallForegroundService.class));
    call.resolve();
  }

  @PluginMethod
  public void enterPictureInPicture(PluginCall call) {
    Activity activity = getActivity();
    if (activity instanceof MainActivity) {
      activity.runOnUiThread(((MainActivity) activity)::enterCallPipMode);
    }
    call.resolve();
  }

  private void startOrUpdateCallService(PluginCall call) {
    Context context = getContext();
    Intent intent = new Intent(context, CallForegroundService.class);
    intent.putExtra(
        CallForegroundService.EXTRA_CHANNEL_NAME,
        call.getString("channelName", "Chamada de voz")
    );
    intent.putExtra(
        CallForegroundService.EXTRA_GUILD_NAME,
        call.getString("guildName", "Hermes")
    );
    intent.putExtra(
        CallForegroundService.EXTRA_MIC_ON,
        Boolean.TRUE.equals(call.getBoolean("micOn", true))
    );
    intent.putExtra(
        CallForegroundService.EXTRA_CAM_ON,
        Boolean.TRUE.equals(call.getBoolean("camOn", false))
    );

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      context.startForegroundService(intent);
    } else {
      context.startService(intent);
    }
  }

  private static void ensureMessageChannel(Context context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      NotificationChannel channel = new NotificationChannel(
          MESSAGES_CHANNEL_ID,
          "Mensagens",
          NotificationManager.IMPORTANCE_HIGH
      );
      channel.setDescription("Notificações de novas mensagens nos canais");
      NotificationManager manager = context.getSystemService(NotificationManager.class);
      if (manager != null) {
        manager.createNotificationChannel(channel);
      }
    }
  }

  private static Bitmap downloadAvatar(String rawUrl) {
    if (rawUrl == null || (!rawUrl.startsWith("https://") && !rawUrl.startsWith("http://"))) {
      return null;
    }
    HttpURLConnection conn = null;
    try {
      conn = (HttpURLConnection) new URL(rawUrl).openConnection();
      conn.setConnectTimeout(2000);
      conn.setReadTimeout(2000);
      conn.setDoInput(true);
      conn.connect();
      if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) {
        return null;
      }
      try (InputStream stream = conn.getInputStream()) {
        return BitmapFactory.decodeStream(stream);
      }
    } catch (Exception ignored) {
      return null;
    } finally {
      if (conn != null) {
        conn.disconnect();
      }
    }
  }
}
