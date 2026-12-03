package ma.bankdirect.controller.chat;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.*;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.NodeOrientation;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.*;
import ma.bankdirect.App;
import ma.bankdirect.api.AuthApi;
import ma.bankdirect.api.ChatApi;
import ma.bankdirect.api.ChatApi.*;
import ma.bankdirect.session.SessionManager;

/** JavaFX controller for the SmartBanking AI Chatbot (RAG + Gemini + History). */
public class ChatController {
    @FXML private ListView<ConversationSummary> conversationListView;
    @FXML private ScrollPane messagesScrollPane;
    @FXML private VBox messagesBox;
    @FXML private TextField inputField;
    @FXML private Button sendButton;
    @FXML private Button cancelButton;
    @FXML private Label statusLabel;
    @FXML private Label conversationTitleLabel;

    private final ExecutorService executor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "smartbank-chat-worker");
        t.setDaemon(true);
        return t;
    });

    private String currentConversationId;
    private CompletableFuture<ChatReply> pendingRequest;
    private HBox loadingBubble;

    @FXML
    public void initialize() {
        conversationListView.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(ConversationSummary item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(item.title() + " (" + item.messageCount() + ")");
                }
            }
        });

        conversationListView.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null && !newVal.id().equals(currentConversationId)) {
                loadConversation(newVal.id());
            }
        });

        messagesBox.heightProperty().addListener((obs, oldH, newH) -> messagesScrollPane.setVvalue(1.0));
        setBusy(false);
        showWelcomeMessage();
        refreshHistory();
        Platform.runLater(() -> inputField.requestFocus());
    }

    @FXML
    private void onInputKeyPressed(KeyEvent event) {
        if (event.getCode() == KeyCode.ENTER && !sendButton.isDisabled()) {
            onSend();
        }
    }

    @FXML
    private void onNewConversation() {
        if (pendingRequest != null && !pendingRequest.isDone()) {
            pendingRequest.cancel(true);
        }
        String token = SessionManager.get().token();
        if (token == null) return;
        statusLabel.setText("Création d'une nouvelle conversation…");
        CompletableFuture.supplyAsync(() -> ChatApi.INSTANCE.createConversation(token, "Nouvelle conversation"), executor)
                .thenAccept(conv -> Platform.runLater(() -> {
                    currentConversationId = conv.id();
                    conversationTitleLabel.setText(conv.title());
                    messagesBox.getChildren().clear();
                    showWelcomeMessage();
                    statusLabel.setText("Nouvelle conversation prête.");
                    refreshHistory();
                }))
                .exceptionally(ex -> {
                    Platform.runLater(() -> statusLabel.setText(extractError(ex)));
                    return null;
                });
    }

    @FXML
    private void onSend() {
        String text = inputField.getText() == null ? "" : inputField.getText().trim();
        if (text.isEmpty()) return;
        String token = SessionManager.get().token();
        if (token == null) {
            App.logout("Votre session a expiré.");
            return;
        }

        inputField.clear();
        appendMessageBubble("user", text, detectRtl(text) ? "ar" : "fr", List.of());
        showLoadingBubble();
        setBusy(true);
        statusLabel.setText("SmartBanking analyse la documentation et génère une réponse…");

        String convIdSnapshot = currentConversationId;
        pendingRequest = CompletableFuture.supplyAsync(
                () -> ChatApi.INSTANCE.sendMessage(token, convIdSnapshot, text), executor);

        pendingRequest.thenAccept(reply -> Platform.runLater(() -> {
            removeLoadingBubble();
            setBusy(false);
            currentConversationId = reply.conversationId();
            appendMessageBubble("assistant", reply.reply(), reply.language(), reply.references());
            statusLabel.setText("Réponse générée · Langue : " + reply.language().toUpperCase()
                    + " · Catégorie : " + reply.category());
            refreshHistory();
        })).exceptionally(ex -> {
            Platform.runLater(() -> {
                removeLoadingBubble();
                setBusy(false);
                if (pendingRequest != null && pendingRequest.isCancelled()) {
                    statusLabel.setText("Requête annulée.");
                } else {
                    String err = extractError(ex);
                    statusLabel.setText(err);
                    appendErrorBubble(err);
                }
            });
            return null;
        });
    }

    @FXML
    private void onCancelRequest() {
        if (pendingRequest != null && !pendingRequest.isDone()) {
            pendingRequest.cancel(true);
            removeLoadingBubble();
            setBusy(false);
            statusLabel.setText("Génération annulée par l'utilisateur.");
        }
    }

    @FXML
    private void onBackToDashboard() {
        executor.shutdownNow();
        try {
            App.setRoot("fxml/dashboard/dashboard");
        } catch (IOException e) {
            statusLabel.setText("Impossible de revenir au tableau de bord.");
        }
    }

    @FXML
    private void onLogout() {
        executor.shutdownNow();
        App.logout(null);
    }

    private void refreshHistory() {
        String token = SessionManager.get().token();
        if (token == null) return;
        CompletableFuture.supplyAsync(() -> ChatApi.INSTANCE.listConversations(token), executor)
                .thenAccept(list -> Platform.runLater(() -> {
                    conversationListView.getItems().setAll(list);
                    if (currentConversationId != null) {
                        for (ConversationSummary s : list) {
                            if (s.id().equals(currentConversationId)) {
                                conversationListView.getSelectionModel().select(s);
                                conversationTitleLabel.setText(s.title());
                                break;
                            }
                        }
                    }
                }))
                .exceptionally(ex -> null);
    }

    private void loadConversation(String convId) {
        String token = SessionManager.get().token();
        if (token == null) return;
        statusLabel.setText("Chargement de la conversation…");
        CompletableFuture.supplyAsync(() -> ChatApi.INSTANCE.getConversation(token, convId), executor)
                .thenAccept(conv -> Platform.runLater(() -> {
                    currentConversationId = conv.id();
                    conversationTitleLabel.setText(conv.title());
                    messagesBox.getChildren().clear();
                    if (conv.messages().isEmpty()) {
                        showWelcomeMessage();
                    } else {
                        for (ChatMessage m : conv.messages()) {
                            appendMessageBubble(m.role(), m.text(), m.language(), m.references());
                        }
                    }
                    statusLabel.setText("Conversation chargée (" + conv.messages().size() + " messages).");
                }))
                .exceptionally(ex -> {
                    Platform.runLater(() -> statusLabel.setText(extractError(ex)));
                    return null;
                });
    }

    private void showWelcomeMessage() {
        appendMessageBubble("assistant",
                "Bonjour ! Je suis SmartBanking, votre conseiller bancaire virtuel.\n"
                + "Comment puis-je vous aider aujourd'hui ? (comptes, cartes, plafonds, crédits, épargne ou virements)",
                "fr", List.of());
    }

    private void appendMessageBubble(String role, String text, String lang, List<Reference> refs) {
        boolean isUser = "user".equals(role);
        boolean isRtl = "ar".equalsIgnoreCase(lang) || detectRtl(text);

        VBox bubble = new VBox(6);
        bubble.setMaxWidth(640);
        bubble.getStyleClass().add(isUser ? "bubble-user" : "bubble-assistant");

        Label body = new Label(text);
        body.setWrapText(true);
        body.setMaxWidth(610);
        body.getStyleClass().add(isUser ? "bubble-user-text" : "bubble-assistant-text");
        if (isRtl) {
            body.setNodeOrientation(NodeOrientation.RIGHT_TO_LEFT);
            bubble.setNodeOrientation(NodeOrientation.RIGHT_TO_LEFT);
        }
        bubble.getChildren().add(body);

        HBox row = new HBox(bubble);
        row.setPadding(new Insets(4, 8, 4, 8));
        row.setAlignment(isUser ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        messagesBox.getChildren().add(row);
    }

    private void appendErrorBubble(String errorMessage) {
        VBox bubble = new VBox(4);
        bubble.setMaxWidth(640);
        bubble.getStyleClass().add("bubble-error");
        Label lbl = new Label("⚠ " + errorMessage);
        lbl.setWrapText(true);
        lbl.getStyleClass().add("bubble-error-text");
        bubble.getChildren().add(lbl);
        HBox row = new HBox(bubble);
        row.setPadding(new Insets(4, 8, 4, 8));
        row.setAlignment(Pos.CENTER_LEFT);
        messagesBox.getChildren().add(row);
    }

    private void showLoadingBubble() {
        removeLoadingBubble();
        Label lbl = new Label("SmartBanking réfléchit…");
        lbl.getStyleClass().add("bubble-assistant-text");
        VBox bubble = new VBox(lbl);
        bubble.getStyleClass().add("bubble-assistant");
        loadingBubble = new HBox(bubble);
        loadingBubble.setPadding(new Insets(4, 8, 4, 8));
        loadingBubble.setAlignment(Pos.CENTER_LEFT);
        messagesBox.getChildren().add(loadingBubble);
    }

    private void removeLoadingBubble() {
        if (loadingBubble != null) {
            messagesBox.getChildren().remove(loadingBubble);
            loadingBubble = null;
        }
    }

    private void setBusy(boolean busy) {
        sendButton.setDisable(busy);
        cancelButton.setDisable(!busy);
        cancelButton.setVisible(busy);
        cancelButton.setManaged(busy);
    }

    private static boolean detectRtl(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '\u0600' && c <= '\u06FF') return true;
        }
        return false;
    }

    private static String extractError(Throwable ex) {
        Throwable cause = ex instanceof CompletionException && ex.getCause() != null ? ex.getCause() : ex;
        if (cause instanceof AuthApi.Failure f) return f.getMessage();
        return "Une erreur est survenue lors de la communication avec SmartBanking.";
    }
}
