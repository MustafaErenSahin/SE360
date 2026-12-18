package ui;

import javax.swing.*;
import javax.swing.event.MouseInputListener;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Set;

import model.UserSession;
import org.jxmapviewer.JXMapViewer;
import org.jxmapviewer.OSMTileFactoryInfo;
import org.jxmapviewer.input.PanMouseInputListener;
import org.jxmapviewer.input.ZoomMouseWheelListenerCursor;
import org.jxmapviewer.viewer.*;

public class AdminPanel extends JPanel {
    private final JLabel accountLabel;
    private UserSession currentSession; //logged-in admin
    // IEU Balcova campus (same point as in PassengerPanel)
    private static final GeoPosition IEU_CAMPUS = new GeoPosition(38.3878, 27.0434);
    private final JXMapViewer mapViewer;
    private final WaypointPainter<Waypoint> markerPainter;
    private final DefaultTableModel usersModel; // the data behind the table
    private final JTable usersTable;
    private volatile PrintWriter out; // set when connected, null when not
    private final DefaultTableModel statsModel;

    public AdminPanel() {
        setLayout(new BorderLayout());
        accountLabel = new JLabel("Admin Account: -");
        add(accountLabel, BorderLayout.NORTH);
        mapViewer = new JXMapViewer();
        DefaultTileFactory tileFactory = new DefaultTileFactory(new OSMTileFactoryInfo());
        tileFactory.setUserAgent("SE360-Carpool-StudentProject/1.0");
        mapViewer.setTileFactory(tileFactory);
        mapViewer.setZoom(6);
        mapViewer.setAddressLocation(IEU_CAMPUS);

        // Drag with the mouse to move, scroll wheel to zoom
        MouseInputListener pan = new PanMouseInputListener(mapViewer);
        mapViewer.addMouseListener(pan);
        mapViewer.addMouseMotionListener(pan);
        mapViewer.addMouseWheelListener(new ZoomMouseWheelListenerCursor(mapViewer));

        // Painter draws a pin for every waypoint in its set
        markerPainter = new WaypointPainter<>();
        markerPainter.setWaypoints(Set.of(new DefaultWaypoint(IEU_CAMPUS)));
        mapViewer.setOverlayPainter(markerPainter);

        // Users tab: a read-only table of all accounts
        usersModel = new DefaultTableModel(new String[] { "ID", "Student No", "Name", "Role", "Banned" }, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false; // admin cannot type into cells, only use buttons
            }
        };
        usersTable = new JTable(usersModel);
        JPanel usersPanel = new JPanel(new BorderLayout());
        usersPanel.add(new JScrollPane(usersTable), BorderLayout.CENTER);

        JButton refreshButton = new JButton("Refresh");
        JButton banButton = new JButton("Ban");
        JButton unbanButton = new JButton("Unban");

        refreshButton.addActionListener(e -> sendToServer("ADMIN_USERS"));

        banButton.addActionListener(e -> changeBan(true));
        unbanButton.addActionListener(e -> changeBan(false));

        JPanel userButtons = new JPanel(new FlowLayout(FlowLayout.LEFT));
        userButtons.add(refreshButton);
        userButtons.add(banButton);
        userButtons.add(unbanButton);
        usersPanel.add(userButtons, BorderLayout.SOUTH);

        // Statistics tab: two columns, filled from the STATS message
        statsModel = new DefaultTableModel(new String[] { "Statistic", "Value" }, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        JButton refreshStatsButton = new JButton("Refresh");
        refreshStatsButton.addActionListener(e -> sendToServer("ADMIN_STATS"));

        JPanel statsPanel = new JPanel(new BorderLayout());
        statsPanel.add(new JScrollPane(new JTable(statsModel)), BorderLayout.CENTER);
        statsPanel.add(refreshStatsButton, BorderLayout.SOUTH);

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Live Map", mapViewer);
        tabs.addTab("Users", usersPanel);
        tabs.addTab("Complaints", new JLabel("Complaints will be here"));
        tabs.addTab("Statistics", statsPanel);
        add(tabs, BorderLayout.CENTER);

        // Ask for fresh statistics every 5 seconds
        Timer statsTimer = new Timer(5000, e -> sendToServer("ADMIN_STATS"));
        statsTimer.start();
    }
    public void bindSession(UserSession session) {
        this.currentSession = session;
        accountLabel.setText("Admin Account: " + session.getAccountId());
        connectToServer();
    }
    private void connectToServer() {
        Thread thread = new Thread(() -> {
            try (Socket socket = new Socket(currentSession.getHost(), currentSession.getPort())) {
                 out = new PrintWriter(
                        new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
                BufferedReader in = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                out.println("AUTH|" + currentSession.getToken()); // 1) who am I
                out.println("ADMIN_WATCH");// 2) send me the map
                out.println("ADMIN_USERS"); // 3) load the user table once at start
                out.println("ADMIN_STATS"); // 4) load statistics once at start
                String line;
                while ((line = in.readLine()) != null) {
                    handleServerMessage(line);
                }


            } catch (Exception ex) {
                System.out.println("Admin connection error: " + ex.getMessage());
            }
        });
        thread.setDaemon(true);
        thread.start();
    }
    // Sends one line to the server; does nothing if not connected
    private void sendToServer(String msg) {
        PrintWriter o = out;
        if (o != null) {
            o.println(msg);
        }
    }
    // Bans or unbans the user selected in the table
    private void changeBan(boolean banned) {
        int row = usersTable.getSelectedRow();
        if (row < 0) {
            JOptionPane.showMessageDialog(this, "Select a user first.");
            return;
        }
        String userId = (String) usersModel.getValueAt(row, 0); // column 0 = ID
        sendToServer("ADMIN_BAN|" + userId + "|" + banned);
    }
    // Format: LOCATIONS|id,lat,lon;id,lat,lon;
    private void handleServerMessage(String line) {

        if (line.startsWith("STATS|")) {
            showStats(line.substring("STATS|".length()));
            return;
        }
        if (line.startsWith("BAN_OK|")) {
            sendToServer("ADMIN_USERS"); // reload the table to show the new state
            return;
        }
        if (line.startsWith("USERS|")) {
            showUsers(line.substring("USERS|".length()));
            return;
        }
        if (!line.startsWith("LOCATIONS|")) {
            return; // not a location message, ignore it
        }
        String data = line.substring("LOCATIONS|".length());
        Set<Waypoint> markers = new HashSet<>();
        markers.add(new DefaultWaypoint(IEU_CAMPUS));     // campus is always shown

        for (String entry : data.split(";")) {
            String[] p = entry.split(",");
            if (p.length < 3) {
                continue; // broken or empty entry, skip it
            }
            try {
                double lat = Double.parseDouble(p[1]);
                double lon = Double.parseDouble(p[2]);
                markers.add(new DefaultWaypoint(lat, lon));
            } catch (NumberFormatException ignored) {
                // bad number from server, skip this driver
            }
        }

        // Swing components may only be changed on the Swing thread
        SwingUtilities.invokeLater(() -> {
            markerPainter.setWaypoints(markers);
            mapViewer.repaint();
        });

        }

    // data format: id,studentNo,name,role,banned;id,studentNo,name,role,banned;
    private void showUsers(String data) {
        List<String[]> rows = new ArrayList<>();
        for (String entry : data.split(";")) {
            String[] p = entry.split(",");
            if (p.length == 5) {
                rows.add(p);
            }
        }
        SwingUtilities.invokeLater(() -> {
            usersModel.setRowCount(0); // clear old rows
            for (String[] r : rows) {
                usersModel.addRow(r);
            }
        });
    }
    // data format: name=value;name=value;
    private void showStats(String data) {
        List<String[]> rows = new ArrayList<>();
        for (String entry : data.split(";")) {
            String[] kv = entry.split("=", 2);
            if (kv.length == 2) {
                rows.add(new String[] { statLabel(kv[0]), kv[1] });
            }
        }
        SwingUtilities.invokeLater(() -> {
            statsModel.setRowCount(0);
            for (String[] r : rows) {
                statsModel.addRow(r);
            }
        });
    }

    // Turns a protocol key into a readable label for the table
    private static String statLabel(String key) {
        return switch (key) {
            case "users" -> "Total users";
            case "drivers" -> "Registered drivers";
            case "passengers" -> "Registered passengers";
            case "banned" -> "Banned users";
            case "rides" -> "Total rides";
            case "acceptedSeats" -> "Shared seats (accepted)";
            case "onlineDrivers" -> "Drivers online now";
            case "co2Kg" -> "CO2 saved (kg)";
            default -> key; // unknown key: show it as it is
        };
    }
    }

