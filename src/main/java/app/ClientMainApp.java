package app;

import model.UserRole;
import model.UserSession;
import ui.DriverPanel;
import ui.PassengerPanel;

import java.awt.CardLayout;
import javax.swing.JFrame;
import javax.swing.JPanel;

public class ClientMainApp extends JFrame {

    private static final String CARD_DRIVER = "DRIVER_VIEW";
    private static final String CARD_PASSENGER = "PASSENGER_VIEW";

    private final CardLayout cardLayout;
    private final JPanel mainContainer;
    private final DriverPanel driverPanel;
    private final PassengerPanel passengerPanel;

    public ClientMainApp() {
        setTitle("SE360 Ulaşım İstemcisi");
        setSize(560, 420);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLocationRelativeTo(null);

        cardLayout = new CardLayout();
        mainContainer = new JPanel(cardLayout);

        driverPanel = new DriverPanel();
        passengerPanel = new PassengerPanel();

        mainContainer.add(driverPanel, CARD_DRIVER);
        mainContainer.add(passengerPanel, CARD_PASSENGER);

        add(mainContainer);
    }

    public void openScreenForSession(UserSession session) {
        if (session.getRole() == UserRole.DRIVER) {
            driverPanel.bindSession(session);
            setTitle("SE360 - Sürücü Paneli (" + session.getAccountId() + ")");
            cardLayout.show(mainContainer, CARD_DRIVER);
        } else if (session.getRole() == UserRole.PASSENGER) {
            passengerPanel.bindSession(session);
            setTitle("SE360 - Yolcu Paneli (" + session.getAccountId() + ")");
            cardLayout.show(mainContainer, CARD_PASSENGER);
        }
    }

    public static void main(String[] args) {
        ClientMainApp app = new ClientMainApp();
        UserSession tempDriverSession = new UserSession("35ABC123", UserRole.DRIVER);
        app.openScreenForSession(tempDriverSession);
        app.setVisible(true);
    }
}
