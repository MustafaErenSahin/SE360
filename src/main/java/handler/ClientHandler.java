package handler;

import model.DriverLocation;
import model.PasswordPolicy;
import model.User;
import model.UserRole;
import server.TransportServer;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;

import db.DatabaseManager.SignupResult;

public class ClientHandler implements Runnable {

    // ==================== Fields ====================

    private static final int MAX_DAYS_AHEAD = 7;
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final Socket clientSocket;
    private final TransportServer server;
    private PrintWriter out;

    private User user; // set after a successful AUTH; null = not logged in
    private String driverId; // set by REGISTER_DRIVER (live location)
    private String passengerId; // set by REGISTER_PASSENGER (receives LOCATIONS)
    private boolean watchingAsAdmin; // true after a successful ADMIN_WATCH

    public ClientHandler(Socket clientSocket, TransportServer server) {
        this.clientSocket = clientSocket;
        this.server = server;
    }

    // ==================== Connection ====================

    // Reads lines until the client disconnects, then cleans up
    @Override
    public void run() {
        try (BufferedReader in = new BufferedReader(
                new InputStreamReader(clientSocket.getInputStream(), StandardCharsets.UTF_8))) {

            // autoFlush = true, println sends immediately
            out = new PrintWriter(
                    new OutputStreamWriter(clientSocket.getOutputStream(), StandardCharsets.UTF_8), true);

            String message;
            while ((message = in.readLine()) != null) {
                handleMessage(message);
            }
        } catch (Exception ex) {
            System.out.println("Client connection lost: " + ex.getMessage());
        } finally {
            cleanUp();
        }
    }

    // Removes this client from every list on the server and closes the socket
    private void cleanUp() {
        if (user != null) {
            server.userOffline(user.id(), this);
        }
        if (driverId != null) {
            System.out.println("Driver left: " + driverId);
            server.removeDriver(driverId, this);
        }
        if (passengerId != null) {
            System.out.println("Passenger left: " + passengerId);
            server.removePassenger(this);
        }
        if (watchingAsAdmin) {
            System.out.println("Admin stopped watching");
            server.removeAdmin(this);
        }
        try {
            if (!clientSocket.isClosed()) {
                clientSocket.close();
            }
        } catch (Exception ignored) {
        }
    }

    // synchronized: prevents lines from mixing if two threads send at the same time
    public synchronized boolean send(String msg) {
        if (out == null)
            return false;
        out.println(msg);
        return !out.checkError();
    }

    // True only if this connection has logged in (AUTH) as an ADMIN
    private boolean isAdmin() {
        return user != null && user.role() == UserRole.ADMIN;
    }

    // ==================== Command router ====================

    // Looks at the first part of the line and calls the right method
    private void handleMessage(String message) {
        String[] parts = message.split("\\|");
        if (parts.length == 0) {
            return;
        }
        switch (parts[0]) {
            // 1) Account
            case "LOGIN" -> handleLogin(message);
            case "SIGNUP" -> handleSignup(message);
            case "AUTH" -> handleAuth(parts);
            // 2) Rides
            case "CREATE_RIDE" -> handleCreateRide(message);
            case "LIST_RIDES" -> handleListRides(parts);
            case "RESERVE" -> handleReserve(parts);
            case "MY_RIDES" -> handleMyRides();
            case "MY_SEATS" -> handleMySeats();
            case "CANCEL_RIDE" -> handleCancelRide(parts);
            // 3) Ride extras
            case "REPORT" -> handleReport(message);
            case "CHAT" -> handleChat(message);
            // 4) Admin
            case "ADMIN_WATCH" -> handleAdminWatch();
            case "ADMIN_USERS" -> handleAdminUsers();
            case "ADMIN_BAN" -> handleAdminBan(parts);
            case "ADMIN_STATS" -> handleAdminStats();
            case "ADMIN_COMPLAINTS" -> handleAdminComplaints();
            case "ADMIN_RESOLVE" -> handleAdminResolve(parts);

            // 5) Live map
            case "REGISTER_DRIVER" -> handleRegisterDriver(parts);
            case "REGISTER_PASSENGER" -> handleRegisterPassenger(parts);
            case "DRIVER_LOC" -> handleDriverLocation(parts, message);
            case "STOP_LOC" -> handleStopLocation();
            default -> System.out.println("Unknown command: " + parts[0]);
        }
    }

    // ==================== 1) Account ====================

    // LOGIN|studentNo|password
    private void handleLogin(String message) {
        String[] p = message.split("\\|", -1); // -1: keep empty fields
        if (p.length != 3) {
            send("LOGIN_FAIL|Invalid request");
            return;
        }
        User user = server.login(p[1].trim(), p[2]);
        if (user == null) {
            send("LOGIN_FAIL|Wrong student number or password, or account is banned");
            return;
        }
        // LOGIN_OK|id|studentNo|fullName|role|token
        String token = server.createSession(user);
        send("LOGIN_OK|" + user.id() + "|" + user.studentNo() + "|" + user.fullName() + "|" + user.role() + "|"
                + token);
        System.out.println("Login: " + user.fullName() + " (" + user.role() + ")");
    }

    // SIGNUP|studentNo|password|firstName|lastName|phone|role
    private void handleSignup(String message) {
        String[] p = message.split("\\|", -1);
        if (p.length != 7) {
            send("SIGNUP_FAIL|Invalid request");
            return;
        }
        String studentNo = p[1].trim();
        String password = p[2];
        String firstName = p[3].trim();
        String lastName = p[4].trim();
        String phone = p[5].trim();
        String roleText = p[6].trim();

        if (studentNo.isEmpty() || firstName.isEmpty() || lastName.isEmpty()) {
            send("SIGNUP_FAIL|Student number, first name and last name are required");
            return;
        }
        // The server checks the password again: never trust the client
        String passwordProblem = PasswordPolicy.check(password);
        if (passwordProblem != null) {
            send("SIGNUP_FAIL|" + passwordProblem);
            return;
        }
        // Phone is optional, but if given it must look like a phone number
        if (!phone.isEmpty() && !phone.matches("[0-9+ ]{10,15}")) {
            send("SIGNUP_FAIL|Phone number is not valid");
            return;
        }
        // Only DRIVER or PASSENGER can sign up; nobody can make themselves ADMIN
        if (!roleText.equals("DRIVER") && !roleText.equals("PASSENGER")) {
            send("SIGNUP_FAIL|Invalid role");
            return;
        }

        SignupResult result = server.register(studentNo, password, firstName, lastName,
                phone.isEmpty() ? null : phone, UserRole.valueOf(roleText));

        switch (result) {
            case OK -> {
                send("SIGNUP_OK|" + studentNo);
                System.out.println("New user: " + firstName + " " + lastName + " (" + roleText + ")");
            }
            case NOT_IN_SCHOOL -> send("SIGNUP_FAIL|Student number not found in school records");
            case NAME_MISMATCH -> send("SIGNUP_FAIL|Name does not match school records");
            case ALREADY_REGISTERED -> send("SIGNUP_FAIL|This student already has an account");
            default -> send("SIGNUP_FAIL|Server error, try again");
        }
    }

    // AUTH|token (sent by the panels right after they connect)
    private void handleAuth(String[] parts) {
        if (parts.length != 2) {
            send("AUTH_FAIL|Invalid request");
            return;
        }
        User u = server.authenticate(parts[1].trim(), this);
        if (u == null) {
            send("AUTH_FAIL|Invalid or expired session");
            return;
        }
        user = u;
        send("AUTH_OK|" + u.id() + "|" + u.role());
        System.out.println("Authenticated: " + u.fullName());
    }

    // ==================== 2) Rides ====================

    // CREATE_RIDE|originName|lat|lon|departureTime|seats|totalCost
    // departureTime looks like "2026-12-20 08:30"
    private void handleCreateRide(String message) {
        String[] p = message.split("\\|", -1);
        if (user == null || user.role() != UserRole.DRIVER) {
            send("RIDE_FAIL|Only drivers can post rides");
            return;
        }
        if (p.length != 7 || p[1].trim().isEmpty()) {
            send("RIDE_FAIL|Invalid request");
            return;
        }
        String origin = p[1].trim();
        // "," and ";" are separators in our messages, so they can't be in the name
        if (origin.contains(",") || origin.contains(";")) {
            send("RIDE_FAIL|Start name can't contain , or ;");
            return;
        }

        // Date + time check: must be in the future, and at most MAX_DAYS_AHEAD days
        // ahead
        LocalDateTime departure;
        try {
            departure = LocalDateTime.parse(p[4].trim(), TIME_FORMAT);
        } catch (DateTimeParseException ex) {
            send("RIDE_FAIL|Time must look like 2026-12-20 08:30");
            return;
        }
        if (!departure.isAfter(LocalDateTime.now())) {
            send("RIDE_FAIL|Departure time is in the past");
            return;
        }
        if (departure.toLocalDate().isAfter(LocalDate.now().plusDays(MAX_DAYS_AHEAD))) {
            send("RIDE_FAIL|You can post rides only for seven days");
            return;
        }
        String time = departure.format(TIME_FORMAT); // same format every time
        if (server.driverHasRideAt(user.id(), time)) {
            send("RIDE_FAIL|You already have a ride at this time");
            return;
        }

        try {
            double lat = Double.parseDouble(p[2].trim());
            double lon = Double.parseDouble(p[3].trim());
            int seats = Integer.parseInt(p[5].trim());
            double totalCost = Double.parseDouble(p[6].trim());

            if (seats < 1 || seats > 4 || totalCost < 0) {
                send("RIDE_FAIL|Seats must be 1-4 and cost can't be negative");
                return;
            }

            int rideId = server.createRide(user.id(), origin, lat, lon, time, seats, totalCost);
            if (rideId == -1) {
                send("RIDE_FAIL|Database error");
                return;
            }
            send("RIDE_OK");
            System.out.println("Ride created (#" + rideId + ") by " + user.fullName() + " at " + time);
        } catch (NumberFormatException ex) {
            send("RIDE_FAIL|Pick a start point on the map");
        }
    }

    // LIST_RIDES|lat|lon
    private void handleListRides(String[] parts) {
        // -1 = not logged in, so nothing is marked [RESERVED]
        int me = (user == null) ? -1 : user.id();
        try {
            if (parts.length == 3) {
                send("RIDES|" + String.join(";", server.getOpenRides(
                        me, Double.parseDouble(parts[1]), Double.parseDouble(parts[2]))));
                return;
            }
        } catch (NumberFormatException ignored) {
        }
        send("RIDES|" + String.join(";", server.getOpenRides(me, null, null)));
    }

    // RESERVE|rideId (passengers only)
    private void handleReserve(String[] parts) {
        if (user == null || user.role() != UserRole.PASSENGER) {
            send("RESERVE_FAIL|Only passengers can reserve");
            return;
        }
        if (parts.length != 2) {
            send("RESERVE_FAIL|Invalid request");
            return;
        }
        int rideId;
        try {
            rideId = Integer.parseInt(parts[1].trim());
        } catch (NumberFormatException ex) {
            send("RESERVE_FAIL|Invalid ride");
            return;
        }
        switch (server.reserveRide(rideId, user)) {
            case OK -> {
                send("RESERVE_OK");
                System.out.println(user.fullName() + " reserved a seat on ride #" + rideId);
            }
            case DEPARTED -> send("RESERVE_FAIL|This ride has already left");
            case FULL -> send("RESERVE_FAIL|No free seat left");
            case TIME_CLASH -> send("RESERVE_FAIL|You already have a seat within 1 hour of this ride");
            case ERROR -> send("RESERVE_FAIL|Database error");
        }
    }

    // MY_RIDES -> MY_RIDES|id,origin,time,free,taken,cost,names;... (drivers only)
    private void handleMyRides() {
        if (user == null || user.role() != UserRole.DRIVER) {
            send("ERROR|Drivers only");
            return;
        }
        send("MY_RIDES|" + String.join(";", server.getRidesOfDriver(user.id())));
    }

    // MY_SEATS -> MY_SEATS|seat;seat;... (passengers only)
    private void handleMySeats() {
        if (user == null || user.role() != UserRole.PASSENGER) {
            send("ERROR|Passengers only");
            return;
        }
        send("MY_SEATS|" + String.join(";", server.getMySeats(user.id())));
    }

    // CANCEL_RIDE|rideId (drivers only, their own upcoming rides)
    private void handleCancelRide(String[] parts) {
        if (user == null || user.role() != UserRole.DRIVER) {
            send("CANCEL_FAIL|Only drivers can cancel rides");
            return;
        }
        if (parts.length != 2) {
            send("CANCEL_FAIL|Invalid request");
            return;
        }
        int rideId;
        try {
            rideId = Integer.parseInt(parts[1].trim());
        } catch (NumberFormatException ex) {
            send("CANCEL_FAIL|Invalid ride");
            return;
        }
        if (server.cancelRide(rideId, user.id())) {
            send("CANCEL_OK");
            System.out.println("Ride #" + rideId + " cancelled by " + user.fullName());
        } else {
            send("CANCEL_FAIL|You can only cancel your own rides that haven't left yet");
        }
    }

    // ==================== 3) Ride extras: report and chat ====================

    // REPORT|rideId|reportedUserId|reason
    // Passenger: reportedUserId is ignored, the ride's driver is reported.
    // Driver: reports one of the passengers of their own ride.
    private void handleReport(String message) {
        String[] p = message.split("\\|", 4); // reason is the last part
        if (user == null) {
            send("REPORT_FAIL|Log in first");
            return;
        }
        if (p.length != 4 || p[3].isBlank()) {
            send("REPORT_FAIL|Write a reason");
            return;
        }
        int rideId;
        int reportedId;
        try {
            rideId = Integer.parseInt(p[1].trim());
            reportedId = Integer.parseInt(p[2].trim());
        } catch (NumberFormatException ex) {
            send("REPORT_FAIL|Invalid request");
            return;
        }

        int driverId = server.getRideDriverId(rideId);
        if (user.role() == UserRole.PASSENGER) {
            // passengers can only report the driver of a ride they were on
            if (!server.hasSeatOn(user.id(), rideId)) {
                send("REPORT_FAIL|You were not on this ride");
                return;
            }
            reportedId = driverId;
        } else if (user.role() == UserRole.DRIVER) {
            // drivers can only report a passenger of their own ride
            if (driverId != user.id() || !server.hasSeatOn(reportedId, rideId)) {
                send("REPORT_FAIL|This passenger was not on your ride");
                return;
            }
        } else {
            send("REPORT_FAIL|Only drivers and passengers can report");
            return;
        }

        // one report per person, per ride
        if (server.hasReported(user.id(), reportedId, rideId)) {
            send("REPORT_FAIL|You already reported this ride");
            return;
        }
        if (server.createComplaint(user.id(), reportedId, rideId, p[3].trim())) {
            send("REPORT_OK");
            System.out.println("Report: user " + user.id() + " -> user " + reportedId + " (ride #" + rideId + ")");
        } else {
            send("REPORT_FAIL|Could not save");
        }
    }

    // CHAT|rideId|text -> saves it and sends CHAT|rideId|senderName|text
    // to everyone on the ride (driver + passengers)
    private void handleChat(String line) {
        if (user == null)
            return; // not logged in
        String[] p = line.split("\\|", 3); // text is the last part, may contain "|"
        if (p.length < 3 || p[2].isBlank())
            return;
        int rideId;
        try {
            rideId = Integer.parseInt(p[1].trim());
        } catch (NumberFormatException ex) {
            return;
        }
        String text = p[2];

        int driverId = server.getRideDriverId(rideId);
        List<Integer> passengers = server.getPassengerIds(rideId);
        int me = user.id();

        // only the driver or a passenger of this ride may write
        if (me != driverId && !passengers.contains(me)) {
            send("CHAT_FAIL|not on this ride");
            return;
        }
        if (!server.saveMessage(rideId, me, text))
            return;

        String msg = "CHAT|" + rideId + "|" + user.fullName() + "|" + text;
        server.sendToUser(driverId, msg); // first the driver
        for (int id : passengers) { // then every passenger
            server.sendToUser(id, msg);
        }
    }

    // ==================== 4) Admin ====================

    // ADMIN_WATCH: admin panel starts receiving the live map
    private void handleAdminWatch() {
        if (!isAdmin()) {
            send("ERROR|Only admins can watch");
            return;
        }
        watchingAsAdmin = true;
        server.addAdmin(this);
    }

    // ADMIN_USERS -> USERS|id,studentNo,name,role,banned;...
    private void handleAdminUsers() {
        if (!isAdmin()) {
            send("ERROR|Admins only");
            return;
        }
        StringBuilder sb = new StringBuilder("USERS|");
        for (User u : server.listUsers()) {
            sb.append(u.id()).append(',')
                    .append(u.studentNo()).append(',')
                    .append(u.fullName()).append(',')
                    .append(u.role()).append(',')
                    .append(u.banned()).append(';');
        }
        send(sb.toString());
    }

    // ADMIN_BAN|userId|true/false
    private void handleAdminBan(String[] parts) {
        if (parts.length != 3) {
            return;
        }
        if (!isAdmin()) {
            send("ERROR|Admins only");
            return;
        }
        try {
            int targetId = Integer.parseInt(parts[1].trim());
            boolean banned = Boolean.parseBoolean(parts[2].trim());
            if (targetId == user.id()) {
                send("ERROR|You cannot ban yourself");
                return;
            }
            server.setUserBanned(targetId, banned);
            send("BAN_OK|" + targetId + "|" + banned);
            System.out.println("Admin set banned=" + banned + " for user " + targetId);
        } catch (NumberFormatException ex) {
            send("ERROR|Invalid user id");
        }
    }

    // ADMIN_STATS -> statistics line built by the server
    private void handleAdminStats() {
        if (!isAdmin()) {
            send("ERROR|Admins only");
            return;
        }
        send(server.buildStatsMessage());
    }

    // ADMIN_COMPLAINTS ->
    // COMPLAINTS|id,reporter,reportedId,reported,rideId,reason,status,date;...
    private void handleAdminComplaints() {
        if (!isAdmin()) {
            send("ERROR|Admins only");
            return;
        }
        StringBuilder sb = new StringBuilder("COMPLAINTS|");
        for (String[] row : server.listComplaints()) {
            for (int i = 0; i < row.length; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(cleanField(row[i]));
            }
            sb.append(';');
        }
        send(sb.toString());
    }

    // Our protocol uses | ; , as separators, so they cannot appear inside a field
    private static String cleanField(String s) {
        return s == null ? "" : s.replaceAll("[|;,\\r\\n]", " ");
    }

    // ADMIN_RESOLVE|complaintId|RESOLVED or REJECTED ->
    // RESOLVE_OK|complaintId|status
    private void handleAdminResolve(String[] parts) {
        if (!isAdmin()) {
            send("ERROR|Admins only");
            return;
        }
        if (parts.length != 3) {
            send("ERROR|Invalid request");
            return;
        }
        String status = parts[2].trim().toUpperCase();
        if (!status.equals("RESOLVED") && !status.equals("REJECTED")) {
            send("ERROR|Status must be RESOLVED or REJECTED");
            return;
        }
        try {
            int complaintId = Integer.parseInt(parts[1].trim());
            if (server.setComplaintStatus(complaintId, status)) {
                send("RESOLVE_OK|" + complaintId + "|" + status);
                System.out.println("Admin set complaint #" + complaintId + " to " + status);
            } else {
                send("ERROR|Complaint not found");
            }
        } catch (NumberFormatException ex) {
            send("ERROR|Invalid complaint id");
        }
    }

    // ==================== 5) Live map ====================

    // REGISTER_DRIVER|driverId (driver panel or simulator, before sending
    // locations)
    private void handleRegisterDriver(String[] parts) {
        if (parts.length < 2) {
            return;
        }
        String id = parts[1].trim();
        if (driverId != null || id.isEmpty()) {
            send("ERROR|Already registered or empty id");
            return;
        }
        if (!server.registerDriver(id, this)) {
            System.out.println("Rejected, id already connected: " + id);
            send("ERROR|This driver id is already connected: " + id);
            return;
        }
        driverId = id;
        send("REGISTER_OK|" + id);
        System.out.println("Driver connected: " + driverId);
    }

    // REGISTER_PASSENGER|passengerId (passenger panel, to receive LOCATIONS)
    private void handleRegisterPassenger(String[] parts) {
        if (parts.length < 2) {
            return;
        }
        passengerId = parts[1].trim();
        System.out.println("Passenger connected: " + passengerId);
        server.addPassenger(this);
    }

    // DRIVER_LOC|driverId|lat|lon
    private void handleDriverLocation(String[] parts, String message) {
        if (parts.length < 4) {
            return;
        }
        String id = parts[1].trim();
        if (!id.equals(driverId)) {
            System.out.println("Rejected, unregistered driver id: " + id);
            return;
        }
        try {
            double lat = Double.parseDouble(parts[2].trim());
            double lon = Double.parseDouble(parts[3].trim());
            server.updateDriverLocation(id, new DriverLocation(lat, lon));
        } catch (NumberFormatException ex) {
            System.out.println("Invalid location: " + message);
        }
    }

    // STOP_LOC: driver pressed "Stop Sharing"
    private void handleStopLocation() {
        if (driverId != null) {
            server.clearDriverLocation(driverId);
            System.out.println("Driver stopped sharing: " + driverId);
        }
    }

    public void kick(String reason) {
        send("BANNED|" + reason);
        try {
            clientSocket.close();
        } catch (IOException ignored) {
        }
    }
}
