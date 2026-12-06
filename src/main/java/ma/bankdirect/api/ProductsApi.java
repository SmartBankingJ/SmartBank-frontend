package ma.bankdirect.api;

import com.google.gson.*;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

/** Authenticated client for customer Menu data; requests never contain a customer id. */
public final class ProductsApi {
    public static final ProductsApi INSTANCE = new ProductsApi();
    public record Card(long id, long accountId, String maskedNumber, String accountType,
            String status, boolean blocked, Map<String, Boolean> options, Map<String, Integer> limits) {}
    public record AccountDetails(long id, String type, String label, String rib, String iban, String bic,
            String currency, String holder, String address, String bankCode, String branchCode,
            String accountNumber, String ribKey) {}
    public record CheckbookRequest(long id, long accountId, String accountLabel, String chequeType,
            int chequeCount, String status, String reference, String createdAt) {}
    public record OppositionReceipt(long id, long cardId, String maskedNumber, String reference,
            String status, boolean blockedInDemo) {}
    public record RechargeCard(long id, String label, String currency, BigDecimal balance) {}
    public record RechargeHistory(long id, BigDecimal amount, String label, String reference,
            String status, String account, String createdAt) {}

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    private final Gson gson = new Gson();
    private final String base = AuthApi.INSTANCE.baseUrl();
    private ProductsApi() {}

    public List<Card> cards(String token) {
        JsonArray array = send("GET", "/products/cards", token, null).getAsJsonArray("cards");
        List<Card> result = new ArrayList<>();
        for (JsonElement element : array) {
            JsonObject item = element.getAsJsonObject();
            result.add(new Card(number(item,"id"), number(item,"accountId"), value(item,"maskedNumber"),
                    value(item,"accountType"), value(item,"status"), bool(item,"blocked"),
                    booleans(item.getAsJsonObject("options")), integers(item.getAsJsonObject("limits"))));
        }
        return List.copyOf(result);
    }

    public void saveOptions(String token, long cardId, Map<String, Boolean> options) {
        boolean blocked = Boolean.TRUE.equals(options.get("carte.bloquee"));
        Map<String, Boolean> values = new LinkedHashMap<>(options); values.remove("carte.bloquee");
        send("PUT", "/products/cards/" + cardId + "/settings", token, Map.of("blocked", blocked, "options", values));
    }
    public void saveLimits(String token, long cardId, Map<String, Integer> limits) {
        send("PUT", "/products/cards/" + cardId + "/limits", token, Map.of("limits", limits));
    }
    public OppositionReceipt oppose(String token, long cardId, String incidentType, boolean secretLost,
            String date, String time, String city, String country) {
        JsonObject item = send("POST", "/products/cards/" + cardId + "/oppositions", token,
                Map.of("incidentType", incidentType, "secretLost", secretLost, "incidentDate", date,
                        "incidentTime", time, "city", city, "country", country));
        return new OppositionReceipt(number(item,"id"), number(item,"cardId"), value(item,"maskedNumber"),
                value(item,"reference"), value(item,"status"), bool(item,"blockedInDemo"));
    }
    public AccountDetails accountDetails(String token, long accountId) {
        JsonObject item = send("GET", "/products/accounts/" + accountId + "/rib", token, null);
        return new AccountDetails(number(item,"id"), value(item,"type"), value(item,"label"),
                value(item,"rib"), value(item,"iban"), value(item,"bic"), value(item,"currency"),
                value(item,"holder"), value(item,"address"), value(item,"bankCode"), value(item,"branchCode"),
                value(item,"accountNumber"), value(item,"ribKey"));
    }
    public CheckbookRequest createCheckbook(String token, long accountId, String type, int count) {
        JsonObject item = send("POST", "/products/checkbooks", token,
                Map.of("accountId", accountId, "chequeType", type, "chequeCount", count));
        return checkbook(item);
    }
    public List<CheckbookRequest> checkbooks(String token) {
        JsonArray array = send("GET", "/products/checkbooks", token, null).getAsJsonArray("requests");
        List<CheckbookRequest> result = new ArrayList<>(); for (JsonElement item : array) result.add(checkbook(item.getAsJsonObject()));
        return List.copyOf(result);
    }
    public List<RechargeCard> rechargeCards(String token) {
        JsonArray array = send("GET", "/products/recharge-cards", token, null).getAsJsonArray("cards");
        List<RechargeCard> result = new ArrayList<>();
        for (JsonElement element : array) {
            JsonObject item = element.getAsJsonObject();
            result.add(new RechargeCard(number(item,"id"), value(item,"label"), value(item,"currency"), decimal(item,"balance")));
        }
        return List.copyOf(result);
    }
    public List<RechargeHistory> rechargeHistory(String token) {
        JsonArray array = send("GET", "/products/recharge-history", token, null).getAsJsonArray("recharges");
        List<RechargeHistory> result = new ArrayList<>();
        for (JsonElement element : array) {
            JsonObject item = element.getAsJsonObject();
            result.add(new RechargeHistory(number(item,"id"), decimal(item,"amount"), value(item,"label"),
                    value(item,"reference"), value(item,"status"), value(item,"account"), value(item,"createdAt")));
        }
        return List.copyOf(result);
    }

    private JsonObject send(String method, String path, String token, Object body) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(12))
                .header("Accept", "application/json").header("Authorization", "Bearer " + token);
        if ("GET".equals(method)) request.GET();
        else request.header("Content-Type", "application/json").method(method,
                HttpRequest.BodyPublishers.ofString(gson.toJson(body)));
        try {
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
            if (response.body().length() > 32768) throw new AuthApi.Failure(502,"INVALID_RESPONSE","Réponse du service invalide.");
            JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
            if (response.statusCode() != 200) throw new AuthApi.Failure(response.statusCode(),
                    json.has("code") ? value(json,"code") : "API_ERROR",
                    json.has("message") ? value(json,"message") : "Le service ne peut pas traiter cette demande.");
            return json;
        } catch (java.io.IOException e) {
            throw new AuthApi.Failure(503,"UNAVAILABLE","Impossible de joindre le service Menu. Vérifiez que le backend est démarré.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); throw new AuthApi.Failure(503,"INTERRUPTED","La demande a été interrompue.");
        } catch (JsonParseException | IllegalStateException e) {
            throw new AuthApi.Failure(502,"INVALID_RESPONSE","Réponse du service invalide.");
        }
    }
    private static CheckbookRequest checkbook(JsonObject item) {
        return new CheckbookRequest(number(item,"id"), number(item,"accountId"), value(item,"accountLabel"),
                value(item,"chequeType"), (int) number(item,"chequeCount"), value(item,"status"),
                value(item,"reference"), value(item,"createdAt"));
    }
    private static Map<String, Boolean> booleans(JsonObject object) {
        Map<String, Boolean> values = new LinkedHashMap<>();
        if (object != null) object.entrySet().forEach(entry -> values.put(entry.getKey(), entry.getValue().getAsBoolean()));
        return values;
    }
    private static Map<String, Integer> integers(JsonObject object) {
        Map<String, Integer> values = new LinkedHashMap<>();
        if (object != null) object.entrySet().forEach(entry -> values.put(entry.getKey(), entry.getValue().getAsInt()));
        return values;
    }
    private static String value(JsonObject object, String key) {
        JsonElement value = object.get(key); return value == null || value.isJsonNull() ? "" : value.getAsString();
    }
    private static long number(JsonObject object, String key) { return object.get(key).getAsLong(); }
    private static boolean bool(JsonObject object, String key) { return object.get(key).getAsBoolean(); }
    private static BigDecimal decimal(JsonObject object, String key) { return object.get(key).getAsBigDecimal(); }
}
