package app.organicmaps;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.documentfile.provider.DocumentFile;

import app.organicmaps.sdk.Framework;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Driveline Maps: imports offline maps (.mwm files) from a USB stick or SD card.
 *
 * The installer copies the "DrivelineMaps" folder (made by the GitHub build) to a USB stick. This screen
 * finds it by itself on any mounted drive. Many head units have no working system folder picker, so the
 * picker is only a fallback. When done the app restarts so the map engine picks up the new maps.
 */
public class UsbMapImportActivity extends Activity
{
  private static final int PICK = 41;
  private static final int PERM = 42;
  private static final String PACK = "DrivelineMaps";

  private TextView mText;
  private ProgressBar mBar;
  private Button mMain;
  private Button mPicker;
  private final Handler mUi = new Handler(Looper.getMainLooper());
  private boolean mBusy;
  private boolean mDone;

  @Override
  protected void onCreate(Bundle savedInstanceState)
  {
    super.onCreate(savedInstanceState);
    final int pad = (int) (24 * getResources().getDisplayMetrics().density);
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setGravity(Gravity.CENTER);
    root.setPadding(pad, pad, pad, pad);
    mText = new TextView(this);
    mText.setTextSize(20);
    mText.setGravity(Gravity.CENTER);
    mBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
    mBar.setMax(1000);
    mBar.setVisibility(View.GONE);
    mMain = new Button(this);
    mPicker = new Button(this);
    mPicker.setText(R.string.branding_import_pick);
    mPicker.setOnClickListener(v -> pick());
    root.addView(mText, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    barLp.topMargin = pad;
    root.addView(mBar, barLp);
    LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    btnLp.topMargin = pad;
    root.addView(mMain, btnLp);
    LinearLayout.LayoutParams pickLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    pickLp.topMargin = pad / 2;
    root.addView(mPicker, pickLp);
    setContentView(root);
  }

  @Override
  protected void onResume()
  {
    super.onResume();
    if (!mBusy && !mDone)
      refresh();   // also runs again after coming back from the "All files access" settings page
  }

  // ------------------------------------------------------------------ permission + finding the stick

  private boolean hasFileAccess()
  {
    if (Build.VERSION.SDK_INT >= 30)
      return Environment.isExternalStorageManager();
    if (Build.VERSION.SDK_INT >= 23)
      return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    return true;
  }

  private void askFileAccess()
  {
    try
    {
      if (Build.VERSION.SDK_INT >= 30)
      {
        try
        {
          startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                   Uri.parse("package:" + getPackageName())));
        }
        catch (Exception e)
        {
          startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
        }
      }
      else if (Build.VERSION.SDK_INT >= 23)
        requestPermissions(new String[] {Manifest.permission.READ_EXTERNAL_STORAGE}, PERM);
    }
    catch (Exception e)
    {
      mText.setText(getString(R.string.branding_import_failed, String.valueOf(e.getMessage())));
    }
  }

  @Override
  public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults)
  {
    super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    refresh();
  }

  private void refresh()
  {
    mBar.setVisibility(View.GONE);
    mMain.setEnabled(true);
    if (!hasFileAccess())
    {
      mText.setText(R.string.branding_import_need_access);
      mMain.setText(R.string.branding_import_allow);
      mMain.setOnClickListener(v -> askFileAccess());
      return;
    }
    final File pack = findPack();
    if (pack == null)
    {
      mText.setText(R.string.branding_import_intro);
      mMain.setText(R.string.branding_import_search_again);
      mMain.setOnClickListener(v -> refresh());
      return;
    }
    mText.setText(getString(R.string.branding_import_found, pack.getAbsolutePath()));
    mMain.setText(R.string.branding_import_start);
    mMain.setOnClickListener(v -> startImport(() -> collectFromFiles(pack)));
  }

  /** Looks for a DrivelineMaps folder at the top of every drive the system can see. */
  private File findPack()
  {
    Set<File> roots = new LinkedHashSet<>();
    // removable volumes as the app sees them: /storage/XXXX-XXXX/Android/data/<pkg>/files -> /storage/XXXX-XXXX
    try
    {
      for (File f : getExternalFilesDirs(null))
      {
        if (f == null)
          continue;
        String p = f.getAbsolutePath();
        int i = p.indexOf("/Android/");
        if (i > 0)
          roots.add(new File(p.substring(0, i)));
      }
    }
    catch (Exception ignored) {}
    roots.add(Environment.getExternalStorageDirectory());
    for (String base : new String[] {"/storage", "/mnt", "/mnt/media_rw", "/mnt/usb_storage", "/udisk", "/mnt/udisk"})
    {
      File[] kids = new File(base).listFiles();
      if (kids == null)
        continue;
      for (File k : kids)
        if (k.isDirectory())
          roots.add(k);
    }
    for (File r : roots)
    {
      File[] kids = r.listFiles();
      if (kids == null)
        continue;
      for (File k : kids)
        if (k.isDirectory() && k.getName().equalsIgnoreCase(PACK) && !collectFromFiles(k).isEmpty())
          return k;
    }
    return null;
  }

  // ------------------------------------------------------------------ fallback: system folder picker

  private void pick()
  {
    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    try
    {
      startActivityForResult(i, PICK);
    }
    catch (Exception e)
    {
      mText.setText(R.string.branding_import_no_picker);
    }
  }

  @Override
  protected void onActivityResult(int requestCode, int resultCode, Intent data)
  {
    super.onActivityResult(requestCode, resultCode, data);
    if (requestCode != PICK)
      return;
    if (resultCode != RESULT_OK || data == null || data.getData() == null)
    {
      mText.setText(R.string.branding_import_no_picker);
      return;
    }
    final Uri tree = data.getData();
    startImport(() -> collectFromTree(tree));
  }

  // ------------------------------------------------------------------ copying

  /** One file to copy: where it comes from and which version folder it goes in. */
  private static final class Job
  {
    final String name;
    final long size;
    final String version;
    final File file;          // either a plain file ...
    final DocumentFile doc;   // ... or one from the folder picker
    Job(String n, long s, String v, File f, DocumentFile d) { name = n; size = s; version = v; file = f; doc = d; }
  }

  private interface Collector { List<Job> collect() throws Exception; }

  private String currentVersion()
  {
    return new SimpleDateFormat("yyMMdd", Locale.ENGLISH).format(Framework.getDataVersion());
  }

  private List<Job> collectFromFiles(File packDir)
  {
    List<Job> jobs = new ArrayList<>();
    File[] kids = packDir.listFiles();
    if (kids == null)
      return jobs;
    String current = null;
    for (File f : kids)
    {
      String n = f.getName();
      if (f.isDirectory() && n.matches("\\d{6}"))
      {
        File[] maps = f.listFiles();
        if (maps != null)
          for (File m : maps)
            if (m.isFile() && m.getName().endsWith(".mwm"))
              jobs.add(new Job(m.getName(), m.length(), n, m, null));
      }
      else if (f.isFile() && n.endsWith(".mwm"))
      {
        if (current == null)
          current = currentVersion();
        jobs.add(new Job(n, f.length(), current, f, null));
      }
    }
    return jobs;
  }

  private List<Job> collectFromTree(Uri treeUri) throws Exception
  {
    DocumentFile root = DocumentFile.fromTreeUri(this, treeUri);
    if (root == null)
      throw new Exception("Can't open that folder");
    DocumentFile packDir = root.findFile(PACK);
    if (packDir == null || !packDir.isDirectory())
      packDir = root;
    List<Job> jobs = new ArrayList<>();
    String current = currentVersion();
    for (DocumentFile f : packDir.listFiles())
    {
      String n = f.getName();
      if (n == null)
        continue;
      if (f.isDirectory() && n.matches("\\d{6}"))
      {
        for (DocumentFile m : f.listFiles())
          if (m.getName() != null && m.getName().endsWith(".mwm"))
            jobs.add(new Job(m.getName(), m.length(), n, null, m));
      }
      else if (f.isFile() && n.endsWith(".mwm"))
        jobs.add(new Job(n, f.length(), current, null, f));
    }
    return jobs;
  }

  private void startImport(Collector collector)
  {
    mBusy = true;
    mMain.setEnabled(false);
    mPicker.setEnabled(false);
    mBar.setVisibility(View.VISIBLE);
    mBar.setProgress(0);
    mText.setText(R.string.branding_import_looking);
    new Thread(() -> runImport(collector), "usb-map-import").start();
  }

  private void runImport(Collector collector)
  {
    try
    {
      List<Job> jobs = collector.collect();
      if (jobs.isEmpty())
      {
        done(getString(R.string.branding_import_none), false);
        return;
      }
      long total = 0;
      for (Job j : jobs)
        total += Math.max(1, j.size);
      long copied = 0;
      final String writable = Framework.nativeGetWritableDir();
      final byte[] buf = new byte[1 << 20];
      int count = 0;
      for (Job j : jobs)
      {
        File dir = new File(writable, j.version);
        if (!dir.isDirectory() && !dir.mkdirs())
          throw new Exception("Can't create " + dir);
        File out = new File(dir, j.name);
        if (out.exists() && out.length() == j.size)
        {
          copied += Math.max(1, j.size);
          count++;
          continue;
        }
        File tmp = new File(dir, j.name + ".importing");
        try (InputStream in = j.file != null ? new FileInputStream(j.file) : getContentResolver().openInputStream(j.doc.getUri());
             OutputStream os = new FileOutputStream(tmp))
        {
          if (in == null)
            throw new Exception("Can't read " + j.name);
          final String label = getString(R.string.branding_import_copying, j.name.replace(".mwm", "").replace('_', ' '));
          int n;
          long lastUi = 0;
          while ((n = in.read(buf)) > 0)
          {
            os.write(buf, 0, n);
            copied += n;
            long now = System.currentTimeMillis();
            if (now - lastUi > 200)
            {
              lastUi = now;
              final int p = (int) (copied * 1000 / total);
              mUi.post(() -> { mBar.setProgress(p); mText.setText(label); });
            }
          }
        }
        if (out.exists())
          out.delete();
        if (!tmp.renameTo(out))
          throw new Exception("Can't save " + out.getName());
        count++;
      }
      done(getString(R.string.branding_import_done, count), true);
    }
    catch (Throwable e)
    {
      done(getString(R.string.branding_import_failed, String.valueOf(e.getMessage())), false);
    }
  }

  private void done(String text, boolean ok)
  {
    mUi.post(() -> {
      mBusy = false;
      mText.setText(text);
      mBar.setVisibility(View.GONE);
      mMain.setEnabled(true);
      mPicker.setEnabled(true);
      mDone = ok;
      if (ok)
      {
        mMain.setText(R.string.branding_import_open_map);
        mMain.setOnClickListener(v -> restartApp());
      }
      else
      {
        mMain.setText(R.string.branding_import_search_again);
        mMain.setOnClickListener(v -> refresh());
      }
    });
  }

  /** The map engine only scans for maps at start-up, so restart the app (via a helper process). */
  private void restartApp()
  {
    Intent i = new Intent(this, RestartActivity.class);
    i.putExtra(RestartActivity.EXTRA_PID, Process.myPid());
    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    startActivity(i);
  }
}
