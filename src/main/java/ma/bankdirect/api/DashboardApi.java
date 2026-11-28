package ma.bankdirect.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

/** Client for the authenticated, read-only dashboard projection. */
public final class DashboardApi {
    public static final DashboardApi INSTANCE=new DashboardApi();
    public record AccountData(long id,String type,String label,String rib,String currency,BigDecimal balance,String status) {}
    public record TransactionData(long id,String type,String direction,BigDecimal amount,String label,
            LocalDateTime createdAt,String currency) {}
    public record PendingRequests(int count,String message) {}
    public record Notifications(int unreadCount,String badge,String message) {}
    public record Advisor(String name,String phone,String email) {}
    public record Dashboard(List<AccountData> accounts,List<TransactionData> recentTransactions,
            PendingRequests pendingRequests,Notifications notifications,Advisor advisor) {}

    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    private final String base=AuthApi.INSTANCE.baseUrl();
    private DashboardApi() {}

    public Dashboard load(String token) {
        HttpRequest request=HttpRequest.newBuilder(URI.create(base+"/dashboard"))
                .timeout(Duration.ofSeconds(12)).header("Accept","application/json")
                .header("Authorization","Bearer "+token).GET().build();
        try {
            HttpResponse<String> response=http.send(request,HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
            if(response.body().length()>32768)throw new AuthApi.Failure(502,"INVALID_RESPONSE","Réponse du service invalide.");
            JsonObject json=JsonParser.parseString(response.body()).getAsJsonObject();
            if(response.statusCode()!=200)throw new AuthApi.Failure(response.statusCode(),
                    json.has("code")?json.get("code").getAsString():"API_ERROR",
                    json.has("message")?json.get("message").getAsString():"Le service ne peut pas traiter cette demande.");
            return parse(json);
        } catch(java.io.IOException e) {
            throw new AuthApi.Failure(503,"UNAVAILABLE","Impossible de charger le tableau de bord. Vérifiez que le backend est démarré.");
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AuthApi.Failure(503,"INTERRUPTED","Le chargement du tableau de bord a été interrompu.");
        } catch(IllegalStateException | com.google.gson.JsonParseException e) {
            throw new AuthApi.Failure(502,"INVALID_RESPONSE","Réponse du service invalide.");
        }
    }

    private Dashboard parse(JsonObject json) {
        List<AccountData> accounts=new ArrayList<>();
        JsonArray accountArray=json.getAsJsonArray("accounts");
        for(JsonElement element:accountArray) {
            JsonObject a=element.getAsJsonObject();
            accounts.add(new AccountData(a.get("id").getAsLong(),value(a,"type"),value(a,"label"),value(a,"rib"),
                    value(a,"currency"),a.get("balance").getAsBigDecimal(),value(a,"status")));
        }
        List<TransactionData> transactions=new ArrayList<>();
        JsonArray transactionArray=json.getAsJsonArray("recentTransactions");
        for(JsonElement element:transactionArray) {
            JsonObject t=element.getAsJsonObject();
            String date=value(t,"createdAt");
            transactions.add(new TransactionData(t.get("id").getAsLong(),value(t,"type"),value(t,"direction"),
                    t.get("amount").getAsBigDecimal(),value(t,"label"),LocalDateTime.parse(date),value(t,"currency")));
        }
        JsonObject p=json.getAsJsonObject("pendingRequests");
        JsonObject n=json.getAsJsonObject("notifications");
        JsonObject a=json.getAsJsonObject("advisor");
        return new Dashboard(List.copyOf(accounts),List.copyOf(transactions),
                new PendingRequests(p.get("count").getAsInt(),value(p,"message")),
                new Notifications(n.get("unreadCount").getAsInt(),value(n,"badge"),value(n,"message")),
                new Advisor(value(a,"name"),value(a,"phone"),value(a,"email")));
    }
    private static String value(JsonObject object,String name) {
        JsonElement value=object.get(name);
        return value==null||value.isJsonNull()?"":value.getAsString();
    }
}
