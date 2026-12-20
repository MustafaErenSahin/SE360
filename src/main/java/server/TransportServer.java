package server;

import db.DatabaseManager;
import db.DatabaseManager.ReserveResult;
import db.DatabaseManager.SignupResult;
import handler.ClientHandler;
import model.DriverLocation;
import model.User;
import model.UserRole;

import java.util.List;
import java.util.UUID;

import java.net.ServerSocket;
import java.net.Socket;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.Locale;

public class TransportServer {

    private static final int PORT = 9090;
    private final DatabaseManager db;
    private final Set<ClientHandler> passengers = ConcurrentHashMap.newKeySet();
    private final Set<ClientHandler> admins = ConcurrentHashMap.newKeySet();
    private final Map<String, ClientHandler> drivers = new ConcurrentHashMap<>();
    private final Map<String, DriverLocation> lastLocations = new ConcurrentHashMap<>();

    // true when a location changed since the last broadcast
    private volatile boolean locationsChanged = false;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();

    public TransportServer() {
        this.db = new DatabaseManager();
    }

    public void start() {
        System.out.println("Server started on port " + PORT + "...");

        // Broadcast at most once per second instead of on every location message
        scheduler.scheduleAtFixedRate(() -> {
            try {
                if (locationsChanged) {
                    locationsChanged = false;
                    broadcastLocations();
                }
            } catch (Exception ex) {
                // Without this catch, one error would silently stop the scheduler forever
                System.err.println("Broadcast error: " + ex.getMessage());
            }
        }, 1, 1, TimeUnit.SECONDS); // wait 1 second before first broadcast, then work every 1 second

        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            while (true) {
                Socket clientSocket = serverSocket.accept();
                Thread thread = new Thread(new ClientHandler(clientSocket, this));
                thread.setDaemon(true);
                thread.start();
            }
        } catch (Exception ex) {
            System.err.println("Server error: " + ex.getMessage());
        }
    }

    // Returns false if this driver id is already connected (atomic check-and-put)
    public boolean registerDriver(String driverId, ClientHandler handler) {
        return drivers.putIfAbsent(driverId, handler) == null;
    }

    public void updateDriverLocation(String driverId, DriverLocation location) {
        db.saveDriverLocation(driverId, location);
        lastLocations.put(driverId, location); // store the latest location
        locationsChanged = true; // the scheduler will broadcast it
    }

    public void addPassenger(ClientHandler handler) {
        passengers.add(handler);
        handler.send(buildLocationsMessage()); // send current map right away
    }

    public void removePassenger(ClientHandler handler) {
        passengers.remove(handler);
    }

    public void addAdmin(ClientHandler handler) {
        admins.add(handler);
        handler.send(buildLocationsMessage()); // admin sees the map right away
    }

    public void removeAdmin(ClientHandler handler) {
        admins.remove(handler);
    }

    // Removes the driver only if this id really belongs to this connection
    public void removeDriver(String driverId, ClientHandler handler) {
        if (drivers.remove(driverId, handler)) {
            lastLocations.remove(driverId);
            locationsChanged = true;
        }
    }

    public void clearDriverLocation(String driverId) {
        if (lastLocations.remove(driverId) != null) {
            locationsChanged = true; // the scheduler will broadcast the new list
        }
    }

    private String buildLocationsMessage() {
        // Format: LOCATIONS|id,lat,lon;id,lat,lon
        StringBuilder sb = new StringBuilder("LOCATIONS|");
        for (Map.Entry<String, DriverLocation> e : lastLocations.entrySet()) {
            DriverLocation loc = e.getValue();
            sb.append(e.getKey()).append(',')
                    .append(loc.getLatitude()).append(',')
                    .append(loc.getLongitude()).append(';');
        }
        return sb.toString();
    }

    private void broadcastLocations() {
        String msg = buildLocationsMessage();
        for (ClientHandler p : passengers) {
            if (!p.send(msg)) {
                passengers.remove(p); // drop passengers whose connection is broken
            }
        }
        for (ClientHandler a : admins) {
            if (!a.send(msg)) {
                admins.remove(a); // drop admins whose connection is broken
            }
        }
    }

    // --------------------ADMIN----------------------
    public List<User> listUsers() {
        return db.listUsers();
    }

    public void setUserBanned(int userId, boolean banned) {
        db.setBanned(userId, banned);
        if (banned) {
            // Throw away the banned user's tokens so they cannot AUTH again
            sessions.values().removeIf(u -> u.id() == userId);
        }
    }

    // STATS|users=12;drivers=5;...;onlineDrivers=3;co2Kg=4.2;
    public String buildStatsMessage() {
        StringBuilder sb = new StringBuilder("STATS|");
        for (Map.Entry<String, Integer> e : db.getStats().entrySet()) {
            sb.append(e.getKey()).append('=').append(e.getValue()).append(';');
        }
        sb.append("onlineDrivers=").append(drivers.size()).append(';');
        sb.append(String.format(Locale.US, "co2Kg=%.1f;", db.getCo2SavedKg()));
        return sb.toString();
    }

    // --------------------AUTH----------------------
    public SignupResult register(String studentNo, String password, String firstName,
            String lastName, String phone, UserRole role) {
        return db.registerUser(studentNo, password, firstName, lastName, phone, role);
    }

    public User login(String studentNo, String password) {
        return db.login(studentNo, password);
    }

    // token -> logged-in user (like a wristband given at login)
    private final Map<String, User> sessions = new ConcurrentHashMap<>();
    // userId -> that user's live connection (used later to push invitations)
    private final Map<Integer, ClientHandler> onlineUsers = new ConcurrentHashMap<>();

    public int createRide(int driverId, String originName, double lat, double lon,
            String departureTime, int seats, double totalCost) {
        return db.createRide(driverId, originName, lat, lon, departureTime, seats, totalCost);
    }

    public List<String> getOpenRides(int passengerId) {
        return db.getOpenRides(passengerId);
    }

    // Locks a seat; if it works, tells the driver right away (if online)
    public ReserveResult reserveRide(int rideId, User passenger) {
        ReserveResult result = db.reserveRide(rideId, passenger.id());
        if (result != ReserveResult.OK) {
            return result;
        }
        int driverId = db.getRideDriverId(rideId);
        String phone = passenger.phone() == null || passenger.phone().isBlank() ? "-" : passenger.phone();
        // NEW_PASSENGER|rideId,name,phone
        sendToUser(driverId, "NEW_PASSENGER|" + rideId + "," + passenger.fullName() + "," + phone);
        return ReserveResult.OK;
    }

    public boolean driverHasRideAt(int driverId, String departureTime) {
        return db.driverHasRideAt(driverId, departureTime);
    }

    public List<String> getRidesOfDriver(int driverId) {
        return db.getRidesOfDriver(driverId);
    }

    public int getRideDriverId(int rideId) {
        return db.getRideDriverId(rideId);
    }

    public List<String> getMySeats(int passengerId) {
        return db.getMySeats(passengerId);
    }

    // Creates a random, unguessable token for a logged-in user
    public String createSession(User user) {
        String token = UUID.randomUUID().toString();
        sessions.put(token, user);
        return token;
    }

    // Checks the token; if valid, remembers this connection as the user's live
    // connection
    public User authenticate(String token, ClientHandler handler) {
        User user = sessions.get(token);
        if (user != null) {
            onlineUsers.put(user.id(), handler);
        }
        return user;
    }

    // Called when the connection closes
    public void userOffline(int userId, ClientHandler handler) {
        onlineUsers.remove(userId, handler); // remove only if it is still this connection
    }

    // Sends a message to a user if online; returns false if offline (used in step
    // 2)
    public boolean sendToUser(int userId, String msg) {
        ClientHandler h = onlineUsers.get(userId);
        return h != null && h.send(msg);
    }

    public static void main(String[] args) {
        TransportServer server = new TransportServer();
        server.start();
    }

    // --------------------COMPLAINT----------------------
    public boolean hasSeatOn(int passengerId, int rideId) {
        return db.hasSeatOn(passengerId, rideId);
    }

    public boolean hasReported(int reporterId, int reportedId, int rideId) {
        return db.hasReported(reporterId, reportedId, rideId);
    }

    public boolean createComplaint(int reporterId, int reportedId, int rideId, String reason) {
        return db.createComplaint(reporterId, reportedId, rideId, reason);
    }

}
