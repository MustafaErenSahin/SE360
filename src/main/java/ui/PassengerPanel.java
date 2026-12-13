package ui;

import model.UserSession;

import java.awt.BorderLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;

public class PassengerPanel extends JPanel {

    private final JLabel infoLabel;

    public PassengerPanel() {
        setLayout(new BorderLayout());
        infoLabel = new JLabel("Yolcu Ekranı (Henüz geliştirilmedi)");
        add(infoLabel, BorderLayout.CENTER);
    }

    public void bindSession(UserSession session) {
        infoLabel.setText("Yolcu Hesabı: " + session.getAccountId());
    }
}
