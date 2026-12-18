package app;

import model.UserRole;
import model.UserSession;
import ui.AdminPanel;
import ui.DriverPanel;
import ui.LoginDialog;
import ui.PassengerPanel;

import java.awt.CardLayout;
import javax.swing.JFrame;
import javax.swing.JPanel;

public class ClientMainApp extends JFrame {

    private static final String CARD_DRIVER = "DRIVER_VIEW";
    private static final String CARD_PASSENGER = "PASSENGER_VIEW";
    private static final String CARD_ADMIN = "ADMIN_VIEW";

    private final CardLayout cardLayout;
    private final JPanel mainContainer;
    private final DriverPanel driverPanel;
    private final PassengerPanel passengerPanel;
    private final AdminPanel adminPanel;

    public ClientMainApp() {
        setSize(1000, 700);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLocationRelativeTo(null);

        cardLayout = new CardLayout();
        mainContainer = new JPanel(cardLayout);

        driverPanel = new DriverPanel();
        passengerPanel = new PassengerPanel();
        adminPanel = new AdminPanel();

        mainContainer.add(driverPanel, CARD_DRIVER);
        mainContainer.add(passengerPanel, CARD_PASSENGER);
        mainContainer.add(adminPanel, CARD_ADMIN);

        add(mainContainer);
    }

    public void openScreenForSession(UserSession session) {
        if (session.getRole() == UserRole.DRIVER) {
            driverPanel.bindSession(session);
            setTitle("Driver Panel (" + session.getAccountId() + ")");
            cardLayout.show(mainContainer, CARD_DRIVER);
        }
        else if (session.getRole() == UserRole.PASSENGER) {
            passengerPanel.bindSession(session);
            setTitle("Passenger Panel (" + session.getAccountId() + ")");
            cardLayout.show(mainContainer, CARD_PASSENGER);
        }
        else if (session.getRole() == UserRole.ADMIN) {
            adminPanel.bindSession(session);
            setTitle("Admin Panel (" + session.getAccountId() + ")");
            cardLayout.show(mainContainer, CARD_ADMIN);
        }
    }

    public static void main(String[] args) {
        javax.swing.SwingUtilities.invokeLater(() -> {
            LoginDialog login = new LoginDialog();
            login.setVisible(true); // modal: waits here until the dialog closes

            UserSession session = login.getSession();
            if (session == null) { // user closed the window without logging in
                System.exit(0);
            }

            ClientMainApp app = new ClientMainApp();
            app.openScreenForSession(session);
            app.setVisible(true);
        });
    }
}
