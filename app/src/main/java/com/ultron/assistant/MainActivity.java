package com.ultron.assistant;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    private static final int SAVE_PAPER_REQUEST = 15;
    private WebView webView;
    private String pendingPaper;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.rgb(7, 21, 46));
        getWindow().setNavigationBarColor(Color.rgb(7, 21, 46));

        webView = new WebView(this);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setDomStorageEnabled(true);
        webView.getSettings().setAllowFileAccess(true);
        webView.getSettings().setAllowContentAccess(true);
        webView.getSettings().setAllowFileAccessFromFileURLs(false);
        webView.getSettings().setAllowUniversalAccessFromFileURLs(false);
        webView.addJavascriptInterface(new PaperBridge(), "Native");
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if ("file".equals(uri.getScheme())
                        && uri.getPath() != null
                        && uri.getPath().startsWith("/android_asset/")) {
                    return false;
                }
                return true;
            }
        });
        setContentView(webView);
        webView.loadUrl("file:///android_asset/index.html");
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != SAVE_PAPER_REQUEST) {
            return;
        }
        if (resultCode == RESULT_OK && data != null && data.getData() != null) {
            try (OutputStream output = getContentResolver().openOutputStream(data.getData())) {
                if (output == null) {
                    throw new java.io.IOException("Could not open the selected file.");
                }
                output.write((pendingPaper == null ? "" : pendingPaper)
                        .getBytes(StandardCharsets.UTF_8));
                Toast.makeText(this, "Question paper saved.", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "Could not save the question paper.", Toast.LENGTH_LONG).show();
            }
        }
        pendingPaper = null;
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.removeJavascriptInterface("Native");
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    private void saveTextFile(String contents, String filename) {
        if (contents == null || contents.length() > 1_000_000) {
            Toast.makeText(this, "Question paper is too large to save.", Toast.LENGTH_LONG).show();
            return;
        }
        pendingPaper = contents;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE,
                filename == null || filename.isEmpty() ? "studysena-paper.txt" : filename);
        try {
            startActivityForResult(intent, SAVE_PAPER_REQUEST);
        } catch (ActivityNotFoundException e) {
            pendingPaper = null;
            Toast.makeText(this, "No file picker is available on this device.", Toast.LENGTH_LONG).show();
        }
    }

    private final class PaperBridge {
        @JavascriptInterface
        public void saveTextFile(String contents, String filename) {
            runOnUiThread(() -> MainActivity.this.saveTextFile(contents, filename));
        }
    }
}
