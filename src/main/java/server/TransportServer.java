package server;

import db.DatabaseManager;
import db.DatabaseManager.ReserveResult;
import db.DatabaseManager.SignupResult;
import handler.ClientHandler;
import model.DriverLocation;
import model.User;
import model.UserRole;

import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class TransportServer {

    private static final int PORT = 9090;
    private final DatabaseManager db;

    // Account: token -> logged-in user (like a wristband given at login)
    private final Map<String, User> sessions = new ConcurrentHashMap<>();
    // Account: userId -> that user's live connection (for pushes like
    // NEW_PASSENGER, CHAT)
    private final Map<Integer, ClientHandler> onlineUsers = new ConcurrentHashMap<>();

    // Live map: who is connected, and the last location of every driver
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

    // ==================== 0) Start-up ====================

    public static void main(String[] args) {
        TransportServer server = new TransportServer();
        server.start();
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
        }, 1, 1, TimeUnit.SECONDS); // first run after 1 second, then every 1 second

        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            while (true) {
                Socket clientSocket = serverSocket.accept();
                // every client gets its own thread
                Thread thread = new Thread(new ClientHandler(clientSocket, this));
                thread.setDaemon(true);
                thread.start();
            }
        } catch (Exception ex) {
            System.err.println("Server error: " + ex.getMessage());
        }
    }

    // ==================== 1) Account ====================

    public SignupResult register(String studentNo, String password, String firstName,
            String lastName, String phone, UserRole role) {
        return db.registerUser(studentNo, password, firstName, lastName, phone, role);
    }

    public User login(String studentNo, String password) {
        return db.login(studentNo, password);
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

    // Sends a message to a user if online; returns false if offline
    public boolean sendToUser(int userId, String msg) {
        ClientHandler h = onlineUsers.get(userId);
        return h != null && h.send(msg);
    }

    // ==================== 2) Rides ====================

    public int createRide(int driverId, String originName, double lat, double lon,
            String departureTime, int seats, double totalCost) {
        return db.createRide(driverId, originName, lat, lon, departureTime, seats, totalCost);
    }

    public boolean driverHasRideAt(int driverId, String departureTime) {
        return db.driverHasRideAt(driverId, departureTime);
    }

    public List<String> getOpenRides(int passengerId, Double lat, Double lon) {
        return db.getOpenRides(passengerId, lat, lon);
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

    public List<String> getRidesOfDriver(int driverId) {
        return db.getRidesOfDriver(driverId);
    }

    public List<String> getMySeats(int passengerId) {
        return db.getMySeats(passengerId);
    }

    public int getRideDriverId(int rideId) {
        return db.getRideDriverId(rideId);
    }

    // Cancels the ride and tells every passenger who had a seat (if online)
    public boolean cancelRide(int rideId, int driverId) {
        List<Integer> seatOwners = db.cancelRide(rideId, driverId);
        if (seatOwners == null) { // not this driver's ride, or it already left
            return false;
        }
        for (int passengerId : seatOwners) {
            sendToUser(passengerId, "RIDE_CANCELLED|" + rideId); // their lists refresh
        }
        return true;
    }

    // ==================== 3) Ride extras: report and chat ====================

    public boolean hasSeatOn(int passengerId, int rideId) {
        return db.hasSeatOn(passengerId, rideId);
    }

    public boolean hasReported(int reporterId, int reportedId, int rideId) {
        return db.hasReported(reporterId, reportedId, rideId);
    }

    public boolean createComplaint(int reporterId, int reportedId, int rideId, String reason) {
        return db.createComplaint(reporterId, reportedId, rideId, reason);
    }

    public boolean saveMessage(int rideId, int senderId, String text) {
        return db.saveMessage(rideId, senderId, text);
    }

    public List<Integer> getPassengerIds(int rideId) {
        return db.getPassengerIds(rideId);
    }

    // ==================== 4) Admin ====================

    public List<User> listUsers() {
        return db.listUsers();
    }

    public List<String[]> listComplaints() {
        return db.listComplaints();
    }

    public boolean setComplaintStatus(int complaintId, String status) {
        return db.setComplaintStatus(complaintId, status);
    }

    public void setUserBanned(int userId, boolean banned) {
        db.setBanned(userId, banned);
        if (banned) {
            // Throw away the banned user's tokens so they cannot AUTH again
            sessions.values().removeIf(u -> u.id() == userId);
            // If the user is online right now, close that connection too
            ClientHandler h = onlineUsers.remove(userId);
            if (h != null) {
                h.kick("Your account has been banned");
            }
            for (int rideId : db.getUpcomingRideIds(userId)) {
                cancelRide(rideId, userId);
            }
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

    // ==================== 5) Live map ====================

    // Returns false if this driver id is already connected (atomic check-and-put)
    public boolean registerDriver(String driverId, ClientHandler handler) {
        return drivers.putIfAbsent(driverId, handler) == null;
    }

    // Removes the driver only if this id really belongs to this connection
    public void removeDriver(String driverId, ClientHandler handler) {
        if (drivers.remove(driverId, handler)) {
            lastLocations.remove(driverId);
            locationsChanged = true;
        }
    }

    public void updateDriverLocation(String driverId, DriverLocation location) {
        db.saveDriverLocation(driverId, location);
        lastLocations.put(driverId, location); // store the latest location
        locationsChanged = true; // the scheduler will broadcast it
    }

    // Driver pressed "Stop Sharing"
    public void clearDriverLocation(String driverId) {
        if (lastLocations.remove(driverId) != null) {
            locationsChanged = true; // the scheduler will broadcast the new list
        }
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

    // Format: LOCATIONS|id,lat,lon;id,lat,lon
    private String buildLocationsMessage() {
        StringBuilder sb = new StringBuilder("LOCATIONS|");
        for (Map.Entry<String, DriverLocation> e : lastLocations.entrySet()) {
            DriverLocation loc = e.getValue();
            sb.append(e.getKey()).append(',')
                    .append(loc.getLatitude()).append(',')
                    .append(loc.getLongitude()).append(';');
        }
        return sb.toString();
    }

    // Sends the locations to every passenger and admin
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
}
