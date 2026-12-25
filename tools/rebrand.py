#!/usr/bin/env python3
"""
Turns a fresh CoMaps checkout into Driveline Maps by Rockland Autotek.

    python3 tools/rebrand.py <path-to-comaps-checkout>

Everything it changes comes from branding/branding.json and the files in branding/.
CoMaps is Apache-2.0: its LICENSE and NOTICE files stay in the app and the About screen
credits CoMaps and OpenStreetMap. Only the name, icon, ID and links are ours.

Each patch checks that the text it replaces is really there, so if a future CoMaps release
moves things around the build stops with a clear message instead of making a half-branded app.
"""
import json
import re
import shutil
import sys
from html import escape
from pathlib import Path

HERE = Path(__file__).resolve().parent.parent          # this repo
BR = HERE / "branding"


def die(msg):
    print("REBRAND FAILED: " + msg)
    sys.exit(1)


def patch(path: Path, old: str, new: str, count: int = 1):
    s = path.read_text(encoding="utf-8")
    if old not in s:
        die(f"{path}: expected text not found:\n{old[:200]}")
    s = s.replace(old, new) if count == 0 else s.replace(old, new, count)
    path.write_text(s, encoding="utf-8")


def xml_text(s: str) -> str:
    """Escape for an Android string resource."""
    return escape(s, quote=False).replace("'", "\\'").replace('"', '\\"')


def main():
    if len(sys.argv) != 2:
        die("usage: rebrand.py <comaps checkout>")
    root = Path(sys.argv[1]).resolve()
    cfg = json.loads((BR / "branding.json").read_text(encoding="utf-8"))
    name, app_id = cfg["appName"], cfg["appId"]
    company, phone = cfg["company"], cfg["phone"]
    website, email = cfg.get("website", ""), cfg.get("email", "")

    app = root / "android" / "app"
    res = app / "src" / "main" / "res"
    java = app / "src" / "main" / "java" / "app" / "organicmaps"
    gradle = app / "build.gradle.kts"

    # ---------------------------------------------------------------- name, id, signing
    patch(gradle, 'val appName = "CoMaps"', f'val appName = "{name}"')
    patch(gradle, 'val appId = "app.comaps"', f'val appId = "{app_id}"')
    # the bundled debug keystore's alias is fixed, keep it working
    patch(gradle, 'keyAlias = "$appName Debug"', 'keyAlias = "CoMaps Debug"')
    # release signing from environment variables set by the GitHub workflow (from repo secrets)
    patch(gradle, 'val secureReleasePropertiesFileExists = File(securePropertiesReleasePath).exists()',
          'val secureReleasePropertiesFileExists = System.getenv("DM_KEYSTORE") != null')
    patch(gradle, 'if (secureReleasePropertiesFileExists) {\n    apply(securePropertiesReleasePath)\n}', '')
    patch(gradle, 'project.ext["secretReleaseStoreFile"] as String', 'System.getenv("DM_KEYSTORE")!!')
    patch(gradle, 'project.ext["secretReleaseStorePassword"] as String', 'System.getenv("DM_STORE_PASS")!!')
    patch(gradle, 'project.ext["secretReleaseKeyAlias"] as String', 'System.getenv("DM_KEY_ALIAS")!!')
    patch(gradle, 'project.ext["secretReleaseKeyPassword"] as String', 'System.getenv("DM_KEY_PASS")!!')
    if email:
        patch(gradle, '"\\"apk@comaps.app\\""', f'"\\"{email}\\""')

    # ---------------------------------------------------------------- map download servers
    # No CoMaps CDN: maps are preloaded from USB. ".invalid" never resolves, so the app fails
    # quickly and quietly; a real server can still be set later in Settings > Advanced.
    priv = root / "private.h"
    s = priv.read_text(encoding="utf-8")
    s, n1 = re.subn(r'#define METASERVER_URL "[^"]*"', '#define METASERVER_URL "https://maps.invalid"', s)
    s, n2 = re.subn(r'#define DEFAULT_URLS_JSON R"\(\[.*?\]\)"', '#define DEFAULT_URLS_JSON R"([ "https://maps.invalid/" ])"', s)
    if n1 != 1 or n2 != 1:
        die("private.h: server settings not found")
    priv.write_text(s, encoding="utf-8")

    # ---------------------------------------------------------------- app name in every language
    changed = 0
    sdk_res = root / "android" / "sdk" / "src" / "main" / "res"
    for f in list(res.glob("values*/*.xml")) + list(sdk_res.glob("values*/*.xml")):
        t = f.read_text(encoding="utf-8")
        t2 = re.sub(r"(?<![A-Za-z0-9])CoMaps(?![A-Za-z0-9])", name, t)   # "comaps.app" links and "CoMapsApp" are untouched
        if t2 != t:
            f.write_text(t2, encoding="utf-8")
            changed += 1
    if changed < 10:
        die(f"only {changed} string files mentioned CoMaps; layout changed?")

    # ---------------------------------------------------------------- our strings
    tel = re.sub(r"[^0-9+]", "", phone)
    strings = f"""<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="branding_company" translatable="false">{xml_text(company)}</string>
    <string name="branding_by" translatable="false">by {xml_text(company)}</string>
    <string name="branding_phone" translatable="false">{xml_text(phone)}</string>
    <string name="branding_tel" translatable="false">tel:{tel}</string>
    <string name="branding_website" translatable="false">{xml_text(website)}</string>
    <string name="branding_support">Installed and supported by {xml_text(company)}. Questions? Call us:</string>
    <string name="branding_credits">{xml_text(name)} is built on CoMaps, free and open-source software (Apache License 2.0). Map data © OpenStreetMap contributors.</string>
    <string name="branding_headline">Offline maps and navigation</string>
    <string name="branding_import_menu">Import maps from USB</string>
    <string name="branding_import_intro">No DrivelineMaps folder found yet. Plug in the USB stick or SD card with the DrivelineMaps folder on it, wait a few seconds, then tap Search again.</string>
    <string name="branding_import_pick">Choose folder manually</string>
    <string name="branding_import_need_access">To read maps from the USB stick, allow file access for this app.</string>
    <string name="branding_import_allow">Allow file access</string>
    <string name="branding_import_search_again">Search again</string>
    <string name="branding_import_found">Found maps in %1$s</string>
    <string name="branding_import_start">Import maps</string>
    <string name="branding_import_looking">Looking for maps…</string>
    <string name="branding_import_copying">Copying %1$s…</string>
    <string name="branding_import_none">No maps found there. Pick the stick that has the DrivelineMaps folder.</string>
    <string name="branding_import_done">%1$d map files ready. Tap Open map to start.</string>
    <string name="branding_import_failed">Import stopped: %1$s</string>
    <string name="branding_import_open_map">Open map</string>
    <string name="branding_setup_maps">Setting up your maps… %1$d%%</string>
    <string name="branding_import_no_picker">No folder was chosen (this unit may not have a folder picker). Use Search again with the USB stick plugged in.</string>
</resources>
"""
    (res / "values" / "branding_strings.xml").write_text(strings, encoding="utf-8")

    # ---------------------------------------------------------------- icons
    for f in (BR / "res").rglob("*"):
        if f.is_file():
            dst = res / f.relative_to(BR / "res")
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(f, dst)
    patch(res / "mipmap-anydpi-v26" / "ic_launcher.xml",
          '<background android:drawable="@color/bg_app_icon_release"/>',
          '<background android:drawable="@drawable/dm_launcher_bg"/>')
    # older Android versions use the PNG launcher icons
    from PIL import Image
    icon = Image.open(BR / "app-icon.png").convert("RGBA")
    for folder, px in {"mipmap-mdpi": 48, "mipmap-hdpi": 72, "mipmap-xhdpi": 96, "mipmap-xxhdpi": 144, "mipmap-xxxhdpi": 192}.items():
        d = res / folder
        if d.is_dir():
            for png in d.glob("ic_launcher*.png"):
                icon.resize((px, px), Image.LANCZOS).save(png)
    # logo on the About screen
    nodpi = res / "drawable-nodpi"
    nodpi.mkdir(exist_ok=True)
    logo = BR / "company-logo.png"
    shutil.copyfile(logo if logo.exists() else BR / "app-icon.png", nodpi / "branding_logo.png")

    # ---------------------------------------------------------------- splash: "by Rockland Autotek"
    patch(res / "layout" / "activity_splash.xml", 'android:text="@string/splash_subtitle"', 'android:text="@string/branding_by"')

    # ---------------------------------------------------------------- About screen
    about = res / "layout" / "about.xml"
    patch(about, '''        app:srcCompat="@drawable/ic_logo_monochrome"
        app:tint="?attr/colorLogo"/>''', '''        android:adjustViewBounds="true"
        app:srcCompat="@drawable/branding_logo"/>''')
    patch(about, 'android:text="@string/about_headline"', 'android:text="@string/branding_headline"')
    patch(about, 'android:text="@string/about_developed_by_enthusiasts"', 'android:text="@string/branding_credits"')
    contact = '''
    <com.google.android.material.textview.MaterialTextView
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="@dimen/margin_half"
        android:gravity="center_horizontal"
        android:text="@string/branding_support"
        android:textAppearance="@style/MwmTextAppearance.Body1"
        android:textColor="?android:textColorPrimary" />

    <com.google.android.material.textview.MaterialTextView
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginBottom="@dimen/margin_base"
        android:gravity="center_horizontal"
        android:autoLink="phone|web"
        android:text="@string/branding_phone"
        android:textAppearance="@style/MwmTextAppearance.Headline6"
        android:textStyle="bold" />
'''
    if website:
        contact += '''
    <com.google.android.material.textview.MaterialTextView
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginBottom="@dimen/margin_base"
        android:gravity="center_horizontal"
        android:autoLink="web"
        android:text="@string/branding_website"
        android:textAppearance="@style/MwmTextAppearance.Body1" />
'''
    patch(about, '''        tools:text="2025.04.16-FDroid" />''', '''        tools:text="2025.04.16-FDroid" />
''' + contact)

    # hide CoMaps' community, donation, bug-report and policy links (they'd send customers to CoMaps)
    help_frag = java / "help" / "HelpFragment.java"
    hide = ("news", "web", "code_repo", "mastodon", "matrix", "lemmy", "bluesky", "pixelfed", "email",
            "report", "support_us", "donate", "rate", "term_of_use_link", "privacy_policy")
    lines = "".join(f"    {{ View v = root.findViewById(R.id.{i}); if (v != null) v.setVisibility(View.GONE); }}\n" for i in hide)
    patch(help_frag, "    return root;", "    // Driveline Maps: hide CoMaps community links\n" + lines + "    return root;")

    # no donation prompts anywhere
    patch(java / "util" / "Utils.java", '''    final String url = Config.getDonateUrl();''', '''    if (true) return "";  // Driveline Maps: no donation links
    final String url = Config.getDonateUrl();''')

    # ---------------------------------------------------------------- USB map import
    for f in (BR / "java").glob("*.java"):
        shutil.copyfile(f, java / f.name)
    manifest = app / "src" / "main" / "AndroidManifest.xml"
    # read the USB stick directly (many head units have no working folder picker)
    patch(manifest, '''      android:name="android.permission.READ_EXTERNAL_STORAGE"
      android:maxSdkVersion="22" />''', '''      android:name="android.permission.READ_EXTERNAL_STORAGE" />
  <uses-permission android:name="android.permission.MANAGE_EXTERNAL_STORAGE"
      tools:ignore="ScopedStorage" />''')
    patch(manifest, '<application\n', '<application\n      android:requestLegacyExternalStorage="true"\n')
    patch(manifest, '''    <activity
        android:name="app.organicmaps.DownloadResourcesLegacyActivity"''', '''    <activity
        android:name="app.organicmaps.UsbMapImportActivity"
        android:label="@string/branding_import_menu"
        android:theme="@style/MwmTheme.DownloadResourcesLegacy"
        android:exported="false"/>

    <activity
        android:name="app.organicmaps.RestartActivity"
        android:process=":restart"
        android:theme="@android:style/Theme.Translucent.NoTitleBar"
        android:exported="false"/>

    <activity
        android:name="app.organicmaps.DownloadResourcesLegacyActivity"''')
    # main menu: "Import maps from USB" right under "Download maps"
    patch(java / "MwmActivity.java", '''      items.add(new MenuBottomSheetItem(R.string.download_maps, R.drawable.ic_download, getDownloadMapsCounter(),
                                        this::onDownloadMapsOptionSelected));''', '''      items.add(new MenuBottomSheetItem(R.string.download_maps, R.drawable.ic_download, getDownloadMapsCounter(),
                                        this::onDownloadMapsOptionSelected));
      items.add(new MenuBottomSheetItem(R.string.branding_import_menu, R.drawable.ic_download,
                                        () -> startActivity(new Intent(this, UsbMapImportActivity.class))));''')
    # preloaded build: copy the maps that ship in the APK before the map engine starts
    patch(java / "SplashActivity.java", '''  private void init()
  {
    MwmApplication app = MwmApplication.from(this);''', '''  private void init()
  {
    if (BundledMaps.needsExtract(this))
    {
      BundledMaps.extractAsync(this, (android.widget.TextView) findViewById(R.id.tv__splash_subtitle), this::init);
      return;
    }
    MwmApplication app = MwmApplication.from(this);''')
    # first start: the big button imports from USB instead of downloading from the internet
    patch(java / "DownloadResourcesLegacyActivity.java", '''    mBtnListeners[DOWNLOAD] = v -> onDownloadClicked();
    mBtnNames[DOWNLOAD] = getString(R.string.download);''', '''    mBtnListeners[DOWNLOAD] = v -> startActivity(new Intent(this, UsbMapImportActivity.class));
    mBtnNames[DOWNLOAD] = getString(R.string.branding_import_menu);''')

    print(f"Rebranded to {name} ({app_id}) for {company}, {changed} string files updated.")


if __name__ == "__main__":
    main()
