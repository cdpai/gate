package cdpai.gate.ui;

import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;

import leasegate.core.access.PassphraseGate;
import leasegate.frame.*;
import leasegate.ui.ApprovalParts;

/// Tray "Reset passphrase…": a new passphrase without the old one, for when nobody remembers it while
/// cdpgate is still unlocked. Asked to confirm first (F2, as every approval here). Nothing changes
/// until the new one is set, so cancelling either window keeps the old passphrase. Call on the FX
/// Application Thread.
final class ResetPassphraseDialog {

    static void show(PassphraseGate gate, Brand brand) {
        if (!GateFrame.ask(brand, "reset the passphrase", "Reset cdpgate's passphrase? The current one is not asked for."
            + " It protects no stored secret, so nothing else is lost, and the approvals given so far stay as they are.",
            "Reset", "Keep the passphrase")) return;
        var fresh = new SecretField();
        var again = new SecretField();
        var hint = new TextField();
        hint.setPromptText("e.g. the name of its entry in your password manager");
        var error = new Label(" ");
        error.setStyle("-fx-text-fill: #b3261e; -fx-font-size: 11;");
        var frame = new GateFrame(brand, "set a new passphrase").modal();
        var stage = frame.stage;
        var set = ApprovalParts.button("Enter  Set passphrase", ApprovalParts.GREEN, () -> {
            if (!fresh.getText().equals(again.getText())) { error.setText("the passphrases don't match"); return; }
            if (!PassphraseGate.isValidPassphrase(fresh.getText())) { error.setText("the passphrase cannot be blank"); return; }
            if (!gate.resetAfterRecovery(fresh.getText())) { error.setText("could not set the passphrase"); return; }
            gate.setHint(hint.getText());
            stage.close();
            GateFrame.tell(brand, "passphrase", "The new passphrase is set.");
        });
        set.setDefaultButton(true);
        var box = new VBox(10, label("New passphrase, twice"), fresh, again,
            label("Hint, shown when the passphrase is asked for (optional; never the passphrase itself)"), hint, error, set);
        box.setPadding(new Insets(16));
        box.setPrefWidth(420);
        frame.scene(box);
        stage.showAndWait();
    }

    static Label label(String text) {
        var l = new Label(text);
        l.setWrapText(true);
        return l;
    }

    private ResetPassphraseDialog() {}
}
