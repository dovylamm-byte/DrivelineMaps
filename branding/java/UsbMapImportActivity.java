package app.organicmaps;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.documentfile.provider.DocumentFile;

import app.organicmaps.sdk.Framework;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Driveline Maps: imports offline maps (.mwm files) from a USB stick or SD card.
 *
 * The installer copies a "DrivelineMaps" folder onto the stick (made by the GitHub build), the customer's
 * unit opens this screen, picks the stick, and the maps are copied into the app. The folder may hold
 * version sub-folders ("261105/US_New York_North.mwm") or the .mwm files directly.
 * When done the app restarts so it picks up the new maps.
 */
public class UsbMapImportActivity extends Activity
{
  private static final int PICK = 41;
  private TextView mText;
  private ProgressBar mBar;
  private Button mButton;
  private final Handler mUi = new Handler(Looper.getMainLooper());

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
    mText.setText(R.string.branding_import_intro);
    mBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
    mBar.setMax(1000);
    mBar.setVisibility(android.view.View.GONE);
    mButton = new Button(this);
    mButton.setText(R.string.branding_import_pick);
    mButton.setOnClickListener(v -> pick());
    root.addView(mText, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    barLp.topMargin = pad;
    root.addView(mBar, barLp);
    LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    btnLp.topMargin = pad;
    root.addView(mButton, btnLp);
    setContentView(root);
  }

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
    if (requestCode != PICK || resultCode != RESULT_OK || data == null || data.getData() == null)
      return;
    final Uri tree = data.getData();
    mButton.setEnabled(false);
    mBar.setVisibility(android.view.View.VISIBLE);
    mText.setText(R.string.branding_import_looking);
    new Thread(() -> runImport(tree), "usb-map-import").start();
  }

  /** One file to copy: where it comes from and which version folder it goes in. */
  private static final class Job
  {
    final DocumentFile file;
    final String version;
    Job(DocumentFile f, String v) { file = f; version = v; }
  }

  private void runImport(Uri treeUri)
  {
    try
    {
      DocumentFile root = DocumentFile.fromTreeUri(this, treeUri);
      if (root == null)
        throw new Exception("Can't open that folder");
      DocumentFile packDir = root.findFile("DrivelineMaps");
      if (packDir == null || !packDir.isDirectory())
        packDir = root;

      final String current = new SimpleDateFormat("yyMMdd", Locale.ENGLISH).format(Framework.getDataVersion());
      List<Job> jobs = new ArrayList<>();
      for (DocumentFile f : packDir.listFiles())
      {
        String name = f.getName();
        if (name == null)
          continue;
        if (f.isDirectory() && name.matches("\\d{6}"))
        {
          for (DocumentFile m : f.listFiles())
            if (m.getName() != null && m.getName().endsWith(".mwm"))
              jobs.add(new Job(m, name));
        }
        else if (f.isFile() && name.endsWith(".mwm"))
          jobs.add(new Job(f, current));
      }
      if (jobs.isEmpty())
      {
        post(getString(R.string.branding_import_none), true, false);
        return;
      }

      long total = 0;
      for (Job j : jobs)
        total += Math.max(1, j.file.length());
      long done = 0;
      final String writable = Framework.nativeGetWritableDir();
      final byte[] buf = new byte[1 << 20];
      int count = 0;
      for (Job j : jobs)
      {
        File dir = new File(writable, j.version);
        if (!dir.isDirectory() && !dir.mkdirs())
          throw new Exception("Can't create " + dir);
        File out = new File(dir, j.file.getName());
        if (out.exists() && out.length() == j.file.length())
        {
          done += Math.max(1, j.file.length());
          count++;
          continue;
        }
        File tmp = new File(dir, j.file.getName() + ".importing");
        try (InputStream in = getContentResolver().openInputStream(j.file.getUri());
             OutputStream os = new FileOutputStream(tmp))
        {
          if (in == null)
            throw new Exception("Can't read " + j.file.getName());
          int n;
          while ((n = in.read(buf)) > 0)
          {
            os.write(buf, 0, n);
            done += n;
            final int p = (int) (done * 1000 / total);
            final String label = getString(R.string.branding_import_copying, j.file.getName().replace(".mwm", "").replace('_', ' '));
            mUi.post(() -> { mBar.setProgress(p); mText.setText(label); });
          }
        }
        if (out.exists())
          out.delete();
        if (!tmp.renameTo(out))
          throw new Exception("Can't save " + out.getName());
        count++;
      }
      post(getString(R.string.branding_import_done, count), false, true);
    }
    catch (Exception e)
    {
      post(getString(R.string.branding_import_failed, String.valueOf(e.getMessage())), true, false);
    }
  }

  private void post(String text, boolean retry, boolean restart)
  {
    mUi.post(() -> {
      mText.setText(text);
      mBar.setVisibility(android.view.View.GONE);
      mButton.setEnabled(true);
      if (restart)
      {
        mButton.setText(R.string.branding_import_open_map);
        mButton.setOnClickListener(v -> restartApp());
      }
      else if (retry)
      {
        mButton.setText(R.string.branding_import_pick);
        mButton.setOnClickListener(v -> pick());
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
