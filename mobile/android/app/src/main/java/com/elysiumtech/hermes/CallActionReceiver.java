package com.elysiumtech.hermes;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class CallActionReceiver extends BroadcastReceiver {
  @Override
  public void onReceive(Context context, Intent intent) {
    if (intent == null || intent.getAction() == null) {
      return;
    }

    switch (intent.getAction()) {
      case CallForegroundService.ACTION_TOGGLE_MIC:
        HermesNotificationsPlugin.handleCallAction(context, "toggle_mic");
        break;
      case CallForegroundService.ACTION_TOGGLE_CAM:
        HermesNotificationsPlugin.handleCallAction(context, "toggle_cam");
        break;
      case CallForegroundService.ACTION_HANGUP:
        HermesNotificationsPlugin.handleCallAction(context, "hangup");
        break;
      default:
        break;
    }
  }
}
