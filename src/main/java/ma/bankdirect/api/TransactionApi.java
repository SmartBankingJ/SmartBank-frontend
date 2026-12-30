package ma.bankdirect.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** HTTP client for transfer execution and paginated transaction history. */
public final class TransactionApi {
    public static final TransactionApi INSTANCE = new TransactionApi();

    public record TransferReceipt(String reference, BigDecimal amount, BigDecimal newBalance, String executedAt) {}

    public record TransactionRow(long id, long accountId, String type, String direction,
                                 BigDecimal amount, BigDecimal balanceAfter, String label,
                                 String reference, String counterpartRib, String status, LocalDateTime createdAt) {}

    public record TransactionsPage(List<TransactionRow> transactions, long page, int pageSize, long totalCount) {}

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    private final String base = AuthApi.INSTANCE.baseUrl();

    private TransactionApi() {}

    public TransferReceipt transfer(String token, long fromAccountId, String toRib,
                                    BigDecimal amount, String label) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("fromAccountId", fromAccountId);
        payload.put("toRib", toRib);
        payload.put("amount", amount);
        if (label != null && !label.isBlank()) {
            payload.put("label", label.trim());
        }

        HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/transactions/transfers"))
                .timeout(Duration.ofSeconds(12))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.ofString(new com.google.gson.Gson().toJson(payload), StandardCharsets.UTF_8))
                .build();

        JsonObject json = send(request, 201, "Impossible d'effectuer le virement.");
        return new TransferReceipt(
                text(json, "reference"),
                json.get("amount").getAsBigDecimal(),
                json.get("newBalance").getAsBigDecimal(),
                text(json, "executedAt"));
    }

    public TransactionsPage list(String token, long page, int pageSize) {
        long safePage = Math.max(1, page);
        int safeSize = Math.max(1, Math.min(100, pageSize));
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create(base + "/transactions?page=" + safePage + "&pageSize=" + safeSize))
                .timeout(Duration.ofSeconds(12))
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + token)
                .GET()
                .build();

        JsonObject json = send(request, 200, "Impossible de charger l'historique des transactions.");
        List<TransactionRow> rows = new ArrayList<>();
        JsonArray array = json.getAsJsonArray("transactions");
        if (array != null) {
            for (JsonElement element : array) {
                JsonObject t = element.getAsJsonObject();
                String createdAt = text(t, "createdAt");
                rows.add(new TransactionRow(
                        t.get("id").getAsLong(),
                        t.get("accountId").getAsLong(),
                        text(t, "type"),
                        text(t, "direction"),
                        t.get("amount").getAsBigDecimal(),
                        t.get("balanceAfter").getAsBigDecimal(),
                        text(t, "label"),
                        text(t, "reference"),
                        text(t, "counterpartRib"),
                        text(t, "status"),
                        createdAt.isEmpty() ? null : LocalDateTime.parse(createdAt)));
            }
        }
        return new TransactionsPage(
                List.copyOf(rows),
                json.get("page").getAsLong(),
                json.get("pageSize").getAsInt(),
                json.get("totalCount").getAsLong());
    }

    private JsonObject send(HttpRequest request, int expectedStatus, String unavailableMessage) {
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
            if (response.statusCode() != expectedStatus) {
                String code = json.has("code") ? json.get("code").getAsString() : "API_ERROR";
                String message = json.has("message")
                        ? json.get("message").getAsString()
                        : "Le service ne peut pas traiter cette demande.";
                throw new AuthApi.Failure(response.statusCode(), code, message);
            }
            return json;
        } catch (java.io.IOException e) {
            throw new AuthApi.Failure(503, "UNAVAILABLE", unavailableMessage);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AuthApi.Failure(503, "INTERRUPTED", "Opération interrompue.");
        } catch (IllegalStateException | com.google.gson.JsonParseException e) {
            throw new AuthApi.Failure(502, "INVALID_RESPONSE", "Réponse du service invalide.");
        }
    }

    private static String text(JsonObject object, String name) {
        JsonElement value = object.get(name);
        return value == null || value.isJsonNull() ? "" : value.getAsString();
    }
}
