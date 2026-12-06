package ma.bankdirect.controller.products;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Locale;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.TilePane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.util.StringConverter;
import ma.bankdirect.App;
import ma.bankdirect.api.AuthApi;
import ma.bankdirect.api.DashboardApi;
import ma.bankdirect.api.DashboardApi.AccountData;
import ma.bankdirect.api.ProductsApi;
import ma.bankdirect.api.ProductsApi.Card;
import ma.bankdirect.auth.Async;
import ma.bankdirect.auth.AuthDialogs;
import ma.bankdirect.session.SessionManager;

/** Client views for the Mes produits area. Banking operations stay disabled until their services exist. */
public final class ProductsController {
    private enum Screen {
        PRODUCTS, CARD_SERVICES, CARD_LIST_SETTINGS, CARD_OPTIONS, CARD_LIMITS,
        OPPOSITION_CARD_LIST, OPPOSITION_DETAILS, OPPOSITION_CONFIRM, OPPOSITION_DONE,
        RECHARGES, RECHARGE_CARDS, RECHARGE_HISTORY,
        CHEQUIERS, CHEQUIER_ORDER, CHEQUIER_REVIEW, CHEQUIER_DONE, CHEQUIER_STATUS,
        DOCUMENTS_HOME, DOCUMENTS, RIB, DOCUMENT_SEARCH, SEARCH_RESULTS, USEFUL_INFO, FAQ
    }
    private enum CardPurpose { SETTINGS, OPPOSITION }

    @FXML private BorderPane productsRoot;
    @FXML private StackPane pageHost;
    @FXML private Label pageTitle;
    @FXML private Button backButton;
    @FXML private HBox mainToolbarActions;
    @FXML private HBox childToolbarActions;
    @FXML private Button ribShortcutButton;
    @FXML private HBox actionBar;

    private Screen screen = Screen.PRODUCTS;
    private final List<AccountData> accounts = new ArrayList<>();
    private final List<Card> cards = new ArrayList<>();
    private final Map<String, Boolean> cardOptions = new LinkedHashMap<>();
    private final Map<String, Integer> cardLimits = new LinkedHashMap<>();
    private final Map<String, ToggleButton> cardSwitches = new LinkedHashMap<>();
    private final Map<String, TextField> limitFields = new LinkedHashMap<>();
    private CardPurpose cardPurpose = CardPurpose.SETTINGS;
    private Card selectedCard;
    private long cardDraftId = -1;
    private Screen returnAfterRib = Screen.DOCUMENTS_HOME;
    private ComboBox<String> incidentTypeSelect;
    private ComboBox<String> secretLostSelect;
    private DatePicker incidentDatePicker;
    private TextField incidentTimeField;
    private TextField incidentCityField;
    private ComboBox<String> incidentCountrySelect;
    private TextField faqSearchField;
    private VBox faqSections;
    private String accountLoadError;
    private ComboBox<AccountData> accountSelect;
    private ComboBox<AccountData> checkbookAccountSelect;
    private ComboBox<String> checkbookTypeSelect;
    private ComboBox<String> checkbookCountSelect;
    private String checkbookDraftAccount;
    private long checkbookDraftAccountId;
    private String checkbookDraftType = "Normal";
    private String checkbookDraftCount = "25";
    private ProductsApi.CheckbookRequest checkbookReceipt;
    private ProductsApi.OppositionReceipt oppositionReceipt;
    private long lastCheckbookAccountId;
    private ComboBox<String> documentTypeSelect;
    private DatePicker documentDatePicker;
    private RadioButton statementRadio;
    private RadioButton noticeRadio;
    private Label searchFeedback;

    @FXML
    public void initialize() {
        productsRoot.getStylesheets().add(
                ProductsController.class.getResource("/fxml/dashboard/products.css").toExternalForm());
        if (!SessionManager.get().isLoggedIn()) {
            try { App.setRoot("primary"); }
            catch (java.io.IOException e) { throw new IllegalStateException("Impossible d'afficher la connexion", e); }
            return;
        }
        showProducts();
        loadAccounts();
    }

    private void loadAccounts() {
        String token = SessionManager.get().token();
        Async.run(() -> DashboardApi.INSTANCE.load(token), data -> {
            accounts.clear();
            accounts.addAll(data.accounts());
            accountLoadError = null;
            refreshAccountChoices();
        }, error -> {
            accountLoadError = error instanceof AuthApi.Failure
                    ? error.getMessage() : "Impossible de charger vos comptes depuis le service existant.";
            if (searchFeedback != null) showSearchError(accountLoadError);
        });
    }

    private void refreshAccountChoices() {
        if (accountSelect != null) {
            AccountData previous = accountSelect.getValue();
            accountSelect.setItems(FXCollections.observableArrayList(accounts));
            AccountData choice = previous == null ? null : accounts.stream()
                    .filter(account -> account.id() == previous.id()).findFirst().orElse(null);
            if (choice == null) choice = currentAccount();
            if (choice == null && !accounts.isEmpty()) choice = accounts.get(0);
            accountSelect.setValue(choice);
        }
        refreshCheckbookAccountChoices();
    }

    private void refreshCheckbookAccountChoices() {
        if (checkbookAccountSelect == null) return;
        AccountData previous = checkbookAccountSelect.getValue();
        checkbookAccountSelect.setItems(FXCollections.observableArrayList(accounts.stream()
                .filter(account -> "CURRENT".equalsIgnoreCase(account.type())).toList()));
        AccountData choice = previous == null ? null : accounts.stream()
                .filter(account -> account.id() == previous.id()).findFirst().orElse(null);
        if (choice == null && checkbookDraftAccountId > 0) choice = accounts.stream()
                .filter(account -> account.id() == checkbookDraftAccountId).findFirst().orElse(null);
        if (choice == null) choice = currentAccount();
        checkbookAccountSelect.setValue(choice);
    }

    private String maskedAccountLabel(AccountData account) {
        String digits = account.rib() == null ? "" : account.rib().replaceAll("\\D", "");
        String suffix = digits.length() >= 4 ? digits.substring(digits.length() - 4) : "0000";
        return safe(account.label(), "Compte") + " •••• " + suffix;
    }

    @FXML private void onDashboardClicked() { setRoot("dashboard/dashboard"); }
    @FXML private void onProductsClicked() { showProducts(); }
    @FXML private void onSituationClicked() { setRoot("dashboard/dashboard"); }
    @FXML private void onTransactionsClicked() { setRoot("dashboard/dashboard"); }
    @FXML private void onLogout() { App.logout(null); }
    @FXML private void onChatClicked() { information("Assistance", "Le service de chat n'est pas connecté au backend."); }

    @FXML private void onSettingsClicked() {
        String token = SessionManager.get().token();
        AuthDialogs.change(productsRoot.getScene().getWindow(), token, false, result ->
                SessionManager.get().start(result.token(), result.user(), result.customer()));
    }

    @FXML private void onBack() {
        switch (screen) {
            case PRODUCTS -> setRoot("dashboard/dashboard");
            case CARD_SERVICES, CHEQUIERS, DOCUMENTS_HOME, USEFUL_INFO -> showProducts();
            case CARD_LIST_SETTINGS, OPPOSITION_CARD_LIST, RECHARGES -> showCardServices();
            case CARD_OPTIONS, CARD_LIMITS -> showCardList(CardPurpose.SETTINGS);
            case OPPOSITION_DETAILS -> showOppositionCardList();
            case OPPOSITION_CONFIRM -> showOppositionDetails();
            case OPPOSITION_DONE -> showCardServices();
            case CHEQUIER_ORDER, CHEQUIER_STATUS -> showChequiers();
            case CHEQUIER_REVIEW -> showCheckbookOrder();
            case CHEQUIER_DONE -> showChequiers();
            case RECHARGE_CARDS, RECHARGE_HISTORY -> showRechargeMenu();
            case DOCUMENTS -> showDocumentsHome();
            case RIB -> returnAfterRib();
            case DOCUMENT_SEARCH -> showDocuments();
            case SEARCH_RESULTS -> showDocumentSearch();
            case FAQ -> showUsefulInfo();
        }
    }

    @FXML private void onRibShortcut() {
        returnAfterRib = screen;
        showRib();
    }

    private void setRoot(String path) {
        try { App.setRoot(path); }
        catch (java.io.IOException e) { throw new IllegalStateException("Impossible d'ouvrir l'écran demandé", e); }
    }

    private void showProducts() {
        setScreen(Screen.PRODUCTS, "Plus de fonctionnalités", buildProductsPage());
    }

    private Node buildProductsPage() {
        VBox body = pageBody();
        TilePane tiles = new TilePane();
        tiles.getStyleClass().add("product-tiles");
        tiles.setAlignment(Pos.TOP_LEFT);
        tiles.setPrefColumns(3);
        tiles.setPrefTileWidth(218);
        tiles.setPrefTileHeight(218);
        tiles.setHgap(16);
        tiles.setVgap(16);
        tiles.setMaxWidth(Double.MAX_VALUE);
        tiles.getChildren().addAll(
                productTile("▱", "Services sur cartes", this::showCardServices),
                productTile("▤", "Relevés et documents", this::showDocumentsHome),
                productTile("▣", "Chéquiers", this::showChequiers),
                productTile("ⓘ", "Informations utiles", this::showUsefulInfo));
        body.getChildren().add(tiles);
        return body;
    }

    private Button productTile(String glyph, String title, Runnable action) {
        Label icon = new Label(glyph);
        icon.getStyleClass().add("product-card-icon");
        Label caption = new Label(title);
        caption.getStyleClass().add("product-card-title");
        caption.setWrapText(true);
        caption.setAlignment(Pos.CENTER);
        VBox graphic = new VBox(18, icon, caption);
        graphic.setAlignment(Pos.CENTER);
        Button tile = new Button();
        tile.setGraphic(graphic);
        tile.setAccessibleText(title);
        tile.setContentDisplay(javafx.scene.control.ContentDisplay.GRAPHIC_ONLY);
        tile.getStyleClass().add("product-card");
        tile.setMinSize(205, 195);
        tile.setPrefSize(218, 218);
        tile.setMaxSize(250, 230);
        tile.setOnAction(event -> action.run());
        return tile;
    }

    private void showCardServices() {
        VBox body = pageBody();
        body.setSpacing(0);
        body.getChildren().addAll(
                serviceRow("⚙", "Options sur cartes bancaires", () -> showCardList(CardPurpose.SETTINGS)),
                separator(),
                serviceRow("◉", "Opposition", this::showOppositionCardList),
                separator(),
                serviceRow("▣", "Recharge carte", this::showRechargeMenu));
        setScreen(Screen.CARD_SERVICES, "Services sur cartes", body);
    }

    private void showCardList(CardPurpose purpose) {
        cardPurpose = purpose;
        VBox body = pageBody();
        if (purpose == CardPurpose.OPPOSITION) {
            body.getChildren().addAll(sectionTitle("OPPOSITION DE CARTE"),
                    note("En cas de perte ou de vol, faites immédiatement opposition auprès de votre banque."),
                    note("Depuis le Maroc : 080 100 8100. Depuis l'étranger : +212 5 22 42 15 42. Après une opposition réelle, déclarez le vol à la police et confirmez votre demande à votre agence sous 48 heures ouvrées."),
                    note("Chargement de vos cartes…"));
        } else body.getChildren().add(note("Chargement de vos cartes…"));
        Screen next = purpose == CardPurpose.SETTINGS ? Screen.CARD_LIST_SETTINGS : Screen.OPPOSITION_CARD_LIST;
        String title = purpose == CardPurpose.SETTINGS ? "Liste des cartes" : "Choix de la carte à opposer";
        setScreen(next, title, body);
        String token = SessionManager.get().token();
        Async.run(() -> ProductsApi.INSTANCE.cards(token), result -> {
            cards.clear(); cards.addAll(result);
            body.getChildren().clear();
            if (purpose == CardPurpose.OPPOSITION) {
                body.getChildren().addAll(sectionTitle("OPPOSITION DE CARTE"),
                        note("En cas de perte ou de vol, faites immédiatement opposition auprès de votre banque."),
                        note("Depuis le Maroc : 080 100 8100. Depuis l'étranger : +212 5 22 42 15 42. Après une opposition réelle, déclarez le vol à la police et confirmez votre demande à votre agence sous 48 heures ouvrées."),
                        sectionTitle("VEUILLEZ CHOISIR LA CARTE À METTRE EN OPPOSITION"));
            } else body.getChildren().add(sectionTitle("VOS CARTES"));
            if (cards.isEmpty()) {
                body.getChildren().add(note("Aucune carte de paiement n'est rattachée à un compte courant actif."));
                return;
            }
            for (Card item : cards) {
                AccountData account = accounts.stream().filter(a -> a.id() == item.accountId()).findFirst().orElse(null);
                String accountText = account == null ? "Compte bancaire" : safe(account.label(), "Compte bancaire");
                String cardText = item.maskedNumber() + "\n" + accountText;
                if (purpose == CardPurpose.SETTINGS && item.blocked()) cardText += "\nCarte bloquée dans cette démonstration";
                Button card = serviceRow("▰", cardText, () -> {
                    selectedCard = item; cardDraftId = -1;
                    if (cardPurpose == CardPurpose.SETTINGS) showCardSettings(false);
                    else showOppositionDetails();
                });
                card.getStyleClass().add("card-list-row"); body.getChildren().add(card);
            }
        }, error -> {
            body.getChildren().setAll(note(errorMessage(error)));
        });
    }

    private void showCardSettings(boolean limits) {
        if (selectedCard == null) {
            information("Cartes", "Sélectionnez d'abord une carte.");
            showCardList(CardPurpose.SETTINGS);
            return;
        }
        if (cardDraftId != selectedCard.id()) {
            cardOptions.clear(); cardOptions.putAll(selectedCard.options());
            cardOptions.put("carte.bloquee", selectedCard.blocked());
            cardLimits.clear(); cardLimits.putAll(selectedCard.limits());
            cardDraftId = selectedCard.id();
        }
        VBox body = pageBody();
        body.setSpacing(18);
        HBox tabs = new HBox(0);
        tabs.getStyleClass().add("card-tabs");
        Button settingsTab = new Button("Paramètres");
        Button limitsTab = new Button("Plafonds");
        settingsTab.getStyleClass().add(limits ? "card-tab" : "card-tab-active");
        limitsTab.getStyleClass().add(limits ? "card-tab-active" : "card-tab");
        settingsTab.setMaxWidth(Double.MAX_VALUE);
        limitsTab.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(settingsTab, javafx.scene.layout.Priority.ALWAYS);
        HBox.setHgrow(limitsTab, javafx.scene.layout.Priority.ALWAYS);
        settingsTab.setOnAction(event -> showCardSettings(false));
        limitsTab.setOnAction(event -> showCardSettings(true));
        tabs.getChildren().addAll(settingsTab, limitsTab);
        body.getChildren().add(tabs);
        if (limits) {
            body.getChildren().add(buildCardLimits());
        } else {
            body.getChildren().add(buildCardOptions());
        }
        Screen next = limits ? Screen.CARD_LIMITS : Screen.CARD_OPTIONS;
        setScreen(next, "Paramètre des cartes", body);
        showActions(primaryAction("Valider", limits ? this::saveCardLimits : this::saveCardOptions));
    }

    private void saveCardOptions() {
        if (selectedCard == null) return;
        Map<String, Boolean> draft = new LinkedHashMap<>(cardOptions);
        String token = SessionManager.get().token(); long cardId = selectedCard.id();
        Async.run(() -> {
            ProductsApi.INSTANCE.saveOptions(token, cardId, draft);
            return ProductsApi.INSTANCE.cards(token);
        }, updated -> {
            cards.clear(); cards.addAll(updated);
            selectedCard = cards.stream().filter(card -> card.id() == cardId).findFirst().orElse(null);
            cardDraftId = -1; showCardSettings(false);
            information("Paramètres des cartes", "Vos paramètres ont été enregistrés dans votre espace.");
        }, error -> information("Paramètres des cartes", errorMessage(error)));
    }

    private void saveCardLimits() {
        if (selectedCard == null) return;
        Map<String, Integer> draft = new LinkedHashMap<>(cardLimits);
        String token = SessionManager.get().token(); long cardId = selectedCard.id();
        Async.run(() -> {
            ProductsApi.INSTANCE.saveLimits(token, cardId, draft);
            return ProductsApi.INSTANCE.cards(token);
        }, updated -> {
            cards.clear(); cards.addAll(updated);
            selectedCard = cards.stream().filter(card -> card.id() == cardId).findFirst().orElse(null);
            cardDraftId = -1; showCardSettings(true);
            information("Plafonds", "Vos plafonds ont été enregistrés dans votre espace.");
        }, error -> information("Plafonds", errorMessage(error)));
    }

    private void resetCardOptionsToDefaults() {
        cardOptions.clear();
        cardOptions.put("paiement.sansContact", false);
        cardOptions.put("paiement.tpeMaroc", false);
        cardOptions.put("paiement.enLigneMaroc", false);
        cardOptions.put("paiement.tpeEtranger", false);
        cardOptions.put("paiement.enLigneEtranger", false);
        cardOptions.put("retrait.gabEtranger", false);
        cardOptions.put("retrait.gabMarocConfreres", false);
        cardOptions.put("carte.bloquee", true);
    }

    private Node buildCardOptions() {
        cardSwitches.clear();
        VBox content = new VBox(18);
        content.getStyleClass().add("card-settings-content");
        content.getChildren().add(note("Vous pouvez activer ou désactiver à tout moment les services de votre carte bancaire ci-après."));
        content.getChildren().add(sectionTitle("Paiement"));
        content.getChildren().addAll(
                toggleRow("paiement.sansContact", "Paiement sans contact"),
                toggleRow("paiement.tpeMaroc", "Paiement TPE au Maroc"),
                toggleRow("paiement.enLigneMaroc", "Paiement en ligne au Maroc"),
                toggleRow("paiement.tpeEtranger", "Paiement TPE à l'étranger"),
                toggleRow("paiement.enLigneEtranger", "Paiement en ligne à l'étranger"));
        content.getChildren().add(sectionTitle("Retrait"));
        content.getChildren().addAll(
                toggleRow("retrait.gabEtranger", "Retrait depuis les GAB à l'étranger"),
                toggleRow("retrait.gabMarocConfreres", "Retrait au Maroc depuis les GAB des banques confrères"));
        content.getChildren().add(sectionTitle("Blocage de carte"));
        content.getChildren().add(note("Le blocage ci-dessous est simulé localement. Il n'est transmis à aucune banque."));
        content.getChildren().add(toggleRow("carte.bloquee", "Blocage de la carte"));
        return content;
    }

    private Node toggleRow(String key, String labelText) {
        boolean selected = cardOptions.getOrDefault(key, "carte.bloquee".equals(key));
        cardOptions.putIfAbsent(key, selected);
        boolean isBlockSwitch = "carte.bloquee".equals(key);
        boolean cardBlocked = cardOptions.getOrDefault("carte.bloquee", false);
        Label label = new Label(labelText);
        label.getStyleClass().add("card-setting-label");
        label.setWrapText(true);
        Region spacer = new Region();
        HBox.setHgrow(spacer, javafx.scene.layout.Priority.ALWAYS);

        ToggleButton toggle = new ToggleButton();
        toggle.setAccessibleText(labelText);
        toggle.setSelected(selected);
        toggle.getStyleClass().add("product-switch");
        toggle.setMinSize(58, 34);
        toggle.setPrefSize(58, 34);
        StackPane track = new StackPane();
        track.getStyleClass().add("product-switch-track");
        Circle thumb = new Circle(11);
        thumb.getStyleClass().add("product-switch-thumb");
        track.getChildren().add(thumb);
        StackPane.setAlignment(thumb, selected ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        toggle.setGraphic(track);
        toggle.setDisable(!isBlockSwitch && cardBlocked);
        cardSwitches.put(key, toggle);
        toggle.selectedProperty().addListener((observable, oldValue, value) -> {
            cardOptions.put(key, value);
            StackPane.setAlignment(thumb, value ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
            if (isBlockSwitch) {
                cardSwitches.forEach((otherKey, otherToggle) -> {
                    if (!"carte.bloquee".equals(otherKey)) {
                        if (value) otherToggle.setSelected(false);
                        otherToggle.setDisable(value);
                    }
                });
            }
        });
        HBox row = new HBox(16, label, spacer, toggle);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("card-setting-row");
        return row;
    }

    private Node buildCardLimits() {
        setDefaultLimitsIfNeeded();
        VBox content = new VBox(20);
        content.getStyleClass().add("card-limits-content");
        Button reset = new Button("Réinitialiser");
        reset.getStyleClass().add("card-reset-button");
        reset.setMaxWidth(Double.MAX_VALUE);
        reset.setOnAction(event -> {
            setDefaultLimits();
            showCardSettings(true);
        });
        content.getChildren().add(reset);
        content.getChildren().add(sectionTitle("NATIONAL"));
        content.getChildren().add(limitRow("Retrait National – GABs confrères (Journalier)", "national.cash", 4000));
        content.getChildren().add(limitRow("Paiement National TPE (Hebdomadaire)", "national.tpe", 7000));
        content.getChildren().add(limitRow("Paiement National ECOM (Hebdomadaire)", "national.ecom", 7000));
        content.getChildren().add(sectionTitle("INTERNATIONAL"));
        content.getChildren().add(limitRow("Retrait International (Journalier)", "international.cash", 4000));
        content.getChildren().add(limitRow("Paiement International TPE (Hebdomadaire)", "international.tpe", 7000));
        content.getChildren().add(limitRow("Paiement International ECOM (Hebdomadaire)", "international.ecom", 7000));
        return content;
    }

    private Node limitRow(String title, String key, int max) {
        int value = Math.min(cardLimits.getOrDefault(key, max), max);
        cardLimits.put(key, value);
        Label name = new Label(title);
        name.getStyleClass().add("limit-title");
        name.setWrapText(true);
        Slider slider = new Slider(0, max, value);
        slider.getStyleClass().add("limit-slider");
        slider.setShowTickLabels(false);
        TextField amount = new TextField(Integer.toString(value));
        amount.getStyleClass().add("limit-value");
        amount.setPrefColumnCount(5);
        Label currency = new Label("DHS");
        currency.getStyleClass().add("limit-currency");
        Label min = new Label("0");
        Label maxLabel = new Label(Integer.toString(max));
        HBox.setHgrow(slider, javafx.scene.layout.Priority.ALWAYS);
        HBox controls = new HBox(10, slider, amount, currency);
        controls.setAlignment(Pos.CENTER_LEFT);
        HBox bounds = new HBox();
        Region gap = new Region();
        HBox.setHgrow(gap, javafx.scene.layout.Priority.ALWAYS);
        bounds.getChildren().addAll(min, gap, maxLabel);
        bounds.getStyleClass().add("limit-bounds");
        slider.valueProperty().addListener((observable, oldValue, newValue) -> {
            int rounded = (int) Math.round(newValue.doubleValue());
            cardLimits.put(key, rounded);
            if (!amount.isFocused()) amount.setText(Integer.toString(rounded));
        });
        amount.setOnAction(event -> updateLimitFromField(key, max, slider, amount));
        amount.focusedProperty().addListener((observable, wasFocused, focused) -> {
            if (!focused) updateLimitFromField(key, max, slider, amount);
        });
        VBox row = new VBox(8, name, controls, bounds);
        row.getStyleClass().add("limit-row");
        return row;
    }

    private void updateLimitFromField(String key, int max, Slider slider, TextField field) {
        try {
            int value = Integer.parseInt(field.getText().trim());
            value = Math.max(0, Math.min(max, value));
            cardLimits.put(key, value);
            slider.setValue(value);
            field.setText(Integer.toString(value));
        } catch (RuntimeException invalid) {
            field.setText(Integer.toString(cardLimits.getOrDefault(key, 0)));
        }
    }

    private void setDefaultLimitsIfNeeded() {
        if (cardLimits.isEmpty()) setDefaultLimits();
    }

    private void setDefaultLimits() {
        cardLimits.put("national.cash", 4000);
        cardLimits.put("national.tpe", 7000);
        cardLimits.put("national.ecom", 7000);
        cardLimits.put("international.cash", 4000);
        cardLimits.put("international.tpe", 7000);
        cardLimits.put("international.ecom", 7000);
    }

    private void showOppositionCardList() { showCardList(CardPurpose.OPPOSITION); }

    private void showOppositionDetails() {
        incidentTypeSelect = new ComboBox<>(FXCollections.observableArrayList("Volée", "Perdue", "Endommagée", "Utilisation frauduleuse"));
        incidentTypeSelect.setValue("Volée");
        incidentTypeSelect.setMaxWidth(Double.MAX_VALUE);
        secretLostSelect = new ComboBox<>(FXCollections.observableArrayList("Oui", "Non"));
        secretLostSelect.setValue("Oui");
        secretLostSelect.setMaxWidth(Double.MAX_VALUE);
        incidentDatePicker = new DatePicker(LocalDate.now());
        incidentDatePicker.setMaxWidth(Double.MAX_VALUE);
        incidentTimeField = new TextField(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")));
        incidentTimeField.setPromptText("HH:mm");
        incidentCityField = new TextField();
        incidentCityField.setPromptText("Ville présumée de l'incident");
        incidentCountrySelect = new ComboBox<>(FXCollections.observableArrayList("Maroc", "France", "Espagne", "Autre"));
        incidentCountrySelect.setValue("Maroc");
        incidentCountrySelect.setMaxWidth(Double.MAX_VALUE);

        VBox body = pageBody();
        body.getStyleClass().add("opposition-form");
        body.getChildren().addAll(
                sectionTitle("OPPOSITION DE CARTE"),
                note(selectedCard == null ? "Carte sélectionnée" : selectedCard.maskedNumber()),
                labeledField("DÉCLAREZ L'INCIDENT", incidentTypeSelect),
                labeledField("Votre code secret a-t-il aussi été perdu ou volé ?", secretLostSelect),
                labeledField("Date présumée de l'incident", incidentDatePicker),
                labeledField("Heure présumée de l'incident", incidentTimeField),
                labeledField("Ville présumée de l'incident", incidentCityField),
                labeledField("Pays", incidentCountrySelect));
        setScreen(Screen.OPPOSITION_DETAILS, "Détails de l'opposition", body);
        showActions(
                secondaryAction("Annuler", this::showOppositionCardList),
                primaryAction("Suivant", this::validateOppositionDetails));
    }

    private void validateOppositionDetails() {
        if (incidentTypeSelect == null || incidentTypeSelect.getValue() == null
                || incidentDatePicker == null || incidentDatePicker.getValue() == null
                || incidentTimeField == null || !incidentTimeField.getText().matches("\\d{2}:\\d{2}")
                || incidentCountrySelect == null || incidentCountrySelect.getValue() == null) {
            information("Opposition", "Renseignez l'incident, la date, l'heure et le pays.");
            return;
        }
        showOppositionConfirmation();
    }

    private void showOppositionConfirmation() {
        VBox body = pageBody();
        body.getChildren().addAll(
                sectionTitle("OPPOSITION DE CARTE"),
                note("Mise en opposition d'une carte"),
                note((selectedCard == null ? "Carte s\u00e9lectionn\u00e9e" : selectedCard.maskedNumber()) + "\n"
                        + "Incident : " + incidentTypeSelect.getValue() + "\n"
                        + "Code secret perdu ou vol? : " + secretLostSelect.getValue() + "\n"
                        + "Date : " + incidentDatePicker.getValue() + "\n"
                        + "Heure : " + incidentTimeField.getText() + "\n"
                        + "Ville : " + (incidentCityField.getText().isBlank() ? "Non renseign\u00e9e" : incidentCityField.getText())
                        + "\nPays : " + incidentCountrySelect.getValue()),
                sectionTitle("N'oubliez pas :"),
                note("Apr\u00e8s une opposition r\u00e9elle, faites une d\u00e9claration \u00e0 la police et adressez-vous \u00e0 votre agence sous 48 heures ouvr\u00e9es."));
        setScreen(Screen.OPPOSITION_CONFIRM, "Confirmation opposition", body);
        showActions(
                secondaryAction("Abandonner", this::showCardServices),
                primaryAction("Confirmer", this::submitOpposition));
    }

    private void submitOpposition() {
        if (selectedCard == null) return;
        String token = SessionManager.get().token();
        long cardId = selectedCard.id();
        Async.run(() -> ProductsApi.INSTANCE.oppose(token, cardId, incidentTypeSelect.getValue(),
                "Oui".equals(secretLostSelect.getValue()), incidentDatePicker.getValue().toString(),
                incidentTimeField.getText().trim(), incidentCityField.getText().trim(), incidentCountrySelect.getValue()),
                receipt -> {
                    oppositionReceipt = receipt;
                    Async.run(() -> ProductsApi.INSTANCE.cards(token), updated -> {
                        cards.clear(); cards.addAll(updated);
                        selectedCard = cards.stream().filter(card -> card.id() == cardId).findFirst().orElse(selectedCard);
                        cardDraftId = -1;
                        showOppositionDone();
                    }, error -> showOppositionDone());
                }, error -> information("Opposition", errorMessage(error)));
    }

    private void showOppositionDone() {
        VBox body = pageBody();
        body.getChildren().addAll(
                sectionTitle("OPPOSITION DE CARTE"),
                note("Demande enregistr\u00e9e : " + (oppositionReceipt == null ? "" : oppositionReceipt.reference())),
                note((selectedCard == null ? "La carte" : selectedCard.maskedNumber())
                        + " est maintenant indiqu\u00e9e comme bloqu\u00e9e dans cette application."),
                sectionTitle("En cas de perte ou de vol r\u00e9el"),
                note("Appelez imm\u00e9diatement BANK OF AFRICA au 080 100 8100 au Maroc ou au +212 5 22 42 15 42 depuis l'\u00e9tranger. Apr\u00e8s une opposition r\u00e9elle, d\u00e9clarez le vol \u00e0 la police et confirmez votre demande \u00e0 votre agence sous 48 heures ouvr\u00e9es."));
        setScreen(Screen.OPPOSITION_DONE, "R\u00e9sultat de la simulation", body);
        showActions(primaryAction("Retour aux services", this::showCardServices));
    }

    private void showRechargeMenu() {
        VBox body = pageBody();
        body.getChildren().addAll(
                note("Veuillez choisir une fonctionnalité"),
                serviceRow("▣", "RECHARGE CARTE", this::showRechargeCards),
                separator(),
                serviceRow("▤", "HISTORIQUE", this::showRechargeHistory));
        setScreen(Screen.RECHARGES, "Recharges cartes prépayées", body);
    }

    private void showRechargeCards() {
        VBox body = pageBody();
        body.getChildren().add(note("Sélectionner une carte"));
        body.getChildren().add(note("Chargement des cartes prépayées…"));
        setScreen(Screen.RECHARGE_CARDS, "Recharges cartes prépayées", body);
        String token = SessionManager.get().token();
        Async.run(() -> ProductsApi.INSTANCE.rechargeCards(token), prepaid -> {
            body.getChildren().clear();
            body.getChildren().add(note("Sélectionner une carte"));
            if (prepaid.isEmpty()) body.getChildren().add(note("Pas d'élément à afficher"));
            else prepaid.forEach(card -> body.getChildren().add(readOnlyRow("▣",
                    card.label() + " — " + card.balance() + " " + card.currency())));
        }, error -> body.getChildren().setAll(note(errorMessage(error))));
    }

    private void showRechargeHistory() {
        VBox body = pageBody();
        body.getChildren().addAll(sectionTitle("HISTORIQUE"), note("Chargement de l'historique…"));
        setScreen(Screen.RECHARGE_HISTORY, "Recharges cartes prépayées", body);
        String token = SessionManager.get().token();
        Async.run(() -> ProductsApi.INSTANCE.rechargeHistory(token), history -> {
            body.getChildren().clear(); body.getChildren().add(sectionTitle("HISTORIQUE"));
            if (history.isEmpty()) body.getChildren().add(note("Aucune recharge enregistrée."));
            history.forEach(item -> body.getChildren().add(note(item.label() + " — " + item.amount()
                    + " MAD\\n" + item.createdAt() + "\\nRéférence : " + item.reference())));
        }, error -> body.getChildren().setAll(sectionTitle("HISTORIQUE"), note(errorMessage(error))));
    }

    private void showUsefulInfo() {
        VBox body = pageBody();
        body.getChildren().add(
                serviceRow("ⓘ", "FAQ", this::showFaq));
        setScreen(Screen.USEFUL_INFO, "Informations utiles", body);
    }

    private void showFaq() {
        faqSearchField = new TextField();
        faqSearchField.setPromptText("Rechercher");
        faqSearchField.getStyleClass().add("faq-search");
        faqSections = new VBox(12);
        faqSections.getStyleClass().add("faq-sections");
        faqSearchField.textProperty().addListener((observable, oldValue, newValue) -> renderFaqSections());
        VBox body = pageBody();
        body.getChildren().addAll(faqSearchField, faqSections);
        setScreen(Screen.FAQ, "FAQ", body);
        renderFaqSections();
    }

    private void renderFaqSections() {
        if (faqSections == null) return;
        String query = faqSearchField == null ? "" : faqSearchField.getText().trim().toLowerCase(Locale.FRENCH);
        faqSections.getChildren().clear();
        Map<String, List<String>> data = faqData();
        Map<String, String> answers = faqAnswers();
        int matches = 0;
        for (Map.Entry<String, List<String>> entry : data.entrySet()) {
            List<String> questions = entry.getValue().stream()
                    .filter(question -> query.isEmpty()
                            || question.toLowerCase(Locale.FRENCH).contains(query)
                            || entry.getKey().toLowerCase(Locale.FRENCH).contains(query)
                            || answers.getOrDefault(question, "").toLowerCase(Locale.FRENCH).contains(query))
                    .toList();
            if (questions.isEmpty()) continue;
            matches += questions.size();
            VBox questionList = new VBox();
            questionList.getStyleClass().add("faq-question-list");
            for (String question : questions) {
                String answer = answers.get(question);
                if (answer == null) {
                    Label item = new Label("⌄   " + question);
                    item.getStyleClass().add("faq-question");
                    item.setWrapText(true);
                    questionList.getChildren().add(item);
                } else {
                    Label answerText = new Label(answer);
                    answerText.getStyleClass().add("faq-answer");
                    answerText.setWrapText(true);
                    TitledPane item = new TitledPane(question, answerText);
                    item.getStyleClass().add("faq-item");
                    item.setExpanded(!query.isEmpty()
                            && answer.toLowerCase(Locale.FRENCH).contains(query));
                    questionList.getChildren().add(item);
                }
            }
            TitledPane section = new TitledPane(entry.getKey(), questionList);
            section.getStyleClass().add("faq-section");
            section.setExpanded(!query.isEmpty()
                    || entry.getKey().equals("Cartes bancaires et moyens de paiement"));
            faqSections.getChildren().add(section);
        }
        if (matches == 0) {
            Label empty = new Label("Aucun résultat");
            empty.getStyleClass().add("document-empty-message");
            faqSections.getChildren().add(empty);
        }
    }

    private Map<String, List<String>> faqData() {
        Map<String, List<String>> data = new LinkedHashMap<>();
        data.put("Connexion et sécurité", List.of(
                "Comment récupérer mes identifiants et mes codes ?",
                "Qu’est-ce qu’un code de confirmation mobile ?",
                "Comment changer mon code de confirmation mobile ?",
                "Comment réinitialiser le code de confirmation mobile en cas d’oubli ?",
                "Comment supprimer les appareils enregistrés à la confirmation mobile ?",
                "Comment utiliser l’authentification forte ?",
                "Comment renseigner ou modifier son numéro de téléphone et adresse e-mail ?"));
        data.put("Cartes bancaires et moyens de paiement", List.of(
                "Comment commander un chéquier ?",
                "Comment souscrire à une carte ?",
                "Comment réinitialiser le code PIN de la carte ?",
                "Comment gérer les paramètres de ma carte de paiement ?",
                "En cas de perte ou de vol de la carte, que faire ?"));
        data.put("Contact Conseiller", List.of(
                "Comment contacter mon conseiller ?",
                "Où trouver les horaires et jours d’ouverture d’une agence Bank Of Africa ?"));
        data.put("Gestion comptes et contrats", List.of(
                "Comment rechercher une opération sur mes comptes bancaires ?",
                "Comment avoir un RIB/IBAN ?",
                "Comment obtenir un relevé ou un extrait de compte ?"));
        data.put("Virements", List.of(
                "Comment effectuer un virement vers un compte externe depuis l’application mobile BMCE Direct ?",
                "Comment gérer les bénéficiaires ?",
                "Comment effectuer un virement entre mes comptes ?",
                "Comment consulter mes virements en attente ?"));
        data.put("Paiement de factures", List.of(
                "Comment payer une facture sur BMCE Direct ?",
                "Comment ajouter un facturier à mes favoris ?"));
        return data;
    }

    private Map<String, String> faqAnswers() {
        Map<String, String> answers = new LinkedHashMap<>();
        answers.put("Comment r\u00e9cup\u00e9rer mes identifiants et mes codes ?",
                "Utilisez le lien de r\u00e9cup\u00e9ration sur l'\u00e9cran de connexion ou contactez votre agence BANK OF AFRICA. Ne communiquez jamais votre mot de passe ni un code re\u00e7u par SMS.");
        answers.put("Qu\u2019est-ce qu\u2019un code de confirmation mobile ?",
                "C'est un code temporaire de s\u00e9curit\u00e9 qui sert \u00e0 confirmer certaines op\u00e9rations. Il est personnel et ne doit \u00eatre communiqu\u00e9 \u00e0 personne.");
        answers.put("Comment changer mon code de confirmation mobile ?",
                "Le changement se fait dans les param\u00e8tres de s\u00e9curit\u00e9 de l'application bancaire officielle. Cette d\u00e9monstration ne g\u00e8re pas le code de confirmation mobile.");
        answers.put("Comment r\u00e9initialiser le code de confirmation mobile en cas d\u2019oubli ?",
                "Contactez votre conseiller ou votre agence BANK OF AFRICA afin de v\u00e9rifier votre identit\u00e9 et r\u00e9initialiser ce code. Ne partagez pas vos codes temporaires.");
        answers.put("Comment supprimer les appareils enregistr\u00e9s \u00e0 la confirmation mobile ?",
                "Dans l'application officielle, ouvrez les param\u00e8tres de s\u00e9curit\u00e9 et la gestion des appareils. Cette fonction n'est pas fournie par la d\u00e9monstration SmartBanking.");
        answers.put("Comment utiliser l\u2019authentification forte ?",
                "V\u00e9rifiez le montant et le b\u00e9n\u00e9ficiaire dans l'application officielle, puis confirmez uniquement si vous avez initi\u00e9 l'op\u00e9ration. Ne validez jamais une demande inattendue.");
        answers.put("Comment renseigner ou modifier son num\u00e9ro de t\u00e9l\u00e9phone et adresse e-mail ?",
                "Mettez vos coordonn\u00e9es \u00e0 jour dans l'application officielle ou demandez \u00e0 votre agence de les modifier apr\u00e8s v\u00e9rification de votre identit\u00e9.");
        answers.put("Comment commander un ch\u00e9quier ?",
                "Dans Menu > Ch\u00e9quiers > Commande ch\u00e9quier, choisissez un compte courant, le type de ch\u00e9quier et 25 ou 50 ch\u00e8ques, puis confirmez. La demande est enregistr\u00e9e dans le backend de d\u00e9monstration et n'est pas envoy\u00e9e \u00e0 la banque.");
        answers.put("Comment souscrire \u00e0 une carte ?",
                "La souscription n'est pas disponible dans ce Menu. Utilisez l'application bancaire officielle ou contactez votre conseiller pour conna\u00eetre les cartes et leurs conditions.");
        answers.put("Comment r\u00e9initialiser le code PIN de la carte ?",
                "Cette d\u00e9monstration ne modifie pas le PIN. Contactez BANK OF AFRICA au 080 100 8100 au Maroc ou au +212 5 22 42 15 42 depuis l'\u00e9tranger, ou demandez conseil \u00e0 votre agence.");
        answers.put("Comment g\u00e9rer les param\u00e8tres de ma carte de paiement ?",
                "Ouvrez Menu > Services sur cartes > Options sur cartes bancaires. Modifiez les options ou les plafonds puis choisissez Valider. Les valeurs sont enregistr\u00e9es pour votre compte dans la base locale de d\u00e9monstration.");
        answers.put("En cas de perte ou de vol de la carte, que faire ?",
                "Pour une vraie carte, appelez imm\u00e9diatement BANK OF AFRICA au 080 100 8100 au Maroc ou au +212 5 22 42 15 42 depuis l'\u00e9tranger. D\u00e9clarez ensuite le vol \u00e0 la police et confirmez-le \u00e0 votre agence. Le formulaire de cette application ne bloque qu'une carte de d\u00e9monstration.");
        answers.put("Comment contacter mon conseiller ?",
                "Consultez le nom et les coordonn\u00e9es du conseiller dans votre espace client, ou contactez votre agence BANK OF AFRICA. N'envoyez jamais de mot de passe par e-mail ou messagerie.");
        answers.put("O\u00f9 trouver les horaires et jours d\u2019ouverture d\u2019une agence Bank Of Africa ?",
                "Les horaires varient selon l'agence. V\u00e9rifiez-les dans les informations officielles BANK OF AFRICA ou appelez directement l'agence avant de vous d\u00e9placer.");
        answers.put("Comment rechercher une op\u00e9ration sur mes comptes bancaires ?",
                "Dans l'application bancaire officielle, ouvrez Transactions et filtrez par compte, p\u00e9riode ou montant. La recherche historique d\u00e9taill\u00e9e n'est pas incluse dans cette d\u00e9monstration.");
        answers.put("Comment avoir un RIB/IBAN ?",
                "Dans cette application, ouvrez Menu > Relev\u00e9s et documents > RIB/IBAN, puis utilisez Copier. Les coordonn\u00e9es affich\u00e9es viennent du compte reli\u00e9 \u00e0 votre session.");
        answers.put("Comment obtenir un relev\u00e9 ou un extrait de compte ?",
                "La fonction de relev\u00e9s n'est pas disponible dans ce Menu. T\u00e9l\u00e9chargez votre document depuis l'application bancaire officielle ou demandez-le \u00e0 votre agence.");
        answers.put("Comment effectuer un virement vers un compte externe depuis l\u2019application mobile BMCE Direct ?",
                "Dans l'application officielle, ouvrez Virements, choisissez le compte \u00e0 d\u00e9biter, le b\u00e9n\u00e9ficiaire et le montant, puis v\u00e9rifiez les informations avant confirmation. Cette d\u00e9monstration ne transmet aucun virement.");
        answers.put("Comment g\u00e9rer les b\u00e9n\u00e9ficiaires ?",
                "G\u00e9rez vos b\u00e9n\u00e9ficiaires dans la rubrique Virements de l'application bancaire officielle. V\u00e9rifiez toujours le nom et le RIB avant d'enregistrer un b\u00e9n\u00e9ficiaire.");
        answers.put("Comment effectuer un virement entre mes comptes ?",
                "Dans l'application officielle, choisissez Virement entre mes comptes, s\u00e9lectionnez les comptes source et destination, indiquez le montant et confirmez apr\u00e8s v\u00e9rification. Cette op\u00e9ration n'est pas disponible ici.");
        answers.put("Comment consulter mes virements en attente ?",
                "Consultez la rubrique Virements en attente de l'application bancaire officielle. Le tableau de bord de cette d\u00e9monstration n'affiche que les donn\u00e9es pr\u00e9vues par son service local.");
        answers.put("Comment payer une facture sur BMCE Direct ?",
                "Dans l'application officielle, ouvrez Paiement de factures, choisissez le facturier, saisissez la r\u00e9f\u00e9rence demand\u00e9e et v\u00e9rifiez le montant avant confirmation. Aucun paiement de facture n'est transmis par cette d\u00e9monstration.");
        answers.put("Comment ajouter un facturier \u00e0 mes favoris ?",
                "Dans l'application officielle, ouvrez Paiement de factures, recherchez le facturier et utilisez l'action Ajouter aux favoris si elle est propos\u00e9e. Cette fonction n'est pas disponible dans la d\u00e9monstration.");
        return answers;
    }

    private Node sectionTitle(String text) {
        Label title = new Label(text);
        title.getStyleClass().add("card-section-title");
        title.setWrapText(true);
        return title;
    }

    private Node readOnlyRow(String glyph, String title) {
        Label icon = new Label(glyph);
        icon.getStyleClass().add("service-row-icon");
        Label text = new Label(title);
        text.getStyleClass().add("service-row-title");
        text.setWrapText(true);
        HBox graphic = new HBox(18, icon, text);
        graphic.setAlignment(Pos.CENTER_LEFT);
        graphic.getStyleClass().add("read-only-service-row");
        graphic.setMinHeight(64);
        return graphic;
    }

    private Button primaryAction(String text, Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add("product-action-primary");
        button.setMaxWidth(Double.MAX_VALUE);
        button.setOnAction(event -> action.run());
        HBox.setHgrow(button, javafx.scene.layout.Priority.ALWAYS);
        return button;
    }

    private Button secondaryAction(String text, Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add("product-action-secondary");
        button.setMaxWidth(Double.MAX_VALUE);
        button.setOnAction(event -> action.run());
        HBox.setHgrow(button, javafx.scene.layout.Priority.ALWAYS);
        return button;
    }

    private void showActions(Node... actions) {
        if (actionBar == null) return;
        actionBar.getChildren().setAll(actions);
        boolean visible = actions.length > 0;
        actionBar.setVisible(visible);
        actionBar.setManaged(visible);
    }

    private void showDemoNotice(String message) {
        information("Démonstration locale", message);
    }

    private void returnAfterRib() {
        switch (returnAfterRib) {
            case SEARCH_RESULTS -> showSearchResults();
            case DOCUMENT_SEARCH -> showDocumentSearch();
            case DOCUMENTS -> showDocuments();
            default -> showDocumentsHome();
        }
    }

    private void showChequiers() {
        VBox body = pageBody();
        body.setSpacing(0);
        body.getChildren().addAll(
                serviceRow("▤", "Commande chéquier", this::showCheckbookOrder),
                separator(),
                serviceRow("ⓘ", "Statut des demandes", this::showCheckbookStatus));
        setScreen(Screen.CHEQUIERS, "Chéquiers", body);
    }

    private void showCheckbookOrder() {
        checkbookAccountSelect = new ComboBox<>();
        checkbookAccountSelect.getStyleClass().add("search-combo");
        checkbookAccountSelect.setMaxWidth(Double.MAX_VALUE);
        checkbookAccountSelect.setConverter(new StringConverter<>() {
            @Override public String toString(AccountData account) { return account == null ? "" : maskedAccountLabel(account); }
            @Override public AccountData fromString(String value) { return null; }
        });
        checkbookTypeSelect = new ComboBox<>(FXCollections.observableArrayList("Normal", "Barr?"));
        checkbookTypeSelect.getStyleClass().add("search-combo");
        checkbookTypeSelect.setMaxWidth(Double.MAX_VALUE);
        checkbookCountSelect = new ComboBox<>(FXCollections.observableArrayList("25", "50"));
        checkbookCountSelect.getStyleClass().add("search-combo");
        checkbookCountSelect.setMaxWidth(Double.MAX_VALUE);

        VBox body = pageBody();
        body.getStyleClass().add("checkbook-form");
        body.getChildren().addAll(
                sectionTitle("COMMANDER UN CH\u00c9QUIER"),
                labeledField("Sur le compte", checkbookAccountSelect),
                note("Quel type de ch\u00e9quier souhaitez-vous ?"),
                labeledField("Type de ch\u00e9quier", checkbookTypeSelect),
                labeledField("Nombre de ch\u00e8ques", checkbookCountSelect),
                note("La demande sera enregistr\u00e9e dans l'historique de cette d\u00e9monstration."));
        setScreen(Screen.CHEQUIER_ORDER, "Commande de ch\u00e9quier", body);
        refreshCheckbookAccountChoices();
        checkbookTypeSelect.setValue(checkbookDraftType);
        checkbookCountSelect.setValue(checkbookDraftCount);
        showActions(primaryAction("VALIDER", this::validateCheckbookOrder));
    }

    private void validateCheckbookOrder() {
        if (checkbookAccountSelect == null || checkbookAccountSelect.getValue() == null
                || checkbookTypeSelect == null || checkbookTypeSelect.getValue() == null
                || checkbookCountSelect == null || checkbookCountSelect.getValue() == null) {
            information("Commande de ch\u00e9quier", "S\u00e9lectionnez un compte courant, le type et le nombre de ch\u00e8ques.");
            return;
        }
        AccountData account = checkbookAccountSelect.getValue();
        checkbookDraftAccountId = account.id();
        checkbookDraftAccount = maskedAccountLabel(account);
        checkbookDraftType = checkbookTypeSelect.getValue();
        checkbookDraftCount = checkbookCountSelect.getValue();
        showCheckbookReview();
    }

    private void showCheckbookReview() {
        VBox body = pageBody();
        body.getChildren().addAll(
                sectionTitle("R\u00c9CAPITULATIF DE LA DEMANDE"),
                note("Compte : " + checkbookDraftAccount),
                note("Type de ch\u00e9quier : " + checkbookDraftType),
                note("Nombre de ch\u00e8ques : " + checkbookDraftCount));
        setScreen(Screen.CHEQUIER_REVIEW, "Confirmation de commande", body);
        showActions(
                secondaryAction("Modifier", this::showCheckbookOrder),
                primaryAction("Confirmer", this::confirmCheckbookOrder));
    }

    private void confirmCheckbookOrder() {
        String token = SessionManager.get().token();
        Async.run(() -> ProductsApi.INSTANCE.createCheckbook(token, checkbookDraftAccountId,
                checkbookDraftType, Integer.parseInt(checkbookDraftCount)), receipt -> {
                    checkbookReceipt = receipt;
                    showCheckbookDone();
                }, error -> information("Commande de ch\u00e9quier", errorMessage(error)));
    }

    private void showCheckbookDone() {
        VBox body = pageBody();
        body.getChildren().addAll(
                sectionTitle("Commande de ch\u00e9quier enregistr\u00e9e"),
                note((checkbookReceipt == null ? checkbookDraftAccount : checkbookReceipt.accountLabel()) + "\n"
                        + checkbookDraftType + " \u2014 " + checkbookDraftCount + " ch\u00e8ques"),
                note("R\u00e9f\u00e9rence : " + (checkbookReceipt == null ? "" : checkbookReceipt.reference())));
        setScreen(Screen.CHEQUIER_DONE, "R\u00e9sultat de la demande", body);
        showActions(primaryAction("Terminer", this::showChequiers));
    }

    private void showCheckbookStatus() {
        VBox body = pageBody();
        body.getChildren().add(sectionTitle("Statut des demandes"));
        body.getChildren().add(note("Chargement de vos demandes?"));
        setScreen(Screen.CHEQUIER_STATUS, "Statut des demandes", body);
        String token = SessionManager.get().token();
        Async.run(() -> ProductsApi.INSTANCE.checkbooks(token), requests -> {
            body.getChildren().clear(); body.getChildren().add(sectionTitle("Statut des demandes"));
            if (requests.isEmpty()) body.getChildren().add(note("Aucune demande enregistr\u00e9e."));
            for (ProductsApi.CheckbookRequest request : requests) {
                body.getChildren().add(note(request.accountLabel() + " \u2014 " + request.chequeType() + " \u2014 "
                        + request.chequeCount() + " ch\u00e8ques\n\u00c9tat : Enregistr\u00e9e\nR\u00e9f\u00e9rence : " + request.reference()));
            }
        }, error -> body.getChildren().setAll(sectionTitle("Statut des demandes"), note(errorMessage(error))));
    }

    private Button serviceRow(String glyph, String title, Runnable action) {
        Label icon = new Label(glyph);
        icon.getStyleClass().add("service-row-icon");
        Label text = new Label(title);
        text.getStyleClass().add("service-row-title");
        Label arrow = new Label("›");
        arrow.getStyleClass().add("service-row-arrow");
        Region spacer = new Region();
        HBox.setHgrow(spacer, javafx.scene.layout.Priority.ALWAYS);
        HBox graphic = new HBox(18, icon, text, spacer, arrow);
        graphic.setAlignment(Pos.CENTER_LEFT);
        Button row = new Button();
        row.setGraphic(graphic);
        row.setAccessibleText(title);
        row.setContentDisplay(javafx.scene.control.ContentDisplay.GRAPHIC_ONLY);
        row.setMaxWidth(Double.MAX_VALUE);
        row.setMinHeight(72);
        row.getStyleClass().add("service-row");
        row.setOnAction(event -> action.run());
        return row;
    }

    private Region separator() {
        Region line = new Region();
        line.getStyleClass().add("service-separator");
        line.setMinHeight(1);
        line.setPrefHeight(1);
        line.setMaxHeight(1);
        return line;
    }

    private void showDocumentsHome() {
        VBox body = pageBody();
        body.setSpacing(0);
        body.getChildren().add(serviceRow("\u25a4", "RIB/IBAN", () -> {
            returnAfterRib = Screen.DOCUMENTS_HOME;
            showRib();
        }));
        setScreen(Screen.DOCUMENTS_HOME, "Relev\u00e9s et documents", body);
    }
    private void showDocuments() {
        VBox body = pageBody();
        VBox results = new VBox(0);
        results.getStyleClass().add("document-results");
        Label heading = new Label("Vos derniers relevés :");
        heading.getStyleClass().add("document-results-title");
        Label empty = new Label("Aucun document ne correspond à cette recherche");
        empty.getStyleClass().add("document-empty-message");
        empty.setWrapText(true);
        results.getChildren().addAll(heading, empty);
        Button search = new Button("Rechercher d'autres documents");
        search.getStyleClass().add("document-search-button");
        search.setMaxWidth(Double.MAX_VALUE);
        search.setMinHeight(64);
        search.setOnAction(event -> showDocumentSearch());
        body.getChildren().addAll(results, search);
        setScreen(Screen.DOCUMENTS, "Avis et relevés bancaires", body);
    }

    private void showDocumentSearch() {
        accountSelect = new ComboBox<>();
        accountSelect.setPromptText("Sélectionnez un compte");
        accountSelect.setMaxWidth(Double.MAX_VALUE);
        accountSelect.getStyleClass().add("search-combo");
        accountSelect.setConverter(new StringConverter<>() {
            @Override public String toString(AccountData account) {
                return account == null ? "" : account.label() + "   ·   " + safe(account.rib(), "RIB indisponible");
            }
            @Override public AccountData fromString(String value) { return null; }
        });
        accountSelect.setItems(FXCollections.observableArrayList(accounts));
        AccountData current = currentAccount();
        if (current != null) accountSelect.setValue(current);
        else if (!accounts.isEmpty()) accountSelect.setValue(accounts.get(0));

        documentDatePicker = new DatePicker(LocalDate.now());
        documentDatePicker.setMaxWidth(Double.MAX_VALUE);
        documentDatePicker.setPromptText("Sélectionnez une date");
        documentDatePicker.setConverter(new StringConverter<>() {
            private final DateTimeFormatter display = new DateTimeFormatterBuilder().parseCaseInsensitive()
                    .appendPattern("EEEE d MMMM yyyy").toFormatter(Locale.FRENCH);
            private final DateTimeFormatter parse = DateTimeFormatter.ofPattern("d/M/uuuu", Locale.FRENCH);
            @Override public String toString(LocalDate date) {
                if (date == null) return "";
                String value = display.format(date);
                return value.substring(0, 1).toUpperCase(Locale.FRENCH) + value.substring(1);
            }
            @Override public LocalDate fromString(String value) {
                if (value == null || value.isBlank()) return null;
                try { return LocalDate.parse(value.trim(), display); }
                catch (java.time.format.DateTimeParseException ignored) { return LocalDate.parse(value.trim(), parse); }
            }
        });

        statementRadio = new RadioButton("Relevé");
        noticeRadio = new RadioButton("Avis");
        ToggleGroup nature = new ToggleGroup();
        statementRadio.setToggleGroup(nature);
        noticeRadio.setToggleGroup(nature);
        statementRadio.setSelected(true);
        statementRadio.getStyleClass().add("document-radio");
        noticeRadio.getStyleClass().add("document-radio");
        HBox natureOptions = new HBox(28, statementRadio, noticeRadio);
        natureOptions.setAlignment(Pos.CENTER_LEFT);

        documentTypeSelect = new ComboBox<>(FXCollections.observableArrayList("Tous les types"));
        documentTypeSelect.setPromptText("LE TYPE DE DOCUMENT");
        documentTypeSelect.setMaxWidth(Double.MAX_VALUE);
        documentTypeSelect.getStyleClass().add("search-combo");

        searchFeedback = new Label();
        searchFeedback.getStyleClass().add("search-feedback");
        searchFeedback.setWrapText(true);
        searchFeedback.setVisible(false);
        searchFeedback.setManaged(false);

        VBox body = pageBody();
        body.getStyleClass().add("document-search-page");
        body.setSpacing(18);
        body.getChildren().addAll(
                labeledField("COMPTE", accountSelect),
                labeledField("SÉLECTIONNEZ UNE DATE *", documentDatePicker),
                note("Les résultats seront affichés avec une profondeur de deux mois à partir de la date que vous avez choisie"),
                radioField("SÉLECTIONNEZ LA NATURE DU DOCUMENT *", natureOptions),
                labeledField("LE TYPE DE DOCUMENT", documentTypeSelect),
                searchFeedback);

        Button validate = new Button("Valider");
        validate.getStyleClass().add("search-validate-button");
        validate.setMaxWidth(Double.MAX_VALUE);
        validate.setMinHeight(56);
        validate.setOnAction(event -> validateDocumentSearch());
        body.getChildren().add(validate);
        setScreen(Screen.DOCUMENT_SEARCH, "Avis et relevés bancaires", body);
        refreshAccountChoices();
        if (accountLoadError != null && accounts.isEmpty()) showSearchError(accountLoadError);
    }

    private Node labeledField(String labelText, Node field) {
        VBox group = new VBox(7);
        Label label = new Label(labelText);
        label.getStyleClass().add("search-field-label");
        group.getChildren().addAll(label, field);
        return group;
    }

    private Node radioField(String labelText, Node field) {
        VBox group = new VBox(12);
        Label label = new Label(labelText);
        label.getStyleClass().add("search-field-label");
        group.getChildren().addAll(label, field);
        return group;
    }

    private Label note(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("search-note");
        label.setWrapText(true);
        return label;
    }

    private void validateDocumentSearch() {
        if (accountSelect == null || accountSelect.getValue() == null) {
            showSearchError(accountLoadError == null ? "Sélectionnez un compte." : accountLoadError);
            return;
        }
        if (documentDatePicker == null || documentDatePicker.getValue() == null) {
            showSearchError("Sélectionnez une date.");
            return;
        }
        if (statementRadio == null || noticeRadio == null
                || (!statementRadio.isSelected() && !noticeRadio.isSelected())) {
            showSearchError("Sélectionnez la nature du document.");
            return;
        }
        if (documentTypeSelect == null || documentTypeSelect.getValue() == null) {
            showSearchError("Sélectionnez le type de document.");
            return;
        }
        showSearchResults();
    }

    private void showSearchError(String message) {
        if (searchFeedback == null) return;
        searchFeedback.setText(message);
        searchFeedback.setVisible(true);
        searchFeedback.setManaged(true);
    }

    private void showSearchResults() {
        VBox body = pageBody();
        Label heading = new Label("Vos derniers relevés :");
        heading.getStyleClass().add("document-results-title");
        Label empty = new Label("Aucun document ne correspond à cette recherche");
        empty.getStyleClass().add("document-empty-message");
        empty.setWrapText(true);
        VBox results = new VBox(30, heading, empty);
        results.getStyleClass().add("document-results");
        Button searchMore = new Button("Rechercher d'autres documents");
        searchMore.getStyleClass().add("document-search-button");
        searchMore.setMaxWidth(Double.MAX_VALUE);
        searchMore.setMinHeight(64);
        searchMore.setOnAction(event -> showDocumentSearch());
        body.getChildren().addAll(results, searchMore);
        setScreen(Screen.SEARCH_RESULTS, "Avis et relevés bancaires", body);
    }

    private void showRib() {
        VBox body = pageBody();
        body.getChildren().add(note("Chargement des coordonn\u00e9es du compte\u2026"));
        setScreen(Screen.RIB, "RIB", body);
        AccountData account = currentAccount();
        if (account == null) {
            body.getChildren().setAll(note("Aucun compte n'est disponible."));
            return;
        }
        String token = SessionManager.get().token();
        Async.run(() -> ProductsApi.INSTANCE.accountDetails(token, account.id()), details -> renderRib(details),
                error -> body.getChildren().setAll(note(errorMessage(error))));
    }

    private void renderRib(ProductsApi.AccountDetails details) {
        String iban = details.iban().replaceAll("(.{4})", "$1 ").trim();
        String fullRib = details.rib();
        String address = details.address().isBlank() ? "Adresse non renseign\u00e9e" : details.address();

        HBox summary = new HBox(12);
        summary.getStyleClass().add("rib-summary");
        summary.setAlignment(Pos.CENTER);
        summary.setPadding(new Insets(18, 14, 22, 14));
        summary.getChildren().addAll(
                summaryCell("Banque", details.bankCode()), summaryCell("Guichet", details.branchCode()),
                summaryCell("N? Compte", details.accountNumber()), summaryCell("Cl?", details.ribKey()));

        VBox fields = new VBox(24);
        fields.getStyleClass().add("rib-details");
        fields.getChildren().addAll(
                ribField("IBAN", iban, () -> copyToClipboard(details.iban(), "IBAN copi?."), true),
                twoColumns(
                        ribField("BIC", details.bic(), () -> copyToClipboard(details.bic(), "BIC copi?."), true),
                        ribField("Devise", details.currency(), null, false)),
                ribField("Titulaire du compte", details.holder(), null, false),
                ribField("Adresse", address, null, false));

        Button copy = new Button("?   Copier");
        copy.getStyleClass().add("rib-copy-button");
        copy.setOnAction(event -> copyToClipboard("RIB : " + fullRib + "\nIBAN : " + details.iban()
                + "\nBIC : " + details.bic(), "Les coordonn\u00e9es ont \u00e9t\u00e9 copi\u00e9es."));
        copy.setMaxWidth(Double.MAX_VALUE);

        VBox body = pageBody();
        body.getChildren().addAll(summary, fields, copy);
        setScreen(Screen.RIB, "RIB", body);
    }

    private Node summaryCell(String caption, String value) {
        VBox cell = new VBox(8, new Label(caption), new Label(value));
        cell.getStyleClass().add("rib-summary-cell");
        cell.setAlignment(Pos.CENTER);
        HBox.setHgrow(cell, javafx.scene.layout.Priority.ALWAYS);
        return cell;
    }

    private Node twoColumns(Node first, Node second) {
        HBox row = new HBox(24, first, second);
        HBox.setHgrow(first, javafx.scene.layout.Priority.ALWAYS);
        HBox.setHgrow(second, javafx.scene.layout.Priority.ALWAYS);
        return row;
    }

    private Node ribField(String title, String value, Runnable copyAction, boolean showCopy) {
        Label heading = new Label(title);
        heading.getStyleClass().add("rib-field-title");
        Label text = new Label(value);
        text.getStyleClass().add("rib-field-value");
        text.setWrapText(true);
        HBox row = new HBox(10, text);
        row.setAlignment(Pos.CENTER_LEFT);
        if (showCopy) {
            Button copy = new Button("▢");
            copy.getStyleClass().add("rib-inline-copy");
            copy.setDisable(copyAction == null);
            if (copyAction != null) copy.setOnAction(event -> copyAction.run());
            row.getChildren().add(copy);
        }
        VBox field = new VBox(4, heading, row);
        field.getStyleClass().add("rib-field");
        return field;
    }

    private AccountData currentAccount() {
        return accounts.stream().filter(account -> "CURRENT".equalsIgnoreCase(account.type()))
                .findFirst().orElse(accounts.isEmpty() ? null : accounts.get(0));
    }

    private VBox pageBody() {
        VBox body = new VBox(22);
        body.getStyleClass().add("product-page-body");
        body.setPadding(new Insets(24, 28, 28, 28));
        body.setMaxWidth(840);
        body.setFillWidth(true);
        return body;
    }

    private void setScreen(Screen next, String title, Node content) {
        showActions();
        screen = next;
        pageTitle.setText(title);
        boolean main = next == Screen.PRODUCTS;
        backButton.setVisible(!main);
        backButton.setManaged(!main);
        mainToolbarActions.setVisible(main);
        mainToolbarActions.setManaged(main);
        childToolbarActions.setVisible(!main);
        childToolbarActions.setManaged(!main);
        boolean showRibShortcut = next == Screen.DOCUMENTS || next == Screen.SEARCH_RESULTS;
        ribShortcutButton.setVisible(showRibShortcut);
        ribShortcutButton.setManaged(showRibShortcut);
        pageHost.getChildren().setAll(content);
    }

    private void information(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.initOwner(productsRoot.getScene().getWindow());
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    private void copyToClipboard(String value, String message) {
        ClipboardContent content = new ClipboardContent();
        content.putString(value);
        Clipboard.getSystemClipboard().setContent(content);
        information("RIB", message);
    }

    private static String errorMessage(Throwable error) {
        if (error instanceof AuthApi.Failure failure && failure.getMessage() != null) return failure.getMessage();
        if (error != null && error.getMessage() != null && !error.getMessage().isBlank()) return error.getMessage();
        return "Le service Menu est indisponible. Vérifiez que le backend est démarré.";
    }

    private static String safe(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
