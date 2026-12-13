package ui;

import model.DriverLocation;
import model.UserSession;
import service.LaptopLocationService;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;

public class DriverPanel extends JPanel implements ActionListener {

    private final JTextField hostField;
    private final JTextField portField;
    private final JLabel accountLabel;
    private final JButton connectButton;
    private final JButton locationButton;
    private final JLabel statusLabel;
    private final JLabel coordLabel;

    private final LaptopLocationService locationService;
    private UserSession currentSession;
    private Socket socket;
    private PrintWriter out;
    private volatile boolean connected;
    private volatile boolean sendingLocation;

    public DriverPanel() {
        this.locationService = new LaptopLocationService();
        this.connected = false;
        this.sendingLocation = false;

        setLayout(new BorderLayout());

        JPanel topPanel = new JPanel(new GridLayout(4, 1));

        JPanel connectionPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        connectionPanel.add(new JLabel("Sunucu:"));
        hostField = new JTextField("127.0.0.1", 18);
        connectionPanel.add(hostField);
        connectionPanel.add(new JLabel("Port:"));
        portField = new JTextField("9090", 6);
        connectionPanel.add(portField);
        connectButton = new JButton("Bağlan");
        connectButton.addActionListener(this);
        connectionPanel.add(connectButton);
        topPanel.add(connectionPanel);

        JPanel infoPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        accountLabel = new JLabel("Sürücü Hesabı: -");
        infoPanel.add(accountLabel);
        statusLabel = new JLabel("Durum: Bağlı Değil");
        statusLabel.setForeground(Color.RED);
        infoPanel.add(statusLabel);
        topPanel.add(infoPanel);

        JPanel actionPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        locationButton = new JButton("Konum Gönder");
        locationButton.addActionListener(this);
        actionPanel.add(locationButton);
        topPanel.add(actionPanel);

        JPanel coordPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        coordLabel = new JLabel("Son Konum: -");
        coordPanel.add(coordLabel);
        topPanel.add(coordPanel);

        add(topPanel, BorderLayout.NORTH);
    }

    public void bindSession(UserSession session) {
        this.currentSession = session;
        accountLabel.setText("Sürücü Hesabı: " + session.getAccountId());
    }

    @Override
    public void actionPerformed(ActionEvent e) {
        if (e.getSource() == connectButton) {
            if (connected) {
                disconnectFromServer();
            } else {
                connectToServer();
            }
        } else if (e.getSource() == locationButton) {
            if (sendingLocation) {
                stopLocationLoop();
            } else {
                startLocationLoop();
            }
        }
    }

    private void connectToServer() {
        String host = hostField.getText().trim();
        String portText = portField.getText().trim();

        if (currentSession == null || host.isEmpty() || portText.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Sunucu bilgisi veya oturum eksik.");
            return;
        }

        int port;
        try {
            port = Integer.parseInt(portText);
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(this, "Geçerli bir port girin.");
            return;
        }

        connectButton.setEnabled(false);

        Thread thread = new Thread(() -> {
            try {
                socket = new Socket(host, port);
                out = new PrintWriter(
                        new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8),
                        true
                );
                out.println("REGISTER_DRIVER|" + currentSession.getAccountId());
                updateConnectionState(true);
                System.out.println("Bağlandı.");
            } catch (Exception ex) {
                connectButton.setEnabled(true);
                System.out.println("Bağlantı hatası: " + ex.getMessage());
            }
        });
        thread.setDaemon(true);
        thread.start();
    }

    private void disconnectFromServer() {
        stopLocationLoop();
        try {
            if (socket != null && !socket.isClosed()) {
                socket.close();
            }
        } catch (Exception ignored) {
        }
        updateConnectionState(false);
        System.out.println("Bağlantı kesildi.");
    }

    private void updateConnectionState(boolean isConnected) {
        connected = isConnected;
        hostField.setEnabled(!isConnected);
        portField.setEnabled(!isConnected);
        connectButton.setEnabled(true);

        if (isConnected) {
            statusLabel.setText("Durum: Bağlı");
            statusLabel.setForeground(Color.BLUE);
            connectButton.setText("Bağlantıyı Kes");
        } else {
            statusLabel.setText("Durum: Bağlı Değil");
            statusLabel.setForeground(Color.RED);
            connectButton.setText("Bağlan");
        }
    }

    private void startLocationLoop() {
        sendingLocation = true;
        locationButton.setText("Gönderimi Durdur");

        Thread thread = new Thread(() -> {
            while (sendingLocation) {
                DriverLocation loc = locationService.getClosestLocation();
                if (loc != null) {
                    String coords = String.format("%.6f, %.6f", loc.getLatitude(), loc.getLongitude());
                    coordLabel.setText("Son Konum: " + coords);

                    if (connected && out != null) {
                        out.println(loc.toProtocolMessage(currentSession.getAccountId()));
                    }
                }

                try {
                    Thread.sleep(5000);
                } catch (InterruptedException ignored) {
                    break;
                }
            }
        });
        thread.setDaemon(true);
        thread.start();
    }

    private void stopLocationLoop() {
        if (sendingLocation) {
            sendingLocation = false;
            locationButton.setText("Konum Gönder");
        }
    }
}
