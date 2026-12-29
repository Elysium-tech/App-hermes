package com.elysiumtech.hermes;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Base64;
import android.util.DisplayMetrics;
import androidx.activity.result.ActivityResult;
import androidx.core.content.ContextCompat;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.ByteArrayOutputStream;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;

@CapacitorPlugin(name = "ScreenShare")
public class ScreenSharePlugin extends Plugin {
  private static final int MAX_DIMENSION = 720;
  private static final long MIN_FRAME_INTERVAL_MS = 66L; // ~15 fps

  private static WeakReference<ScreenSharePlugin> activeInstance = new WeakReference<>(null);

  private MediaProjection mediaProjection;
  private VirtualDisplay virtualDisplay;
  private ImageReader imageReader;
  private HandlerThread captureThread;
  private Handler captureHandler;
  private volatile long lastFrameAtMs = 0L;
  private int captureWidth = 720;
  private int captureHeight = 1280;

  private static final int AUDIO_SAMPLE_RATE = 16000;

  private AudioRecord audioRecord;
  private Thread audioThread;
  private volatile boolean capturingAudio = false;

  private PluginCall pendingCall;
  private int pendingResultCode;
  private Intent pendingResultData;

  @Override
  public void load() {
    super.load();
    activeInstance = new WeakReference<>(this);
  }

  public static void onForegroundServiceStarted() {
    ScreenSharePlugin instance = activeInstance.get();
    if (instance != null) {
      instance.beginProjectionAfterForeground();
    }
  }

  @PluginMethod
  public void startCapture(PluginCall call) {
    MediaProjectionManager manager = (MediaProjectionManager)
        getContext().getSystemService(Context.MEDIA_PROJECTION_SERVICE);
    if (manager == null) {
      call.reject("MediaProjectionManager indisponível neste dispositivo.");
      return;
    }
    Intent intent = manager.createScreenCaptureIntent();
    startActivityForResult(call, intent, "handleScreenCaptureResult");
  }

  @PluginMethod
  public void stopCapture(PluginCall call) {
    cleanupCapture();
    call.resolve();
  }

  @ActivityCallback
  private void handleScreenCaptureResult(PluginCall call, ActivityResult result) {
    if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) {
      call.reject("Permissão de compartilhamento de tela negada.");
      return;
    }

    cleanupCapture();
    activeInstance = new WeakReference<>(this);
    pendingCall = call;
    pendingResultCode = result.getResultCode();
    pendingResultData = result.getData();

    Context context = getContext();
    Intent serviceIntent = new Intent(context, ScreenCaptureService.class);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      context.startForegroundService(serviceIntent);
    } else {
      context.startService(serviceIntent);
    }
  }

  private void beginProjectionAfterForeground() {
    PluginCall call = pendingCall;
    Intent resultData = pendingResultData;
    int resultCode = pendingResultCode;
    pendingCall = null;
    pendingResultData = null;

    if (call == null || resultData == null) {
      return;
    }

    Context context = getContext();
    MediaProjectionManager manager = (MediaProjectionManager)
        context.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
    if (manager == null) {
      cleanupCapture();
      call.reject("MediaProjectionManager indisponível.");
      return;
    }

    DisplayMetrics metrics = context.getResources().getDisplayMetrics();
    int rawWidth = Math.max(1, metrics.widthPixels);
    int rawHeight = Math.max(1, metrics.heightPixels);
    float scale = Math.min(1f, (float) MAX_DIMENSION / Math.max(rawWidth, rawHeight));
    captureWidth = Math.max(2, Math.round(rawWidth * scale) & ~1);
    captureHeight = Math.max(2, Math.round(rawHeight * scale) & ~1);
    int densityDpi = metrics.densityDpi;

    captureThread = new HandlerThread("HermesScreenCapture");
    captureThread.start();
    captureHandler = new Handler(captureThread.getLooper());

    try {
      mediaProjection = manager.getMediaProjection(resultCode, resultData);
      if (mediaProjection == null) {
        cleanupCapture();
        call.reject("Falha ao iniciar MediaProjection.");
        return;
      }

      mediaProjection.registerCallback(new MediaProjection.Callback() {
        @Override
        public void onStop() {
          cleanupCapture();
          notifyListeners("stopped", new JSObject());
        }
      }, captureHandler);

      imageReader = ImageReader.newInstance(captureWidth, captureHeight, PixelFormat.RGBA_8888, 2);
      imageReader.setOnImageAvailableListener(this::processLatestFrame, captureHandler);

      virtualDisplay = mediaProjection.createVirtualDisplay(
          "HermesScreenShare",
          captureWidth,
          captureHeight,
          densityDpi,
          DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
          imageReader.getSurface(),
          null,
          captureHandler
      );

      boolean audioStarted = startAudioCapture(mediaProjection);

      JSObject ret = new JSObject();
      ret.put("width", captureWidth);
      ret.put("height", captureHeight);
      ret.put("audio", audioStarted);
      call.resolve(ret);
    } catch (Exception ex) {
      cleanupCapture();
      call.reject("Erro ao iniciar captura de tela: " + ex.getMessage(), ex);
    }
  }

  private boolean startAudioCapture(MediaProjection projection) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
      return false;
    }
    Context context = getContext();
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
        != PackageManager.PERMISSION_GRANTED) {
      return false;
    }
    try {
      AudioPlaybackCaptureConfiguration config =
          new AudioPlaybackCaptureConfiguration.Builder(projection)
              .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
              .addMatchingUsage(AudioAttributes.USAGE_GAME)
              .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
              .build();
      AudioFormat format = new AudioFormat.Builder()
          .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
          .setSampleRate(AUDIO_SAMPLE_RATE)
          .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
          .build();
      int minBuffer = AudioRecord.getMinBufferSize(
          AUDIO_SAMPLE_RATE,
          AudioFormat.CHANNEL_IN_MONO,
          AudioFormat.ENCODING_PCM_16BIT
      );
      int chunkBytes = Math.max(minBuffer, AUDIO_SAMPLE_RATE / 5 * 2); // ~200 ms
      audioRecord = new AudioRecord.Builder()
          .setAudioFormat(format)
          .setBufferSizeInBytes(chunkBytes * 2)
          .setAudioPlaybackCaptureConfig(config)
          .build();
      if (audioRecord.getState() != AudioRecord.STATE_INITIALIZED) {
        audioRecord.release();
        audioRecord = null;
        return false;
      }
      audioRecord.startRecording();
      capturingAudio = true;
      final AudioRecord recorder = audioRecord;
      audioThread = new Thread(() -> {
        byte[] buffer = new byte[chunkBytes];
        while (capturingAudio) {
          int read = recorder.read(buffer, 0, buffer.length);
          if (read > 0) {
            JSObject payload = new JSObject();
            payload.put(
                "pcmBase64",
                Base64.encodeToString(buffer, 0, read, Base64.NO_WRAP)
            );
            payload.put("sampleRate", AUDIO_SAMPLE_RATE);
            notifyListeners("audio", payload);
          } else if (read < 0) {
            break;
          }
        }
      }, "HermesScreenAudio");
      audioThread.setDaemon(true);
      audioThread.start();
      return true;
    } catch (Exception ex) {
      capturingAudio = false;
      if (audioRecord != null) {
        try {
          audioRecord.release();
        } catch (Exception ignored) {
          // ignora
        }
        audioRecord = null;
      }
      return false;
    }
  }

  private void processLatestFrame(ImageReader reader) {
    Image image = null;
    try {
      image = reader.acquireLatestImage();
      if (image == null) {
        return;
      }
      long now = System.currentTimeMillis();
      if (now - lastFrameAtMs < MIN_FRAME_INTERVAL_MS) {
        return;
      }
      lastFrameAtMs = now;

      Image.Plane[] planes = image.getPlanes();
      if (planes.length == 0) {
        return;
      }
      ByteBuffer buffer = planes[0].getBuffer();
      buffer.rewind();
      int pixelStride = planes[0].getPixelStride();
      int rowStride = planes[0].getRowStride();
      int rowPadding = rowStride - pixelStride * captureWidth;

      Bitmap fullBitmap = Bitmap.createBitmap(
          captureWidth + Math.max(0, rowPadding / pixelStride),
          captureHeight,
          Bitmap.Config.ARGB_8888
      );
      fullBitmap.copyPixelsFromBuffer(buffer);
      Bitmap cropped = rowPadding > 0
          ? Bitmap.createBitmap(fullBitmap, 0, 0, captureWidth, captureHeight)
          : fullBitmap;
      if (cropped != fullBitmap) {
        fullBitmap.recycle();
      }

      ByteArrayOutputStream out = new ByteArrayOutputStream();
      cropped.compress(Bitmap.CompressFormat.JPEG, 68, out);
      cropped.recycle();

      String base64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
      JSObject payload = new JSObject();
      payload.put("dataUrl", "data:image/jpeg;base64," + base64);
      payload.put("width", captureWidth);
      payload.put("height", captureHeight);
      notifyListeners("frame", payload);
    } catch (Exception ignored) {
      // Ignora frame descartado durante transição/encerramento.
    } finally {
      if (image != null) {
        image.close();
      }
    }
  }

  @Override
  protected void handleOnDestroy() {
    cleanupCapture();
    super.handleOnDestroy();
  }

  private synchronized void cleanupCapture() {
    capturingAudio = false;
    if (audioRecord != null) {
      try {
        audioRecord.stop();
      } catch (Exception ignored) {
        // ignora
      }
      audioRecord.release();
      audioRecord = null;
    }
    if (audioThread != null) {
      audioThread.interrupt();
      audioThread = null;
    }
    if (virtualDisplay != null) {
      virtualDisplay.release();
      virtualDisplay = null;
    }
    if (imageReader != null) {
      imageReader.close();
      imageReader = null;
    }
    if (mediaProjection != null) {
      mediaProjection.stop();
      mediaProjection = null;
    }
    if (captureThread != null) {
      captureThread.quitSafely();
      captureThread = null;
      captureHandler = null;
    }
    Context context = getContext();
    if (context != null) {
      context.stopService(new Intent(context, ScreenCaptureService.class));
    }
  }
}
