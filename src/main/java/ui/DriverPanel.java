package ui;

import model.DriverLocation;
import model.UserSession;
import service.LaptopLocationService;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;

public class DriverPanel extends JPanel {

    private final JLabel coordLabel = new JLabel("Location: -");
    private final JButton toggleButton = new JButton("Share Location");

    private final LaptopLocationService locationService = new LaptopLocationService();
    private UserSession currentSession;
    private Socket socket;
    private PrintWriter out;
    private volatile boolean connected = false;
    private volatile boolean sharingLocation = false;

    public DriverPanel() {
        setLayout(new BorderLayout());

        JPanel topBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 8));

        toggleButton.setEnabled(false); // enabled once connected to server
        toggleButton.addActionListener(e -> {
            if (sharingLocation)
                stopSharing();
            else
                startSharing();
        });

        topBar.add(toggleButton);
        topBar.add(coordLabel);

        add(topBar, BorderLayout.NORTH);
    }

    public void bindSession(UserSession session) {
        this.currentSession = session;
        connectToServer();
    }

    private void connectToServer() {
        if (currentSession == null)
            return;

        Thread connThread = new Thread(() -> {
            try {
                socket = new Socket(currentSession.getHost(), currentSession.getPort());
                out = new PrintWriter(
                        new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);

                out.println("REGISTER_DRIVER|" + currentSession.getAccountId());
                if (currentSession.getToken() != null) {
                    out.println("AUTH|" + currentSession.getToken());
                }
                connected = true;
                toggleButton.setEnabled(true);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(
                        DriverPanel.this, "Connection error: " + ex.getMessage());
            }
        });
        connThread.setDaemon(true);
        connThread.start();
    }

    private void startSharing() {
        if (!connected || out == null)
            return;

        sharingLocation = true;
        toggleButton.setText("Stop Sharing");

        Thread locThread = new Thread(() -> {
            while (connected && sharingLocation) {
                DriverLocation loc = locationService.getClosestLocation();

                if (loc != null) {
                    out.println(loc.toProtocolMessage(currentSession.getAccountId()));
                    String text = String.format("Location: %.5f, %.5f", loc.getLatitude(), loc.getLongitude());
                    coordLabel.setText(text);
                }

                try {
                    Thread.sleep(5000);
                } catch (InterruptedException ignored) {
                    break;
                }
            }
        });
        locThread.setDaemon(true);
        locThread.start();
    }

    private void stopSharing() {
        sharingLocation = false;
        toggleButton.setText("Share Location");
        coordLabel.setText("Location: -");
    }
}
