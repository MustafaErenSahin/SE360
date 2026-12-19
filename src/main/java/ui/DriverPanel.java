package ui;

import model.DriverLocation;
import model.UserSession;
import service.LaptopLocationService;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.event.MouseInputListener;

import org.jxmapviewer.JXMapViewer;
import org.jxmapviewer.OSMTileFactoryInfo;
import org.jxmapviewer.input.PanMouseInputListener;
import org.jxmapviewer.input.ZoomMouseWheelListenerCursor;
import org.jxmapviewer.viewer.DefaultTileFactory;
import org.jxmapviewer.viewer.DefaultWaypoint;
import org.jxmapviewer.viewer.GeoPosition;
import org.jxmapviewer.viewer.WaypointPainter;

public class DriverPanel extends JPanel {

    private static final GeoPosition IEU_CAMPUS = new GeoPosition(38.3878, 27.0434);

    private final JLabel statusLabel = new JLabel("Status: Disconnected");
    private final JLabel coordLabel = new JLabel("Location: -");
    private final JButton toggleButton = new JButton("Share Location");

    private final JXMapViewer mapViewer = new JXMapViewer();
    private final WaypointPainter<DefaultWaypoint> markerPainter = new WaypointPainter<>();
    private GeoPosition selectedPos;

    private final JTextField originField = new JTextField("Balçova",9);
    private final JTextField timeField = new JTextField("08:30", 5);
    private final JTextField seatsField = new JTextField("3", 3);
    private final JTextField costField = new JTextField("0", 4);
    private final JButton postRideButton = new JButton("Post Ride");
    private final JLabel rideMsgLabel = new JLabel("Click map to pick start");

    private final LaptopLocationService locationService = new LaptopLocationService();
    private UserSession currentSession;
    private Socket socket;
    private PrintWriter out;
    private volatile boolean connected = false;
    private volatile boolean sharingLocation = false;

    public DriverPanel() {
        setLayout(new BorderLayout());

        // Top bar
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

        // Map
        DefaultTileFactory tileFactory = new DefaultTileFactory(new OSMTileFactoryInfo());
        tileFactory.setUserAgent("SE360-Carpool-StudentProject/1.0");
        tileFactory.setThreadPoolSize(4);
        mapViewer.setTileFactory(tileFactory);
        mapViewer.setZoom(6);
        mapViewer.setAddressLocation(IEU_CAMPUS);
        mapViewer.setOverlayPainter(markerPainter);

        MouseInputListener pan = new PanMouseInputListener(mapViewer);
        mapViewer.addMouseListener(pan);
        mapViewer.addMouseMotionListener(pan);
        mapViewer.addMouseWheelListener(new ZoomMouseWheelListenerCursor(mapViewer));
        mapViewer.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getButton() != MouseEvent.BUTTON1) return;
                selectedPos = mapViewer.convertPointToGeoPosition(e.getPoint());
                markerPainter.setWaypoints(Set.of(new DefaultWaypoint(selectedPos)));
                mapViewer.repaint();
                rideMsgLabel.setForeground(Color.DARK_GRAY);
                rideMsgLabel.setText(String.format("%.4f, %.4f", selectedPos.getLatitude(), selectedPos.getLongitude()));
            }
        });
        add(mapViewer, BorderLayout.CENTER);

        // Bottom ride bar
        JPanel rideBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        postRideButton.setEnabled(false);
        postRideButton.addActionListener(e -> {
            if (!connected || out == null) return;
            String lat = selectedPos != null ? String.valueOf(selectedPos.getLatitude()) : "";
            String lon = selectedPos != null ? String.valueOf(selectedPos.getLongitude()) : "";
            postRideButton.setEnabled(false);
            out.println("CREATE_RIDE|" + originField.getText().trim() + "|"
                    + lat + "|" + lon + "|"
                    + timeField.getText().trim() + "|"
                    + seatsField.getText().trim() + "|"
                    + costField.getText().trim().replace(',', '.'));
        });
        rideMsgLabel.setForeground(Color.GRAY);

        rideBar.add(new JLabel("Start location:"));
        rideBar.add(originField);
        rideBar.add(new JLabel("Departure Time:"));
        rideBar.add(timeField);
        rideBar.add(new JLabel("Seats:"));
        rideBar.add(seatsField);
        rideBar.add(new JLabel("Cost:"));
        rideBar.add(costField);
        rideBar.add(postRideButton);
        rideBar.add(rideMsgLabel);
        add(rideBar, BorderLayout.SOUTH);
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
                if (currentSession.getToken() != null) {
                    out.println("AUTH|" + currentSession.getToken());
                }
                updateConnectionState(true);

                String line;
                while ((line = in.readLine()) != null) {
                    handleServerMessage(line);
                }
            }
            catch (Exception ignored) {}
            finally {
                stopSharing();
                updateConnectionState(false);
            }
        });
        connThread.setDaemon(true);
        connThread.start();
    }

    private void handleServerMessage(String line) {
        if ("RIDE_OK".equals(line)) {
            postRideButton.setEnabled(connected);
            rideMsgLabel.setForeground(new Color(0, 130, 0));
            rideMsgLabel.setText("Ride created");
            clearRideForm();
        }
        else if ("RIDE_FAIL".equals(line)) {
            postRideButton.setEnabled(connected);
            rideMsgLabel.setForeground(Color.RED);
            rideMsgLabel.setText("Ride failed");
        }
    }

    private void clearRideForm() {
        selectedPos = null;
        originField.setText("Balçova");
        timeField.setText("08:30");
        seatsField.setText("3");
        costField.setText("0");
        markerPainter.setWaypoints(Set.of());
        mapViewer.repaint();
    }

    private void updateConnectionState(boolean isConnected) {
        connected = isConnected;
        toggleButton.setEnabled(isConnected);
        postRideButton.setEnabled(isConnected);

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
