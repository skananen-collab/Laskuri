package fi.hemma.laskuri;

import android.app.Activity;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.Toast;
import android.graphics.Color;
import android.view.Gravity;

import androidx.core.content.FileProvider;
import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKeys;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Properties;

import javax.activation.DataHandler;
import javax.mail.Authenticator;
import javax.mail.Message;
import javax.mail.PasswordAuthentication;
import javax.mail.Session;
import javax.mail.Transport;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.MimeBodyPart;
import javax.mail.internet.MimeMessage;
import javax.mail.internet.MimeMultipart;
import javax.mail.internet.MimeUtility;
import javax.mail.util.ByteArrayDataSource;

/**
 * Hemma laskuri: the calculator page (assets/index.html) in a WebView, plus what a web page cannot do on its own:
 * pick Timma PDFs, send all mails over SMTP (like Laheta.cmd on the PC), open the share sheet with attachments,
 * and archive the sent statements to Download/Hemma/<yyyy-mm>.
 */
public class MainActivity extends Activity {
    private static final int PICK = 1;
    private WebView web;
    private ValueCallback<Uri[]> pickCallback;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        web = new WebView(this);
        FrameLayout root = new FrameLayout(this);
        root.addView(web);
        final long alku = System.currentTimeMillis();
        final ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.hemma_logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setAdjustViewBounds(true);
        FrameLayout kansi = new FrameLayout(this);
        kansi.setBackgroundColor(Color.parseColor("#134B52"));
        int sw = getResources().getDisplayMetrics().widthPixels;
        kansi.addView(logo, new FrameLayout.LayoutParams((int) (sw * 0.72), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        kansi.setClickable(true);
        if (savedInstanceState == null) {
            root.addView(kansi);
            getWindow().getDecorView().setSystemUiVisibility(android.view.View.SYSTEM_UI_FLAG_FULLSCREEN | android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        } else palkit();
        setContentView(root);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView v, String url) {
                if (kansi.getParent() == null) return;
                long odota = Math.max(0, 3000 - (System.currentTimeMillis() - alku));
                kansi.postDelayed(() -> kansi.animate().alpha(0f).setDuration(400)
                        .withEndAction(() -> { root.removeView(kansi); palkit(); }).start(), odota);
            }
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                if (url.startsWith("file:///android_asset/")) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) { }
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (pickCallback != null) pickCallback.onReceiveValue(null);
                pickCallback = cb;
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                String[] acc = p.getAcceptTypes();
                boolean json = acc != null && String.join(",", acc).contains("json");
                i.setType(json ? "*/*" : "application/pdf");
                i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, !json);
                try { startActivityForResult(i, PICK); } catch (Exception e) { pickCallback = null; return false; }
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "Android");
        if (savedInstanceState != null) web.restoreState(savedInstanceState);
        else web.loadUrl("file:///android_asset/index.html");
    }

    @Override
    protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); web.saveState(out); }

    @Override
    protected void onResume() {
        super.onResume();
        File[] fs = TimmaActivity.dir(this).listFiles();
        if (fs == null || fs.length == 0) return;
        java.util.Arrays.sort(fs);
        StringBuilder js = new StringBuilder("(function(){var l=[");
        for (File f : fs) {
            try {
                byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
                String n = f.getName().replaceFirst("^\\d+_", "");
                js.append("{name:").append(org.json.JSONObject.quote(n)).append(",data:'")
                  .append(Base64.encodeToString(b, Base64.NO_WRAP)).append("'},");
            } catch (Exception ignored) { }
            f.delete();
        }
        js.append("];var t=function(){if(window.hemmaTimmaPdfs)hemmaTimmaPdfs(l);else setTimeout(t,300);};t();})()");
        web.evaluateJavascript(js.toString(), null);
    }

    @Override
    public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }

    /** Status and navigation bar colours to match the page after the splash. */
    private void palkit() {
        boolean yo = (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        int c = yo ? Color.parseColor("#12171a") : Color.parseColor("#f3f5f6");
        getWindow().setStatusBarColor(c);
        getWindow().setNavigationBarColor(c);
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(c));
        int f = 0;
        if (yo) f &= ~(android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        else f |= android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        getWindow().getDecorView().setSystemUiVisibility(f);
    }

    private static final int KANSIO = 2;

    private SharedPreferences prefs() { return getSharedPreferences("hemma", MODE_PRIVATE); }

    /** Finds or creates a child folder in a SAF tree; returns its document uri. */
    private Uri aliKansio(Uri tree, Uri parentDoc, String name) throws Exception {
        ContentResolver cr = getContentResolver();
        Uri kids = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, android.provider.DocumentsContract.getDocumentId(parentDoc));
        try (android.database.Cursor c = cr.query(kids, new String[]{android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID, android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME, android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE}, null, null, null)) {
            while (c != null && c.moveToNext())
                if (name.equals(c.getString(1)) && android.provider.DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(2)))
                    return android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0));
        }
        return android.provider.DocumentsContract.createDocument(cr, parentDoc, android.provider.DocumentsContract.Document.MIME_TYPE_DIR, name);
    }

    /** Writes files into the folder the user picked (+ sub); null if no folder picked. */
    private String writeTree(String sub, JSONArray files) {
        String t = prefs().getString("tree", "");
        if (t.isEmpty()) return null;
        try {
            Uri tree = Uri.parse(t);
            Uri dir = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree));
            if (!sub.isEmpty()) dir = aliKansio(tree, dir, sub);
            ContentResolver cr = getContentResolver();
            for (int k = 0; k < files.length(); k++) {
                JSONObject f = files.getJSONObject(k);
                String name = f.getString("name");
                Uri u = android.provider.DocumentsContract.createDocument(cr, dir, name.endsWith(".json") ? "application/json" : "application/pdf", name);
                if (u == null) return "!tiedostoa " + name + " ei voitu luoda";
                try (OutputStream out = cr.openOutputStream(u)) { out.write(Base64.decode(f.getString("b64"), Base64.DEFAULT)); }
            }
            return prefs().getString("treeName", "") + (sub.isEmpty() ? "" : "/" + sub);
        } catch (Exception e) { return "!" + e.getMessage(); }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == KANSIO) {
            if (res != RESULT_OK || data == null || data.getData() == null) return;
            Uri tree = data.getData();
            try { getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION); } catch (Exception ignored) { }
            String id = android.provider.DocumentsContract.getTreeDocumentId(tree);
            String nimi = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
            if (nimi.isEmpty()) nimi = "Puhelin";
            prefs().edit().putString("tree", tree.toString()).putString("treeName", nimi).apply();
            web.evaluateJavascript("window.hemmaFolderPicked&&hemmaFolderPicked(" + JSONObject.quote(nimi) + ")", null);
            return;
        }
        if (req != PICK || pickCallback == null) return;
        Uri[] result = null;
        if (res == RESULT_OK && data != null) {
            ClipData clip = data.getClipData();
            if (clip != null) {
                result = new Uri[clip.getItemCount()];
                for (int k = 0; k < clip.getItemCount(); k++) result[k] = clip.getItemAt(k).getUri();
            } else if (data.getData() != null) {
                result = new Uri[]{data.getData()};
            }
        }
        pickCallback.onReceiveValue(result);
        pickCallback = null;
    }

    // ---------- secure storage for the mail account ----------
    private SharedPreferences secure() throws Exception {
        String key = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC);
        return EncryptedSharedPreferences.create("hemma_tili", key, this,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);
    }

    private void js(String code) { runOnUiThread(() -> web.evaluateJavascript(code, null)); }
    private static String q(String s) { return JSONObject.quote(s == null ? "" : s); }

    private ArrayList<Uri> writeShareFiles(JSONArray files) throws Exception {
        File dir = new File(getCacheDir(), "jaa");
        if (dir.exists()) { File[] old = dir.listFiles(); if (old != null) for (File f : old) f.delete(); }
        dir.mkdirs();
        ArrayList<Uri> uris = new ArrayList<>();
        for (int k = 0; k < files.length(); k++) {
            JSONObject f = files.getJSONObject(k);
            File out = new File(dir, f.getString("name").replaceAll("[\\\\/:*?\"<>|]", "_"));
            try (FileOutputStream o = new FileOutputStream(out)) { o.write(Base64.decode(f.getString("b64"), Base64.DEFAULT)); }
            uris.add(FileProvider.getUriForFile(this, "fi.hemma.laskuri.files", out));
        }
        return uris;
    }

    private static String[] split(String list) {
        if (list == null || list.trim().isEmpty()) return new String[0];
        return list.trim().split("\\s*[,;]\\s*");
    }

    private File configFile() { return new File(getFilesDir(), "asetukset.json"); }

    /** Writes PDFs into Download/<rel>; returns the shown path or "!error". */
    private String writeDownloads(String rel, JSONArray files) {
        try {
            ContentResolver cr = getContentResolver();
            String folder = Environment.DIRECTORY_DOWNLOADS + "/" + rel;
            for (int k = 0; k < files.length(); k++) {
                JSONObject f = files.getJSONObject(k);
                String name = f.getString("name");
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                v.put(MediaStore.MediaColumns.MIME_TYPE, name.endsWith(".json") ? "application/json" : "application/pdf");
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, folder);
                Uri u = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (u == null) return "!tiedostoa " + name + " ei voitu luoda";
                try (OutputStream out = cr.openOutputStream(u)) { out.write(Base64.decode(f.getString("b64"), Base64.DEFAULT)); }
            }
            return "Lataukset/" + rel;
        } catch (Exception e) { return "!" + e.getMessage(); }
    }

    private class Bridge {
        @JavascriptInterface
        public String loadConfig() {
            try {
                File f = configFile();
                if (!f.exists()) return "";
                return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8);
            } catch (Exception e) { return ""; }
        }

        @JavascriptInterface
        public void saveConfig(String json) {
            try (FileOutputStream o = new FileOutputStream(configFile())) { o.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8)); } catch (Exception ignored) { }
        }

        @JavascriptInterface
        public String defaultFolder() { String n = prefs().getString("treeName", ""); return n.isEmpty() ? "Lataukset/Hemma" : n; }

        @JavascriptInterface
        public void timmaLogout(String origin) {
            try { new FileOutputStream(new File(getFilesDir(), "timma-ulos")).close(); } catch (Exception ignored) { }
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            if (am != null && am.getRunningAppProcesses() != null)
                for (android.app.ActivityManager.RunningAppProcessInfo pi : am.getRunningAppProcesses())
                    if (pi.processName.endsWith(":timma")) android.os.Process.killProcess(pi.pid);
        }

        @JavascriptInterface
        public void pickFolder() {
            runOnUiThread(() -> {
                try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION), KANSIO); }
                catch (Exception e) { toast("Kansion valinta ei auennut"); }
            });
        }

        /** {folder, sub, open, files:[{name,b64}]} -> saved under Download/Hemma/<sub>. */
        @JavascriptInterface
        public String saveFiles(String json) {
            try {
                JSONObject o = new JSONObject(json);
                String sub = o.optString("sub", "");
                String r = writeTree(sub, o.getJSONArray("files"));
                if (r != null) return r;
                return writeDownloads("Hemma" + (sub.isEmpty() ? "" : "/" + sub), o.getJSONArray("files"));
            } catch (Exception e) { return "!" + e.getMessage(); }
        }

        @JavascriptInterface
        public void openFolder(String folder, String sub) { }

        @JavascriptInterface
        public void openTimma(String url) {
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, TimmaActivity.class).putExtra("url", url)));
        }

        @JavascriptInterface
        public String exportConfig(String json) {
            try {
                JSONArray a = new JSONArray();
                JSONObject f = new JSONObject();
                f.put("name", "hemma-asetukset.json");
                f.put("b64", Base64.encodeToString(json.getBytes(java.nio.charset.StandardCharsets.UTF_8), Base64.NO_WRAP));
                a.put(f);
                String r = writeDownloads("Hemma", a);
                return r.startsWith("!") ? r : r + "/hemma-asetukset.json";
            } catch (Exception e) { return "!" + e.getMessage(); }
        }

        @JavascriptInterface
        public boolean hasPassword() {
            try { return !secure().getString("pass", "").isEmpty(); } catch (Exception e) { return false; }
        }

        @JavascriptInterface
        public String getAccount() {
            try {
                SharedPreferences p = secure();
                JSONObject o = new JSONObject();
                if (!p.getString("user", "").isEmpty()) o.put("user", p.getString("user", ""));
                if (!p.getString("host", "").isEmpty()) o.put("host", p.getString("host", ""));
                if (!p.getString("port", "").isEmpty()) o.put("port", p.getString("port", ""));
                return o.toString();
            } catch (Exception e) { return "{}"; }
        }

        @JavascriptInterface
        public void setAccount(String user, String pass, String host, String port) {
            try {
                SharedPreferences.Editor e = secure().edit();
                e.putString("user", user.trim()).putString("host", host.trim()).putString("port", port.trim());
                if (pass != null && !pass.trim().isEmpty()) e.putString("pass", pass.replace(" ", "").trim());
                e.apply();
            } catch (Exception ex) { toast("Tilin tallennus epäonnistui: " + ex.getMessage()); }
        }

        @JavascriptInterface
        public void clearPassword() {
            try { secure().edit().remove("pass").apply(); } catch (Exception ignored) { }
        }

        /** Opens the share sheet with the PDFs attached and recipient, subject and text filled in. */
        @JavascriptInterface
        public void share(String json) {
            try {
                JSONObject m = new JSONObject(json);
                ArrayList<Uri> uris = writeShareFiles(m.getJSONArray("files"));
                Intent i = new Intent(Intent.ACTION_SEND_MULTIPLE);
                i.setType("application/pdf");
                i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
                i.putExtra(Intent.EXTRA_EMAIL, split(m.optString("to")));
                i.putExtra(Intent.EXTRA_CC, split(m.optString("cc")));
                i.putExtra(Intent.EXTRA_SUBJECT, m.optString("subject"));
                i.putExtra(Intent.EXTRA_TEXT, m.optString("body"));
                ClipData clip = ClipData.newRawUri("", uris.get(0));
                for (int k = 1; k < uris.size(); k++) clip.addItem(new ClipData.Item(uris.get(k)));
                i.setClipData(clip);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                runOnUiThread(() -> startActivity(Intent.createChooser(i, "Lähetä")));
            } catch (Exception e) { toast("Jakaminen epäonnistui: " + e.getMessage()); }
        }

        /** Sends every message in order over SMTP; reports each result back to the page. */
        @JavascriptInterface
        public void sendAll(String json) {
            new Thread(() -> {
                int ok = 0, fail = 0;
                try {
                    SharedPreferences p = secure();
                    final String user = p.getString("user", ""), pass = p.getString("pass", "");
                    String host = p.getString("host", "smtp.mail.me.com");
                    String port = p.getString("port", "587");
                    Properties props = new Properties();
                    props.put("mail.smtp.auth", "true");
                    props.put("mail.smtp.starttls.enable", "true");
                    props.put("mail.smtp.starttls.required", "true");
                    props.put("mail.smtp.host", host.isEmpty() ? "smtp.mail.me.com" : host);
                    props.put("mail.smtp.port", port.isEmpty() ? "587" : port);
                    props.put("mail.smtp.connectiontimeout", "20000");
                    props.put("mail.smtp.timeout", "60000");
                    props.put("mail.smtp.writetimeout", "60000");
                    Session session = Session.getInstance(props, new Authenticator() {
                        @Override protected PasswordAuthentication getPasswordAuthentication() { return new PasswordAuthentication(user, pass); }
                    });
                    JSONObject root = new JSONObject(json);
                    JSONArray msgs = root.getJSONArray("messages");
                    final boolean selfCopy = root.optBoolean("selfCopy", false);
                    final String fromName = root.optString("fromName", "").trim().isEmpty() ? "Hemma" : root.optString("fromName").trim();
                    Transport t = session.getTransport("smtp");
                    t.connect();
                    try {
                        for (int k = 0; k < msgs.length(); k++) {
                            JSONObject m = msgs.getJSONObject(k);
                            String id = m.getString("id");
                            try {
                                MimeMessage mm = new MimeMessage(session);
                                mm.setFrom(new InternetAddress(user, fromName, "UTF-8"));
                                mm.setRecipients(Message.RecipientType.TO, InternetAddress.parse(m.getString("to")));
                                String cc = m.optString("cc");
                                if (!cc.trim().isEmpty()) mm.setRecipients(Message.RecipientType.CC, InternetAddress.parse(cc));
                                if (selfCopy) mm.setRecipients(Message.RecipientType.BCC, InternetAddress.parse(user));
                                mm.setSubject(m.getString("subject"), "UTF-8");
                                MimeMultipart mp = new MimeMultipart();
                                MimeBodyPart text = new MimeBodyPart();
                                text.setText(m.getString("body"), "UTF-8");
                                mp.addBodyPart(text);
                                JSONArray files = m.getJSONArray("files");
                                for (int f = 0; f < files.length(); f++) {
                                    JSONObject a = files.getJSONObject(f);
                                    MimeBodyPart att = new MimeBodyPart();
                                    att.setDataHandler(new DataHandler(new ByteArrayDataSource(Base64.decode(a.getString("b64"), Base64.DEFAULT), "application/pdf")));
                                    att.setFileName(MimeUtility.encodeText(a.getString("name"), "UTF-8", null));
                                    mp.addBodyPart(att);
                                }
                                mm.setContent(mp);
                                mm.saveChanges();
                                t.sendMessage(mm, mm.getAllRecipients());
                                ok++;
                                js("hemmaSendResult(" + q(id) + ",true,'')");
                            } catch (Exception e) {
                                fail++;
                                js("hemmaSendResult(" + q(id) + ",false," + q(explain(e)) + ")");
                            }
                        }
                    } finally { try { t.close(); } catch (Exception ignored) { } }
                } catch (Exception e) {
                    fail = Math.max(fail, 1);
                    js("document.getElementById('sendnote').textContent=" + q("Yhteys postipalvelimeen ei onnistunut: " + explain(e)));
                }
                js("hemmaSendDone(" + ok + "," + fail + ")");
            }).start();
        }

        /** Saves copies of the sent statements to Download/<folder>. */
        @JavascriptInterface
        public void archive(String json) {
            try {
                JSONObject o = new JSONObject(json);
                String folder = Environment.DIRECTORY_DOWNLOADS + "/" + o.getString("folder");
                JSONArray files = o.getJSONArray("files");
                ContentResolver cr = getContentResolver();
                for (int k = 0; k < files.length(); k++) {
                    JSONObject f = files.getJSONObject(k);
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.MediaColumns.DISPLAY_NAME, f.getString("name"));
                    v.put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf");
                    v.put(MediaStore.MediaColumns.RELATIVE_PATH, folder);
                    Uri u = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (u == null) continue;
                    try (OutputStream out = cr.openOutputStream(u)) { out.write(Base64.decode(f.getString("b64"), Base64.DEFAULT)); }
                }
            } catch (Exception e) { toast("Arkistointi epäonnistui: " + e.getMessage()); }
        }
    }

    private static String explain(Exception e) {
        String m = String.valueOf(e.getMessage());
        if (e instanceof javax.mail.AuthenticationFailedException || m.contains("535") || m.toLowerCase().contains("auth"))
            return "kirjautuminen hylättiin, tarkista sähköposti ja sovelluskohtainen salasana";
        if (e instanceof javax.mail.internet.AddressException) return "virheellinen sähköpostiosoite";
        if (m.contains("UnknownHost") || m.contains("Couldn't connect") || m.contains("timed out")) return "ei verkkoyhteyttä postipalvelimeen";
        return m;
    }

    private void toast(String s) { runOnUiThread(() -> Toast.makeText(this, s, Toast.LENGTH_LONG).show()); }
}
