package handler;

import model.DriverLocation;
import model.PasswordPolicy;
import model.User;
import model.UserRole;
import server.TransportServer;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import db.DatabaseManager.SignupResult;

public class ClientHandler implements Runnable {

    private final Socket clientSocket;
    private final TransportServer server;
    private User user; // set after a successful AUTH; null = not logged in on this connection
    private String driverId;
    private String passengerId;
    private boolean watchingAsAdmin; // true after a successful ADMIN_WATCH
    private PrintWriter out;

    public ClientHandler(Socket clientSocket, TransportServer server) {
        this.clientSocket = clientSocket;
        this.server = server;
    }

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
    private void handleMessage(String message) {
        String[] parts = message.split("\\|");
        if (parts.length == 0) {
            return;
        }
        if ("LOGIN".equals(parts[0])) {
            handleLogin(message);
        } else if ("SIGNUP".equals(parts[0])) {
            handleSignup(message);
        } else if ("AUTH".equals(parts[0])) {
            handleAuth(parts);
        } else if ("CREATE_RIDE".equals(parts[0])) {
            handleCreateRide(message);
        } else if ("LIST_RIDES".equals(parts[0])) {
            send("RIDES|" + String.join(";", server.getOpenRides()));
        } else if ("RESERVE".equals(parts[0])) {
            handleReserve(parts);
        }

        else if ("ADMIN_WATCH".equals(parts[0])) {
            // Only a logged-in ADMIN may watch the live map
            if (!isAdmin()) {
                send("ERROR|Only admins can watch");
                return;
            }
            watchingAsAdmin = true;
            server.addAdmin(this);
        }
        else if ("ADMIN_USERS".equals(parts[0])) {
            if (!isAdmin()) {
                send("ERROR|Admins only");
                return;
            }
            // USERS|id,studentNo,name,role,banned;...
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
        else if ("ADMIN_BAN".equals(parts[0]) && parts.length == 3) {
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
        else if ("ADMIN_STATS".equals(parts[0])) {
            if (!isAdmin()) {
                send("ERROR|Admins only");
                return;
            }
            send(server.buildStatsMessage());
        }

        else if ("REGISTER_DRIVER".equals(parts[0]) && parts.length >= 2) {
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

        } else if ("REGISTER_PASSENGER".equals(parts[0]) && parts.length >= 2) {
            passengerId = parts[1].trim();
            System.out.println("Passenger connected: " + passengerId);
            server.addPassenger(this);

        } else if ("DRIVER_LOC".equals(parts[0]) && parts.length >= 4) {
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
    }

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

    // CREATE_RIDE|originName|lat|lon|departureTime|seats|totalCost
    private void handleCreateRide(String message) {
        String[] p = message.split("\\|", -1);
        if (user == null || user.role() != UserRole.DRIVER || p.length != 7
                || p[1].trim().isEmpty() || p[4].trim().isEmpty()) {
            send("RIDE_FAIL");
            return;
        }
        try {
            double lat = Double.parseDouble(p[2].trim());
            double lon = Double.parseDouble(p[3].trim());
            int seats = Integer.parseInt(p[5].trim());
            double totalCost = Double.parseDouble(p[6].trim());

            if (seats < 1 || totalCost < 0) {
                send("RIDE_FAIL");
                return;
            }

            int rideId = server.createRide(user.id(), p[1].trim(), lat, lon, p[4].trim(), seats, totalCost);
            if (rideId == -1) {
                send("RIDE_FAIL");
                return;
            }
            send("RIDE_OK");
            System.out.println("Ride created (#" + rideId + ") by " + user.fullName());
        } catch (NumberFormatException ex) {
            send("RIDE_FAIL");
        }
    }

    // RESERVE|rideId
    private void handleReserve(String[] parts) {
        if (user == null || parts.length != 2) {
            send("RESERVE_FAIL");
            return;
        }
        try {
            int rideId = Integer.parseInt(parts[1].trim());
            send(server.reserveRide(rideId, user.id()) ? "RESERVE_OK" : "RESERVE_FAIL");
        } catch (NumberFormatException ex) {
            send("RESERVE_FAIL");
        }
    }
}
