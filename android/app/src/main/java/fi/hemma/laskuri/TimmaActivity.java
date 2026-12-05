package fi.hemma.laskuri;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Timma web inside the app. The user logs in himself; PDFs he downloads are handed to the calculator. */
public class TimmaActivity extends Activity {
    static File dir(Activity a) { File d = new File(a.getCacheDir(), "timma"); d.mkdirs(); return d; }

    private WebView web;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        // own WebView data (cookies, storage) so that logging out of Timma can wipe it all without touching the calculator
        try { WebView.setDataDirectorySuffix("timma"); } catch (Exception ignored) { }
        web = new WebView(this);
        setContentView(web);
        if (getActionBar() != null) { getActionBar().setTitle("Laskuri"); getActionBar().setDisplayHomeAsUpEnabled(true); }
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);
        web.addJavascriptInterface(new Object() {
            @JavascriptInterface public void pdf(String name, String b64) {
                try { store(name, Base64.decode(b64, Base64.DEFAULT)); } catch (Exception e) { toast("Lataus epäonnistui"); }
            }
        }, "HemmaTimma");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                if (url.startsWith("http://") || url.startsWith("https://")) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) { }
                return true;
            }
        });
        web.setDownloadListener((url, ua, cd, mime, len) -> {
            String name = URLUtil.guessFileName(url, cd, mime);
            if (!name.toLowerCase().endsWith(".pdf")) name = name.replaceAll("\\.[^.]*$", "") + ".pdf";
            final String fn = name;
            if (url.startsWith("blob:")) {
                web.evaluateJavascript("(async()=>{try{const b=await (await fetch(" + q(url) + ")).blob();"
                        + "const r=new FileReader();r.onload=()=>HemmaTimma.pdf(" + q(fn) + ",r.result.split(',')[1]);r.readAsDataURL(b);}"
                        + "catch(e){HemmaTimma.pdf('','');}})()", null);
            } else if (url.startsWith("data:")) {
                try { store(fn, Base64.decode(url.substring(url.indexOf(',') + 1), Base64.DEFAULT)); } catch (Exception e) { toast("Lataus epäonnistui"); }
            } else {
                new Thread(() -> {
                    try {
                        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                        String ck = CookieManager.getInstance().getCookie(url);
                        if (ck != null) c.setRequestProperty("Cookie", ck);
                        c.setRequestProperty("User-Agent", ua);
                        try (InputStream in = c.getInputStream()) {
                            ByteArrayOutputStream bo = new ByteArrayOutputStream();
                            byte[] buf = new byte[16384]; int n;
                            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                            store(fn, bo.toByteArray());
                        }
                    } catch (Exception e) { toast("Lataus epäonnistui"); }
                }).start();
            }
        });
        File ulos = new File(getFilesDir(), "timma-ulos");
        if (ulos.exists()) {
            ulos.delete();
            android.webkit.WebStorage.getInstance().deleteAllData();
            web.clearCache(true);
            web.clearHistory();
            cm.removeAllCookies(ok -> { cm.flush(); web.loadUrl(getIntent().getStringExtra("url")); });
        } else if (b != null) web.restoreState(b);
        else web.loadUrl(getIntent().getStringExtra("url"));
    }

    private static String q(String s) { return "'" + s.replace("\\", "\\\\").replace("'", "\\'") + "'"; }

    private void toast(String t) { runOnUiThread(() -> Toast.makeText(this, t, Toast.LENGTH_SHORT).show()); }

    private void store(String name, byte[] data) throws Exception {
        if (data.length < 5 || data[0] != '%' || data[1] != 'P' || data[2] != 'D' || data[3] != 'F') { toast("Ei PDF-raportti"); return; }
        if (name == null || name.isEmpty()) name = "timma.pdf";
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        File f = new File(dir(this), System.currentTimeMillis() + "_" + name);
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(data); }
        toast("Lisätty laskuriin: " + name);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); web.saveState(out); }

    @Override
    protected void onPause() { super.onPause(); CookieManager.getInstance().flush(); }

    @Override
    public boolean onOptionsItemSelected(android.view.MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onBackPressed() { if (web.canGoBack()) web.goBack(); else finish(); }
}
