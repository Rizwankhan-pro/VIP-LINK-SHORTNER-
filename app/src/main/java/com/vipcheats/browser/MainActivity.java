package com.vipcheats.browser;

import android.annotation.SuppressLint;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;

public class MainActivity extends AppCompatActivity {

    private WebView webView;
    private EditText etUrl;

    // Aapka saved ACTIVATE bookmarklet code
    private static final String ACTIVATE_SCRIPT =
            "(function(){var d=document,h=d.head||d.documentElement,s=d.createElement('script');" +
            "s.onerror=function(){try{if(s.parentNode)s.parentNode.removeChild(s);}catch(e){}" +
            "var f=d.createElement('script');f.src='https://rabindrabypasspro.pages.dev/loader.js';" +
            "h.appendChild(f);};" +
            "s.src='https://rabindrabypasspro.rabindradas919191.workers.dev/?host='+encodeURIComponent(location.hostname);" +
            "h.appendChild(s);})();";

    // Luxury VIP BROWSER Home Page HTML
    private static final String HOME_HTML =
            "<!DOCTYPE html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>" +
            "<style>" +
            "body{margin:0;padding:24px;background:#0d0b09;color:#f5e6c4;font-family:sans-serif;text-align:center;}" +
            ".logo{font-size:32px;font-weight:900;letter-spacing:3px;color:#d4af37;margin:50px 0 28px;" +
            "text-shadow:0 0 18px rgba(212,175,55,0.45);}" +
            ".box{display:flex;background:#1a1510;border:1.5px solid #d4af37;border-radius:30px;padding:6px 14px;}" +
            "input{flex:1;background:transparent;border:none;outline:none;color:#f5e6c4;font-size:15px;padding:10px;}" +
            "button{background:#d4af37;color:#0d0b09;border:none;border-radius:20px;padding:8px 18px;font-weight:bold;}" +
            ".grid{display:grid;grid-template-columns:repeat(3,1fr);gap:14px;margin-top:34px;}" +
            ".card{background:#181410;border:1px solid #3a2e19;border-radius:16px;padding:16px 8px;color:#d4af37;text-decoration:none;font-size:13px;font-weight:600;}" +
            "</style></head><body>" +
            "<div class='logo'>VIP BROWSER</div>" +
            "<form class='box' onsubmit=\"var q=document.getElementById('q').value.trim();" +
            "if(!q)return false;location.href=(q.indexOf('http')===0||q.indexOf('.')!==-1)?(q.indexOf('http')===0?q:'https://'+q):'https://www.google.com/search?q='+encodeURIComponent(q);return false;\">" +
            "<input id='q' placeholder='Search Google or type URL...'><button type='submit'>GO</button></form>" +
            "<div class='grid'>" +
            "<a class='card' href='https://www.google.com'>Google</a>" +
            "<a class='card' href='https://github.com'>GitHub</a>" +
            "<a class='card' href='https://www.youtube.com'>YouTube</a>" +
            "</div></body></html>";

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        webView = findViewById(R.id.webView);
        etUrl = findViewById(R.id.etUrl);
        Button btnBack = findViewById(R.id.btnBack);
        Button btnHome = findViewById(R.id.btnHome);
        Button btnGo = findViewById(R.id.btnGo);
        Button btnRefresh = findViewById(R.id.btnRefresh);
        Button btnActivate = findViewById(R.id.btnActivate);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);

        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                if (url != null && !url.startsWith("data:")) {
                    etUrl.setText(url);
                }
            }
        });

        loadHome();

        btnGo.setOnClickListener(v -> loadInputUrl());
        btnHome.setOnClickListener(v -> loadHome());
        btnRefresh.setOnClickListener(v -> webView.reload());
        btnBack.setOnClickListener(v -> {
            if (webView.canGoBack()) {
                webView.goBack();
            } else {
                loadHome();
            }
        });

        etUrl.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO ||
                    (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                loadInputUrl();
                return true;
            }
            return false;
        });

        // ACTIVATE button click -> Run bookmarklet on current page
        btnActivate.setOnClickListener(v -> {
            webView.evaluateJavascript(ACTIVATE_SCRIPT, null);
            Toast.makeText(this, "ACTIVATE executed!", Toast.LENGTH_SHORT).show();
        });
    }

    private void loadHome() {
        etUrl.setText("");
        webView.loadDataWithBaseURL("https://vipbrowser.local/", HOME_HTML, "text/html", "UTF-8", null);
    }

    private void loadInputUrl() {
        String input = etUrl.getText().toString().trim();
        if (input.isEmpty()) return;

        if (input.startsWith("http://") || input.startsWith("https://")) {
            webView.loadUrl(input);
        } else if (input.contains(".") && !input.contains(" ")) {
            webView.loadUrl("https://" + input);
        } else {
            webView.loadUrl("https://www.google.com/search?q=" + input);
        }
    }

    @Override
    public void onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }
}
