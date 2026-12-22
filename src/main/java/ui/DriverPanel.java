package ui;

import model.DriverLocation;
import model.UserSession;
import service.LaptopLocationService;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Point2D;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Calendar;
import java.util.Date;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.SpinnerDateModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.MouseInputListener;
import javax.swing.plaf.basic.BasicButtonUI;

import org.jxmapviewer.JXMapViewer;
import org.jxmapviewer.OSMTileFactoryInfo;
import org.jxmapviewer.input.PanMouseInputListener;
import org.jxmapviewer.input.ZoomMouseWheelListenerCursor;
import org.jxmapviewer.painter.CompoundPainter;
import org.jxmapviewer.viewer.DefaultTileFactory;
import org.jxmapviewer.viewer.DefaultWaypoint;
import org.jxmapviewer.viewer.GeoPosition;
import org.jxmapviewer.viewer.WaypointPainter;

public class DriverPanel extends JPanel {

    private static final GeoPosition IEU_CAMPUS = new GeoPosition(38.3878, 27.0434);

    // Same colors as LoginDialog
    private static final Color PRIMARY = new Color(33, 37, 41);
    private static final Color TEXT_MUTED = new Color(108, 117, 125);
    private static final Color ERROR = new Color(200, 35, 51);
    private static final Color SUCCESS = new Color(25, 135, 84);
    private static final Color DISABLED = new Color(173, 181, 189);

    // The server wants "2026-12-20 08:30"
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    // Start districts (the destination is always the campus). Name -> rough center
    static final Map<String, GeoPosition> DISTRICTS = new LinkedHashMap<>();
    static {
        DISTRICTS.put("Bornova", new GeoPosition(38.4622, 27.2167));
        DISTRICTS.put("Karşıyaka", new GeoPosition(38.4594, 27.1150));
        DISTRICTS.put("Bayraklı", new GeoPosition(38.4627, 27.1650));
        DISTRICTS.put("Çiğli", new GeoPosition(38.4950, 27.0700));
        DISTRICTS.put("Alsancak", new GeoPosition(38.4370, 27.1430));
        DISTRICTS.put("Konak", new GeoPosition(38.4189, 27.1287));
        DISTRICTS.put("Hatay", new GeoPosition(38.3960, 27.1040));
        DISTRICTS.put("Göztepe", new GeoPosition(38.3983, 27.0850));
        DISTRICTS.put("Güzelyalı", new GeoPosition(38.3953, 27.0700));
        DISTRICTS.put("Üçkuyular", new GeoPosition(38.3955, 27.0565));
        DISTRICTS.put("Narlıdere", new GeoPosition(38.3930, 26.9930));
        DISTRICTS.put("Buca", new GeoPosition(38.3880, 27.1750));
        DISTRICTS.put("Karabağlar", new GeoPosition(38.3730, 27.1300));
        DISTRICTS.put("Gaziemir", new GeoPosition(38.3200, 27.1300));
    }

    // ---- Top bar ----
    private final JLabel statusLabel = new JLabel("Status: Disconnected");
    private final JLabel coordLabel = new JLabel("Location: -");
    private final JButton toggleButton = new JButton("Share Location");

    // ---- Map ----
    private final JXMapViewer mapViewer = new JXMapViewer();
    private final WaypointPainter<DefaultWaypoint> startPainter = new WaypointPainter<>(); // red pin = ride start
    private final WaypointPainter<DefaultWaypoint> myPosPainter = new WaypointPainter<>(); // blue dot = me
    private GeoPosition selectedPos; // pickup point of the new ride
    private volatile GeoPosition myPos; // my live location (while sharing)

    // ---- "New ride" form ----
    private final JComboBox<String> districtBox = new JComboBox<>(DISTRICTS.keySet().toArray(new String[0]));
    // How many days ahead a ride can be posted (the server checks the same limit)
    private static final int MAX_DAYS_AHEAD = 7;
    private final DatePickerButton datePicker = new DatePickerButton(
            LocalDate.now(), LocalDate.now(), LocalDate.now().plusDays(MAX_DAYS_AHEAD));
    private final JSpinner timeSpinner = new JSpinner(new SpinnerDateModel());
    private final JSpinner seatsSpinner = new JSpinner(new SpinnerNumberModel(3, 1, 4, 1));
    private final JSpinner costSpinner = new JSpinner(new SpinnerNumberModel(100, 0, 5000, 10));
    private final JButton postRideButton = new JButton("Post ride");
    private final JLabel rideMsgLabel = new JLabel(" ");
    private boolean pickedOnMap = false; // true while a map click changes the combo box

    // ---- "My rides" list ----
    private final DefaultListModel<String> myRidesModel = new DefaultListModel<>();
    private final JList<String> myRidesList = new JList<>(myRidesModel);
    private final List<String> myRidesData = new ArrayList<>(); // raw server lines, same order as the list
    private final Map<Integer, ChatWindow> chats = new HashMap<>(); // one chat window per ride
    // Ask the server for fresh data every 30 s (so rides that already left get
    // marked "Done")
    private final Timer refreshTimer = new Timer(30_000, e -> {
        if (this.connected && this.out != null)
            this.out.println("MY_RIDES");
    });

    // ---- Connection ----
    private final LaptopLocationService locationService = new LaptopLocationService();
    private UserSession currentSession;
    private Socket socket;
    private PrintWriter out;
    private volatile boolean connected = false;
    private volatile boolean sharingLocation = false;

    public DriverPanel() {
        setLayout(new BorderLayout());
        add(buildTopBar(), BorderLayout.NORTH);
        add(buildMap(), BorderLayout.CENTER);
        add(buildSidePanel(), BorderLayout.EAST);

        // Start with the first district already picked
        pickDistrict((String) districtBox.getSelectedItem());
    }

    // =========================== UI BUILDING ===========================

    private JPanel buildTopBar() {
        JPanel topBar = new JPanel(new BorderLayout());
        topBar.setBorder(BorderFactory.createEmptyBorder(0, 14, 0, 0));
        statusLabel.setForeground(Color.RED);

        toggleButton.setEnabled(false); // enabled once connected to server
        toggleButton.addActionListener(e -> {
            if (sharingLocation)
                stopSharing();
            else
                startSharing();
        });

        JPanel rightPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 14, 8));
        rightPanel.add(coordLabel);
        rightPanel.add(toggleButton);

        topBar.add(statusLabel, BorderLayout.WEST);
        topBar.add(rightPanel, BorderLayout.EAST);
        return topBar;
    }

    private JXMapViewer buildMap() {
        DefaultTileFactory tileFactory = new DefaultTileFactory(new OSMTileFactoryInfo());
        tileFactory.setUserAgent("SE360-Carpool-StudentProject/1.0");
        tileFactory.setThreadPoolSize(4);
        mapViewer.setTileFactory(tileFactory);
        mapViewer.setZoom(6);
        mapViewer.setAddressLocation(IEU_CAMPUS);

        // My own location is a blue dot; the ride start is the normal red pin
        myPosPainter.setRenderer((g, map, wp) -> {
            Point2D p = map.getTileFactory().geoToPixel(wp.getPosition(), map.getZoom());
            int x = (int) p.getX() - 7;
            int y = (int) p.getY() - 7;
            g.setColor(new Color(30, 120, 255));
            g.fillOval(x, y, 14, 14);
            g.setColor(Color.WHITE);
            g.drawOval(x, y, 14, 14);
        });
        mapViewer.setOverlayPainter(new CompoundPainter<JXMapViewer>(startPainter, myPosPainter));

        MouseInputListener pan = new PanMouseInputListener(mapViewer);
        mapViewer.addMouseListener(pan);
        mapViewer.addMouseMotionListener(pan);
        mapViewer.addMouseWheelListener(new ZoomMouseWheelListenerCursor(mapViewer));

        // Click = move the pickup point; the nearest district is picked automatically
        mapViewer.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getButton() != MouseEvent.BUTTON1)
                    return;
                selectedPos = mapViewer.convertPointToGeoPosition(e.getPoint());
                pickedOnMap = true;
                districtBox.setSelectedItem(nearestDistrict(selectedPos));
                pickedOnMap = false;
                updateMarkers();
            }
        });
        return mapViewer;
    }

    private JPanel buildSidePanel() {
        JPanel side = new JPanel(new BorderLayout(0, 8));
        side.setPreferredSize(new Dimension(290, 0));
        side.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        side.add(buildRideForm(), BorderLayout.NORTH);
        side.add(buildMyRidesList(), BorderLayout.CENTER);
        return side;
    }

    private JPanel buildRideForm() {
        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createTitledBorder("New ride → IEU Campus"));

        // Choosing a district moves the map and the pin there
        districtBox.addActionListener(e -> {
            if (!pickedOnMap)
                pickDistrict((String) districtBox.getSelectedItem());
        });

        // Time spinner shows only hours:minutes, starting one hour from now
        timeSpinner.setEditor(new JSpinner.DateEditor(timeSpinner, "HH:mm"));
        Date start = defaultTime();
        timeSpinner.setValue(start);
        // Late at night "one hour from now" is already tomorrow
        LocalDate startDay = start.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        datePicker.setDate(startDay);

        styleButton(postRideButton);
        postRideButton.setEnabled(false); // enabled once connected
        postRideButton.addActionListener(e -> postRide());

        rideMsgLabel.setFont(rideMsgLabel.getFont().deriveFont(12f));

        JLabel hint = new JLabel("Click the map to move the pickup point");
        hint.setFont(hint.getFont().deriveFont(Font.PLAIN, 11f));
        hint.setForeground(TEXT_MUTED);

        int row = 0;
        addRow(form, row++, "From", districtBox);
        addFull(form, row++, hint);
        addRow(form, row++, "Date", datePicker);
        addRow(form, row++, "Time", timeSpinner);
        addRow(form, row++, "Seats", seatsSpinner);
        addRow(form, row++, "Total cost (TL)", costSpinner);
        addFull(form, row++, postRideButton);
        addFull(form, row, rideMsgLabel);
        return form;
    }

    private JPanel buildMyRidesList() {
        myRidesList.setFixedCellHeight(-1); // each row can be as tall as its text
        JScrollPane scroll = new JScrollPane(myRidesList);
        scroll.setBorder(BorderFactory.createTitledBorder("My rides"));

        JButton reportBtn = new JButton("Report");
        reportBtn.addActionListener(e -> reportPassenger());

        // Chat: open the chat window of the selected ride
        JButton chatBtn = new JButton("Chat");
        chatBtn.addActionListener(e -> {
            int i = myRidesList.getSelectedIndex();
            if (out == null || i < 0 || i >= myRidesData.size()) {
                showRideMessage("Select a ride first", ERROR);
                return;
            }
            String[] f = myRidesData.get(i).split(",", -1);
            int rideId = Integer.parseInt(f[0]);
            chatFor(rideId, f[1] + " " + f[2]).setVisible(true);
        });

        JButton cancelBtn = new JButton("Cancel");
        cancelBtn.setToolTipText("Cancel the selected ride");
        cancelBtn.addActionListener(e -> cancelRide());

        JPanel buttons = new JPanel(new java.awt.GridLayout(1, 3, 5, 0));
        buttons.add(chatBtn);
        buttons.add(cancelBtn);
        buttons.add(reportBtn);

        JPanel panel = new JPanel(new BorderLayout());
        panel.add(scroll, BorderLayout.CENTER);
        panel.add(buttons, BorderLayout.SOUTH);
        return panel;
    }

    // "Konak 2026-12-21 10:30" for a ride in My rides, or "Ride 14" if not found
    private String rideTitle(int rideId) {
        for (String entry : myRidesData) {
            String[] f = entry.split(",", -1);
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

    // Driver cancels the selected ride (after a yes/no question)
    private void cancelRide() {
        int i = myRidesList.getSelectedIndex();
        if (out == null || i < 0 || i >= myRidesData.size()) {
            showRideMessage("Select a ride first", ERROR);
            return;
        }
        String[] f = myRidesData.get(i).split(",", -1);
        // f[7] = "done" if the ride already left
        if (f.length > 7 && "done".equals(f[7])) {
            showRideMessage("This ride has already left", ERROR);
            return;
        }
        int answer = JOptionPane.showConfirmDialog(this,
                "Cancel the ride from " + f[1] + " at " + f[2] + "?\nPassengers will be told.",
                "Cancel ride", JOptionPane.YES_NO_OPTION);
        if (answer == JOptionPane.YES_OPTION) {
            out.println("CANCEL_RIDE|" + f[0]);
        }
    }

    // Driver picks a ride, then one of its passengers, then writes a reason
    private void reportPassenger() {
        int i = myRidesList.getSelectedIndex();
        if (out == null || i < 0 || i >= myRidesData.size()) {
            showRideMessage("Select a ride first", ERROR);
            return;
        }
        String[] f = myRidesData.get(i).split(",", -1);
        // f[0]=rideId ... f[6]=passengers as "id:name/id:name" (or "-")
        if ("-".equals(f[6])) {
            showRideMessage("This ride has no passengers", ERROR);
            return;
        }
        String[] passengers = f[6].split("/");
        String choice = (String) JOptionPane.showInputDialog(this, "Which passenger?", "Report",
                JOptionPane.PLAIN_MESSAGE, null, passengers, passengers[0]);
        if (choice == null)
            return; // Cancel
        String passengerId = choice.split(":")[0];

        String reason = JOptionPane.showInputDialog(this, "What went wrong?");
        if (reason == null || reason.isBlank())
            return;
        reason = reason.replace("|", " "); // "|" would break our protocol
        // REPORT|rideId|reportedUserId|reason
        out.println("REPORT|" + f[0] + "|" + passengerId + "|" + reason);
    }

    // One "label | field" row in the form
    private void addRow(JPanel form, int row, String label, JComponent field) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = row;
        c.insets = new Insets(4, 6, 4, 6);
        c.anchor = GridBagConstraints.WEST;
        c.gridx = 0;
        form.add(new JLabel(label), c);
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        form.add(field, c);
    }

    // A component that uses the whole row
    private void addFull(JPanel form, int row, JComponent comp) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = row;
        c.gridx = 0;
        c.gridwidth = 2;
        c.insets = new Insets(4, 6, 4, 6);
        c.fill = GridBagConstraints.HORIZONTAL;
        form.add(comp, c);
    }

    // Flat dark button, like in LoginDialog
    private void styleButton(JButton b) {
        b.setUI(new BasicButtonUI());
        b.setBackground(PRIMARY);
        b.setForeground(Color.WHITE);
        b.setFont(b.getFont().deriveFont(Font.BOLD, 13f));
        b.setFocusPainted(false);
        b.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        // Gray while disabled (not connected / waiting for the server)
        b.addPropertyChangeListener("enabled", e -> b.setBackground(b.isEnabled() ? PRIMARY : DISABLED));
        b.setBackground(b.isEnabled() ? PRIMARY : DISABLED);
    }

    // =========================== RIDE FORM LOGIC ===========================

    // Puts the pin on the district center and moves the map there
    private void pickDistrict(String name) {
        selectedPos = DISTRICTS.get(name);
        mapViewer.setAddressLocation(selectedPos);
        updateMarkers();
    }

    // The district whose center is closest to the clicked point
    private String nearestDistrict(GeoPosition pos) {
        String best = null;
        double bestDist = Double.MAX_VALUE;
        for (Map.Entry<String, GeoPosition> e : DISTRICTS.entrySet()) {
            double dLat = e.getValue().getLatitude() - pos.getLatitude();
            double dLon = e.getValue().getLongitude() - pos.getLongitude();
            double dist = dLat * dLat + dLon * dLon; // no sqrt needed just to compare
            if (dist < bestDist) {
                bestDist = dist;
                best = e.getKey();
            }
        }
        return best;
    }

    // One hour from now, rounded to the next quarter (e.g. 14:07 -> 15:15)
    private Date defaultTime() {
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.HOUR_OF_DAY, 1);
        int minute = cal.get(Calendar.MINUTE);
        cal.add(Calendar.MINUTE, (15 - minute % 15) % 15);
        cal.set(Calendar.SECOND, 0);
        return cal.getTime();
    }

    private void postRide() {
        if (!connected || out == null)
            return;

        // Date picker + time spinner -> one LocalDateTime
        LocalDate day = datePicker.getDate();
        Date picked = (Date) timeSpinner.getValue();
        LocalTime time = picked.toInstant().atZone(ZoneId.systemDefault()).toLocalTime().withSecond(0).withNano(0);
        LocalDateTime departure = LocalDateTime.of(day, time);

        if (!departure.isAfter(LocalDateTime.now())) { // quick check before asking the server
            showRideMessage("This time has already passed", ERROR);
            return;
        }

        postRideButton.setEnabled(false); // until the server answers
        // CREATE_RIDE|originName|lat|lon|departureTime|seats|totalCost
        out.println("CREATE_RIDE|" + districtBox.getSelectedItem() + "|"
                + selectedPos.getLatitude() + "|" + selectedPos.getLongitude() + "|"
                + departure.format(TIME_FORMAT) + "|"
                + seatsSpinner.getValue() + "|"
                + costSpinner.getValue());
    }

    private void showRideMessage(String text, Color color) {
        rideMsgLabel.setForeground(color);
        rideMsgLabel.setText("<html>" + text + "</html>"); // html = long text wraps
    }

    // Redraws both markers: red pin = ride start, blue dot = me
    private void updateMarkers() {
        Set<DefaultWaypoint> start = new HashSet<>();
        if (selectedPos != null)
            start.add(new DefaultWaypoint(selectedPos));
        startPainter.setWaypoints(start);

        Set<DefaultWaypoint> me = new HashSet<>();
        if (myPos != null)
            me.add(new DefaultWaypoint(myPos));
        myPosPainter.setWaypoints(me);

        mapViewer.repaint();
    }

    // =========================== SERVER MESSAGES ===========================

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
                BufferedReader in = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));

                out.println("REGISTER_DRIVER|" + currentSession.getAccountId());
                if (currentSession.getToken() != null) {
                    out.println("AUTH|" + currentSession.getToken());
                }
                SwingUtilities.invokeLater(() -> updateConnectionState(true));

                String line;
                while ((line = in.readLine()) != null) {
                    handleServerMessage(line);
                }
            } catch (Exception ignored) {
            } finally {
                stopSharing();
                SwingUtilities.invokeLater(() -> updateConnectionState(false));
            }
        });
        connThread.setDaemon(true);
        connThread.start();
    }

    // Called from the socket thread, so UI changes go through invokeLater
    private void handleServerMessage(String line) {
        SwingUtilities.invokeLater(() -> {

            // Server bans this account and closes the connection right after
            if (line.startsWith("BANNED")) {
                String[] f = line.split("\\|", 2);
                String reason = f.length == 2 ? f[1] : "Your account has been banned";
                JOptionPane.showMessageDialog(this, reason, "Banned", JOptionPane.ERROR_MESSAGE);
                return;
            }
            if (line.startsWith("AUTH_OK")) {
                out.println("MY_RIDES"); // logged in: load my rides
                refreshTimer.start();
            } else if ("RIDE_OK".equals(line)) {
                postRideButton.setEnabled(connected);
                showRideMessage("Ride posted", SUCCESS);
                out.println("MY_RIDES"); // show the new ride in the list
            } else if (line.startsWith("RIDE_FAIL")) {
                postRideButton.setEnabled(connected);
                String[] f = line.split("\\|", 2); // RIDE_FAIL|reason
                showRideMessage(f.length == 2 ? f[1] : "Ride failed", ERROR);
            } else if (line.startsWith("MY_RIDES|")) {
                // MY_RIDES|id,origin,time,free,taken,cost,names;...
                int selected = myRidesList.getSelectedIndex(); // keep the selection after a refresh
                myRidesModel.clear();
                myRidesData.clear();
                for (String entry : line.substring("MY_RIDES|".length()).split(";")) {
                    if (!entry.isBlank()) {
                        myRidesData.add(entry);
                        myRidesModel.addElement(formatRide(entry));
                    }
                }
                if (selected >= 0 && selected < myRidesModel.size())
                    myRidesList.setSelectedIndex(selected);
            } else if ("CANCEL_OK".equals(line)) {
                showRideMessage("Ride cancelled", SUCCESS);
                out.println("MY_RIDES"); // the ride disappears from the list
            } else if (line.startsWith("CANCEL_FAIL")) {
                String[] f = line.split("\\|", 2); // CANCEL_FAIL|reason
                showRideMessage(f.length == 2 ? f[1] : "Cancel failed", ERROR);
            } else if ("REPORT_OK".equals(line)) {
                showRideMessage("Report sent to admin", SUCCESS);
            } else if (line.startsWith("REPORT_FAIL")) {
                String[] f = line.split("\\|", 2); // REPORT_FAIL|reason
                showRideMessage(f.length == 2 ? f[1] : "Report failed", ERROR);
            } else if (line.startsWith("NEW_PASSENGER|")) {
                // NEW_PASSENGER|rideId,name,phone (pushed by the server)
                String[] f = line.substring("NEW_PASSENGER|".length()).split(",");
                Toolkit.getDefaultToolkit().beep();
                showRideMessage("New passenger: " + (f.length > 1 ? f[1] : "?"), SUCCESS);
                out.println("MY_RIDES"); // refresh seats and names
            } else if (line.startsWith("CHAT|")) {
                // CHAT|rideId|senderName|text (limit 4: the text may contain "|")
                String[] p = line.split("\\|", 4);
                if (p.length == 4) {
                    int rideId = Integer.parseInt(p[1]);
                    ChatWindow w = chatFor(rideId, rideTitle(rideId));
                    w.addMessage(p[2], p[3]);
                    if (!w.isActive()) { // the driver is looking somewhere else
                        Toolkit.getDefaultToolkit().beep();
                        showRideMessage("New message from " + p[2], SUCCESS);
                    }
                    w.setVisible(true); // pop up when a message arrives
                    w.toFront();
                }
            } else if (line.startsWith("CHAT_FAIL")) {
                showRideMessage("You are not on this ride", ERROR);
            }
        });
    }

    // "1,Bornova,2026-12-20 08:30,2,1,90.0,Ayşe Yılmaz/Can Şahin" -> 3-line html
    // row
    private String formatRide(String entry) {
        String[] f = entry.split(",", -1);
        if (f.length < 7)
            return entry;

        String when = f[2];
        try {
            LocalDateTime t = LocalDateTime.parse(f[2], TIME_FORMAT);
            LocalDate d = t.toLocalDate();
            String day;
            if (d.equals(LocalDate.now()))
                day = "Today";
            else if (d.equals(LocalDate.now().plusDays(1)))
                day = "Tomorrow";
            else
                day = d.format(DateTimeFormatter.ofPattern("dd MMM, EEE", Locale.ENGLISH)); // "24 Dec, Thu"
            when = day + " " + t.toLocalTime();
        } catch (Exception ignored) {
        }

        // Cancelled rides stay in the list, but without seats and price
        if (f.length > 7 && "cancelled".equals(f[7]))
            return "<html><div style='padding:4px'>"
                    + "<font color='#c82333'><b>[CANCELLED]</b></font> <b>" + f[1] + "</b><br>"
                    + "<font color='#6c757d'>" + when + "</font>"
                    + "</div></html>";

        int free = Integer.parseInt(f[3]);
        int taken = Integer.parseInt(f[4]);
        // "5:Mehmet Kaya/6:Zeynep Demir" -> "Mehmet Kaya, Zeynep Demir"
        // (ids are only for reporting)
        String names = "No passengers yet";
        if (!"-".equals(f[6])) {
            List<String> list = new ArrayList<>();
            for (String p : f[6].split("/"))
                list.add(p.substring(p.indexOf(':') + 1));
            names = String.join(", ", list);
        }
        if (f.length > 7 && "done".equals(f[7]))
            when = "<font color='#6c757d'>Done · " + when + "</font>";

        return "<html><div style='padding:4px'>"
                + "<b>" + f[1] + "</b> &nbsp;" + when + "<br>"
                + taken + "/" + (free + taken) + " seats taken &nbsp;·&nbsp; " + f[5] + " TL"
                + (f.length > 8 ? " (" + f[8] + " TL/person)" : "") + "<br>"
                + "<font color='#6c757d'>" + names + "</font>"
                + "</div></html>";
    }

    private void updateConnectionState(boolean isConnected) {
        connected = isConnected;
        toggleButton.setEnabled(isConnected);
        postRideButton.setEnabled(isConnected);

        if (isConnected) {
            statusLabel.setText("Status: Connected");
            statusLabel.setForeground(Color.BLUE);
        } else {
            statusLabel.setText("Status: Disconnected");
            statusLabel.setForeground(Color.RED);
        }
    }

    // =========================== LOCATION SHARING ===========================

    private void startSharing() {
        if (!connected || out == null)
            return;

        sharingLocation = true;
        toggleButton.setText("Stop Sharing");

        Thread locThread = new Thread(() -> {
            while (connected && sharingLocation) {
                DriverLocation loc = locationService.getClosestLocation(); // takes a few seconds
                if (!sharingLocation) {
                    break; // "Stop Sharing" was pressed while we were waiting: don't send it
                }
                if (loc != null) {
                    out.println(loc.toProtocolMessage(currentSession.getAccountId()));
                    String text = String.format("Location: %.5f, %.5f", loc.getLatitude(), loc.getLongitude());
                    myPos = new GeoPosition(loc.getLatitude(), loc.getLongitude());
                    SwingUtilities.invokeLater(() -> {
                        coordLabel.setText(text);
                        updateMarkers();
                    });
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
        if (sharingLocation && out != null) {
            out.println("STOP_LOC"); // ask the server to remove me from the maps
        }
        sharingLocation = false;
        myPos = null;
        SwingUtilities.invokeLater(() -> {
            toggleButton.setText("Share Location");
            coordLabel.setText("Location: -");
            updateMarkers();
        });
    }
}
