package com.ultron.assistant;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

public class MainActivity extends Activity {
    private static final String KEY_ALIAS = "ultron_nvidia_api_key";
    private static final String PREFS = "ultron_preferences";
    private static final String HISTORY_KEY = "conversation";
    private static final String DEFAULT_MODEL = "meta/llama-3.1-8b-instruct";
    private static final int BACKGROUND = Color.rgb(17, 18, 26);
    private static final int SURFACE = Color.rgb(29, 30, 42);
    private static final int ACCENT = Color.rgb(139, 124, 255);
    private static final int TEXT = Color.rgb(239, 239, 247);
    private static final int MUTED = Color.rgb(163, 164, 181);

    private final List<ChatMessage> conversation = new ArrayList<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private LinearLayout chatMessages;
    private ScrollView chatScroll;
    private EditText messageInput;
    private Button sendButton;
    private TextView modelLabel;
    private boolean requestInProgress;
    private int chatGeneration;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(BACKGROUND);
        buildScreen();
        loadConversation();
        renderConversation();
    }

    private void buildScreen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BACKGROUND);
        root.setPadding(dp(18), dp(8), dp(18), dp(12));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, dp(8), 0, dp(14));

        LinearLayout titleBlock = new LinearLayout(this);
        titleBlock.setOrientation(LinearLayout.VERTICAL);
        TextView title = label("Ultron AI", 22, TEXT);
        title.setTypeface(null, Typeface.BOLD);
        modelLabel = label(getModel(), 12, MUTED);
        titleBlock.addView(title);
        titleBlock.addView(modelLabel);
        header.addView(titleBlock, new LinearLayout.LayoutParams(0, -2, 1));

        Button keyButton = smallButton("API key");
        keyButton.setOnClickListener(v -> showApiKeyDialog());
        header.addView(keyButton);
        Button newButton = smallButton("New");
        newButton.setOnClickListener(v -> startNewChat());
        header.addView(newButton);
        root.addView(header);

        chatScroll = new ScrollView(this);
        chatScroll.setFillViewport(true);
        chatMessages = new LinearLayout(this);
        chatMessages.setOrientation(LinearLayout.VERTICAL);
        chatMessages.setPadding(0, dp(8), 0, dp(12));
        chatScroll.addView(chatMessages);
        root.addView(chatScroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout composer = new LinearLayout(this);
        composer.setGravity(Gravity.BOTTOM);
        composer.setPadding(dp(8), dp(5), dp(5), dp(5));
        composer.setBackground(roundRect(SURFACE, dp(18)));
        messageInput = new EditText(this);
        messageInput.setTextColor(TEXT);
        messageInput.setHintTextColor(MUTED);
        messageInput.setHint("Message Ultron...");
        messageInput.setTextSize(16);
        messageInput.setPadding(dp(10), dp(10), dp(10), dp(10));
        messageInput.setBackgroundColor(Color.TRANSPARENT);
        messageInput.setMinLines(1);
        messageInput.setMaxLines(5);
        messageInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        messageInput.setImeOptions(EditorInfo.IME_ACTION_SEND);
        messageInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendMessage();
                return true;
            }
            return false;
        });
        composer.addView(messageInput, new LinearLayout.LayoutParams(0, -2, 1));
        sendButton = new Button(this);
        sendButton.setText("Send");
        sendButton.setTextColor(Color.WHITE);
        sendButton.setAllCaps(false);
        sendButton.setBackground(roundRect(ACCENT, dp(14)));
        sendButton.setOnClickListener(v -> sendMessage());
        composer.addView(sendButton, new LinearLayout.LayoutParams(-2, dp(48)));
        root.addView(composer);

        setContentView(root);
    }

    private void renderConversation() {
        chatMessages.removeAllViews();
        if (conversation.isEmpty()) {
            TextView welcome = label("Namaste! Main Ultron AI hoon. Kuch bhi poochhein.", 16, MUTED);
            welcome.setGravity(Gravity.CENTER);
            welcome.setPadding(dp(24), dp(24), dp(24), dp(24));
            chatMessages.addView(welcome, new LinearLayout.LayoutParams(-1, -1));
            return;
        }
        for (ChatMessage message : conversation) {
            addBubble(message.role, message.content);
        }
        scrollToBottom();
    }

    private void addBubble(String role, String content) {
        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setGravity("user".equals(role) ? Gravity.END : Gravity.START);
        wrapper.setPadding(0, dp(5), 0, dp(5));

        TextView roleLabel = label("user".equals(role) ? "Aap" : "Ultron", 12, MUTED);
        roleLabel.setPadding(dp(10), 0, dp(10), dp(3));
        wrapper.addView(roleLabel);

        TextView bubble = label(content, 16, TEXT);
        bubble.setPadding(dp(14), dp(10), dp(14), dp(10));
        bubble.setBackground(roundRect("user".equals(role)
                ? Color.rgb(57, 51, 96) : SURFACE, dp(16)));
        wrapper.addView(bubble, new LinearLayout.LayoutParams(
                Math.min(getResources().getDisplayMetrics().widthPixels - dp(56), dp(420)), -2));
        chatMessages.addView(wrapper);
    }

    private void sendMessage() {
        if (requestInProgress) {
            return;
        }
        String text = messageInput.getText().toString().trim();
        if (text.isEmpty()) {
            return;
        }
        String apiKey;
        try {
            apiKey = readApiKey();
        } catch (Exception e) {
            showError("Saved API key read nahi ho saki. Settings se key dobara save karein.");
            return;
        }
        if (apiKey.isEmpty()) {
            showApiKeyDialog();
            return;
        }

        conversation.add(new ChatMessage("user", text));
        saveConversation();
        messageInput.setText("");
        addBubble("user", text);
        TextView waiting = label("Soch raha hoon...", 14, MUTED);
        waiting.setPadding(dp(10), dp(10), dp(10), dp(10));
        chatMessages.addView(waiting);
        scrollToBottom();
        requestInProgress = true;
        sendButton.setEnabled(false);

        List<ChatMessage> requestMessages = new ArrayList<>(conversation);
        int requestGeneration = chatGeneration;
        executor.execute(() -> {
            try {
                String answer = requestNvidia(apiKey, getModel(), requestMessages);
                runOnUiThread(() -> {
                    if (requestGeneration != chatGeneration) {
                        return;
                    }
                    chatMessages.removeView(waiting);
                    conversation.add(new ChatMessage("assistant", answer));
                    saveConversation();
                    addBubble("assistant", answer);
                    requestInProgress = false;
                    sendButton.setEnabled(true);
                    scrollToBottom();
                });
            } catch (Exception e) {
                String message = e.getMessage() == null ? "Unknown error" : e.getMessage();
                runOnUiThread(() -> {
                    if (requestGeneration != chatGeneration) {
                        return;
                    }
                    chatMessages.removeView(waiting);
                    showError(message);
                    requestInProgress = false;
                    sendButton.setEnabled(true);
                });
            }
        });
    }

    private String requestNvidia(String apiKey, String model, List<ChatMessage> messages)
            throws Exception {
        HttpURLConnection connection = null;
        try {
            URL url = new URL("https://integrate.api.nvidia.com/v1/chat/completions");
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(90000);
            connection.setRequestProperty("Authorization", "Bearer " + apiKey);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setDoOutput(true);

            JSONArray messageArray = new JSONArray();
            int first = Math.max(0, messages.size() - 20);
            for (int i = first; i < messages.size(); i++) {
                ChatMessage message = messages.get(i);
                JSONObject item = new JSONObject();
                item.put("role", message.role);
                item.put("content", message.content);
                messageArray.put(item);
            }
            JSONObject body = new JSONObject();
            body.put("model", model);
            body.put("messages", messageArray);
            body.put("temperature", 0.7);
            body.put("max_tokens", 2048);

            byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(bytes);
            }

            int status = connection.getResponseCode();
            InputStream response = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            String responseText = readAll(response);
            if (status < 200 || status >= 300) {
                throw new Exception("NVIDIA API (" + status + "): " + responseText);
            }
            JSONObject result = new JSONObject(responseText);
            String answer = result.getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content")
                    .trim();
            if (answer.isEmpty()) {
                throw new Exception("NVIDIA API ne khaali jawab diya.");
            }
            return answer;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private String readAll(InputStream input) throws Exception {
        if (input == null) {
            return "No response body";
        }
        try (InputStream stream = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = stream.read(buffer)) != -1) {
                output.write(buffer, 0, count);
                if (output.size() > 16000) {
                    break;
                }
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private void showApiKeyDialog() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHint("nvapi-...");
        input.setTextColor(TEXT);
        input.setHintTextColor(MUTED);
        input.setPadding(dp(16), dp(12), dp(16), dp(12));
        new AlertDialog.Builder(this)
                .setTitle("NVIDIA API key")
                .setMessage("Key is device par Android Keystore se encrypted rahegi.")
                .setView(input)
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Model", (dialog, which) -> showModelDialog())
                .setPositiveButton("Save", (dialog, which) -> {
                    String key = input.getText().toString().trim();
                    if (key.isEmpty()) {
                        showError("API key khaali nahi ho sakti.");
                        return;
                    }
                    try {
                        saveApiKey(key);
                        Toast.makeText(this, "API key encrypted form mein save ho gayi", Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        showError("API key save nahi ho saki: " + e.getMessage());
                    }
                })
                .show();
    }

    private void showModelDialog() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(getModel());
        input.setTextColor(TEXT);
        input.setHintTextColor(MUTED);
        input.setPadding(dp(16), dp(12), dp(16), dp(12));
        new AlertDialog.Builder(this)
                .setTitle("NVIDIA model ID")
                .setMessage("NVIDIA API par available model ID daalein.")
                .setView(input)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (dialog, which) -> {
                    String model = input.getText().toString().trim();
                    if (model.isEmpty()) {
                        showError("Model ID khaali nahi ho sakti.");
                        return;
                    }
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                            .putString("model", model).apply();
                    modelLabel.setText(model);
                })
                .show();
    }

    private void saveApiKey(String value) throws Exception {
        SecretKey key = getOrCreateEncryptionKey();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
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
        byte[] iv = new byte[12];
        if (data.length <= iv.length) {
            throw new Exception("Encrypted key data is invalid.");
        }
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
        return getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString("model", DEFAULT_MODEL);
    }

    private void startNewChat() {
        chatGeneration++;
        requestInProgress = false;
        sendButton.setEnabled(true);
        conversation.clear();
        saveConversation();
        renderConversation();
    }

    private void loadConversation() {
        String serialized = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString(HISTORY_KEY, "[]");
        try {
            JSONArray array = new JSONArray(serialized);
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.getJSONObject(i);
                String role = item.getString("role");
                if ("user".equals(role) || "assistant".equals(role)) {
                    conversation.add(new ChatMessage(role, item.getString("content")));
                }
            }
        } catch (Exception e) {
            conversation.clear();
            showError("Pichhli chat load nahi ho saki.");
        }
    }

    private void saveConversation() {
        try {
            JSONArray array = new JSONArray();
            for (ChatMessage message : conversation) {
                JSONObject item = new JSONObject();
                item.put("role", message.role);
                item.put("content", message.content);
                array.put(item);
            }
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString(HISTORY_KEY, array.toString()).apply();
        } catch (Exception e) {
            showError("Chat history save nahi ho saki.");
        }
    }

    private void showError(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    private void scrollToBottom() {
        chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
    }

    private Button smallButton(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextColor(TEXT);
        button.setTextSize(12);
        button.setAllCaps(false);
        button.setPadding(dp(8), 0, dp(8), 0);
        return button;
    }

    private TextView label(String text, int size, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private android.graphics.drawable.GradientDrawable roundRect(int color, int radius) {
        android.graphics.drawable.GradientDrawable drawable =
                new android.graphics.drawable.GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        return drawable;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onDestroy() {
        executor.shutdown();
        super.onDestroy();
    }

    private static final class ChatMessage {
        final String role;
        final String content;

        ChatMessage(String role, String content) {
            this.role = role;
            this.content = content;
        }
    }
}
