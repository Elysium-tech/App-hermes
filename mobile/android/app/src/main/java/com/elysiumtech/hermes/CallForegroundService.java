package com.elysiumtech.hermes;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.Person;
import androidx.core.content.ContextCompat;

public class CallForegroundService extends Service {
  public static final String CHANNEL_ID = "hermes_active_call";
  public static final int NOTIFICATION_ID = 4103;

  public static final String EXTRA_CHANNEL_NAME = "channelName";
  public static final String EXTRA_GUILD_NAME = "guildName";
  public static final String EXTRA_MIC_ON = "micOn";
  public static final String EXTRA_CAM_ON = "camOn";

  public static final String ACTION_TOGGLE_MIC = "com.elysiumtech.hermes.CALL_TOGGLE_MIC";
  public static final String ACTION_TOGGLE_CAM = "com.elysiumtech.hermes.CALL_TOGGLE_CAM";
  public static final String ACTION_HANGUP = "com.elysiumtech.hermes.CALL_HANGUP";

  @Override
  public int onStartCommand(Intent intent, int flags, int startId) {
    createNotificationChannel();

    String channelName = intent != null ? intent.getStringExtra(EXTRA_CHANNEL_NAME) : null;
    String guildName = intent != null ? intent.getStringExtra(EXTRA_GUILD_NAME) : null;
    boolean micOn = intent == null || intent.getBooleanExtra(EXTRA_MIC_ON, true);
    boolean camOn = intent != null && intent.getBooleanExtra(EXTRA_CAM_ON, false);

    Notification notification = buildNotification(
        channelName != null ? channelName : "Chamada de voz",
        guildName != null ? guildName : "Hermes",
        micOn,
        camOn
    );

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK;
      if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
          == PackageManager.PERMISSION_GRANTED) {
        type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
      }
      startForeground(NOTIFICATION_ID, notification, type);
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      startForeground(
          NOTIFICATION_ID,
          notification,
          ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
      );
    } else {
      startForeground(NOTIFICATION_ID, notification);
    }

    return START_NOT_STICKY;
  }

  private Notification buildNotification(
      String channelName,
      String guildName,
      boolean micOn,
      boolean camOn
  ) {
    Intent openIntent = new Intent(this, MainActivity.class);
    openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    PendingIntent openPendingIntent = PendingIntent.getActivity(
        this,
        40,
        openIntent,
        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
    );

    PendingIntent hangupPendingIntent = actionPendingIntent(ACTION_HANGUP, 43);

    String micStatus = micOn ? "Microfone ativado" : "Microfone desativado";
    String camStatus = camOn ? " · Câmera ativa" : " · Câmera desligada";
    String title = guildName + " · #" + channelName;
    String text = micStatus + camStatus;

    Person callPerson = new Person.Builder()
        .setName(title)
        .setImportant(true)
        .build();

    return new NotificationCompat.Builder(this, CHANNEL_ID)
        .setContentTitle(title)
        .setContentText(text)
        .setSmallIcon(R.drawable.ic_launcher_monochrome)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setCategory(NotificationCompat.CATEGORY_CALL)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setContentIntent(openPendingIntent)
        .setStyle(NotificationCompat.CallStyle.forOngoingCall(callPerson, hangupPendingIntent))
        .addAction(
            micOn ? R.drawable.ic_call_mic_off : R.drawable.ic_call_mic_on,
            micOn ? "Desativar microfone" : "Ativar microfone",
            actionPendingIntent(ACTION_TOGGLE_MIC, 41)
        )
        .addAction(
            camOn ? R.drawable.ic_call_cam_off : R.drawable.ic_call_cam_on,
            camOn ? "Desl. câmera" : "Ligar câmera",
            actionPendingIntent(ACTION_TOGGLE_CAM, 42)
        )
        .build();
  }

  private PendingIntent actionPendingIntent(String action, int requestCode) {
    Intent intent = new Intent(this, CallActionReceiver.class);
    intent.setAction(action);
    return PendingIntent.getBroadcast(
        this,
        requestCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
    );
  }

  @Nullable
  @Override
  public IBinder onBind(Intent intent) {
    return null;
  }

  @Override
  public void onDestroy() {
    stopForeground(STOP_FOREGROUND_REMOVE);
    super.onDestroy();
  }

  private void createNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      NotificationChannel channel = new NotificationChannel(
          CHANNEL_ID,
          "Chamada em andamento",
          NotificationManager.IMPORTANCE_LOW
      );
      channel.setDescription("Controles de microfone, câmera e encerramento da chamada");
      NotificationManager manager = getSystemService(NotificationManager.class);
      if (manager != null) {
        manager.createNotificationChannel(channel);
      }
    }
  }
}
