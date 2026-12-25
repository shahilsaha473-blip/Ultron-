package com.ultron.assistant;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.view.ViewGroup;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Locale;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public class MainActivity extends Activity {
    private static final String KEY_ALIAS = "ultron_nvidia_api_key";
    private static final String PREFS = "ultron_preferences";
    private static final String DEFAULT_MODEL = "nvidia/nemotron-3.5-lightning-30b-a3b";
    private static final String RETIRED_MODEL = "nvidia/nemotron-3-super-120b-a12b";
    private static final int FILE_CHOOSER_REQUEST = 12;
    private static final int SAVE_PAPER_REQUEST = 15;
    private static final int LOCATION_PERMISSION_REQUEST = 13;
    private static final int AUDIO_PERMISSION_REQUEST = 14;

    private final ExecutorService requests = Executors.newSingleThreadExecutor();
    private WebView webView;
    private TextToSpeech textToSpeech;
    private boolean textToSpeechReady;
    private SpeechRecognizer speechRecognizer;
    private ValueCallback<Uri[]> fileCallback;
    private GeolocationPermissions.Callback locationCallback;
    private String locationOrigin;
    private String pendingSpeechLanguage;
    private String pendingPaper;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.rgb(7, 11, 22));
        getWindow().setNavigationBarColor(Color.rgb(7, 11, 22));
        textToSpeech = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                textToSpeechReady = true;
                selectVoice("", Locale.getDefault());
                refreshAvailableVoices();
            } else {
                runOnUiThread(() -> Toast.makeText(this,
                        "Device text-to-speech could not be started.", Toast.LENGTH_LONG).show());
            }
        });

        webView = new WebView(this);
        webView.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setMediaPlaybackRequiresUserGesture(false);
        webView.addJavascriptInterface(new NativeBridge(), "Native");
        webView.setWebChromeClient(new AppChromeClient());
        webView.setWebViewClient(new AppWebViewClient());
        setContentView(webView);
        webView.loadUrl("file:///android_asset/index.html");
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == SAVE_PAPER_REQUEST) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                try (OutputStream output = getContentResolver().openOutputStream(data.getData())) {
                    if (output == null) {
                        throw new java.io.IOException("Could not open the selected file.");
                    }
                    output.write((pendingPaper == null ? "" : pendingPaper)
                            .getBytes(StandardCharsets.UTF_8));
                    showMessage("Question paper saved.");
                } catch (Exception e) {
                    showMessage("Could not save the question paper: " + e.getMessage());
                }
            }
            pendingPaper = null;
            return;
        }
        if (requestCode != FILE_CHOOSER_REQUEST || fileCallback == null) {
            return;
        }
        Uri[] results = resultCode == RESULT_OK && data != null
                ? WebChromeClient.FileChooserParams.parseResult(resultCode, data) : null;
        fileCallback.onReceiveValue(results);
        fileCallback = null;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == AUDIO_PERMISSION_REQUEST) {
            boolean granted = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (granted) {
                startSpeechRecognition(pendingSpeechLanguage);
            } else {
                notifySpeechState("idle", "permission_denied");
            }
            return;
        }
        if (requestCode == LOCATION_PERMISSION_REQUEST && locationCallback != null) {
            boolean granted = false;
            for (int result : grantResults) {
                granted |= result == PackageManager.PERMISSION_GRANTED;
            }
            locationCallback.invoke(locationOrigin, granted, false);
            locationCallback = null;
            locationOrigin = null;
        }
    }

    private void showSettings() {
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (20 * getResources().getDisplayMetrics().density);
        fields.setPadding(padding, padding / 2, padding, 0);

        EditText keyInput = new EditText(this);
        keyInput.setSingleLine(true);
        keyInput.setHint("NVIDIA API key");
        keyInput.setInputType(129);
        try {
            String existingKey = readApiKey();
            if (!existingKey.isEmpty()) {
                keyInput.setText(existingKey);
                keyInput.setSelection(existingKey.length());
            }
        } catch (Exception e) {
            showMessage("Saved API key cannot be read. Save it again to continue.");
        }
        fields.addView(keyInput);

        EditText modelInput = new EditText(this);
        modelInput.setSingleLine(true);
        modelInput.setHint("NVIDIA model ID");
        modelInput.setText(getModel());
        fields.addView(modelInput);

        new AlertDialog.Builder(this)
                .setTitle("Ultron settings")
                .setMessage("Your key is encrypted on this device with Android Keystore.")
                .setView(fields)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (dialog, which) -> {
                    String key = keyInput.getText().toString().trim();
                    String model = modelInput.getText().toString().trim();
                    if (key.isEmpty() || model.isEmpty()) {
                        showMessage("Enter both an NVIDIA API key and model ID.");
                        return;
                    }
                    try {
                        saveApiKey(key);
                        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                                .putString("model", model).apply();
                        runJavaScript("if(window.Native){localStorage.removeItem('nvKey');}"
                                + "if(typeof nvModelChanged==='function')nvModelChanged("
                                + JSONObject.quote(model) + ")");
                        showMessage("NVIDIA settings saved.");
                    } catch (Exception e) {
                        showMessage("Could not save the API key: " + e.getMessage());
                    }
                })
                .show();
    }

    private void requestNvidia(String id, String body) {
        final String key;
        try {
            key = readApiKey();
        } catch (Exception e) {
            deliverResponse(id, 0, "Saved API key cannot be decrypted. Please save it again.");
            return;
        }
        if (key.isEmpty()) {
            deliverResponse(id, 401, "Add your NVIDIA API key using the NVIDIA Key button.");
            return;
        }

        requests.execute(() -> {
            HttpURLConnection connection = null;
            int status = 0;
            String responseText;
            try {
                JSONObject requestBody = new JSONObject(body);
                requestBody.put("model", getModel());
                URL url = new URL("https://integrate.api.nvidia.com/v1/chat/completions");
                connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("POST");
                connection.setConnectTimeout(30000);
                connection.setReadTimeout(120000);
                connection.setRequestProperty("Authorization", "Bearer " + key);
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setDoOutput(true);
                byte[] bytes = requestBody.toString().getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(bytes);
                }
                status = connection.getResponseCode();
                InputStream stream = status < 400
                        ? connection.getInputStream() : connection.getErrorStream();
                responseText = readResponse(stream);
            } catch (Exception e) {
                responseText = e.getMessage() == null ? e.toString() : e.getMessage();
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
            deliverResponse(id, status, responseText);
        });
    }

    private String readResponse(InputStream stream) throws Exception {
        if (stream == null) {
            return "The NVIDIA API returned an empty response.";
        }
        try (InputStream input = stream; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
                if (output.size() > 1_000_000) {
                    throw new Exception("The NVIDIA API response exceeded the size limit.");
                }
            }
            return output.toString(StandardCharsets.UTF_8.name());
        }
    }

    private void deliverResponse(String id, int status, String text) {
        if (id == null || !id.matches("[A-Za-z0-9_-]{1,80}")) {
            return;
        }
        String encoded = Base64.encodeToString(
                text.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        runJavaScript("if(window.nvDone)nvDone("
                + JSONObject.quote(id) + "," + status + "," + JSONObject.quote(encoded) + ")");
    }

    private void runJavaScript(String script) {
        runOnUiThread(() -> {
            if (webView != null) {
                webView.evaluateJavascript(script, null);
            }
        });
    }

    private void saveApiKey(String value) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateEncryptionKey());
        byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        data.write(cipher.getIV());
        data.write(encrypted);
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString("api_key", Base64.encodeToString(data.toByteArray(), Base64.NO_WRAP))
                .apply();
    }

    private String readApiKey() throws Exception {
        String stored = getSharedPreferences(PREFS, MODE_PRIVATE).getString("api_key", "");
        if (stored.isEmpty()) {
            return "";
        }
        byte[] data = Base64.decode(stored, Base64.NO_WRAP);
        if (data.length <= 12) {
            throw new Exception("Encrypted API key data is invalid.");
        }
        byte[] iv = new byte[12];
        System.arraycopy(data, 0, iv, 0, iv.length);
        byte[] encrypted = new byte[data.length - iv.length];
        System.arraycopy(data, iv.length, encrypted, 0, encrypted.length);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateEncryptionKey(), new GCMParameterSpec(128, iv));
        return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
    }

    private SecretKey getOrCreateEncryptionKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        if (keyStore.containsAlias(KEY_ALIAS)) {
            return ((KeyStore.SecretKeyEntry) keyStore.getEntry(KEY_ALIAS, null)).getSecretKey();
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build());
        return generator.generateKey();
    }

    private String getModel() {
        String model = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString("model", DEFAULT_MODEL);
        if (RETIRED_MODEL.equals(model)) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString("model", DEFAULT_MODEL).apply();
            return DEFAULT_MODEL;
        }
        return model;
    }

    private void startSpeechRecognition(String language) {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            notifySpeechState("idle", "unavailable");
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            pendingSpeechLanguage = language;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},
                    AUDIO_PERMISSION_REQUEST);
            return;
        }
        if (speechRecognizer != null) {
            speechRecognizer.destroy();
        }
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
        speechRecognizer.setRecognitionListener(new RecognitionListener() {
            @Override
            public void onReadyForSpeech(Bundle params) {
                notifySpeechState("listening", "");
            }

            @Override
            public void onBeginningOfSpeech() { }

            @Override
            public void onRmsChanged(float rmsdB) { }

            @Override
            public void onBufferReceived(byte[] buffer) { }

            @Override
            public void onEndOfSpeech() { }

            @Override
            public void onError(int error) {
                String reason = error == SpeechRecognizer.ERROR_NO_MATCH
                        || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                        || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                        ? "time_limit" : error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                        ? "upstream_error" : "stopped";
                notifySpeechState("idle", reason);
            }

            @Override
            public void onResults(Bundle results) {
                ArrayList<String> matches = results == null ? null
                        : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (matches != null && !matches.isEmpty()) {
                    runJavaScript("if(window.ultronSpeechFinal)ultronSpeechFinal("
                            + JSONObject.quote(matches.get(0)) + ")");
                }
                notifySpeechState("idle", "time_limit");
            }

            @Override
            public void onPartialResults(Bundle results) {
                ArrayList<String> matches = results == null ? null
                        : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (matches != null && !matches.isEmpty()) {
                    runJavaScript("if(window.ultronSpeechPartial)ultronSpeechPartial("
                            + JSONObject.quote(matches.get(0)) + ")");
                }
            }

            @Override
            public void onEvent(int eventType, Bundle params) { }
        });
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        if (language != null && !language.isEmpty()) {
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, language);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language);
        }
        speechRecognizer.startListening(intent);
    }

    private void notifySpeechState(String state, String reason) {
        runJavaScript("if(window.ultronSpeechState)ultronSpeechState("
                + JSONObject.quote(state) + "," + JSONObject.quote(reason) + ")");
    }

    private void showMessage(String message) {
        runOnUiThread(() -> Toast.makeText(this, message, Toast.LENGTH_LONG).show());
    }

    private void saveTextFile(String contents, String filename) {
        if (contents == null || contents.length() > 1_000_000) {
            showMessage("Question paper is too large to save.");
            return;
        }
        runOnUiThread(() -> {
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
                showMessage("No file picker is available on this device.");
            }
        });
    }

    private String getAvailableVoices() {
        if (!textToSpeechReady || textToSpeech == null) {
            return "[]";
        }
        Set<Voice> available = textToSpeech.getVoices();
        if (available == null) {
            return "[]";
        }
        org.json.JSONArray voices = new org.json.JSONArray();
        for (Voice voice : available) {
            if (voice.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) {
                continue;
            }
            JSONObject item = new JSONObject();
            try {
                item.put("name", voice.getName());
                item.put("lang", voice.getLocale().toLanguageTag());
                item.put("localService", !voice.isNetworkConnectionRequired());
                voices.put(item);
            } catch (org.json.JSONException e) {
                android.util.Log.w("UltronAI", "Could not list a device voice.", e);
            }
        }
        return voices.toString();
    }

    private void selectVoice(String requestedName, Locale locale) {
        if (textToSpeech == null || !textToSpeechReady) {
            return;
        }
        Set<Voice> available = textToSpeech.getVoices();
        if (available == null || available.isEmpty()) {
            textToSpeech.setLanguage(locale);
            return;
        }
        List<Voice> voices = new ArrayList<>(available);
        Voice selected = null;
        if (requestedName != null && !requestedName.isEmpty()) {
            for (Voice voice : voices) {
                if (requestedName.equals(voice.getName())) {
                    selected = voice;
                    break;
                }
            }
        }
        if (selected == null) {
            selected = voices.stream()
                    .filter(voice -> voice.getLocale().getLanguage().equals(locale.getLanguage()))
                    .filter(voice -> !voice.getFeatures()
                            .contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))
                    .sorted(Comparator
                            .comparing(Voice::getQuality, Comparator.reverseOrder())
                            .thenComparingInt(Voice::getLatency)
                            .thenComparing(Voice::isNetworkConnectionRequired))
                    .findFirst()
                    .orElse(null);
        }
        if (selected != null) {
            textToSpeech.setVoice(selected);
            textToSpeech.setLanguage(selected.getLocale());
        } else {
            textToSpeech.setLanguage(locale);
        }
    }

    private void refreshAvailableVoices() {
        runJavaScript("if(window.speechSynthesis&&speechSynthesis.onvoiceschanged)"
                + "speechSynthesis.onvoiceschanged()");
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.removeJavascriptInterface("Native");
            webView.destroy();
            webView = null;
        }
        if (textToSpeech != null) {
            textToSpeech.stop();
            textToSpeech.shutdown();
        }
        if (speechRecognizer != null) {
            speechRecognizer.destroy();
        }
        requests.shutdown();
        super.onDestroy();
    }

    private final class NativeBridge {
        @JavascriptInterface
        public boolean hasApiKey() {
            return !getSharedPreferences(PREFS, MODE_PRIVATE)
                    .getString("api_key", "").isEmpty();
        }

        @JavascriptInterface
        public String getModel() {
            return MainActivity.this.getModel();
        }

        @JavascriptInterface
        public void showSettings() {
            runOnUiThread(MainActivity.this::showSettings);
        }

        @JavascriptInterface
        public void post(String id, String body) {
            requestNvidia(id, body);
        }

        @JavascriptInterface
        public void speak(String text, float rate, float pitch, String language, String voiceName) {
            runOnUiThread(() -> {
                if (textToSpeech == null || !textToSpeechReady) {
                    return;
                }
                Locale locale = Locale.forLanguageTag(language);
                selectVoice(voiceName, locale);
                textToSpeech.setSpeechRate(Math.max(0.5f, Math.min(2f, rate)));
                textToSpeech.setPitch(Math.max(0.5f, Math.min(2f, pitch)));
                textToSpeech.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ultron");
            });
        }

        @JavascriptInterface
        public String getVoices() {
            return getAvailableVoices();
        }

        @JavascriptInterface
        public void stop() {
            runOnUiThread(() -> {
                if (textToSpeech != null) {
                    textToSpeech.stop();
                }
            });
        }

        @JavascriptInterface
        public void startListening(String language) {
            runOnUiThread(() -> startSpeechRecognition(language));
        }

        @JavascriptInterface
        public void stopListening() {
            runOnUiThread(() -> {
                if (speechRecognizer != null) {
                    speechRecognizer.stopListening();
                }

                @JavascriptInterface
                public void saveTextFile(String contents, String filename) {
                    MainActivity.this.saveTextFile(contents, filename);
                }
                notifySpeechState("idle", "stopped");
            });
        }
    }

    private final class AppChromeClient extends WebChromeClient {
        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                         FileChooserParams params) {
            if (fileCallback != null) {
                fileCallback.onReceiveValue(null);
            }
            fileCallback = callback;
            try {
                Intent intent = params.createIntent();
                startActivityForResult(intent, FILE_CHOOSER_REQUEST);
                return true;
            } catch (ActivityNotFoundException e) {
                fileCallback = null;
                callback.onReceiveValue(null);
                showMessage("No photo picker is available on this device.");
                return false;
            }
        }

        @Override
        public void onGeolocationPermissionsShowPrompt(String origin,
                                                        GeolocationPermissions.Callback callback) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M
                    || (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED)
                    || (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED)) {
                callback.invoke(origin, true, false);
                return;
            }
            locationOrigin = origin;
            locationCallback = callback;
            requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
            }, LOCATION_PERMISSION_REQUEST);
        }
    }

    private final class AppWebViewClient extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            if ("file".equals(uri.getScheme())
                    && "/android_asset/index.html".equals(uri.getPath())) {
                return false;
            }
            return openExternalLink(uri);
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            Uri uri = Uri.parse(url);
            if ("file".equals(uri.getScheme())
                    && "/android_asset/index.html".equals(uri.getPath())) {
                return false;
            }
            return openExternalLink(uri);
        }

        private boolean openExternalLink(Uri uri) {
            String scheme = uri.getScheme();
            if (scheme == null || "javascript".equalsIgnoreCase(scheme)
                    || "file".equalsIgnoreCase(scheme)
                    || "content".equalsIgnoreCase(scheme)) {
                return true;
            }
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, uri));
            } catch (ActivityNotFoundException e) {
                showMessage("No app can open this link.");
            }
            return true;
        }
    }
}
