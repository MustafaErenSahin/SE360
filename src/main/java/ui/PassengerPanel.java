package ui;

import model.UserSession;

import java.awt.*;
import java.awt.geom.Point2D;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.swing.*;
import javax.swing.event.MouseInputListener;

import org.jxmapviewer.JXMapViewer;
import org.jxmapviewer.OSMTileFactoryInfo;
import org.jxmapviewer.input.PanMouseInputListener;
import org.jxmapviewer.input.ZoomMouseWheelListenerCursor;
import org.jxmapviewer.viewer.DefaultTileFactory;
import org.jxmapviewer.viewer.DefaultWaypoint;
import org.jxmapviewer.viewer.GeoPosition;
import org.jxmapviewer.viewer.WaypointPainter;

public class PassengerPanel extends JPanel {

    // YENİ: İEÜ Balçova kampüsü (yaklaşık koordinat)
    private static final GeoPosition IEU_CAMPUS = new GeoPosition(38.3878, 27.0434);

    private final JTextField hostField; // "127.0.0.1" box
    private final JTextField portField; // 9090 box
    private final JButton connectButton;
    private final JLabel accountLabel;
    private final JLabel statusLabel;
    private final JLabel countLabel;
    private final DefaultListModel<String> driverListModel;
    private final JList<String> driverList;

    private final JXMapViewer mapViewer; // map component
    private final WaypointPainter<MapMarker> markerPainter; // marker painter for map
    private final MapMarker campusMarker = new MapMarker("IUE Campus", IEU_CAMPUS, new Color(200, 30, 30));

    private UserSession currentSession; // logged-in user session
    private Socket socket;
    private PrintWriter out; // for sending messages to server
    private volatile boolean connected; // volatile because it can be accessed by multiple threads

    public PassengerPanel() {
        setLayout(new BorderLayout());
        JPanel topPanel = new JPanel(new GridLayout(3, 1));

        JPanel connectionPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        connectionPanel.add(new JLabel("Sunucu:"));
        hostField = new JTextField("127.0.0.1", 18);
        connectionPanel.add(hostField);
        connectionPanel.add(new JLabel("Port:"));
        portField = new JTextField("9090", 6);
        connectionPanel.add(portField);
        connectButton = new JButton("Bağlan");
        connectButton.addActionListener(e -> {
            if (connected)
                disconnectFromServer();
            else
                connectToServer();
        });
        connectionPanel.add(connectButton);
        topPanel.add(connectionPanel);

        JPanel infoPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        accountLabel = new JLabel("Yolcu Hesabı: -");
        infoPanel.add(accountLabel);
        statusLabel = new JLabel("Durum: Bağlı Değil");
        statusLabel.setForeground(Color.RED);
        infoPanel.add(statusLabel);
        topPanel.add(infoPanel);

        JPanel countPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        countLabel = new JLabel("Aktif Sürücü: 0");
        countPanel.add(countLabel);
        topPanel.add(countPanel);

        add(topPanel, BorderLayout.NORTH);

        // ---------- HARİTA ----------
        mapViewer = new JXMapViewer();
        DefaultTileFactory tileFactory = new DefaultTileFactory(new OSMTileFactoryInfo());
        // OSM(), User-Agent'ı olmayan istekleri engeller -> harita gri kalır
        tileFactory.setUserAgent("SE360-Carpool-StudentProject/1.0");
        tileFactory.setThreadPoolSize(4);
        mapViewer.setTileFactory(tileFactory);
        mapViewer.setZoom(6); // küçük sayı = daha yakın
        mapViewer.setAddressLocation(IEU_CAMPUS); // kampüs merkezli açılsın

        // Fareyle sürükleme + tekerlekle zoom
        MouseInputListener pan = new PanMouseInputListener(mapViewer);
        mapViewer.addMouseListener(pan);
        mapViewer.addMouseMotionListener(pan);
        mapViewer.addMouseWheelListener(new ZoomMouseWheelListenerCursor(mapViewer));

        // İşaretçileri çizen "painter"
        markerPainter = new WaypointPainter<>();
        markerPainter.setRenderer(PassengerPanel::drawMarker);
        markerPainter.setWaypoints(Set.of(campusMarker));
        mapViewer.setOverlayPainter(markerPainter);

        // OSM lisansı gereği atıf
        JLabel attribution = new JLabel(" © OpenStreetMap katkıcıları");
        attribution.setFont(attribution.getFont().deriveFont(10f));

        JPanel mapPanel = new JPanel(new BorderLayout());
        mapPanel.add(mapViewer, BorderLayout.CENTER);
        mapPanel.add(attribution, BorderLayout.SOUTH);
        add(mapPanel, BorderLayout.CENTER);

        // Liste sağda
        driverListModel = new DefaultListModel<>();
        driverList = new JList<>(driverListModel);
        JScrollPane listScroll = new JScrollPane(driverList);
        listScroll.setPreferredSize(new Dimension(230, 0));
        add(listScroll, BorderLayout.EAST);
    }

    public void bindSession(UserSession session) {
        this.currentSession = session;
        accountLabel.setText("Yolcu Hesabı: " + session.getAccountId());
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
            port = Integer.parseInt(portText); // check if port is a valid integer
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(this, "Geçerli bir port girin.");
            return;
        }
        connectButton.setEnabled(false); // disable button to prevent multiple clicks

        Thread thread = new Thread(() -> {
            try {
                socket = new Socket(host, port);
                out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
                BufferedReader in = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));

                out.println("REGISTER_PASSENGER|" + currentSession.getAccountId());
                SwingUtilities.invokeLater(() -> updateConnectionState(true));

                String line;
                while ((line = in.readLine()) != null) {
                    handleServerMessage(line);
                }
            } catch (Exception ex) {
                System.out.println("Yolcu bağlantı hatası: " + ex.getMessage());
            }
            SwingUtilities.invokeLater(() -> {
                updateConnectionState(false);
                driverListModel.clear();
                countLabel.setText("Aktif Sürücü: 0");
                markerPainter.setWaypoints(Set.of(campusMarker));
                mapViewer.repaint();
            });
        });
        thread.setDaemon(true);
        thread.start();
    }

    private void disconnectFromServer() {
        try {
            if (socket != null && !socket.isClosed())
                socket.close();
        } catch (Exception ignored) {
        }
    }

    // Format: LOCATIONS|id,lat,lon;id,lat,lon;
    private void handleServerMessage(String line) {
        if (!line.startsWith("LOCATIONS|"))
            return;
        String data = line.substring("LOCATIONS|".length());

        List<String> rows = new ArrayList<>();
        Set<MapMarker> markers = new HashSet<>();
        markers.add(campusMarker); // kampüs hep görünsün

        for (String entry : data.split(";")) {
            if (entry.isBlank())
                continue;
            String[] p = entry.split(",");
            if (p.length < 3)
                continue;
            try {
                double lat = Double.parseDouble(p[1]);
                double lon = Double.parseDouble(p[2]);
                rows.add(String.format("🚗 %s  →  %.5f, %.5f", p[0], lat, lon));
                markers.add(new MapMarker(p[0], new GeoPosition(lat, lon), new Color(30, 90, 220)));
            } catch (NumberFormatException ignored) {
            }
        }

        SwingUtilities.invokeLater(() -> {
            driverListModel.clear();
            for (String r : rows)
                driverListModel.addElement(r);
            countLabel.setText("Aktif Sürücü: " + rows.size());
            markerPainter.setWaypoints(markers);
            mapViewer.repaint();
        });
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

    // ---------- İşaretçi çizimi ----------
    private static void drawMarker(Graphics2D g, JXMapViewer map, MapMarker m) {
        Point2D pt = map.getTileFactory().geoToPixel(m.getPosition(), map.getZoom());
        int x = (int) pt.getX();
        int y = (int) pt.getY();

        g = (Graphics2D) g.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(m.color);
        g.fillOval(x - 7, y - 7, 14, 14);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(2));
        g.drawOval(x - 7, y - 7, 14, 14);
        g.setFont(g.getFont().deriveFont(Font.BOLD, 12f));
        g.setColor(Color.BLACK);
        g.drawString(m.label, x + 10, y + 4);
        g.dispose();
    }

    private static class MapMarker extends DefaultWaypoint {
        final String label;
        final Color color;

        MapMarker(String label, GeoPosition pos, Color color) {
            super(pos);
            this.label = label;
            this.color = color;
        }
    }
}