package app;

import model.UserRole;
import model.UserSession;
import ui.DriverPanel;
import ui.PassengerPanel;

import java.awt.CardLayout;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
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
        setSize(1000, 700);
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
        javax.swing.SwingUtilities.invokeLater(() -> {
            ClientMainApp app = new ClientMainApp();
            String[] options = { "Sürücü", "Yolcu" };
            int choice = JOptionPane.showOptionDialog(null, "Rol seçin:", "SE360 Giriş",
                    JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0]);

            UserSession session;
            if (choice == 1) {
                String id = JOptionPane.showInputDialog("Yolcu adı:", "yolcu1");
                session = new UserSession(id == null ? "yolcu1" : id, UserRole.PASSENGER);
            } else {
                String id = JOptionPane.showInputDialog("Plaka:", "35ABC123");
                session = new UserSession(id == null ? "35ABC123" : id, UserRole.DRIVER);
            }
            app.openScreenForSession(session);
            app.setVisible(true);
        });
    }
}
