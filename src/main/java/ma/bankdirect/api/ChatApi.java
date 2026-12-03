package ma.bankdirect.api;

import com.google.gson.*;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

/** HTTP client for the authenticated SmartBanking AI chatbot backend endpoints. */
public final class ChatApi {
    public static final ChatApi INSTANCE = new ChatApi();

    public record Reference(String id, String title, String url) {}
    public record ChatMessage(String role, String text, String language, String category, List<Reference> references, String timestamp) {}
    public record ConversationSummary(String id, String title, String updatedAt, int messageCount) {}
    public record Conversation(String id, String title, String createdAt, String updatedAt, List<ChatMessage> messages) {}
    public record ChatReply(String conversationId, String reply, String language, String category, List<Reference> references, boolean blockedByGuard, boolean grounded) {}

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final String base = AuthApi.INSTANCE.baseUrl();
    private final Gson gson = new Gson();

    private ChatApi() {}

    public List<ConversationSummary> listConversations(String token) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/chat/conversations"))
                .timeout(Duration.ofSeconds(10))
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + token)
                .GET().build();
        JsonObject json = sendJson(req, "Impossible de charger l'historique des conversations.");
        List<ConversationSummary> list = new ArrayList<>();
        JsonArray arr = json.getAsJsonArray("conversations");
        if (arr != null) {
            for (JsonElement el : arr) {
                JsonObject o = el.getAsJsonObject();
                list.add(new ConversationSummary(str(o, "id"), str(o, "title"), str(o, "updatedAt"),
                        o.has("messageCount") ? o.get("messageCount").getAsInt() : 0));
            }
        }
        return list;
    }

    public Conversation createConversation(String token, String title) {
        JsonObject body = new JsonObject();
        if (title != null && !title.isBlank()) body.addProperty("title", title);
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/chat/conversations"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.ofString(gson.toJson(body), StandardCharsets.UTF_8))
                .build();
        JsonObject o = sendJson(req, "Impossible de créer une nouvelle conversation.");
        return parseConversation(o);
    }

    public Conversation getConversation(String token, String conversationId) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/chat/conversations/" + conversationId))
                .timeout(Duration.ofSeconds(10))
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + token)
                .GET().build();
        JsonObject o = sendJson(req, "Impossible de charger la conversation.");
        return parseConversation(o);
    }

    public ChatReply sendMessage(String token, String conversationId, String message) {
        JsonObject body = new JsonObject();
        if (conversationId != null && !conversationId.isBlank()) {
            body.addProperty("conversationId", conversationId);
        }
        body.addProperty("message", message);
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/chat/message"))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.ofString(gson.toJson(body), StandardCharsets.UTF_8))
                .build();
        JsonObject o = sendJson(req, "Le service SmartBanking IA est momentanément indisponible.");
        return new ChatReply(
                str(o, "conversationId"),
                str(o, "reply"),
                str(o, "language"),
                str(o, "category"),
                parseRefs(o.getAsJsonArray("references")),
                o.has("blockedByGuard") && o.get("blockedByGuard").getAsBoolean(),
                o.has("grounded") && o.get("grounded").getAsBoolean()
        );
    }

    private JsonObject sendJson(HttpRequest request, String ioMessage) {
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
            if (response.statusCode() != 200) {
                throw new AuthApi.Failure(response.statusCode(),
                        str(json, "code").isEmpty() ? "CHAT_ERROR" : str(json, "code"),
                        str(json, "message").isEmpty() ? ioMessage : str(json, "message"));
            }
            return json;
        } catch (AuthApi.Failure f) {
            throw f;
        } catch (IOException e) {
            throw new AuthApi.Failure(503, "UNAVAILABLE", ioMessage);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AuthApi.Failure(503, "CANCELLED", "Requête annulée.");
        } catch (RuntimeException e) {
            throw new AuthApi.Failure(502, "INVALID_RESPONSE", "Réponse du service invalide.");
        }
    }

    private Conversation parseConversation(JsonObject o) {
        List<ChatMessage> msgs = new ArrayList<>();
        JsonArray arr = o.getAsJsonArray("messages");
        if (arr != null) {
            for (JsonElement el : arr) {
                JsonObject m = el.getAsJsonObject();
                msgs.add(new ChatMessage(
                        str(m, "role"), str(m, "text"), str(m, "language"),
                        str(m, "category"), parseRefs(m.getAsJsonArray("references")), str(m, "timestamp")
                ));
            }
        }
        return new Conversation(str(o, "id"), str(o, "title"), str(o, "createdAt"), str(o, "updatedAt"), List.copyOf(msgs));
    }

    private List<Reference> parseRefs(JsonArray arr) {
        List<Reference> refs = new ArrayList<>();
        if (arr == null) return refs;
        for (JsonElement el : arr) {
            JsonObject r = el.getAsJsonObject();
            refs.add(new Reference(str(r, "id"), str(r, "title"), str(r, "url")));
        }
        return List.copyOf(refs);
    }

    private static String str(JsonObject o, String key) {
        JsonElement el = o.get(key);
        return (el == null || el.isJsonNull()) ? "" : el.getAsString();
    }
}
