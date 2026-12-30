package ma.bankdirect.controller.transactions;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.List;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.util.StringConverter;
import ma.bankdirect.App;
import ma.bankdirect.api.AuthApi;
import ma.bankdirect.api.DashboardApi;
import ma.bankdirect.api.DashboardApi.AccountData;
import ma.bankdirect.api.TransactionApi;
import ma.bankdirect.api.TransactionApi.TransactionRow;
import ma.bankdirect.api.TransactionApi.TransactionsPage;
import ma.bankdirect.auth.Async;
import ma.bankdirect.session.SessionManager;
import ma.bankdirect.util.Money;

/** Client transfer form and paginated transaction history. */
public class TransactionsController {
    private static final int DEFAULT_PAGE_SIZE = 50;
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    @FXML private ComboBox<AccountData> sourceAccountCombo;
    @FXML private TextField toRibField;
    @FXML private TextField amountField;
    @FXML private TextField labelField;
    @FXML private Button sendButton;
    @FXML private Label feedbackLabel;

    @FXML private Label pageInfoLabel;
    @FXML private Button prevPageButton;
    @FXML private Button nextPageButton;
    @FXML private TableView<TransactionRow> transactionsTable;
    @FXML private TableColumn<TransactionRow, String> dateCol;
    @FXML private TableColumn<TransactionRow, String> typeCol;
    @FXML private TableColumn<TransactionRow, String> directionCol;
    @FXML private TableColumn<TransactionRow, String> amountCol;
    @FXML private TableColumn<TransactionRow, String> balanceAfterCol;
    @FXML private TableColumn<TransactionRow, String> counterpartCol;
    @FXML private TableColumn<TransactionRow, String> labelCol;
    @FXML private TableColumn<TransactionRow, String> statusCol;
    @FXML private TableColumn<TransactionRow, String> referenceCol;

    private long currentPage = 1;
    private long totalCount = 0;

    @FXML
    public void initialize() {
        if (!SessionManager.get().isLoggedIn()) {
            App.logout("Votre session a expiré. Reconnectez-vous.");
            return;
        }
        if (!"CUSTOMER".equals(SessionManager.get().currentUser().getRole())) {
            show("Accès refusé : cette page est réservée aux clients.", "#a52d37", "#fdecea");
            sendButton.setDisable(true);
            return;
        }

        configureAccountCombo();
        configureTable();
        loadAccountsAndHistory();
    }

    private void configureAccountCombo() {
        sourceAccountCombo.setConverter(new StringConverter<>() {
            @Override
            public String toString(AccountData a) {
                if (a == null) return "";
                return a.label() + " (" + a.rib() + ") · " + Money.format(a.balance()) + " " + a.currency();
            }

            @Override
            public AccountData fromString(String s) {
                return null;
            }
        });
    }

    private void configureTable() {
        dateCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().createdAt() == null ? "" : c.getValue().createdAt().format(DATE_FORMAT)));
        typeCol.setCellValueFactory(c -> new SimpleStringProperty(formatType(c.getValue().type())));
        directionCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().direction()));
        amountCol.setCellValueFactory(c -> new SimpleStringProperty(Money.format(c.getValue().amount())));
        balanceAfterCol.setCellValueFactory(c -> new SimpleStringProperty(Money.format(c.getValue().balanceAfter())));
        counterpartCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().counterpartRib()));
        labelCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().label()));
        statusCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().status()));
        referenceCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().reference()));
    }

    private void loadAccountsAndHistory() {
        String token = SessionManager.get().token();
        Async.run(() -> DashboardApi.INSTANCE.load(token), dashboard -> {
            List<AccountData> activeAccounts = dashboard.accounts().stream()
                    .filter(a -> "ACTIVE".equals(a.status()))
                    .toList();
            AccountData selected = sourceAccountCombo.getValue();
            sourceAccountCombo.setItems(FXCollections.observableArrayList(activeAccounts));
            if (!activeAccounts.isEmpty()) {
                AccountData match = selected == null ? null : activeAccounts.stream()
                        .filter(a -> a.id() == selected.id()).findFirst().orElse(null);
                sourceAccountCombo.setValue(match != null ? match : activeAccounts.get(0));
            }
        }, this::handleApiError);

        loadHistoryPage(currentPage);
    }

    private void loadHistoryPage(long page) {
        String token = SessionManager.get().token();
        Async.run(() -> TransactionApi.INSTANCE.list(token, page, DEFAULT_PAGE_SIZE), this::renderHistory, this::handleApiError);
    }

    private void renderHistory(TransactionsPage result) {
        this.currentPage = result.page();
        this.totalCount = result.totalCount();
        transactionsTable.setItems(FXCollections.observableArrayList(result.transactions()));

        long totalPages = Math.max(1, (totalCount + result.pageSize() - 1) / result.pageSize());
        pageInfoLabel.setText("Page " + currentPage + " / " + totalPages + " (" + totalCount + " opération" + (totalCount <= 1 ? "" : "s") + ")");
        prevPageButton.setDisable(currentPage <= 1);
        nextPageButton.setDisable(currentPage >= totalPages);
    }

    @FXML
    private void onSendTransfer() {
        AccountData source = sourceAccountCombo.getValue();
        if (source == null || !"ACTIVE".equals(source.status())) {
            show("Sélectionnez un compte source actif.", "#a15c00", "#fff6e6");
            return;
        }
        String rib = toRibField.getText().replaceAll("\\s", "");
        String montant = amountField.getText().trim().replace(',', '.');
        if (!rib.matches("\\d{24}")) {
            show("Le RIB doit contenir 24 chiffres.", "#a15c00", "#fff6e6");
            return;
        }
        if (!montant.matches("\\d{1,13}(\\.\\d{1,2})?") || new BigDecimal(montant).signum() <= 0) {
            show("Montant invalide (positif, 2 décimales maximum).", "#a15c00", "#fff6e6");
            return;
        }
        BigDecimal amountValue = new BigDecimal(montant);
        if (amountValue.compareTo(source.balance()) > 0) {
            show("Le montant dépasse le solde disponible sur le compte source.", "#a15c00", "#fff6e6");
            return;
        }
        String label = labelField.getText();
        if (label != null && label.length() > 255) {
            show("Libellé trop long (255 caractères maximum).", "#a15c00", "#fff6e6");
            return;
        }

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                "Virer " + montant + " " + source.currency() + " vers " + rib + " ?");
        confirm.initOwner(sendButton.getScene().getWindow());
        if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
            return;
        }

        sendButton.setDisable(true);
        show("Exécution du virement en cours…", "#0b243b", "#e8f1fa");
        String token = SessionManager.get().token();
        Async.run(() -> TransactionApi.INSTANCE.transfer(token, source.id(), rib, amountValue, label),
                receipt -> {
                    sendButton.setDisable(false);
                    toRibField.clear();
                    amountField.clear();
                    labelField.clear();
                    show("Virement effectué (" + receipt.reference() + ") · Nouveau solde : "
                            + Money.format(receipt.newBalance()) + " " + source.currency(), "#146c43", "#e8f7ef");
                    currentPage = 1;
                    loadAccountsAndHistory();
                },
                error -> {
                    sendButton.setDisable(false);
                    handleApiError(error);
                });
    }

    private void handleApiError(Throwable error) {
        if (error instanceof AuthApi.Failure failure) {
            if (failure.status() == 401) {
                App.logout(failure.getMessage());
                return;
            }
            if (failure.status() == 403) {
                show("Accès refusé : cette opération est réservée aux clients.", "#a52d37", "#fdecea");
                return;
            }
            if (failure.status() == 409 && "FRAUD_SUSPECTED".equals(failure.code())) {
                show("ALERTE FRAUDE : " + failure.getMessage(), "#a52d37", "#fdecea");
                return;
            }
            if (failure.status() == 409 && "INSUFFICIENT_FUNDS".equals(failure.code())) {
                show(failure.getMessage(), "#a15c00", "#fff6e6");
                return;
            }
            show(failure.getMessage(), "#a52d37", "#fdecea");
        } else {
            show("Une erreur est survenue. Réessayez.", "#a52d37", "#fdecea");
        }
    }

    private void show(String message, String textColor, String bgColor) {
        feedbackLabel.setText(message);
        feedbackLabel.setStyle("-fx-text-fill: " + textColor + "; -fx-background-color: " + bgColor + ";");
        feedbackLabel.setVisible(true);
        feedbackLabel.setManaged(true);
    }

    private static String formatType(String type) {
        return switch (type) {
            case "INTERNAL_TRANSFER" -> "Virement interne";
            case "BENEFICIARY_TRANSFER" -> "Virement externe";
            case "BILL_PAYMENT" -> "Facture";
            case "CARD_TOPUP" -> "Carte";
            case "DEPOSIT" -> "Dépôt";
            case "WITHDRAWAL" -> "Retrait";
            default -> type;
        };
    }

    @FXML
    private void onPrevPage() {
        if (currentPage > 1) {
            loadHistoryPage(currentPage - 1);
        }
    }

    @FXML
    private void onNextPage() {
        long totalPages = Math.max(1, (totalCount + DEFAULT_PAGE_SIZE - 1) / DEFAULT_PAGE_SIZE);
        if (currentPage < totalPages) {
            loadHistoryPage(currentPage + 1);
        }
    }

    @FXML
    private void onRefresh() {
        loadAccountsAndHistory();
    }

    @FXML
    private void onBackToDashboard() {
        try {
            App.setRoot("fxml/dashboard/dashboard");
        } catch (Exception e) {
            show("Impossible de revenir au tableau de bord.", "#a52d37", "#fdecea");
        }
    }

    @FXML
    private void onLogout() {
        App.logout(null);
    }
}
