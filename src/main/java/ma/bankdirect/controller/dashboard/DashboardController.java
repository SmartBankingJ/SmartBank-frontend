package ma.bankdirect.controller.dashboard;

import java.time.format.DateTimeFormatter;
import java.util.List;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import ma.bankdirect.App;
import ma.bankdirect.api.AuthApi;
import ma.bankdirect.api.DashboardApi;
import ma.bankdirect.api.DashboardApi.AccountData;
import ma.bankdirect.api.DashboardApi.Dashboard;
import ma.bankdirect.api.DashboardApi.TransactionData;
import ma.bankdirect.auth.Async;
import ma.bankdirect.auth.AuthDialogs;
import ma.bankdirect.session.SessionManager;
import ma.bankdirect.util.Money;

/** Dashboard client alimenté par la projection authentifiée du backend. */
public class DashboardController {
    @FXML private Label dashboardStatusLabel;
    @FXML private Label currentRibLabel;
    @FXML private Label currentBalanceLabel;
    @FXML private Label currentStatusLabel;
    @FXML private VBox savingsCard;
    @FXML private Label savingsBalanceLabel;
    @FXML private Label savingsRibLabel;
    @FXML private Label savingsStatusLabel;
    @FXML private Label transactionCountLabel;
    @FXML private Label opDate1,opLabel1,opAmount1,opIcon1;
    @FXML private Label opDate2,opLabel2,opAmount2,opIcon2;
    @FXML private Label opDate3,opLabel3,opAmount3,opIcon3;
    @FXML private HBox activityRow1,activityRow2,activityRow3;
    @FXML private Label pendingCountLabel,pendingMessageLabel;
    @FXML private Label notificationBadgeLabel,notificationMessageLabel;
    @FXML private Label advisorNameLabel;

    private static final DateTimeFormatter SHORT_DATE=DateTimeFormatter.ofPattern("dd/MM");
    private DashboardApi.Advisor advisor;

    @FXML
    public void initialize() {
        clearData();
        dashboardStatusLabel.setText("Chargement de vos comptes…");
        String token=SessionManager.get().token();
        Async.run(() -> DashboardApi.INSTANCE.load(token),this::render,this::loadFailed);
    }

    private void render(Dashboard data) {
        AccountData current=data.accounts().stream().filter(a->"CURRENT".equals(a.type())).findFirst().orElse(null);
        AccountData savings=data.accounts().stream().filter(a->"SAVINGS".equals(a.type())).findFirst().orElse(null);
        if(current==null) {
            currentBalanceLabel.setText("Aucun compte courant");
            currentRibLabel.setText("RIB indisponible");
            currentStatusLabel.setText("—");
        } else {
            currentBalanceLabel.setText(Money.format(current.balance()));
            currentRibLabel.setText(current.rib());
            currentStatusLabel.setText(statusLabel(current.status()));
        }
        boolean hasSavings=savings!=null;
        savingsCard.setVisible(hasSavings);
        savingsCard.setManaged(hasSavings);
        if(hasSavings) {
            savingsBalanceLabel.setText(Money.format(savings.balance()));
            savingsRibLabel.setText("RIB : "+savings.rib());
            savingsStatusLabel.setText(statusLabel(savings.status()));
        }

        List<HBox> rows=List.of(activityRow1,activityRow2,activityRow3);
        List<Label> names=List.of(opLabel1,opLabel2,opLabel3);
        List<Label> dates=List.of(opDate1,opDate2,opDate3);
        List<Label> amounts=List.of(opAmount1,opAmount2,opAmount3);
        List<Label> icons=List.of(opIcon1,opIcon2,opIcon3);
        for(int i=0;i<rows.size();i++) {
            if(i>=data.recentTransactions().size()) {
                rows.get(i).setVisible(false); rows.get(i).setManaged(false); continue;
            }
            TransactionData transaction=data.recentTransactions().get(i);
            rows.get(i).setVisible(true); rows.get(i).setManaged(true);
            names.get(i).setText(transaction.label().isBlank()?transactionLabel(transaction.type()):transaction.label());
            dates.get(i).setText(transaction.createdAt().format(SHORT_DATE));
            String sign="CREDIT".equals(transaction.direction())?"+ ":"- ";
            amounts.get(i).setText(sign+Money.format(transaction.amount()));
            icons.get(i).setText("CREDIT".equals(transaction.direction())?"↙":("BILL_PAYMENT".equals(transaction.type())?"▤":"↗"));
        }
        int count=data.recentTransactions().size();
        transactionCountLabel.setText(count+" opération"+(count==1?"":"s"));
        pendingCountLabel.setText(Integer.toString(data.pendingRequests().count()));
        pendingMessageLabel.setText(data.pendingRequests().message());
        notificationBadgeLabel.setText(data.notifications().badge());
        notificationMessageLabel.setText(data.notifications().message());
        advisor=data.advisor();
        advisorNameLabel.setText(advisor.name());
        dashboardStatusLabel.setText("Session authentifiée · Soldes et opérations de démonstration");
    }

    private void clearData() {
        currentBalanceLabel.setText("—"); currentRibLabel.setText("RIB —"); currentStatusLabel.setText("—");
        savingsCard.setVisible(false); savingsCard.setManaged(false);
        for(HBox row:List.of(activityRow1,activityRow2,activityRow3)){row.setVisible(false);row.setManaged(false);}
        transactionCountLabel.setText("0 opération");
        pendingCountLabel.setText("—"); notificationBadgeLabel.setText("—");
        advisorNameLabel.setText("Conseiller");
    }

    private void loadFailed(Throwable error) {
        dashboardStatusLabel.setText(error instanceof AuthApi.Failure
                ? error.getMessage() : "Impossible de charger les données du tableau de bord.");
    }

    private static String statusLabel(String status) { return "ACTIVE".equals(status)?"ACTIF":status; }
    private static String transactionLabel(String type) {
        return switch(type) {
            case "BENEFICIARY_TRANSFER","INTERNAL_TRANSFER" -> "Virement";
            case "BILL_PAYMENT" -> "Paiement de facture";
            case "CARD_TOPUP" -> "Paiement par carte";
            case "DEPOSIT" -> "Dépôt";
            case "WITHDRAWAL" -> "Retrait";
            default -> "Opération bancaire";
        };
    }

    @FXML private void onLogout() { App.logout(null); }

    @FXML private void onAdvisorClicked() {
        String details=advisor==null?"Aucune information de conseiller disponible."
                :advisor.name()+(advisor.phone().isBlank()?"":"\nTél : "+advisor.phone())
                +(advisor.email().isBlank()?"":"\nEmail : "+advisor.email());
        showMessage("Mon conseiller",details);
    }
    @FXML private void onLiveChatClicked() {
        try {
            App.setRoot("fxml/chat/chat");
        } catch (Exception e) {
            showMessage("Live Chat", "Impossible d'ouvrir l'assistant SmartBanking.");
        }
    }
    @FXML private void onSituationClicked() { showMessage("Ma situation","Les comptes et soldes affichés proviennent du backend."); }
    @FXML private void onTransactionsClicked() {
        try {
            App.setRoot("fxml/transactions/transactions");
        } catch (Exception e) {
            showMessage("Transactions", "Impossible d'ouvrir la page des virements et transactions.");
        }
    }
    @FXML private void onProductsClicked() {
        try { App.setRoot("dashboard/products"); }
        catch (java.io.IOException e) { showMessage("Mes produits", "Impossible d'ouvrir cette rubrique."); }
    }

    @FXML private void onMenuClicked() {
        String token=SessionManager.get().token();
        AuthDialogs.change(advisorNameLabel.getScene().getWindow(),token,false,result ->
                SessionManager.get().start(result.token(),result.user(),result.customer()));
    }

    private void showMessage(String title,String content) {
        Alert alert=new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title); alert.setHeaderText(null); alert.setContentText(content); alert.showAndWait();
    }
}
