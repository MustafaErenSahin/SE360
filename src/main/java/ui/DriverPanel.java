package ui;

import model.DriverLocation;
import model.UserSession;
import service.LaptopLocationService;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;

public class DriverPanel extends JPanel {

    private final JLabel statusLabel = new JLabel("Status: Disconnected");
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

        JPanel topBar = new JPanel(new BorderLayout());
        topBar.setBorder(BorderFactory.createEmptyBorder(0, 14, 0, 0));

        statusLabel.setForeground(Color.RED);

        toggleButton.setEnabled(false); // enabled once connected to server
        toggleButton.addActionListener(e -> {
            if (sharingLocation) stopSharing();
            else startSharing();
        });

        JPanel rightPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 14, 8));
        rightPanel.add(coordLabel);
        rightPanel.add(toggleButton);

        topBar.add(statusLabel, BorderLayout.WEST);
        topBar.add(rightPanel, BorderLayout.EAST);

        add(topBar, BorderLayout.NORTH);
    }

    public void bindSession(UserSession session) {
        this.currentSession = session;
        connectToServer();
    }

    private void connectToServer() {
        if (currentSession == null) return;

        Thread connThread = new Thread(() -> {
            try {
                socket = new Socket(currentSession.getHost(), currentSession.getPort());
                out = new PrintWriter(
                        new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
                BufferedReader in = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));

                out.println("REGISTER_DRIVER|" + currentSession.getAccountId());
                updateConnectionState(true);

                while (in.readLine() != null) {
                    // keep connection open and detect server disconnect
                }
            }
            catch (Exception ignored) {
            }
            finally {
                stopSharing();
                updateConnectionState(false);
            }
        });
        connThread.setDaemon(true);
        connThread.start();
    }

    private void updateConnectionState(boolean isConnected) {
        connected = isConnected;
        toggleButton.setEnabled(isConnected);

        if (isConnected) {
            statusLabel.setText("Status: Connected");
            statusLabel.setForeground(Color.BLUE);
        }
        else {
            statusLabel.setText("Status: Disconnected");
            statusLabel.setForeground(Color.RED);
        }
    }

    private void startSharing() {
        if (!connected || out == null) return;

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
                }
                catch (InterruptedException ignored) {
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
