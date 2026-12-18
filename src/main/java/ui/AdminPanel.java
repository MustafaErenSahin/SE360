package ui;

import javax.swing.*;
import javax.swing.event.MouseInputListener;
import java.awt.BorderLayout;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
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
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Live Map", mapViewer);
        tabs.addTab("Complaints", new JLabel("Complaints will be here"));
        tabs.addTab("Statistics", new JLabel("Statistics will be here"));
        add(tabs, BorderLayout.CENTER);
    }
    public void bindSession(UserSession session) {
        this.currentSession = session;
        accountLabel.setText("Admin Account: " + session.getAccountId());
        connectToServer();
    }
    private void connectToServer() {
        Thread thread = new Thread(() -> {
            try (Socket socket = new Socket(currentSession.getHost(), currentSession.getPort())) {
                PrintWriter out = new PrintWriter(
                        new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
                BufferedReader in = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                out.println("AUTH|" + currentSession.getToken()); // 1) who am I
                out.println("ADMIN_WATCH");// 2) send me the map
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
    // Format: LOCATIONS|id,lat,lon;id,lat,lon;
    private void handleServerMessage(String line) {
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
    }

