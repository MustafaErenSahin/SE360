package ui;

import model.PasswordPolicy;
import model.UserRole;
import model.UserSession;
import service.AuthService;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import javax.swing.*;
import javax.swing.plaf.basic.BasicButtonUI;

// Modal window: user logs in or signs up. After login, getSession() returns the session.
public class LoginDialog extends JDialog {

    // ---- Colors (change here to restyle the whole window) ----
    private static final Color PRIMARY = new Color(33, 37, 41); // dark button
    private static final Color PRIMARY_HOVER = new Color(60, 66, 72);
    private static final Color TEXT_MUTED = new Color(108, 117, 125);
    private static final Color ERROR = new Color(200, 35, 51);
    private static final Color SUCCESS = new Color(25, 135, 84);

    private static final int FIELD_WIDTH = 260;

    private final JTextField hostField = new JTextField("127.0.0.1", 10);
    private final JTextField portField = new JTextField("9090", 4);

    // Login tab
    private final JTextField loginStudentNoField = new JTextField();
    private final JPasswordField loginPassField = new JPasswordField();
    private final JButton loginButton = createPrimaryButton("Login");

    // Signup tab
    private final JTextField suStudentNoField = new JTextField();
    private final JTextField suFirstNameField = new JTextField();
    private final JTextField suLastNameField = new JTextField();
    private final JPasswordField suPassField = new JPasswordField();
    private final JTextField suPhoneField = new JTextField();
    private final JComboBox<String> suRoleBox = new JComboBox<>(new String[] { "PASSENGER", "DRIVER" });
    private final JButton signupButton = createPrimaryButton("Create account");

    private final JLabel messageLabel = new JLabel(" ");
    private final JTabbedPane tabs = new JTabbedPane();

    private UserSession session; // stays null until login succeeds

    public LoginDialog() {
        super((JFrame) null, "SE360 - Login", true); // true = modal: code waits until it closes

        JPanel root = new JPanel(new BorderLayout(0, 10));
        root.setBorder(BorderFactory.createEmptyBorder(16, 20, 14, 20));

        // Header
        JLabel title = new JLabel("SE360 Carpool");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 20f));
        JLabel subtitle = new JLabel("Ride to IEU campus together");
        subtitle.setForeground(TEXT_MUTED);
        JPanel header = new JPanel(new BorderLayout());
        header.add(title, BorderLayout.NORTH);
        header.add(subtitle, BorderLayout.SOUTH);
        root.add(header, BorderLayout.NORTH);

        // Tabs with forms
        tabs.addTab("Login", buildLoginPanel());
        tabs.addTab("Sign up", buildSignupPanel());
        tabs.addChangeListener(e -> fitToSelectedTab()); // window size follows the open tab
        root.add(tabs, BorderLayout.CENTER);

        // Bottom: message + small server settings
        JPanel bottom = new JPanel(new BorderLayout(0, 6));
        messageLabel.setFont(messageLabel.getFont().deriveFont(12f));
        bottom.add(messageLabel, BorderLayout.NORTH);

        JPanel serverPanel = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 4, 0));
        JLabel serverLabel = new JLabel("Server");
        serverLabel.setForeground(TEXT_MUTED);
        serverPanel.add(serverLabel);
        serverPanel.add(hostField);
        JLabel colon = new JLabel(":");
        colon.setForeground(TEXT_MUTED);
        serverPanel.add(colon);
        serverPanel.add(portField);
        bottom.add(serverPanel, BorderLayout.SOUTH);
        root.add(bottom, BorderLayout.SOUTH);

        setContentPane(root);

        loginButton.addActionListener(e -> doLogin());
        signupButton.addActionListener(e -> doSignup());
        loginPassField.addActionListener(e -> doLogin()); // Enter in password field = Login

        fitToSelectedTab();
        setResizable(false); // keep the compact size
        setLocationRelativeTo(null);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    }

    public UserSession getSession() {
        return session;
    }

    // ---------- Layout helpers ----------

    // JTabbedPane is as tall as its tallest tab. Hide the size of the other tabs
    // so the short Login tab doesn't leave a big empty space.
    private void fitToSelectedTab() {
        int selected = tabs.getSelectedIndex();
        for (int i = 0; i < tabs.getTabCount(); i++) {
            java.awt.Component c = tabs.getComponentAt(i);
            c.setPreferredSize(i == selected ? null : new Dimension(0, 0));
        }
        pack();
    }

    private JPanel buildLoginPanel() {
        JPanel form = newFormPanel();
        int row = 0;
        row = addField(form, row, "Student no", loginStudentNoField);
        row = addField(form, row, "Password", loginPassField);
        addButton(form, row, loginButton);
        return wrapTop(form);
    }

    private JPanel buildSignupPanel() {
        JPanel form = newFormPanel();
        int row = 0;
        row = addField(form, row, "Student no", suStudentNoField);
        row = addField(form, row, "First name", suFirstNameField);
        row = addField(form, row, "Last name", suLastNameField);
        row = addField(form, row, "Password", suPassField);
        row = addHint(form, row, PasswordPolicy.RULES_TEXT);
        row = addField(form, row, "Phone (optional)", suPhoneField);
        row = addField(form, row, "Role", suRoleBox);
        addButton(form, row, signupButton);
        return wrapTop(form);
    }

    // Small grey help text under a field
    private int addHint(JPanel form, int row, String text) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = row;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(-6, 0, 10, 0); // pull it up close to the field above
        JLabel hint = new JLabel("<html><div style='width:" + (FIELD_WIDTH - 70) + "px'>" + text + "</div></html>");
        hint.setFont(hint.getFont().deriveFont(Font.PLAIN, 11f));
        hint.setForeground(TEXT_MUTED);
        form.add(hint, c);
        return row + 1;
    }

    private JPanel newFormPanel() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        return p;
    }

    // Label on top, field below (one column)
    private int addField(JPanel form, int row, String label, JComponent field) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;

        JLabel l = new JLabel(label);
        l.setFont(l.getFont().deriveFont(Font.PLAIN, 12f));
        l.setForeground(TEXT_MUTED);
        c.gridy = row++;
        c.insets = new Insets(0, 0, 3, 0);
        form.add(l, c);

        field.setPreferredSize(new Dimension(FIELD_WIDTH, 30));
        c.gridy = row++;
        c.insets = new Insets(0, 0, 10, 0);
        form.add(field, c);
        return row;
    }

    private void addButton(JPanel form, int row, JButton button) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = row;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(6, 0, 0, 0);
        form.add(button, c);
    }

    // Keeps the form at the top (so the Login tab doesn't stretch to the Sign up
    // tab's height)
    private JPanel wrapTop(JPanel form) {
        JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.add(form, BorderLayout.NORTH);
        return wrapper;
    }

    // Flat dark button; BasicButtonUI lets our colors work on every look-and-feel
    private static JButton createPrimaryButton(String text) {
        JButton b = new JButton(text);
        b.setUI(new BasicButtonUI());
        b.setBackground(PRIMARY);
        b.setForeground(Color.WHITE);
        b.setFont(b.getFont().deriveFont(Font.BOLD, 13f));
        b.setFocusPainted(false);
        b.setBorder(BorderFactory.createEmptyBorder(9, 12, 9, 12));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseEntered(java.awt.event.MouseEvent e) {
                if (b.isEnabled())
                    b.setBackground(PRIMARY_HOVER);
            }

            @Override
            public void mouseExited(java.awt.event.MouseEvent e) {
                b.setBackground(PRIMARY);
            }
        });
        return b;
    }

    // ---------- Actions ----------

    private AuthService createService() {
        return new AuthService(hostField.getText().trim(), Integer.parseInt(portField.getText().trim()));
    }

    // The protocol uses '|' as a separator, so fields must not contain it
    private boolean hasPipe(String... values) {
        for (String v : values) {
            if (v.contains("|"))
                return true;
        }
        return false;
    }

    private void doLogin() {
        String studentNo = loginStudentNoField.getText().trim();
        String pass = new String(loginPassField.getPassword());
        if (studentNo.isEmpty() || pass.isEmpty()) {
            showMessage("Enter student number and password.", ERROR);
            return;
        }
        if (hasPipe(studentNo, pass)) {
            showMessage("'|' character is not allowed.", ERROR);
            return;
        }

        setBusy(true);
        // SwingWorker: network work in background, result handled on the Swing thread
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                return createService().login(studentNo, pass);
            }

            @Override
            protected void done() {
                setBusy(false);
                try {
                    String reply = get();
                    String[] p = reply.split("\\|", -1);
                    if (p[0].equals("LOGIN_OK") && p.length >= 6) {
                        // LOGIN_OK|id|studentNo|fullName|role|token
                        String host = hostField.getText().trim();
                        int port = Integer.parseInt(portField.getText().trim());
                        session = new UserSession(p[2], UserRole.valueOf(p[4]), host, port, Integer.parseInt(p[1]),
                                p[5]);
                        dispose(); // close the dialog, main() continues
                    } else {
                        showMessage(p.length > 1 ? p[1] : "Login failed.", ERROR);
                    }
                } catch (Exception ex) {
                    showMessage("Cannot reach server: " + rootMessage(ex), ERROR);
                }
            }
        }.execute();
    }

    private void doSignup() {
        String studentNo = suStudentNoField.getText().trim();
        String firstName = suFirstNameField.getText().trim();
        String lastName = suLastNameField.getText().trim();
        String pass = new String(suPassField.getPassword());
        String phone = suPhoneField.getText().trim();
        String role = (String) suRoleBox.getSelectedItem();

        if (studentNo.isEmpty() || firstName.isEmpty() || lastName.isEmpty()) {
            showMessage("Student no, first name and last name are required.", ERROR);
            return;
        }
        // Same rules as the server, checked here first so the user gets a quick answer
        String passwordProblem = PasswordPolicy.check(pass);
        if (passwordProblem != null) {
            showMessage(passwordProblem + ".", ERROR);
            return;
        }
        if (hasPipe(studentNo, firstName, lastName, pass, phone)) {
            showMessage("'|' character is not allowed.", ERROR);
            return;
        }

        setBusy(true);
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                return createService().signup(studentNo, pass, firstName, lastName, phone, role);
            }

            @Override
            protected void done() {
                setBusy(false);
                try {
                    String reply = get();
                    String[] p = reply.split("\\|", -1);
                    if (p[0].equals("SIGNUP_OK")) {
                        showMessage("Account created. You can log in now.", SUCCESS);
                        loginStudentNoField.setText(studentNo); // fill the login tab for convenience
                        loginPassField.setText("");
                        tabs.setSelectedIndex(0);
                        loginPassField.requestFocusInWindow();
                    } else {
                        showMessage(p.length > 1 ? p[1] : "Sign up failed.", ERROR);
                    }
                } catch (Exception ex) {
                    showMessage("Cannot reach server: " + rootMessage(ex), ERROR);
                }
            }
        }.execute();
    }

    private void setBusy(boolean busy) {
        loginButton.setEnabled(!busy);
        signupButton.setEnabled(!busy);
        if (busy)
            showMessage("Please wait...", TEXT_MUTED);
    }

    private void showMessage(String text, Color color) {
        messageLabel.setForeground(color);
        // <html> lets long messages wrap onto a second line instead of being cut off
        messageLabel.setText("<html><div style='width:" + (FIELD_WIDTH - 60) + "px'>" + text + "</div></html>");
        pack();
    }

    // SwingWorker wraps errors in ExecutionException; show the real cause
    private String rootMessage(Exception ex) {
        Throwable t = ex.getCause() != null ? ex.getCause() : ex;
        return t.getMessage();
    }
}
