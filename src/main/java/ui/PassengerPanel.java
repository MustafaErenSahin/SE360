package ui;

import model.EtaCalculator;
import model.UserSession;
import model.DriverLocation;
import service.LaptopLocationService;

import java.awt.*;
import java.awt.geom.Point2D;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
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

    // IEU Balcova campus (approximate coordinates)
    private static final GeoPosition IEU_CAMPUS = new GeoPosition(38.3878, 27.0434);

    private final JLabel statusLabel;
    private final JLabel countLabel;
    private final DefaultListModel<String> driverListModel;
    private final JList<String> driverList;
    private final DefaultListModel<String> rideListModel = new DefaultListModel<>();
    private final JList<String> rideList = new JList<>(rideListModel);
    private final JLabel resMsgLabel = new JLabel(" ");
    private final DefaultListModel<String> seatListModel = new DefaultListModel<>();
    private final JList<String> seatList = new JList<>(seatListModel);
    private final List<String> seatData = new ArrayList<>(); // raw "id,origin,time,lat,lon,driver,state,driverKey"
                                                             // lines
    // Last known position of every driver that shares location (key = driver's
    // student no)
    private final Map<String, GeoPosition> driverPositions = new HashMap<>();
    private final Map<Integer, ChatWindow> chats = new HashMap<>(); // one chat window per ride
    private MapMarker pickupMarker = null; // green pin, null = nothing selected
    private Set<MapMarker> driverMarkers = new HashSet<>(); // last driver pins from LOCATIONS

    private final JXMapViewer mapViewer; // map component
    private final WaypointPainter<MapMarker> markerPainter; // marker painter for map
    private final MapMarker campusMarker = new MapMarker("IUE Campus", IEU_CAMPUS, new Color(200, 30, 30));

    private UserSession currentSession; // logged-in user session
    private Socket socket;
    private volatile PrintWriter out; // for sending messages to server
    private volatile String listRidesCmd = "LIST_RIDES";
    private volatile String gpsCmd = "LIST_RIDES"; // used while "My location" is selected
    private final JComboBox<String> fromBox = new JComboBox<>();

    public PassengerPanel() {
        setLayout(new BorderLayout());
        JPanel topPanel = new JPanel(new GridLayout(2, 1));

        JPanel infoPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        statusLabel = new JLabel("Status: Disconnected");
        statusLabel.setForeground(Color.RED);
        infoPanel.add(statusLabel);
        topPanel.add(infoPanel);

        JPanel countPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        countLabel = new JLabel("Active Drivers: 0");
        countPanel.add(countLabel);
        topPanel.add(countPanel);

        add(topPanel, BorderLayout.NORTH);

        // ---------- MAP ----------
        mapViewer = new JXMapViewer();
        DefaultTileFactory tileFactory = new DefaultTileFactory(new OSMTileFactoryInfo());
        // OSM blocks requests without a User-Agent -> map stays gray
        tileFactory.setUserAgent("SE360-Carpool-StudentProject/1.0");
        tileFactory.setThreadPoolSize(4);
        mapViewer.setTileFactory(tileFactory);
        mapViewer.setZoom(6); // smaller number = closer zoom
        mapViewer.setAddressLocation(IEU_CAMPUS); // center on campus

        // Pan with mouse drag + zoom with scroll wheel
        MouseInputListener pan = new PanMouseInputListener(mapViewer);
        mapViewer.addMouseListener(pan);
        mapViewer.addMouseMotionListener(pan);
        mapViewer.addMouseWheelListener(new ZoomMouseWheelListenerCursor(mapViewer));

        // Painter that draws markers
        markerPainter = new WaypointPainter<>();
        markerPainter.setRenderer(PassengerPanel::drawMarker);
        markerPainter.setWaypoints(Set.of(campusMarker));
        mapViewer.setOverlayPainter(markerPainter);

        // Attribution required by OSM license
        JLabel attribution = new JLabel(" © OpenStreetMap contributors");
        attribution.setFont(attribution.getFont().deriveFont(10f));

        JPanel mapPanel = new JPanel(new BorderLayout());
        mapPanel.add(mapViewer, BorderLayout.CENTER);
        mapPanel.add(attribution, BorderLayout.SOUTH);
        add(mapPanel, BorderLayout.CENTER);

        // Right side: drivers on top, open rides + buttons below
        driverListModel = new DefaultListModel<>();
        driverList = new JList<>(driverListModel);

        JButton refreshBtn = new JButton("Refresh");
        refreshBtn.addActionListener(e -> {
            if (out != null) {
                out.println(listRidesCmd);
                out.println("MY_SEATS");
            }
        });

        JButton reserveBtn = new JButton("Reserve");
        reserveBtn.addActionListener(e -> {
            String selected = rideList.getSelectedValue();
            if (out == null || selected == null) {
                resMsgLabel.setText("Select a ride first");
                return;
            }
            if (selected.contains("[RESERVED]")) {
                resMsgLabel.setText("You already reserved this ride");
                return;
            }
            out.println("RESERVE|" + selected.split(" ")[0]);
        });

        JPanel rideBtns = new JPanel(new FlowLayout(FlowLayout.LEFT));
        rideBtns.add(refreshBtn);
        rideBtns.add(reserveBtn);

        JPanel rideBottom = new JPanel(new BorderLayout());
        rideBottom.add(rideBtns, BorderLayout.NORTH);
        rideBottom.add(resMsgLabel, BorderLayout.SOUTH);

        JPanel ridesPanel = new JPanel(new BorderLayout());
        JScrollPane rideScroll = new JScrollPane(rideList);
        rideScroll.setBorder(BorderFactory.createTitledBorder("Rides to campus (select + Reserve)"));
        ridesPanel.add(rideScroll, BorderLayout.CENTER);
        // From: where the passenger starts (the destination is always the campus)
        fromBox.addItem("My location");
        for (String name : DriverPanel.DISTRICTS.keySet()) {
            fromBox.addItem(name);
        }
        fromBox.addActionListener(e -> updateOrigin());

        JPanel fromPanel = new JPanel(new BorderLayout(6, 0));
        fromPanel.add(new JLabel("From"), BorderLayout.WEST);
        fromPanel.add(fromBox, BorderLayout.CENTER);
        ridesPanel.add(fromPanel, BorderLayout.NORTH);
        ridesPanel.add(rideBottom, BorderLayout.SOUTH);

        // Selecting a seat shows the driver's pickup point as a green pin
        seatList.addListSelectionListener(e -> {
            int i = seatList.getSelectedIndex(); // which row? (-1 = none)
            if (e.getValueIsAdjusting() || i < 0 || i >= seatData.size())
                return;
            String[] f = seatData.get(i).split(",");
            double lat = Double.parseDouble(f[3]);
            double lon = Double.parseDouble(f[4]);
            GeoPosition pos = new GeoPosition(lat, lon);
            pickupMarker = new MapMarker("Pickup: " + f[5], pos, new Color(30, 150, 60));
            mapViewer.setAddressLocation(pos); // move the map to the pickup point
            refreshMarkers();
        });

        JPanel rightPanel = new JPanel(new GridLayout(3, 1));
        rightPanel.setPreferredSize(new Dimension(260, 0));
        JScrollPane driverScroll = new JScrollPane(driverList);
        driverScroll.setBorder(BorderFactory.createTitledBorder("Drivers online now"));
        rightPanel.add(driverScroll);
        rightPanel.add(ridesPanel);
        JScrollPane seatScroll = new JScrollPane(seatList);
        seatScroll.setBorder(BorderFactory.createTitledBorder("My seats (select to see pickup)"));

        // Report: complain about the driver of the selected seat
        JButton reportBtn = new JButton("Report");
        reportBtn.addActionListener(e -> {
            int i = seatList.getSelectedIndex();
            if (out == null || i < 0 || i >= seatData.size()) {
                resMsgLabel.setText("Select a seat first");
                return;
            }
            String rideId = seatData.get(i).split(",")[0];
            String reason = JOptionPane.showInputDialog(this, "What went wrong?");
            if (reason == null || reason.isBlank())
                return; // user pressed Cancel
            reason = reason.replace("|", " "); // "|" would break our protocol
            // REPORT|rideId|reportedUserId|reason (0: the server reports this ride's
            // driver)
            out.println("REPORT|" + rideId + "|0|" + reason);
        });

        // Chat: open the chat window of the selected seat's ride
        JButton chatBtn = new JButton("Chat");
        chatBtn.addActionListener(e -> {
            int i = seatList.getSelectedIndex();
            if (out == null || i < 0 || i >= seatData.size()) {
                resMsgLabel.setText("Select a seat first");
                return;
            }
            String[] f = seatData.get(i).split(",");
            int rideId = Integer.parseInt(f[0]);
            chatFor(rideId, f[1] + " " + f[2]).setVisible(true);
        });

        JPanel seatButtons = new JPanel(new GridLayout(1, 2, 5, 0));
        seatButtons.add(chatBtn);
        seatButtons.add(reportBtn);

        JPanel seatPanel = new JPanel(new BorderLayout());
        seatPanel.add(seatScroll, BorderLayout.CENTER);
        seatPanel.add(seatButtons, BorderLayout.SOUTH);
        rightPanel.add(seatPanel);
        add(rightPanel, BorderLayout.EAST);
    }

    // Ask the server for fresh lists every 30 s, so rides that already left
    // disappear
    private final Timer refreshTimer = new Timer(30_000, e -> {
        if (out != null) {
            out.println(listRidesCmd);
            out.println("MY_SEATS");
        }
    });

    // Uses the selected district (or the GPS position) as the start point
    private void updateOrigin() {
        GeoPosition pos = DriverPanel.DISTRICTS.get((String) fromBox.getSelectedItem());
        if (pos == null) { // "My location" is not a district
            listRidesCmd = gpsCmd;
        } else {
            listRidesCmd = "LIST_RIDES|" + pos.getLatitude() + "|" + pos.getLongitude();
        }
        if (out != null) {
            out.println(listRidesCmd);
        }
    }

    public void bindSession(UserSession session) {
        this.currentSession = session;
        connectToServer();
    }

    private void connectToServer() {
        if (currentSession == null) {
            JOptionPane.showMessageDialog(this, "Session is missing.");
            return;
        }

        Thread thread = new Thread(() -> {
            DriverLocation loc = new LaptopLocationService().getClosestLocation();
            if (loc != null) {
                gpsCmd = "LIST_RIDES|" + loc.getLatitude() + "|" + loc.getLongitude();
                if (fromBox.getSelectedIndex() == 0) {
                    listRidesCmd = gpsCmd;
                }
            }
            try {
                socket = new Socket(currentSession.getHost(), currentSession.getPort());
                out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
                BufferedReader in = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));

                out.println("REGISTER_PASSENGER|" + currentSession.getAccountId());
                if (currentSession.getToken() != null) {
                    out.println("AUTH|" + currentSession.getToken());
                }
                out.println(listRidesCmd);
                out.println("MY_SEATS");
                SwingUtilities.invokeLater(() -> {
                    updateConnectionState(true);
                    refreshTimer.start();
                });

                String line;
                while ((line = in.readLine()) != null) {
                    handleServerMessage(line);
                }
            } catch (Exception ex) {
                System.out.println("Passenger connection error: " + ex.getMessage());
            }
            SwingUtilities.invokeLater(() -> {
                updateConnectionState(false);
                driverListModel.clear();
                countLabel.setText("Active Drivers: 0");
                markerPainter.setWaypoints(Set.of(campusMarker));
                mapViewer.repaint();
            });
        });
        thread.setDaemon(true);
        thread.start();
    }

    // Format: LOCATIONS|id,lat,lon;id,lat,lon;
    private void handleServerMessage(String line) {

        // Server bans this account and closes the connection right after
        if (line.startsWith("BANNED")) {
            String[] f = line.split("\\|", 2);
            String reason = f.length == 2 ? f[1] : "Your account has been banned";
            SwingUtilities.invokeLater(
                    () -> JOptionPane.showMessageDialog(this, reason, "Banned", JOptionPane.ERROR_MESSAGE));
            return;
        }
        if ("RESERVE_OK".equals(line)) {
            resMsgLabel.setText("Reserved");
            out.println(listRidesCmd);
            out.println("MY_SEATS");
            return;
        }
        if (line.startsWith("RESERVE_FAIL")) {
            // RESERVE_FAIL|reason -> show the reason the server sent
            String[] f = line.split("\\|", 2);
            resMsgLabel.setText(f.length == 2 ? f[1] : "Reserve failed");
            out.println(listRidesCmd);
            out.println("MY_SEATS");
            return;
        }
        if (line.startsWith("RIDES|")) {
            rideListModel.clear();
            for (String entry : line.substring("RIDES|".length()).split(";")) {
                if (!entry.isBlank())
                    rideListModel.addElement(entry);
            }
            return;
        }
        if (line.startsWith("RIDE_CANCELLED|")) {
            // the driver cancelled a ride we had a seat on (pushed by the server)
            SwingUtilities.invokeLater(() -> {
                Toolkit.getDefaultToolkit().beep();
                resMsgLabel.setText("A driver cancelled your ride");
            });
            out.println(listRidesCmd);
            out.println("MY_SEATS");
            return;
        }
        if (line.startsWith("CHAT|")) {
            // CHAT|rideId|senderName|text (limit 4: the text may contain "|")
            String[] p = line.split("\\|", 4);
            if (p.length < 4)
                return;
            int rideId = Integer.parseInt(p[1]);
            SwingUtilities.invokeLater(() -> {
                ChatWindow w = chatFor(rideId, rideTitle(rideId));
                w.addMessage(p[2], p[3]);
                if (!w.isActive()) { // the passenger is looking somewhere else
                    Toolkit.getDefaultToolkit().beep();
                    resMsgLabel.setText("New message from " + p[2]);
                }
                w.setVisible(true); // pop up when a message arrives
                w.toFront();
            });
            return;
        }
        if (line.startsWith("CHAT_FAIL")) {
            SwingUtilities.invokeLater(() -> resMsgLabel.setText("You are not on this ride"));
            return;
        }
        if ("REPORT_OK".equals(line)) {
            SwingUtilities.invokeLater(() -> resMsgLabel.setText("Report sent to admin"));
            return;
        }
        if (line.startsWith("REPORT_FAIL")) {
            String[] f = line.split("\\|", 2);
            SwingUtilities.invokeLater(() -> resMsgLabel.setText(f.length == 2 ? f[1] : "Report failed"));
            return;
        }
        if (line.startsWith("MY_SEATS|")) {
            List<String> raw = new ArrayList<>();
            for (String entry : line.substring("MY_SEATS|".length()).split(";")) {
                if (!entry.isBlank())
                    raw.add(entry);
            }
            SwingUtilities.invokeLater(() -> {
                seatListModel.clear();
                seatData.clear(); // forget the old raw lines
                pickupMarker = null; // the selection is gone, so is the pin
                for (String entry : raw) {
                    seatData.add(entry); // keep the full line (with lat/lon)
                    seatListModel.addElement(seatLabel(entry));
                }
                refreshMarkers();
            });
            return;
        }
        if (!line.startsWith("LOCATIONS|"))
            return;
        String data = line.substring("LOCATIONS|".length());

        List<String> rows = new ArrayList<>();
        Set<MapMarker> markers = new HashSet<>();
        Map<String, GeoPosition> positions = new HashMap<>();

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
                positions.put(p[0], new GeoPosition(lat, lon));
            } catch (NumberFormatException ignored) {
            }
        }

        SwingUtilities.invokeLater(() -> {
            driverListModel.clear();
            for (String r : rows)
                driverListModel.addElement(r);
            countLabel.setText("Active Drivers: " + rows.size());
            driverMarkers = markers;
            refreshMarkers();

            // New driver positions -> recalculate the ETA text of every seat
            driverPositions.clear();
            driverPositions.putAll(positions);
            for (int i = 0; i < seatData.size(); i++) {
                seatListModel.set(i, seatLabel(seatData.get(i))); // set() keeps the selection
            }
        });
    }

    // One row of "My seats", e.g. "Güzelyalı – 2026-12-20 19:33 – Ayşe Yılmaz –
    // driver ~6 min away"
    // "Konak 2026-12-21 10:30" for a ride in My seats, or "Ride 14" if not found
    private String rideTitle(int rideId) {
        for (String entry : seatData) {
            String[] f = entry.split(",");
            if (f[0].equals(String.valueOf(rideId)))
                return f[1] + " " + f[2];
        }
        return "Ride " + rideId;
    }

    // Returns the chat window of this ride, creates it the first time
    private ChatWindow chatFor(int rideId, String title) {
        ChatWindow w = chats.get(rideId);
        if (w == null) {
            w = new ChatWindow(rideId, title, out);
            chats.put(rideId, w);
        }
        return w;
    }

    private String seatLabel(String entry) {
        String[] f = entry.split(",");
        // f[0]=id f[1]=origin f[2]=time f[3]=lat f[4]=lon f[5]=driver
        // f[6]=done/upcoming/cancelled f[7]=driverKey f[8]=costShare
        if (f.length > 6 && "cancelled".equals(f[6]))
            return "[CANCELLED] " + f[1] + " – " + f[2] + " – " + f[5]; // no price, no ETA
        boolean done = f.length > 6 && "done".equals(f[6]);
        String text = (done ? "[DONE] " : "") + f[1] + " – " + f[2] + " – " + f[5]
                + (f.length > 8 ? " | " + f[8] + " TL" : "");
        if (done || f.length < 8) {
            return text; // no ETA for rides that already left
        }
        GeoPosition driver = driverPositions.get(f[7]);
        if (driver == null) {
            return text + " – driver not sharing location";
        }
        int min = EtaCalculator.minutes(driver.getLatitude(), driver.getLongitude(),
                Double.parseDouble(f[3]), Double.parseDouble(f[4]));
        return text + " – driver ~" + min + " min away";
    }

    // Draws campus + drivers + (if a seat is selected) the green pickup pin
    private void refreshMarkers() {
        Set<MapMarker> all = new HashSet<>(driverMarkers);
        all.add(campusMarker); // always show campus
        if (pickupMarker != null)
            all.add(pickupMarker);
        markerPainter.setWaypoints(all);
        mapViewer.repaint();
    }

    private void updateConnectionState(boolean isConnected) {
        if (isConnected) {
            statusLabel.setText("Status: Connected");
            statusLabel.setForeground(Color.BLUE);
        } else {
            statusLabel.setText("Status: Disconnected");
            statusLabel.setForeground(Color.RED);
        }
    }

    // ---------- Marker drawing ----------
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
