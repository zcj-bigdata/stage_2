package com.zcj.control;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Small HTTP client used by the Control Module to call the internal APIs.
 * A timeout or a connection error is thrown as an IOException
 * ({@link java.net.http.HttpTimeoutException} for timeouts); every HTTP answer,
 * including 4xx and 5xx, is returned as a {@link Reply}.
 */
public class ServiceClient {

    /** Status code and JSON body of an answer. The body is empty if it was not a JSON object. */
    public record Reply(int status, JsonObject body) {

        public boolean ok() {
            return status >= 200 && status < 300;
        }

        /** Field of the body as text, or null. */
        public String field(String name) {
            JsonElement value = body.get(name);
            return value == null || value.isJsonNull() ? null : value.getAsString();
        }

        /** "409 rebuild_in_progress: ..." for the logs and the failed_books file. */
        public String describe() {
            String error = field("error");
            String message = field("message");
            StringBuilder text = new StringBuilder(String.valueOf(status));
            if (error != null) {
                text.append(' ').append(error);
            }
            if (message != null) {
                text.append(": ").append(message);
            }
            return text.toString();
        }
    }

    /** Used only if a request was built without a timeout. */
    static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(60);

    private final HttpClient client;

    public ServiceClient() {
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    public Reply post(String url, Duration timeout) throws IOException, InterruptedException {
        return send(HttpRequest.newBuilder(URI.create(url))
                .timeout(timeout)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build());
    }

    public Reply get(String url, Duration timeout) throws IOException, InterruptedException {
        return send(HttpRequest.newBuilder(URI.create(url))
                .timeout(timeout)
                .GET()
                .build());
    }

    /**
     * Sends the request and waits for the complete answer, body included, for at most the
     * request timeout. On Java 17, {@link HttpRequest.Builder#timeout} only bounds the wait
     * for the status line and headers: a service that sends its headers and then stalls
     * in the body would block the caller forever. The deadline is therefore enforced on
     * the future that completes when the whole body has been read; when it expires the
     * exchange is cancelled and an {@link HttpTimeoutException} is thrown, as before.
     */
    private Reply send(HttpRequest request) throws IOException, InterruptedException {
        Duration timeout = request.timeout().orElse(DEFAULT_TIMEOUT);
        CompletableFuture<HttpResponse<String>> future =
                client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        HttpResponse<String> response;
        try {
            response = future.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new HttpTimeoutException("No complete response from " + request.uri() + " within " + timeout);
        } catch (InterruptedException e) {
            future.cancel(true);
            throw e;
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException io) {
                throw io;
            }
            throw new IOException("Request to " + request.uri() + " failed", cause);
        }
        return new Reply(response.statusCode(), parse(response.body()));
    }

    private static JsonObject parse(String text) {
        try {
            JsonElement element = JsonParser.parseString(text == null ? "" : text);
            return element != null && element.isJsonObject() ? element.getAsJsonObject() : new JsonObject();
        } catch (JsonParseException | IllegalStateException e) {
            return new JsonObject();
        }
    }
}
