package com.learnmate.app.core.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.learnmate.app.BuildConfig;
import com.learnmate.app.core.utils.AppExecutors;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.Dns;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Shared Gemini REST API client used by Summaries, Flashcards, and Quizzes.
 *
 * Features:
 * - Smartest-free-first model ranking (3.x Flash -> 2.5 Flash -> 3.x Flash-Lite -> 2.5 Flash-Lite -> 2.0 Flash)
 * - Client-side rate-limit protection: 4s minimum spacing + in-flight request guard + 60s per-model cooldown on HTTP 429
 * - IPv4-first DNS (prevents Android Emulator IPv6 stalls)
 * - Disables thinking tokens on 2.5 Flash models for fast, low-token JSON responses
 */
public class GeminiClient {

    private static final String API_BASE = "https://generativelanguage.googleapis.com/v1beta/";
    private static final MediaType JSON_MEDIA_TYPE = MediaType.get("application/json; charset=utf-8");
    private static final int MAX_MODELS_TO_TRY = 4;
    private static final long MIN_REQUEST_INTERVAL_MS = 4_000L;
    private static final long MODEL_RATE_LIMIT_COOLDOWN_MS = 60_000L;

    private static final List<String> DEFAULT_FALLBACK_MODELS = Arrays.asList(
            "models/gemini-2.5-flash",
            "models/gemini-2.5-flash-lite",
            "models/gemini-2.0-flash",
            "models/gemini-2.0-flash-lite"
    );

    private static volatile GeminiClient instance;
    private final OkHttpClient httpClient;
    private final AtomicBoolean requestInFlight = new AtomicBoolean(false);
    private final Map<String, Long> modelCooldownUntil = new ConcurrentHashMap<>();

    private volatile long lastRequestTimestampMs = 0L;
    private volatile List<String> cachedCandidateModels = null;
    private volatile String lastUsedModel = "";

    public static GeminiClient getInstance() {
        if (instance == null) {
            synchronized (GeminiClient.class) {
                if (instance == null) {
                    instance = new GeminiClient();
                }
            }
        }
        return instance;
    }

    private GeminiClient() {
        Dns ipv4FirstDns = hostname -> {
            List<InetAddress> all = Dns.SYSTEM.lookup(hostname);
            List<InetAddress> ordered = new ArrayList<>(all.size());
            for (InetAddress addr : all) {
                if (addr instanceof Inet4Address) ordered.add(addr);
            }
            for (InetAddress addr : all) {
                if (!(addr instanceof Inet4Address)) ordered.add(addr);
            }
            return ordered;
        };

        this.httpClient = new OkHttpClient.Builder()
                .dns(ipv4FirstDns)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(35, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .callTimeout(45, TimeUnit.SECONDS)
                .build();
    }

    public String getLastUsedModel() {
        return lastUsedModel;
    }

    public void generateContent(String prompt, boolean expectJson, AiCallback<String> callback) {
        String apiKey = sanitizeApiKey(BuildConfig.GEMINI_API_KEY);
        if (apiKey.isEmpty() || "YOUR_GEMINI_API_KEY_HERE".equals(apiKey)) {
            postError(callback, "Gemini API key is missing. Add GEMINI_API_KEY to local.properties.");
            return;
        }

        if (!requestInFlight.compareAndSet(false, true)) {
            postError(callback, "An AI request is already running. Please wait a moment.");
            return;
        }

        AppExecutors.getInstance().networkIO().execute(() -> {
            try {
                // Enforce minimum spacing between API calls to stay well within free-tier RPM
                long now = System.currentTimeMillis();
                long elapsed = now - lastRequestTimestampMs;
                if (lastRequestTimestampMs > 0L && elapsed < MIN_REQUEST_INTERVAL_MS) {
                    sleepQuietly(MIN_REQUEST_INTERVAL_MS - elapsed);
                }
                lastRequestTimestampMs = System.currentTimeMillis();

                List<String> candidates = getOrDiscoverModels(apiKey);
                List<String> orderedCandidates = prioritizeAvailableModels(candidates);
                int limit = Math.min(orderedCandidates.size(), MAX_MODELS_TO_TRY);
                List<String> failureLog = new ArrayList<>();

                for (int i = 0; i < limit; i++) {
                    String model = orderedCandidates.get(i);
                    String shortName = model.replace("models/", "");
                    boolean disableThinking = shouldDisableThinking(model);

                    try {
                        ApiCallResult result = executeGenerate(model, apiKey, buildRequestPayload(prompt, expectJson, disableThinking));

                        if (!result.successful && result.code == 400 && disableThinking
                                && result.body.toLowerCase(Locale.US).contains("thinking")) {
                            result = executeGenerate(model, apiKey, buildRequestPayload(prompt, expectJson, false));
                        }

                        if (result.successful) {
                            String text = extractCandidateText(result.body);
                            if (text != null && !text.trim().isEmpty()) {
                                lastUsedModel = shortName;
                                modelCooldownUntil.remove(model);
                                String cleaned = expectJson ? stripCodeFences(text) : text.trim();
                                AppExecutors.getInstance().mainThread().execute(() -> callback.onSuccess(cleaned));
                                return;
                            }
                            failureLog.add(shortName + ": empty response");
                        } else {
                            String errMsg = extractErrorMessage(result.body);
                            if (result.code == 401 || result.code == 403) {
                                postError(callback, "Gemini API auth error (" + result.code + "): " + errMsg);
                                return;
                            }
                            if (result.code == 429) {
                                modelCooldownUntil.put(model, System.currentTimeMillis() + MODEL_RATE_LIMIT_COOLDOWN_MS);
                            }
                            failureLog.add(shortName + ": HTTP " + result.code);

                            if ((result.code == 503 || result.code == 429) && i < limit - 1) {
                                sleepQuietly(1000);
                            }
                        }
                    } catch (IOException e) {
                        failureLog.add(shortName + ": " + (e.getMessage() != null ? e.getMessage() : "timeout"));
                        if (i < limit - 1) {
                            sleepQuietly(700);
                        }
                    } catch (Exception e) {
                        failureLog.add(shortName + ": " + e.getMessage());
                    }
                }

                postError(callback, "AI request failed across fallback models (" + String.join(", ", failureLog) + "). Please try again shortly.");
            } finally {
                requestInFlight.set(false);
            }
        });
    }

    private List<String> prioritizeAvailableModels(List<String> candidates) {
        long now = System.currentTimeMillis();
        List<String> ready = new ArrayList<>();
        List<String> cooling = new ArrayList<>();
        for (String model : candidates) {
            Long until = modelCooldownUntil.get(model);
            if (until != null && until > now) {
                cooling.add(model);
            } else {
                ready.add(model);
            }
        }
        ready.addAll(cooling);
        return ready;
    }

    private ApiCallResult executeGenerate(String modelPath, String apiKey, JsonObject payload) throws IOException {
        String normalizedModel = modelPath.startsWith("models/") ? modelPath : "models/" + modelPath;
        RequestBody body = RequestBody.create(payload.toString(), JSON_MEDIA_TYPE);
        Request request = new Request.Builder()
                .url(API_BASE + normalizedModel + ":generateContent")
                .addHeader("x-goog-api-key", apiKey)
                .addHeader("Content-Type", "application/json")
                .post(body)
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseStr = response.body() != null ? response.body().string() : "";
            return new ApiCallResult(response.isSuccessful(), response.code(), responseStr);
        }
    }

    private List<String> getOrDiscoverModels(String apiKey) {
        if (cachedCandidateModels != null && !cachedCandidateModels.isEmpty()) {
            return new ArrayList<>(cachedCandidateModels);
        }

        List<String> discovered = discoverTextModels(apiKey);
        if (!discovered.isEmpty()) {
            cachedCandidateModels = discovered;
            return new ArrayList<>(discovered);
        }
        return new ArrayList<>(DEFAULT_FALLBACK_MODELS);
    }

    /**
     * Queries /v1beta/models and ranks free-tier text models smartest-first:
     * 3.x Flash -> 2.5 Flash -> 3.x Flash-Lite -> 2.5 Flash-Lite -> 2.0 Flash -> other Gemini Flash.
     */
    private List<String> discoverTextModels(String apiKey) {
        Request request = new Request.Builder()
                .url(API_BASE + "models")
                .addHeader("x-goog-api-key", apiKey)
                .get()
                .build();

        List<String> flash3 = new ArrayList<>();
        List<String> flash25 = new ArrayList<>();
        List<String> flashLite3 = new ArrayList<>();
        List<String> flashLite25 = new ArrayList<>();
        List<String> flashOther = new ArrayList<>();

        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) return new ArrayList<>();
            String body = response.body().string();
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            if (!root.has("models")) return new ArrayList<>();

            for (JsonElement el : root.getAsJsonArray("models")) {
                JsonObject m = el.getAsJsonObject();
                if (!m.has("name") || !supportsGenerateContent(m)) continue;

                String name = m.get("name").getAsString();
                String lower = name.toLowerCase(Locale.US);

                if (!lower.contains("gemini")
                        || !lower.contains("flash")
                        || lower.contains("embedding")
                        || lower.contains("tts")
                        || lower.contains("image")
                        || lower.contains("audio")
                        || lower.contains("vision")
                        || lower.contains("robotics")
                        || lower.contains("computer-use")
                        || lower.contains("deep-research")
                        || lower.contains("exp")) {
                    continue;
                }

                boolean isLite = lower.contains("lite");
                boolean isPreview = lower.contains("preview");
                if (lower.contains("gemini-3") && !isLite) {
                    flash3.add(name);
                } else if (lower.contains("gemini-2.5") && !isLite && !isPreview) {
                    flash25.add(name);
                } else if (lower.contains("gemini-3") && isLite) {
                    flashLite3.add(name);
                } else if (lower.contains("gemini-2.5") && isLite && !isPreview) {
                    flashLite25.add(name);
                } else if (!isPreview) {
                    flashOther.add(name);
                }
            }
        } catch (Exception ignored) {
            return new ArrayList<>();
        }

        // Prefer higher version strings within each tier (e.g. 3.1 before 3.0)
        Collections.sort(flash3, Collections.reverseOrder());
        Collections.sort(flashLite3, Collections.reverseOrder());

        Set<String> ordered = new LinkedHashSet<>();
        ordered.addAll(flash3);
        ordered.addAll(flash25);
        ordered.addAll(flashLite3);
        ordered.addAll(flashLite25);
        ordered.addAll(flashOther);
        return new ArrayList<>(ordered);
    }

    private boolean shouldDisableThinking(String modelName) {
        String lower = modelName.toLowerCase(Locale.US);
        return lower.contains("2.5") && lower.contains("flash");
    }

    private boolean supportsGenerateContent(JsonObject modelObj) {
        if (!modelObj.has("supportedGenerationMethods")) return false;
        JsonArray methods = modelObj.getAsJsonArray("supportedGenerationMethods");
        for (JsonElement el : methods) {
            if ("generateContent".equals(el.getAsString())) {
                return true;
            }
        }
        return false;
    }

    private String sanitizeApiKey(String raw) {
        if (raw == null) return "";
        String key = raw.trim();
        if ((key.startsWith("\"") && key.endsWith("\"")) || (key.startsWith("'") && key.endsWith("'"))) {
            key = key.substring(1, key.length() - 1).trim();
        }
        return key;
    }

    private JsonObject buildRequestPayload(String prompt, boolean expectJson, boolean disableThinking) {
        JsonObject textPart = new JsonObject();
        textPart.addProperty("text", prompt);

        JsonArray parts = new JsonArray();
        parts.add(textPart);

        JsonObject content = new JsonObject();
        content.add("parts", parts);

        JsonArray contents = new JsonArray();
        contents.add(content);

        JsonObject payload = new JsonObject();
        payload.add("contents", contents);

        JsonObject generationConfig = new JsonObject();
        generationConfig.addProperty("temperature", expectJson ? 0.3 : 0.6);
        generationConfig.addProperty("maxOutputTokens", 1536);
        if (expectJson) {
            generationConfig.addProperty("responseMimeType", "application/json");
        }
        if (disableThinking) {
            JsonObject thinkingConfig = new JsonObject();
            thinkingConfig.addProperty("thinkingBudget", 0);
            generationConfig.add("thinkingConfig", thinkingConfig);
        }
        payload.add("generationConfig", generationConfig);

        return payload;
    }

    private String extractCandidateText(String responseJson) {
        JsonObject root = JsonParser.parseString(responseJson).getAsJsonObject();
        if (!root.has("candidates")) return null;
        JsonArray candidates = root.getAsJsonArray("candidates");
        if (candidates == null || candidates.isEmpty()) return null;

        JsonObject firstCandidate = candidates.get(0).getAsJsonObject();
        if (!firstCandidate.has("content")) return null;
        JsonObject content = firstCandidate.getAsJsonObject("content");
        if (!content.has("parts")) return null;
        JsonArray parts = content.getAsJsonArray("parts");
        if (parts == null || parts.isEmpty()) return null;

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            JsonObject part = parts.get(i).getAsJsonObject();
            if (part.has("text")) {
                sb.append(part.get("text").getAsString());
            }
        }
        return sb.toString();
    }

    private String extractErrorMessage(String responseJson) {
        try {
            JsonObject root = JsonParser.parseString(responseJson).getAsJsonObject();
            if (root.has("error") && root.getAsJsonObject("error").has("message")) {
                return root.getAsJsonObject("error").get("message").getAsString();
            }
        } catch (Exception ignored) {
        }
        return "Request failed";
    }

    private String stripCodeFences(String raw) {
        String trimmed = raw.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline != -1) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
        }
        return trimmed.trim();
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private void postError(AiCallback<String> callback, String message) {
        AppExecutors.getInstance().mainThread().execute(() -> callback.onError(message));
    }

    private static class ApiCallResult {
        final boolean successful;
        final int code;
        final String body;

        ApiCallResult(boolean successful, int code, String body) {
            this.successful = successful;
            this.code = code;
            this.body = body;
        }
    }
}
