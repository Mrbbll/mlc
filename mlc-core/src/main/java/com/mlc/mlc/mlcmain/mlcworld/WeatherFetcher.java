package com.mlc.mlc.mlcmain.mlcworld;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * 通过 Open-Meteo 免费公共接口异步抓取现实天气。
 */
public final class WeatherFetcher {
    public static final String DEFAULT_ENDPOINT_TEMPLATE =
            "https://api.open-meteo.com/v1/forecast?latitude={lat}&longitude={lon}"
                    + "&current=weather_code,temperature_2m,relative_humidity_2m,precipitation&timezone=auto";

    private final HttpClient httpClient;
    private final URI endpoint;
    private final Duration requestTimeout;

    public WeatherFetcher(MlcWorldConfig config) {
        this.requestTimeout = Duration.ofSeconds(config.requestTimeoutSeconds());
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(requestTimeout)
                .build();
        this.endpoint = buildEndpoint(
                config.endpointTemplate(),
                config.latitude(),
                config.longitude()
        );
    }

    public URI endpoint() {
        return endpoint;
    }

    public CompletableFuture<WeatherState> fetchAsync() {
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(requestTimeout)
                .header("Accept", "application/json")
                .header("User-Agent", "mlc-minecraft-plugin")
                .GET()
                .build();

        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> {
                    int status = response.statusCode();
                    if (status < 200 || status >= 300) {
                        throw new IllegalStateException("天气 API 返回状态码 " + status);
                    }
                    return parseOpenMeteoJson(response.body(), Instant.now());
                });
    }

    static URI buildEndpoint(String customTemplate, double latitude, double longitude) {
        String template = (customTemplate == null || customTemplate.isBlank())
                ? DEFAULT_ENDPOINT_TEMPLATE
                : customTemplate;
        String lat = String.format(Locale.ROOT, "%.4f", latitude);
        String lon = String.format(Locale.ROOT, "%.4f", longitude);
        return URI.create(template.replace("{lat}", lat).replace("{lon}", lon));
    }

    static WeatherState parseOpenMeteoJson(String json, Instant now) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        if (!root.has("current") || !root.get("current").isJsonObject()) {
            throw new IllegalArgumentException("天气 API 响应缺少 current 字段");
        }
        JsonObject current = root.getAsJsonObject("current");
        if (!current.has("weather_code") || current.get("weather_code").isJsonNull()) {
            throw new IllegalArgumentException("天气 API 响应缺少 current.weather_code 字段");
        }
        int wmoCode = current.get("weather_code").getAsInt();
        Double temperatureC = readNullableDouble(current, "temperature_2m");
        Integer humidity = readNullableInt(current, "relative_humidity_2m");
        Double precipitationMm = readNullableDouble(current, "precipitation");
        return WeatherState.fromWmo(wmoCode, temperatureC, humidity, precipitationMm, now);
    }

    private static Double readNullableDouble(JsonObject obj, String key) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsDouble() : null;
    }

    private static Integer readNullableInt(JsonObject obj, String key) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsInt() : null;
    }
}
