package app.organicmaps;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Process;

/** Runs in its own process: stops the main app process, then starts the app fresh. */
public class RestartActivity extends Activity
{
  static final String EXTRA_PID = "pid";

  @Override
  protected void onCreate(Bundle savedInstanceState)
  {
    super.onCreate(savedInstanceState);
    int pid = getIntent().getIntExtra(EXTRA_PID, -1);
    if (pid > 0)
      Process.killProcess(pid);
    Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
    if (launch != null)
    {
      launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
      startActivity(launch);
    }
    finish();
    Runtime.getRuntime().exit(0);
  }
}
