package ui;

import javax.swing.*;
import java.awt.BorderLayout;
import model.UserSession;

public class AdminPanel extends JPanel {
    private final JLabel accountLabel;
    private UserSession currentSession; // logged-in admin

    public AdminPanel() {
        setLayout(new BorderLayout());
        accountLabel = new JLabel("Admin Account: -");
        add(accountLabel, BorderLayout.NORTH);
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Live Map", new JLabel("Map will be here"));
        tabs.addTab("Complaints", new JLabel("Complaints will be here"));
        tabs.addTab("Statistics", new JLabel("Statistics will be here"));
        add(tabs, BorderLayout.CENTER);
    }
    public void bindSession(UserSession session) {
        this.currentSession = session;
        accountLabel.setText("Admin Account: " + session.getAccountId());
    }

}