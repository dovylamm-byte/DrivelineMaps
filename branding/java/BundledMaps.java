package app.organicmaps;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetFileDescriptor;
import android.content.res.AssetManager;
import android.os.Handler;
import android.os.Looper;
import android.widget.TextView;

import app.organicmaps.sdk.settings.StoragePathManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Driveline Maps: maps that ship inside the APK ("preloaded" build).
 *
 * World and WorldCoasts sit at the top of the APK's assets and the engine reads them straight from the APK.
 * The region maps sit in assets/DrivelineMaps/<version>/ and are copied once, on the very first start,
 * into the maps folder the engine is about to use, before the engine starts. So the app opens with
 * the maps ready, no USB stick and no restart needed.
 */
public final class BundledMaps
{
  private static final String DIR = "DrivelineMaps";
  private static final String PREFS = "driveline_bundled_maps";
  private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
  private static volatile boolean sFailedThisRun;
  // the newest screen waiting for the copy (the splash can be recreated while it runs)
  private static volatile Activity sWaiting;
  private static volatile TextView sStatus;
  private static volatile Runnable sThen;

  private BundledMaps() {}

  private static String doneKey(Context c)
  {
    try
    {
      return "done_" + c.getPackageManager().getPackageInfo(c.getPackageName(), 0).lastUpdateTime;
    }
    catch (Exception e)
    {
      return "done_0";
    }
  }

  /** True when this APK carries maps that haven't been copied out yet (cheap after the first time). */
  public static boolean needsExtract(Context c)
  {
    if (sFailedThisRun)
      return false;
    SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    if (p.getBoolean(doneKey(c), false))
      return false;
    try
    {
      String[] versions = c.getAssets().list(DIR);
      if (versions != null)
        for (String v : versions)
          if (v.matches("\\d{6}"))
            return true;
    }
    catch (Exception ignored) {}
    p.edit().putBoolean(doneKey(c), true).apply();   // plain build without maps
    return false;
  }

  /**
   * Copies the maps on a background thread, showing progress in {@code status}, then runs {@code then}
   * on the UI thread. If a copy is already running (screen rotated etc.) it just waits for it.
   */
  public static void extractAsync(Activity activity, TextView status, Runnable then)
  {
    final Context app = activity.getApplicationContext();
    final Handler ui = new Handler(Looper.getMainLooper());
    sWaiting = activity;
    sStatus = status;
    sThen = then;
    if (!RUNNING.compareAndSet(false, true))
      return;   // already copying: the running copy will call the newest screen when done
    new Thread(() -> {
      try
      {
        extract(app, (pct) -> ui.post(() -> {
          TextView t = sStatus;
          if (t != null)
            t.setText(app.getString(R.string.branding_setup_maps, pct));
        }));
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(doneKey(app), true).apply();
      }
      catch (Throwable e)
      {
        // Try again next start; this time the app still opens (USB import still works).
        sFailedThisRun = true;
        android.util.Log.e("DrivelineMaps", "Copying bundled maps failed", e);
      }
      finally
      {
        RUNNING.set(false);
        ui.post(() -> {
          Activity a = sWaiting;
          Runnable r = sThen;
          sWaiting = null;
          sStatus = null;
          sThen = null;
          if (a != null && r != null && !a.isFinishing() && !a.isDestroyed())
            r.run();
        });
      }
    }, "bundled-maps").start();
  }

  private interface Progress { void at(int percent); }

  private static void extract(Context c, Progress progress) throws Exception
  {
    AssetManager am = c.getAssets();
    // the same folder the engine will pick when it starts
    String writable = StoragePathManager.findMapsStorage(c);
    List<String> paths = new ArrayList<>();
    List<Long> sizes = new ArrayList<>();
    long total = 0;
    String[] versions = am.list(DIR);
    if (versions == null)
      return;
    for (String v : versions)
    {
      if (!v.matches("\\d{6}"))
        continue;
      String[] files = am.list(DIR + "/" + v);
      if (files == null)
        continue;
      for (String f : files)
      {
        if (!f.endsWith(".mwm"))
          continue;
        String path = DIR + "/" + v + "/" + f;
        long size = 1;
        try (AssetFileDescriptor fd = am.openFd(path)) { size = fd.getLength(); }
        catch (Exception ignored) {}   // compressed asset: size unknown, progress is approximate
        paths.add(path);
        sizes.add(size);
        total += Math.max(1, size);
      }
    }
    long copied = 0;
    byte[] buf = new byte[1 << 20];
    int lastPct = -1;
    for (int i = 0; i < paths.size(); i++)
    {
      String path = paths.get(i);
      String[] parts = path.split("/");
      File dir = new File(writable, parts[1]);
      if (!dir.isDirectory() && !dir.mkdirs())
        throw new Exception("Can't create " + dir);
      File out = new File(dir, parts[2]);
      long size = sizes.get(i);
      if (out.exists() && (size <= 1 || out.length() == size))
      {
        copied += Math.max(1, size);
        continue;
      }
      File tmp = new File(dir, parts[2] + ".importing");
      try (InputStream in = am.open(path, AssetManager.ACCESS_STREAMING); OutputStream os = new FileOutputStream(tmp))
      {
        int n;
        while ((n = in.read(buf)) > 0)
        {
          os.write(buf, 0, n);
          copied += n;
          int pct = (int) Math.min(99, copied * 100 / Math.max(1, total));
          if (pct != lastPct)
          {
            lastPct = pct;
            progress.at(pct);
          }
        }
      }
      if (out.exists())
        out.delete();
      if (!tmp.renameTo(out))
        throw new Exception("Can't save " + out);
    }
    progress.at(100);
  }
}
